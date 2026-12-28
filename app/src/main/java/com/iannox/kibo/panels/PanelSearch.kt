package com.iannox.kibo.panels

import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.SearchQuery
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.setFittingTextSize
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.withAlpha
import com.iannox.kibo.ui.wrapped

/** What the keys write in while it takes the suggestion bar's place. */
internal interface KeysTarget {
    val query: String

    /** How tall its strip is, null for as tall as the bar it takes the place of. */
    val stripDp: Int?

    /** Starts over with [text]. */
    fun start(text: String = "")

    /** False for a key it has no use for. */
    fun edit(action: Int, payload: Int): Boolean
    fun buildStrip(heightDp: Int): View
}

/**
 * The search of a [panel], which borrows the letter keys: while it runs, the keyboard routes them
 * into [edit], and a strip in the suggestion bar's place shows the query and what [addResults]
 * finds for it.
 */
internal class PanelSearch(
    private val host: PanelHost,
    private val panel: Panel,
    private val hint: Int,
    private val wayBack: Int,
    private val addResults: (LinearLayout, String) -> Unit,
    /** For results that take more room than text. */
    override val stripDp: Int? = null,
    /** What Enter does with the query. */
    private val onDone: (String) -> Unit = { host.switchTo(Panel.NONE) }
) : KeysTarget {
    private val context = host.view.context
    private val palette get() = host.palette
    private fun dp(value: Int) = context.dp(value)

    private val typed = StringBuilder()
    private var label: TextView? = null
    private var results: LinearLayout? = null

    override val query: String get() = typed.toString()

    override fun start(text: String) {
        typed.setLength(0)
        typed.append(text)
    }

    override fun edit(action: Int, payload: Int): Boolean = when (SearchQuery.edit(typed, action, payload)) {
        SearchQuery.Edit.CHANGED -> {
            update()
            true
        }
        SearchQuery.Edit.DONE -> {
            onDone(query)
            true
        }
        SearchQuery.Edit.IGNORED -> false
    }

    override fun buildStrip(heightDp: Int): View {
        val label = context.textView("", 15f, host.keyFont, palette.keyText) {
            setFittingTextSize(15f)
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            maxWidth = (resources.displayMetrics.widthPixels * 0.35f).toInt()
            setPadding(dp(12), 0, dp(12), 0)
            background = context.roundedBox(palette.keyBg, 16)
        }
        val results = context.row()
        this.label = label
        this.results = results
        update()
        return context.row {
            setBackgroundColor(palette.strip)
            setPadding(dp(4), dp(3), dp(6), dp(3))
            layoutParams = fullWidth(dp(heightDp))
            addView(context.panelIcon(R.drawable.ic_tb_left, wayBack, palette.barText).apply {
                setOnClickListener { host.tapTo(panel) }
            }, LayoutParams(dp(36), MATCH))
            addView(label, wrapped(if (stripDp == null) MATCH else dp(40)).apply { marginEnd = dp(6) })
            addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(results, wrapped(MATCH))
            }, stretched(MATCH))
        }
    }

    /** Looks again for the same query, in case there is more or less to find. */
    fun refresh() {
        if (results?.isAttachedToWindow == true) update()
    }

    private fun update() {
        label?.apply {
            // What was typed last stays in sight.
            ellipsize = if (query.isEmpty()) TextUtils.TruncateAt.END else TextUtils.TruncateAt.START
            text = query.ifEmpty { context.getString(this@PanelSearch.hint) }
            setTextColor(if (query.isEmpty()) withAlpha(palette.keyText, 0x80) else palette.keyText)
        }
        val results = results ?: return
        results.removeAllViews()
        addResults(results, query)
        (results.parent as? HorizontalScrollView)?.scrollTo(0, 0)
    }
}
