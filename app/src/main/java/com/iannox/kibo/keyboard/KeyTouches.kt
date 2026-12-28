package com.iannox.kibo.keyboard

import android.content.Context
import android.view.HapticFeedbackConstants
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.TouchEngine
import com.iannox.kibo.keyboard.KeySpec.Companion.KEY_EMOJI
import com.iannox.kibo.keyboard.KeySpec.Companion.KEY_EXIT_NUMPAD_OVERRIDE
import com.iannox.kibo.ui.PointerHold
import com.iannox.kibo.ui.Timer

/** The keyboard as the fingers on it find it. Keys go by their place on the page shown, -1 for none. */
internal interface TouchedKeyboard {
    val width: Int
    val height: Int

    /** The numpad a held ?123 opens over the letters, which the engine knows nothing of. */
    var numpadOpen: Boolean
    val searching: Boolean
    val previewShowing: Boolean

    fun px(dp: Int): Float
    fun keyAt(x: Float, y: Float): Int

    /** 0 where there is no such key. */
    fun codeOf(key: Int): Int
    fun keyWidth(key: Int): Int
    fun keyHeight(key: Int): Int
    fun keyCenterX(key: Int): Float
    fun keyCenterY(key: Int): Float

    /** What a long press on [code] offers. */
    fun alternatesOf(code: Int): List<String>

    /** What a swipe up on [key] types now, if anything. */
    fun cornerCharOf(key: Int): Char?

    fun showPressed(key: Int, x: Float, y: Float)
    fun showReleased(key: Int)

    /** A glide went through there. */
    fun glidedOver(x: Float, y: Float)

    /** The enlarged character above [key]: its own, or [text]. */
    fun showPreview(key: Int, text: String?)
    fun hidePreview()
    fun showAlternates(pointerId: Int, texts: List<String>, key: Int)

    fun haptic(constant: Int)
    fun click(code: Int)

    /** Carries out one of the engine's actions. False when it changed nothing. */
    fun perform(action: Int, payload: Int): Boolean
    fun commitText(text: String)

    /** False when it changed nothing. */
    fun edit(command: EditorCommand): Boolean

    /** The keys move the cursor, and type nothing, while [on]. */
    fun showTrackpad(on: Boolean)

    /** False when no text is selected. */
    fun changeSelectionCase(): Boolean

    /** Shift changed, by its own key. */
    fun shiftPressed()

    /** Rebuilds the page, which ends every touch with [KeyTouches.cancel]. */
    fun render()

    /** The same, once the touch being handled is over. */
    fun renderSoon()
    fun updateShift()
    fun openNumpad()
    fun toggleEmoji()
    fun runGesture(tool: ToolAction, held: Boolean)

    /** The word before the cursor, leaving out the letter a glide's first touch already typed. */
    fun wordBeforeGlide(initialCharCommitted: Boolean): String
    fun glided(stroke: GlideTracker.Stroke)

    /** No finger is down anymore. */
    fun allLifted()
}

/** A finger that moved: where it is now, and the samples Android batched on its way there. */
internal interface FingerMove {
    val pointerId: Int
    val x: Float
    val y: Float
    val time: Long
    val historySize: Int
    fun historicalX(index: Int): Float
    fun historicalY(index: Int): Float
    fun historicalTime(index: Int): Long
}

/**
 * Tells what the fingers on the keys mean: taps, long presses, glides, swipes up, a held Backspace,
 * ?123 or space. The engine keeps the letters waiting for their finger to lift; what comes of a
 * touch goes to [keyboard].
 */
