//! An output stream of AAudio, the shortest way there is from an app to the speaker.

use std::ffi::c_void;
use std::ptr;
use std::sync::atomic::Ordering;
use std::sync::Arc;

use super::{Mixer, Sounds, CHANNELS};

/// That of most phones: any other goes a longer way. KeySounds.RATE is the same.
const RATE: i32 = 48_000;

// From the NDK's AAudio.h.
const OK: i32 = 0;
const FORMAT_PCM_FLOAT: i32 = 2;
const PERFORMANCE_MODE_LOW_LATENCY: i32 = 12;
const USAGE_ASSISTANCE_SONIFICATION: i32 = 13;
const CONTENT_TYPE_SONIFICATION: i32 = 4;
const CALLBACK_RESULT_CONTINUE: i32 = 0;

#[repr(C)]
struct AAudioStreamBuilder {
    _opaque: [u8; 0],
}

#[repr(C)]
struct AAudioStream {
    _opaque: [u8; 0],
}

type DataCallback = extern "C" fn(*mut AAudioStream, *mut c_void, *mut c_void, i32) -> i32;
type ErrorCallback = extern "C" fn(*mut AAudioStream, *mut c_void, i32);

#[link(name = "aaudio")]
extern "C" {
    fn AAudio_createStreamBuilder(builder: *mut *mut AAudioStreamBuilder) -> i32;
    fn AAudioStreamBuilder_setFormat(builder: *mut AAudioStreamBuilder, format: i32);
    fn AAudioStreamBuilder_setSampleRate(builder: *mut AAudioStreamBuilder, rate: i32);
    fn AAudioStreamBuilder_setChannelCount(builder: *mut AAudioStreamBuilder, count: i32);
    fn AAudioStreamBuilder_setPerformanceMode(builder: *mut AAudioStreamBuilder, mode: i32);
    fn AAudioStreamBuilder_setUsage(builder: *mut AAudioStreamBuilder, usage: i32);
    fn AAudioStreamBuilder_setContentType(builder: *mut AAudioStreamBuilder, kind: i32);
    fn AAudioStreamBuilder_setDataCallback(builder: *mut AAudioStreamBuilder, callback: DataCallback, data: *mut c_void);
    fn AAudioStreamBuilder_setErrorCallback(builder: *mut AAudioStreamBuilder, callback: ErrorCallback, data: *mut c_void);
    fn AAudioStreamBuilder_openStream(builder: *mut AAudioStreamBuilder, stream: *mut *mut AAudioStream) -> i32;
    fn AAudioStreamBuilder_delete(builder: *mut AAudioStreamBuilder) -> i32;
    fn AAudioStream_requestStart(stream: *mut AAudioStream) -> i32;
    fn AAudioStream_requestStop(stream: *mut AAudioStream) -> i32;
    fn AAudioStream_close(stream: *mut AAudioStream) -> i32;
    fn AAudioStream_getFramesPerBurst(stream: *mut AAudioStream) -> i32;
    fn AAudioStream_getBufferSizeInFrames(stream: *mut AAudioStream) -> i32;
    fn AAudioStream_setBufferSizeInFrames(stream: *mut AAudioStream, frames: i32) -> i32;
    fn AAudioStream_getXRunCount(stream: *mut AAudioStream) -> i32;
}

/// What the audio thread works with, and nobody else while the stream is open.
struct Playing {
    sounds: Arc<Sounds>,
    mixer: Mixer,
    /// The times the buffer ran out.
    gaps: i32,
}

pub struct Stream {
    stream: *mut AAudioStream,
    playing: *mut Playing,
    /// Told that Android took the stream away, on a thread of its own.
    sounds: Arc<Sounds>,
}

// SAFETY: AAudio's calls may come from any thread, one at a time, and STREAM's lock sees to that.
unsafe impl Send for Stream {}

impl Stream {
    pub fn open(sounds: Arc<Sounds>) -> Option<Self> {
        let mut builder = ptr::null_mut();
        // SAFETY: the builder is used only once made, and deleted once. What the callbacks are given
        // lives until the stream is closed, in `drop`, or was never opened.
        unsafe {
            if AAudio_createStreamBuilder(&mut builder) != OK {
                return None;
            }
            let playing = Box::into_raw(Box::new(Playing { sounds: sounds.clone(), mixer: Mixer::default(), gaps: 0 }));
            AAudioStreamBuilder_setFormat(builder, FORMAT_PCM_FLOAT);
            AAudioStreamBuilder_setSampleRate(builder, RATE);
            AAudioStreamBuilder_setChannelCount(builder, CHANNELS as i32);
            AAudioStreamBuilder_setPerformanceMode(builder, PERFORMANCE_MODE_LOW_LATENCY);
            // Quiet when the phone is, as Android's own.
            AAudioStreamBuilder_setUsage(builder, USAGE_ASSISTANCE_SONIFICATION);
            AAudioStreamBuilder_setContentType(builder, CONTENT_TYPE_SONIFICATION);
            AAudioStreamBuilder_setDataCallback(builder, fill, playing.cast());
            AAudioStreamBuilder_setErrorCallback(builder, lose, Arc::as_ptr(&sounds).cast_mut().cast());
            let mut stream = ptr::null_mut();
            let opened = AAudioStreamBuilder_openStream(builder, &mut stream);
            AAudioStreamBuilder_delete(builder);
            if opened != OK {
                drop(Box::from_raw(playing));
                return None;
            }
            // What waits in the buffer is what a sound waits for: one burst playing, and one ready.
            AAudioStream_setBufferSizeInFrames(stream, AAudioStream_getFramesPerBurst(stream) * 2);
            Some(Self { stream, playing, sounds })
        }
    }

    pub fn start(&self) -> bool {
        // SAFETY: open until `drop`.
        unsafe { AAudioStream_requestStart(self.stream) == OK }
    }

    pub fn stop(&self) {
        // SAFETY: open until `drop`.
        unsafe { AAudioStream_requestStop(self.stream) };
    }
}

impl Drop for Stream {
    fn drop(&mut self) {
        self.sounds.awake.store(false, Ordering::Relaxed);
        // SAFETY: no callback runs once the stream is closed, and nothing else has `playing`.
        unsafe {
            AAudioStream_close(self.stream);
            drop(Box::from_raw(self.playing));
        }
    }
}

extern "C" fn fill(stream: *mut AAudioStream, playing: *mut c_void, out: *mut c_void, frames: i32) -> i32 {
    // SAFETY: AAudio calls this from one thread at a time, with the `Playing` of `open` and room for `frames`.
    unsafe {
        let playing = &mut *playing.cast::<Playing>();
        let out = std::slice::from_raw_parts_mut(out.cast::<f32>(), frames.max(0) as usize * CHANNELS);
        playing.mixer.mix(&playing.sounds, out);
        // A phone too slow for a buffer this short gets a longer one, a burst at a time.
        let gaps = AAudioStream_getXRunCount(stream);
        if gaps > playing.gaps {
            playing.gaps = gaps;
            AAudioStream_setBufferSizeInFrames(stream, AAudioStream_getBufferSizeInFrames(stream) + AAudioStream_getFramesPerBurst(stream));
        }
    }
    CALLBACK_RESULT_CONTINUE
}

/// The stream is gone, as when headphones are plugged in: the next key opens another.
extern "C" fn lose(_: *mut AAudioStream, sounds: *mut c_void, _: i32) {
    // SAFETY: the `Sounds` that `Stream` keeps until it has closed the stream.
    unsafe { &*sounds.cast::<Sounds>() }.awake.store(false, Ordering::Relaxed);
}
