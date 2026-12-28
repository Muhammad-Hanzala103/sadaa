//! The functions that the Kotlin class `io.github.muhammadhanzala103.sadaa.engine.Native` declares.
//!
//! A handle is the address of a boxed object. Kotlin closes each handle once and uses none after that;
//! the lock inside makes calls from several threads safe. Errors arrive in Kotlin as `IOException`.

use crate::{
    config::{FilterConfig, RecordConfig},
    edit::{render, RenderJob},
    frames_to_ms, ogg,
    player::{self, Player},
    recorder::Recorder,
};
use jni::{
    objects::{JByteArray, JClass, JFloatArray, JObject, JString},
    sys::{jboolean, jfloat, jint, jlong},
    JNIEnv,
};
use std::{
    fs::File,
    panic::{catch_unwind, AssertUnwindSafe},
    path::{Path, PathBuf},
    sync::Mutex,
};

type Outcome<T> = Result<T, String>;

/// Runs the work; an error or a panic becomes an exception in Kotlin instead of the end of the app.
fn guard<'l, T: Default>(env: &mut JNIEnv<'l>, work: impl FnOnce(&mut JNIEnv<'l>) -> Outcome<T>) -> T {
    let text = match catch_unwind(AssertUnwindSafe(|| work(env))) {
        Ok(Ok(value)) => return value,
        Ok(Err(text)) => text,
        Err(_) => "internal error in the audio engine".into(),
    };
    if !env.exception_check().unwrap_or(true) {
        let _ = env.throw_new("java/io/IOException", text);
    }
    T::default()
}

fn text(env: &mut JNIEnv, s: &JString) -> Outcome<String> {
    env.get_string(s).map(Into::into).map_err(|e| e.to_string())
}

fn path(env: &mut JNIEnv, s: &JString) -> Outcome<PathBuf> {
    text(env, s).map(PathBuf::from)
}

fn json<T: serde::de::DeserializeOwned>(env: &mut JNIEnv, s: &JString) -> Outcome<T> {
    serde_json::from_str(&text(env, s)?).map_err(|e| e.to_string())
}

fn open_handle<T>(value: T) -> jlong {
    Box::into_raw(Box::new(Mutex::new(value))) as jlong
}

/// # Safety
/// `handle` must come from `open_handle::<T>` and must not have been closed.
unsafe fn with<T, R>(handle: jlong, work: impl FnOnce(&mut T) -> Outcome<R>) -> Outcome<R> {
    let mutex = (handle as *const Mutex<T>).as_ref().ok_or("closed")?;
    work(&mut mutex.lock().unwrap_or_else(|e| e.into_inner()))
}

/// # Safety
/// As for [`with`]; afterwards the handle is no longer valid.
unsafe fn close<T>(handle: jlong) -> Outcome<T> {
    if handle == 0 {
        return Err("closed".into());
    }
    let mutex = *Box::from_raw(handle as *mut Mutex<T>);
    Ok(mutex.into_inner().unwrap_or_else(|e| e.into_inner()))
}

fn save_waveform(peaks: &[u8], target: &Path) -> Outcome<()> {
    std::fs::write(target, peaks).map_err(|e| e.to_string())
}

macro_rules! native {
    ($name:ident) => {
        concat!("Java_io_github_muhammadhanzala103_sadaa_engine_Native_", stringify!($name))
    };
}

#[export_name = native!(opusVersion)]
pub extern "system" fn opus_version<'l>(env: JNIEnv<'l>, _: JClass<'l>) -> JObject<'l> {
    env.new_string(crate::opus::version()).map(Into::into).unwrap_or_default()
}

/// `original` may be null.
#[export_name = native!(recorderCreate)]
pub extern "system" fn recorder_create<'l>(
    mut env: JNIEnv<'l>,
    _: JClass<'l>,
    config: JString<'l>,
    target: JString<'l>,
    original: JString<'l>,
) -> jlong {
    guard(&mut env, |env| {
        let config: RecordConfig = json(env, &config)?;
        let target = path(env, &target)?;
        let original = if original.is_null() { None } else { Some(path(env, &original)?) };
        Recorder::create(config, &target, original.as_deref()).map(open_handle)
    })
}

