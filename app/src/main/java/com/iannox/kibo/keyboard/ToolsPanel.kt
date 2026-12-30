package com.iannox.kibo.keyboard

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout.LayoutParams
import android.widget.ScrollView
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.panels.onTap
import com.iannox.kibo.panels.panelBar
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.shrinkToFit
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView

/** Every tool with its name, in place of the keys: the toolbar only needs those used every day. */
internal class ToolsPanel(private val host: PanelHost, private val toolbar: KeyboardToolbar) {
    private val context = host.view.context
    private val palette get() = host.palette
    private fun dp(value: Int) = context.dp(value)

    fun build(totalHeightPx: Int): View {
        val perRow = (host.view.width / dp(CELL_WIDTH_DP)).coerceIn(4, 9)
        val grid = context.column { setPadding(dp(4), dp(6), dp(4), dp(4)) }
        for (tools in ToolbarConfig.moreTools(context).chunked(perRow)) grid.addView(context.row {
            tools.forEach { addView(cell(it), stretched(dp(CELL_HEIGHT_DP))) }
            // The last ones are as wide as the others.
            repeat(perRow - tools.size) { addView(View(context), stretched(0)) }
        })
        return context.column {
            layoutParams = fullWidth(totalHeightPx)
            addView(ScrollView(context).apply {
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(grid)
            }, LayoutParams(MATCH, 0, 1f))
            addView(host.panelBar(chooseButton()), fullWidth(dp(44)))
        }
    }

    private fun cell(tool: ToolbarTool) = context.column {
        gravity = Gravity.CENTER_HORIZONTAL
        isFocusable = true
        addView(toolbar.face(tool).apply {
            // The whole cell is the button.
            isClickable = false
            isFocusable = false
            isDuplicateParentStateEnabled = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LayoutParams(dp(52), dp(32)))
        addView(context.textView(context.getString(tool.title), 11f, host.keyFont, palette.barText) {
            shrinkToFit(maxSp = 11, lines = 2)
            gravity = Gravity.CENTER_HORIZONTAL
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setPadding(dp(3), dp(1), dp(3), 0)
        }, LayoutParams(MATCH, 0, 1f))
        toolbar.bind(this, tool)
    }

    private fun chooseButton() = context.textView(context.getString(R.string.tools_choose), 13f, host.labelFont, palette.barText) {
        shrinkToFit()
        gravity = Gravity.CENTER
        onTap(host) { SettingsActivity.open(context, R.string.page_toolbar) }
    }

    private companion object {
        const val CELL_WIDTH_DP = 84
        const val CELL_HEIGHT_DP = 64
    }
}
