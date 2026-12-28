use super::{dynamics::*, Filter, LowCut, NoiseFloor, NoiseReduction, SteadyNoise};
use crate::meter::Level;

/// Sets everything by itself for people who do not want to know what a filter is.
///
/// It measures how loud the room is while nobody speaks and takes away only as much noise as there is.
/// Steady sound well above that level which is not a voice counts as music: then the noise reduction,
/// which would spoil music, is let go and the bitrate is raised.
pub struct AutoChain {
    low_cut: LowCut,
    steady: SteadyNoise,
    noise: NoiseReduction,
    level: AutoLevel,
    limiter: Limiter,
    floor: NoiseFloor,
    /// Slow averages over about four seconds: share of blocks with loud sound, and of loud blocks without a voice.
    loud: f32,
    loud_without_voice: f32,
    music: bool,
}

impl AutoChain {
    pub fn new(channels: usize) -> Self {
        Self {
            low_cut: LowCut::new(70.0),
            steady: SteadyNoise::new(10.0, channels),
            noise: NoiseReduction::new(12.0, channels),
            level: AutoLevel::new(-20.0, 24.0),
            limiter: Limiter::new(-1.0, 80.0),
            floor: NoiseFloor::default(),
            loud: 0.0,
            loud_without_voice: 0.0,
            music: false,
        }
    }

    pub fn is_music(&self) -> bool {
        self.music
    }

    pub fn voice(&self) -> f32 {
        self.noise.voice
    }

    /// Reduction in dB for a room that is this loud: 6 dB in a silent room, 30 dB next to a fan.
    fn reduction_for(floor_db: f32) -> f32 {
        (6.0 + (floor_db + 75.0) * 0.8).clamp(6.0, 30.0)
    }

    fn listen(&mut self, level_db: f32) {
        let floor = self.floor.update(level_db);
        let loud = level_db > floor + 10.0 && level_db > -50.0;
        const SPEED: f32 = 1.0 / 400.0;
        self.loud += (loud as u8 as f32 - self.loud) * SPEED;
        self.loud_without_voice += ((loud && self.noise.voice < 0.35) as u8 as f32 - self.loud_without_voice) * SPEED;
        if self.music {
            // Back to speech as soon as pauses or voices return.
            self.music = self.loud_without_voice > 0.35;
        } else {
            self.music = self.loud_without_voice > 0.65 && self.loud_without_voice > self.loud * 0.8;
        }
        let reduction = if self.music { 0.0 } else { Self::reduction_for(floor) };
        // More than 18 dB of the first kind would make voices sound watery.
        self.steady.set_reduction(reduction.min(18.0));
        self.noise.set_reduction(reduction);
        // Only voices say how loud the recording should be; noise must never be lifted.
        self.level.frozen = self.music || self.noise.voice < 0.5;
    }
}

impl Filter for AutoChain {
    fn process(&mut self, samples: &mut [f32], channels: usize) {
        self.low_cut.process(samples, channels);
        self.listen(Level::of(samples).rms_db());
        self.steady.process(samples, channels);
        self.noise.process(samples, channels);
        self.level.process(samples, channels);
        self.limiter.process(samples, channels);
    }

    fn latency(&self) -> usize {
        self.steady.latency() + self.noise.latency() + self.limiter.latency()
    }

    fn reduction_db(&self) -> f32 {
        self.limiter.reduction_db()
    }
}
