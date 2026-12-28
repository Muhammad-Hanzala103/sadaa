//! Filters that change the volume over time. All channels get the same gain, so stereo keeps its place.

use super::Filter;
use crate::{config::FilterConfig, db_to_gain, gain_to_db, SAMPLE_RATE};
use std::collections::VecDeque;

fn coefficient(ms: f32) -> f32 {
    (-1.0 / (SAMPLE_RATE as f32 * ms.max(0.01) / 1000.0)).exp()
}

fn frame_peak(frame: &[f32]) -> f32 {
    frame.iter().fold(0.0, |m, s| m.max(s.abs()))
}

/// Follows the loudness: rises with the attack time, falls with the release time.
struct Envelope {
    attack: f32,
    release: f32,
    value: f32,
}

impl Envelope {
    fn new(attack_ms: f32, release_ms: f32) -> Self {
        Self { attack: coefficient(attack_ms), release: coefficient(release_ms), value: 0.0 }
    }

    fn next(&mut self, level: f32) -> f32 {
        let c = if level > self.value { self.attack } else { self.release };
        self.value = level + c * (self.value - level);
        if self.value < 1e-9 {
            self.value = 0.0;
        }
        self.value
    }
}

/// Frames that share one calculation of the gain. Logarithms for every single sample would cost small
/// phones a lot of power, and a third of a millisecond is far shorter than any attack time.
const STEP: usize = 16;

/// Moves the volume in a straight line from the last gain to the new one.
struct Ramp(f32);

impl Ramp {
    fn apply(&mut self, frames: &mut [f32], channels: usize, to: f32) {
        let step = (to - self.0) / (frames.len() / channels) as f32;
        for frame in frames.chunks_exact_mut(channels) {
            self.0 += step;
            frame.iter_mut().for_each(|s| *s *= self.0);
        }
        self.0 = to;
    }
}

/// Loudest moment of the envelope within a few frames, in dB.
fn follow(envelope: &mut Envelope, frames: &[f32], channels: usize) -> f32 {
    gain_to_db(frames.chunks_exact(channels).fold(0f32, |m, f| m.max(envelope.next(frame_peak(f)))))
}

pub struct Compressor {
    ramp: Ramp,
    envelope: Envelope,
    threshold: f32,
    slope: f32,
    makeup: f32,
    reduction: f32,
}

impl Compressor {
    pub fn new(c: &FilterConfig) -> Self {
        Self {
            ramp: Ramp(1.0),
            envelope: Envelope::new(c.get("attackMs", 6.0, 0.1, 500.0), c.get("releaseMs", 60.0, 1.0, 1000.0)),
            threshold: c.get("thresholdDb", -18.0, -60.0, 0.0),
            slope: 1.0 - 1.0 / c.get("ratio", 4.0, 1.0, 32.0),
            makeup: c.get("gainDb", 0.0, -30.0, 30.0),
            reduction: 0.0,
        }
    }
}

impl Filter for Compressor {
    fn process(&mut self, samples: &mut [f32], channels: usize) {
        self.reduction = 0.0;
        for frames in samples.chunks_mut(channels * STEP) {
            let level = follow(&mut self.envelope, frames, channels);
            let change = (self.slope * (self.threshold - level)).min(0.0);
            self.reduction = self.reduction.min(change);
            self.ramp.apply(frames, channels, db_to_gain(change + self.makeup));
        }
    }

    fn reduction_db(&self) -> f32 {
        self.reduction
    }
}

/// Makes quiet passages quieter, the softer relative of the gate.
pub struct Expander {
    ramp: Ramp,
    envelope: Envelope,
    threshold: f32,
    slope: f32,
    makeup: f32,
    reduction: f32,
}

impl Expander {
    pub fn new(c: &FilterConfig) -> Self {
        Self {
            ramp: Ramp(1.0),
            envelope: Envelope::new(c.get("attackMs", 10.0, 0.1, 100.0), c.get("releaseMs", 50.0, 1.0, 1000.0)),
            threshold: c.get("thresholdDb", -40.0, -80.0, 0.0),
            slope: c.get("ratio", 2.0, 1.0, 20.0) - 1.0,
            makeup: c.get("gainDb", 0.0, -30.0, 30.0),
            reduction: 0.0,
        }
    }
}

