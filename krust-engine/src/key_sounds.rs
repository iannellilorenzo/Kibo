//! The sounds of the keys, on an audio stream of Kibo's own that stays awake while the user types.
//! Android's players let the audio hardware sleep between two words, and the next key is heard late.

// The stream that uses most of this is only there on Android.
#![cfg_attr(not(target_os = "android"), allow(dead_code))]

use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering};
use std::sync::{Arc, Mutex, PoisonError, TryLockError};

#[cfg(target_os = "android")]
mod stream;
#[cfg(not(target_os = "android"))]
mod stream {
    //! There is nothing to hear in host tests.
    pub struct Stream;
    impl Stream {
        pub fn open(_: std::sync::Arc<super::Sounds>) -> Option<Self> {
            None
        }
        pub fn start(&self) -> bool {
            false
        }
        pub fn stop(&self) {}
    }
}
use stream::Stream;

pub const CHANNELS: usize = 2;
/// Keys pressed before the audio thread looks again: a power of 2, for the count of them to wrap around.
const QUEUE: u32 = 16;
const VOICES: usize = 8;

/// What each sound is made of, and which to play. The main thread asks and the audio thread picks up:
/// neither ever waits for the other.
pub struct Sounds {
    samples: Vec<Vec<i16>>,
    asked: [AtomicU64; QUEUE as usize],
    asked_count: AtomicU32,
    heard_count: AtomicU32,
    /// Whether what is asked is heard at once.
    awake: AtomicBool,
}

impl Sounds {
    fn new(samples: Vec<Vec<i16>>) -> Self {
        Self {
            samples,
            asked: Default::default(),
            asked_count: AtomicU32::new(0),
            heard_count: AtomicU32::new(0),
            awake: AtomicBool::new(false),
        }
    }

    fn ask(&self, sound: u32, volume: f32) {
        let at = self.asked_count.load(Ordering::Relaxed);
        self.asked[(at % QUEUE) as usize].store(u64::from(sound) << 32 | u64::from(volume.to_bits()), Ordering::Relaxed);
        self.asked_count.store(at.wrapping_add(1), Ordering::Release);
    }

    /// Calls `play` for the sounds asked since the last time.
    fn pick_up(&self, mut play: impl FnMut(usize, f32)) {
        let asked = self.asked_count.load(Ordering::Acquire);
        let waiting = asked.wrapping_sub(self.heard_count.load(Ordering::Relaxed)).min(QUEUE);
        for back in (1..=waiting).rev() {
            let request = self.asked[(asked.wrapping_sub(back) % QUEUE) as usize].load(Ordering::Relaxed);
            play((request >> 32) as usize, f32::from_bits(request as u32));
        }
        self.heard_count.store(asked, Ordering::Relaxed);
    }
}

#[derive(Clone, Copy, Default)]
struct Voice {
    sound: usize,
    volume: f32,
    /// The next sample to play.
    at: usize,
    playing: bool,
}

/// Runs on the audio thread, which must never be made to wait: no locks and no allocations.
#[derive(Default)]
struct Mixer {
    voices: [Voice; VOICES],
}

impl Mixer {
    /// Fills `out`, of [`CHANNELS`] samples for each frame.
    fn mix(&mut self, sounds: &Sounds, out: &mut [f32]) {
        sounds.pick_up(|sound, volume| {
            // With all of them playing, the one nearest to its end gives way.
            if let Some(voice) = self.voices.iter_mut().max_by_key(|voice| (!voice.playing, voice.at)) {
                *voice = Voice { sound, volume, at: 0, playing: true };
            }
        });
        out.fill(0.0);
        for voice in self.voices.iter_mut().filter(|voice| voice.playing) {
            let rest = sounds.samples.get(voice.sound).and_then(|samples| samples.get(voice.at..)).unwrap_or_default();
            let gain = voice.volume / 32768.0;
            for (frame, &sample) in out.as_chunks_mut::<CHANNELS>().0.iter_mut().zip(rest) {
                frame.iter_mut().for_each(|out| *out += f32::from(sample) * gain);
            }
            voice.at += out.len() / CHANNELS;
            voice.playing = voice.at < sounds.samples.get(voice.sound).map_or(0, Vec::len);
        }
        out.iter_mut().for_each(|out| *out = out.clamp(-1.0, 1.0));
    }
}

/// Held for a moment only: the main thread takes it at every key.
static SOUNDS: Mutex<Option<Arc<Sounds>>> = Mutex::new(None);
/// Held as long as Android takes to open or start it: never for the main thread.
static STREAM: Mutex<Option<Stream>> = Mutex::new(None);