/// `status`: input peak and average, output peak and average (dB), clipped samples, reduction (dB), music (0 or 1).
/// Returns the length so far in frames.
#[export_name = native!(recorderWrite)]
pub extern "system" fn recorder_write<'l>(
    mut env: JNIEnv<'l>,
    _: JClass<'l>,
    handle: jlong,
    samples: JFloatArray<'l>,
    count: jint,
    status: JFloatArray<'l>,
) -> jlong {
    guard(&mut env, |env| {
        let available = env.get_array_length(&samples).map_err(|e| e.to_string())?;
        let mut sound = vec![0f32; count.clamp(0, available) as usize];
        env.get_float_array_region(&samples, 0, &mut sound).map_err(|e| e.to_string())?;
        let s = unsafe { with(handle, |r: &mut Recorder| r.write(&sound)) }?;
        let values = [
            s.input.peak_db(),
            s.input.rms_db(),
            s.output.peak_db(),
            s.output.rms_db(),
            s.input.clipped as f32,
            s.reduction_db,
            s.music as u8 as f32,
        ];
        env.set_float_array_region(&status, 0, &values).map_err(|e| e.to_string())?;
        Ok(s.frames as jlong)
    })
}

#[export_name = native!(recorderBytes)]
pub extern "system" fn recorder_bytes<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, handle: jlong) -> jlong {
    guard(&mut env, |_| unsafe { with(handle, |r: &mut Recorder| Ok(r.status().bytes as jlong)) })
}

#[export_name = native!(recorderSetFilters)]
pub extern "system" fn recorder_set_filters<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, handle: jlong, filters: JString<'l>) {
    guard(&mut env, |env| {
        let filters: Vec<FilterConfig> = json(env, &filters)?;
        unsafe {
            with(handle, |r: &mut Recorder| {
                r.set_filters(&filters);
                Ok(())
            })
        }
    })
}

/// Returns the length in milliseconds. The handle is closed, also when this fails.
#[export_name = native!(recorderFinish)]
pub extern "system" fn recorder_finish<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, handle: jlong, waveform: JString<'l>) -> jlong {
    guard(&mut env, |env| {
        let recorder: Recorder = unsafe { close(handle) }?;
        let (frames, peaks) = recorder.finish()?;
        save_waveform(&peaks, &path(env, &waveform)?)?;
        Ok(frames_to_ms(frames) as jlong)
    })
}

/// Rescues a recording that was never closed. Returns its length in milliseconds, 0 when nothing is in it.
#[export_name = native!(repair)]
pub extern "system" fn repair<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, file: JString<'l>) -> jlong {
    guard(&mut env, |env| {
        let mut file = File::options().read(true).write(true).open(path(env, &file)?).map_err(|e| e.to_string())?;
        let frames = ogg::repair(&mut file).map_err(|e| e.to_string())?;
        Ok(frames_to_ms(frames.unwrap_or(0)) as jlong)
    })
}

/// Checks a file, draws its waveform and returns the length in milliseconds.
#[export_name = native!(analyze)]
pub extern "system" fn analyze<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, file: JString<'l>, waveform: JString<'l>) -> jlong {
    guard(&mut env, |env| {
        let (frames, peaks) = player::waveform(&path(env, &file)?)?;
        save_waveform(&peaks, &path(env, &waveform)?)?;
        Ok(frames_to_ms(frames) as jlong)
    })
}

/// Cuts out one part without encoding again. Returns its length in milliseconds.
#[export_name = native!(copyPart)]
pub extern "system" fn copy_part<'l>(
    mut env: JNIEnv<'l>,
    _: JClass<'l>,
    source: JString<'l>,
    target: JString<'l>,
    start_ms: jlong,
    end_ms: jlong,
    title: JString<'l>,
) -> jlong {
    guard(&mut env, |env| {
        let source = File::open(path(env, &source)?).map_err(|e| e.to_string())?;
        let target = File::create(path(env, &target)?).map_err(|e| e.to_string())?;
        let title = text(env, &title)?;
        let (from, to) = (crate::ms_to_frames(start_ms.max(0) as u64), crate::ms_to_frames(end_ms.max(0) as u64));
        let frames = ogg::copy_part(source, target, from, to, crate::opus::version(), &[("TITLE", &title)]).map_err(|e| e.to_string())?;
        Ok(frames_to_ms(frames) as jlong)
    })
}

