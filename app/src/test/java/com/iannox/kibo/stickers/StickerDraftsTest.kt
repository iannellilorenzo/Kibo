package com.iannox.kibo.stickers

import com.iannox.kibo.FakeContext
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StickerDraftsTest {
    @get:Rule
    val files = TemporaryFolder()

    private val context by lazy { FakeContext(files.root) }

    private fun leave(id: String, at: Long) = File(StickerDrafts.folder(context), id).run {
        mkdirs()
        File(this, "face$at.webp").createNewFile()
        setLastModified(at)
    }

    @Test
    fun theLastOneLeftComesFirstWithoutThoseHalfWritten() {
        assertEquals(emptyList<String>(), StickerDrafts.all(context))
        leave("1", at = 3_000_000)
        leave("2", at = 1_000_000)
        leave("3", at = 2_000_000)
        leave("4.unfinished", at = 4_000_000)
        assertEquals(listOf("1", "3", "2"), StickerDrafts.all(context))
        assertEquals("3/face2000000.webp", StickerDrafts.face(context, "3"))
        StickerDrafts.delete(context, "3")
        assertEquals(listOf("1", "2"), StickerDrafts.all(context))
    }

    @Test
    fun onlyWhatWasLeftHereIsRead() {
        leave("1", at = 1_000_000)
        File(files.root, "elsewhere").mkdirs()
        assertNull(StickerDrafts.read(context, "../elsewhere"))
        assertNull(StickerDrafts.read(context, "2"))
    }
}
