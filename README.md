<h1 align="center">Sadaa</h1>
<p align="center"><b>A sound recorder for Android with studio filters, three hours in about 20 MB, and not a single ad.</b></p>

<p align="center">
<img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-0B5D66"> <img alt="Kotlin and Rust" src="https://img.shields.io/badge/Kotlin%20%2B%20Rust-14201F"> <img alt="Opus 1.6.1" src="https://img.shields.io/badge/Opus-1.6.1-0B5D66"> <img alt="Version 1.0.1" src="https://img.shields.io/badge/version-1.0.1-14201F"> <img alt="GPL-3.0" src="https://img.shields.io/badge/license-GPL--3.0-0B5D66">
</p>

<p align="center">
<a href="https://github.com/Muhammad-Hanzala103/sadaa/releases/latest/download/Sadaa.apk"><img alt="Download Sadaa.apk" src="https://img.shields.io/badge/Download-Sadaa.apk-CF3323?style=for-the-badge&logo=android&logoColor=white"></a><br>
<sub>Android 8.0 or newer · 8.2 MB · <a href="#install">how to install</a></sub>
</p>

<p align="center">
<img src="docs/images/record.webp" width="24%" alt="First page with five simple modes"> <img src="docs/images/player.webp" width="24%" alt="Player with waveform, speed and marks"> <img src="docs/images/clean.webp" width="24%" alt="Filters on a finished recording"> <img src="docs/images/editor.webp" width="24%" alt="Editor">
</p>

## Contents

