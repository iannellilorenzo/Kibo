package com.iannox.kibo.settings

import com.iannox.kibo.R
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import org.w3c.dom.NodeList

class AppIconTest {
    private class Alias(val icon: String, val isEnabled: Boolean)

    private val inManifest: Map<String, Alias> = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(File("src/main/AndroidManifest.xml")).getElementsByTagName("activity-alias").elements()
        .filter(::isAmongTheApps)
        .associate { it.getAttribute("android:name") to Alias(it.getAttribute("android:icon"), it.getAttribute("android:enabled") == "true") }

    private fun isAmongTheApps(alias: Element) = alias.getElementsByTagName("category").elements()
        .any { it.getAttribute("android:name") == "android.intent.category.LAUNCHER" }

    private fun NodeList.elements() = (0 until length).map { item(it) as Element }

    /** One missing there would crash once picked. */
    @Test
    fun everyIconIsInTheManifest() {
        val names = R.mipmap::class.java.fields.associate { it.getInt(null) to "@mipmap/${it.name}" }
        assertEquals(AppIcon.entries.associate { ".${it.alias}" to names[it.image] }, inManifest.mapValues { it.value.icon })
    }

    /** The one that took the place of another in the manifest is offered once. */
    @Test
    fun noIconIsOfferedTwice() {
        assertEquals(AppIcon.choices.size, AppIcon.choices.map { it.image }.toSet().size)
        assertEquals(AppIcon.choices, AppIcon.entries.map { it.offered }.distinct())
    }

    /** Two would be two Kibos among the apps, none would be no way in. */
    @Test
    fun onlyTheDefaultStartsEnabled() {
        assertEquals(listOf(".${AppIcon.DEFAULT.alias}"), inManifest.filterValues { it.isEnabled }.keys.toList())
    }
}
