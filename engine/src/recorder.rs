//! From the microphone to the file: filters, encoder and writer in one piece.

use crate::{
    config::{EncoderConfig, FilterConfig, RecordConfig, Signal},
    dsp::{AutoChain, Chain, Filter},
    meter::Level,
    ogg::{OggWriter, OpusHead},
    opus::{version, Encoder},
    waveform::Waveform,
    BLOCK,
};
use std::{fs::File, path::Path, sync::mpsc, thread::JoinHandle, time::Duration};

/// Encodes sound into one file.
pub struct FileEncoder {
    encoder: Encoder,
    writer: OggWriter,
    pending: Vec<f32>,
    pre_skip: u64,
    /// Samples per channel that were given in, without the padding at the end.
    frames: u64,
    /// Once the end is known, no packet that lies wholly behind it is written.
    end: u64,
    safety: Option<SafetyThread>,
}

impl FileEncoder {
    /// `delay`: frames of silence that the filters put before the sound; players will skip them.
    pub fn create(path: &Path, config: &EncoderConfig, delay: usize) -> Result<Self, String> {
        let encoder = Encoder::new(config)?;
        let pre_skip = encoder.lookahead() + delay;
        let head = OpusHead { channels: config.channels as u8, pre_skip: pre_skip as u16, input_rate: config.sample_rate, gain: 0 };
        let file = File::create(path).map_err(|e| e.to_string())?;
        let safety = file.try_clone().ok().map(SafetyThread::start);
        let writer =
            OggWriter::new(file, &head, version(), &[("TITLE", &config.title), ("ENCODER", concat!("Sadaa ", env!("CARGO_PKG_VERSION")))])
                .map_err(|e| e.to_string())?;
        Ok(Self { encoder, writer, pending: Vec::new(), pre_skip: pre_skip as u64, frames: 0, end: u64::MAX, safety })
    }

    pub fn write(&mut self, samples: &[f32]) -> Result<(), String> {
        self.frames += (samples.len() / self.encoder.channels) as u64;
        self.push(samples)
    }

    fn push(&mut self, samples: &[f32]) -> Result<(), String> {
        self.pending.extend_from_slice(samples);
        let frames = self.encoder.frames;
        let size = frames * self.encoder.channels;
        let mut used = 0;
        while self.pending.len() - used >= size && self.writer.position() < self.end {
            let packet = self.encoder.encode(&self.pending[used..used + size])?;
            self.writer.packet(packet, frames as u64).map_err(|e| e.to_string())?;
            used += size;
        }
        self.pending.drain(..used);
        Ok(())
    }

    pub fn set_bitrate(&self, bitrate: u32) {
        self.encoder.set_bitrate(bitrate);
    }

    pub fn bytes(&self) -> u64 {
        self.writer.bytes
    }

    /// Says how long the sound is; what is written after that only pushes it out of filters and encoder.
    pub fn set_length(&mut self, frames: u64) {
        self.end = frames + self.pre_skip;
    }

    /// Closes the file; it then holds exactly `frames` samples per channel.
    pub fn finish(mut self, frames: u64) -> Result<(), String> {
        self.set_length(frames);
        // What is still inside the encoder comes out by pushing silence behind it.
        let missing = self.end.saturating_sub(self.frames) + self.encoder.frames as u64;
        self.push(&vec![0.0; missing as usize * self.encoder.channels])?;
        drop(self.safety.take());
        self.writer.finish(self.end).map_err(|e| e.to_string()).map(|_| ())
    }
}

/// Tells the storage every five seconds to really write, away from the thread that must keep up with the microphone.
struct SafetyThread {
    stop: Option<mpsc::Sender<()>>,
    thread: Option<JoinHandle<()>>,
}

impl SafetyThread {
    fn start(file: File) -> Self {
        let (stop, stopped) = mpsc::channel::<()>();
        let thread = std::thread::spawn(move || {
            while let Err(mpsc::RecvTimeoutError::Timeout) = stopped.recv_timeout(Duration::from_secs(5)) {
                let _ = file.sync_data();
            }
        });
        Self { stop: Some(stop), thread: Some(thread) }
    }
}

impl Drop for SafetyThread {
    fn drop(&mut self) {
        self.stop.take();
        if let Some(t) = self.thread.take() {
            let _ = t.join();
        }
    }
}

enum Processing {
    Auto(Box<AutoChain>),
    Manual(Chain),
}

/// What the screen shows while recording.
#[derive(Clone, Copy, Debug, Default)]
pub struct Status {
    pub input: Level,
    pub output: Level,
    pub reduction_db: f32,
    pub music: bool,
    pub frames: u64,
    pub bytes: u64,
}

