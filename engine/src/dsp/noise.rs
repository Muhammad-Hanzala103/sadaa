use super::Filter;
use crate::{db_to_gain, BLOCK};
use nnnoiseless::DenoiseState;

/// Noise reduction with RNNoise, a small neural network that was trained on speech.
pub struct NoiseReduction {
    channels: Vec<Channel>,
    /// How much of the original sound is kept; moves towards `target` so changes are never heard as a jump.
    keep: f32,
    target: f32,
    /// How sure the network is that the last block held a voice, 0 to 1.
    pub voice: f32,
}

struct Channel {
    state: Box<DenoiseState<'static>>,
    input: [f32; BLOCK],
    /// RNNoise returns sound one block late, so the original waits as well.
    previous: [f32; BLOCK],
    output: [f32; BLOCK],
}

impl NoiseReduction {
    pub const LATENCY: usize = BLOCK;

    pub fn new(reduction_db: f32, channels: usize) -> Self {
        let keep = db_to_gain(-reduction_db);
        Self {
            channels: (0..channels)
                .map(|_| Channel { state: DenoiseState::new(), input: [0.0; BLOCK], previous: [0.0; BLOCK], output: [0.0; BLOCK] })
                .collect(),
            keep,
            target: keep,
            voice: 0.0,
        }
    }

    pub fn set_reduction(&mut self, db: f32) {
        self.target = db_to_gain(-db);
    }
}

impl Filter for NoiseReduction {
    /// `samples` must hold exactly one block.
    fn process(&mut self, samples: &mut [f32], channels: usize) {
        debug_assert_eq!(samples.len(), BLOCK * channels);
        let start = self.keep;
        let end = start + (self.target - start) * 0.05;
        self.voice = 0.0;
        for (index, channel) in self.channels.iter_mut().enumerate().take(channels) {
            for (to, frame) in channel.input.iter_mut().zip(samples.chunks_exact(channels)) {
                // RNNoise expects the range of 16-bit samples.
                *to = frame[index] * 32768.0;
            }
            self.voice = self.voice.max(channel.state.process_frame(&mut channel.output, &channel.input));
            for (i, frame) in samples.chunks_exact_mut(channels).enumerate() {
                let keep = start + (end - start) * i as f32 / BLOCK as f32;
                frame[index] = (channel.output[i] * (1.0 - keep) + channel.previous[i] * keep) / 32768.0;
            }
            channel.previous = channel.input;
        }
        self.keep = end;
    }

    fn latency(&self) -> usize {
        Self::LATENCY
    }
}
