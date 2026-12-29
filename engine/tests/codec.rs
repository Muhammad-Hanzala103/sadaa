//! Records, plays, rescues and edits real Opus files.
//! With SADAA_KEEP set to a folder, the files stay there for other programs to check.
#![cfg(feature = "codec")]

use sadaa_engine::{
    config::{EncoderConfig, FilterConfig, RateMode, RecordConfig, Signal},
    db_to_gain,
    edit::{render, Loudness, Part, RenderJob, TARGET_LOUDNESS},
    gain_to_db,
    meter::Level,
    ogg,
    player::{self, Player},
    recorder::Recorder,
};
use std::{
    f32::consts::TAU,
    fs::File,
    path::{Path, PathBuf},
};

fn file(name: &str) -> PathBuf {
    let folder = std::env::var_os("SADAA_KEEP").map(PathBuf::from).unwrap_or_else(std::env::temp_dir);
    std::fs::create_dir_all(&folder).unwrap();
    folder.join(format!("sadaa-{name}.opus"))
}

fn random(seed: &mut u64) -> f32 {
    *seed ^= *seed << 13;
    *seed ^= *seed >> 7;
    *seed ^= *seed << 17;
    (*seed >> 40) as f32 / (1u64 << 23) as f32 - 1.0
}

/// Something with the shape of speech: a gliding voice with overtones in syllables, hisses and pauses.
fn speech(seconds: usize) -> Vec<f32> {
    let mut seed = 0x9e37_79b9_7f4a_7c15u64;
    let mut phase = 0f32;
    (0..seconds * 48_000)
        .map(|i| {
            let t = i as f32 / 48_000.0;
            let syllable = (TAU * 3.7 * t).sin().max(0.0).powf(0.6);
            let pause = if (t / 2.6).fract() > 0.8 { 0.0 } else { 1.0 };
            phase += (120.0 + 25.0 * (TAU * 0.45 * t).sin()) / 48_000.0;
            phase = phase.fract();
            let shape = 0.5 + 0.5 * (TAU * 1.3 * t).sin();
            let voice: f32 = (1..24)
                .map(|n| {
                    let hz = 125.0 * n as f32;
                    let formant = (-((hz - 500.0 - 300.0 * shape) / 250.0).powi(2)).exp()
                        + 0.5 * (-((hz - 1500.0 + 500.0 * shape) / 350.0).powi(2)).exp()
                        + 0.05;
                    formant * (TAU * phase * n as f32).sin()
                })
                .sum();
            let hiss = if (t * 1.9).fract() > 0.9 { 0.25 * random(&mut seed) } else { 0.0 };
            0.13 * pause * (syllable * voice + hiss) + 0.0005 * random(&mut seed)
        })
        .collect()
}

fn music(seconds: usize) -> Vec<f32> {
    let notes = [[262.0, 330.0, 392.0, 1046.0], [220.0, 277.0, 330.0, 880.0], [175.0, 220.0, 262.0, 1397.0]];
    (0..seconds * 48_000)
        .map(|i| {
            let t = i as f32 / 48_000.0;
            let chord = notes[(t / 1.5) as usize % 3];
            chord.iter().map(|hz| 0.09 * ((TAU * hz * t).sin() + 0.4 * (TAU * hz * 2.0 * t).sin() + 0.2 * (TAU * hz * 3.0 * t).sin())).sum()
        })
        .collect()
}

fn encoder(bitrate: u32) -> EncoderConfig {
    EncoderConfig { bitrate, title: "Test".into(), ..Default::default() }
}

fn plain(bitrate: u32) -> RecordConfig {
    RecordConfig { encoder: encoder(bitrate), ..Default::default() }
}

/// Records in pieces of 20 ms, as the phone delivers them. Returns the length and the file.
fn record(name: &str, config: RecordConfig, sound: &[f32]) -> (u64, PathBuf) {
    let path = file(name);
    let channels = config.encoder.channels;
    let mut recorder = Recorder::create(config, &path, None).unwrap();
    for piece in sound.chunks(961 * channels) {
        recorder.write(piece).unwrap();
    }
    (recorder.finish().unwrap().0, path)
}

