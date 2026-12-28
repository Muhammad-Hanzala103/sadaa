//! Makes a new recording out of parts of others. The originals are never changed.

use crate::{
    config::{EncoderConfig, FilterConfig},
    dsp::{Biquad, Chain, Filter, Limiter},
    ms_to_frames,
    player::Player,
    recorder::FileEncoder,
    waveform::Waveform,
    BLOCK, SAMPLE_RATE,
};
use serde::Deserialize;
use std::path::{Path, PathBuf};

#[derive(Clone, Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Part {
    pub path: PathBuf,
    #[serde(default)]
    pub start_ms: u64,
    /// Missing means: up to the end.
    #[serde(default)]
    pub end_ms: Option<u64>,
}

#[derive(Clone, Debug, Default, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct RenderJob {
    pub parts: Vec<Part>,
    pub fade_in_ms: u64,
    pub fade_out_ms: u64,
    pub filters: Vec<FilterConfig>,
    /// Brings the whole recording to the usual loudness of podcasts.
    pub normalize: bool,
    pub encoder: EncoderConfig,
}

/// Loudness in LUFS that `normalize` aims for.
pub const TARGET_LOUDNESS: f32 = -16.0;
/// Without this short fade a cut could be heard as a click.
const SEAM_MS: u64 = 5;

struct Source {
    player: Player,
    start: u64,
    end: u64,
}

/// Hands out all parts, one after the other, as one sound with the wanted number of channels.
struct Joined {
    sources: Vec<Source>,
    current: usize,
    total: u64,
    done: u64,
    channels: usize,
    fade_in: u64,
    fade_out: u64,
}

impl Joined {
    fn open(job: &RenderJob, channels: usize) -> Result<Self, String> {
        let mut sources = Vec::new();
        for part in &job.parts {
            let mut player = Player::open(&part.path)?;
            let end = part.end_ms.map_or(player.length(), |ms| ms_to_frames(ms).min(player.length()));
            let start = ms_to_frames(part.start_ms);
            if start < end {
                player.seek(start)?;
                sources.push(Source { player, start, end });
            }
        }
        let total = sources.iter().map(|s| s.end - s.start).sum();
        if total == 0 {
            return Err("nothing selected".into());
        }
        Ok(Self {
            sources,
            current: 0,
            total,
            done: 0,
            channels,
            fade_in: ms_to_frames(job.fade_in_ms).min(total),
            fade_out: ms_to_frames(job.fade_out_ms).min(total),
        })
    }

    /// Fills one block; what lies behind the end is silence. Returns the number of real frames.
    fn read(&mut self, block: &mut [f32]) -> Result<usize, String> {
        block.fill(0.0);
        let wanted = block.len() / self.channels;
        let mut filled = 0;
        let count = self.sources.len();
        while filled < wanted && self.current < count {
            let index = self.current;
            let source = &mut self.sources[index];
            let at = source.player.position();
            let left = (source.end - at) as usize;
            let from = source.player.channels();
            let mut raw = vec![0.0; left.min(wanted - filled) * from];
            let frames = if raw.is_empty() { 0 } else { source.player.read(&mut raw)? };
            if frames == 0 {
                // A damaged file can be shorter than it promised.
                self.total -= left as u64;
                self.current += 1;
                continue;
            }
            let seam = ms_to_frames(SEAM_MS);
            for i in 0..frames {
                let position = at + i as u64;
                let mut gain = 1f32;
                if index > 0 {
                    gain = gain.min((position - source.start) as f32 / seam as f32);
                }
                if index + 1 < count {
                    gain = gain.min((source.end - position) as f32 / seam as f32);
                }
                let overall = self.done + i as u64;
                if overall < self.fade_in {
                    gain *= overall as f32 / self.fade_in as f32;
                }
                let remaining = self.total.saturating_sub(overall);
                if remaining < self.fade_out {
                    gain *= remaining as f32 / self.fade_out as f32;
                }
                let sound = &raw[i * from..(i + 1) * from];
                let target = &mut block[(filled + i) * self.channels..(filled + i + 1) * self.channels];
                match (from, self.channels) {
                    (2, 1) => target[0] = (sound[0] + sound[1]) * 0.5 * gain,
                    (1, 2) => target.fill(sound[0] * gain),
                    _ => target.iter_mut().zip(sound).for_each(|(t, s)| *t = s * gain),
                }
            }
            filled += frames;
            self.done += frames as u64;
            if at + frames as u64 >= source.end {
                self.current += 1;
            }
        }
        Ok(filled)
    }
}

