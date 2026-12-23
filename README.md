<div align="center">

# Kibo

### The keyboard that never leaves your phone.

Fast glide typing that learns your hand, corrections that read you right, and a calm, slim
keyboard you can shape to the last pixel, with no internet permission at all.

![Android 12+](https://img.shields.io/badge/Android-12%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/UI-Kotlin-7F52FF?logo=kotlin&logoColor=white)
![Rust](https://img.shields.io/badge/engine-Rust-DEA584?logo=rust&logoColor=black)
![Offline](https://img.shields.io/badge/network-none-222222)
![MIT](https://img.shields.io/badge/license-MIT-blue)

</div>

---

## Why Kibo

**Private by construction, not by promise.** Kibo's manifest doesn't request `INTERNET`. Nothing
you type, learn, copy or swipe can leave the device, because the app has no way to send it.
Everything lives in device-protected storage, so the keyboard even works before your first unlock.

**Fast where it counts.** Every touch, prediction and swipe goes through **Krust**, a native Rust
engine wired to the UI through a single bit-packed JNI call per event. Glide decoding scores the
whole lexicon, with no frequency cutoff, while your finger is still moving.

**Yours to shape.** Themes down to true `#000000` AMOLED, key shape, spacing, row heights,
your own letter layouts, the toolbar's tools and their order, even which character sits in each
key's corner. A live preview in Settings redraws as you go, and you can tap it to edit.

---

## Highlights

### ✍️ Glide typing that learns your hand
Slide across the letters and the word appears with a live preview while you're still swiping. Kibo
learns the words you actually write and the word that usually comes before them. Turn on
recording, and after 40 swipes **Personal tuning** fits the decoder to where *your* finger lands.
It keeps the result only if it reads your swipes better than the defaults, and retunes itself
every 200 new swipes while the keyboard is hidden. Swipes Kibo keeps misreading are listed with
their trace, and you can tell it which word you meant.

### 🎯 Corrections that read you right
Autocorrect knows the keyboard's geometry: a slip onto a neighbouring key is a typo, a letter far
away is not. It writes the accents and apostrophes your taps leave out (`perche` → `perché`,
`lho` → `l'ho`), splits words typed together (`ciaocome` → `ciao come`), and leaves names and
slang alone unless it is confident. Every correction is underlined and a tap reverts it. Backspace
right after it does the same. A word you keep undoing is only suggested from then on, until you
pick it yourself or restore it in **Learned words**. Swipes learn the same way: keep replacing a word
with another the swipe also fits, and that one comes first. Pick Kibo as Android's spell checker
and the same corrections underline typos in every app, also in text you did not type with it.

### 🪶 A keyboard that stays out of the way
- **Slim by default:** a 38dp suggestion strip, a 34dp toolbar, and compact Gboard-style popups.
- **Share the suggestion row:** turn this on and the toolbar lives inside the suggestion row, so
  the keyboard is one row shorter. The row cross-fades between words and tools. Tap the toggle or
  swipe the row sideways to switch; hold the toggle to open the toolbar's settings.
- **Swipe up on a letter** for its corner character (the `1` on `q`, an accent, or one you pick),
  with no long press.
- **Precision gestures:** the space bar is a cursor trackpad, Backspace swipes away whole words,
  and accents keep up with fast rolling input.
- **One-handed mode**, an automatic split layout in landscape, and keys that follow the field:
  `/` and `.com` in address bars, `@` in email fields.

- **Passwords and codes in the bar:** what your password manager offers for a login shows above
  the keys, one tap away. Kibo gives it the space and cannot read it.

### 😀 Emoji, clipboard and a toolbar that work for you
- **Emoji:** every Unicode 15.1 emoji, searchable by name in your language, with a skin tone
  remembered per emoji. Typing `pizza` offers 🍕.
- **Clipboard:** a history that also picks up new screenshots and pastes images straight into
  apps. Items expire on your timer, and clips password managers mark sensitive are never saved.
  What you just copied waits in the suggestion bar, one tap from being pasted.
- **Voice typing:** a microphone in the toolbar hands over to the voice keyboard you already have,
  Google's or an open-source one, and Kibo comes back when it is done.
- **Incognito:** one tap and Kibo learns no words and keeps no copies until you switch it off. The
  space bar says so all the while. In the apps you pick it comes on by itself.
- **Toolbar:** reorder the tools by dragging. Undo and Redo work in every app, Chrome and
  WhatsApp included.
- **TalkBack:** keys, suggestions, emoji, clipboard and toolbar all work with a screen reader;
  what a long press offers is among the actions.

### 🌍 Five languages, real dictionaries
Italian, English, Spanish, German and French, switched from the space bar, each with its own
layout and accent order. More than 160,000 Italian and as many English words come with Kibo, so it
corrects well before you import anything. Pick the languages you mix and Kibo suggests and corrects
in all of them at once, with no switching, following the one each sentence is in. Import AOSP
`.dict` files (e.g. HeliBoard's) or plain frequency lists:
word pairs give sentence context from day one. A personal dictionary holds your exact spellings
and text shortcuts, and imports and exports Gboard's TSV. Kibo's own screens and buttons
speak English or Italian, picked in **Preferences** or following the phone.

### 🎨 Make it yours, and see it as you go
Four themes (Material You, Dark, AMOLED and Light), a color picker for the glide trail and
accents, and custom key radius, spacing, label size, row heights and padding. Every section of
Settings is searchable, can be locked against accidental changes, and can be reset on its own.
The live preview shows the keys, the suggestion row and the toolbar exactly as configured. Tap a
letter in it to pick its corner character, or tap the toolbar to customize it. Back up everything
to one JSON file and restore it on any phone.

<details>
<summary><b>Everything Kibo does, in detail</b></summary>

### Typing & prediction
* **Glide spacing like Gboard:** a glided word gets no trailing space until something follows.
  The next glide or letter brings the space, and punctuation sticks to the word, so a sent
  message never ends in a stray space. Backspace takes the whole glided word and keeps the space
  before it. An alternative picked from the bar swaps the word in place.
* **Adaptive context:** a word no dictionary knows is learned from its second use, or at once if
  you pick it from the bar or undo its correction. Words rejected right after a swipe are
  unlearned. Habits are kept per language.
* **Spatial autocorrect:** a Trie beam search with tap-distance errors measured in key units. It
  handles slips on the first letter (`xiao` → `ciao`), doubled or swapped letters, and dropped
  letters (`qundo` → `quando`). The previous word ranks the corrections but never overrides a
  correctly typed word. A diagnostics page in Settings shows every candidate weighed, with its
  score.
* **System spell checker:** picked in Android's settings, which Kibo's own open for you. It marks
  what autocorrect would have replaced, in the languages the keyboard is writing in, and leaves
  alone names with odd capitals, addresses, codes, words of your other dictionaries and those you add
  to Android's own.
* **Next-word suggestions** come from your own word pairs first, then from those of the AOSP
  dictionaries. They are off in address fields and wherever learning is disallowed.
* **Revert pill:** tapping a corrected word offers `↩ "original" | ✕` beside other readings of
  what you typed.
* **Smart spacing and capitalization:**
  * punctuation typed after a space moves in front of it;
  * a double Space ends the sentence;
  * English `i` becomes `I`;
  * capitalization follows the editor's caps mode and stays off in email, URL and password fields;
  * password and phone fields get exactly what the keys say, with no words in the bar.
* **Autofill in the suggestion bar:** logins and codes from the system's autofill service scroll in
  place of the words, until you type some. Turned off, Android shows its own menu below the field.
* **Shift on a selection** changes its case: `ciao` → `Ciao` → `CIAO` and around again. The text
  stays selected, and Undo takes it back.
* **Paired brackets and quotes:** pairing is switchable per pair. It wraps a selection and steps
  over the closing character.
* **Removing a suggestion:** drag it up (with Undo), or long-press it and confirm. Removed words
  can be restored in Settings.

### Layouts & gestures
* **Grid and pages:** a Gboard-aligned 10-column grid with `?123` and `=\<` pages, plus a
  computer-style numpad (long-press `?123`).
* **Long-press accents** come in the active language's LatinIME order, so lifting right away
  writes the most common one. Popups on the right half open leftward.
* **Per-language letter layouts:**
  * QWERTY;
  * Spanish with `ñ`;
  * German QWERTZ;
  * French AZERTY.

  You can edit each one key by key and copy it onto another.
* **Corner characters:** a key hint shows the character a swipe up types: the top-row digit,
  else the first accent, or one you pick per letter. A choice the current language or layout
  doesn't offer falls back to the default and stays saved. An optional preview bubble shows the
  character while lifting would type it.
* **Timings:** the long-press delay, Backspace speeds and the numpad hold delay are all
  configurable.

### Emoji, toolbar & clipboard
* **Emoji panel:**
  * CLDR order and category tabs in an accent color you pick;
  * a Recent tab;
  * a long press names an emoji in your language;
  * a default skin tone;
  * Backspace deletes whole emoji sequences;
  * it opens from the toolbar, a long press on the comma, or a key of its own.
* **Toolbar tools:**
  * clipboard;
  * voice typing, in your language where the voice keyboard lets Kibo pick it;
  * incognito;
  * Undo and Redo;
  * cursor arrows;
  * a selection anchor;
  * select word or all;
  * cut, copy and paste;
  * forward delete;
  * line and word jumps.

  The tools scroll on one row or wrap evenly onto several. A long press names a tool; on the
  arrows, holding repeats.
* **Undo that never misfires:** Kibo keeps its own history of what it wrote, one word, correction
  or glide per step, and clears it whenever the app edits the text itself. Beyond that history it
  sends Ctrl+Z like a hardware keyboard.
* **Clipboard:**
  * pinning and swipe-to-delete;
  * a timer that runs from the copy itself, so reopening the keyboard never restarts it;
  * at expiry an item is erased from storage and from the system clipboard;
  * a text just copied is offered in the suggestion bar for two minutes, until you paste it or write
    on. Never in password fields, and it can be turned off.

### Dictionaries & languages
* **Dictionary import:**
  * AOSP binary `main_xx.dict` files (formats 2, 201 and 202, words and word pairs);
  * `.txt` and `.tsv` frequency lists.

  Imports are validated, with the word count shown, and each dictionary is tagged with its
  languages so words never leak between them. All but Italian and English need an imported one.
* **Built-in words:** those of the AOSP dictionaries for Italian and English, American and British,
  stand in until a language has an imported dictionary of its own. The 60,000 most common of each are
  suggested and can be swiped; the rarer ones are only recognized, so they are never corrected away.
* **Languages written together:** off by default. While the keyboard is on one of those you pick,
  taps, swipes, next words, shortcuts and emoji draw on all of them; the space bar shows which.
  The last words written tell which one the sentence is in: its words come first, and a word of
  another still passes.
* **A language for each app:** off by default. Switch language while writing in an app and it stays
  that app's; the others keep theirs, which you change in Kibo's own test field.
* **Accents and elisions:**
  * elided forms (`l'ho`, `c'era`, `don't`) come from AOSP dictionaries;
  * an unknown elision (`dell'acqua`) is learned as its word;
  * spellings that differ only by accent are merged for glide.

### Comfort & feedback
* **Animations:** keys scale as you press them, and the suggestion row cross-fades. Both can be
  turned off together.
* **Feedback:** haptics with per-mode muting (Do Not Disturb, Vibrate, Silent), and an optional
  key click with its own volume.
* **Notices and onboarding:** themed in-app notices instead of system toasts. A one-time tip
  explains the shared row's gestures.

</details>

---

## Under the hood

Kibo is two halves that do what each does best. Kotlin owns Android, and Rust owns the hot path.

| Layer | Technology | Role |
| :--- | :--- | :--- |
| **UI & IME** | Kotlin, Android Views (`InputMethodService`, `Canvas`, `PopupWindow`) | 100% programmatic UI with zero XML layouts and zero Compose. Tapered glide trail, directional popups, four themes |
| **Engine** | Rust `cdylib` (**Krust**) | Touch hit-testing, the shift/caps state machine, Trie beam-search prediction, the probabilistic glide decoder, per-user calibration |
| **Bridge** | JNI (`KrustBridge` ↔ `krust-engine`) | Bit-packed 64-bit command results, with no allocations on touch events and no panics across the boundary |
| **Storage** | `DeviceProtectedStorage`, `ContentProvider` | Direct Boot support and image pasting through `commitContent` |
| **Build** | Gradle (Kotlin DSL) + Cargo | `:app:buildRustJni` cross-compiles `libkrust_engine.so` for `aarch64-linux-android` automatically |

```text
┌─────────────────────────────────────────────────────────────┐
│                    Android app (Kotlin)                     │
│  KiboImeService ──► KeyboardView (Canvas / Popups / Views)  │
│        │                 │                                  │
│        ▼                 ▼                                  │
│   KiboPrefs      KiboClipboardProvider (commitContent URI)  │
└────────┬────────────────────────────────────────────────────┘
         │  JNI (bit-packed 64-bit commands & float arrays)
         ▼
┌─────────────────────────────────────────────────────────────┐
│                   krust-engine (Rust)                       │
│  lib.rs (JNI FFI & state machine)                           │
│     ├──► Touch hitboxes, Shift/Caps, layout modes           │
│     ├──► Directional symbol tables                          │
│     └──► predictor.rs                                       │
│            ├──► Trie + spatial beam search (autocorrect)    │
│            ├──► Path-likelihood glide decoder + history     │
│            └──► glide_calibration.rs (per-user fit)         │
└─────────────────────────────────────────────────────────────┘
```

### How glide typing works

The decoder lives in `krust-engine/src/predictor.rs` (`decode_glide`). Everything is measured in
*key units* (one key width, one row height), so it doesn't depend on screen size.

1. **Trace preprocessing:**
   - Raw touch samples, including the batched historical ones Android delivers per frame, are
     de-jittered, lightly smoothed and resampled every 0.26 keys.
   - The number of raw samples absorbed at each point shows where the finger slowed down.
2. **Candidate generation:**
   - Words are bucketed by first and last letter, and only buckets near the touch-down and lift
     points are visited.
   - A 64-bit "visited in order" mask per key rejects most words with a few bit operations, so the
     whole lexicon stays reachable without a frequency cutoff.
3. **Scoring:** a monotone dynamic-programming alignment of the trace to the word's straight
   strokes between letters.
   - **Cost:** the distance from each stroke, moving against its direction, letters the trace
     missed, pausing away from a letter, and the touch-down and lift error.
   - **Prior:** `ln(frequency)` in the active languages, plus a bounded bonus for words and word
     pairs you write more often than the corpus predicts, plus the log-lift of the dictionary's
     word pairs after the previous word.
4. **Pruning:**
   - Buckets are sorted by frequency, so a single moving threshold ends each one early.
   - Each candidate's alignment stops as soon as its cost, plus a lower bound of the cost still to
     pay, can't reach the top results.

Spellings that differ only by Italian accents draw the same gesture, so the dominant spelling
absorbs the others at load time.

### Personal tuning

`predictor/glide_calibration.rs` fits the decoder to one person's recorded swipes:

- **Fit:** first the offset between where their finger lands and the key centers, then the
  likelihood weights, one at a time. Each change is kept only while more swipes decode right.
- **Held-out check:** swipes left out of the fit decide whether the result beats the defaults
  and the tuning already in use, so a retune can't make things worse on them.
- **Typing goes on:** it runs on a clone of the engine that shares the dictionaries and writes
  nothing.
- **Geometry:** swipes drawn on another key layout, such as landscape or a different language
  layout, are skipped.

### Accuracy benchmark

`predictor/glide_eval.rs` synthesizes swipes from real frequency lists. It models Gaussian aim
noise per letter, a minimum-jerk speed profile, corner rounding and the touch sampling rate. It
reports top-1 and top-3 accuracy for careful, normal and fast styles:

```powershell
$env:KIBO_DICT_IT = "path\to\it_50k.txt"; $env:KIBO_DICT_EN = "path\to\en_50k.txt"; $env:KIBO_DICT_ES = "path\to\es_50k.txt"
cd krust-engine
cargo test --release --lib glide_eval -- --ignored --nocapture
```

The dictionaries can be `.txt` lists or AOSP `.dict` files. Optional variables:

- `KIBO_GLIDE_PARAMS="dir=8,hit=1.5;dir=6"` compares weight sets.
- `KIBO_EVAL_MISSES=1` lists failures.
- `KIBO_EVAL_HISTORY=1` adds a simulated typing history.
- `KIBO_EVAL_PREV=the` decodes after a fixed previous word.

Your own exported swipes replay the same way, from *Settings > Glide typing > Export recorded
swipes*:

```powershell
$env:KIBO_GLIDE_SAMPLES = "path\to\kibo_glide_samples.tsv"
$env:KIBO_GLIDE_PARAMS = "dir=8;dir=6;pause=1"
cargo test --release --lib glide_eval_recorded_swipes -- --ignored --nocapture
```

---

## Privacy, verifiably

* **No network:** `AndroidManifest.xml` requests neither `INTERNET` nor `ACCESS_NETWORK_STATE`.
  The only permission is `READ_MEDIA_IMAGES`, for screenshots in the clipboard.
* **Learning stays on the device:** learned words, word pairs, clipboard history, shortcuts and
  tuning stay in `DeviceProtectedStorage`.
* **Nothing learned in sensitive fields:** nothing is learned or recorded in password fields or
  when an app asks for incognito typing (`IME_FLAG_NO_PERSONALIZED_LEARNING`).
* **Incognito when you want it:** the toolbar's tool does the same in any app, and keeps copies,
  screenshots and recent emoji out too. What you copied meanwhile stays out after it, and
  learning starts again from the next field. In apps you pick, such as your bank, it comes on as
  you open them, before the keyboard shows. The list of apps never leaves the phone, except in a
  backup you make.
* **A spell checker that forgets:** if you pick Kibo as Android's, apps hand it the text to check.
  It answers on the phone, and neither keeps nor learns any of it.
* **No microphone:** another app does the listening for voice typing, under its own permissions and
  privacy policy. Kibo only switches to it.
* **Opt-in recording:** swipe recording is off by default, and recordings stay on the device
  until you export or delete them.
* **Clipboard expiry:** clipboard items expire on your timer, pinned ones included.
* **Backups:** backups never include the clipboard or recorded swipes. Including dictionaries is
  your choice, and so is including learned words, which are left out unless you tick them.

---

## Build it yourself

**Prerequisites:**
- JDK 17+ and the Android SDK.
- The Android NDK, set in `local.properties` or `ANDROID_NDK_HOME`.
- Rust with the ARM64 Android target:

```bash
rustup target add aarch64-linux-android
```

**Install on a connected phone.** Gradle runs Cargo for you:

```bash
./gradlew installDebug          # Windows: .\gradlew installDebug
```

**Run the tests:**

```bash
cd krust-engine && cargo test --lib     # decoder, dictionary reader and scoring
./gradlew testDebugUnitTest             # Kotlin unit tests
./gradlew compileDebugKotlin            # full Kotlin + Rust JNI build check
```

**See what a change does to the keyboard.** With Python 3 and an Android emulator:

```bash
python tools/compare_screens.py                 # working tree against the last release
python tools/compare_screens.py --only letters  # one scene; --help lists them
```

It walks both builds through the same keyboard pages, themes, gestures, emoji and clipboard panels, a
login filled by a made-up password manager, and every settings page. It compares the pictures, the text
written and the names a screen reader gets.
What differs is left in `build/screens`.

<details>
<summary><b>Repository layout</b></summary>

```text
Kibo/
├── app/src/main/java/com/iannox/kibo/
│   ├── KiboImeService.kt         # InputMethodService lifecycle, toolbar edits, image paste
│   ├── WordWriter.kt             # What keys, swipes and picks write: spaces, corrections, undo
│   ├── WordSuggestions.kt        # What the suggestion bar shows for the text at the cursor
│   ├── InlineAutofill.kt         # Logins and codes other apps draw in the suggestion bar
│   ├── WordLearning.kt           # What written words teach, and what undoing them unteaches
│   ├── WritingField.kt           # What a field allows: correction, learning, capitals
│   ├── KeyboardView.kt           # Puts the keyboard together
│   ├── KeyTouches.kt             # What the fingers on the keys mean: taps, holds, glides, swipes up
│   ├── KeyRows.kt / KeyViews.kt  # Which keys each page has, and how they look
│   ├── KeyPages.kt               # The page on show, and what holding its keys offers
│   ├── KeyGrid.kt                # Where each key is, for fingers and for the engine
│   ├── KeyboardSizes.kt          # How high the keys are, and when the keyboard splits
│   ├── OneHandedFrame.kt         # One-handed mode's side column
│   ├── KeyPreviewPopup.kt        # Enlarged character above a pressed key
│   ├── KeyFeedback.kt            # Vibration and key sounds
│   ├── KeyboardToolbar.kt        # Toolbar buttons, scrolling or in rows
│   ├── SharedRow.kt              # Suggestions and toolbar in one row
│   ├── KeyboardLayouts.kt        # Per-language letter rows, accents, corner characters
│   ├── KeyboardPreviewView.kt    # Tappable Settings sketch of the keyboard
│   ├── KrustBridge.kt            # JNI declarations and packed-command constants
│   ├── KiboPrefs.kt              # Every setting, and the Direct Boot storage behind them
│   ├── SettingsBackup.kt         # Settings export and import
│   ├── CustomLayouts.kt          # Symbols and letters moved to other keys
│   ├── ToolbarConfig.kt          # Toolbar tools and their order
│   ├── PerApp.kt                 # Incognito and language of single apps
│   ├── VoiceTyping.kt            # Which voice keyboard dictation goes to
│   ├── Languages.kt              # Supported languages and their engine masks
│   ├── ImportedDictionaries.kt   # Dictionary files added by the user
│   ├── PersonalWords.kt          # Personal words and their shortcuts
│   ├── KiboDictionaryLoader.kt   # Async dictionary parser (.dict / .txt / .tsv)
│   ├── KiboClipboardProvider.kt  # ContentProvider for pasting clipboard images
│   ├── KeyboardTheme.kt          # Material You, Dark, AMOLED and Light palettes
│   ├── SettingsActivity.kt       # Settings screen: puts the pages together, files and permissions
│   ├── SettingsPages.kt          # Moving between settings pages, and the search over them
│   ├── SettingsHome.kt           # Settings home page: setup steps, list of pages, test field
│   ├── SettingsCards.kt          # Frame of a settings page: title, menu, lock and reset
│   ├── Settings...Page.kt        # Rows of each settings page
│   ├── SettingsWidgets.kt        # Texts, buttons and switches the settings pages share
│   ├── SettingsSliders.kt        # Sliders, with their steps and typed values
│   ├── SettingsSelectors.kt      # Choices side by side, and colors
│   ├── SettingsApps.kt           # Picking apps for incognito, and their remembered languages
│   ├── ColorPickerView.kt        # Full color picker: hue, saturation, hex, recent colors
│   ├── KiboNotice.kt             # Themed in-app notices
│   ├── KeyAccessibility.kt       # Keys for screen readers
│   ├── EmojiGridAccessibility.kt # Drawn emoji for screen readers
│   └── learning/
│       ├── LearnedWordsActivity.kt  # Learned words, removed words, recorded swipes
│       ├── LearnedVocabulary.kt     # What Kibo learned, as the settings screens use it
│       ├── LearnedWords.kt          # Storage of learned words, word pairs, removed and kept words
│       ├── FuzzyMatcher.kt          # Accent- and typo-tolerant search in any script
│       ├── GlideSampleRecorder.kt   # Opt-in swipe recording
│       ├── GlideTuner.kt            # On-demand and automatic personal tuning
│       ├── SwipeDialog.kt           # Review, refile or delete recorded swipes
│       └── SwipeTraceView.kt        # Draws a recorded swipe over the keys
├── tools/compare_screens.py         # Compares two builds of the keyboard on an emulator
├── tools/form_app/                  # The login and password manager it does that with
├── tools/build_vocabulary.py        # Makes the built-in words from the AOSP word lists
└── krust-engine/src/
    ├── lib.rs                       # JNI entry points, input state machine, key alternates
    ├── predictor.rs                 # Trie, spatial beam search, glide decoder, user history
    └── predictor/
        ├── sentence.rs              # Which of the languages in use the sentence is in
        ├── aosp_dict.rs             # AOSP LatinIME binary dictionary reader
        ├── glide_calibration.rs     # Per-user decoder fit
        └── glide_eval.rs, typing_eval.rs  # Offline accuracy benchmarks (ignored tests)
```

</details>

### Versioning

Releases follow SemVer and keep three places in sync:
- `versionCode` and `versionName` in `app/build.gradle.kts`;
- `version` in `krust-engine/Cargo.toml` (and `Cargo.lock`);
- an annotated `vX.Y.Z` tag on the release commit.

---

## License

Kibo is released under the [MIT License](LICENSE).

It includes work by others, under their own terms:
- emoji order, names and keywords come from Unicode and its CLDR project, under the
  [Unicode License](LICENSES/Unicode-3.0.txt);
- the built-in words come from the word lists of the Android Open Source Project, under the
  [Apache License 2.0](LICENSES/Apache-2.0.txt);
- most icons come from Google's Material Icons, under the [Apache License 2.0](LICENSES/Apache-2.0.txt).
