package com.iannox.kibo.keyboard

import android.view.HapticFeedbackConstants
import com.iannox.kibo.FakeContext
import com.iannox.kibo.FakePreferences
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.TouchEngine
import com.iannox.kibo.prefs.BoolSetting
import com.iannox.kibo.ui.FakeTimer
import java.io.File
import kotlin.math.hypot
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Fingers on a keyboard of 100 x 150 px keys: three rows of letters, then ?123, the comma, a space
 * four keys wide, the period and Enter. Time only passes when a test lets it.
 */
class KeyTouchesTest {

    private val clock = FakeTimer()
    private val engine = FakeEngine()
    private val popup = FakePopup()
    private val glide = FakeGlide()
    private val keyboard = FakeKeyboard()
    private val context = FakeContext(File("unused"))
    private val touches = KeyTouches(keyboard, popup, glide, clock, engine)

    /** As much of keyboard.rs as the touches depend on: a letter waits until its finger lifts or another lands. */
    private inner class FakeEngine : TouchEngine {
        var layout = KrustBridge.LAYOUT_LETTERS
        var shift = KrustBridge.SHIFT_OFF
        private var pending: Pair<Int, Int>? = null
        private var trackpad = -1
        private var marker = -1
        private var lastX = 0f
        val fingers = HashSet<Int>()

        private fun command(action: Int = 0, payload: Int = 0, flags: Long = 0L, key: Int = 0xFF) =
            (key.toLong() shl 48) or flags or (action.toLong() shl 32) or (payload.toLong() and 0xFFFFFFFFL)

        private fun typed(code: Int): Pair<Int, Long> {
            if (shift == KrustBridge.SHIFT_OFF || layout != KrustBridge.LAYOUT_LETTERS) return code to 0L
            if (shift == KrustBridge.SHIFT_ONCE) shift = KrustBridge.SHIFT_OFF
            return code.toChar().uppercaseChar().code to REFRESH_SHIFT
        }

        override fun onPointerDown(pointerId: Int, x: Float, y: Float, eventTimeMs: Long): Long {
            fingers += pointerId
            val key = keyboard.keyAt(x, y)
            val code = keyboard.codeOf(key)
            var payload = 0
            var flags = 0L
            pending?.let { (_, waiting) ->
                val (char, refresh) = typed(waiting)
                payload = char
                flags = FLUSH or refresh
            }
            pending = if (code > 0) pointerId to code else null
            trackpad = if (code == ' '.code) pointerId else -1
            if (code == KrustBridge.KEY_BACKSPACE) marker = pointerId
            lastX = x
            var action = 0
            when (code) {
                KrustBridge.KEY_SHIFT -> {
                    shift = KrustBridge.SHIFT_ONCE
                    flags = flags or REFRESH_SHIFT
                }
                KrustBridge.KEY_BACKSPACE -> action = KrustBridge.ACTION_BACKSPACE
                KrustBridge.KEY_ENTER -> action = KrustBridge.ACTION_ENTER
                KrustBridge.KEY_TO_SYMBOLS -> {
                    layout = KrustBridge.LAYOUT_SYMBOLS
                    flags = flags or REFRESH_UI
                }
            }
            return command(action, payload, flags, key and 0xFF)
        }

        override fun onPointerMove(pointerId: Int, x: Float, y: Float): Long {
            if (pointerId != trackpad && pointerId != marker) return command()
            val steps = ((x - lastX) / 30).toInt()
            if (steps == 0) return command()
            lastX = x
            if (pointerId == marker) return command(KrustBridge.ACTION_MARK_WORDS, -steps, CANCEL_LONG_PRESS)
            pending = null
            return command(KrustBridge.ACTION_MOVE_CURSOR, steps, CANCEL_LONG_PRESS)
        }

        override fun onLongPressActivated(pointerId: Int) {
            if (pending?.first == pointerId) pending = null
        }

        override fun onPointerUp(pointerId: Int): Long {
            fingers -= pointerId
            if (pointerId == trackpad) trackpad = -1
            if (pointerId == marker) marker = -1
            val code = pending?.takeIf { it.first == pointerId }?.second ?: return command()
            pending = null
            val (char, refresh) = typed(code)
            return command(KrustBridge.ACTION_COMMIT_CHAR, char, refresh)
        }

        override fun onPointerCancel() {
            fingers.clear()
            trackpad = -1
            marker = -1
            pending = null
        }

        /** Written as it is, but it uses up Shift like any other. */
        override fun onDirectChar(codepoint: Int): Long {
            val (_, refresh) = typed(codepoint)
            if (layout == KrustBridge.LAYOUT_SYMBOLS && codepoint == '\''.code) {
                layout = KrustBridge.LAYOUT_LETTERS
                return command(KrustBridge.ACTION_COMMIT_CHAR, codepoint, REFRESH_UI)
            }
            return command(KrustBridge.ACTION_COMMIT_CHAR, codepoint, refresh)
        }
        override fun onSlidChar(codepoint: Int): Long {
            layout = KrustBridge.LAYOUT_LETTERS
            return command(KrustBridge.ACTION_COMMIT_CHAR, codepoint, REFRESH_UI)
        }
        override fun getLayoutMode() = layout
        override fun getShiftState() = shift
    }

    private inner class FakePopup : AltKeys {
        var texts = emptyList<String>()
        private var picked = 0
        override var pointerId = -1
        override val isShowing get() = pointerId != -1

        fun show(finger: Int, choices: List<String>) {
            pointerId = finger
            texts = choices
            picked = 0
        }

        /** One choice every 50 px of the keyboard's width. */
        override fun select(x: Float, y: Float): Boolean {
            val before = picked
            picked = (x / 50).toInt().coerceIn(texts.indices)
            return picked != before
        }

        override fun takeSelection() = texts.getOrNull(picked).also { dismiss() }

        override fun dismiss() {
            pointerId = -1
            texts = emptyList()
        }
    }

    private class FakeGlide : GlideGesture {
        override var pointerId = -1
        override var isActive = false
        override var initialCharCommitted = false
        val points = ArrayList<Pair<Float, Float>>()
        private var word = ""
        private var shift = 0

