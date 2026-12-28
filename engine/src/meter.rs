use crate::gain_to_db;

/// Peak and average level of one block.
#[derive(Clone, Copy, Debug, Default)]
pub struct Level {
    pub peak: f32,
    pub rms: f32,
    /// Samples at the very end of the scale: the microphone was overdriven.
    pub clipped: u32,
}

impl Level {
    pub fn of(samples: &[f32]) -> Self {
        let mut peak = 0f32;
        let mut sum = 0f64;
        let mut clipped = 0;
        for &s in samples {
            let a = s.abs();
            peak = peak.max(a);
            sum += (s as f64) * (s as f64);
            clipped += (a >= 0.999) as u32;
        }
        Self { peak, rms: (sum / samples.len().max(1) as f64).sqrt() as f32, clipped }
    }

    pub fn peak_db(&self) -> f32 {
        gain_to_db(self.peak)
    }

    pub fn rms_db(&self) -> f32 {
        gain_to_db(self.rms)
    }
}
