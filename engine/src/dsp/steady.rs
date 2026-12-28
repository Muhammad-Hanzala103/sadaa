use super::Filter;
use crate::{db_to_gain, BLOCK};
use realfft::{num_complex::Complex, ComplexToReal, RealFftPlanner, RealToComplex};
use std::sync::Arc;

const SIZE: usize = BLOCK * 2;
const BINS: usize = BLOCK + 1;

/// Takes away sound that never stops: fans, air conditioning, hiss, engines.
///
/// It measures the noise in 481 narrow bands at every moment, also under a voice (after Gerkmann and
/// Hendriks, 2012), and turns each band down as far as noise fills it (Wiener filter with the
/// decision-directed method of Ephraim and Malah). Unlike the neural network it needs no training,
/// so it treats every steady noise alike.
pub struct SteadyNoise {
    forward: Arc<dyn RealToComplex<f32>>,
    backward: Arc<dyn ComplexToReal<f32>>,
    window: Vec<f32>,
    channels: Vec<Channel>,
    /// Lowest gain of a band: how much of the noise stays.
    floor: f32,
    target: f32,
    /// 0 for clear tones to about 0.56 for pure noise: how evenly the sound fills its frequencies.
    pub flatness: f32,
}

struct Channel {
    previous: [f32; BLOCK],
    overlap: [f32; BLOCK],
    noise: [f32; BINS],
    presence: [f32; BINS],
    /// Power of the wanted sound in the last block, relative to the noise.
    last_clean: [f32; BINS],
    blocks: u32,
    time: Vec<f32>,
    spectrum: Vec<Complex<f32>>,
    scratch: Vec<Complex<f32>>,
}

impl SteadyNoise {
    pub const LATENCY: usize = BLOCK;

    pub fn new(reduction_db: f32, channels: usize) -> Self {
        let mut planner = RealFftPlanner::new();
        let forward = planner.plan_fft_forward(SIZE);
        let backward = planner.plan_fft_inverse(SIZE);
        let scratch = forward.get_scratch_len().max(backward.get_scratch_len());
        let floor = db_to_gain(-reduction_db);
        Self {
            // The root of a Hann window, used before and after: overlapping halves add up to one.
            window: (0..SIZE).map(|i| (std::f32::consts::PI * i as f32 / SIZE as f32).sin()).collect(),
            channels: (0..channels)
                .map(|_| Channel {
                    previous: [0.0; BLOCK],
                    overlap: [0.0; BLOCK],
                    noise: [0.0; BINS],
                    presence: [0.5; BINS],
                    last_clean: [0.0; BINS],
                    blocks: 0,
                    time: vec![0.0; SIZE],
                    spectrum: forward.make_output_vec(),
                    scratch: vec![Complex::default(); scratch],
                })
                .collect(),
            forward,
            backward,
            floor,
            target: floor,
            flatness: 0.5,
        }
    }

    /// Averages over five octaves from 200 Hz, so a dull noise counts as noise too.
    fn measure_flatness(spectrum: &[Complex<f32>]) -> f32 {
        let mut sum = 0.0;
        for octave in 0..5 {
            let bins = &spectrum[4 << octave..8 << octave];
            let count = bins.len() as f32;
            let (mut logs, mut total) = (0.0, 0.0);
            for bin in bins {
                let power = bin.norm_sqr() + 1e-12;
                logs += power.ln();
                total += power;
            }
            sum += (logs / count).exp() / (total / count);
        }
        sum / 5.0
    }

    pub fn set_reduction(&mut self, db: f32) {
        self.target = db_to_gain(-db);
    }
}

impl Channel {
    /// Blocks at the start that are taken as noise: 80 ms, shorter than anyone starts to speak.
    const LEARN: u32 = 8;

    fn gains(&mut self, floor: f32) {
        // A priori signal-to-noise ratio of 15 dB for a band that holds a voice.
        const XI: f32 = 31.6;
        self.blocks = self.blocks.saturating_add(1);
        // The first transform is half empty and says too little.
        let learning = self.blocks <= Self::LEARN;
        for (i, bin) in self.spectrum.iter_mut().enumerate() {
            let power = bin.norm_sqr() + 1e-12;
            if learning {
                self.noise[i] += (power - self.noise[i]) / self.blocks as f32;
            } else {
                let ratio = (power / self.noise[i]).min(200.0);
                let mut voice = 1.0 / (1.0 + (1.0 + XI) * (-ratio * XI / (1.0 + XI)).exp());
                self.presence[i] = 0.9 * self.presence[i] + 0.1 * voice;
                if self.presence[i] > 0.99 {
                    // Noise that became louder would otherwise count as a voice for ever.
                    voice = voice.min(0.99);
                }
                let expected = (1.0 - voice) * power + voice * self.noise[i];
                self.noise[i] = (0.8 * self.noise[i] + 0.2 * expected).max(1e-12);
            }
            let after = power / self.noise[i];
            let before = 0.96 * self.last_clean[i] + 0.04 * (after - 1.0).max(0.0);
            let gain = (before / (1.0 + before)).max(floor);
            self.last_clean[i] = (gain * gain * after).min(1e6);
            *bin *= gain;
        }
    }
}

impl Filter for SteadyNoise {
    /// `samples` must hold exactly one block.
    fn process(&mut self, samples: &mut [f32], channels: usize) {
        debug_assert_eq!(samples.len(), BLOCK * channels);
        self.floor += (self.target - self.floor) * 0.05;
        for (index, c) in self.channels.iter_mut().enumerate().take(channels) {
            for i in 0..BLOCK {
                let new = samples[i * channels + index];
                c.time[i] = c.previous[i] * self.window[i];
                c.time[BLOCK + i] = new * self.window[BLOCK + i];
                c.previous[i] = new;
            }
            // The lengths are fixed above, so neither transform can fail.
            let _ = self.forward.process_with_scratch(&mut c.time, &mut c.spectrum, &mut c.scratch);
            if index == 0 {
                self.flatness = Self::measure_flatness(&c.spectrum);
            }
            c.gains(self.floor);
            c.spectrum[0].im = 0.0;
            c.spectrum[BINS - 1].im = 0.0;
            let _ = self.backward.process_with_scratch(&mut c.spectrum, &mut c.time, &mut c.scratch);
            for i in 0..BLOCK {
                let scale = 1.0 / SIZE as f32;
                samples[i * channels + index] = c.overlap[i] + c.time[i] * self.window[i] * scale;
                c.overlap[i] = c.time[BLOCK + i] * self.window[BLOCK + i] * scale;
            }
        }
    }

    fn latency(&self) -> usize {
        Self::LATENCY
    }
}
