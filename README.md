# Kibo

**Kibo** is a lightweight, privacy-first, 100% offline Android keyboard (IME) built with a native Kotlin UI and a high-performance Rust core engine (**Krust**).

Designed for speed, zero bloat, and full local ownership: no internet permission, no telemetry, no cloud sync, and full Direct Boot compatibility.

---

## Tech Stack

| Layer | Technology | Role |
| :--- | :--- | :--- |
| **UI & Android IME** | Kotlin, Android SDK Views (`InputMethodService`, `Canvas`, `PopupWindow`) | Zero-XML programmatic UI, custom tapered glide trail rendering, directional accent popups, Material You & OLED `#000000` themes |
| **Core Engine** | Rust (`cdylib`, `OnceLock`, `RwLock`) | Touch hitbox resolution, shift/caps state machine, Trie beam-search prediction, probabilistic glide typing decoder |
| **FFI Bridge** | JNI (`KrustBridge` ↔ `krust-engine`) | Bit-packed 64-bit command responses (`Long`) to minimize JNI overhead and allocations on touch events |
| **Storage & IPC** | `DeviceProtectedStorage`, SQLite/Prefs, `ContentProvider` | Direct Boot support (works before first unlock) and `InputConnectionCompat.commitContent` image pasting |
| **Build System** | Gradle (Kotlin DSL) + Cargo (`aarch64-linux-android`) | Automatic cross-compilation of `libkrust_engine.so` via `:app:buildRustJni` |

---

## Key Features

### Typing & Prediction Engine (`krust-engine`)

