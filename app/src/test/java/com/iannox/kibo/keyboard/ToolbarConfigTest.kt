package com.iannox.kibo.keyboard

import com.iannox.kibo.FakeContext
import com.iannox.kibo.settings.PerApp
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
        assertTrue("find_replace" in everywhere)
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
}
