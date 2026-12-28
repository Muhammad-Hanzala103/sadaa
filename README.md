# Sadaa

**A sound recorder for Android that gives you studio filters, three hours in about 20 MB, and not a single ad.**

![Platform](https://img.shields.io/badge/Android-8.0%2B-0E5A6B) ![Languages](https://img.shields.io/badge/Kotlin%20%2B%20Rust-1B1D22) ![Codec](https://img.shields.io/badge/Opus-1.6.1-0E5A6B) ![License](https://img.shields.io/badge/License-GPL--3.0-1B1D22)

> **Status: in development.** The audio engine is written and tested. The Android app is being built; there is no download yet.

## Contents

1. [What it is](#what-it-is)
2. [Features](#features)
3. [Architecture](#architecture)
4. [Building](#building)
5. [Testing](#testing)
6. [Privacy](#privacy)
7. [Contributing](#contributing)
8. [License and credits](#license-and-credits)

## What it is

*Sadaa* (صدا) is Urdu for "voice". The recorder that comes with most phones offers one button and little else. Sadaa records straight to Opus, the most efficient open audio format, and runs the sound through the kind of filters that streamers know from OBS, in real time, on the phone.

## Features

| Part | State |
|---|---|
| Opus recording, 6 to 510 kbit/s, VBR, constrained VBR and CBR, mono and stereo | Engine done |
| Filters: gain, steady-noise reduction, neural noise reduction, low cut, hum removal, gate, expander, compressor, upward compressor, three-band equalizer, automatic level, polarity, limiter | Engine done |
| Automatic mode that measures the room and sets everything itself | Engine done |
| Rescue of a recording after a crash or an empty battery | Engine done |
| Lossless trimming, joining, fades, loudness | Engine done |
| App with library, player, editor, 30-day recycle bin, English and Roman Urdu | In progress |

## Architecture

```mermaid
flowchart LR
  Mic[Microphone] --> Kotlin[Kotlin: recording service]
  Kotlin -->|48 kHz float samples| Filters[Rust: filters]
  Filters --> Opus[libopus 1.6.1]
  Opus --> Ogg[Rust: Ogg writer]
  Ogg --> File[(.opus file)]
  File --> Player[Rust: player and editor] --> Kotlin
```

| Folder | Holds |
|---|---|
| `engine/` | The Rust library: filters, Opus, Ogg, player, editor |
| `tools/` | Scripts that prepare a computer for building |

## Building

You need Rust with the Android targets, the Android NDK and CMake with Ninja.

```sh
sh tools/setup.sh        # Windows: pwsh tools/setup.ps1
```

This downloads the source of Opus from xiph.org and checks its SHA-256.

## Testing

```sh
cd engine
cargo test                          # everything, needs a C compiler
cargo test --no-default-features    # filters and container only
```

## Privacy

No ads, no tracking, no account. Recordings stay on the phone.

## Contributing

The project will be opened to contributions with the first release.

## License and credits

Copyright © 2026 Muhammad Hanzala. Licensed under the [GNU General Public License 3.0](LICENSE) or later.

| Work | License |
|---|---|
| [Opus](https://opus-codec.org/) by Xiph.Org and contributors | BSD 3-Clause |
| [nnnoiseless](https://github.com/jneem/nnnoiseless), a Rust port of [RNNoise](https://github.com/xiph/rnnoise) | BSD 3-Clause |
| [RealFFT](https://github.com/HEnquist/realfft), [RustFFT](https://github.com/ejmahler/RustFFT) | MIT / Apache 2.0 |
