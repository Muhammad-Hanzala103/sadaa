//! The picture of a recording: ten peaks per second, one byte each.

pub const PEAKS_PER_SECOND: usize = 10;
const FRAMES_PER_PEAK: usize = crate::SAMPLE_RATE / PEAKS_PER_SECOND;

#[derive(Default)]
pub struct Waveform {
    pub peaks: Vec<u8>,
    current: f32,
    frames: usize,
}

impl Waveform {
    pub fn push(&mut self, samples: &[f32], channels: usize) {
        for frame in samples.chunks_exact(channels) {
            for s in frame {
                self.current = self.current.max(s.abs());
            }
            self.frames += 1;
            if self.frames == FRAMES_PER_PEAK {
                self.close();
            }
        }
    }

    pub fn finish(mut self) -> Vec<u8> {
        if self.frames > 0 {
            self.close();
        }
        self.peaks
    }

    fn close(&mut self) {
        self.peaks.push(encode(self.current));
        self.current = 0.0;
        self.frames = 0;
    }
}

/// Quiet speech must stay visible, so the byte holds decibels: 0 = -60 dB or less, 255 = full scale.
fn encode(peak: f32) -> u8 {
    ((crate::gain_to_db(peak) + 60.0) / 60.0 * 255.0).round().clamp(0.0, 255.0) as u8
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ten_peaks_per_second_and_a_rest() {
        let mut w = Waveform::default();
        w.push(&vec![1.0; 48_000 * 2 + 200], 2);
        let peaks = w.finish();
        assert_eq!(peaks.len(), 11);
        assert!(peaks.iter().all(|&p| p == 255));
        assert_eq!(encode(0.0), 0);
        assert_eq!(encode(crate::db_to_gain(-30.0)), 128);
    }
}
