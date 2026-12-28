use super::*;
use crate::{gain_to_db, meter::Level, SAMPLE_RATE};
use std::f32::consts::TAU;

fn sine(hz: f32, db: f32, seconds: f32) -> Vec<f32> {
    let gain = db_to_gain(db);
    let frames = ((SAMPLE_RATE as f32 * seconds) as usize).next_multiple_of(BLOCK);
    (0..frames).map(|i| gain * (TAU * hz * i as f32 / SAMPLE_RATE as f32).sin()).collect()
}

/// White noise from a fixed sequence, so every run is the same.
fn noise(db: f32, seconds: f32) -> Vec<f32> {
    let mut x = 0x2545_f491_4f6c_dd1du64;
    let gain = db_to_gain(db) * 3f32.sqrt();
    let frames = ((SAMPLE_RATE as f32 * seconds) as usize).next_multiple_of(BLOCK);
    (0..frames)
        .map(|_| {
            x ^= x << 13;
            x ^= x >> 7;
            x ^= x << 17;
            gain * ((x >> 40) as f32 / (1u64 << 23) as f32 - 1.0)
        })
        .collect()
}

fn run(filter: &mut dyn Filter, mut sound: Vec<f32>, channels: usize) -> Vec<f32> {
    sound.chunks_exact_mut(BLOCK * channels).for_each(|b| filter.process(b, channels));
    sound
}

fn chain(kind: &str, params: &[(&str, f32)]) -> Chain {
    Chain::new(&[FilterConfig::new(kind, params)], 1)
}

/// Average level of the last half, when everything has settled.
fn settled(sound: &[f32]) -> f32 {
    Level::of(&sound[sound.len() / 2..]).rms_db()
}

/// Change in dB that a filter makes to a tone.
fn effect(kind: &str, params: &[(&str, f32)], hz: f32, db: f32) -> f32 {
    let input = sine(hz, db, 2.0);
    settled(&run(&mut chain(kind, params), input.clone(), 1)) - settled(&input)
}

fn near(value: f32, wanted: f32, tolerance: f32) {
    assert!((value - wanted).abs() <= tolerance, "{value} is not {wanted} ± {tolerance}");
}

#[test]
fn gain_and_polarity() {
    near(effect("gain", &[("gainDb", 6.0)], 440.0, -20.0), 6.0, 0.01);
    assert_eq!(run(&mut chain("invert", &[]), vec![0.25; BLOCK], 1), vec![-0.25; BLOCK]);
}

#[test]
fn low_cut_takes_rumble_and_leaves_voices() {
    assert!(effect("lowCut", &[("hz", 100.0)], 30.0, -10.0) < -35.0);
    near(effect("lowCut", &[("hz", 100.0)], 100.0, -10.0), -3.0, 0.3);
    near(effect("lowCut", &[("hz", 100.0)], 400.0, -10.0), 0.0, 0.2);
}

#[test]
fn hum_goes_with_its_overtones() {
    for hz in [50.0, 100.0, 150.0, 300.0] {
        assert!(effect("hum", &[("hz", 50.0)], hz, -20.0) < -30.0, "{hz}");
    }
    near(effect("hum", &[("hz", 50.0)], 1000.0, -20.0), 0.0, 0.2);
}

#[test]
fn equalizer_bands() {
    let bands = [("lowDb", 6.0), ("midDb", -4.0), ("highDb", 9.0)];
    near(effect("eq", &bands, 60.0, -30.0), 6.0, 0.5);
    near(effect("eq", &bands, 2000.0, -30.0), -4.0, 1.5);
    near(effect("eq", &bands, 16_000.0, -30.0), 9.0, 0.5);
}

#[test]
fn compressor_follows_its_ratio() {
    let settings = [("thresholdDb", -20.0), ("ratio", 4.0), ("attackMs", 1.0), ("releaseMs", 200.0)];
    // 12 dB over the threshold become 3 dB.
    near(effect("compressor", &settings, 1000.0, -8.0), -9.0, 0.7);
    near(effect("compressor", &settings, 1000.0, -30.0), 0.0, 0.05);
}