/// Replaces the sounds, with none to let go of the audio hardware too.
pub fn load(samples: Vec<Vec<i16>>) {
    let mut stream = STREAM.lock().unwrap_or_else(PoisonError::into_inner);
    *stream = None;
    let sounds = (!samples.is_empty()).then(|| Arc::new(Sounds::new(samples)));
    *SOUNDS.lock().unwrap_or_else(PoisonError::into_inner) = sounds;
}

/// Gets ready to play at once. False if this phone can not.
pub fn wake() -> bool {
    let mut stream = STREAM.lock().unwrap_or_else(PoisonError::into_inner);
    let Some(sounds) = SOUNDS.lock().unwrap_or_else(PoisonError::into_inner).clone() else { return false };
    if sounds.awake.load(Ordering::Relaxed) {
        return true;
    }
    // One that Android took away, as when headphones are plugged in, does not start again.
    if !stream.as_ref().is_some_and(Stream::start) {
        // Closed before the next one opens.
        *stream = None;
        *stream = Stream::open(sounds.clone()).filter(Stream::start);
    }
    sounds.awake.store(stream.is_some(), Ordering::Relaxed);
    stream.is_some()
}

/// Lets the audio hardware sleep.
pub fn rest() {
    let stream = STREAM.lock().unwrap_or_else(PoisonError::into_inner);
    if let Some(sounds) = SOUNDS.lock().unwrap_or_else(PoisonError::into_inner).as_ref() {
        sounds.awake.store(false, Ordering::Relaxed);
    }
    if let Some(stream) = stream.as_ref() {
        stream.stop();
    }
}

/// False when it takes a [`wake`] to hear it.
pub fn play(sound: u32, volume: f32) -> bool {
    let sounds = match SOUNDS.try_lock() {
        Ok(sounds) => sounds,
        Err(TryLockError::Poisoned(sounds)) => sounds.into_inner(),
        Err(TryLockError::WouldBlock) => return false,
    };
    let Some(sounds) = sounds.as_ref() else { return false };
    sounds.ask(sound, volume);
    sounds.awake.load(Ordering::Relaxed)
}

#[cfg(test)]
mod tests {
    use super::*;

    const HALF: i16 = 16384;

    fn mixed(mixer: &mut Mixer, sounds: &Sounds, frames: usize) -> Vec<f32> {
        let mut out = vec![9.0; frames * CHANNELS];
        mixer.mix(sounds, &mut out);
        assert!(out.as_chunks::<CHANNELS>().0.iter().all(|frame| frame[0] == frame[1]));
        out.into_iter().step_by(CHANNELS).collect()
    }

    #[test]
    fn a_sound_starts_with_the_next_samples_and_ends() {
        let sounds = Sounds::new(vec![vec![HALF; 3], vec![-HALF; 1]]);
        let mut mixer = Mixer::default();
        assert_eq!(mixed(&mut mixer, &sounds, 2), [0.0, 0.0]);
        sounds.ask(0, 1.0);
        assert_eq!(mixed(&mut mixer, &sounds, 2), [0.5, 0.5]);
        sounds.ask(1, 0.5);
        assert_eq!(mixed(&mut mixer, &sounds, 2), [0.25, 0.0]);
        assert_eq!(mixed(&mut mixer, &sounds, 2), [0.0, 0.0]);
    }

    #[test]
    fn more_keys_than_voices_leave_the_latest_ones() {
        let sounds = Sounds::new(vec![vec![HALF; 100], vec![HALF; 100]]);
        let mut mixer = Mixer::default();
        for _ in 0..QUEUE * 3 {
            sounds.ask(0, 1.0);
        }
        // Loud, and never more than loud.
        assert_eq!(mixed(&mut mixer, &sounds, 1), [1.0]);
        sounds.ask(1, 1.0);
        mixed(&mut mixer, &sounds, 1);
        assert!(mixer.voices.iter().any(|voice| voice.sound == 1));
        mixed(&mut mixer, &sounds, 100);
        assert!(mixer.voices.iter().all(|voice| !voice.playing));
    }

    #[test]
    fn a_sound_there_is_not_is_silence() {
        let sounds = Sounds::new(vec![vec![]]);
        let mut mixer = Mixer::default();
        sounds.ask(0, 1.0);
        sounds.ask(7, 1.0);
        assert_eq!(mixed(&mut mixer, &sounds, 2), [0.0, 0.0]);
    }
}
