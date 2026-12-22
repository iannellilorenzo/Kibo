package com.iannox.kibo.form

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.assist.AssistStructure.ViewNode
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.InlinePresentation
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import android.view.View
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import android.widget.inline.InlinePresentationSpec
import androidx.autofill.inline.UiVersions
import androidx.autofill.inline.v1.InlineSuggestionUi

/** Stands in for a password manager: offers the same made-up logins every time, in the keyboard if it can. */
class FormFiller : AutofillService() {

    override fun onFillRequest(request: FillRequest, cancellation: CancellationSignal, callback: FillCallback) {
        val structure = request.fillContexts.last().structure
        val fields = HashMap<String, AutofillId>()
        fun find(node: ViewNode) {
            node.autofillHints?.forEach { hint -> node.autofillId?.let { fields[hint] = it } }
            repeat(node.childCount) { find(node.getChildAt(it)) }
        }
        repeat(structure.windowNodeCount) { find(structure.getWindowNodeAt(it).rootViewNode) }
        val username = fields[View.AUTOFILL_HINT_USERNAME] ?: return callback.onSuccess(null)
        val password = fields[View.AUTOFILL_HINT_PASSWORD] ?: return callback.onSuccess(null)

        val spec = request.inlineSuggestionsRequest?.inlinePresentationSpecs?.first()
            ?.takeIf { UiVersions.INLINE_UI_VERSION_1 in UiVersions.getVersions(it.style) }
        val response = FillResponse.Builder()
        for ((name, secret) in LOGINS) {
            val menuItem = RemoteViews(packageName, android.R.layout.simple_list_item_1)
            menuItem.setTextViewText(android.R.id.text1, name)
            val dataset = Dataset.Builder(menuItem)
            if (spec != null) dataset.setInlinePresentation(chip(name, spec))
            response.addDataset(
                dataset
                    .setValue(username, AutofillValue.forText(name))
                    .setValue(password, AutofillValue.forText(secret))
                    .build()
            )
        }
        callback.onSuccess(response.build())
    }

    // The library only lets itself build slices; every password manager gets around it this way.
    @SuppressLint("RestrictedApi")
    private fun chip(name: String, spec: InlinePresentationSpec): InlinePresentation {
        val onLongPress = PendingIntent.getActivity(this, 0, Intent(this, FormActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val content = InlineSuggestionUi.newContentBuilder(onLongPress)
            .setTitle(name)
            .setSubtitle("••••")
            .setContentDescription(name)
            .setStartIcon(Icon.createWithResource(this, android.R.drawable.ic_lock_lock))
            .build()
        return InlinePresentation(content.slice, spec, false)
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) = callback.onSuccess()

    private companion object {
        // Together wider than the bar, so that it has to scroll.
        val LOGINS = listOf("anna@example.com" to "one", "bruno" to "three", "a.rather.long.address@example.com" to "seventeen")
    }
}