/// Loudness over the whole recording as in ITU-R BS.1770: weighted like the ear, pauses left out.
pub struct Loudness {
    filters: [Biquad; 2],
    channels: usize,
    blocks: Vec<f64>,
    sum: f64,
    frames: usize,
}

impl Loudness {
    /// 100 ms; four of them make one overlapping window of 400 ms.
    const STEP: usize = SAMPLE_RATE / 10;

    pub fn new(channels: usize) -> Self {
        Self { filters: Biquad::k_weighting(), channels, blocks: Vec::new(), sum: 0.0, frames: 0 }
    }

    pub fn push(&mut self, samples: &[f32]) {
        let mut weighted = samples.to_vec();
        self.filters.iter_mut().for_each(|f| f.process(&mut weighted, self.channels));
        for frame in weighted.chunks_exact(self.channels) {
            self.sum += frame.iter().map(|&s| (s as f64).powi(2)).sum::<f64>();
            self.frames += 1;
            if self.frames == Self::STEP {
                self.blocks.push(self.sum / Self::STEP as f64);
                self.sum = 0.0;
                self.frames = 0;
            }
        }
    }

    /// `None` when there is only silence.
    pub fn result(&self) -> Option<f32> {
        let windows: Vec<f64> = if self.blocks.len() < 4 {
            let frames = (self.blocks.len() * Self::STEP + self.frames).max(1) as f64;
            vec![(self.blocks.iter().sum::<f64>() * Self::STEP as f64 + self.sum) / frames]
        } else {
            self.blocks.windows(4).map(|w| w.iter().sum::<f64>() / 4.0).collect()
        };
        let loudness = |power: f64| -0.691 + 10.0 * power.max(1e-20).log10();
        let mean = |above: f64| {
            let used: Vec<f64> = windows.iter().copied().filter(|&p| loudness(p) > above).collect();
            (!used.is_empty()).then(|| used.iter().sum::<f64>() / used.len() as f64)
        };
        let absolute = mean(-70.0)?;
        mean(loudness(absolute) - 10.0).map(|p| loudness(p) as f32)
    }
}

/// Runs the job. `progress` gets values from 0 to 1 and returns false to stop.
/// Returns the length in frames and the picture of the new recording.
pub fn render(job: RenderJob, target: &Path, mut progress: impl FnMut(f32) -> bool) -> Result<(u64, Vec<u8>), String> {
    let config = job.encoder.clone().sanitized();
    let channels = config.channels;
    let passes = if job.normalize { 2.0 } else { 1.0 };
    let mut block = vec![0.0; BLOCK * channels];

    let mut gain = 1.0;
    if job.normalize {
        let mut joined = Joined::open(&job, channels)?;
        let mut chain = Chain::new(&job.filters, channels);
        let mut loudness = Loudness::new(channels);
        while joined.read(&mut block)? > 0 {
            chain.process(&mut block, channels);
            loudness.push(&block);
            if !progress(joined.done as f32 / joined.total.max(1) as f32 / passes) {
                return Err("cancelled".into());
            }
        }
        if let Some(measured) = loudness.result() {
            // Lifting near silence would only bring up noise.
            gain = crate::db_to_gain((TARGET_LOUDNESS - measured).clamp(-30.0, 30.0));
        }
    }

    let mut joined = Joined::open(&job, channels)?;
    let mut chain = Chain::new(&job.filters, channels);
    let mut limiter = job.normalize.then(|| Limiter::new(-1.0, 80.0));
    let delay = chain.latency() + limiter.as_ref().map_or(0, |l| l.latency());
    let mut file = FileEncoder::create(target, &config, delay)?;
    let mut waveform = Waveform::default();
    let mut given = 0u64;
    // Runs on behind the end until the filters have let go of the last sound.
    loop {
        let frames = joined.read(&mut block)? as u64;
        given += BLOCK as u64;
        if frames < BLOCK as u64 {
            file.set_length(joined.done);
        }
        chain.process(&mut block, channels);
        if let Some(limiter) = &mut limiter {
            block.iter_mut().for_each(|s| *s *= gain);
            limiter.process(&mut block, channels);
        }
        file.write(&block)?;
        waveform.push(&block, channels);
        if frames < BLOCK as u64 && given >= joined.done + delay as u64 {
            break;
        }
        let part = joined.done as f32 / joined.total.max(1) as f32;
        if !progress((passes - 1.0 + part) / passes) {
            drop(file);
            let _ = std::fs::remove_file(target);
            return Err("cancelled".into());
        }
    }
    file.finish(joined.done)?;
    Ok((joined.done, waveform.finish()))
}
