package com.iannox.kibo.qr

import android.graphics.Color
import com.iannox.kibo.ui.contrast
import com.iannox.kibo.ui.hexOf
import com.iannox.kibo.ui.readableOn
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QrStyleTest {
    @Test
    fun everyInkReadsOnEveryPaper() {
        val grays = (0..255).map { Color.BLACK or (it * 0x010101) }
        for (ink in QrStyle.inks(grays)) for (paper in QrStyle.papers(grays)) {
            assertTrue("${hexOf(ink)} on ${hexOf(paper)}", contrast(ink, paper) >= 3.5f && readableOn(paper) == Color.BLACK)
        }
    }

    @Test
    fun aColorOfTheUserIsThereOnlyIfItReads() {
        val yellow = 0xFFFFEB3B.toInt()
        val night = 0xFF101040.toInt()
        assertFalse(yellow in QrStyle.inks(listOf(yellow, night)))
        assertTrue(night in QrStyle.inks(listOf(yellow, night)))
        assertTrue(yellow in QrStyle.papers(listOf(yellow, night)))
        assertFalse(night in QrStyle.papers(listOf(yellow, night)))
    }
}