pub struct Recorder {
    config: EncoderConfig,
    processing: Processing,
    /// Delay with which the file was started; the filters may change later.
    delay: usize,
    clean: FileEncoder,
    original: Option<FileEncoder>,
    block: Vec<f32>,
    frames: u64,
    waveform: Waveform,
    status: Status,
}

impl Recorder {
    /// Bitrate that automatic mode uses for music.
    const MUSIC_BITRATE: u32 = 64_000;

    pub fn create(config: RecordConfig, path: &Path, original: Option<&Path>) -> Result<Self, String> {
        let encoder = config.encoder.sanitized();
        let processing = if config.auto {
            Processing::Auto(Box::new(AutoChain::new(encoder.channels)))
        } else {
            Processing::Manual(Chain::new(&config.filters, encoder.channels))
        };
        let delay = match &processing {
            Processing::Auto(a) => a.latency(),
            Processing::Manual(c) => c.latency(),
        };
        let original_config = EncoderConfig { signal: Signal::Auto, ..encoder.clone() };
        Ok(Self {
            clean: FileEncoder::create(path, &encoder, delay)?,
            original: original.map(|p| FileEncoder::create(p, &original_config, 0)).transpose()?,
            config: encoder,
            processing,
            delay,
            block: Vec::new(),
            frames: 0,
            waveform: Waveform::default(),
            status: Status::default(),
        })
    }

    /// Changes the filters while the recording goes on.
    pub fn set_filters(&mut self, filters: &[FilterConfig]) {
        self.processing = Processing::Manual(Chain::new(filters, self.config.channels));
        self.clean.set_bitrate(self.config.bitrate);
    }

    /// Takes any number of samples and returns the levels since the last call.
    pub fn write(&mut self, samples: &[f32]) -> Result<Status, String> {
        let channels = self.config.channels;
        let mut seen = Status { frames: 0, bytes: 0, ..Default::default() };
        self.block.extend_from_slice(samples);
        let size = BLOCK * channels;
        let mut rest = std::mem::take(&mut self.block);
        let whole = rest.len() / size * size;
        for block in rest[..whole].chunks_exact_mut(size) {
            self.process(block, &mut seen)?;
        }
        rest.drain(..whole);
        self.block = rest;
        seen.frames = self.frames;
        seen.bytes = self.clean.bytes() + self.original.as_ref().map_or(0, |o| o.bytes());
        self.status = seen;
        Ok(seen)
    }

    fn process(&mut self, block: &mut [f32], seen: &mut Status) -> Result<(), String> {
        let channels = self.config.channels;
        block.iter_mut().filter(|s| !s.is_finite()).for_each(|s| *s = 0.0);
        let input = Level::of(block);
        if let Some(original) = &mut self.original {
            original.write(block)?;
        }
        let reduction = match &mut self.processing {
            Processing::Auto(auto) => {
                let before = auto.is_music();
                auto.process(block, channels);
                if auto.is_music() != before {
                    let rate = if before { self.config.bitrate } else { self.config.bitrate.max(Self::MUSIC_BITRATE) };
                    self.clean.set_bitrate(rate);
                }
                seen.music = auto.is_music();
                auto.reduction_db()
            }
            Processing::Manual(chain) => {
                chain.process(block, channels);
                chain.reduction_db()
            }
        };
        self.waveform.push(block, channels);
        self.clean.write(block)?;
        self.frames += (block.len() / channels) as u64;
        let output = Level::of(block);
        seen.input = join(seen.input, input);
        seen.output = join(seen.output, output);
        seen.reduction_db = seen.reduction_db.min(reduction);
        Ok(())
    }

    pub fn status(&self) -> Status {
        self.status
    }

    /// Closes the files and returns the length in frames and the picture of the sound.
    pub fn finish(mut self) -> Result<(u64, Vec<u8>), String> {
        let channels = self.config.channels;
        let given = self.frames + (self.block.len() / channels) as u64;
        // The last sound is still inside the filters: push it out with silence.
        let filled = (self.block.len() / channels) as u64;
        let tail = (filled + self.delay as u64).next_multiple_of(BLOCK as u64);
        self.clean.set_length(given);
        if let Some(original) = &mut self.original {
            original.set_length(given);
        }
        let silence = vec![0.0; (tail - filled) as usize * channels];
        if !silence.is_empty() {
            self.write(&silence)?;
        }
        if let Some(original) = self.original {
            original.finish(given)?;
        }
        self.clean.finish(given)?;
        Ok((given, self.waveform.finish()))
    }
}

fn join(a: Level, b: Level) -> Level {
    Level { peak: a.peak.max(b.peak), rms: a.rms.max(b.rms), clipped: a.clipped + b.clipped }
}
