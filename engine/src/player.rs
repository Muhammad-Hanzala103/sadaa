//! Reads a recording as sound, from any spot, with filters that can be changed while it plays.

use crate::{
    config::FilterConfig,
    db_to_gain,
    dsp::{Chain, Filter},
    ogg::OggReader,
    opus::Decoder,
    waveform::Waveform,
    BLOCK,
};
use std::{fs::File, path::Path};

pub struct Player {
    reader: OggReader,
    decoder: Decoder,
    channels: usize,
    gain: f32,
    /// Decoded sound that was not yet handed out.
    buffer: Vec<f32>,
    used: usize,
    /// Samples per channel that still have to be thrown away after a jump.
    skip: u64,
    /// Next sample to be decoded, counted without the pre-skip.
    decoded: u64,
    length: u64,
    chain: Option<Chain>,
}

impl Player {
    pub fn open(path: &Path) -> Result<Self, String> {
        let reader = OggReader::open(File::open(path).map_err(|e| e.to_string())?).map_err(|e| e.to_string())?;
        let channels = reader.head.channels as usize;
        Ok(Self {
            decoder: Decoder::new(channels)?,
            channels,
            gain: db_to_gain(reader.head.gain as f32 / 256.0),
            buffer: Vec::new(),
            used: 0,
            skip: reader.head.pre_skip as u64,
            decoded: 0,
            length: reader.samples(),
            chain: None,
            reader,
        })
    }

    pub fn channels(&self) -> usize {
        self.channels
    }

    /// Length in samples per channel.
    pub fn length(&self) -> u64 {
        self.length
    }

    /// Position of the next sample that `read` hands out.
    pub fn position(&self) -> u64 {
        self.decoded - ((self.buffer.len() - self.used) / self.channels) as u64
    }

    pub fn set_filters(&mut self, filters: &[FilterConfig]) {
        self.chain = filters.iter().any(|f| f.enabled).then(|| Chain::new(filters, self.channels));
    }

    pub fn seek(&mut self, frame: u64) -> Result<(), String> {
        let frame = frame.min(self.length);
        let target = frame + self.reader.head.pre_skip as u64;
        self.reader.seek(target).map_err(|e| e.to_string())?;
        self.decoder.reset();
        self.buffer.clear();
        self.used = 0;
        self.decoded = frame;
        self.skip = target.saturating_sub(self.reader.position);
        Ok(())
    }

    /// Fills `out` with interleaved samples and returns how many samples per channel there were. Zero: the end.
    pub fn read(&mut self, out: &mut [f32]) -> Result<usize, String> {
        let mut written = 0;
        while written < out.len() {
            if self.used == self.buffer.len() && !self.fill()? {
                break;
            }
            let count = (out.len() - written).min(self.buffer.len() - self.used);
            out[written..written + count].copy_from_slice(&self.buffer[self.used..self.used + count]);
            self.used += count;
            written += count;
        }
        Ok(written / self.channels)
    }

    /// Decodes at least one block. Returns false at the end.
    fn fill(&mut self) -> Result<bool, String> {
        self.buffer.clear();
        self.used = 0;
        let size = BLOCK * self.channels;
        while self.buffer.is_empty() || !self.buffer.len().is_multiple_of(size) {
            let left = self.length - self.decoded;
            if left == 0 {
                break;
            }
            let Some(packet) = self.reader.next_packet().map_err(|e| e.to_string())? else {
                // The file ends earlier than it promises.
                self.length = self.decoded;
                break;
            };
            let sound = self.decoder.decode(&packet);
            let frames = (sound.len() / self.channels) as u64;
            let skipped = frames.min(self.skip);
            self.skip -= skipped;
            let take = (frames - skipped).min(left);
            let from = skipped as usize * self.channels;
            self.buffer.extend(sound[from..from + take as usize * self.channels].iter().map(|s| s * self.gain));
            self.decoded += take;
        }
        if self.buffer.is_empty() {
            return Ok(false);
        }
        if let Some(chain) = &mut self.chain {
            let real = self.buffer.len();
            self.buffer.resize(real.next_multiple_of(size), 0.0);
            self.buffer.chunks_exact_mut(size).for_each(|b| chain.process(b, self.channels));
            self.buffer.truncate(real);
        }
        Ok(true)
    }
}

/// Draws the picture of a file that has none yet. Returns the length in frames too.
pub fn waveform(path: &Path) -> Result<(u64, Vec<u8>), String> {
    let mut player = Player::open(path)?;
    let mut waveform = Waveform::default();
    let mut buffer = vec![0.0; BLOCK * 10 * player.channels];
    loop {
        let frames = player.read(&mut buffer)?;
        if frames == 0 {
            return Ok((player.length, waveform.finish()));
        }
        waveform.push(&buffer[..frames * player.channels], player.channels);
    }
}
