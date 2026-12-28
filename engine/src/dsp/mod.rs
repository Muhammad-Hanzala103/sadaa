//! The filters. Each works in place on one block of 10 ms.

mod auto;
mod biquad;
mod dynamics;
mod noise;
mod steady;

pub use auto::AutoChain;
pub use biquad::Biquad;
pub use dynamics::{AutoLevel, Compressor, Expander, Gate, Limiter, UpwardCompressor};
pub use noise::NoiseReduction;
pub use steady::SteadyNoise;

use crate::{config::FilterConfig, db_to_gain, BLOCK};

pub trait Filter: Send {
    /// `samples` holds [`BLOCK`] frames, interleaved.
    fn process(&mut self, samples: &mut [f32], channels: usize);

    /// Frames by which the sound comes out later than it went in.
    fn latency(&self) -> usize {
        0
    }

    /// Strongest lowering of the volume in the last block, in dB (zero or negative).
    fn reduction_db(&self) -> f32 {
        0.0
    }
}

struct Gain(f32);

impl Filter for Gain {
    fn process(&mut self, samples: &mut [f32], _: usize) {
        samples.iter_mut().for_each(|s| *s *= self.0);
    }
}

/// Several sections one after the other.
struct Sections(Vec<Biquad>);

impl Filter for Sections {
    fn process(&mut self, samples: &mut [f32], channels: usize) {
        self.0.iter_mut().for_each(|b| b.process(samples, channels));
    }
}

/// Takes away rumble: wind, traffic, a hand on the phone. 24 dB per octave.
pub struct LowCut(Sections);

impl LowCut {
    pub fn new(hz: f32) -> Self {
        Self(Sections([0.541_196_1, 1.306_563].map(|q| Biquad::high_pass(hz as f64, q)).into()))
    }
}

impl Filter for LowCut {
    fn process(&mut self, samples: &mut [f32], channels: usize) {
        self.0.process(samples, channels);
    }
}

/// Mains hum and its overtones.
fn hum(hz: f32) -> Sections {
    Sections((1..=6).map(|n| Biquad::notch(hz as f64 * n as f64, 12.0 * n as f64)).collect())
}

/// Bass below 800 Hz, treble above 5 kHz, voice between them.
fn equalizer(low: f32, mid: f32, high: f32) -> Vec<Box<dyn Filter>> {
    vec![
        Box::new(Gain(db_to_gain(mid))),
        Box::new(Sections(vec![Biquad::low_shelf(800.0, (low - mid) as f64), Biquad::high_shelf(5000.0, (high - mid) as f64)])),
    ]
}

/// The level of the room while nobody speaks: the quietest moment of the last three seconds.
pub struct NoiseFloor {
    smooth: f32,
    current: f32,
    past: [f32; 6],
    blocks: usize,
}

impl Default for NoiseFloor {
    fn default() -> Self {
        Self { smooth: f32::NAN, current: 0.0, past: [0.0; 6], blocks: 0 }
    }
}

impl NoiseFloor {
    /// Takes the level of one block and returns the floor, both in dB.
    pub fn update(&mut self, level_db: f32) -> f32 {
        self.smooth = if self.smooth.is_nan() { level_db } else { self.smooth + (level_db - self.smooth) * 0.2 };
        self.current = self.current.min(self.smooth);
        self.blocks += 1;
        let floor = self.past.iter().copied().fold(self.current, f32::min);
        if self.blocks % 50 == 0 {
            self.past.rotate_left(1);
            self.past[5] = self.current;
            self.current = 0.0;
        }
        floor
    }
}

/// The filters in the order the user chose.
#[derive(Default)]
pub struct Chain {
    filters: Vec<Box<dyn Filter>>,
}

impl Chain {
    pub fn new(configs: &[FilterConfig], channels: usize) -> Self {
        let mut filters: Vec<Box<dyn Filter>> = Vec::new();
        for c in configs.iter().filter(|c| c.enabled) {
            match c.kind.as_str() {
                "gain" => filters.push(Box::new(Gain(db_to_gain(c.get("gainDb", 0.0, -30.0, 30.0))))),
                "noise" => filters.push(Box::new(NoiseReduction::new(c.get("reductionDb", 24.0, 3.0, 60.0), channels))),
                "steady" => filters.push(Box::new(SteadyNoise::new(c.get("reductionDb", 15.0, 3.0, 40.0), channels))),
                "lowCut" => filters.push(Box::new(LowCut::new(c.get("hz", 80.0, 20.0, 400.0)))),
                "hum" => filters.push(Box::new(hum(c.get("hz", 50.0, 40.0, 70.0)))),
                "gate" => filters.push(Box::new(Gate::new(c))),
                "expander" => filters.push(Box::new(Expander::new(c))),
                "compressor" => filters.push(Box::new(Compressor::new(c))),
                "upward" => filters.push(Box::new(UpwardCompressor::new(c))),
                "eq" => filters.extend(equalizer(
                    c.get("lowDb", 0.0, -20.0, 20.0),
                    c.get("midDb", 0.0, -20.0, 20.0),
                    c.get("highDb", 0.0, -20.0, 20.0),
                )),
                "invert" => filters.push(Box::new(Gain(-1.0))),
                "level" => {
                    filters.push(Box::new(AutoLevel::new(c.get("targetDb", -20.0, -40.0, -8.0), c.get("maxGainDb", 18.0, 0.0, 40.0))))
                }
                "limiter" => {
                    filters.push(Box::new(Limiter::new(c.get("ceilingDb", -1.0, -30.0, 0.0), c.get("releaseMs", 60.0, 1.0, 1000.0))))
                }
                // A newer version of the app may know filters that this engine does not.
                _ => {}
            }
        }
        Self { filters }
    }
}

impl Filter for Chain {
    fn process(&mut self, samples: &mut [f32], channels: usize) {
        debug_assert_eq!(samples.len(), BLOCK * channels);
        self.filters.iter_mut().for_each(|f| f.process(samples, channels));
        // One broken sample must never spoil the rest of a recording.
        samples.iter_mut().filter(|s| !s.is_finite()).for_each(|s| *s = 0.0);
    }

    fn latency(&self) -> usize {
        self.filters.iter().map(|f| f.latency()).sum()
    }

    fn reduction_db(&self) -> f32 {
        self.filters.iter().map(|f| f.reduction_db()).fold(0.0, f32::min)
    }
}

#[cfg(test)]
mod tests;
