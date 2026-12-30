package com.iannox.kibo.keyboard

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.R
import com.iannox.kibo.stickers.StickerSound
import com.iannox.kibo.themes.OwnThemes
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.themes.ThemeSettings
import com.iannox.kibo.ui.orNull
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.random.Random

/** The sounds the keys can make: Android's own, or one of Kibo's, made by tools/make_key_sounds.py. */
internal object KeySounds {
    /** For a theme: the one picked for the whole keyboard. */
    const val USUAL = 0
    const val ANDROID = 1

    /** [sounds] are for a letter, the space bar, Enter and Delete, and none for Android's own. */
    private class Kind(val name: Int, vararg val sounds: Int)

    private val KINDS = listOf(
        Kind(R.string.sound_android),
        Kind(
            R.string.sound_typewriter,
            R.raw.sound_typewriter_key, R.raw.sound_typewriter_space, R.raw.sound_typewriter_enter, R.raw.sound_typewriter_delete
        ),
        Kind(
            R.string.sound_mechanical,
            R.raw.sound_mechanical_key, R.raw.sound_mechanical_space, R.raw.sound_mechanical_enter, R.raw.sound_mechanical_delete
        ),
        Kind(
            R.string.sound_drop,
            R.raw.sound_drop_key, R.raw.sound_drop_space, R.raw.sound_drop_enter, R.raw.sound_drop_delete
        ),
        Kind(
            R.string.sound_wood,
            R.raw.sound_wood_key, R.raw.sound_wood_space, R.raw.sound_wood_enter, R.raw.sound_wood_delete
        )
    )
    val LAST = ANDROID + KINDS.lastIndex

    /** Android's own, in the order of a [Kind]'s. */
    private val ANDROID_FILES = listOf("KeypressStandard.ogg", "KeypressSpacebar.ogg", "KeypressReturn.ogg", "KeypressDelete.ogg")
    private val ANDROID_FOLDERS = listOf("/product/media/audio/ui", "/system/media/audio/ui")

    /** What the engine plays at. */
    private const val RATE = 48_000

    /** Kibo's sounds are as loud as sounds can be, and Android's are not. */
    private const val LOUDNESS = 0.6f

    /** How long after a key the phone is kept ready to play the next at once, which takes some battery. */
    private const val READY_MS = 20_000L

    private var loaded: Int? = null

    /** The engine can not play them on this phone, or read them: Android does, if later. */
    @Volatile
    private var leftToAndroid = false

    // What takes a moment, in turn.
    private val worker by lazy { Executors.newSingleThreadExecutor() }
    private val mainThread by lazy { Handler(Looper.getMainLooper()) }
    private val restSoon = Runnable(::rest)

    /** Every sound there is, by its number, with its name. */
    fun all(context: Context): List<Pair<Int, String>> = KINDS.mapIndexed { i, kind -> ANDROID + i to context.getString(kind.name) }

    /** The sound of [theme], or else the one for the whole keyboard. */
    fun of(context: Context, theme: ThemePick): Int {
        val ofTheme = if (theme.mode == ThemeSettings.THEME_OWN) OwnThemes.find(context, theme.own)?.sound else null
        return ofTheme?.takeIf { it != USUAL } ?: FeedbackSettings.KEY_SOUND_KIND.get(context)
    }

    /** Reads the sounds of [kind] and lets go of those of the last. None if it is null. */
    fun load(context: Context, kind: Int?) {
        if (kind == loaded) return
        loaded = kind
        worker.execute {
            KrustBridge.safeLoadKeySounds(kind?.let { orNull { read(context, KINDS[it - ANDROID]) } }.orEmpty())
        }
    }

    private fun read(context: Context, kind: Kind): List<ShortArray> {
        fun samples(source: AssetFileDescriptor) = source.use { StickerSound.readSamples(it, RATE) } ?: throw IOException("No sound")
        if (kind.sounds.isNotEmpty()) return kind.sounds.map { samples(context.resources.openRawResourceFd(it)) }
        val folder = ANDROID_FOLDERS.first { File(it, ANDROID_FILES.first()).exists() }
        return ANDROID_FILES.map {
            val file = ParcelFileDescriptor.open(File(folder, it), ParcelFileDescriptor.MODE_READ_ONLY)
            samples(AssetFileDescriptor(file, 0, AssetFileDescriptor.UNKNOWN_LENGTH))
        }
    }

    /** Gets the phone ready to play at once, until some time after the last key: woken by a key, it plays that one late. */
    fun wake() {
        restLater()
        worker.execute { leftToAndroid = !KrustBridge.safeWakeKeySounds() }
    }

    /** No key is coming. */
    fun rest() {
        if (loaded == null) return
        mainThread.removeCallbacks(restSoon)
        worker.execute(KrustBridge::safeRestKeySounds)
    }

    private fun restLater() {
        mainThread.removeCallbacks(restSoon)
        mainThread.postDelayed(restSoon, READY_MS)
    }

    /** The sound of the key [code] in the kind last [load]ed. */
    fun play(audio: AudioManager?, code: Int, volume: Float) {
        if (leftToAndroid) return playByAndroid(audio, code, volume)
        val sound = when (code) {
            ' '.code -> 1
            KrustBridge.KEY_ENTER -> 2
            KrustBridge.KEY_BACKSPACE -> 3
            else -> 0
        }
        // The very same sound at every key would sound like a machine gun.
        val loudness = if (loaded == ANDROID) volume else volume * LOUDNESS * (0.8f + Random.nextFloat() * 0.2f)
        if (KrustBridge.safePlayKeySound(sound, loudness)) restLater() else wake()
    }

    private fun playByAndroid(audio: AudioManager?, code: Int, volume: Float) {
        audio?.playSoundEffect(
            when (code) {
                ' '.code -> AudioManager.FX_KEYPRESS_SPACEBAR
                KrustBridge.KEY_BACKSPACE -> AudioManager.FX_KEYPRESS_DELETE
                KrustBridge.KEY_ENTER -> AudioManager.FX_KEYPRESS_RETURN
                else -> AudioManager.FX_KEYPRESS_STANDARD
            },
            volume
        )
    }

    /** Plays [kind] once, as soon as it is read, for the user to choose by ear. */
    fun preview(context: Context, kind: Int, volume: Float) {
        load(context, kind)
        wake()
        val audio = context.getSystemService(AudioManager::class.java)
        worker.execute { mainThread.post { play(audio, 'a'.code, volume) } }
    }
}