        override fun arm(pointerId: Int, x: Float, y: Float, time: Long, initialCharCommitted: Boolean, startShift: Int) {
            cancel()
            this.pointerId = pointerId
            this.initialCharCommitted = initialCharCommitted
            shift = startShift
            points += x to y
        }

        override fun passedSlop(x: Float, y: Float, slopPx: Float) =
            !isActive && hypot(x - points[0].first, y - points[0].second) > slopPx

        override fun start(prevWord: String) {
            word = prevWord
            isActive = true
        }

        override fun addSamples(finger: FingerMove) {
            for (h in 0 until finger.historySize) points += finger.historicalX(h) to finger.historicalY(h)
            points += finger.x to finger.y
        }

        override fun finish(): GlideTracker.Stroke? {
            val stroke = if (isActive) {
                val xs = FloatArray(points.size) { points[it].first }
                val ys = FloatArray(points.size) { points[it].second }
                GlideTracker.Stroke(xs, ys, word, initialCharCommitted, shift)
            } else {
                null
            }
            cancel()
            return stroke
        }

        override fun cancel() {
            pointerId = -1
            isActive = false
            points.clear()
        }
    }

    private inner class FakeKeyboard : TouchedKeyboard {
        val text = StringBuilder()
        /** What happened besides typing, in order. */
        val events = ArrayList<String>()
        var shiftPresses = 0
        val pressed = HashSet<Int>()
        val glidedKeys = LinkedHashSet<Int>()
        val clicks = ArrayList<Int>()
        val haptics = ArrayList<Int>()
        var preview: String? = null
        var stroke: GlideTracker.Stroke? = null
        var timesAllLifted = 0
        var onDelete = {}
        var textSelected = false

        private val letters = listOf("qwertyuiop", "asdfghjkl;").flatMap { row -> row.map { it.code } } +
            KrustBridge.KEY_SHIFT + "zxcvbnm'".map { it.code } + KrustBridge.KEY_BACKSPACE
        private val bottom = listOf(KrustBridge.KEY_TO_SYMBOLS, ','.code, ' '.code, ' '.code, ' '.code, ' '.code, '.'.code, KrustBridge.KEY_ENTER)

        private fun codes(): List<Int> = when {
            numpadOpen -> List(30) { '7'.code } + KeySpec.KEY_EXIT_NUMPAD_OVERRIDE + ' '.code
            engine.layout == KrustBridge.LAYOUT_SYMBOLS -> List(30) { '#'.code } + ','.code + KrustBridge.KEY_TO_LETTERS + KeySpec.KEY_EMOJI
            else -> letters + bottom
        }

        override val width = 1000
        override val height = 600
        override var numpadOpen = false
        override var searching = false
        override val previewShowing get() = preview != null
        override var inAddress = false

        override fun px(dp: Int) = dp.toFloat()
        override fun keyAt(x: Float, y: Float) = (y / 150).toInt() * 10 + (x / 100).toInt()
        override fun codeOf(key: Int) = codes().getOrElse(key) { 0 }
        override fun keyWidth(key: Int) = 100
        override fun keyHeight(key: Int) = 150
        override fun keyCenterX(key: Int) = key % 10 * 100 + 50f
        override fun keyCenterY(key: Int) = key / 10 * 150 + 75f

        override fun alternatesOf(code: Int) = when (code) {
            'e'.code -> listOf("è", "é")
            ','.code -> listOf(if (engine.layout == KrustBridge.LAYOUT_SYMBOLS) "'" else KeyTouches.EMOJI_OPENER)
            '.'.code -> listOf(".com")
            else -> emptyList()
        }
        override fun cornerCharOf(key: Int): Char? = if (codeOf(key) == 'a'.code) 'à' else null

        override fun showPressed(key: Int, x: Float, y: Float) { pressed += key }
        override fun showReleased(key: Int) { pressed -= key }
        override fun glidedOver(x: Float, y: Float) { glidedKeys += keyAt(x, y) }
        override fun showPreview(key: Int, text: String?) { preview = text ?: codeOf(key).toChar().toString() }
        override fun hidePreview() { preview = null }
        override fun showAlternates(pointerId: Int, texts: List<String>, key: Int) = popup.show(pointerId, texts)
        override fun haptic(constant: Int) { haptics += constant }
        override fun click(code: Int) { clicks += code }

        override fun perform(action: Int, payload: Int): Boolean {
            when (action) {
                KrustBridge.ACTION_COMMIT_CHAR -> text.appendCodePoint(payload)
                KrustBridge.ACTION_BACKSPACE -> {
                    if (text.isEmpty()) return false
                    text.deleteCharAt(text.length - 1)
                    onDelete()
                }
                KrustBridge.ACTION_DELETE_WORD -> events += "word deleted"
                KrustBridge.ACTION_MARK_WORDS -> events += "marked $payload"
                KrustBridge.ACTION_END_MARK -> events += if (payload == 0) "left" else "gone"
                KrustBridge.ACTION_ENTER -> text.append('\n')
                KrustBridge.ACTION_MOVE_CURSOR -> events += "cursor $payload"
            }
            return true
        }
        override fun commitText(text: String) { this.text.append(text) }
        override fun edit(command: EditorCommand) = events.add("$command")
        override fun showTrackpad(on: Boolean) { events += "trackpad ${if (on) "on" else "off"}" }
        override fun changeSelectionCase(): Boolean {
            if (textSelected) events += "case"
            return textSelected
        }

        override fun shiftPressed() { shiftPresses++ }

        // As the view does: whatever was held belongs to keys that are gone.
        override fun render() {
            events += "render"
            touches.cancel()
        }
        override fun renderSoon() { events += "render soon" }
        override fun updateShift() { events += "shift" }
        override fun openNumpad() {
            numpadOpen = true
            render()
        }
        override fun toggleEmoji() { events += "emoji" }
        override fun runGesture(tool: ToolAction, held: Boolean) { events += "$tool ${if (held) "held" else "swiped"}" }
        override fun wordBeforeGlide(initialCharCommitted: Boolean) = "before"
        override fun glided(stroke: GlideTracker.Stroke) { this.stroke = stroke }
        override fun allLifted() { timesAllLifted++ }
    }