#[test]
fn expander_and_upward_compressor() {
    let settings = [("thresholdDb", -40.0), ("ratio", 2.0), ("attackMs", 1.0), ("releaseMs", 200.0)];
    near(effect("expander", &settings, 1000.0, -50.0), -10.0, 0.8);
    near(effect("expander", &settings, 1000.0, -20.0), 0.0, 0.05);
    let settings = [("thresholdDb", -20.0), ("ratio", 0.5), ("attackMs", 1.0), ("releaseMs", 200.0)];
    near(effect("upward", &settings, 1000.0, -40.0), 10.0, 0.8);
    near(effect("upward", &settings, 1000.0, -5.0), 0.0, 0.05);
    near(effect("upward", &settings, 1000.0, -80.0), 0.0, 0.05);
}

#[test]
fn gate_opens_and_closes() {
    let settings = [("openDb", -30.0), ("closeDb", -36.0), ("holdMs", 50.0), ("releaseMs", 50.0)];
    assert!(settled(&run(&mut chain("gate", &settings), noise(-50.0, 1.0), 1)) < -100.0);
    near(effect("gate", &settings, 1000.0, -20.0), 0.0, 0.05);
    let mut sound = sine(1000.0, -10.0, 1.0);
    sound.extend(noise(-50.0, 1.0));
    assert!(settled(&run(&mut chain("gate", &settings), sound, 1)[72_000..]) < -100.0);
}

#[test]
fn limiter_never_passes_the_ceiling() {
    let ceiling = db_to_gain(-1.0);
    let mut sound = noise(3.0, 1.0);
    sound.extend(sine(80.0, 12.0, 1.0));
    sound[1000] = 40.0;
    for channels in [1, 2] {
        let out = run(&mut Limiter::new(-1.0, 60.0), sound.clone(), channels);
        let peak = out.iter().fold(0f32, |m, s| m.max(s.abs()));
        assert!(peak <= ceiling, "{}", gain_to_db(peak));
        assert!(peak > ceiling * 0.9, "the limiter wastes room: {}", gain_to_db(peak));
    }
    // Quiet sound only arrives later.
    let quiet = sine(440.0, -10.0, 0.5);
    let out = run(&mut Limiter::new(-1.0, 60.0), quiet.clone(), 1);
    for (a, b) in out[Limiter::LOOKAHEAD..].iter().zip(&quiet) {
        assert!((a - b).abs() < 1e-5);
    }
}

#[test]
fn level_lifts_a_distant_voice_but_not_the_room() {
    // Syllables: sound and pause in turn, 40 dB apart.
    let mut speech = sine(300.0, -40.0, 20.0);
    for (i, s) in speech.iter_mut().enumerate() {
        if i / 14_400 % 2 == 1 {
            *s *= 0.01;
        }
    }
    let mut level = AutoLevel::new(-20.0, 24.0);
    run(&mut level, speech, 1);
    near(level.gain_db, 23.0, 1.5);

    let mut level = AutoLevel::new(-20.0, 24.0);
    run(&mut level, noise(-45.0, 10.0), 1);
    near(level.gain_db, 0.0, 3.0);
}

#[test]
fn noise_reduction_quietens_a_fan() {
    let input = noise(-35.0, 6.0);
    let before = settled(&input);
    let strong = settled(&run(&mut chain("noise", &[("reductionDb", 40.0)]), input.clone(), 1)) - before;
    let light = settled(&run(&mut chain("noise", &[("reductionDb", 6.0)]), input, 1)) - before;
    assert!(strong < -20.0, "{strong}");
    near(light, -6.0, 1.0);
}

#[test]
fn noise_reduction_mixes_in_step() {
    // Reduced and original sound must lie exactly on each other, or voices would sound hollow.
    let input = noise(-20.0, 1.0);
    let out = run(&mut NoiseReduction::new(200.0, 1), input.clone(), 1);
    let score = |delay: usize| -> f32 { (10_000..40_000).map(|i| out[i] * input[i - delay]).sum() };
    let best = (0..2_000).max_by(|a, b| score(*a).total_cmp(&score(*b))).unwrap();
    assert_eq!(best, NoiseReduction::LATENCY);
}

