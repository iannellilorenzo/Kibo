package com.iannox.kibo

import android.content.Context
import com.iannox.kibo.keyboard.FeedbackSettings
import com.iannox.kibo.words.LanguageSettings
import com.iannox.kibo.writing.WritingSettings

/** The settings the Rust engine works with, handed over again whenever one of them changes. */
internal object EngineSettings {
    fun sync(context: Context) {
        KrustBridge.updateConfig(
            autoCaps = WritingSettings.AUTO_CAPS.get(context),
            backspaceByWord = FeedbackSettings.BACKSPACE_BY_WORD.get(context),
            density = context.resources.displayMetrics.density
        )
        LanguageSettings.syncLanguages(context)
    }
}