    private class Move(
        override val pointerId: Int,
        private val samples: List<Pair<Float, Float>>,
        override val time: Long
    ) : FingerMove {
        override val x get() = samples.last().first
        override val y get() = samples.last().second
        override val historySize get() = samples.size - 1
        override fun historicalX(index: Int) = samples[index].first
        override fun historicalY(index: Int) = samples[index].second
        override fun historicalTime(index: Int) = time
    }

    @Before
    fun setUp() = touches.reloadPreferences(context)

    private fun set(setting: BoolSetting, on: Boolean) {
        // Not through the setting: some tell the engine at once.
        FakePreferences.edit().putBoolean(setting.key, on).apply()
        touches.reloadPreferences(context)
    }

    // The middle of a key, by what it types on the letters' page.
    private fun at(code: Int): Pair<Float, Float> {
        val key = (0 until 40).first { keyboard.codeOf(it) == code }
        return keyboard.keyCenterX(key) to keyboard.keyCenterY(key)
    }

    private fun at(char: Char) = at(char.code)

    private fun down(where: Pair<Float, Float>, finger: Int = 0) = touches.down(finger, where.first, where.second, clock.now)
    private fun move(vararg samples: Pair<Float, Float>, finger: Int = 0) = touches.move(Move(finger, samples.toList(), clock.now))
    private fun up(where: Pair<Float, Float>, finger: Int = 0) = touches.up(finger, where.first, where.second, clock.now)

    private fun tap(where: Pair<Float, Float>) {
        down(where)
        clock.pass(50)
        up(where)
    }

    private fun type(word: String) = word.forEach { tap(at(it)) }

    private infix fun Pair<Float, Float>.by(offset: Pair<Float, Float>) = first + offset.first to second + offset.second

    private fun typed() = keyboard.text.toString()

    private fun assertNothingHeld() {
        assertFalse(touches.anyFingerDown)
        assertEquals(emptySet<Int>(), keyboard.pressed)
        assertEquals(emptySet<Int>(), engine.fingers)
        val before = typed() to keyboard.events.toList()
        clock.pass(5_000)
        assertEquals("nothing left running", before, typed() to keyboard.events.toList())
    }

    @Test
    fun aTapTypesItsLetterWhenTheFingerLifts() {
        down(at('c'))
        assertEquals("", typed())
        assertEquals("c", keyboard.preview)
        assertEquals(1, keyboard.pressed.size)
        up(at('c'))
        assertEquals("c", typed())
        assertEquals(null, keyboard.preview)
        assertEquals(listOf('c'.code), keyboard.clicks)
        assertEquals(listOf(HapticFeedbackConstants.KEYBOARD_TAP), keyboard.haptics)
        assertNothingHeld()
    }

    @Test
    fun overlappingThumbsTypeInTheOrderTheyLanded() {
        down(at('c'), 0)
        down(at('i'), 1)
        up(at('c'), 0)
        down(at('a'), 0)
        up(at('i'), 1)
        down(at(' '), 1)
        up(at('a'), 0)
        up(at(' '), 1)
        assertEquals("cia ", typed())
        assertNothingHeld()
    }

    @Test
    fun aToolTouchedOverAHeldLetterFindsItWritten() {
        val corner = at('c') by (0f to 70f)
        down(corner)
        touches.barTouched()
        touches.finishKeys()
        assertEquals("the key's own letter, not the one a swipe up gives", "c", typed())
        assertNothingHeld()
        move(at('p'))
        up(at('p'))
        assertEquals("the finger has nothing left to write", "c", typed())
        assertNothingHeld()
    }

    @Test
    fun aLetterPressedAfterTheToolComesAfterIt() {
        down(at('c'), 0)
        touches.barTouched()
        up(at('c'), 0)
        down(at('a'), 0)
        touches.finishKeys()
        assertEquals("c", typed())
        up(at('a'), 0)
        assertEquals("ca", typed())
        assertNothingHeld()
    }

    @Test
    fun aSpaceHeldAsAWordIsPickedComesAfterTheWord() {
        for (liftsFirst in listOf(true, false)) {
            keyboard.text.clear()
            down(at(' '), 0)
            touches.barTouched()
            touches.wordTouched = true
            if (liftsFirst) up(at(' '), 0)
            touches.finishKeys()
            keyboard.text.append("word")
            touches.barReleased()
            if (!liftsFirst) up(at(' '), 0)
            assertEquals("word ", typed())
            assertNothingHeld()
        }
    }

    @Test
    fun aSpaceHeldAsAToolIsTouchedComesBeforeIt() {
        down(at(' '))
        touches.barTouched()
        touches.finishKeys()
        assertEquals(" ", typed())
        touches.barReleased()
        assertEquals(" ", typed())
        assertNothingHeld()
    }

    @Test
    fun aHeldKeyThatBringsAnotherPageDoesSoBeforeTheNextFinger() {
        down(at(KrustBridge.KEY_TO_SYMBOLS))
        touches.finishPage()
        assertEquals(KrustBridge.LAYOUT_SYMBOLS, engine.layout)
        assertNothingHeld()
    }

    @Test
    fun aHeldLetterThatKeepsThePageWaitsForItsFinger() {
        down(at('c'))
        touches.finishPage()
        assertEquals("", typed())
        up(at('c'))
        assertEquals("c", typed())
        assertNothingHeld()
    }

    @Test
    fun keysAboutToGoWriteWhatIsHeld() {
        down(at('c'))
        touches.finishLetters()
        assertEquals("c", typed())
        assertNothingHeld()
    }

    @Test
    fun aToolTouchedDuringAGlideLeavesItGoing() {
        down(at('c'))
        move(at('i'))
        touches.barTouched()
        touches.finishKeys()
        assertEquals(null, keyboard.stroke)
        up(at('i'))
        assertTrue(keyboard.stroke != null)
        assertNothingHeld()
    }

    @Test
    fun shiftIsRedrawnOnceUsed() {
        tap(at(KrustBridge.KEY_SHIFT))
        type("ab")
        assertEquals("Ab", typed())
        assertEquals(listOf("shift", "shift"), keyboard.events)
    }

