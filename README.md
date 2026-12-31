<div align="center">

<img src="docs/images/icon.webp" width="112" alt="">

# Kibo

### A fast, private keyboard for Android.

Swipe or tap, make it look the way you like, and keep every word on your phone.

![Android 12+](https://img.shields.io/badge/Android-12%2B-3DDC84?logo=android&logoColor=white)
![Rust](https://img.shields.io/badge/engine-Rust-DEA584?logo=rust&logoColor=black)
![Offline](https://img.shields.io/badge/network-none-222222)
![MIT](https://img.shields.io/badge/license-MIT-blue)

**[Download the latest release](https://github.com/iannellilorenzo/Kibo/releases/latest)**

<img src="docs/images/hero.webp" width="860" alt="Kibo in liquid glass, over a photo and in neon, with a rainbow trail following a swiped word">

</div>

## Why Kibo

- **Private by design.** A keyboard sees everything you write, so Kibo does not ask for the internet permission. Android itself
  keeps it off the network.
- **Quick.** Touches, predictions and swipes run in an engine written in Rust for this keyboard. It reads your swipe while
  your finger is still moving.
- **Yours.** It learns your words and where your fingers land, and almost everything about it can be changed or turned off.

## A look of your own

<img src="docs/images/themes.webp" alt="Eight keyboards: Material You, Light, Dark, AMOLED, liquid glass, one over a photo, neon and typewriter">

**Keys of any material.** Flat as in Material You, outlined in neon, thick as real ones, cut out like a comic, or liquid glass:
it bends and blurs what is behind it, and its light moves as you tilt the phone.

**Themes of your own.** Start from one of the nineteen that come with Kibo, pick the colors, or put photos, a GIF, a piece of
video or a moving aurora under the keys. Themes can take turns between day and night, change with the app you are in, and be shared as a file.

**Down to the details.** Font, shape and size of the keys, their sound, the light they give off, the trail of your swipes. Move
letters and symbols where you want them, add a number row, or drag the edges to resize it all.

## Writing that keeps up

**Swipe and tap, freely mixed.** Kibo weighs the path of your finger, how common a word is, what you usually write and the
words around it. When the next word leaves no doubt that a swipe was misread, it goes back and fixes it.

**Autocorrect that you control.** It knows a finger that slipped from a word it has never seen. What you typed stays in the bar
until the next key, one tap away. Refuse a correction a few times, and Kibo stops making it.

**Several languages at once.** Italian and English are built in, with more than 160,000 words each. Spanish, German and French
have dictionaries to download beside the app. Mix languages in one message, and Kibo follows.

**A bar that helps.** Dates, conversions, time zones, sums, alarms and timers are worked out as you write them.

<img src="docs/images/bar.webp" alt="The suggestion bar with a date, a conversion, a time zone and an alarm worked out from the text">

## Everything within reach

<table>
<tr>
<td width="50%"><img src="docs/images/undo.webp" alt="A pill in the suggestion bar that undoes a correction"><br><b>Second thoughts welcome.</b> Undo a correction from the bar, or go back step by step through all you wrote.</td>
<td width="50%"><img src="docs/images/one-handed.webp" alt="One-handed mode"><br><b>One hand is enough.</b> Keys, suggestions, tools and panels all move under your thumb. It can float, too.</td>
</tr>
<tr>
<td><img src="docs/images/clipboard.webp" alt="The clipboard panel"><br><b>A clipboard that remembers.</b> Search it, pin what you need, sort it into folders. The rest expires by itself.</td>
<td><img src="docs/images/stickers.webp" alt="The sticker panel"><br><b>Stickers you make.</b> From photos, GIFs and videos, with texts, drawings, effects and sound, or brought over from WhatsApp.</td>
</tr>
<tr>
<td><img src="docs/images/emoji.webp" alt="The emoji panel"><br><b>Emoji by name.</b> Type a colon and the start of the name, or combine two into a sticker.</td>
<td><img src="docs/images/tools.webp" alt="The panel with all the tools"><br><b>Tools for text.</b> Find and replace, QR codes, lists and formatting, in a toolbar you arrange. Hold the space bar for a trackpad.</td>
</tr>
</table>

There is a lot more: **[see everything Kibo does](docs/FEATURES.md)**.

## Privacy

- **No network access**, and no microphone: voice typing is handed to the voice keyboard you already use.
- **Sensitive fields are left alone.** Nothing is learned from passwords, or where an app asks not to. Incognito does the same
  with one tap, or by itself in the apps you pick.
- **Permissions only for what you use:** images for screenshots in the clipboard, contacts for names in the suggestions.
- **You decide what is kept.** Learned words can be reviewed and forgotten one by one, and backups can be locked with a password.

## Install

1. Download `app-release.apk` from the [latest release](https://github.com/iannellilorenzo/Kibo/releases/latest) and open it.
   You need Android 12 or later on a 64-bit ARM phone.
2. Open Kibo: a short welcome helps you turn it on, and pick languages and a look.

Kibo's own screens are in English and Italian, and work with TalkBack.

---

## Under the hood

Kotlin handles Android: the input method, the views, the settings. Rust handles what has to be fast. The
Android side has no third-party libraries.

| Part | Built with | What it does |
| :--- | :--- | :--- |
| Interface | Kotlin and Android Views | Draws keyboard and settings in code, with no XML layouts and no Compose |
| Engine | Rust | Hit testing, predictions, correction, swipe decoding, personal tuning |
| Bridge | JNI | Returns each key action packed in one 64-bit value, and stops Rust panics before they reach Android |
| Storage | Device-protected storage | Makes the keyboard available before the first unlock after a restart |

**Reading a swipe.** The trace is smoothed and measured in keys rather than pixels. Only words that start and end near its two
ends are considered; dynamic programming then compares the trace with the ideal path of each. Word frequency, your habits and the
words on both sides settle the rest.

**Correcting a word.** Dictionaries live in a trie, explored with a beam search. A wrong letter costs as much as the tap was far
from where you usually hit the right key.

### Build from source

You need JDK 17 or later, the Android SDK and NDK, and Rust with `cargo-ndk`:

```bash
rustup target add aarch64-linux-android
cargo install cargo-ndk
./gradlew installDebug              # builds the engine too, and installs on a connected phone
./gradlew testDebugUnitTest         # Kotlin tests
cd krust-engine && cargo test --lib # Rust tests
```

The app is in `app/src/main/java/com/iannox/kibo/`, with a package for each area, the engine in `krust-engine/src/`, and the
scripts that build the vocabularies and the `dictionaries/` in `tools/`.

## License

Kibo is released under the [MIT License](LICENSE). It includes work by others, under their own terms:

- emoji order, names and keywords from Unicode and its CLDR project, under the
  [Unicode License](LICENSES/Unicode-3.0.txt);
- built-in and downloadable words from the word lists of the Android Open Source Project, under the
  [Apache License 2.0](LICENSES/Apache-2.0.txt);
- everyday words those lists lack, their weight, which words go together and which come next, estimated from the sentences of
  [Tatoeba](https://tatoeba.org), under [CC BY 2.0](https://creativecommons.org/licenses/by/2.0/);
- most icons from Google's Material Icons, under the [Apache License 2.0](LICENSES/Apache-2.0.txt);
- the dictionary WOFF2 fonts are packed with, from [Brotli](https://github.com/google/brotli), under the
  [MIT License](LICENSES/Brotli-MIT.txt).
