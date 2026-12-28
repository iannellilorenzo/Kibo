package com.iannox.kibo.writing

import android.view.inputmethod.InputConnection

/** Makes [edit] a single change for the app, and a single step to undo. */
internal inline fun InputConnection.inBatch(edit: () -> Unit) {
    beginBatchEdit()
    try {
        edit()
    } finally {
        endBatchEdit()
    }
}

/** Puts [text] in place of the [before] and [after] characters around the cursor, which ends up after it. */
internal fun InputConnection.replaceAround(before: Int, after: Int, text: CharSequence) = inBatch {
    if (before + after > 0) deleteSurroundingText(before, after)
    commitText(text, 1)
}