    @Test
    fun withTextSelectedShiftChangesItsCaseInstead() {
        keyboard.textSelected = true
        tap(at(KrustBridge.KEY_SHIFT))
        assertEquals(listOf("case"), keyboard.events)
        assertEquals(KrustBridge.SHIFT_OFF, engine.shift)
        assertEquals(listOf(KrustBridge.KEY_SHIFT), keyboard.clicks)
        type("a")
        assertEquals("a", typed())
        assertNothingHeld()
    }

    @Test
    fun shiftIsToldOncePressedAndNotWhenALetterUsesItUp() {
        tap(at(KrustBridge.KEY_SHIFT))
        assertEquals(1, keyboard.shiftPresses)
        type("ab")
        assertEquals(1, keyboard.shiftPresses)
        keyboard.textSelected = true
        tap(at(KrustBridge.KEY_SHIFT))
        assertEquals("the selection took it", 1, keyboard.shiftPresses)
    }

    @Test
    fun shiftPressedOverALetterIsForTheNextOne() {
        keyboard.textSelected = true
        down(at('a'), 0)
        down(at(KrustBridge.KEY_SHIFT), 1)
        up(at('a'), 0)
        up(at(KrustBridge.KEY_SHIFT), 1)
        assertEquals(KrustBridge.SHIFT_ONCE, engine.shift)
        assertFalse("case" in keyboard.events)
        assertNothingHeld()
    }

    @Test
    fun aLongPressWritesTheAlternateTheFingerSlidesTo() {
        down(at('e'))
        clock.pass(FeedbackSettings.LONG_PRESS_DELAY_MS.default.toLong())
        assertEquals(listOf("è", "é"), popup.texts)
        assertEquals(null, keyboard.preview)
        move(60f to 75f)
        move(70f to 75f)
        assertEquals(
            "one tick for the one change",
            listOf(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.LONG_PRESS, HapticFeedbackConstants.CLOCK_TICK),
            keyboard.haptics
        )
        up(70f to 75f)
        assertEquals("é", typed())
        assertNothingHeld()
    }

    @Test
    fun aLongPressWithNothingToOfferStillTypesTheLetter() {
        down(at('q'))
        clock.pass(2_000)
        assertFalse(popup.isShowing)
        up(at('q'))
        assertEquals("q", typed())
    }

    @Test
    fun rollingOntoTheNextKeyWritesTheAlternateFirst() {
        down(at('e'), 0)
        clock.pass(1_000)
        down(at('r'), 1)
        assertEquals("è", typed())
        up(at('e'), 0)
        up(at('r'), 1)
        assertEquals("èr", typed())
        assertNothingHeld()
    }

    @Test
    fun alternatesMayBeWholeTextsOrOpenTheEmoji() {
        for (key in listOf('.', ',')) {
            down(at(key))
            clock.pass(1_000)
            up(at(key))
        }
        assertEquals(".com", typed())
        assertEquals(listOf("emoji"), keyboard.events)
    }

    @Test
    fun anAlternateThatChangesPageIsNotATapOnTheNewOne() {
        val symbols = at(KrustBridge.KEY_TO_SYMBOLS)
        engine.layout = KrustBridge.LAYOUT_SYMBOLS
        assertEquals("the comma is where ?123 will be", symbols, at(','))
        down(symbols)
        clock.pass(1_000)
        up(symbols)
        assertEquals("'", typed())
        assertEquals(KrustBridge.LAYOUT_LETTERS, engine.layout)
        assertNothingHeld()
    }

    @Test
    fun theSymbolsKeyOpensThemWhenTheFingerLifts() {
        down(at(KrustBridge.KEY_TO_SYMBOLS))
        assertEquals(KrustBridge.LAYOUT_LETTERS, engine.layout)
        up(50f to 525f)
        assertEquals(KrustBridge.LAYOUT_SYMBOLS, engine.layout)
        assertEquals(listOf("render"), keyboard.events)
        assertNothingHeld()
    }

    @Test
    fun theSymbolsKeyHeldOpensTheNumpadInstead() {
        down(at(KrustBridge.KEY_TO_SYMBOLS))
        clock.pass(FeedbackSettings.NUMPAD_LONG_PRESS_MS.default.toLong())
        assertTrue(keyboard.numpadOpen)
        up(50f to 525f)
        assertEquals("lifting changes nothing more", KrustBridge.LAYOUT_LETTERS, engine.layout)
        assertNothingHeld()

        tap(at(KeySpec.KEY_EXIT_NUMPAD_OVERRIDE))
        assertFalse(keyboard.numpadOpen)
        assertEquals(listOf("render", "render soon"), keyboard.events)
    }

    @Test
    fun aSpaceOnTheNumpadGoesBackToTheLettersIfTheUserLikes() {
        keyboard.numpadOpen = true
        tap(at('7'))
        tap(at(' '))
        assertEquals("7 ", typed())
        assertFalse(keyboard.numpadOpen)
        assertEquals(listOf("render soon"), keyboard.events)

        KeyboardSettings.NUMPAD_SPACE.set(context, KeyboardSettings.NUMPAD_SPACE_STAYS)
        touches.reloadPreferences(context)
        keyboard.numpadOpen = true
        tap(at(' '))
        assertTrue(keyboard.numpadOpen)
        assertEquals("7  ", typed())
    }

    @Test
    fun strayingOffTheSymbolsKeyGivesUpTheNumpadOnly() {
        val key = at(KrustBridge.KEY_TO_SYMBOLS)
        down(key)
        move(key by (0f to -40f))
        move(key by (0f to -60f))
        clock.pass(2_000)
        assertFalse(keyboard.numpadOpen)
        up(key by (0f to -60f))
        assertEquals(KrustBridge.LAYOUT_SYMBOLS, engine.layout)
    }

    @Test
    fun theEmojiKeyOpensThePanel() {
        engine.layout = KrustBridge.LAYOUT_SYMBOLS
        tap(at(KeySpec.KEY_EMOJI))
        assertEquals(listOf("emoji"), keyboard.events)
        assertEquals("", typed())
    }

