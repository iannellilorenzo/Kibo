package com.iannox.kibo.learning

import com.iannox.kibo.writing.GlidedWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipeTrustTest {
    private val readings = listOf("solo", "sono", "suono")

    private fun ordered(vararg swaps: Pair<String, String>) =
        SwipeTrust.meantFirst(readings) { word, meant -> word to meant in swaps }

    @Test
    fun theWordTheUserMeansTakesTheFirstPlace() {
        assertEquals(listOf("sono", "solo", "suono"), ordered("solo" to "sono"))
        assertEquals(listOf("suono", "solo", "sono"), ordered("solo" to "suono"))
    }

    @Test
    fun onlyTheFirstReadingIsEverReplaced() {
        assertEquals(readings, ordered())
        assertEquals(readings, ordered("sono" to "suono", "solo" to "sole"))
        assertEquals("swaps do not chain", "sono", ordered("solo" to "sono", "sono" to "solo").first())
        assertEquals(emptyList<String>(), SwipeTrust.meantFirst(emptyList()) { _, _ -> true })
    }

    @Test
    fun onlyAnotherWordTheSwipeFitsMayHaveBeenMeant() {
        val glide = GlidedWord.Glide("", "Solo", readings)
        assertTrue(glide.mayHaveMeant("Sono"))
        assertFalse("deleted and swiped again", glide.mayHaveMeant("solo"))
        assertFalse("the user changed their mind", glide.mayHaveMeant("treno"))
    }
}
