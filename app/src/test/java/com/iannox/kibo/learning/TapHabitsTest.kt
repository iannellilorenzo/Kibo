package com.iannox.kibo.learning

import com.iannox.kibo.FakeContext
import com.iannox.kibo.FakePreferences
import com.iannox.kibo.TapEngine
import com.iannox.kibo.learning.TapHabits.Grip
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class TapHabitsTest {
    private val context = FakeContext(File("unused"))
    private val engine = object : TapEngine {
        var habits = ""
        override fun safeTapHabits() = habits
        override fun safeSetTapHabits(habits: String) {
            this.habits = habits
        }
    }

    @Before
    fun setUp() {
        FakePreferences.edit().putBoolean("tap_habits_learned", true).apply()
        TapHabits.forget(context, engine)
        TapHabits.use(context, Grip.UPRIGHT, engine)
    }

    @Test
    fun eachGripHasItsOwnHabits() {
        engine.habits = "a:1:0.1:0"
        TapHabits.use(context, Grip.RIGHT_HAND, engine)
        assertEquals("", engine.habits)
        engine.habits = "a:2:0.3:0"
        TapHabits.use(context, Grip.UPRIGHT, engine)
        assertEquals("a:1:0.1:0", engine.habits)
        TapHabits.use(context, Grip.RIGHT_HAND, engine)
        assertEquals("a:2:0.3:0", engine.habits)
    }

    @Test
    fun theSameGripAgainKeepsWhatWasLearnedMeanwhile() {
        engine.habits = "a:1:0.1:0"
        TapHabits.use(context, Grip.UPRIGHT, engine)
        assertEquals("a:1:0.1:0", engine.habits)
    }

    @Test
    fun whatABackupBringsTakesThePlaceOfWhatIsInUse() {
        engine.habits = "a:1:0.1:0"
        TapHabits.save(context, engine)
        engine.habits = "a:2:0.1:0"
        FakePreferences.edit().putString("tap_habits", "UPRIGHT\tb:9:0:0\nUPSIDE_DOWN\tc:1:0:0").apply()
        TapHabits.save(context, engine)
        TapHabits.use(context, Grip.UPRIGHT, engine)
        assertEquals("b:9:0:0", engine.habits)
    }

    @Test
    fun turnedOffNothingIsLeft() {
        engine.habits = "a:1:0.1:0"
        TapHabits.save(context, engine)
        FakePreferences.edit().putBoolean("tap_habits_learned", false).apply()
        TapHabits.forget(context, engine)
        assertEquals("", engine.habits)
        engine.habits = "a:1:0.1:0"
        TapHabits.save(context, engine)
        assertEquals(null, FakePreferences.getString("tap_habits", null))
    }
}