fn play(path: &Path) -> Vec<f32> {
    let mut player = Player::open(path).unwrap();
    let mut out = vec![0.0; player.length() as usize * player.channels() + 10_000];
    let frames = player.read(&mut out).unwrap();
    assert_eq!(frames as u64, player.length());
    out.truncate(frames * player.channels());
    out
}

/// How far `b` lies behind `a`, in samples.
fn delay(a: &[f32], b: &[f32]) -> i64 {
    let score = |d: i64| -> f32 { (40_000..88_000usize).map(|i| a[i] * b[(i as i64 + d) as usize]).sum() };
    (-1_500..=1_500).max_by(|x, y| score(*x).total_cmp(&score(*y))).unwrap()
}

#[test]
fn length_is_exact_and_nothing_is_shifted() {
    let sound = speech(4);
    for (name, frame_ms, cut) in [("exact20", 20, 0), ("exact40", 40, 7), ("exact60", 60, 4_001), ("exact10", 10, 481)] {
        let mut config = plain(64_000);
        config.encoder.frame_ms = frame_ms;
        let part = &sound[..sound.len() - cut];
        let (frames, path) = record(name, config, part);
        assert_eq!(frames as usize, part.len());
        let out = play(&path);
        assert_eq!(out.len(), part.len(), "{name}");
        assert_eq!(delay(part, &out), 0, "{name}");
    }
    let filters = ["steady", "noise", "limiter"].map(|k| FilterConfig::new(k, &[("reductionDb", 3.0)]));
    let (_, path) = record("filtered", RecordConfig { filters: filters.into(), ..plain(64_000) }, &sound);
    let out = play(&path);
    assert_eq!(out.len(), sound.len());
    assert!(delay(&sound, &out).abs() <= 3, "the delay of the filters is taken out: {}", delay(&sound, &out));
}

#[test]
fn three_hours_stay_small() {
    let sound = speech(60);
    for (bitrate, limit_mb) in [(14_000, 20.5), (16_000, 23.0), (24_000, 34.5)] {
        let (_, path) = record(&format!("size{bitrate}"), plain(bitrate), &sound);
        let megabytes = std::fs::metadata(&path).unwrap().len() as f64 * 180.0 / 1e6;
        println!("{bitrate} bit/s: {megabytes:.1} MB for three hours");
        assert!(megabytes < limit_mb, "{bitrate}: {megabytes}");
    }
}

#[test]
fn modes_and_ranges_work() {
    let sound = speech(2);
    let stereo: Vec<f32> = sound.iter().flat_map(|s| [*s, -*s * 0.5]).collect();
    for rate in [8_000, 12_000, 16_000, 24_000, 48_000] {
        for (mode, channels, bitrate) in [(RateMode::Vbr, 1, 6_000), (RateMode::Cvbr, 2, 96_000), (RateMode::Cbr, 2, 510_000)] {
            let config = RecordConfig {
                encoder: EncoderConfig {
                    bitrate,
                    mode,
                    channels,
                    sample_rate: rate,
                    signal: Signal::Voice,
                    dtx: true,
                    ..Default::default()
                },
                ..Default::default()
            };
            let input = if channels == 1 { &sound } else { &stereo };
            let (frames, path) = record(&format!("mode-{rate}-{channels}-{bitrate}"), config, input);
            assert_eq!(play(&path).len(), frames as usize * channels);
        }
    }
}

#[test]
fn automatic_mode_cleans_speech_and_spares_music() {
    let mut seed = 7;
    let noisy: Vec<f32> = speech(30).iter().map(|s| s * 0.3 + db_to_gain(-48.0) * random(&mut seed)).collect();
    let auto = |bitrate| RecordConfig { auto: true, ..plain(bitrate) };
    let (_, path) = record("auto-speech", auto(16_000), &noisy);
    let out = play(&path);
    // The pause between 25 and 26 seconds lies at 25.48 to 26.0.
    let pause = |s: &[f32]| Level::of(&s[25_650 * 48..25_950 * 48]).rms_db();
    println!("pause: {} before, {} after", pause(&noisy), pause(&out));
    assert!(pause(&out) < pause(&noisy) - 12.0);
    let all = |s: &[f32]| Level::of(&s[20 * 48_000..25 * 48_000]).rms_db();
    println!("voice: {} before, {} after", all(&noisy), all(&out));
    assert!(all(&out) > all(&noisy), "a quiet voice becomes louder");

    assert!(std::fs::metadata(&path).unwrap().len() < 90_000, "speech keeps the small bitrate");

    let tune = music(30);
    let (_, path) = record("auto-music", auto(16_000), &tune);
    let out = play(&path);
    let change = all(&out) - all(&tune);
    println!("music: {change} dB");
    assert!(change.abs() < 3.0, "music keeps its volume: {change}");
}

