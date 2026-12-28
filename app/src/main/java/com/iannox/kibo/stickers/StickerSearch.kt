package com.iannox.kibo.stickers

import android.content.Context
import com.iannox.kibo.emoji.EmojiData
import com.iannox.kibo.ui.SearchQuery
import com.iannox.kibo.words.LanguageSettings

/** Finds the [Stickers] by what is written on them, the words that offer them, or the emoji of their folder. */
internal object StickerSearch {
    /** All of them for no [query], in their usual order. */
    fun find(context: Context, query: String): List<String> {
        val all = Stickers.all(context, StickerFolders.NONE)
        if (query.isBlank()) return all
        val captions = StickerCaptions.all(context)
        val places = StickerFolders.places(context)
        val language = LanguageSettings.getActiveLanguage(context)
        val folders = StickerFolders.all(context).associate { it.id to EmojiData.nameOf(context, language, it.emoji).orEmpty() }
        return all.filter { name ->
            matches(query, StickerWords.of(context, name) + captions[name].orEmpty() + folders[places[name]?.folder].orEmpty())
        }
    }

    /** Whether every word of [query] is somewhere in [texts], whole or not. */
    fun matches(query: String, texts: List<String>): Boolean {
        val folded = texts.map(SearchQuery::fold)
        return SearchQuery.fold(query).split(' ').filter { it.isNotEmpty() }.all { word -> folded.any { word in it } }
    }
}
