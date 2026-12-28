package com.iannox.kibo

import android.provider.UserDictionary
import android.service.textservice.SpellCheckerService
import android.util.Log
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import com.iannox.kibo.words.KiboDictionaryLoader
import com.iannox.kibo.writing.SpellText
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Android's spell checker, on the keyboard's own dictionaries and learned words: it underlines what
 * autocorrect would have replaced, in any app and however it was written. It only reads: nothing
 * checked here is learned.
 */
class KiboSpellCheckerService : SpellCheckerService() {
    private val loaded = CountDownLatch(1)

    override fun onCreate() {
        super.onCreate()
        KiboDictionaryLoader.ensureLoadedAsync(this)
        KiboDictionaryLoader.runAfterLoad(loaded::countDown)
    }

    override fun createSession(): Session = KiboSession()

    // Android calls it on a thread of its own, one text after the other.
    private inner class KiboSession : Session() {
        override fun onCreate() = Unit

        override fun onGetSuggestions(textInfo: TextInfo, suggestionsLimit: Int): SuggestionsInfo =
            answer(textInfo, SpellText.words(textInfo.text.orEmpty()).singleOrNull(), suggestionsLimit, lazy(::userWords))

        override fun onGetSentenceSuggestionsMultiple(
            textInfos: Array<out TextInfo>,
            suggestionsLimit: Int
        ): Array<SentenceSuggestionsInfo> {
            val own = lazy(::userWords)
            return Array(textInfos.size) { i ->
                val textInfo = textInfos[i]
                val words = SpellText.words(textInfo.text.orEmpty())
                SentenceSuggestionsInfo(
                    Array(words.size) { answer(textInfo, words[it], suggestionsLimit, own) },
                    IntArray(words.size) { words[it].start },
                    IntArray(words.size) { words[it].text.length }
                )
            }
        }
    }

    private fun answer(asked: TextInfo, word: SpellText.Word?, limit: Int, own: Lazy<Set<String>>): SuggestionsInfo {
        val better = word?.let { betterThan(it, limit) }.orEmpty()
        val answer = if (word == null || better.isEmpty() || word.text.lowercase() in own.value) {
            SuggestionsInfo(0, null)
        } else {
            SuggestionsInfo(
                SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO or SuggestionsInfo.RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS,
                better
            )
        }
        return answer.apply { setCookieAndSequence(asked.cookie, asked.sequence) }
    }

    private fun betterThan(word: SpellText.Word, limit: Int): Array<String> {
        loaded.await(LOAD_WAIT_S, TimeUnit.SECONDS)
        return KrustBridge.safeMisspelled(word.text, word.previous, limit.coerceIn(1, MAX_SUGGESTIONS))
    }

    /** What "Add to dictionary" in Android's own menu adds to; only the spell checker in use may read it. */
    private fun userWords(): Set<String> = try {
        contentResolver.query(UserDictionary.Words.CONTENT_URI, arrayOf(UserDictionary.Words.WORD), null, null, null)
            ?.use { rows -> buildSet { while (rows.moveToNext()) rows.getString(0)?.let { add(it.lowercase()) } } }
            .orEmpty()
    } catch (e: RuntimeException) {
        // Locked away until the first unlock.
        Log.w("KiboSpellChecker", "no user dictionary", e)
        emptySet()
    }

    private companion object {
        const val LOAD_WAIT_S = 5L
        const val MAX_SUGGESTIONS = 5
    }
}
