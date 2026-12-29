package com.iannox.kibo.ui

import com.iannox.kibo.FakeContext
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentPagesTest {
    private val context = FakeContext(File("build/tmp/recent"))

    private fun open(vararg pages: String) = pages.forEach { ScreenSettings.addRecentPage(context, it) }

    @Test
    fun theLastOpenedComesFirstAndOnlyOnce() {
        assertEquals(emptyList<String>(), ScreenSettings.getRecentPages(context))
        open("a", "b", "a")
        assertEquals(listOf("a", "b"), ScreenSettings.getRecentPages(context))
    }

    @Test
    fun theOldestLeaves() {
        open("a", "b", "c", "d", "e")
        assertEquals(listOf("e", "d", "c", "b"), ScreenSettings.getRecentPages(context))
    }
}