    @Test
    fun aHeldSpaceDoesItsOwnThingAndTypesNothing() {
        assign(KeyGesture.HOLD_SPACE, KeyboardTool.CHANGE_KEYBOARD)
        down(at(' '))
        clock.pass(420)
        assertEquals(listOf("CHANGE_KEYBOARD held"), keyboard.events)
        up(at(' '))
        assertEquals("", typed())
        assertNothingHeld()
    }

    private fun assign(gesture: KeyGesture, tool: ToolAction?) {
        KeyGestures.assign(context, gesture, KeyGestures.TOOLS.find { it.action == tool })
        touches.reloadPreferences(context)
    }

    private fun swipeUp(from: Pair<Float, Float>) {
        down(from)
        clock.pass(60)
        move(from by (3f to -60f))
        up(from by (3f to -110f))
    }

    @Test
    fun wordsMarkedFromBackspaceGoWhenItsFingerLiftsOrAnotherLands() {
        val backspace = at(KrustBridge.KEY_BACKSPACE)
        down(backspace)
        move(backspace by (-60f to 0f))
        move(backspace by (-30f to 0f))
        clock.pass(1_000)
        up(backspace by (-30f to 0f))
        assertEquals(listOf("marked 2", "marked -1", "gone"), keyboard.events)
        assertNothingHeld()

        keyboard.events.clear()
        down(backspace)
        move(backspace by (-60f to 0f))
        down(at('a'), 1)
        up(at('a'), 1)
        up(backspace)
        assertEquals(listOf("marked 2", "gone"), keyboard.events)
        assertEquals("a", typed().takeLast(1))

        keyboard.events.clear()
        down(backspace)
        move(backspace by (-60f to 0f))
        touches.cancel()
        assertEquals(listOf("marked 2", "left"), keyboard.events)
        assertNothingHeld()
    }

    @Test
    fun aFingerSlidFromSymbolsWritesOneAndTheLettersComeBack() {
        val (first, second) = at('a') to at('s')
        down(at(KrustBridge.KEY_TO_SYMBOLS))
        move(first)
        assertEquals(KrustBridge.LAYOUT_SYMBOLS, engine.layout)
        assertTrue(touches.anyFingerDown)
        move(second)
        assertEquals("#", keyboard.preview)
        assertEquals(1, keyboard.pressed.size)
        up(second)
        assertEquals("#", typed())
        assertEquals(KrustBridge.LAYOUT_LETTERS, engine.layout)
        assertNothingHeld()
        type("a")
        assertEquals("#a", typed())
    }

    @Test
    fun aFingerSlidToNoCharacterStaysOnTheSymbols() {
        val symbols = at(KrustBridge.KEY_TO_SYMBOLS)
        val letter = at('a')
        for (end in listOf(symbols by (100f to 0f), symbols by (200f to 0f), symbols by (0f to -2_000f))) {
            engine.layout = KrustBridge.LAYOUT_LETTERS
            down(symbols)
            move(letter)
            move(end)
            up(end)
            assertEquals(KrustBridge.LAYOUT_SYMBOLS, engine.layout)
            assertNothingHeld()
        }
        assertEquals("", typed())
    }

    @Test
    fun aFingerSlidOnTheNumpadWritesADigit() {
        val symbols = at(KrustBridge.KEY_TO_SYMBOLS)
        down(symbols)
        clock.pass(400)
        assertTrue(keyboard.numpadOpen)
        val digit = at('7')
        move(symbols by (5f to -5f))
        move(digit)
        up(digit)
        assertEquals("7", typed())
        assertFalse(keyboard.numpadOpen)
        assertNothingHeld()
        down(symbols)
        clock.pass(400)
        up(symbols by (5f to 5f))
        assertEquals("only held", "7", typed())
        assertTrue(keyboard.numpadOpen)
        assertNothingHeld()
    }

    @Test
    fun anotherFingerWritesTheSymbolSlidToFirst() {
        val (symbol, letter) = at('s') to at('c')
        down(at(KrustBridge.KEY_TO_SYMBOLS))
        move(at('a'))
        move(symbol)
        touches.finishPage()
        down(letter, 1)
        up(symbol)
        up(letter, 1)
        assertEquals("#c", typed())
        assertNothingHeld()
    }

    @Test
    fun aFingerSlidFromShiftWritesACapital() {
        for (shift in listOf(KrustBridge.SHIFT_OFF, KrustBridge.SHIFT_ONCE)) {
            keyboard.text.clear()
            engine.shift = shift
            down(at(KrustBridge.KEY_SHIFT))
            if (shift == KrustBridge.SHIFT_ONCE) engine.shift = KrustBridge.SHIFT_OFF
            move(at('a'))
            assertEquals("the keys show it", KrustBridge.SHIFT_ONCE, engine.shift)
            move(at('s'))
            up(at('s'))
            type("i")
            assertEquals("Si", typed())
            assertTaps("si", "si".map { at(it) })
            assertNothingHeld()
            touches.letterTaps.clear()
        }
    }

    @Test
    fun aHandThatHoldsShiftSlidesNowhere() {
        down(at(KrustBridge.KEY_SHIFT), 0)
        down(at('a'), 1)
        up(at('a'), 1)
        move(at('s'), finger = 0)
        up(at('s'), 0)
        assertEquals("A", typed())
        assertNothingHeld()
    }

    @Test
    fun slidingCanBeTurnedOff() {
        set(FeedbackSettings.SLIDE_SYMBOLS, false)
        set(FeedbackSettings.SLIDE_SHIFT, false)
        down(at(KrustBridge.KEY_SHIFT))
        move(at('a'))
        up(at('a'))
        val symbols = at(KrustBridge.KEY_TO_SYMBOLS)
        val letter = at('a')
        down(symbols)
        move(letter)
        up(letter)
        assertEquals("", typed())
        assertEquals(KrustBridge.LAYOUT_SYMBOLS, engine.layout)
    }