impl Filter for Expander {
    fn process(&mut self, samples: &mut [f32], channels: usize) {
        self.reduction = 0.0;
        for frames in samples.chunks_mut(channels * STEP) {
            let level = follow(&mut self.envelope, frames, channels);
            let change = (self.slope * (level - self.threshold)).clamp(-60.0, 0.0);
            self.reduction = self.reduction.min(change);
            self.ramp.apply(frames, channels, db_to_gain(change + self.makeup));
        }
    }

    fn reduction_db(&self) -> f32 {
        self.reduction
    }
}

/// Lifts quiet passages and leaves loud ones alone.
pub struct UpwardCompressor {
    ramp: Ramp,
    envelope: Envelope,
    threshold: f32,
    slope: f32,
    knee: f32,
    makeup: f32,
}

impl UpwardCompressor {
    /// Below this level there is only noise, which must not be lifted.
    const FLOOR: f32 = -60.0;

    pub fn new(c: &FilterConfig) -> Self {
        Self {
            ramp: Ramp(1.0),
            envelope: Envelope::new(c.get("attackMs", 10.0, 0.1, 500.0), c.get("releaseMs", 50.0, 1.0, 1000.0)),
            threshold: c.get("thresholdDb", -20.0, -60.0, 0.0),
            slope: 1.0 - c.get("ratio", 0.5, 0.0, 1.0),
            knee: c.get("kneeDb", 10.0, 0.0, 20.0),
            makeup: c.get("gainDb", 0.0, -30.0, 30.0),
        }
    }

    fn lift(&self, level: f32) -> f32 {
        let below = self.threshold - level;
        let half = self.knee / 2.0;
        let lift = if below <= -half {
            0.0
        } else if below < half {
            self.slope * (below + half).powi(2) / (2.0 * self.knee)
        } else {
            self.slope * below
        };
        // Fades out over 12 dB below the floor.
        lift * ((level - (Self::FLOOR - 12.0)) / 12.0).clamp(0.0, 1.0)
    }
}

impl Filter for UpwardCompressor {
    fn process(&mut self, samples: &mut [f32], channels: usize) {
        for frames in samples.chunks_mut(channels * STEP) {
            let level = follow(&mut self.envelope, frames, channels);
            self.ramp.apply(frames, channels, db_to_gain(self.lift(level) + self.makeup));
        }
    }
}

/// Silent until somebody speaks louder than the opening level.
pub struct Gate {
    envelope: Envelope,
    open_at: f32,
    close_at: f32,
    attack_step: f32,
    release_step: f32,
    hold_frames: u32,
    held: u32,
    open: bool,
    gain: f32,
}

impl Gate {
    pub fn new(c: &FilterConfig) -> Self {
        let open_db = c.get("openDb", -36.0, -80.0, 0.0);
        let per_ms = SAMPLE_RATE as f32 / 1000.0;
        Self {
            envelope: Envelope::new(1.0, 20.0),
            open_at: db_to_gain(open_db),
            // A closing level above the opening one would make the gate flutter.
            close_at: db_to_gain(c.get("closeDb", -42.0, -80.0, 0.0).min(open_db)),
            attack_step: 1.0 / (c.get("attackMs", 10.0, 0.1, 500.0) * per_ms),
            release_step: 1.0 / (c.get("releaseMs", 150.0, 1.0, 2000.0) * per_ms),
            hold_frames: (c.get("holdMs", 200.0, 0.0, 3000.0) * per_ms) as u32,
            held: 0,
            open: false,
            gain: 0.0,
        }
    }
}

impl Filter for Gate {
    fn process(&mut self, samples: &mut [f32], channels: usize) {
        for frame in samples.chunks_exact_mut(channels) {
            let level = self.envelope.next(frame_peak(frame));
            if level >= self.open_at {
                self.open = true;
                self.held = 0;
            } else if self.open && level < self.close_at {
                self.held += 1;
                if self.held > self.hold_frames {
                    self.open = false;
                }
            } else {
                self.held = 0;
            }
            self.gain = if self.open { (self.gain + self.attack_step).min(1.0) } else { (self.gain - self.release_step).max(0.0) };
            frame.iter_mut().for_each(|s| *s *= self.gain);
        }
    }

    fn reduction_db(&self) -> f32 {
        gain_to_db(self.gain).max(-60.0)
    }
}

/// Looks 5 ms ahead, so no sample ever passes the ceiling and nothing is cut off hard.
pub struct Limiter {
    ceiling: f32,
    release: f32,
    delay: VecDeque<f32>,
    /// Smallest gain needed within the window, as a falling queue of (frame, gain).
    window: VecDeque<(u64, f32)>,
    average: VecDeque<f32>,
    sum: f64,
    held: f32,
    clock: u64,
    reduction: f32,
}

