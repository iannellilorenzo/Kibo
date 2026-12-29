package com.iannox.kibo.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.os.Build
import android.os.Bundle
import android.window.OnBackInvokedDispatcher
import com.iannox.kibo.R

/** A screen where something is made: leaving it asks first, if that would be lost. */
abstract class MakingActivity : Activity() {
    protected abstract val isUnsaved: Boolean

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, ::leave)
        }
    }

    // Android 12 path: OnBackInvokedCallback needs API 33.
    @SuppressLint("GestureBackNavigation", "MissingSuperCall")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = leave()

    internal fun leave() = if (isUnsaved) leaveUnsaved() else finish()

    protected open fun leaveUnsaved() {
        AlertDialog.Builder(this)
            .setTitle(R.string.leave_unsaved)
            .setMessage(R.string.leave_unsaved_desc)
            .setNegativeButton(R.string.leave_stay, null)
            .setPositiveButton(R.string.leave) { _, _ -> finish() }
            .showStyled()
    }
}
