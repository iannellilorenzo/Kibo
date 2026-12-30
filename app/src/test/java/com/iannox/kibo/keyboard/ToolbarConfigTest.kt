package com.iannox.kibo.keyboard

import com.iannox.kibo.FakeContext
import com.iannox.kibo.FakePreferences
import com.iannox.kibo.prefs.PerApp
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolbarConfigTest {
    private val context = FakeContext(File("unused"))

    private fun visible() = ToolbarConfig.visibleTools(context).map { it.id }

    @Test
    fun anAppHasToolsOfItsOwn() {
        val everywhere = visible()
        assertTrue("more" in everywhere)
        assertFalse("bold" in everywhere)
        val bold = ToolbarConfig.items(context).filter { it.tool.id == "bold" || it.tool.id == "emoji" }.sortedBy { it.tool.id }.onEach { it.enabled = true }
        val rest = ToolbarConfig.items(context).filterNot { it.tool.id == "bold" || it.tool.id == "emoji" }.onEach { it.enabled = false }
        ToolbarConfig.save(context, bold + rest, "com.chat")
        ToolbarConfig.save(context, ToolbarConfig.items(context), "com.notes")
        assertEquals(setOf("com.chat", "com.notes"), ToolbarConfig.apps(context))

        PerApp.onEntered(context, "com.chat")
        assertEquals(listOf("bold", "emoji"), visible())
        PerApp.onEntered(context, "com.other")
        assertEquals(everywhere, visible())
        ToolbarConfig.forget(context, "com.chat")
        PerApp.onEntered(context, "com.chat")
        assertEquals(everywhere, visible())
        assertEquals(setOf("com.notes"), ToolbarConfig.apps(context))
    }

    @Test
    fun aShortToolbarHasTheOthersBehindOneButton() {
        assertEquals(listOf("emoji", "clipboard", "voice", "undo", "redo", "select_all", "copy", "more"), visible())
        val others = ToolbarConfig.moreTools(context).map { it.id }
        assertEquals((ToolbarConfig.ALL_TOOLS.map { it.id } - "more").toSet(), others.toSet())
        assertEquals("those in sight come last", visible() - "more", others.takeLast(7))
    }

    @Test
    fun whoChoseTheirToolsBeforeThatButtonLosesNone() {
        FakePreferences.edit().putString(ToolbarConfig.KEY, "undo:1,emoji:0,bold:0").apply()
        val now = visible()
        assertEquals("undo", now.first())
        assertEquals("more", now.last())
        assertTrue(now.containsAll(listOf("find_replace", "qr_code", "settings")))
        assertFalse("emoji" in now || "bold" in now || "resize" in now)
        ToolbarConfig.save(context, ToolbarConfig.items(context).onEach { if (it.tool.id != "undo") it.enabled = false })
        assertEquals(listOf("undo"), visible())
    }

    private fun tool(id: String) = ToolbarConfig.ALL_TOOLS.first { it.id == id }
    private fun held(id: String) = ToolbarConfig.heldTools(context)[id]?.id

    @Test
    fun aButtonHasAToolForWhenItIsHeld() {
        assertEquals("cut", held("copy"))
        assertEquals("it repeats", null, held("cursor_left"))
        ToolbarConfig.hold(context, tool("copy"), tool("bold"))
        ToolbarConfig.hold(context, tool("undo"), null)
        ToolbarConfig.hold(context, tool("cursor_left"), tool("line_start"))
        assertEquals(listOf("bold", null, "line_start", "undo"), listOf("copy", "undo", "cursor_left", "redo").map(::held))
        FakePreferences.edit().putBoolean(KeyboardSettings.TOOLBAR_HOLD.key, false).apply()
        assertTrue(ToolbarConfig.heldTools(context).isEmpty())
    }
}