impl Limiter {
    pub const LOOKAHEAD: usize = 240;

    pub fn new(ceiling_db: f32, release_ms: f32) -> Self {
        Self {
            ceiling: db_to_gain(ceiling_db),
            release: coefficient(release_ms),
            delay: VecDeque::with_capacity(Self::LOOKAHEAD * 2 + 2),
            window: VecDeque::with_capacity(Self::LOOKAHEAD + 1),
            average: VecDeque::from(vec![1.0; Self::LOOKAHEAD]),
            sum: Self::LOOKAHEAD as f64,
            held: 1.0,
            clock: 0,
            reduction: 0.0,
        }
    }
}

impl Filter for Limiter {
    fn process(&mut self, samples: &mut [f32], channels: usize) {
        if self.delay.is_empty() {
            self.delay.resize(Self::LOOKAHEAD * channels, 0.0);
        }
        let mut smallest = 1f32;
        for frame in samples.chunks_exact_mut(channels) {
            let peak = frame_peak(frame);
            let needed = if peak > self.ceiling { self.ceiling / peak } else { 1.0 };
            while self.window.back().is_some_and(|&(_, g)| g >= needed) {
                self.window.pop_back();
            }
            self.window.push_back((self.clock, needed));
            while self.window.front().is_some_and(|&(at, _)| at + (Self::LOOKAHEAD as u64) < self.clock) {
                self.window.pop_front();
            }
            self.clock += 1;

            let lowest = self.window.front().map_or(1.0, |w| w.1);
            self.held = if lowest < self.held { lowest } else { lowest + self.release * (self.held - lowest) };
            // The average of the held gains reaches the needed gain exactly when the peak leaves the delay.
            self.average.push_back(self.held);
            self.sum += self.held as f64 - self.average.pop_front().unwrap_or(1.0) as f64;
            let gain = (self.sum / Self::LOOKAHEAD as f64) as f32;
            smallest = smallest.min(gain);

            for s in frame.iter_mut() {
                self.delay.push_back(*s);
                // The clamp only catches rounding in the last digit.
                *s = (self.delay.pop_front().unwrap_or(0.0) * gain).clamp(-self.ceiling, self.ceiling);
            }
        }
        self.reduction = gain_to_db(smallest);
    }

    fn latency(&self) -> usize {
        Self::LOOKAHEAD
    }

    fn reduction_db(&self) -> f32 {
        self.reduction
    }
}

/// Brings near and far speakers slowly to the same loudness, like a hand on the volume knob.
pub struct AutoLevel {
    target: f32,
    max_gain: f32,
    noise_floor: super::NoiseFloor,
    pub gain_db: f32,
    applied: f32,
    /// Keeps the present gain.
    pub frozen: bool,
    /// Goes slowly back to the original volume.
    pub resting: bool,
}

impl AutoLevel {
    pub fn new(target_db: f32, max_gain_db: f32) -> Self {
        Self {
            target: target_db,
            max_gain: max_gain_db,
            noise_floor: super::NoiseFloor::default(),
            gain_db: 0.0,
            applied: 1.0,
            frozen: false,
            resting: false,
        }
    }
}

impl Filter for AutoLevel {
    fn process(&mut self, samples: &mut [f32], channels: usize) {
        let seconds = samples.len() as f32 / channels as f32 / SAMPLE_RATE as f32;
        let level = crate::meter::Level::of(samples).rms_db();
        let floor = self.noise_floor.update(level);
        // Pauses say nothing about how loud somebody speaks.
        if self.resting {
            self.gain_db -= self.gain_db.clamp(-2.0 * seconds, 2.0 * seconds);
        } else if !self.frozen && level > -55.0 && level > floor + 9.0 {
            let wanted = (self.target - level).clamp(-self.max_gain, self.max_gain);
            let step = if wanted > self.gain_db { 4.0 } else { 16.0 } * seconds;
            self.gain_db += (wanted - self.gain_db).clamp(-step, step);
        }
        let end = db_to_gain(self.gain_db);
        let frames = (samples.len() / channels) as f32;
        let step = (end - self.applied) / frames;
        for frame in samples.chunks_exact_mut(channels) {
            self.applied += step;
            frame.iter_mut().for_each(|s| *s *= self.applied);
        }
        self.applied = end;
    }
}
