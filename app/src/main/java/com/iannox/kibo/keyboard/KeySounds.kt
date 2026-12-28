package com.iannox.kibo.keyboard

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.R
import com.iannox.kibo.themes.OwnThemes
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.themes.ThemeSettings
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

    /** Kibo's sounds are as loud as sounds can be, and Android's are not. */
    private const val LOUDNESS = 0.6f

    private var loaded = ANDROID
    private var pool: SoundPool? = null
    private var sounds = IntArray(0)

    /** Every sound there is, by its number, with its name. */
    fun all(context: Context): List<Pair<Int, String>> = KINDS.mapIndexed { i, kind -> ANDROID + i to context.getString(kind.name) }

    /** The sound of [theme], or else the one for the whole keyboard. */
    fun of(context: Context, theme: ThemePick): Int {
        val ofTheme = if (theme.mode == ThemeSettings.THEME_OWN) OwnThemes.find(context, theme.own)?.sound else null
        return ofTheme?.takeIf { it != USUAL } ?: FeedbackSettings.KEY_SOUND_KIND.get(context)
    }

    /** Reads the sounds of [kind], which takes a moment, and lets go of those of the last. */
    @Suppress("DEPRECATION")
    fun load(context: Context, kind: Int) {
        if (kind == loaded) return
        pool?.release()
        pool = null
        loaded = kind
        if (kind == ANDROID) return
        val attributes = AudioAttributes.Builder()
            // Quiet when the phone is, as Android's own.
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            // Android plays them sooner. Deprecated for a setting SoundPool has no way to pass on.
            .setFlags(AudioAttributes.FLAG_LOW_LATENCY)
            .build()
        pool = SoundPool.Builder().setMaxStreams(4).setAudioAttributes(attributes).build().also { pool ->
            sounds = KINDS[kind - ANDROID].sounds.map { pool.load(context, it, 1) }.toIntArray()
        }
    }

    /** The sound of the key [code] in the kind last [load]ed. False if it is still being read. */
    fun play(audio: AudioManager?, code: Int, volume: Float): Boolean {
        val pool = pool
        if (pool == null) {
            audio?.playSoundEffect(
                when (code) {
                    ' '.code -> AudioManager.FX_KEYPRESS_SPACEBAR
                    KrustBridge.KEY_BACKSPACE -> AudioManager.FX_KEYPRESS_DELETE
                    KrustBridge.KEY_ENTER -> AudioManager.FX_KEYPRESS_RETURN
                    else -> AudioManager.FX_KEYPRESS_STANDARD
                },
                volume
            )
            return true
        }
        val sound = when (code) {
            ' '.code -> 1
            KrustBridge.KEY_ENTER -> 2
            KrustBridge.KEY_BACKSPACE -> 3
            else -> 0
        }
        // The very same sound at every key would sound like a machine gun. A change of pitch would be played later.
        val loudness = volume * LOUDNESS * (0.8f + Random.nextFloat() * 0.2f)
        return pool.play(sounds[sound], loudness, loudness, 1, 0, 1f) != 0
    }

    /** Plays [kind] once, as soon as it is read, for the user to choose by ear. */
    fun preview(context: Context, kind: Int, volume: Float) {
        load(context, kind)
        val audio = context.getSystemService(AudioManager::class.java)
        if (play(audio, 'a'.code, volume)) return
        pool?.setOnLoadCompleteListener { _, sound, _ -> if (sound == sounds[0]) play(audio, 'a'.code, volume) }
    }
}
