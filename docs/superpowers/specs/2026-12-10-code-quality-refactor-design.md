# Code quality refactor

## Why

Finding things is slow: five files hold most of the ~20k lines (`SettingsActivity` 3.7k,
`KeyboardView` 3.7k, `predictor.rs` 3.2k, `KiboPrefs` 2.3k, `KiboImeService` 1.7k), and single
functions run to hundreds of lines (`SettingsActivity.onCreate` ~1070, `KeyboardView.onTouchEvent`
~330, `buildClipboardCard` ~290, `renderLayout` ~245). Line-level quality is already fine: no
Kotlin warnings, 4 minor clippy lints, no TODOs.

## Goals

- Each feature lives in one place, with a name that says what it is.
- Files mostly under ~800 lines; no function over ~150.
- Logic that can run without Android becomes pure and gets JVM tests.

## Non-goals and anti-goals

- No behaviour change inside a refactor step. A bug found on the way is fixed in its own commit.
- No package reshuffle yet: it touches every import for little gain. Revisit once files are split.
- No abstraction for its own sake: an extracted class must own state or logic, not just forward calls.

## Approach

Picked: split by feature into real classes, one piece at a time, each compiling, tested and
committed on its own. Rejected: extension-function files (shorter files, same tangle, wider
visibility) and moving to packages first (churn before value).

## Order

1. **Clipboard history out of `KiboPrefs`** into `ClipboardHistory`, with decode, encode and
   normalize made pure and tested. Done.
2. **Settings pages out of `SettingsActivity.onCreate`**: one builder per page, shared card, row and
   selector helpers in one place.
3. **Keyboard panels out of `KeyboardView`**: `ClipboardPanel` and `EmojiPanel` own their views and
   state; repeated button builders become one factory.
4. **`KeyboardView` touch and layout**: split `onTouchEvent` and `renderLayout` by gesture and region.
5. **`KiboImeService`**: clipboard sync and expiry into their own class; then the suggestion flow.
6. **`KrustBridge`**: its 18 empty catches around JNI calls, reviewed and folded into one guarded call.
7. **Rust**: the clippy lints; split `predictor.rs` further only where a module boundary is clear.

## Verification per step

`./gradlew compileDebugKotlin testDebugUnitTest`, `cargo test --lib` when Rust changes, then a
smoke check on the Pixel of the area moved.

## Releases

Refactor steps are pushed to `main` without a version bump; they ship with the next user-visible
change.
