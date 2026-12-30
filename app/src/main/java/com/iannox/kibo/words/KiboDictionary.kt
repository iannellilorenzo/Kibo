package com.iannox.kibo.words

import com.iannox.kibo.stickers.readUpTo
import com.iannox.kibo.ui.orNull
import java.util.zip.ZipInputStream

/**
 * A dictionary made for Kibo by tools/build_dictionaries.py, to download for a [language] it does not come with:
 * a zip of what it has as assets for its own.
 */
internal class KiboDictionary(val language: String, val words: ByteArray, val pairs: ByteArray, val nextWords: ByteArray) {

    companion object {
        const val EXTENSION = "kibodict"
        private const val RELEASE = "https://github.com/iannellilorenzo/Kibo/releases/latest/download"
        private const val MAX_FILE_BYTES = 32 * 1024 * 1024

        private val NAMES = mapOf("ES" to "spanish", "DE" to "german", "FR" to "french")

        /** The languages there is one for. */
        val LANGUAGES: Set<String> = NAMES.keys

        fun address(language: String) = "$RELEASE/kibo-${NAMES.getValue(language)}.$EXTENSION"

        /** Null if [bytes] are something else, whatever the name of the file. */
        fun read(bytes: ByteArray): KiboDictionary? = if (isZip(bytes)) orNull { readZip(bytes) } else null

        fun isZip(bytes: ByteArray) = bytes.size >= ZIP_START.size && ZIP_START.indices.all { bytes[it] == ZIP_START[it] }

        private fun readZip(bytes: ByteArray): KiboDictionary? {
            val files = HashMap<String, ByteArray>()
            ZipInputStream(bytes.inputStream()).use { zip ->
                generateSequence(zip::getNextEntry).filter { it.name in FILES }.forEach { entry ->
                    files[entry.name] = zip.readUpTo(MAX_FILE_BYTES) ?: return null
                }
            }
            if (files.size < FILES.size) return null
            val (language, words, pairs, nextWords) = FILES.map(files::getValue)
            return KiboDictionary(Languages.supported(String(language)) ?: return null, words, pairs, nextWords)
        }

        private val ZIP_START = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
        private val FILES = listOf("LANGUAGE", "words.tsv", "pairs.tsv", "next.tsv")
    }
}