    @Test
    fun aSwipeUpOnSymbolsIsStillAToolWhileAFingerGoingAsideSlides() {
        assign(KeyGesture.SWIPE_SYMBOLS, KeyboardTool.EMOJI)
        val symbols = at(KrustBridge.KEY_TO_SYMBOLS)
        swipeUp(symbols)
        assertEquals(listOf("EMOJI swiped"), keyboard.events)
        val letter = at('d')
        down(symbols)
        clock.pass(60)
        move(letter)
        up(letter)
        assertEquals("#", typed())
        assertNothingHeld()
    }

    @Test
    fun aSwipeUpRunsTheToolGivenToItsKey() {
        assign(KeyGesture.SWIPE_SPACE, KeyboardTool.EMOJI)
        assign(KeyGesture.SWIPE_ENTER, KeyboardTool.CLIPBOARD)
        assign(KeyGesture.SWIPE_SYMBOLS, KeyboardTool.SETTINGS)
        for ((key, tool) in listOf(' '.code to "EMOJI", KrustBridge.KEY_ENTER to "CLIPBOARD", KrustBridge.KEY_TO_SYMBOLS to "SETTINGS")) {
            keyboard.events.clear()
            swipeUp(at(key))
            assertEquals(listOf("$tool swiped"), keyboard.events)
            assertEquals("", typed())
            assertEquals(KrustBridge.LAYOUT_LETTERS, engine.layout)
            assertNothingHeld()
        }
    }

    @Test
    fun aSlowSwipeUpOnSymbolsDoesNotOpenTheNumpad() {
        assign(KeyGesture.SWIPE_SYMBOLS, KeyboardTool.EMOJI)
        val key = at(KrustBridge.KEY_TO_SYMBOLS)
        down(key)
        clock.pass(200)
        move(key by (0f to -40f))
        clock.pass(130)
        up(key by (0f to -110f))
        assertEquals(listOf("EMOJI swiped"), keyboard.events)
        assertFalse(keyboard.numpadOpen)
        assertNothingHeld()
    }

    @Test
    fun keysWithAGestureStillDoTheirOwnWorkWhenTapped() {
        assign(KeyGesture.HOLD_ENTER, KeyboardTool.EMOJI)
        assign(KeyGesture.SWIPE_ENTER, KeyboardTool.CLIPBOARD)
        assign(KeyGesture.SWIPE_SPACE, KeyboardTool.CLIPBOARD)
        tap(at('a'))
        tap(at(' '))
        tap(at(KrustBridge.KEY_ENTER))
        assertEquals("a \n", typed())
        assertEquals(emptyList<String>(), keyboard.events)
        down(at(KrustBridge.KEY_ENTER))
        clock.pass(420)
        up(at(KrustBridge.KEY_ENTER))
        assertEquals(listOf("EMOJI held"), keyboard.events)
        assertEquals("a \n", typed())
        assertNothingHeld()
    }

    @Test
    fun aHeldEnterAsksForANewLineUnlessToldOtherwise() {
        val enter = at(KrustBridge.KEY_ENTER)
        down(enter)
        clock.pass(420)
        up(enter)
        assertEquals(listOf("NEW_LINE held"), keyboard.events)
        assertEquals("", typed())
        assertNothingHeld()
    }

    @Test
    fun enterWaitsForItsReleaseOnlyWithAGesture() {
        assign(KeyGesture.HOLD_ENTER, null)
        down(at(KrustBridge.KEY_ENTER))
        assertEquals("\n", typed())
        up(at(KrustBridge.KEY_ENTER))
        assign(KeyGesture.HOLD_ENTER, KeyboardTool.EMOJI)
        down(at(KrustBridge.KEY_ENTER))
        assertEquals("\n", typed())
        touches.finishPage()
        down(at('a'), 1)
        assertEquals("another key ends it, in the order pressed", "\n\n", typed())
        up(at(KrustBridge.KEY_ENTER))
        up(at('a'), 1)
        assertEquals("\n\na", typed())
        assertNothingHeld()
    }

    @Test
    fun aGestureLeftWithNothingDoesNothing() {
        assign(KeyGesture.HOLD_SPACE, null)
        down(at(' '))
        clock.pass(2_000)
        up(at(' '))
        assertEquals(" ", typed())
        assertEquals(emptyList<String>(), keyboard.events)
    }

    @Test
    fun aToolGivenToTheCommaOrThePeriodTakesThePlaceOfItsSigns() {
        assign(KeyGesture.HOLD_COMMA, KeyboardTool.EMOJI)
        assign(KeyGesture.HOLD_PERIOD, EditorTool.UNDO)
        for ((sign, event) in listOf(',' to "EMOJI held", '.' to "UNDO held")) {
            keyboard.events.clear()
            down(at(sign))
            clock.pass(1_000)
            up(at(sign))
            assertEquals(listOf(event), keyboard.events)
            assertEquals("", typed())
            assertNothingHeld()
        }
        tap(at(','))
        assertEquals("tapped, it is still a comma", ",", typed())
    }

    @Test
    fun aHeldPeriodStillEndsAnAddress() {
        assign(KeyGesture.HOLD_PERIOD, EditorTool.UNDO)
        keyboard.inAddress = true
        down(at('.'))
        clock.pass(1_000)
        up(at('.'))
        assertEquals(".com", typed())
        assertNothingHeld()
    }

    @Test
    fun aHeldPeriodAmongOtherFingersIsStillTyping() {
        assign(KeyGesture.HOLD_PERIOD, EditorTool.UNDO)
        down(at('a'))
        down(at('.'), 1)
        clock.pass(1_000)
        up(at('a'))
        up(at('.'), 1)
        assertEquals("a.", typed())
        assertEquals(emptyList<String>(), keyboard.events)
    }

    @Test
    fun aHeldSpaceMakesATrackpadOfAllTheKeys() {
        val space = at(' ')
        down(space)
        clock.pass(1_000)
        move(space)
        move(space by (-20f to 0f))
        move(space by (-20f to -50f))
        assertEquals(listOf("trackpad on", "cursor -2", "LINE_UP", "LINE_UP"), keyboard.events)
        keyboard.events.clear()
        down(at('a'), 1)
        up(at('a'), 1)
        move(space by (-10f to -50f))
        up(space)
        assertEquals(listOf("TOGGLE_SELECT", "cursor 1", "trackpad off", "$StopSelecting"), keyboard.events)
        assertEquals("", typed())
        assertNothingHeld()
        tap(at('a'))
        assertEquals("a", typed())
    }