#[test]
fn stereo_channels_stay_apart() {
    let all = ["gain", "steady", "noise", "lowCut", "hum", "eq", "compressor", "expander", "gate", "upward", "level", "limiter"];
    let configs: Vec<_> = all.iter().map(|k| FilterConfig::new(k, &[])).collect();
    let mut sound = vec![0.0; BLOCK * 2 * 100];
    for (frame, s) in sound.as_chunks_mut::<2>().0.iter_mut().zip(sine(500.0, -15.0, 1.0)) {
        frame[0] = s;
    }
    let out = run(&mut Chain::new(&configs, 2), sound, 2);
    assert!(out.as_chunks::<2>().0.iter().all(|f| f[1].abs() < 1e-4));
}

#[test]
fn broken_settings_and_samples_do_no_harm() {
    let wild = [f32::NAN, f32::INFINITY, -1e30, 1e30];
    for kind in
        ["gain", "steady", "noise", "lowCut", "hum", "gate", "expander", "compressor", "upward", "eq", "level", "limiter", "unknown"]
    {
        for value in wild {
            let keys = [
                "gainDb",
                "reductionDb",
                "hz",
                "openDb",
                "closeDb",
                "ratio",
                "thresholdDb",
                "attackMs",
                "releaseMs",
                "holdMs",
                "kneeDb",
                "lowDb",
                "targetDb",
                "ceilingDb",
            ];
            let params: Vec<_> = keys.iter().map(|k| (*k, value)).collect();
            let out = run(&mut chain(kind, &params), noise(-10.0, 0.2), 1);
            assert!(out.iter().all(|s| s.is_finite()), "{kind} {value}");
        }
    }
}

#[test]
fn auto_tells_music_from_a_quiet_room() {
    let mut auto = AutoChain::new(1);
    let out = run(&mut auto, noise(-45.0, 12.0), 1);
    assert!(!auto.is_music(), "a fan is not music");
    assert!(settled(&out) < -60.0, "{}", settled(&out));
}
#[test]
fn steady_noise_goes_at_every_loudness() {
    for db in [-25.0, -35.0, -45.0, -55.0, -70.0] {
        let input = noise(db, 4.0);
        let change = settled(&run(&mut chain("steady", &[("reductionDb", 15.0)]), input.clone(), 1)) - settled(&input);
        near(change, -14.0, 1.6);
    }
}

#[test]
fn steady_noise_leaves_a_voice_in_noise() {
    // Syllables 25 dB above the noise.
    let mut voice = sine(400.0, -15.0, 6.0);
    for (i, s) in voice.iter_mut().enumerate() {
        *s *= (i / 9_600 % 2) as f32;
    }
    let mixed: Vec<f32> = voice.iter().zip(noise(-40.0, 6.0)).map(|(a, b)| a + b).collect();
    let out = run(&mut chain("steady", &[("reductionDb", 15.0)]), mixed, 1);
    let from = SteadyNoise::LATENCY + 192_000;
    // 20 ms after the start of a syllable everything is there again; in the pause only quiet noise.
    let syllable = |i: usize| Level::of(&out[from + i * 9_600 + 1_500..from + (i + 1) * 9_600 - 500]).rms_db();
    near(syllable(1), -18.0, 0.7);
    assert!(syllable(2) < -50.0, "{}", syllable(2));
}

#[test]
fn steady_noise_without_noise_changes_nothing() {
    // The reduction is the lowest gain, so with 0 dB the sound must come out as it went in.
    let input = noise(-20.0, 0.5);
    let out = run(&mut SteadyNoise::new(0.0, 1), input.clone(), 1);
    for (a, b) in out[SteadyNoise::LATENCY..].iter().zip(&input) {
        assert!((a - b).abs() < 1e-5);
    }
}
