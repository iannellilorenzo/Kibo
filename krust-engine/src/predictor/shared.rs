//! The engine the keyboard reads, and the next one while it is being built.
//!
//! Dictionaries take up to a few seconds to load. They go into an engine of their own, which then
//! takes the place of the one in use: a key pressed meanwhile neither waits for the load nor finds
//! the words gone.

use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::{Mutex, MutexGuard, OnceLock, RwLock, RwLockReadGuard, RwLockWriteGuard};

use super::PredictorEngine;

static LOADING: Mutex<Option<PredictorEngine>> = Mutex::new(None);

fn live() -> &'static RwLock<PredictorEngine> {
    static LIVE: OnceLock<RwLock<PredictorEngine>> = OnceLock::new();
    LIVE.get_or_init(|| RwLock::new(PredictorEngine::new()))
}

// A panic while a lock was held leaves a word half learned at worst: no reason to stop suggesting.
pub fn read() -> RwLockReadGuard<'static, PredictorEngine> {
    live().read().unwrap_or_else(|e| e.into_inner())
}

pub fn write() -> RwLockWriteGuard<'static, PredictorEngine> {
    live().write().unwrap_or_else(|e| e.into_inner())
}

/// The engine dictionaries are being read into, between [`begin_load`] and [`commit_load`];
/// then the one it replaced, until [`end_load`].
pub fn loading() -> MutexGuard<'static, Option<PredictorEngine>> {
    LOADING.lock().unwrap_or_else(|e| e.into_inner())
}

pub fn begin_load() {
    let mut next = PredictorEngine::new();
    next.adopt_settings(&read());
    *loading() = Some(next);
}

/// Merges a dictionary into the engine being loaded. A panic part way would leave it with half of
/// it, so that engine is dropped: `None`, then and until the next [`begin_load`].
pub fn merge<R>(add: impl FnOnce(&mut PredictorEngine) -> R) -> Option<R> {
    catch_unwind(AssertUnwindSafe(|| loading().as_mut().map(add))).unwrap_or_else(|_| {
        end_load();
        None
    })
}

/// Adds a word to the user's dictionary: to the engine in use and, during a load, to the one that will take its place.
pub fn add_personal_word(word: &str, lang_mask: u8) {
    write().add_personal_word(word, lang_mask);
    if let Some(engine) = loading().as_mut() {
        engine.add_personal_word(word, lang_mask);
    }
}

/// Puts the loaded engine in use. The one it replaces is left to [`end_load`]: freeing it takes a
/// while, and the caller holds back learning until this returns.
pub fn commit_load() {
    let Some(mut next) = loading().take() else {
        return;
    };
    // New keys measure every word again: done here if the layout changed during the load, so that
    // the second pass, under the lock, finds nothing left to do.
    next.adopt_settings(&read());
    let mut engine = write();
    next.adopt_settings(&engine);
    std::mem::swap(&mut *engine, &mut next);
    drop(engine);
    *loading() = Some(next);
}

/// Frees what the load leaves behind: the engine replaced, or the one a failed load half built.
pub fn end_load() {
    let left = loading().take();
    drop(left);
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::predictor::{LANG_EN, LANG_IT};

    #[test]
    fn a_load_replaces_the_words_at_once_and_keeps_the_settings() {
        let load = |words: &str| {
            begin_load();
            loading().as_mut().unwrap().merge_dictionary(words, LANG_IT);
        };
        load("cane\t900\n");
        commit_load();
        end_load();
        write().insert_word("canestro", 800);

        load("cane\t900\ngatto\t700\n");
        assert_eq!(read().get_indexed_word_count(), 2, "the old words stay until the new ones are ready");

        // Changed by the user while the dictionaries load.
        write().set_active_language_mask(LANG_EN);
        write().set_blocked_words(["gatto"].into_iter());
        write().set_tap_habits("c:3:0.5000:0.0000");
        let (xs, ys): (Vec<f32>, Vec<f32>) = (0..26).map(|i| ((i % 9) as f32 * 0.11, (i / 9) as f32 * 0.4)).unzip();
        write().update_key_geometry("abcdefghijklmnopqrstuvwxyz", &xs, &ys);
        commit_load();

        let engine = read();
        assert!(engine.lexicon_freqs("gatto").is_some());
        assert!(engine.lexicon_freqs("canestro").is_none(), "only what was loaded is left");
        assert_eq!(engine.inner.active_lang_mask, LANG_EN);
        assert!(engine.inner.blocked_words.contains("gatto"));
        assert_eq!(engine.tap_habits(), "c:3:0.5000:0.0000");
        let cane = engine.inner.glide_buckets[&('c', 'e')].iter().find(|e| engine.inner.words.spelling(e.word) == "cane").unwrap();
        let mut measured_before = PredictorEngine::new();
        measured_before.merge_dictionary("cane\t900\n", LANG_IT);
        let before = &measured_before.inner.glide_buckets[&('c', 'e')][0];
        assert_ne!(cane.ideal_len, before.ideal_len, "words are measured on the new keys");

        drop(engine);
        end_load();
        commit_load();
        assert_eq!(read().get_indexed_word_count(), 2, "with no load begun there is nothing to take in");

        begin_load();
        assert_eq!(merge(|engine| engine.merge_dictionary("topo\t900\n", LANG_IT)), Some(()));
        let broken: Option<()> = merge(|engine| {
            engine.merge_dictionary("lupo\t900\n", LANG_IT);
            panic!("bad dictionary");
        });
        assert_eq!(broken, None);
        assert_eq!(merge(|_| ()), None, "a load that lost a dictionary half way takes no more");
        commit_load();
        assert!(read().lexicon_freqs("gatto").is_some() && read().lexicon_freqs("topo").is_none());

        add_personal_word("Kibo", LANG_IT);
        assert!(read().lexicon_freqs("kibo").is_some(), "with no load under way it is known at once");
        begin_load();
        add_personal_word("Krust", LANG_IT);
        assert!(read().lexicon_freqs("krust").is_some());
        commit_load();
        end_load();
        assert!(read().lexicon_freqs("krust").is_some(), "a load that had begun does not lose it");
    }
}