* **Glide Typing (Swipe):** Scores every word of the lexicon as a likelihood of the drawn path plus a language prior (see [How glide typing works](#how-glide-typing-works)), with async live preview while the finger moves and a tapered or smooth trail in a custom color. Spacing works as on Gboard: a glided word gets no space after it until something follows (the next glide or letter brings it, punctuation sticks to the word), so a sent message or a new line never ends in a stray space; Backspace takes the whole glided word, and an alternative picked from the bar swaps it in place. A word typed by taps right before a swipe is corrected as Space would.
* **Adaptive Context:** Learns which words you actually write and which word usually precedes them (a word no dictionary knows counts from its second use, or at once if you pick it from the bar or undo its correction, so a typo that slips through once is not kept from then on), then favors them in later swipes. Words rejected right after a swipe (picked from the suggestion bar instead, or deleted with backspace) are unlearned. Habits are kept per language: a word you write in Spanish is no habit in Italian. Word pairs shipped in AOSP `.dict` files add sentence context from day one.
* **Learned Words Manager:** Lists every learned word with how often you used it, with a fuzzy search that ignores case, accents and punctuation, tolerates typos and works in any script; forget single words or everything. Words that look like slips of a dictionary word (no dictionary lists them, one letter or key away from a word autocorrect would confidently write, e.g. `cjao` → `ciao`) are listed first with the word they likely meant, and can be forgotten together, or kept as written so they are never flagged again.
* **Offline Word Prediction & Spatial Autocorrect:** Prefix-tree (Trie) beam search with spatial tap-distance error modeling measured in key units (a diagonal neighbour is as near as a side one: `cjao` → `ciao`), slips on the first letter (`xiao` → `ciao`), letters typed twice or swapped, and letters left out (`qundo` → `quando`); a diagnostics section in Settings shows the candidates weighed for a typed word, with scores, dictionary counts and whether you taught it the word, and copies the result, per-language word frequencies (`IT`, `EN`, `ES`, `DE`, `FR`), and adaptive local word learning. The word before the cursor ranks the corrections of a typo, from your own word pairs and those of AOSP dictionaries, but never overrides a word typed correctly. Names that dictionaries only list capitalized (`Xiao`) give way to a far more common word a key away when typed in lowercase or at a sentence start (`xiao` → `ciao`), but stay when capitalized mid-sentence. Letters that spell no known word (a name, slang) stay as typed unless a correction is confident: a frequent word wins over a slip or two, a rare one only over a near miss (`cjao` → `ciao`, while `Kibo` stays and `Kilo` is offered beside it). Words run together are split (`ciaocome` → `ciao come`), also when a key above the space bar was hit instead of Space (`ciaobcome`).
* **Next-Word Suggestions:** Once a word ends, the bar offers the words likely to follow it: the ones you wrote after it before, then the word pairs of AOSP dictionaries. Not in address fields, nor where nothing may be learned.
* **Smart Autocorrect & Revert Pill:** Automatically underlines corrected words (`SuggestionSpan` + custom `ColoredUnderlineSpan`). As on Gboard, the bar shows what you typed on the left and the word Space will write in the middle. Tapping an underlined word brings up a revert pill (`↩ "original" | ✕`) beside other readings of what you typed, to restore the exact input or pick another word; the cursor lands after the word and one space, which the next Space or punctuation treats like any soft space, so nothing doubles. A word edited since its correction (a letter added or removed) no longer offers the pill, and typing on updates the bar at once. Typos are read with the keyboard in mind: an extra letter next to the key meant is a slip, one far from it is not (`lho` is never read as `lo`). Words are corrected when they end with Space, punctuation, a closing bracket or a quote (`cjao,` → `ciao,`, `(cjao)` → `(ciao)`), except inside URLs, emails and file names, and never in address or password fields. Accents and apostrophes the taps leave out are written for you (`perche` → `perché`, `lho` → `l'ho`); a valid word you typed is only replaced by a far more common spelling (Italian `pero` → `però`, while Spanish `esta` stays). Backspace right after a correction undoes it too (can be turned off), and the restored word is not corrected again.
* **Smart Spacing & Capitalization:** Punctuation typed after a space moves in front of it (`word ,` → `word, `), a Space tapped after a suggestion pick confirms the inserted space instead of doubling it, English `i` on its own becomes `I`, and a quick double Space ends the sentence (`word. `, can be turned off). Auto-capitalization follows the editor's own caps mode wherever the cursor lands and stays off in email, URL and password fields.
* **Closing Brackets & Quotes:** Typing an opening bracket or quote writes its pair with the cursor in between, or wraps the selected text; typing the closer steps over it, and Backspace on an empty pair removes both. Each pair is switched on its own in Text correction: `()`, `[]`, `{}`, `«»` and `“”` start on, while `<>`, straight `""` and backticks start off, since they double as "less than", inch marks and code. Nothing is paired right before a word, and a straight quote after a word closes rather than opens.
* **Remove from the bar:** Drag any suggestion up to remove it at once (the bar offers Undo for a few seconds), or long-press it and confirm, dictionary words included (an elided one like `dell'acqua` removes `acqua`). A removed dictionary word you type out in full stays as typed, while a removed word only you wrote is corrected again like any typo. Removed words are listed next to the learned ones in Settings and can be restored there, or by picking them from the bar.

### Ergonomic Layouts & Gestures

* **Gboard-Aligned 10-Column Grid:** Standard `QWERTY`, `?123` symbols (with `/` on page 1), `=\<` extended symbols, dedicated Numpad laid out like a computer's numeric pad, `7 8 9` on top and `1 2 3` above the `0` (long-press `?123`), and automatic split-keyboard mode in landscape.
* **Per-Language Layouts & Accents:** Long-press offers the accents of the active language first, in LatinIME's per-language order (Italian `è` first, Spanish and English `é` first), so lifting right away writes the accent; the digit of the key's top-row position comes last and stays as the key's hint. Every language has its own letter layout, starting from Gboard's (QWERTY, Spanish with `ñ`, German QWERTZ with `ü ö ä`, French AZERTY with an apostrophe key): edit any of them key by key and copy one onto another. The space bar names the language. Letters with a key of their own (`ñ`, `ä`, `ö`, `ü`, ...) are glided over that key, not their base letter's. Keys on the right half open popups leftward with reversed order so the primary character sits directly above your thumb.
* **Keys That Follow the Field:** In a URL field (a browser's address bar) the comma key becomes `/` and a long press on the period offers `.com`, the language's country domain, `.net`, `.org` and `.info`; email fields get `@` and the same domains.
* **Accents While Rolling:** A finger landing on the next key while another still holds an accent popup writes the accent picked first, as LatinIME does, instead of dropping it.
* **Custom Key Mapping:** Swap any letter or symbol position in Settings with automatic conflict swapping.
* **Precision Gesture Controls:** Spacebar cursor trackpad, spacebar hold for IME picker, backspace swipe/hold word deletion, and configurable long-press / repeat timings.
* **One-Handed Mode:** The keys shrink to one side (width adjustable); buttons beside them switch sides or restore full width. Toggle it from Settings or the toolbar; in landscape a split layout takes precedence.

### Emoji, Command Toolbar & Clipboard Manager

* **Emoji Panel:** Every Unicode 15.1 emoji the system font can draw, in the CLDR order keyboards use, with category tabs (the current one in an accent color you pick), a Recent tab, a long press that names an emoji (its CLDR name in the active language) or, for one with skin tones, lists each tone under its own name; the tone picked is remembered per emoji, and a default skin tone in Settings applies to every other one in the grid, the Recent tab, search and suggestions and a Backspace that deletes whole emoji sequences. Search finds emoji by their CLDR names and keywords in the active language and in English, typed on the regular keys. The ABC key back to the letters has its own color, dark by default. You choose where it opens from: a toolbar button, a long press on the comma (the default, as on Gboard) or a key of its own beside the space bar.
* **Emoji Suggestions:** A word that names an emoji offers it in the suggestion bar (`pizza` → 🍕); a tap writes it after the word. Can be turned off.

* **Customizable Command Toolbar:** Reorderable via drag-and-drop (`Scrollable 1-row` or `Multi-row wrap`) with tools for Clipboard, Undo/Redo, cursor arrows, selection anchor mode, Select Word/All, Cut/Copy/Paste, Forward Delete, and line/word jumps. A long press on a tool shows its name, except on the arrows and Forward Delete, where holding repeats. Undo and Redo work in every app, Chrome and WhatsApp included: Kibo keeps its own history of what it wrote (a word, a correction or a glide per step) and clears it whenever the app changes the text itself, so an undo never lands in the wrong place; past that history it sends Ctrl+Z / Ctrl+Shift+Z as a hardware keyboard would.
* **Smart Clipboard & Auto-Screenshots:** Captures copied text and automatically detects new screenshots from `MediaStore` without needing to tap system "Copy". Supports pinning, swipe-to-delete, and direct image insertion into compatible apps. Items expire on a timer you set (pinned ones on a longer one) that runs from the copy itself, so opening the keyboard again never restarts it; at expiry the item is deleted from storage even if the keyboard stays closed, and leaves the system clipboard too, so it no longer pastes anywhere. Clips that password managers mark as sensitive are never saved.

### Multi-Language, Dictionaries & Themes

* **Multilingual Support:** Seamless switching between **Italian (`IT`)**, **English (`EN`)**, **Spanish (`ES`)**, **German (`DE`)** and **French (`FR`)** via the spacebar; German and French need an imported dictionary.
* **Extensible Dictionaries:** Small bundled IT+EN vocabulary plus imported dictionaries, each tagged with its languages: `.txt` / `.tsv` frequency lists (`word freq`, `rank word freq` or one word per line) and AOSP binary `main_xx.dict` files (format 2/201/202, words and word pairs; e.g. HeliBoard's), validated at import with their word count shown in Settings. The import starts from the dictionary's own language (from an AOSP header) so that one language's words never leak into another. AOSP dictionaries also bring elided and contracted forms (`l'ho`, `c'era`, `don't`), which plain frequency lists split apart. Their curated spellings, and the words you write yourself, outrank tokenizer debris from frequency lists (`lho` → `l'ho` even with both loaded); an elision no dictionary knows (`dell'acqua`) is learned as its word (`acqua`). Alongside them, a highest-priority Personal Dictionary (exact-case preservation, text shortcuts, and Gboard TSV import/export).
* **Themes:** Material You (`Dynamic`), `Dark`, true `#000000` `AMOLED`, and `Light`, plus customizable suggestion highlight styles (Bold or Accent color with custom Hex support).
* **Key Style & Feedback:** Key corner radius, key spacing, label size, glide trail width, extra bottom padding, the height of each row on its own, and an optional key click with its own volume. Keys sink slightly while pressed, and optional key hints show each letter's first long-press character in its corner.
* **Settings You Can Search:** A Material 3 home page (setup card that tracks whether Kibo is enabled and active, then one entry per section with its icon and summary) that opens each section as its own page (Appearance, Toolbar, Clipboard, Layout, Text correction, Dictionaries, Glide typing, Keys & feedback, Backup), sliding in and following the predictive back gesture home; fuzzy search across every setting of every page, and numeric settings that take a typed value (clamped to their range, with a one-tap reset to default).
* **Live Preview & Backup:** Each page's ⋮ menu holds its preview, reset (asks first) and lock. The preview redraws as you change theme, key style, number row, language, row heights or padding. All settings, every language's layout included, export to a JSON file and import back on any device. You choose whether the personal dictionary (with shortcuts) and imported dictionaries come along; learned words and the clipboard never do.

---

## Project Architecture

```text
┌─────────────────────────────────────────────────────────────┐
│                    Android App (Kotlin)                     │
│  KiboImeService ──► KeyboardView (Canvas / Popups / Views)  │
│        │                 │                                  │
│        ▼                 ▼                                  │
│   KiboPrefs      KiboClipboardProvider (commitContent URI)  │
└────────┬────────────────────────────────────────────────────┘
         │  JNI (Bit-packed 64-bit commands & float arrays)
         ▼
┌─────────────────────────────────────────────────────────────┐
│                   krust-engine (Rust)                       │
│  lib.rs (JNI FFI & State Machine)                           │
│     ├──► Touch hitboxes, Shift/Caps, Layout modes           │
│     ├──► Directional symbol tables                          │
│     └──► predictor.rs                                       │
│            ├──► Trie + Spatial Beam Search (Autocorrect)    │
│            └──► Path-likelihood Glide Decoder + History     │
└─────────────────────────────────────────────────────────────┘
```

---

## Repository Structure

```text
Kibo/
├── app/
│   └── src/main/
│       ├── java/com/iannox/kibo/
│       │   ├── KiboImeService.kt         # InputMethodService lifecycle, text commit & autocorrect tracking
│       │   ├── KeyboardView.kt           # Programmatic key grid, touch routing, popups & glide trail
│       │   ├── KeyboardLayouts.kt        # Per-language letter rows and long-press accents
│       │   ├── KeyboardPreviewView.kt    # Settings sketch of the keyboard, redrawn from saved style
│       │   ├── KrustBridge.kt            # JNI declarations and packed-command constants
│       │   ├── KiboPrefs.kt              # Direct-boot SharedPreferences, clipboard & dictionary storage
│       │   ├── KiboDictionaryLoader.kt   # Async dictionary parser (.dict / .txt / .tsv)
│       │   ├── KiboClipboardProvider.kt  # File/ContentProvider for pasting clipboard images
│       │   ├── KeyboardTheme.kt          # KeyboardPalette: Material You, Dark, AMOLED, and Light colors
│       │   ├── SettingsActivity.kt       # Self-contained settings UI & live test sandbox
│       │   ├── MaterialSwitch.kt         # Hand-drawn Material 3 switch for the settings rows
│       │   ├── dict/PersonalDictManager.kt  # Personal words and shortcuts
│       │   └── learning/
│       │       ├── LearnedWordsActivity.kt  # Learned words list, search and forget
│       │       ├── LearnedVocabulary.kt     # Learned words + word-pair history as one model
│       │       ├── FuzzyMatcher.kt          # Accent/typo-tolerant, script-agnostic search
│       │       └── GlideSampleRecorder.kt   # Opt-in recording of real swipes for tuning
│       └── jniLibs/arm64-v8a/            # Compiled libkrust_engine.so output
└── krust-engine/
    ├── Cargo.toml
    └── src/
        ├── lib.rs                        # JNI entry points, input state machine & key alternates
        ├── predictor.rs                  # Trie index, spatial beam search, glide decoder & user history
        ├── predictor/aosp_dict.rs        # AOSP LatinIME binary dictionary reader
        └── predictor/glide_eval.rs       # Offline glide accuracy benchmarks (ignored tests)
```

---

## How Glide Typing Works

The decoder lives in `krust-engine/src/predictor.rs` (`decode_glide`). Everything is measured in
*key units* (one key width / one row height), so it is independent of screen size.

1. **Trace preprocessing:** raw touch samples (including the batched historical ones Android
   delivers per frame) are de-jittered, lightly smoothed and resampled every 0.26 keys. The number
   of raw samples absorbed at each point tells where the finger slowed down.
2. **Candidate generation:** words are bucketed by first/last letter; only buckets near the
   touch-down and lift points are visited. A 64-bit "visited in order" mask per key rejects most
   words with a few bit operations, so the whole lexicon stays reachable without a frequency cutoff.
3. **Scoring:** a monotone dynamic-programming alignment of the trace to the word's straight
   strokes between letters. Its cost adds up the distance from each stroke, moving against its
   direction, letters missed by the trace, pausing away from a letter, and touch-down/lift error.
   The prior is `ln(frequency)` in the active languages, plus a bounded bonus for words (and word
   pairs) the user writes more often than the corpus predicts, plus the log-lift of the
   dictionary's word pairs after the previous word, when an AOSP `.dict` provides them.
4. **Pruning:** buckets are sorted by frequency, so a single frequency threshold (moved only when
   the top results change) ends each bucket early. Every candidate has a cheap lower bound on its
   cost, and the alignment stops as soon as its cost plus a lower bound of the cost still to pay
   (remaining letters, lift point) cannot enter the top results.

Spellings that only differ by Italian accents ("perche" / "perché", "piu'" / "più") draw the same
gesture, so the dominant accented spelling absorbs the others at load time.

### Accuracy benchmark

`predictor/glide_eval.rs` synthesizes swipes (Gaussian aim noise per letter, minimum-jerk speed
profile, corner rounding, touch sampling rate) for words drawn from real frequency lists and
reports top-1 / top-3 accuracy for careful, normal and fast styles:

```powershell
$env:KIBO_DICT_IT = "path\to\it_50k.txt"; $env:KIBO_DICT_EN = "path\to\en_50k.txt"; $env:KIBO_DICT_ES = "path\to\es_50k.txt"
cd krust-engine
cargo test --release --lib glide_eval -- --ignored --nocapture
```

The dictionaries may be `.txt` lists or AOSP `.dict` files. Optional variables:
`KIBO_GLIDE_PARAMS="dir=8,hit=1.5;dir=6"` compares weight sets, `KIBO_EVAL_MISSES=1` lists
failures, `KIBO_EVAL_HISTORY=1` adds a simulated typing history, `KIBO_EVAL_PREV=the` decodes
after a fixed previous word.

### Tuning on your own swipes

Enable *Settings > Glide typing > Record swipes for tuning*, type normally for a while, then
*Export recorded swipes*. Each line holds the trace, the word you kept (a pick from the suggestion
bar relabels it, deleting it drops the sample) and the key geometry it was drawn on. Replay them
with the same dictionaries and compare weight sets:

```powershell
$env:KIBO_GLIDE_SAMPLES = "path\to\kibo_glide_samples.tsv"
$env:KIBO_GLIDE_PARAMS = "dir=8;dir=6;pause=1"
cargo test --release --lib glide_eval_recorded_swipes -- --ignored --nocapture
```

---

## Building from Source

### Prerequisites

* **JDK 17+** & **Android SDK** (API 34+)
* **Android NDK** (configured in `local.properties` or `ANDROID_NDK_HOME`)
* **Rust toolchain** with the Android ARM64 target installed:

  ```bash
  rustup target add aarch64-linux-android
  ```

### Tests

```bash
cd krust-engine && cargo test --lib     # decoder, dictionary reader and scoring unit tests
./gradlew testDebugUnitTest             # Kotlin unit tests (fuzzy search)
./gradlew compileDebugKotlin            # full Kotlin + Rust JNI build check
```

### Build & Install via ADB

Gradle automatically invokes Cargo (`:app:buildRustJni`) before compiling Kotlin:

```bash
./gradlew installDebug
```

On Windows PowerShell:

```powershell
.\gradlew installDebug
```

---

## Versioning

Releases follow SemVer and keep three places in sync: `versionCode` / `versionName` in
`app/build.gradle.kts`, `version` in `krust-engine/Cargo.toml` (plus `Cargo.lock`), and an
annotated `vX.Y.Z` git tag on the release commit.

---

## Privacy & Security

* **Zero Network Access:** `AndroidManifest.xml` does not request `INTERNET` or `ACCESS_NETWORK_STATE`.
* **100% On-Device Learning:** Learned words, word-pair history, clipboard history, and personal shortcuts never leave `DeviceProtectedStorage`.
* **No Learning in Sensitive Fields:** Nothing is learned or recorded in password fields or when an app requests incognito typing (`IME_FLAG_NO_PERSONALIZED_LEARNING`).
* **Swipe Recording Is Opt-In:** Off by default; recorded swipes stay in device-protected storage until you export or delete them.
* **Ephemeral Clipboard:** Unpinned and pinned clipboard items are automatically purged after user-defined TTL intervals.
