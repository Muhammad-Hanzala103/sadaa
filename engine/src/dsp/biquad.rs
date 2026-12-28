use std::f64::consts::PI;

/// Second-order filter section, after the formulas of Robert Bristow-Johnson. One state per channel.
#[derive(Clone, Debug)]
pub struct Biquad {
    b: [f64; 3],
    a: [f64; 2],
    state: [[f64; 2]; 2],
}

impl Biquad {
    fn new(b: [f64; 3], a: [f64; 3]) -> Self {
        Self { b: b.map(|v| v / a[0]), a: [a[1] / a[0], a[2] / a[0]], state: [[0.0; 2]; 2] }
    }

    fn omega(hz: f64) -> (f64, f64) {
        let w = 2.0 * PI * hz / crate::SAMPLE_RATE as f64;
        (w.sin(), w.cos())
    }

    pub fn high_pass(hz: f64, q: f64) -> Self {
        let (sin, cos) = Self::omega(hz);
        let alpha = sin / (2.0 * q);
        Self::new([(1.0 + cos) / 2.0, -(1.0 + cos), (1.0 + cos) / 2.0], [1.0 + alpha, -2.0 * cos, 1.0 - alpha])
    }

    pub fn notch(hz: f64, q: f64) -> Self {
        let (sin, cos) = Self::omega(hz);
        let alpha = sin / (2.0 * q);
        Self::new([1.0, -2.0 * cos, 1.0], [1.0 + alpha, -2.0 * cos, 1.0 - alpha])
    }

    pub fn low_shelf(hz: f64, db: f64) -> Self {
        Self::shelf(hz, db, 1.0)
    }

    pub fn high_shelf(hz: f64, db: f64) -> Self {
        Self::shelf(hz, db, -1.0)
    }

    fn shelf(hz: f64, db: f64, side: f64) -> Self {
        let a = 10f64.powf(db / 40.0);
        let (sin, cos) = Self::omega(hz);
        let cos = cos * side;
        let root = 2.0 * a.sqrt() * sin * std::f64::consts::FRAC_1_SQRT_2;
        Self::new(
            [
                a * ((a + 1.0) - (a - 1.0) * cos + root),
                side * 2.0 * a * ((a - 1.0) - (a + 1.0) * cos),
                a * ((a + 1.0) - (a - 1.0) * cos - root),
            ],
            [(a + 1.0) + (a - 1.0) * cos + root, side * -2.0 * ((a - 1.0) + (a + 1.0) * cos), (a + 1.0) + (a - 1.0) * cos - root],
        )
    }

    /// The two sections with which ITU-R BS.1770 weights sound the way the ear does, for 48 kHz.
    pub fn k_weighting() -> [Self; 2] {
        [
            Self::new([1.53512485958697, -2.69169618940638, 1.19839281085285], [1.0, -1.69065929318241, 0.73248077421585]),
            Self::new([1.0, -2.0, 1.0], [1.0, -1.99004745483398, 0.99007225036621]),
        ]
    }

    pub fn process(&mut self, samples: &mut [f32], channels: usize) {
        for frame in samples.chunks_exact_mut(channels) {
            for (s, z) in frame.iter_mut().zip(self.state.iter_mut()) {
                let x = *s as f64;
                let y = self.b[0] * x + z[0];
                z[0] = self.b[1] * x - self.a[0] * y + z[1];
                z[1] = self.b[2] * x - self.a[1] * y;
                *s = y as f32;
            }
        }
        // Tiny leftovers after a sound would slow some processors down.
        for z in self.state.iter_mut().flatten() {
            if z.abs() < 1e-20 {
                *z = 0.0;
            }
        }
    }
}
