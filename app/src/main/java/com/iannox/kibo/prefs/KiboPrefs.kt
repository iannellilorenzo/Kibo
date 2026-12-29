package com.iannox.kibo.prefs

import android.content.Context
import android.content.SharedPreferences
import com.iannox.kibo.answers.AnswerSettings
import com.iannox.kibo.bar.SuggestionSettings
import com.iannox.kibo.clipboard.ClipboardSettings
import com.iannox.kibo.emoji.EmojiSettings
import com.iannox.kibo.keyboard.FeedbackSettings
import com.iannox.kibo.keyboard.GlideSettings
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.learning.LearningSettings
import com.iannox.kibo.pictures.RetouchSettings
import com.iannox.kibo.qr.QrSettings
import com.iannox.kibo.settings.BackupSettings
import com.iannox.kibo.settings.SettingsBackup
import com.iannox.kibo.stickers.StickerSettings
import com.iannox.kibo.stickers.editor.MakerSettings
import com.iannox.kibo.themes.ThemeSettings
import com.iannox.kibo.ui.ScreenSettings
import com.iannox.kibo.words.ImportedDictionaries
import com.iannox.kibo.words.LanguageSettings
import com.iannox.kibo.words.PersonalWords
import com.iannox.kibo.writing.WritingSettings

/**
 * The storage of the settings, which everything else Kibo keeps shares with them. Lists edited from several
 * threads, in [ImportedDictionaries], [PersonalWords] and [com.iannox.kibo.learning.LearnedWords], all lock
 * on this object: loading the dictionaries holds it to read the words as they stand.
 */
object KiboPrefs {
    private const val PREFS_NAME = "kibo_prefs"

    /** Listed here since an object that nothing has touched yet does not exist. */
    internal val areas: List<SettingsArea> get() = listOf(
        KeyboardSettings,
        FeedbackSettings,
        GlideSettings,
        ThemeSettings,
        SuggestionSettings,
        WritingSettings,
        AnswerSettings,
        LanguageSettings,
        LearningSettings,
        ClipboardSettings,
        EmojiSettings,
        StickerSettings,
        MakerSettings,
        QrSettings,
        RetouchSettings,
        ScreenSettings,
        BackupSettings,
        Incognito
    )

    // Kept: getting there builds a new Context each time, and a key press reads several settings.
    @Volatile
    private var storage: SharedPreferences? = null

    internal fun prefs(context: Context): SharedPreferences =
        storage ?: context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .also { storage = it }

    /** SharedPreferences keeps listeners weakly: the caller must hold [listener] while registered. */
    fun registerChangeListener(context: Context, listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs(context).registerOnSharedPreferenceChangeListener(listener)

    fun unregisterChangeListener(context: Context, listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs(context).unregisterOnSharedPreferenceChangeListener(listener)

    /**
     * What [SettingsBackup] always carries, with the type it is stored as. Learned words, dictionaries, shortcuts and
     * clipboard are user data and stay out, unless asked for. Import checks each value against this type, since a mismatch would
     * make the getter throw.
     */
    internal fun portableSettings(): Map<String, Char> =
        areas.fold(SettingsGroup.lockKeys.associateWith { 'b' }) { all, area -> all + area.portable }
}
