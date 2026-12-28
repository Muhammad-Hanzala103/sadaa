//! The few functions of libopus that Sadaa needs.

use crate::{
    config::{EncoderConfig, RateMode, Signal},
    SAMPLE_RATE,
};
use std::ffi::{c_char, c_int, CStr};

mod ffi {
    use super::*;

    #[repr(C)]
    pub struct OpusEncoder {
        _private: [u8; 0],
    }
    #[repr(C)]
    pub struct OpusDecoder {
        _private: [u8; 0],
    }

    extern "C" {
        pub fn opus_get_version_string() -> *const c_char;
        pub fn opus_strerror(error: c_int) -> *const c_char;
        pub fn opus_encoder_create(rate: i32, channels: c_int, application: c_int, error: *mut c_int) -> *mut OpusEncoder;
        pub fn opus_encoder_destroy(encoder: *mut OpusEncoder);
        pub fn opus_encoder_ctl(encoder: *mut OpusEncoder, request: c_int, ...) -> c_int;
        pub fn opus_encode_float(encoder: *mut OpusEncoder, pcm: *const f32, frames: c_int, data: *mut u8, max: i32) -> i32;
        pub fn opus_decoder_create(rate: i32, channels: c_int, error: *mut c_int) -> *mut OpusDecoder;
        pub fn opus_decoder_destroy(decoder: *mut OpusDecoder);
        pub fn opus_decoder_ctl(decoder: *mut OpusDecoder, request: c_int, ...) -> c_int;
        pub fn opus_decode_float(decoder: *mut OpusDecoder, data: *const u8, len: i32, pcm: *mut f32, frames: c_int, fec: c_int) -> c_int;
    }
}

const APPLICATION_VOIP: c_int = 2048;
const APPLICATION_AUDIO: c_int = 2049;
const SET_BITRATE: c_int = 4002;
const SET_MAX_BANDWIDTH: c_int = 4004;
const SET_VBR: c_int = 4006;
const SET_COMPLEXITY: c_int = 4010;
const SET_DTX: c_int = 4016;
const SET_VBR_CONSTRAINT: c_int = 4020;
const SET_SIGNAL: c_int = 4024;
const GET_LOOKAHEAD: c_int = 4027;
const RESET_STATE: c_int = 4028;

/// Largest packet that Opus makes for up to 60 ms.
pub const MAX_PACKET: usize = 3 * 1275 + 7;
/// Largest number of samples per channel in one packet: 120 ms.
const MAX_FRAMES: usize = 5_760;

pub fn version() -> &'static str {
    unsafe { CStr::from_ptr(ffi::opus_get_version_string()) }.to_str().unwrap_or("libopus")
}

fn check(code: c_int) -> Result<c_int, String> {
    if code >= 0 {
        return Ok(code);
    }
    let text = unsafe { CStr::from_ptr(ffi::opus_strerror(code)) };
    Err(format!("Opus: {}", text.to_string_lossy()))
}

pub struct Encoder {
    raw: *mut ffi::OpusEncoder,
    pub channels: usize,
    /// Samples per channel in one packet.
    pub frames: usize,
    packet: [u8; MAX_PACKET],
}

// The encoder has no ties to the thread that made it.
unsafe impl Send for Encoder {}

impl Encoder {
    pub fn new(c: &EncoderConfig) -> Result<Self, String> {
        let application = if c.signal == Signal::Voice { APPLICATION_VOIP } else { APPLICATION_AUDIO };
        let mut error = 0;
        let raw = unsafe { ffi::opus_encoder_create(SAMPLE_RATE as i32, c.channels as c_int, application, &mut error) };
        check(error)?;
        let encoder = Self { raw, channels: c.channels, frames: SAMPLE_RATE * c.frame_ms / 1000, packet: [0; MAX_PACKET] };
        encoder.set(SET_BITRATE, c.bitrate as c_int)?;
        encoder.set(SET_VBR, (c.mode != RateMode::Cbr) as c_int)?;
        encoder.set(SET_VBR_CONSTRAINT, (c.mode == RateMode::Cvbr) as c_int)?;
        encoder.set(SET_COMPLEXITY, c.complexity)?;
        encoder.set(SET_DTX, c.dtx as c_int)?;
        encoder.set(
            SET_SIGNAL,
            match c.signal {
                Signal::Auto => -1000,
                Signal::Voice => 3001,
                Signal::Music => 3002,
            },
        )?;
        encoder.set(
            SET_MAX_BANDWIDTH,
            match c.sample_rate {
                8_000 => 1101,
                12_000 => 1102,
                16_000 => 1103,
                24_000 => 1104,
                _ => 1105,
            },
        )?;
        Ok(encoder)
    }

    fn set(&self, request: c_int, value: c_int) -> Result<(), String> {
        check(unsafe { ffi::opus_encoder_ctl(self.raw, request, value) }).map(|_| ())
    }

    pub fn set_bitrate(&self, bitrate: u32) {
        // The value was clamped before; a refusal would only mean that the old one stays.
        let _ = self.set(SET_BITRATE, bitrate as c_int);
    }

    pub fn lookahead(&self) -> usize {
        let mut value: i32 = 0;
        unsafe { ffi::opus_encoder_ctl(self.raw, GET_LOOKAHEAD, &mut value as *mut i32) };
        value.max(0) as usize
    }

    pub fn encode(&mut self, samples: &[f32]) -> Result<&[u8], String> {
        assert_eq!(samples.len(), self.frames * self.channels);
        let len = check(unsafe {
            ffi::opus_encode_float(self.raw, samples.as_ptr(), self.frames as c_int, self.packet.as_mut_ptr(), MAX_PACKET as i32)
        })?;
        Ok(&self.packet[..len as usize])
    }
}

impl Drop for Encoder {
    fn drop(&mut self) {
        unsafe { ffi::opus_encoder_destroy(self.raw) }
    }
}

pub struct Decoder {
    raw: *mut ffi::OpusDecoder,
    channels: usize,
    buffer: Vec<f32>,
}

unsafe impl Send for Decoder {}

impl Decoder {
    pub fn new(channels: usize) -> Result<Self, String> {
        let mut error = 0;
        let raw = unsafe { ffi::opus_decoder_create(SAMPLE_RATE as i32, channels as c_int, &mut error) };
        check(error)?;
        // From complexity 7 on, the neural enhancement for low bitrates works, when it is compiled in.
        unsafe { ffi::opus_decoder_ctl(raw, SET_COMPLEXITY, 7 as c_int) };
        Ok(Self { raw, channels, buffer: vec![0.0; MAX_FRAMES * channels] })
    }

    /// Decodes one packet to interleaved samples. A damaged packet becomes silence of the same length.
    pub fn decode(&mut self, packet: &[u8]) -> &[f32] {
        let frames = unsafe {
            ffi::opus_decode_float(self.raw, packet.as_ptr(), packet.len() as i32, self.buffer.as_mut_ptr(), MAX_FRAMES as c_int, 0)
        };
        let frames = if frames >= 0 {
            frames as usize
        } else {
            let frames = (crate::ogg::packet_samples(packet) as usize).min(MAX_FRAMES);
            self.buffer[..frames * self.channels].fill(0.0);
            frames
        };
        &self.buffer[..frames * self.channels]
    }

    pub fn reset(&mut self) {
        unsafe { ffi::opus_decoder_ctl(self.raw, RESET_STATE) };
    }
}

impl Drop for Decoder {
    fn drop(&mut self) {
        unsafe { ffi::opus_decoder_destroy(self.raw) }
    }
}
