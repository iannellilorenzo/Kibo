package com.iannox.kibo

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class TranslationsTest {
    private val placeholder = Regex("%(?:\\d+\\$)?[ds]")

    /** Every translatable text by name, plural forms told apart by their quantity. */
    private fun texts(folder: String): Map<String, String> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/$folder/strings.xml")).documentElement
        val texts = LinkedHashMap<String, String>()
        for (node in root.elements()) {
            if (node.getAttribute("translatable") == "false") continue
            val name = node.getAttribute("name")
            if (node.tagName == "plurals") {
                for (item in node.elements()) texts["$name.${item.getAttribute("quantity")}"] = item.textContent
            } else {
                texts[name] = node.textContent
            }
        }
        return texts
    }

    private fun Element.elements(): List<Element> =
        (0 until childNodes.length).map(childNodes::item).filterIsInstance<Element>()

    @Test
    fun everyTextIsTranslated() {
        assertEquals(texts("values").keys, texts("values-it").keys)
    }

    /** A placeholder lost or retyped in a translation crashes only where that language is in use. */
    @Test
    fun translationsKeepTheirPlaceholders() {
        val italian = texts("values-it")
        for ((name, english) in texts("values")) {
            fun of(text: String?) = placeholder.findAll(text.orEmpty()).map { it.value }.sorted().toList()
            assertEquals(name, of(english), of(italian[name]))
        }
    }
}