    @Test
    fun aFingerAlongALineStaysOnIt() {
        val space = at(' ')
        down(space)
        clock.pass(1_000)
        for (x in 0..300 step 5) move(space by (x.toFloat() to x * 0.4f))
        assertTrue(keyboard.events.none { "LINE" in it })
        assertEquals(33, keyboard.events.count { it == "cursor 1" })
        up(space)
    }

    @Test
    fun aSearchHasNoTrackpad() {
        keyboard.searching = true
        down(at(' '))
        clock.pass(1_000)
        up(at(' '))
        assertEquals(emptyList<String>(), keyboard.events)
        assertEquals(" ", typed())
    }

    @Test
    fun aSpaceThatMovesIsATrackpad() {
        val space = at(' ')
        down(space)
        move(space by (-65f to 0f))
        clock.pass(2_000)
        up(space by (-65f to 0f))
        assertEquals(listOf("cursor -2"), keyboard.events)
        assertEquals("", typed())
        assertEquals(HapticFeedbackConstants.CLOCK_TICK, keyboard.haptics.last())
    }

    @Test
    fun spaceUnderASecondFingerIsJustASpace() {
        down(at('a'), 0)
        down(at(' '), 1)
        clock.pass(2_000)
        up(at(' '), 1)
        up(at('a'), 0)
        assertEquals("a ", typed())
        assertEquals(emptyList<String>(), keyboard.events)
    }

    @Test
    fun aHeldBackspaceKeepsDeletingUntilItLifts() {
        keyboard.text.append("x".repeat(20))
        val speed = FeedbackSettings.BACKSPACE_CHAR_SPEED_MS.default.toLong()
        down(at(KrustBridge.KEY_BACKSPACE))
        assertEquals(19, typed().length)
        clock.pass(399)
        assertEquals(19, typed().length)
        clock.pass(1 + 4 * speed)
        assertEquals(14, typed().length)
        up(at(KrustBridge.KEY_BACKSPACE))
        assertEquals(14, typed().length)
        assertNothingHeld()
    }

    @Test
    fun aLongHeldBackspaceMovesOnToWords() {
        set(FeedbackSettings.BACKSPACE_BY_WORD, true)
        keyboard.text.append("x".repeat(30))
        down(at(KrustBridge.KEY_BACKSPACE))
        clock.pass(400 + 20L * FeedbackSettings.BACKSPACE_CHAR_SPEED_MS.default)
        assertEquals("one at once, then twenty by the letter", 9, typed().length)
        assertEquals(listOf("word deleted"), keyboard.events)
        clock.pass(FeedbackSettings.BACKSPACE_WORD_SPEED_MS.default.toLong())
        assertEquals(2, keyboard.events.size)
        up(at(KrustBridge.KEY_BACKSPACE))
        assertNothingHeld()
    }

    @Test
    fun backspaceVibratesOnlyWhenItDeletes() {
        tap(at(KrustBridge.KEY_BACKSPACE))
        assertEquals(emptyList<Int>(), keyboard.haptics)
        keyboard.text.append("x")
        tap(at(KrustBridge.KEY_BACKSPACE))
        assertEquals(listOf(HapticFeedbackConstants.KEYBOARD_TAP), keyboard.haptics)
    }

    @Test
    fun backspaceClicksLikeAnyKeyEvenWithNothingToDelete() {
        tap(at(KrustBridge.KEY_BACKSPACE))
        assertEquals(listOf(KrustBridge.KEY_BACKSPACE), keyboard.clicks)
    }

    @Test
    fun aPageRebuiltWhileDeletingEndsTheRepeat() {
        keyboard.text.append("x".repeat(20))
        down(at(KrustBridge.KEY_BACKSPACE))
        keyboard.onDelete = { keyboard.render() }
        clock.pass(2_000)
        assertEquals(18, typed().length)
        up(at(KrustBridge.KEY_BACKSPACE))
        assertNothingHeld()
    }

    @Test
    fun aQuickSwipeUpTypesTheCornerCharacter() {
        val key = at('a')
        down(key)
        clock.pass(60)
        move(key by (0f to -40f))
        move(key by (5f to -100f))
        assertEquals("à", keyboard.preview)
        up(key by (5f to -120f))
        assertEquals("à", typed())
        assertEquals(null, keyboard.stroke)
        assertTaps("à", listOf(key))
        assertNothingHeld()
    }

    @Test
    fun aSwipeUpUsesShiftUpOnTheKeysToo() {
        tap(at(KrustBridge.KEY_SHIFT))
        val key = at('a')
        down(key)
        up(key by (0f to -100f))
        assertEquals("à", typed())
        assertEquals("redrawn when it goes on, then off", listOf("shift", "shift"), keyboard.events)
    }

    @Test
    fun aSecondFingerNeverSwipesUp() {
        val key = at('a')
        down(at('s'), 0)
        down(key, 1)
        move(key by (0f to -100f), finger = 1)
        up(key by (0f to -100f), 1)
        up(at('s'), 0)
        assertEquals("sa", typed())
    }

    @Test
    fun aSwipeUpOffAKeyWithoutACornerCharacterIsAGlide() {
        val key = at('s')
        down(key)
        move(key by (0f to -100f))
        up(key by (0f to -100f))
        assertEquals("", typed())
        assertTrue(keyboard.stroke != null)
    }

    @Test
    fun aPasswordTakesNoGlides() {
        touches.glideAllowed = false
        val key = at('s')
        down(key)
        move(key by (0f to -100f))
        up(key by (0f to -100f))
        assertEquals("s", typed())
        assertEquals(null, keyboard.stroke)
    }