#[test]
fn seeking_gives_the_same_sound() {
    let (_, path) = record("seek", plain(48_000), &speech(20));
    let all = play(&path);
    let mut player = Player::open(&path).unwrap();
    for at in [0u64, 1_234, 480_000, 900_001, 15_000] {
        player.seek(at).unwrap();
        assert_eq!(player.position(), at);
        let mut part = vec![0.0; 9_600];
        assert_eq!(player.read(&mut part).unwrap(), 9_600);
        assert_eq!(player.position(), at + 9_600);
        let error: Vec<f32> = part.iter().zip(&all[at as usize..]).map(|(a, b)| a - b).collect();
        assert!(Level::of(&error).rms < 0.01, "{at}: {}", Level::of(&error).rms);
    }
    player.seek(u64::MAX / 2).unwrap();
    assert_eq!(player.read(&mut [0.0; 100]).unwrap(), 0);
}

#[test]
fn a_crash_costs_one_second_at_most() {
    let path = file("crash");
    let sound = speech(10);
    let mut recorder = Recorder::create(plain(24_000), &path, None).unwrap();
    recorder.write(&sound).unwrap();
    // The app is gone without a word.
    std::mem::forget(recorder);
    let mut handle = File::options().read(true).write(true).open(&path).unwrap();
    let frames = ogg::repair(&mut handle).unwrap().unwrap();
    println!("{} of 10 seconds rescued", frames as f32 / 48_000.0);
    assert!(frames > 9 * 48_000 - 3_000);
    assert_eq!(play(&path).len(), frames as usize);
}

#[test]
fn filters_and_original_in_one_go() {
    let (clean, original) = (file("clean"), file("original"));
    let config = RecordConfig { filters: vec![FilterConfig::new("gain", &[("gainDb", -20.0)])], ..plain(64_000) };
    let mut recorder = Recorder::create(config, &clean, Some(&original)).unwrap();
    let sound = speech(3);
    let status = recorder.write(&sound[..96_000]).unwrap();
    assert!((gain_to_db(status.input.peak) - gain_to_db(status.output.peak) - 20.0).abs() < 0.1);
    recorder.set_filters(&[]);
    recorder.write(&sound[96_000..]).unwrap();
    recorder.finish().unwrap();
    let (clean, original) = (play(&clean), play(&original));
    assert_eq!((clean.len(), original.len()), (sound.len(), sound.len()));
    let level = |s: &[f32], from: usize| Level::of(&s[from..from + 30_000]).rms_db();
    assert!((level(&original, 40_000) - level(&clean, 40_000) - 20.0).abs() < 1.0);
    assert!((level(&original, 100_000) - level(&clean, 100_000)).abs() < 1.0);
}

#[test]
fn trimming_loses_nothing() {
    let (_, path) = record("source", plain(32_000), &speech(20));
    let all = play(&path);
    let target = file("trimmed");
    let length = ogg::copy_part(File::open(&path).unwrap(), File::create(&target).unwrap(), 240_000, 600_123, "test", &[]).unwrap();
    assert_eq!(length, 360_123);
    let part = play(&target);
    assert_eq!(part.len(), 360_123);
    let error: Vec<f32> = part.iter().zip(&all[240_000..]).map(|(a, b)| a - b).collect();
    assert!(Level::of(&error).rms < 0.003, "{}", Level::of(&error).rms);
}