1. [What it is](#what-it-is)
2. [Features](#features)
3. [Install](#install)
4. [How to use it](#how-to-use-it)
5. [Architecture](#architecture)
6. [Building](#building)
7. [Testing](#testing)
8. [Measured](#measured)
9. [Privacy and security](#privacy-and-security)
10. [Accessibility and languages](#accessibility-and-languages)
11. [Common problems](#common-problems)
12. [Known limits](#known-limits)
13. [Roadmap](#roadmap) · [Versions](#versions) · [Contributing](#contributing) · [License and credits](#license-and-credits)

## What it is

*Sadaa* is Urdu for "voice". The recorder that comes with most phones offers one button and little else, and the ones that offer more often pay for it with advertising. Sadaa records straight to Opus, the most efficient open audio format, and sends the sound through the kind of filters that streamers know from OBS, in real time, on the phone.

It is made for two kinds of people at once:

- **Those who only want to record.** Choose what you are recording, or leave it at *Auto*, and press the red button.
- **Those who want to decide everything.** Bitrate, sample rate, microphone, gain, thirteen filters with every parameter, in any order, saved as presets.

An **i** beside every mode, setting and filter explains in plain words what it does and when to use it.

## Features

### Recording

| Feature | What it does |
|---|---|
| Five simple modes | Auto, Voice message, Lecture or meeting, Music, Smallest file |
| Auto | Measures the room, takes away its noise, brings the voice to a good level, notices music and then leaves the sound alone and raises the bitrate |
| Opus 1.6.1 | 6 to 510 kbit/s; variable, constrained and constant bitrate; mono and stereo; 8 to 48 kHz; packets of 20, 40 or 60 ms |
| Size goal | You say how long and how large, the app works out the bitrate |
| Microphone | Choice of the microphone (phone, headset, USB, Bluetooth), of its mode, and of the input gain |
| Live view | Waveform, level meter, warning when the microphone is overdriven |
| Marks | Mark a moment while recording and jump back to it later |
| Keep the original | A second file without any filter, for recordings that cannot be repeated |
| Quick start | Tile in the quick settings and a shortcut on the app icon |
| Safe | Goes on with the screen off, pauses for calls, stops in time when the storage is full, and rescues what was recorded when the phone dies in the middle |

### Filters

They work while recording, and on finished recordings under *Clean up sound*, where they can be switched during playback to hear the difference.

| Filter | Use |
|---|---|
| Low cut, hum removal | Wind, rumble, mains hum at 50 or 60 Hz |
| Steady noise | Fans, air conditioning, hiss |
| Smart noise reduction | RNNoise, a small neural network that knows voices |
| Noise gate, expander | Silence between sentences |
| Three-band equalizer | Bass, voice, treble |
| Compressor, upward compressor, automatic level | Even volume, quiet and distant speakers |
| Gain, invert polarity | Volume, phase |
| Limiter | Filters can never make the sound distort |

### Library, player, editor

- Folders, favourites, search, selection of several recordings
- Player with waveform, speed from 0.75× to 2×, marks with names, control from the lock screen
- Trim **without encoding again**, cut out a part, join recordings, fade, even out loudness to -16 LUFS. The original always stays.
- **Recycle bin** that keeps deleted recordings for 30 days
- Share as `.opus`, save a copy anywhere, copy every new recording into a folder of your choice, import Opus files

<p align="center">
<img src="docs/images/record-dark.webp" width="24%" alt="First page in Roman Urdu, dark"> <img src="docs/images/player-dark.webp" width="24%" alt="Player, dark"> <img src="docs/images/filters-dark.webp" width="24%" alt="Filters, dark"> <img src="docs/images/studio.webp" width="24%" alt="Quality settings">
</p>

## Install

Needs Android 8.0 or newer. One file serves phones with 32-bit and 64-bit ARM and x86-64 processors.

1. Download [`Sadaa.apk`](https://github.com/Muhammad-Hanzala103/sadaa/releases/latest/download/Sadaa.apk).
2. Open it on the phone. Android asks once whether your browser or file manager may install apps: allow it.
3. Open Sadaa, choose the language, press the red button, and allow the microphone.

**Updates** are installed in the same way, over the old version. Recordings and settings stay.

## How to use it

| You want to | Do this |
|---|---|
| Record without thinking | Leave *Auto* selected and press **Start recording** |
| Record a class of three hours | *Lecture or meeting*; the screen may be off |
| Get a certain file size | Filters → Size goal |
| Remove noise afterwards | Open the recording → **Clean up sound** |
| Keep only a part | Open the recording → **Edit** → drag the edges → **Keep only this part** |
| Get back something deleted | Recordings → the bin at the top → the arrow |
| Have a second copy | Settings → Backup folder |

## Architecture

Kotlin does what belongs to Android: microphone, services, database, screens. Rust does what belongs to sound: filters, Opus, the container, playback, editing.

```mermaid
flowchart LR
  Mic[Microphone] --> Service[Kotlin: recording service]
  Service -->|48 kHz float| Filters[Rust: filters]
  Filters --> Opus[libopus 1.6.1]
  Opus --> Ogg[Rust: Ogg writer]
  Ogg -->|a page every second| File[(.opus file)]
  File --> Library[Kotlin: library, Room]
  File --> Reader[Rust: decoder and filters] --> Track[Loudspeaker]
  File --> Editor[Rust: cut, join, render] --> File
  Library --> UI[Compose screens]
```

| Part | Chosen because |
|---|---|
| Rust | No pauses from garbage collection while recording, no memory errors |
| libopus, built from source | The newest encoder on every phone, whatever its Android version brings |
| nnnoiseless | RNNoise in Rust |
| Jetpack Compose, Material 3 | One set of screens for all sizes, light and dark |
| Room | The list of recordings; the files themselves stay ordinary `.opus` files |

```text
app/                 Android app
  src/main/kotlin/…/record    microphone, recording thread, service, tile
  src/main/kotlin/…/play      player and its service
  src/main/kotlin/…/data      library, database, settings, modes
  src/main/kotlin/…/ui        screens
  src/test/                   runs the real app on the computer
engine/              Rust library
  src/dsp/                    the filters and the automatic mode
  src/ogg.rs opus.rs          container and codec
  src/recorder.rs player.rs edit.rs
  tests/                      whole recordings, cut, joined, broken, rescued
tools/               scripts that prepare a computer for building
licenses/            licenses of the fonts
```

A running recording lies in a folder of its own and is written to the storage every five seconds. Only a finished one enters the library. Whatever is found in that folder at the next start was interrupted, and is repaired and added.

## Building

You need [Rust](https://rustup.rs) with the targets `aarch64-linux-android`, `armv7-linux-androideabi` and `x86_64-linux-android`, the Android SDK (platform 37) and NDK r30, CMake with Ninja, and JDK 21 or newer.

```sh
git clone https://github.com/Muhammad-Hanzala103/sadaa
cd sadaa
sh tools/setup.sh            # Windows: pwsh tools/setup.ps1. Downloads Opus and checks its SHA-256
./gradlew assembleDebug
```

Settings in `local.properties` (never committed), all optional except the SDK:

| Name | Meaning |
|---|---|
| `sdk.dir` | Android SDK |
| `sadaa.path` | More folders to look for `cargo` and `cmake`, separated by `;` |
| `sadaa.env.ANDROID_NDK_HOME`, other `sadaa.env.*` | Environment for the build of the engine |
| `sadaa.signing` | A properties file with `storeFile`, `storePassword` and `keyAlias` for release builds |
| `sadaa.hostEngine` | Folder with the engine built for this computer, for the tests of the app |
| `sadaa.screenshots` | Folder where the tests put a picture of every page |

**Release:** raise both numbers in `version.properties`, run all tests, `./gradlew assembleRelease`, and attach the file to a GitHub release under the name `Sadaa.apk`.

## Testing

```sh
cd engine && cargo test      # filters, codec, container, editor
cargo test --release -- --ignored    # speed; alone, on a machine that does nothing else
cd .. && ./gradlew test      # settings, texts, and the app itself
```

- **Engine, 36 tests:** every filter against known signals, every bitrate and channel mode, exact length, lossless cutting, damaged files, rescue after a crash, loudness, size of three hours. One of them measures speed and runs only when asked for.
- **App, 16 tests:** opens every page in both languages, light and dark, and on a small phone with letters at 150 %; edits, joins, stops, rescues and deletes real files with the real engine; checks that both languages have the same texts. The tests with the engine are skipped when `sadaa.hostEngine` is not set.

## Measured

| What | Result |
|---|---|
| Three hours of speech in *Auto* | 19.6 to 20.1 MB |
| Three hours in *Smallest file* | 14.9 to 15.0 MB |
| *Auto*, distant voice with a fan | Voice from -40 to -23 dB, pauses from -50 to -68 dB |
| *Auto*, near voice with a fan | Voice stays at -22 dB, pauses from -46 to -76 dB |
| Speed of the engine on a Xiaomi 12T, one core | No filter: 100 times faster than real time; *Auto*: 51 times; eleven filters at once: 42 times |
| Recording in *Auto* on a Xiaomi 12T, screen off (1.0.0) | 19 % of one processor core |
| The same with the app in the background | 22 % of one core |
| The same with the screen on and the moving waveform | 40 % of one core (61 % in 1.0.0), 66 MB of memory |
| Cold start on a Xiaomi 12T | 0.23 to 0.41 s |
| Size of the app | 8.2 MB for three kinds of processors |

On the Xiaomi 12T (Android 15) a recording of 1:42 was made with version 1.0.0 and the microphone: marked, paused, resumed, with the screen off and locked for part of it, saved, played, and deleted for good. Version 1.0.1 was installed over it, kept the recordings, and made one of 1:08 in the same way, without locking the screen. Other phones, headsets, USB microphones and recordings of several hours have not been tried yet.

The sizes and levels come from 50 seconds of synthetic speech with artificial fan noise, scaled up to three hours. Real rooms differ, and louder or livelier recordings are larger.

## Privacy and security

- **No internet permission.** Android itself makes sure that nothing can be sent.
- No advertising, no tracking, no account.
- Recordings lie in the private folder of the app, where other apps cannot read them. They leave it only when you share, save or back them up.
- Permissions: microphone, notifications (to show that a recording runs), and running in the background while recording or playing.
- While paused the microphone is really off, and the green dot of Android goes out.

Please ask people before you record them. In many countries this is the law.

## Accessibility and languages

English and Roman Urdu, switched at the top of the first page. Light, dark, or like the phone. All controls have names for screen readers, waveforms can be moved with them, colours never carry a meaning alone, and the pages follow the letter size of the phone.

## Common problems

| Problem | Solution |
|---|---|
| Recording stops when the screen is off | Some makers stop apps to save battery. In the phone settings, set the battery use of Sadaa to *No restrictions* |
| Voice sounds watery | Lower the strength of *Steady noise* or *Smart noise reduction* |
| First syllables are missing | Lower the opening level of the *Noise gate* |
| "Another app has the microphone" | End the call or the other app; Android gives the microphone to one app at a time |
| Another program does not know `.opus` | Current versions of VLC, Chrome, Firefox and WhatsApp play it |

## Known limits

- Phone calls cannot be recorded: Android does not allow it.
- Stereo needs a phone that gives apps two microphones.
- Sound that was already overdriven in the microphone cannot be repaired; the warning helps to avoid it.
- Removing the app removes its recordings, unless you choose to keep the data. Use the backup folder.

## Roadmap

- Upload to Google Drive and links for sharing, as a choice

## Versions

| Version | |
|---|---|
| [1.0.1](https://github.com/Muhammad-Hanzala103/sadaa/releases/tag/v1.0.1) | A third less work for the processor on the recording page; the year in the list of recordings; clearer names for screen readers |
| [1.0.0](https://github.com/Muhammad-Hanzala103/sadaa/releases/tag/v1.0.0) | First version |

## Contributing

Reports and suggestions are welcome as [issues](https://github.com/Muhammad-Hanzala103/sadaa/issues). Changes to the engine need a test, changes to texts are needed in both languages.

## License and credits

Copyright © 2026 Muhammad Hanzala. Licensed under the [GNU General Public License 3.0](LICENSE) or later.

| Work | License |
|---|---|
| [Opus](https://opus-codec.org/) by Xiph.Org and contributors | BSD 3-Clause |
| [nnnoiseless](https://github.com/jneem/nnnoiseless) by Joe Neeman, after [RNNoise](https://github.com/xiph/rnnoise) by Jean-Marc Valin | BSD 3-Clause |
| [RealFFT](https://github.com/HEnquist/realfft), [RustFFT](https://github.com/ejmahler/RustFFT) | MIT / Apache 2.0 |
| [Figtree](https://github.com/erikdkennedy/figtree) by Erik Kennedy, [Fraunces](https://github.com/undercasetype/Fraunces) by Undercase Type | SIL OFL 1.1 |
| AndroidX, Kotlin | Apache 2.0 |

The names of the filters follow [OBS Studio](https://obsproject.com/), so that those who know it feel at home. No code of OBS is used.
