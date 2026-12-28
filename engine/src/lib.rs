//! Audio engine of Sadaa.
//!
//! Everything runs at 48 kHz with interleaved `f32` samples in blocks of 10 ms ([`BLOCK`] frames).

pub mod config;
pub mod dsp;
pub mod meter;
pub mod ogg;
pub mod waveform;

#[cfg(feature = "codec")]
pub mod edit;
#[cfg(feature = "codec")]
mod jni_api;
#[cfg(feature = "codec")]
pub mod opus;
#[cfg(feature = "codec")]
pub mod player;
#[cfg(feature = "codec")]
pub mod recorder;

pub const SAMPLE_RATE: usize = 48_000;
/// Frames in one processing block: 10 ms.
pub const BLOCK: usize = 480;

pub fn db_to_gain(db: f32) -> f32 {
    10f32.powf(db / 20.0)
}

/// Silence is reported as -120 dB, never as minus infinity.
pub fn gain_to_db(gain: f32) -> f32 {
    20.0 * gain.abs().max(1e-6).log10()
}

pub fn ms_to_frames(ms: u64) -> u64 {
    ms * SAMPLE_RATE as u64 / 1000
}

pub fn frames_to_ms(frames: u64) -> u64 {
    frames * 1000 / SAMPLE_RATE as u64
}
