//! Settings as they arrive from the app, as JSON. Every value is clamped, so no setting can break the engine.

use serde::Deserialize;
use std::collections::HashMap;

#[derive(Clone, Copy, Debug, Default, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum RateMode {
    /// Bits go where the sound needs them. Best quality for the size.
    #[default]
    Vbr,
    /// Like VBR, but kept close to the average.
    Cvbr,
    /// Every packet has the same size.
    Cbr,
}

#[derive(Clone, Copy, Debug, Default, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum Signal {
    #[default]
    Auto,
    Voice,
    Music,
}

#[derive(Clone, Debug, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct EncoderConfig {
    pub bitrate: u32,
    pub mode: RateMode,
    pub channels: usize,
    /// 8000, 12000, 16000, 24000 or 48000: the sample rate whose sound range is kept.
    pub sample_rate: u32,
    pub complexity: i32,
    pub frame_ms: usize,
    pub signal: Signal,
    /// Almost no data while nobody speaks.
    pub dtx: bool,
    pub title: String,
}

impl Default for EncoderConfig {
    fn default() -> Self {
        Self {
            bitrate: 24_000,
            mode: RateMode::Vbr,
            channels: 1,
            sample_rate: 48_000,
            complexity: 10,
            frame_ms: 20,
            signal: Signal::Auto,
            dtx: false,
            title: String::new(),
        }
    }
}

impl EncoderConfig {
    pub fn sanitized(mut self) -> Self {
        self.channels = self.channels.clamp(1, 2);
        self.bitrate = self.bitrate.clamp(6_000, 510_000);
        self.complexity = self.complexity.clamp(0, 10);
        if ![10, 20, 40, 60].contains(&self.frame_ms) {
            self.frame_ms = 20;
        }
        if ![8_000, 12_000, 16_000, 24_000, 48_000].contains(&self.sample_rate) {
            self.sample_rate = 48_000;
        }
        self
    }
}

#[derive(Clone, Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct FilterConfig {
    #[serde(rename = "type")]
    pub kind: String,
    #[serde(default = "yes")]
    pub enabled: bool,
    #[serde(default)]
    pub params: HashMap<String, f32>,
}

impl FilterConfig {
    pub fn new(kind: &str, params: &[(&str, f32)]) -> Self {
        Self { kind: kind.into(), enabled: true, params: params.iter().map(|(k, v)| (k.to_string(), *v)).collect() }
    }

    pub fn get(&self, key: &str, default: f32, min: f32, max: f32) -> f32 {
        self.params.get(key).copied().filter(|v| v.is_finite()).unwrap_or(default).clamp(min, max)
    }
}

#[derive(Clone, Debug, Default, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct RecordConfig {
    pub encoder: EncoderConfig,
    pub filters: Vec<FilterConfig>,
    /// The engine listens and sets noise reduction, level and bitrate by itself; `filters` is ignored.
    pub auto: bool,
}

fn yes() -> bool {
    true
}