/// `listener` is a `Native.Progress`: called with 0 to 1, stops the work by returning false.
#[export_name = native!(render)]
pub extern "system" fn render_job<'l>(
    mut env: JNIEnv<'l>,
    _: JClass<'l>,
    job: JString<'l>,
    target: JString<'l>,
    waveform: JString<'l>,
    listener: JObject<'l>,
) -> jlong {
    guard(&mut env, |env| {
        let job: RenderJob = json(env, &job)?;
        let target = path(env, &target)?;
        let waveform = path(env, &waveform)?;
        let mut told = -1f32;
        let (frames, peaks) = render(job, &target, |part| {
            // A hundred messages are enough.
            if part - told < 0.01 {
                return true;
            }
            told = part;
            env.call_method(&listener, "onProgress", "(F)Z", &[part.into()]).and_then(|v| v.z()).unwrap_or(false)
        })?;
        save_waveform(&peaks, &waveform)?;
        Ok(frames_to_ms(frames) as jlong)
    })
}

#[export_name = native!(playerOpen)]
pub extern "system" fn player_open<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, file: JString<'l>) -> jlong {
    guard(&mut env, |env| Player::open(&path(env, &file)?).map(open_handle))
}

#[export_name = native!(playerChannels)]
pub extern "system" fn player_channels<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, handle: jlong) -> jint {
    guard(&mut env, |_| unsafe { with(handle, |p: &mut Player| Ok(p.channels() as jint)) })
}

#[export_name = native!(playerLengthMs)]
pub extern "system" fn player_length<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, handle: jlong) -> jlong {
    guard(&mut env, |_| unsafe { with(handle, |p: &mut Player| Ok(frames_to_ms(p.length()) as jlong)) })
}

#[export_name = native!(playerPositionMs)]
pub extern "system" fn player_position<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, handle: jlong) -> jlong {
    guard(&mut env, |_| unsafe { with(handle, |p: &mut Player| Ok(frames_to_ms(p.position()) as jlong)) })
}

#[export_name = native!(playerSeek)]
pub extern "system" fn player_seek<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, handle: jlong, ms: jlong) {
    guard(&mut env, |_| unsafe { with(handle, |p: &mut Player| p.seek(crate::ms_to_frames(ms.max(0) as u64))) })
}

#[export_name = native!(playerSetFilters)]
pub extern "system" fn player_set_filters<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, handle: jlong, filters: JString<'l>) {
    guard(&mut env, |env| {
        let filters: Vec<FilterConfig> = json(env, &filters)?;
        unsafe {
            with(handle, |p: &mut Player| {
                p.set_filters(&filters);
                Ok(())
            })
        }
    })
}

/// Fills the array and returns the number of samples (not frames) in it, 0 at the end.
#[export_name = native!(playerRead)]
pub extern "system" fn player_read<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, handle: jlong, out: JFloatArray<'l>) -> jint {
    guard(&mut env, |env| {
        let len = env.get_array_length(&out).map_err(|e| e.to_string())? as usize;
        let mut sound = vec![0f32; len];
        let samples = unsafe { with(handle, |p: &mut Player| Ok(p.read(&mut sound)? * p.channels())) }?;
        env.set_float_array_region(&out, 0, &sound[..samples]).map_err(|e| e.to_string())?;
        Ok(samples as jint)
    })
}

#[export_name = native!(playerClose)]
pub extern "system" fn player_close<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, handle: jlong) {
    guard(&mut env, |_| unsafe { close::<Player>(handle) }.map(drop))
}

/// Lowers a picture of a sound to `bars` columns; keeps the highest peak of each.
#[export_name = native!(shrinkWaveform)]
pub extern "system" fn shrink_waveform<'l>(
    mut env: JNIEnv<'l>,
    _: JClass<'l>,
    peaks: JByteArray<'l>,
    bars: jint,
    out: JFloatArray<'l>,
) -> jboolean {
    guard(&mut env, |env| {
        let peaks = env.convert_byte_array(&peaks).map_err(|e| e.to_string())?;
        let bars = bars.max(1) as usize;
        let values: Vec<jfloat> = (0..bars)
            .map(|i| {
                let from = i * peaks.len() / bars;
                let to = ((i + 1) * peaks.len() / bars).max(from + 1).min(peaks.len());
                peaks.get(from..to).and_then(|p| p.iter().max()).map_or(0.0, |&p| p as f32 / 255.0)
            })
            .collect();
        env.set_float_array_region(&out, 0, &values).map_err(|e| e.to_string())?;
        Ok(1)
    })
}