#[test]
fn joining_fading_and_loudness() {
    let quiet: Vec<f32> = speech(12).iter().map(|s| s * 0.1).collect();
    let (_, mono) = record("edit-mono", plain(64_000), &quiet);
    let mut config = plain(96_000);
    config.encoder.channels = 2;
    let stereo: Vec<f32> = music(6).iter().flat_map(|s| [*s, *s]).collect();
    let (_, stereo) = record("edit-stereo", config, &stereo);

    let part = |path: &PathBuf, start_ms, end_ms| Part { path: path.clone(), start_ms, end_ms };
    let job = RenderJob {
        parts: vec![part(&mono, 1_000, Some(3_000)), part(&stereo, 0, Some(1_500)), part(&mono, 9_000, None)],
        fade_in_ms: 500,
        fade_out_ms: 1_000,
        encoder: encoder(64_000),
        ..Default::default()
    };
    let target = file("joined");
    let mut last = 0.0;
    let (frames, peaks) = render(job, &target, |p| {
        assert!(p >= last && p <= 1.0);
        last = p;
        true
    })
    .unwrap();
    assert_eq!(frames, (2_000 + 1_500 + 3_000) * 48);
    assert_eq!(peaks.len(), 66, "65 and the silence that pushes the end out");
    let out = play(&target);
    assert_eq!(out.len() as u64, frames);
    assert!(Level::of(&out[..480]).rms < 0.01 && Level::of(&out[out.len() - 480..]).rms < 0.01);

    let job = RenderJob { parts: vec![part(&mono, 0, None)], normalize: true, encoder: encoder(64_000), ..Default::default() };
    let target = file("loud");
    let (frames, _) = render(job, &target, |_| true).unwrap();
    assert_eq!(frames, 12 * 48_000);
    let mut loudness = Loudness::new(1);
    loudness.push(&play(&target));
    let measured = loudness.result().unwrap();
    println!("loudness {measured} LUFS");
    // The limiter takes a little away from sound with such high peaks.
    assert!((measured - TARGET_LOUDNESS).abs() < 1.5, "{measured}");

    let job = RenderJob { parts: vec![part(&mono, 0, None)], encoder: encoder(64_000), ..Default::default() };
    let target = file("stopped");
    assert!(render(job, &target, |p| p < 0.3).is_err());
    assert!(!target.exists(), "a stopped job leaves nothing behind");
    assert!(render(RenderJob { parts: vec![part(&mono, 50_000, None)], ..Default::default() }, &target, |_| true).is_err());
}

#[test]
fn loudness_matches_the_standard() {
    // EBU Tech 3341, case 1: a stereo tone of 1 kHz at -23 dBFS measures -23 LUFS.
    let gain = db_to_gain(-23.0);
    let tone: Vec<f32> = (0..20 * 48_000).flat_map(|i| [gain * (TAU * 1000.0 * i as f32 / 48_000.0).sin(); 2]).collect();
    let mut loudness = Loudness::new(2);
    loudness.push(&tone);
    let measured = loudness.result().unwrap();
    assert!((measured + 23.0).abs() < 0.1, "{measured}");
    assert!(Loudness::new(1).result().is_none());
}

#[test]
fn waveform_of_a_foreign_file() {
    let (frames, path) = record("wave", plain(24_000), &speech(5));
    let (length, peaks) = player::waveform(&path).unwrap();
    assert_eq!((length, peaks.len()), (frames, 50));
    assert!(peaks.iter().any(|&p| p > 150));
    std::fs::write(file("broken"), b"not a recording").unwrap();
    assert!(player::waveform(&file("broken")).is_err());
}

/// Measures time, so it must run alone, best on a phone: `cargo test --release -- --ignored`.
#[test]
#[ignore = "needs a computer or phone that does nothing else"]
fn fast_enough_for_small_phones() {
    let sound = speech(20);
    let all = ["lowCut", "hum", "steady", "noise", "gate", "expander", "upward", "compressor", "eq", "level", "limiter"];
    let config = RecordConfig { filters: all.map(|k| FilterConfig::new(k, &[])).into(), ..plain(24_000) };
    let speed = |name: &str, config: RecordConfig| {
        let start = std::time::Instant::now();
        record("speed", config, &sound);
        let factor = 20.0 / start.elapsed().as_secs_f32();
        println!("{name}: {factor:.0} times faster than real time");
        factor
    };
    speed("no filter", plain(24_000));
    speed("automatic", RecordConfig { auto: true, ..plain(16_000) });
    assert!(speed("every filter at once", config) > 10.0);
}
