package com.iannox.kibo.prefs

import com.iannox.kibo.FakeContext
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IncognitoAppsTest {
    private val context = FakeContext(File("."))

    @Test
    fun incognitoComesOnInTheAppsPickedAndGoesWithThem() {
        Incognito.setInApp(context, "bank", true)
        Incognito.setInApp(context, "chat", true)
        Incognito.setInApp(context, "chat", false)
        PerApp.onEntered(context, "chat")
        assertFalse(Incognito.isOn(context))
        PerApp.onEntered(context, "bank")
        assertEquals(Long.MAX_VALUE, Incognito.untilMs(context))
        val copiedAt = System.currentTimeMillis()
        PerApp.onEntered(context, "chat")
        assertFalse(Incognito.isOn(context))
        assertTrue(Incognito.untilMs(context) >= copiedAt)
    }

    @Test
    fun theToolSwitchesOffWhatCameOnByItselfAndLeavingTheAppLeavesTheUsersOwnOn() {
        Incognito.setInApp(context, "bank", true)
        PerApp.onEntered(context, "bank")
        Incognito.toggle(context)
        assertFalse(Incognito.isOn(context))
        Incognito.toggle(context)
        PerApp.onEntered(context, "bank")
        PerApp.onEntered(context, "chat")
        assertTrue(Incognito.isOn(context))
    }

    @Test
    fun aKeyboardStartedAgainEntersTheAppAnew() {
        PerApp.onEntered(context, "chat")
        PerApp.onKeyboardStarted()
        assertEquals(null, PerApp.front)
    }
}