    @Test
    fun theCornerPreviewGoesWhenLiftingWouldNoLongerTypeIt() {
        val key = at('a')
        down(key)
        move(key by (0f to -40f))
        move(key by (0f to -100f))
        assertEquals("à", keyboard.preview)
        clock.pass(SwipeUpTracker.MAX_MS + 1)
        assertEquals(null, keyboard.preview)
        up(key by (0f to -100f))
        assertEquals("a slow one is a glide", "", typed())
        assertTrue(keyboard.stroke != null)
    }

    @Test
    fun aWobbleBetweenFramesMakesItAGlide() {
        val key = at('a')
        down(key)
        move(key by (40f to -50f), key by (0f to -100f))
        assertEquals(null, keyboard.preview)
        up(key by (0f to -100f))
        assertEquals("", typed())
        assertTrue(keyboard.stroke != null)
    }

    @Test
    fun swipingUpCanBeSwitchedOff() {
        set(KeyboardSettings.SWIPE_UP_ALTERNATE, false)
        val key = at('a')
        down(key)
        move(key by (0f to -100f))
        up(key by (0f to -100f))
        assertEquals("", typed())
        assertTrue(keyboard.stroke != null)
    }

    @Test
    fun aGlideHandsOverEverySampleAndTypesNoLetter() {
        val (e, i, o) = "eio".map { at(it) }
        tap(at(KrustBridge.KEY_SHIFT))
        down(e)
        move(e by (10f to 0f))
        assertFalse(glide.isActive)
        move(e by (20f to 40f), i)
        assertEquals(emptySet<Int>(), keyboard.pressed)
        clock.pass(5_000)
        assertFalse("no long press once it moved", popup.isShowing)
        move(o)
        up(o)
        val stroke = keyboard.stroke!!
        val expected = listOf(e, e by (20f to 40f), i, o)
        assertArrayEquals(expected.map { it.first }.toFloatArray(), stroke.xs, 0f)
        assertArrayEquals(expected.map { it.second }.toFloatArray(), stroke.ys, 0f)
        assertEquals(listOf("before", false, KrustBridge.SHIFT_ONCE), listOf(stroke.prevWord, stroke.initialCharCommitted, stroke.startShift))
        assertEquals("the keys on the way, those between two frames too", listOf(e, i, o).map { keyboard.keyAt(it.first, it.second) }, keyboard.glidedKeys.toList())
        assertEquals("", typed())
        assertTaps("", emptyList())
        assertNothingHeld()
    }

    @Test
    fun aSecondFingerMakesItTypingNotAGlide() {
        down(at('c'), 0)
        down(at('i'), 1)
        move(at('v'), finger = 0)
        move(at('p'), finger = 1)
        up(at('v'), 0)
        up(at('p'), 1)
        assertEquals("ci", typed())
        assertEquals(null, keyboard.stroke)
    }

    @Test
    fun nothingGlidesWhileSearchingEmojiOrOffTheLettersOrSwitchedOff() {
        fun strokeFrom(key: Pair<Float, Float>): GlideTracker.Stroke? {
            down(key)
            move(key by (200f to 0f))
            up(key by (200f to 0f))
            return keyboard.stroke.also { keyboard.stroke = null }
        }
        assertTrue(strokeFrom(at('s')) != null)
        keyboard.searching = true
        assertEquals(null, strokeFrom(at('s')))
        keyboard.searching = false
        engine.layout = KrustBridge.LAYOUT_SYMBOLS
        assertEquals(null, strokeFrom(150f to 200f))
        engine.layout = KrustBridge.LAYOUT_LETTERS
        assertEquals(null, strokeFrom(at('\'')))
        set(GlideSettings.GLIDE_TYPING_ENABLED, false)
        assertEquals(null, strokeFrom(at('s')))
    }

    private fun assertTaps(word: String, where: List<Pair<Float, Float>>) {
        val (xs, ys) = touches.letterTaps.ofWord(word.length)
        assertArrayEquals(where.map { it.first / keyboard.width }.toFloatArray(), xs, 0.0001f)
        assertArrayEquals(where.map { it.second / keyboard.height }.toFloatArray(), ys, 0.0001f)
    }

    @Test
    fun tapsFollowTheLettersOfTheWord() {
        type("l'hoo")
        assertTaps("l'hoo", "l'hoo".map { at(it) })
        tap(at(KrustBridge.KEY_BACKSPACE))
        assertTaps("l'ho", "l'ho".map { at(it) })
        assertArrayEquals("not this word's", FloatArray(3) { -1f }, touches.letterTaps.ofWord(3).first, 0f)
        tap(at(KrustBridge.KEY_ENTER))
        type("a")
        assertTaps("a", listOf(at('a')))
    }

    @Test
    fun aCancelledTouchTypesNothing() {
        for (key in listOf(at('e'), at(' '), at(KrustBridge.KEY_TO_SYMBOLS), at(KrustBridge.KEY_BACKSPACE))) {
            down(key)
            touches.cancel()
            assertNothingHeld()
        }
        down(at('e'))
        clock.pass(1_000)
        touches.cancel()
        assertFalse(popup.isShowing)
        up(at('e'))
        assertEquals("", typed())
        assertEquals(KrustBridge.LAYOUT_LETTERS, engine.layout)
    }

    @Test
    fun theKeyboardHearsWhenTheLastFingerLifts() {
        down(at('a'), 0)
        down(at('s'), 1)
        up(at('a'), 0)
        assertEquals(0, keyboard.timesAllLifted)
        assertTrue(touches.anyFingerDown)
        up(at('s'), 1)
        assertEquals(1, keyboard.timesAllLifted)
    }

    @Test
    fun withKeyPreviewsOffOnlyTheCornerCharacterShows() {
        set(KeyboardSettings.KEY_PREVIEW, false)
        val key = at('a')
        down(key)
        assertEquals(null, keyboard.preview)
        move(key by (0f to -40f))
        move(key by (0f to -100f))
        assertEquals("à", keyboard.preview)
        move(key by (90f to -100f))
        assertEquals(null, keyboard.preview)
    }

    private companion object {
        const val REFRESH_UI = 1L shl 40
        const val CANCEL_LONG_PRESS = 1L shl 41
        const val FLUSH = 1L shl 42
        const val REFRESH_SHIFT = 1L shl 43
    }
}