internal class KeyTouches(
    private val keyboard: TouchedKeyboard,
    private val altKeys: AltKeys,
    private val glide: GlideGesture,
    private val timer: Timer,
    private val engine: TouchEngine = KrustBridge
) {
    val letterTaps = LetterTaps()

    // The key under each finger, by pointer id: Android's go up to 31.
    private val heldKeys = IntArray(32) { -1 }
    private var fingersDown = 0
    val anyFingerDown get() = fingersDown > 0

    /** The fingers, a bit each, that were on the keys when one landed on the bar. */
    private var heldBeforeBar = 0

    /**
     * The finger on the bar is on a suggestion. A space or a period held since before belongs after
     * the word picked, not between it and the letters it replaces.
     */
    var wordTouched = false

    /** The finger that lifted off such a key meanwhile, -1 for none. */
    private var waitingFinger = -1

    private var previewEnabled = true
    private var swipeUpEnabled = true
    private var swipeUpPreviewEnabled = true
    private var glideEnabled = true

    /** False in a password, where a swipe would write a word and a space nobody sees. */
    var glideAllowed = true
    private var longPressMs = 0L
    private var numpadHoldMs = 0L
    private var charDeleteMs = 0L
    private var wordDeleteMs = 0L
    private var deleteByWord = false

    private val swipeUp = SwipeUpTracker()
    private val swipeUpPreviewExpiry = Runnable { if (swipeUp.pointerId != -1) retractSwipeUpPreview() }

    // A list, gone through by index: a map would allocate an iterator at every touch.
    private var gestures: List<Pair<KeyGesture, ToolbarTool>> = emptyList()
    private var enterHasGesture = false

    /** What holding the key under the finger runs, and what a swipe up on it does. */
    private var heldTool: ToolAction? = null
    private var swipedTool: ToolAction? = null
    private val gestureHold = PointerHold(timer) {
        if (heldTool == KeyboardTool.TRACKPAD) return@PointerHold startTrackpad()
        cancel()
        heldTool?.let { keyboard.runGesture(it, held = true) }
    }
    private val trackpad = KeysTrackpad(keyboard)
    private val gestureSwipe = SwipeUpTracker()

    // Holding ?123 opens the numpad; a quick tap still goes to symbols, on release.
    private val symbolsHold = PointerHold(timer) { keyboard.openNumpad() }

    private var longPressKey = -1
    private var longPressPointer = -1
    private val longPress = Runnable {
        if (longPressPointer != -1) offerAlternates(longPressKey, longPressPointer)
    }

    private var backspaceHeld = false
    private var backspaceTicks = 0
    private val backspaceRepeat = object : Runnable {
        override fun run() {
            backspaceTicks++
            val word = deleteByWord && backspaceTicks > CHARS_BEFORE_WORDS
            if (keyboard.perform(if (word) KrustBridge.ACTION_DELETE_WORD else KrustBridge.ACTION_BACKSPACE, 0)) {
                keyboard.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            }
            // Deleting may have let go of the key, by rebuilding the page.
            if (backspaceHeld) timer.start(this, if (word) wordDeleteMs else charDeleteMs)
        }
    }

    fun reloadPreferences(context: Context) {
        gestures = KeyGestures.assigned(context).toList()
        trackpad.speedPct = FeedbackSettings.TRACKPAD_SPEED_PCT.get(context)
        enterHasGesture = gestures.any { (gesture) -> gesture.code == KrustBridge.KEY_ENTER }
        previewEnabled = KeyboardSettings.KEY_PREVIEW.get(context)
        swipeUpEnabled = KeyboardSettings.SWIPE_UP_ALTERNATE.get(context)
        swipeUpPreviewEnabled = KeyboardSettings.SWIPE_UP_PREVIEW.get(context)
        glideEnabled = GlideSettings.GLIDE_TYPING_ENABLED.get(context)
        longPressMs = FeedbackSettings.LONG_PRESS_DELAY_MS.get(context).toLong()
        numpadHoldMs = FeedbackSettings.NUMPAD_LONG_PRESS_MS.get(context).toLong()
        charDeleteMs = FeedbackSettings.BACKSPACE_CHAR_SPEED_MS.get(context).toLong()
        wordDeleteMs = FeedbackSettings.BACKSPACE_WORD_SPEED_MS.get(context).toLong()
        deleteByWord = FeedbackSettings.BACKSPACE_BY_WORD.get(context)
    }

    private fun startTrackpad() {
        // A search has no lines to go through, and with another finger down since, this is typing.
        if (keyboard.searching || fingersDown != 1) return
        val finger = heldKeys.indexOfFirst { it != -1 }
        cancel()
        trackpad.start(finger)
    }

    fun down(pointerId: Int, x: Float, y: Float, time: Long) {
        if (trackpad.isActive) return trackpad.toggleSelecting()
        // A finger landing while another holds a long-press popup releases that one first,
        // as LatinIME does: rolling onto the next key still writes the accent picked.
        if (altKeys.isShowing) writePickedAlternate()

        val touched = keyboard.keyAt(x, y)
        val touchedCode = keyboard.codeOf(touched)
        if (actsOnRelease(touchedCode)) {
            hold(pointerId, touched)
            keyboard.showPressed(touched, x, y)
            keyboard.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            keyboard.click(touchedCode)
            keyboard.hidePreview()
            awaitGesture(pointerId, touched, x, y, time)
            if (opensSymbols(touchedCode)) {
                // A swipe up on it must not turn into a hold halfway.
                val slopDp = if (gestureSwipe.pointerId == pointerId) 10 else 48
                symbolsHold.start(pointerId, x, y, numpadHoldMs, keyboard.px(slopDp))
            }
            return
        }

        // Shift then stays as it is: it was pressed for the text, not for the next letter.
        if (!anyFingerDown && touchedCode == KrustBridge.KEY_SHIFT && keyboard.changeSelectionCase()) {
            hold(pointerId, touched)
            press(pointerId, touched, x, y, deletes = false)
            return
        }

        // The engine writes what waited ahead of this key, whose finger may have the same number.
        waitingFinger = -1
        val shiftBefore = engine.getShiftState()
        val command = engine.onPointerDown(pointerId, x, y, time)
        val hit = ((command ushr 48) and 0xFFL).toInt()
        val key = if (keyboard.codeOf(hit) != 0) hit else touched
        val code = keyboard.codeOf(key)
        if (code != 0) {
            hold(pointerId, key)
            press(pointerId, key, x, y, deletes = actionOf(command) == KrustBridge.ACTION_BACKSPACE)
        }
        dispatch(command)
        if (code == KrustBridge.KEY_SHIFT) keyboard.shiftPressed()

        // Counted only now: a command that rebuilt the page let go of every finger.
        val alone = fingersDown == 1
        awaitGesture(pointerId, key, x, y, time)

        val onLetter = !keyboard.numpadOpen && engine.getLayoutMode() == KrustBridge.LAYOUT_LETTERS &&
            code > 0 && code.toChar().isLetter()
        if (swipeUpEnabled && onLetter && alone) {
            swipeUp.arm(pointerId, key, x, y, time)
            // A finger held still sends no moves, so the preview could outlive the flick window.
            timer.cancel(swipeUpPreviewExpiry)
            if (swipeUpPreviewEnabled) timer.start(swipeUpPreviewExpiry, SwipeUpTracker.MAX_MS)
        } else {
            swipeUp.disarm()
            // With key previews on, this finger's key already took the popup over.
            if (swipeUp.previewShown && !previewEnabled) keyboard.hidePreview()
            swipeUp.previewShown = false
        }

        if (glideEnabled && glideAllowed && onLetter && alone && !keyboard.searching && keyboard.width > 0 && keyboard.height > 0) {
            val typed = actionOf(command) == KrustBridge.ACTION_COMMIT_CHAR || flushesChar(command)
            glide.arm(pointerId, x, y, time, typed, shiftBefore)
        } else if (fingersDown > 1) {
            // Multi-touch fast chord typing cancels single-finger glide
            glide.cancel()
        }
    }

    /** Follows the finger that landed on [key], the only one down, for the gestures the user gave a tool to. */
    private fun awaitGesture(pointerId: Int, key: Int, x: Float, y: Float, time: Long) {
        gestureSwipe.disarm()
        if (fingersDown != 1) return
        val code = keyboard.codeOf(key)
        for (i in gestures.indices) {
            val (gesture, tool) = gestures[i]
            if (gesture.code != code) continue
            if (gesture.isHold) {
                heldTool = tool.action
                gestureHold.start(pointerId, x, y, GESTURE_HOLD_MS, keyboard.px(10))
            } else {
                swipedTool = tool.action
                gestureSwipe.arm(pointerId, key, x, y, time)
            }
        }
    }

    /** Whether lifting a finger off [key] there completes a swipe up with a tool, which then runs in place of the key. */
    private fun endGestureSwipe(key: Int, x: Float, y: Float, time: Long): Boolean {
        gestureSwipe.disarm()
        // Narrower than the space bar: aside, a finger on it moves the cursor.
        val width = minOf(keyboard.keyWidth(key), keyboard.keyHeight(key))
        val tool = swipedTool ?: return false
        if (anyFingerDown || !gestureSwipe.completesAt(x, y, time, width, keyboard.keyHeight(key))) return false
        cancel()
        keyboard.runGesture(tool, held = false)
        return true
    }

    /** Shows [key] pressed and starts what holding it leads to. */
    private fun press(pointerId: Int, key: Int, x: Float, y: Float, deletes: Boolean) {
        val code = keyboard.codeOf(key)
        // Apostrophes are taps of the word too ("l'ho"), so taps and letters stay aligned.
        if (code > 0 && KeyboardLayouts.isLetterKey(code.toChar())) {
            recordTap(x, y)
        } else if (code == KrustBridge.KEY_BACKSPACE) {
            letterTaps.removeLast()
        } else if (code == KrustBridge.KEY_ENTER) {
            letterTaps.clear()
        }

        keyboard.showPressed(key, x, y)
        // Backspace vibrates only if it finds something to delete, which carrying it out tells.
        if (!(code == KrustBridge.KEY_BACKSPACE && deletes)) {
            keyboard.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
        }
        keyboard.click(code)
        when {
            code == KrustBridge.KEY_BACKSPACE -> startBackspaceRepeat()
            code > 0 && code != ' '.code -> {
                showPreview(key)
                cancelLongPress()
                longPressKey = key
                longPressPointer = pointerId
                timer.start(longPress, longPressMs)
            }
            else -> keyboard.hidePreview()
        }
    }

    fun move(finger: FingerMove) {
        val pointerId = finger.pointerId
        val x = finger.x
        val y = finger.y
        if (trackpad.isActive) return trackpad.move(pointerId, x, y)
        gestureHold.move(pointerId, x, y)
        if (pointerId == gestureSwipe.pointerId) {
            for (h in 0 until finger.historySize) gestureSwipe.track(finger.historicalX(h))
            gestureSwipe.track(x)
        }

        if (pointerId == swipeUp.pointerId) {
            for (h in 0 until finger.historySize) swipeUp.track(finger.historicalX(h))
            swipeUp.track(x)
            if (swipeUpPreviewEnabled) previewSwipeUp(x, y, finger.time)
        }

        if (pointerId == symbolsHold.pointerId) {
            symbolsHold.move(pointerId, x, y)
        } else if (altKeys.isShowing && pointerId == altKeys.pointerId) {
            if (altKeys.select(x, y)) keyboard.haptic(HapticFeedbackConstants.CLOCK_TICK)
        } else if (pointerId == glide.pointerId && !altKeys.isShowing) {
            if (glide.passedSlop(x, y, keyboard.px(20))) startGlide(pointerId)
            if (glide.isActive) {
                glide.addSamples(finger)
                for (h in 0 until finger.historySize) keyboard.glidedOver(finger.historicalX(h), finger.historicalY(h))
                keyboard.glidedOver(x, y)
            }
        } else {
            dispatch(engine.onPointerMove(pointerId, x, y))
        }
    }

    private fun startGlide(pointerId: Int) {
        letterTaps.removeLast()
        keyboard.hidePreview()
        cancelLongPress()
        val key = heldKeys[pointerId]
        if (key != -1) keyboard.showReleased(key)
        glide.start(keyboard.wordBeforeGlide(glide.initialCharCommitted))
    }

    fun up(pointerId: Int, x: Float, y: Float, time: Long) {
        if (trackpad.isActive) return trackpad.lift(pointerId)
        // Read first: writing an alternate may put another page, and another key, in this one's place.
        val key = heldKeys[pointerId]
        val code = keyboard.codeOf(key)
        val waits = waitsForWord(pointerId, code)
        if (pointerId == longPressPointer) cancelLongPress()
        keyboard.hidePreview()
        if (altKeys.isShowing && pointerId == altKeys.pointerId) writePickedAlternate()
        gestureHold.release(pointerId)
        release(pointerId)
        if (pointerId == gestureSwipe.pointerId && endGestureSwipe(key, x, y, time)) return

        if (pointerId == swipeUp.pointerId) {
            swipeUp.disarm()
            val flicked = flickedChar(x, y, time)
            if (flicked != null) {
                writeFlicked(pointerId, flicked)
                return
            }
        }

        val stroke = if (pointerId == glide.pointerId) glide.finish() else null
        if (stroke != null) {
            engine.onPointerUp(pointerId)
            keyboard.updateShift()
            keyboard.glided(stroke)
            return
        }

        if (actsOnRelease(code)) {
            symbolsHold.cancel()
            if (code == KrustBridge.KEY_ENTER) letterTaps.clear()
            // The engine never saw this finger land: it gets the whole tap now.
            dispatch(engine.onPointerDown(pointerId, keyboard.keyCenterX(key), keyboard.keyCenterY(key), time))
            dispatch(engine.onPointerUp(pointerId))
            return
        }

        if (waits) {
            waitingFinger = pointerId
            return
        }

        val command = engine.onPointerUp(pointerId)
        when (code) {
            KEY_EXIT_NUMPAD_OVERRIDE -> {
                keyboard.numpadOpen = false
                keyboard.renderSoon()
            }
            KEY_EMOJI -> keyboard.toggleEmoji()
            else -> {
                if (code == KrustBridge.KEY_TO_LETTERS) keyboard.numpadOpen = false
                dispatch(command)
            }
        }
    }

    private fun writeFlicked(pointerId: Int, char: Char) {
        if (pointerId == glide.pointerId) {
            // The glide took back the tap its first key recorded; the flicked character is that tap.
            if (glide.isActive) recordTap(swipeUp.downX, swipeUp.downY)
            glide.cancel()
        }
        // Drop the letter still pending in the engine, then release the finger there.
        engine.onLongPressActivated(pointerId)
        engine.onPointerUp(pointerId)
        dispatch(engine.onDirectChar(char.code))
    }

    /** A finger landed on a tool or a suggestion. */
    fun barTouched() {
        wordTouched = false
        heldBeforeBar = 0
        for (pointerId in heldKeys.indices) {
            if (heldKeys[pointerId] != -1) heldBeforeBar = heldBeforeBar or (1 shl pointerId)
        }
    }

    /** That finger lifted, and what it touched has acted. */
    fun barReleased() {
        wordTouched = false
        heldBeforeBar = 0
        val finger = waitingFinger
        if (finger == -1) return
        waitingFinger = -1
        dispatch(engine.onPointerUp(finger))
    }

    private fun waitsForWord(pointerId: Int, code: Int) =
        wordTouched && heldBeforeBar(pointerId) && code > 0 &&
            !code.toChar().isDigit() && !KeyboardLayouts.isLetterKey(code.toChar())

    private fun heldBeforeBar(pointerId: Int) = (heldBeforeBar ushr pointerId) and 1 == 1

    /**
     * Writes the letters still held since before [barTouched], which the tool or the suggestion
     * is about to act on. Those pressed after it come after what it does.
     */
    fun finishKeys() {
        if (heldBeforeBar != 0) finish { pointerId, code -> heldBeforeBar(pointerId) && code > 0 && !waitsForWord(pointerId, code) }
    }

    /** Writes every letter still held: its key is about to go. */
    fun finishLetters() = finish { _, code -> code > 0 }

    /**
     * Another finger is about to land. A key still held that brings another page (?123, or a space
     * among the symbols) does so first: the new finger was aimed at that page. So does an Enter that
     * waits for its release, which was pressed before.
     */
    fun finishPage() {
        val onLetters = engine.getLayoutMode() == KrustBridge.LAYOUT_LETTERS
        finish { _, code -> actsOnRelease(code) || !onLetters && code > 0 }
    }

    private inline fun finish(which: (pointerId: Int, code: Int) -> Boolean) {
        if (!anyFingerDown || glide.isActive) return
        swipeUp.disarm()
        gestureSwipe.disarm()
        for (pointerId in heldKeys.indices) {
            val key = heldKeys[pointerId]
            if (key != -1 && which(pointerId, keyboard.codeOf(key))) {
                up(pointerId, keyboard.keyCenterX(key), keyboard.keyCenterY(key), time = 0L)
            }
        }
    }

    fun cancelNumpadHold() = symbolsHold.cancel()

    /** Lets go of every finger, writing nothing more. */
    fun cancel() {
        trackpad.end()
        keyboard.hidePreview()
        altKeys.dismiss()
        cancelLongPress()
        symbolsHold.cancel()
        gestureHold.cancel()
        gestureSwipe.disarm()
        glide.cancel()
        swipeUp.disarm()
        stopBackspaceRepeat()
        engine.onPointerCancel()
        for (pointerId in heldKeys.indices) {
            if (heldKeys[pointerId] != -1) keyboard.showReleased(heldKeys[pointerId])
            heldKeys[pointerId] = -1
        }
        fingersDown = 0
        heldBeforeBar = 0
        waitingFinger = -1
        keyboard.allLifted()
    }

    fun startBackspaceRepeat() {
        backspaceHeld = true
        backspaceTicks = 0
        timer.start(backspaceRepeat, BACKSPACE_HOLD_MS)
    }

    fun stopBackspaceRepeat() {
        backspaceHeld = false
        timer.cancel(backspaceRepeat)
    }

    /** Writes [text], one of [TouchedKeyboard.alternatesOf] a key. */
    fun writeAlternate(text: String) {
        when {
            text == EMOJI_OPENER -> keyboard.toggleEmoji()
            text.codePointCount(0, text.length) == 1 -> dispatch(engine.onDirectChar(text.codePointAt(0)))
            else -> keyboard.commitText(text)
        }
    }

    private fun writePickedAlternate() {
        altKeys.takeSelection()?.let(::writeAlternate)
    }

    private fun offerAlternates(key: Int, pointerId: Int) {
        val texts = keyboard.alternatesOf(keyboard.codeOf(key))
        if (texts.isEmpty()) return
        if (pointerId == swipeUp.pointerId) swipeUp.disarm()

        keyboard.hidePreview()
        engine.onLongPressActivated(pointerId)
        keyboard.haptic(HapticFeedbackConstants.LONG_PRESS)
        keyboard.showAlternates(pointerId, texts, key)
    }

    private fun cancelLongPress() {
        longPressKey = -1
        longPressPointer = -1
        timer.cancel(longPress)
    }

    /** [text] stands in for the key's own, and shows even with key previews off. */
    private fun showPreview(key: Int, text: String? = null) {
        if ((previewEnabled || text != null) && !altKeys.isShowing) keyboard.showPreview(key, text)
    }

    // Shown only while lifting the finger would type it: drifting aside or taking too long takes it back.
    private fun previewSwipeUp(x: Float, y: Float, time: Long) {
        val char = flickedChar(x, y, time)
        if (char != null) {
            if (!swipeUp.previewShown || !keyboard.previewShowing) showPreview(swipeUp.keyIdx, char.toString())
            swipeUp.previewShown = true
        } else {
            retractSwipeUpPreview()
        }
    }

    private fun retractSwipeUpPreview() {
        if (!swipeUp.previewShown) return
        swipeUp.previewShown = false
        if (glide.isActive || !previewEnabled) keyboard.hidePreview() else showPreview(swipeUp.keyIdx)
    }

    /** The corner character lifting the swiping finger at ([x], [y]) would type, if any. */
    private fun flickedChar(x: Float, y: Float, time: Long): Char? {
        val key = swipeUp.keyIdx
        if (keyboard.codeOf(key) == 0) return null
        if (!swipeUp.completesAt(x, y, time, keyboard.keyWidth(key), keyboard.keyHeight(key))) return null
        return keyboard.cornerCharOf(key)
    }

    /** Keys whose tap is told apart from a gesture on them only once the finger lifts. */
    private fun actsOnRelease(code: Int) = opensSymbols(code) || enterHasGesture && code == KrustBridge.KEY_ENTER

    private fun opensSymbols(code: Int) = code == KrustBridge.KEY_TO_SYMBOLS && !keyboard.numpadOpen &&
        engine.getLayoutMode() == KrustBridge.LAYOUT_LETTERS

    private fun recordTap(x: Float, y: Float) {
        if (keyboard.width > 0 && keyboard.height > 0) letterTaps.add(x / keyboard.width, y / keyboard.height)
    }

    private fun hold(pointerId: Int, key: Int) {
        if (heldKeys[pointerId] == -1) fingersDown++
        heldKeys[pointerId] = key
    }

    private fun release(pointerId: Int) {
        val key = heldKeys[pointerId]
        if (key != -1) {
            heldKeys[pointerId] = -1
            heldBeforeBar = heldBeforeBar and (1 shl pointerId).inv()
            fingersDown--
            keyboard.showReleased(key)
            if (keyboard.codeOf(key) == KrustBridge.KEY_BACKSPACE) stopBackspaceRepeat()
        }
        if (fingersDown == 0) keyboard.allLifted()
    }

    /** Carries out what the engine answered a touch with; keyboard.rs packs it. */
    private fun dispatch(command: Long) {
        val action = actionOf(command)
        val payload = (command and 0xFFFFFFFFL).toInt()

        if (((command ushr 41) and 1L) == 1L) {
            keyboard.hidePreview()
            cancelLongPress()
            stopBackspaceRepeat()
        }
        if (flushesChar(command) && payload > 0) keyboard.perform(KrustBridge.ACTION_COMMIT_CHAR, payload)
        if (action != KrustBridge.ACTION_NONE && keyboard.perform(action, payload)) {
            when (action) {
                KrustBridge.ACTION_BACKSPACE -> keyboard.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                KrustBridge.ACTION_MOVE_CURSOR,
                KrustBridge.ACTION_DELETE_WORD -> keyboard.haptic(HapticFeedbackConstants.CLOCK_TICK)
            }
        }
        if (((command ushr 40) and 1L) == 1L) {
            keyboard.render()
        } else if (((command ushr 43) and 1L) == 1L) {
            keyboard.updateShift()
        }
    }

    private fun actionOf(command: Long) = ((command ushr 32) and 0xFFL).toInt()

    /** Whether the payload is a letter another finger left waiting, typed ahead of the action. */
    private fun flushesChar(command: Long) = ((command ushr 42) and 1L) == 1L

    companion object {
        /** Long-press choice that opens the emoji panel instead of typing itself. */
        const val EMOJI_OPENER = "\uD83D\uDE42"

        // Held this long without drifting, a key runs the tool given to it instead of typing.
        private const val GESTURE_HOLD_MS = 420L
        private const val BACKSPACE_HOLD_MS = 400L
        private const val CHARS_BEFORE_WORDS = 20
    }
}
