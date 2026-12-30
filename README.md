<div align="center">

# Kibo

### A fast, private keyboard for Android.

Glide typing that adapts to your hand, autocorrect that knows the keyboard under your fingers,
and a layout you can shape key by key. All of it runs on your phone, without internet access.

![Android 12+](https://img.shields.io/badge/Android-12%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/UI-Kotlin-7F52FF?logo=kotlin&logoColor=white)
![Rust](https://img.shields.io/badge/engine-Rust-DEA584?logo=rust&logoColor=black)
![Offline](https://img.shields.io/badge/network-none-222222)
![MIT](https://img.shields.io/badge/license-MIT-blue)

**[Download the latest release](https://github.com/iannellilorenzo/Kibo/releases/latest)**

</div>

---

## Why Kibo

**Your words stay yours.** A keyboard sees everything you write, so Kibo doesn't ask for the
internet permission. Android itself keeps it off the network.

**The engine is native.** Touches, predictions and swipes are handled by Krust, an engine written
in Rust for this keyboard. It is already reading your swipe while your finger is still moving.

**It fits you.** Kibo learns the words you use and, if you let it, how you swipe. Theme, key shape,
row heights, letters, symbols and toolbar are all yours to change, with a live preview.

## Features

### Glide typing

Slide from letter to letter and the word takes shape in the suggestion bar as you go. The decoder
weighs the path of your finger, how common each word is, what you usually write and the word that
came before. Rest for a moment on a letter and Kibo knows you want that one.

The word that comes next counts too: when it leaves no doubt that a swipe was read wrong, Kibo goes back and puts it right,
underlined like any other correction. And if you delete a swiped word to draw it again, you get the next best reading instead
of the same one.

Turn on swipe recording and Kibo can also tune itself to you: it measures where your finger really
lands and adjusts the decoder. A new tuning is kept only if it reads your swipes better than the one
in use. Swiping and tapping mix freely, and spaces take care of themselves.

### Autocorrect you can trust

Kibo knows where every key is, so it can tell a finger that slipped from a word it has never seen. It also gets to know where
your finger really lands on each of them, upright, sideways, with one hand or floating, and measures slips from there.
It restores accents and apostrophes, separates words that ran together, and uses the sentence to
choose between close candidates.

You keep the last word. Corrections are underlined, and what you typed stays in the suggestion bar until the next key:
tap it, or press Backspace, and it is back. Later on, tap the
word: a menu right there has what you typed, other words it may have been, and a way to add yours to the dictionary.
If you prefer, the suggestion bar has them instead, or as well.
If you keep refusing a correction, Kibo stops making it. If you like, the names in your contacts are
suggested with their capital and never corrected. You can also use it as Android's
spell checker, with the same dictionaries in every app.

### Several languages at once

Italian, English, Spanish, German and French, each with its own layout and accents. Italian and
English come with a vocabulary of more than 160,000 words each; the others need an imported dictionary, either an
AOSP `.dict` file or a plain word list.

If you mix languages, Kibo can suggest and correct in all of them without switching, following the
one each sentence is in. It can also remember a language for each app.

### Editing without leaving the keys

- **Gestures:** slide on the space bar to move the cursor and up on a letter for the character in its
  corner. Slide left from Backspace and whole words light up before they go: come back to save some, lift to
  delete the rest. Holding or swiping up on the space bar, Enter and ?123 does what you pick: emoji, clipboard,
  undo, the next language and more, and so can holding the comma or the period. Holding Enter starts a new line, even in a
  chat where Enter sends.
- **One slide, one symbol:** go from ?123 to a symbol without lifting and the letters are back as soon as it is
  written. From Shift to a letter, it comes out as a capital. Open a bracket and Kibo closes it too, puts the cursor inside
  and brings the letters back.
- **Powers and fractions:** hold a digit, in the number row, among the symbols or on the number pad, for its power, its
  fractions and its small form below the line: m², 1½, H₂O. The other symbols hold their relatives too, from ≠ to ∞.
  For any letter, digit or symbol you can choose the accents and signs yourself, and their order.
- **The next word:** after a space the bar already has the words you usually write next, then the ones most people do.
  Kibo learns yours on the phone, and you can keep only those, or none.
- **More suggestions:** hold a suggestion to never see it again, to add it to your dictionary if it is new, or to see
  all the words that did not fit in the bar, for what you type and for what you swipe. If you'd rather, holding goes
  straight to one of these.
- **Trackpad:** hold the space bar and all the keys become a trackpad that moves the cursor in every direction, line by
  line too, as fast as you set. Tap with a second finger to select as you move.
- **Find and replace:** look for a word in what you are writing and change it everywhere, with the capitals of each place
  kept, as a single step to undo.
- **QR codes:** turn a link, a text or a Wi-Fi network into a code and send it as a picture, or keep it among your
  stickers. Kibo makes it on the phone, from what you selected, wrote or copied last. Give it your colors, round dots
  and an emoji or a photo in the middle: Kibo offers only what a camera can still read.
- **Shift:** with text selected it changes its case; on a word, it offers that word capitalized, in
  capitals or in lowercase.
- **Sums:** write one and the suggestion bar has its result, to put in its place or after it.
- **Conversions:** write a measure in miles, pounds or °F and its metric value is a tap away, or the other way
  around if you like.
- **Dates:** write "next Friday" or "in 3 weeks" and the bar has the date, to put in its place or after it.
- **Time zones:** write "3 pm in New York" and the bar has the time where you are.
- **Alarms and timers:** write or copy "wake me up at 7" or "in 20 minutes" and one tap sets it in your phone's
  clock, without leaving the app you are in.
- **Lists:** a new line goes on with the bullet, the number or the checkbox of the one before. Enter on an empty item
  ends the list.
- **Lines:** select a few lines to sort them, remove the duplicates, join them into one or turn them into a list.
- **Formatting:** select text in WhatsApp, Telegram and similar apps and put it in bold, italic or
  strikethrough with a tap. The same three can stay in the toolbar, for the word at the cursor.
- **Lost text:** if an app closes on what you were writing, Kibo offers it back when you return. It is kept in
  memory for ten minutes and never saved, nor kept at all in passwords and incognito.
- **Undo history:** the last things you wrote, deleted or had corrected, in a list. Tap one and the text goes back to that
  point; tap a later one and it comes forward again. Or slide a finger from Undo, left to go back a word at a time and right
  to come forward. It works in every app, web pages included.
- **Decorated text:** put a word in script, bold, circled or gothic letters that show in any app, for bios and
  posts.
- **Toolbar:** undo and redo, cursor and selection tools, clipboard, voice typing, incognito and
  more, in the order you choose, with a different set in the apps you pick. You decide what holding each button does: undo
  can redo, or paste, or anything else a tool does, after as long a press as suits you. It starts short: one button opens
  all the other tools, each with its name. It can share a row with the suggestions to save space.
- **Clipboard:** text, images and, if you like, new screenshots, searchable, with pinned items and automatic expiry.
  A deleted item can be brought back for a few seconds.
  Copy a message and its code, link, email or number is ready to paste by itself. Sort what you need often into folders
  with a name and a color, which can keep it forever, dragged into the order you like. Pick several clips to paste them
  together in the order you tap them, or to pin, move or delete them at once. See them in a grid or in a list.
  Hold a clip to open its link, call its number, write to its address or see the place on a map. Start typing a text you
  pinned, such as an address or an email, and the suggestion bar offers all of it; give it a name, and typing the name is enough. Hold a text you just copied, in the bar,
  to pin it or put it in a folder on the spot; or just select some, with no need to copy it. From any other app, share a text,
  a link or a picture to Kibo and it is pinned where you say. Hold a pinned clip and drag
  it to put them in the order you want, and pinned clips can stay forever, if you say so: all of them, those in a folder,
  or just one, which can also last an hour, a day or a week.
- **Events:** a copied message that tells a day and a time opens your calendar with title, time and place filled in, from the bar or by holding the clip.
- **Edit before pasting:** hold a text to change it in a small window first. The one you copied stays as it was. A pinned
  one can be corrected for good, and keeps its place, name, folder and duration.
- **Clean links:** links are pasted without the codes that tell who shared them and from where. They open the same page.
- **Retouch:** hold a picture in the clipboard to crop it, cover what is private, and add arrows, lines and words before
  you send it. What is cropped or covered is not in the new picture, and the original stays as it was. Leave halfway and your
  edits wait on the picture until you come back.
- **Long screenshots:** pick several and Kibo joins them in one, in a column or side by side. It puts scrolled screens in
  order by itself and leaves out what they repeat, bars included.
- **Codes in pictures:** copy a picture or take a screenshot with a QR code in it, and the link, text or Wi-Fi password it
  holds is ready to paste. Kibo reads it on the phone.
- **Symbols:** arrows, fractions, superscripts, math, currencies and kaomoji in a panel, with your favorites on
  top.
- **Stickers:** make them from your own pictures, GIFs and videos, picked from the keyboard or shared from any app, and
  send them in chats like any other. Sort them into folders; the ones you use most come first, and a search finds the
  others by what is written on them. A deleted one can be brought back for a few seconds. Give one a word, and writing it, or a colon and its start, offers the sticker. Or draw one with a finger, right in the keyboard, and send it. All of them fit in one ZIP file, to take to another phone,
  and a folder can be shared as a pack: whoever has Kibo opens it, sees what is inside and adds it, sounds included.
- **A sticker editor, the same for what moves:** cut a circle, a heart, a star or any outline you draw with a finger, or rub
  out the background with an eraser as soft as you like, under a magnifying glass, and put back what you took by mistake; lay
  texts, emoji, photos, videos and other stickers over it, dragged, resized and turned with two fingers, each with its
  own look; draw on it with a marker, a highlighter, a dashed line, neon, a rainbow or a trail of emoji, as thick and as far apart as
  you like, and an eraser to fix it; add a border as
  thick as you like, a background, a filter, or a frame: a polaroid, a film strip, tape, a speech bubble or a stamp. Texts
  can follow an arc, a wave or the edge of a round sticker, bent with a finger, and their letters filled
  with shades, a pattern or a photo, inside up to four outlines of different colors. A GIF or a video can also be trimmed, sped up, slowed down, played
  backward or back and forth, with layers that come in and go when you want and move by themselves, even over a still
  photo. A drawing can trace itself, stroke after stroke, and a text can type
  itself, come word by word or roll in like a wave, in the time you give it. Drag any layer from where it starts to where
  it lands, and it goes there straight, along a curve or bouncing. Kibo keeps the original and the layers on the phone, so any sticker can be opened again to change just a word.
  Leave one halfway, even for another app, and it waits among your stickers to be finished.
- **Effects on any sticker:** snow, confetti, hearts, sparkles or any emoji move over it, even over a still photo. Choose how
  many, how fast, how large and in which colors, and whether they pass over the texts or stay inside the picture. They
  start over without a jump.
- **Depth:** a shadow, a glow or a relief for the whole sticker or for any layer, with its direction, distance, softness,
  color and strength.
- **Sticker templates:** save the texts, layers, border, colors and motion of a sticker, and one tap puts them on any other
  photo or video. Each template is shown on the picture you are working on, before you pick it. Share one as a file, with
  or without the photos in it, or keep them all in the backup of your stickers.
- **Many stickers at once:** pick up to 30 photos, GIFs and videos together, and a template, a shape or a text goes on
  all of them, each on show as it will come out.
- **Collages:** two to six photos, GIFs and videos in one sticker, in a grid you pick. Drag and zoom each one in its
  place, swap them, cut them all as hearts, stars or circles, and set the space, the borders and the color between them.
  Of a video, choose which part to show, how fast it goes and whether its sound is the one to keep. Then cut, color and
  write over the whole as on any other sticker.
- **Scenes:** the same photos, GIFs and videos, up to ten, can also follow each other in one animated sticker. Choose how
  long each one stays, how it gives way to the next, with a fade, a slide or a zoom, and which ones are heard.
- **Stickers from videos, with sound:** pick a video, choose the part you like, and Kibo turns it into a GIF, right on
  the phone and with its own encoder. A GIF can not hold a sound, so Kibo keeps it beside, in a small MP4, and sends that
  one: straight into the chat where the app allows it, through its sharing screen elsewhere. Any other sticker can be
  given a sound later, from a song or a video.
- **Emoji:** the full set, searchable by name in your language, with a skin tone for each. A colon and the start of a
  name, in your language or in English, typed or swiped, bring them up without leaving the letters;
  a second colon takes the first, and Kibo remembers which one you like for each name. Hold an emoji to
  give it words or short phrases of your own, and so for several emoji you keep together. Those of a word stay
  in the bar until the next one, the one you pick most in front. Put two of them together, one
  over or behind the other, as large and as turned as you like, and send the result as a sticker. A row
  of your own stays over the others, with single emoji or several together, written with one tap. The stickers are a tap away. The panel
  takes the room of the toolbar too, and the recent ones keep to one row, two or as many as they need. The tabs
  of the categories are wide enough to hit, or all in sight, as you prefer.
- **Statistics:** how many words you write, how many with a swipe, and which corrections you keep.
- **Text shortcuts:** a personal dictionary for your own spellings and abbreviations.

### A look of your own

Four themes: Material You, Dark, Light and a true black AMOLED. Or make your own, as many as you
like: pick the colors, or put a photo under the keys and let Kibo suggest colors to match. A GIF or a piece
of a video works too: it moves all the time or only while you type, and stands still when the battery is low.
Any photo can also shift as you tilt the phone, for some depth behind the keys. A theme
can be shared as a file, background and font included. Pick two, and they take turns as the phone goes from
light to dark, at the hours you want, or at sunrise and sunset, worked out from the time zone without asking where you
are. Or give a single app a theme of its own.

The keys can be written in any font: one of Android's or your own, straight from the file or the archive
it was downloaded in. Kibo reads TTF, OTF, TTC, WOFF and WOFF2, variable fonts and whole families, alone
or in a ZIP or TAR.GZ, and evens out their height so that letters sit in the middle of the keys.
Everything is read on the phone, by Kibo's own code. They can also sound like a typewriter, a mechanical
keyboard, a drop of water or a piece of wood, and a theme can have a font and a sound of its own.

The keys can light up as you press them, with a glow, a wave that spreads or a cross, and follow your finger
along a swipe. Color, brightness, speed and reach are up to you, the same everywhere or different in each theme. So is the
trail of a swipe: a line, a neon tube, dots or sparks, in one color or in all those of the rainbow. And keys can answer your finger with a ripple, a bounce or a burst of
particles, as light or as strong as you like.

Adjust key radius, spacing, label size, row heights, accent color and glide trail, or move letters and
symbols to other keys. To size the keyboard, drag its edges. There is a one-handed mode that brings the
suggestions, the tools and the panels to your thumb along with the keys, a floating keyboard to drag where you want, a split
layout for landscape, an optional number row and a numeric pad laid out like a computer's or a phone's, with the
signs you choose beside the digits and a space that takes you straight back to the letters.

Settings are sorted into pages, each about one thing, from gestures to stickers, and start with the ones
you opened last. Long descriptions open with a tap, and what is seldom needed waits under *More options*,
unless you'd rather have it all in sight. One page lists only what you changed, with what it was before, to put back
one thing at a time. Reset a page or import a backup, and a tap brings back the settings of before. They are searchable,
and can be backed up to a single file. Kibo works with TalkBack, and its own
interface is in English and Italian.

## Privacy

- **No network access.** The manifest requests no internet permission. Kibo asks to read your images,
  so that new screenshots can appear in the clipboard, and your contacts only if you turn on their
  names in the suggestions: it reads nothing but the names, and stores none of them. It can also hand
  an alarm or a timer to your clock app, when you tap it.
- **Sensitive fields are left alone.** Nothing is learned in password fields, or where an app asks
  the keyboard not to. Clips marked as sensitive are never saved.
- **Incognito.** One tap stops learning and clipboard history. You can have it come on by itself in
  the apps you pick.
- **Autofill stays with your password manager.** Its suggestions appear above the keys, but Kibo
  can't read them.
- **No microphone.** Voice typing hands over to the voice keyboard you already use, which has its
  own permissions and privacy policy.
- **Your taps leave only averages.** To learn how you hit the keys, Kibo keeps how far from the middle of each you land on
  average, and nothing of what you wrote. Turn it off and they are forgotten.
- **Statistics are only numbers.** They count your words without keeping them, never leave the phone
  and can be turned off.
- **You decide what is kept.** Learned words can be reviewed and forgotten one by one. Swipe
  recording is off until you turn it on. Clipboard folders and pinned clips stay forever only if you
  confirm it. Backups leave the clipboard out, except for the pinned
  clips you tick one by one, and never include recorded swipes. With a password of yours,
  the whole file is encrypted (AES-256-GCM).
- **Backups by themselves, where you want them.** If you turn them on, Kibo saves a copy of the settings
  in a folder you choose, every day, week or month, only when something changed, and keeps the last ones. It reaches
  no other folder. Pick a copy by its date to bring back all of it or only a part, such as your words; on a new phone, choose the
  same folder and the old copies are there. Stickers can go along, in a ZIP file of their own that is not encrypted.

## Install

1. Download `app-release.apk` from the [latest release](https://github.com/iannellilorenzo/Kibo/releases/latest)
   and open it on your phone. You need Android 12 or later on a 64-bit ARM device.
2. Open Kibo and follow the two setup steps: enable the keyboard, then switch to it.
3. To write in Spanish, German or French, import a dictionary from Kibo's settings.

---

## Under the hood

Kotlin handles Android: the input method, the views, the text field, the settings. Rust handles what
has to be fast: touches, predictions and swipes.

| Part | Built with | What it does |
| :--- | :--- | :--- |
| Interface | Kotlin and Android Views | Draws the keyboard and settings in code, with no XML layouts and no Compose |
| Engine | Rust | Hit testing, Shift and page state, predictions, glide decoding, personal tuning |
| Bridge | JNI | Returns each key action packed in one 64-bit value, and stops Rust panics before they reach Android |
| Storage | Device-protected storage | Makes the keyboard available before the first unlock after a restart |

```text
 Android app (Kotlin)
 ┌──────────────────────────────────────────────────────┐
 │  KiboImeService ── WordWriter ── text field          │
 │        │                                             │
 │  KeyboardView ── KeyTouches ── GlideTracker          │
 └────────┬─────────────────────────────────────────────┘
          │  KrustBridge (JNI)
 ┌────────┴─────────────────────────────────────────────┐
 │  keyboard    touches, Shift, pages                   │
 │  predictor   typing · glide · sentence · history     │
 │              dictionaries · personal tuning          │
 └──────────────────────────────────────────────────────┘
 krust-engine (Rust)
```

### Reading a swipe

1. **Clean the path.** The trace is smoothed and resampled at even steps, measured in keys rather
   than pixels, so screen size doesn't matter. Kibo also notes where the finger slowed down.
2. **Narrow the vocabulary.** Words are grouped by first and last letter, and only the groups near
   the two ends of the swipe are opened. A compact check then drops the words whose letters the
   finger never passed in order.
3. **Compare shapes.** Dynamic programming aligns the trace with the ideal path of each remaining
   word and charges for distance, wrong direction, missed letters and misplaced pauses.
4. **Add context.** Word frequency, your own habits and the previous word complete the score.
5. **Look back.** Once the next word is there, the swipe before it is weighed again with both its neighbours. Another reading
   takes its place only if it wins by a wide margin.

Words are visited from the most common down, and the search stops when no remaining one can win. That
keeps less common words reachable without slowing down the rest.

### Correcting a word

Dictionaries are stored in a trie, explored with a beam search. The cost of a wrong letter depends on
how far the tap landed from where you usually hit the right key; missing, extra and swapped letters are considered too. The
previous word helps rank the candidates.

Dictionaries load into a second engine, which replaces the one in use when it is ready, so changing
them never blocks the keys.

## Build from source

You need JDK 17 or later, the Android SDK and NDK, and Rust with the Android target and `cargo-ndk`:

```bash
rustup target add aarch64-linux-android
cargo install cargo-ndk
```

Gradle finds the NDK installed from Android Studio, or the one in `ANDROID_NDK_HOME`, and builds the
Rust engine along with the app:

```bash
./gradlew installDebug              # build and install on a connected phone
./gradlew testDebugUnitTest         # Kotlin tests
cd krust-engine && cargo test --lib # Rust tests
```

| Path | Contents |
| :--- | :--- |
| `app/src/main/java/com/iannox/kibo/` | Input method, spell checker, settings screen and the bridge to Rust, with a package for each area: |
| `… keyboard/`, `bar/`, `panels/` | Keys and touches, suggestion bar, what opens in place of the keys |
| `… writing/`, `words/`, `answers/` | Edits and corrections, dictionaries, sums and dates worked out from text |
| `… clipboard/`, `emoji/`, `qr/`, `pictures/` | The panels and their screens |
| `… stickers/`, `media/` | Stickers, their editor, GIFs and videos |
| `… themes/`, `fonts/`, `ui/` | Looks and the parts every screen shares |
| `… settings/`, `prefs/` | Settings pages, and how settings are stored: each area declares its own |
| `… learning/` | Learned words, recorded swipes and tuning |
| `krust-engine/src/` | Touch state machine, word engine and JNI entry points |
| `app/src/main/assets/` | Built-in words and emoji data |
| `tools/` | Vocabulary, word pair and next word builders, and visual comparison between builds |

## License

Kibo is released under the [MIT License](LICENSE). It includes work by others, under their own terms:

- emoji order, names and keywords from Unicode and its CLDR project, under the
  [Unicode License](LICENSES/Unicode-3.0.txt);
- built-in words from the word lists of the Android Open Source Project, under the
  [Apache License 2.0](LICENSES/Apache-2.0.txt);
- everyday words those lists lack, their weight, which words go together and which come next, estimated from the sentences of
  [Tatoeba](https://tatoeba.org), under [CC BY 2.0](https://creativecommons.org/licenses/by/2.0/);
- most icons from Google's Material Icons, under the [Apache License 2.0](LICENSES/Apache-2.0.txt);
- the dictionary WOFF2 fonts are packed with, from [Brotli](https://github.com/google/brotli), under the
  [MIT License](LICENSES/Brotli-MIT.txt).
