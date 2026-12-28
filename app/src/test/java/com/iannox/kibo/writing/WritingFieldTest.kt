package com.iannox.kibo.writing

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WritingFieldTest {

    private fun text(variation: Int = 0, options: Int = 0) =
        WritingField.of(InputType.TYPE_CLASS_TEXT or variation, options)

    @Test
    fun plainTextIsCorrectedLearnedFromAndCapitalized() {
        val field = text()
        assertTrue(field.autoCorrectAllowed)
        assertTrue(field.learningAllowed)
        assertEquals(InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, field.capsRequest)
    }

    @Test
    fun theCapsModeTheAppDeclaresIsKept() {
        assertEquals(InputType.TYPE_TEXT_FLAG_CAP_WORDS, text(InputType.TYPE_TEXT_FLAG_CAP_WORDS).capsRequest)
    }

    @Test
    fun passwordsAreNeitherCorrectedNorLearned() {
        val passwords = listOf(
            text(InputType.TYPE_TEXT_VARIATION_PASSWORD),
            text(InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD),
            text(InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD),
            WritingField.of(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD, 0)
        )
        for (field in passwords) {
            assertFalse(field.autoCorrectAllowed)
            assertFalse(field.learningAllowed)
            assertEquals(0, field.capsRequest)
            assertTrue(field.literal)
        }
    }

    @Test
    fun phoneNumbersAreWrittenAsTheKeysSay() {
        assertTrue(WritingField.of(InputType.TYPE_CLASS_PHONE, 0).literal)
        assertFalse(WritingField.of(InputType.TYPE_CLASS_NUMBER, 0).literal)
        assertFalse(text().literal)
    }

    @Test
    fun aFieldThatWantsNoSuggestionsIsNotCorrected() {
        val field = text(options = 0, variation = InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        assertFalse(field.autoCorrectAllowed)
        assertTrue(field.learningAllowed)
        assertFalse(field.literal)
    }

    @Test
    fun addressesAreLearnedFromButWrittenAsTyped() {
        for (variation in listOf(InputType.TYPE_TEXT_VARIATION_URI, InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)) {
            val field = text(variation)
            assertFalse(field.autoCorrectAllowed)
            assertTrue(field.learningAllowed)
            assertEquals(0, field.capsRequest)
        }
    }

    @Test
    fun anIncognitoFieldIsCorrectedButNotLearnedFrom() {
        val field = text(options = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertTrue(field.autoCorrectAllowed)
        assertFalse(field.learningAllowed)
    }

    @Test
    fun numbersAskForNoCapitals() {
        assertEquals(0, WritingField.of(InputType.TYPE_CLASS_NUMBER, 0).capsRequest)
    }

    @Test
    fun fieldsOfNumbersAndDatesAreToldFromText() {
        assertTrue(WritingField.of(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL, 0).isNumeric)
        assertTrue(WritingField.of(InputType.TYPE_CLASS_DATETIME, 0).isNumeric)
        assertFalse(text().isNumeric)
    }
}
