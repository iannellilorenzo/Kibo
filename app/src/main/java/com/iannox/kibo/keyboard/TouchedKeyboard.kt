package com.iannox.kibo.keyboard


/** The keyboard as the fingers on it find it. Keys go by their place on the page shown, -1 for none. */
internal interface TouchedKeyboard {
    val width: Int
    val height: Int

    /** The numpad a held ?123 opens over the letters, which the engine knows nothing of. */
    var numpadOpen: Boolean
    val searching: Boolean
    val previewShowing: Boolean

    /** Whether what is written is a web or email address. */
    val inAddress: Boolean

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
