package com.iannox.kibo.keyboard

import android.content.Context
import android.view.HapticFeedbackConstants
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.TouchEngine
import com.iannox.kibo.keyboard.KeySpec.Companion.KEY_EMOJI
import com.iannox.kibo.keyboard.KeySpec.Companion.KEY_EXIT_NUMPAD_OVERRIDE
import com.iannox.kibo.ui.PointerHold
import com.iannox.kibo.ui.Timer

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

    private val held = HeldKeys()
    val anyFingerDown get() = held.fingers > 0 || slide.isActive

    /**
     * The finger on the bar is on a suggestion. A space or a period held since before belongs after
     * the word picked, not between it and the letters it replaces.
     */
    var wordTouched = false

    /** The finger that lifted off such a key meanwhile, -1 for none. */
    private var waitingFinger = -1

    private var glideEnabled = true

    /** False in a password, where a swipe would write a word and a space nobody sees. */
    var glideAllowed = true
    private var longPressMs = 0L
    private var numpadHoldMs = 0L
    private var numpadSpaceReturns = false

    private val corner = CornerSwipe(keyboard, altKeys, glide, timer)
    private val backspace = BackspaceRepeat(keyboard, timer)
    private val trackpad = KeysTrackpad(keyboard)
    private val tools = KeyToolGestures(keyboard, timer, ::onToolHeld)

    // Holding ?123 opens the numpad; a quick tap still goes to symbols, on release.
    private val symbolsHold = PointerHold(timer, ::openNumpad)
    private val slide = KeySlide(keyboard) { corner.showPreview(it) }

    private var longPressKey = -1
    private var longPressPointer = -1
    private val longPress = Runnable {
        if (longPressPointer != -1) onKeyHeld(longPressKey, longPressPointer)
    }

    fun reloadPreferences(context: Context) {
        tools.reloadPreferences(context)
        corner.reloadPreferences(context)
        backspace.reloadPreferences(context)
        slide.reloadPreferences(context)
        trackpad.speedPct = FeedbackSettings.TRACKPAD_SPEED_PCT.get(context)
        glideEnabled = GlideSettings.GLIDE_TYPING_ENABLED.get(context)
        longPressMs = FeedbackSettings.LONG_PRESS_DELAY_MS.get(context).toLong()
        numpadHoldMs = FeedbackSettings.NUMPAD_LONG_PRESS_MS.get(context).toLong()
        numpadSpaceReturns = KeyboardSettings.NUMPAD_SPACE.get(context) == KeyboardSettings.NUMPAD_SPACE_RETURNS
    }

    private fun onToolHeld(tool: ToolAction) {
        if (tool == KeyboardTool.TRACKPAD) return startTrackpad()
        cancel()
        keyboard.runGesture(tool, held = true)
    }

    private fun openNumpad() {
        val finger = held.firstFinger()
        keyboard.openNumpad()
        if (slide.fromSymbols && finger != -1) slide.start(finger)
    }

    private fun startTrackpad() {
        // A search has no lines to go through, and with another finger down since, this is typing.
        if (keyboard.searching || held.fingers != 1) return
        val finger = held.firstFinger()
        cancel()
        trackpad.start(finger)
    }

    /** Whether Backspace's finger marked words, which go once it lifts. */
    private var marking = false

    private fun endMarking(delete: Boolean) {
        if (!marking) return
        marking = false
        if (keyboard.perform(KrustBridge.ACTION_END_MARK, if (delete) 1 else 0)) keyboard.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    fun down(pointerId: Int, x: Float, y: Float, time: Long) {
        if (trackpad.isActive) return trackpad.toggleSelecting()
        endMarking(delete = true)
        // A finger landing while another holds a long-press popup releases that one first,
        // as LatinIME does: rolling onto the next key still writes the accent picked.
        if (altKeys.isShowing) writePickedAlternate()

        val touched = keyboard.keyAt(x, y)
        val touchedCode = keyboard.codeOf(touched)
        if (actsOnRelease(touchedCode)) return holdForRelease(pointerId, touched, x, y, time)
        // Shift then stays as it is: it was pressed for the text, not for the next letter.
        if (!anyFingerDown && touchedCode == KrustBridge.KEY_SHIFT && keyboard.changeSelectionCase()) {
            slide.cancel()
            return press(pointerId, touched, x, y, deletes = false)
        }

        // The engine writes what waited ahead of this key, whose finger may have the same number.
        waitingFinger = -1
        val shiftBefore = engine.getShiftState()
        val command = EngineCommand(engine.onPointerDown(pointerId, x, y, time))
        val key = if (keyboard.codeOf(command.key) != 0) command.key else touched
        val code = keyboard.codeOf(key)
        if (code != 0) press(pointerId, key, x, y, deletes = command.action == KrustBridge.ACTION_BACKSPACE)
        dispatch(command)
        if (code == KrustBridge.KEY_SHIFT) keyboard.shiftPressed()

        // Counted only now: a command that rebuilt the page let go of every finger.
        val alone = held.fingers == 1
        if (alone && code == KrustBridge.KEY_SHIFT) slide.awaitFromShift(pointerId, x, y) else slide.cancel()
        val onLetter = !keyboard.numpadOpen && engine.getLayoutMode() == KrustBridge.LAYOUT_LETTERS &&
            code > 0 && code.toChar().isLetter()
        tools.await(pointerId, key, x, y, time, alone)
        corner.await(pointerId, key, x, y, time, possible = onLetter && alone)
        if (onLetter && alone && mayGlide()) {
            val typed = command.action == KrustBridge.ACTION_COMMIT_CHAR || command.flushesChar
            glide.arm(pointerId, x, y, time, typed, shiftBefore)
        } else if (held.fingers > 1) {
            // Multi-touch fast chord typing cancels single-finger glide
            glide.cancel()
        }
    }

    private fun mayGlide() =
        glideEnabled && glideAllowed && !keyboard.searching && keyboard.width > 0 && keyboard.height > 0

    /** Shows [key] pressed, for [up] to tell what the finger did there. */
    private fun holdForRelease(pointerId: Int, key: Int, x: Float, y: Float, time: Long) {
        val code = keyboard.codeOf(key)
        // First of all: the ear notices a delay before the eye does.
        keyboard.click(code)
        held.hold(pointerId, key)
        keyboard.showPressed(key, x, y)
        keyboard.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
        keyboard.hidePreview()
        tools.await(pointerId, key, x, y, time, alone = held.fingers == 1)
        slide.cancel()
        if (opensSymbols(code)) {
            if (held.fingers == 1) slide.awaitFromSymbols(pointerId, x, y)
            // A swipe up on it must not turn into a hold halfway.
            val slopDp = if (tools.awaitsSwipeOf(pointerId)) 10 else 48
            symbolsHold.start(pointerId, x, y, numpadHoldMs, keyboard.px(slopDp))
        }
    }

    /** Shows [key] pressed and starts what holding it leads to. */
    private fun press(pointerId: Int, key: Int, x: Float, y: Float, deletes: Boolean) {
        val code = keyboard.codeOf(key)
        keyboard.click(code)
        held.hold(pointerId, key)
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
        when {
            code == KrustBridge.KEY_BACKSPACE -> backspace.start()
            code > 0 && code != ' '.code -> {
                corner.showPreview(key)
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
        if (slide.follows(pointerId)) return slide.move(x, y)
        tools.move(finger)
        corner.move(finger)
        if (slide.startsAt(pointerId, held[pointerId], x, y) && !tools.maySwipe(finger)) {
            startSlide(pointerId, finger.time)
        } else if (pointerId == symbolsHold.pointerId) {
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
            dispatch(EngineCommand(engine.onPointerMove(pointerId, x, y)))
        }
    }

    private fun startSlide(pointerId: Int, time: Long) {
        val key = held[pointerId]
        val opensPage = opensSymbols(keyboard.codeOf(key))
        release(pointerId)
        // ?123 waited for its finger to lift. Shift acted at once, but one already on it turned off.
        if (opensPage || engine.getShiftState() == KrustBridge.SHIFT_OFF) {
            dispatch(EngineCommand(engine.onPointerDown(pointerId, keyboard.keyCenterX(key), keyboard.keyCenterY(key), time)))
        }
        slide.start(pointerId)
    }

    private fun endSlide() {
        val x = slide.x
        val y = slide.y
        val code = keyboard.codeOf(slide.finish())
        keyboard.hidePreview()
        if (code > 0) {
            keyboard.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            keyboard.click(code)
            if (KeyboardLayouts.isLetterKey(code.toChar())) recordTap(x, y)
            val onLetters = !keyboard.numpadOpen && engine.getLayoutMode() == KrustBridge.LAYOUT_LETTERS
            keyboard.numpadOpen = false
            dispatch(EngineCommand(if (onLetters) engine.onDirectChar(Character.toUpperCase(code)) else engine.onSlidChar(code)))
        }
        if (!anyFingerDown) keyboard.allLifted()
    }

    private fun startGlide(pointerId: Int) {
        letterTaps.removeLast()
        keyboard.hidePreview()
        cancelLongPress()
        val key = held[pointerId]
        if (key != -1) keyboard.showReleased(key)
        glide.start(keyboard.wordBeforeGlide(glide.initialCharCommitted))
    }

    fun up(pointerId: Int, x: Float, y: Float, time: Long) {
        if (trackpad.isActive) return trackpad.lift(pointerId)
        if (slide.follows(pointerId)) {
            slide.move(x, y)
            return endSlide()
        }
        // Read first: writing an alternate may put another page, and another key, in this one's place.
        val key = held[pointerId]
        val code = keyboard.codeOf(key)
        val waits = waitsForWord(pointerId, code)
        if (pointerId == longPressPointer) cancelLongPress()
        keyboard.hidePreview()
        if (altKeys.isShowing && pointerId == altKeys.pointerId) writePickedAlternate()
        if (code == KrustBridge.KEY_BACKSPACE) endMarking(delete = true)
        tools.endHold(pointerId)
        release(pointerId)
        when {
            endsGesture(pointerId, key, x, y, time) -> Unit
            actsOnRelease(code) -> tap(pointerId, key, time)
            waits -> waitingFinger = pointerId
            else -> type(pointerId, code)
        }
    }

    /** Whether the finger that lifted off [key] was swiping or gliding, which is carried out. */
    private fun endsGesture(pointerId: Int, key: Int, x: Float, y: Float, time: Long): Boolean {
        tools.endSwipe(pointerId, key, x, y, time, alone = !anyFingerDown)?.let { tool ->
            cancel()
            keyboard.runGesture(tool, held = false)
            return true
        }
        corner.end(pointerId, x, y, time)?.let { char ->
            writeFlicked(pointerId, char)
            return true
        }
        val stroke = (if (pointerId == glide.pointerId) glide.finish() else null) ?: return false
        engine.onPointerUp(pointerId)
        keyboard.updateShift()
        keyboard.glided(stroke)
        return true
    }

    /** The whole tap at once, on a key whose finger the engine never saw land. */
    private fun tap(pointerId: Int, key: Int, time: Long) {
        symbolsHold.cancel()
        if (keyboard.codeOf(key) == KrustBridge.KEY_ENTER) letterTaps.clear()
        dispatch(EngineCommand(engine.onPointerDown(pointerId, keyboard.keyCenterX(key), keyboard.keyCenterY(key), time)))
        dispatch(EngineCommand(engine.onPointerUp(pointerId)))
    }

    private fun type(pointerId: Int, code: Int) {
        val command = EngineCommand(engine.onPointerUp(pointerId))
        when (code) {
            KEY_EXIT_NUMPAD_OVERRIDE -> {
                keyboard.numpadOpen = false
                keyboard.renderSoon()
            }
            KEY_EMOJI -> keyboard.toggleEmoji()
            else -> {
                val returns = keyboard.numpadOpen && code == ' '.code && numpadSpaceReturns
                if (returns || code == KrustBridge.KEY_TO_LETTERS) keyboard.numpadOpen = false
                dispatch(command)
                if (returns) keyboard.renderSoon()
            }
        }
    }

    private fun writeFlicked(pointerId: Int, char: Char) {
        if (pointerId == glide.pointerId) {
            // The glide took back the tap its first key recorded; the flicked character is that tap.
            if (glide.isActive) recordTap(corner.downX, corner.downY)
            glide.cancel()
        }
        // Drop the letter still pending in the engine, then release the finger there.
        engine.onLongPressActivated(pointerId)
        engine.onPointerUp(pointerId)
        dispatch(EngineCommand(engine.onDirectChar(char.code)))
    }

    /** A finger landed on a tool or a suggestion. */
    fun barTouched() {
        wordTouched = false
        held.barTouched()
    }

    /** That finger lifted, and what it touched has acted. */
    fun barReleased() {
        wordTouched = false
        held.barReleased()
        val finger = waitingFinger
        if (finger == -1) return
        waitingFinger = -1
        dispatch(EngineCommand(engine.onPointerUp(finger)))
    }

    private fun waitsForWord(pointerId: Int, code: Int) =
        wordTouched && held.wasBeforeBar(pointerId) && code > 0 &&
            !code.toChar().isDigit() && !KeyboardLayouts.isLetterKey(code.toChar())

    /**
     * Writes the letters still held since before [barTouched], which the tool or the suggestion
     * is about to act on. Those pressed after it come after what it does.
     */
    fun finishKeys() {
        if (held.anyBeforeBar) finish { pointerId, code -> held.wasBeforeBar(pointerId) && code > 0 && !waitsForWord(pointerId, code) }
    }

    /** Writes every letter still held: its key is about to go. */
    fun finishLetters() = finish { _, code -> code > 0 }

    /**
     * Another finger is about to land. A key still held that brings another page (?123, or a space
     * among the symbols) does so first: the new finger was aimed at that page. So does an Enter that
     * waits for its release, which was pressed before.
     */
    fun finishPage() {
        if (slide.isActive) return endSlide()
        val onLetters = engine.getLayoutMode() == KrustBridge.LAYOUT_LETTERS
        finish { _, code -> actsOnRelease(code) || !onLetters && code > 0 }
    }

    private inline fun finish(which: (pointerId: Int, code: Int) -> Boolean) {
        if (!anyFingerDown || glide.isActive) return
        corner.forget()
        tools.forgetSwipe()
        held.forEach { pointerId, key ->
            if (which(pointerId, keyboard.codeOf(key))) {
                up(pointerId, keyboard.keyCenterX(key), keyboard.keyCenterY(key), time = 0L)
            }
        }
    }

    fun cancelNumpadHold() = symbolsHold.cancel()

    /** Lets go of every finger, writing nothing more. */
    fun cancel() {
        trackpad.end()
        slide.cancel()
        endMarking(delete = false)
        keyboard.hidePreview()
        altKeys.dismiss()
        cancelLongPress()
        symbolsHold.cancel()
        tools.cancel()
        glide.cancel()
        corner.forget()
        backspace.stop()
        engine.onPointerCancel()
        held.forEach { _, key -> keyboard.showReleased(key) }
        held.clear()
        waitingFinger = -1
        keyboard.allLifted()
    }

    fun startBackspaceRepeat() = backspace.start()
    fun stopBackspaceRepeat() = backspace.stop()

    /** Writes [text], one of [TouchedKeyboard.alternatesOf] a key. */
    fun writeAlternate(text: String) {
        when {
            text == EMOJI_OPENER -> keyboard.toggleEmoji()
            text.codePointCount(0, text.length) == 1 -> dispatch(EngineCommand(engine.onDirectChar(text.codePointAt(0))))
            else -> keyboard.commitText(text)
        }
    }

    private fun writePickedAlternate() {
        altKeys.takeSelection()?.let(::writeAlternate)
    }

    private fun onKeyHeld(key: Int, pointerId: Int) {
        val tool = tools.insteadOfSigns(keyboard.codeOf(key)) ?: return offerAlternates(key, pointerId)
        // With another finger down it is typing, which the tool would cut short.
        if (held.fingers == 1) onToolHeld(tool)
    }

    private fun offerAlternates(key: Int, pointerId: Int) {
        val texts = keyboard.alternatesOf(keyboard.codeOf(key))
        if (texts.isEmpty()) return
        corner.forget(pointerId)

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

    /** Keys whose tap is told apart from a gesture on them only once the finger lifts. */
    private fun actsOnRelease(code: Int) = opensSymbols(code) || tools.enterHasOne && code == KrustBridge.KEY_ENTER

    private fun opensSymbols(code: Int) = code == KrustBridge.KEY_TO_SYMBOLS && !keyboard.numpadOpen &&
        engine.getLayoutMode() == KrustBridge.LAYOUT_LETTERS

    private fun recordTap(x: Float, y: Float) {
        if (keyboard.width > 0 && keyboard.height > 0) letterTaps.add(x / keyboard.width, y / keyboard.height)
    }

    private fun release(pointerId: Int) {
        val key = held.release(pointerId)
        if (key != -1) {
            keyboard.showReleased(key)
            if (keyboard.codeOf(key) == KrustBridge.KEY_BACKSPACE) backspace.stop()
        }
        if (!anyFingerDown) keyboard.allLifted()
    }

    private fun dispatch(command: EngineCommand) {
        if (command.endsHold) {
            keyboard.hidePreview()
            cancelLongPress()
            backspace.stop()
        }
        val payload = command.payload
        if (command.flushesChar && payload > 0) keyboard.perform(KrustBridge.ACTION_COMMIT_CHAR, payload)
        val action = command.action
        if (action == KrustBridge.ACTION_MARK_WORDS) marking = true
        if (action != KrustBridge.ACTION_NONE && keyboard.perform(action, payload)) {
            when (action) {
                KrustBridge.ACTION_BACKSPACE -> keyboard.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
                KrustBridge.ACTION_MOVE_CURSOR,
                KrustBridge.ACTION_DELETE_WORD,
                KrustBridge.ACTION_MARK_WORDS -> keyboard.haptic(HapticFeedbackConstants.CLOCK_TICK)
            }
        }
        if (command.rebuildsPage) keyboard.render() else if (command.changesShift) keyboard.updateShift()
    }

    companion object {
        /** Long-press choice that opens the emoji panel instead of typing itself. */
        const val EMOJI_OPENER = "\uD83D\uDE42"
    }
}
