package com.iannox.kibo.ui

import com.iannox.kibo.KrustBridge
import com.iannox.kibo.ui.SearchQuery.Edit
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchQueryTest {

    private fun edit(query: StringBuilder, action: Int, payload: Int = 0) = SearchQuery.edit(query, action, payload)

    @Test
    fun caseAndAccentsDoNotCount() {
        assertEquals("perche e' cosi", SearchQuery.fold("Perch\u00E9 E' COS\u00CC"))
        assertEquals("nino", SearchQuery.fold("nin\u0303o"))
        assertEquals("\uD83D\uDE00", SearchQuery.fold("\uD83D\uDE00"))
    }

    @Test
    fun typedCharactersAppend() {
        val query = StringBuilder("ca")
        assertEquals(Edit.CHANGED, edit(query, KrustBridge.ACTION_COMMIT_CHAR, 't'.code))
        assertEquals("cat", query.toString())
    }

    @Test
    fun backspaceRemovesAWholeCodePoint() {
        val query = StringBuilder("a").appendCodePoint(0x1D54F)
        assertEquals(Edit.CHANGED, edit(query, KrustBridge.ACTION_BACKSPACE))
        assertEquals("a", query.toString())
    }

    @Test
    fun backspaceOnEmptyQueryIsIgnored() {
        assertEquals(Edit.IGNORED, edit(StringBuilder(), KrustBridge.ACTION_BACKSPACE))
    }

    @Test
    fun deleteWordClearsTheQuery() {
        val query = StringBuilder("party popper")
        assertEquals(Edit.CHANGED, edit(query, KrustBridge.ACTION_DELETE_WORD))
        assertEquals(Edit.IGNORED, edit(query, KrustBridge.ACTION_END_MARK))
        assertEquals("", query.toString())
    }

    @Test
    fun enterEndsTheSearchAndKeepsTheQuery() {
        val query = StringBuilder("heart")
        assertEquals(Edit.DONE, edit(query, KrustBridge.ACTION_ENTER))
        assertEquals("heart", query.toString())
    }

    @Test
    fun otherActionsLeaveTheQueryAlone() {
        val query = StringBuilder("sun")
        assertEquals(Edit.IGNORED, edit(query, -1))
        assertEquals("sun", query.toString())
    }
}
