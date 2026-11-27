package com.iannox.kibo

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

class SettingsActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        KiboPrefs.syncToRust(this)

        val root = ScrollView(this).apply {
            setBackgroundColor(getColor(R.color.kb_background))
            isFillViewport = true
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(20)
            setPadding(pad, pad, pad, pad)
        }

        container.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            val pad = dp(20)
            v.setPadding(pad, pad + bars.top, pad, pad + bars.bottom)
            insets
        }

        container.addView(TextView(this).apply {
            text = "Kibo"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.key_text))
        })

        container.addView(TextView(this).apply {
            text = "Lightweight local keyboard powered by Krust"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(getColor(R.color.key_text))
            alpha = 0.7f
            setPadding(0, dp(2), 0, dp(20))
        })

        // System setup actions
        container.addView(createActionButton("1. Enable Kibo in System Settings") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })

        container.addView(createActionButton("2. Select Active Keyboard") {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        })

        // Preferences card
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBox(getColor(R.color.key_bg), 14)
            val p = dp(16)
            setPadding(p, p, p, p)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
                bottomMargin = dp(16)
            }
        }

        card.addView(createSwitchRow(
            title = "Auto-capitalization",
            subtitle = "Capitalize first word and after sentence punctuation",
            initialValue = KiboPrefs.isAutoCapsEnabled(this)
        ) { checked ->
            KiboPrefs.setAutoCapsEnabled(this, checked)
        })

        container.addView(card)

        // Live sandbox input to verify changes immediately
        container.addView(EditText(this).apply {
            hint = "Tap here to test Kibo..."
            background = roundedBox(getColor(R.color.key_bg), 14)
            setTextColor(getColor(R.color.key_text))
            setHintTextColor(getColor(R.color.key_text) and 0x80FFFFFF.toInt())
            val p = dp(16)
            setPadding(p, p, p, p)
            minLines = 2
            gravity = Gravity.TOP or Gravity.START
        })

        root.addView(container)
        setContentView(root)
    }

    private fun createActionButton(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.key_enter_text))
            background = roundedBox(getColor(R.color.key_enter_bg), 12)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
            ).apply {
                bottomMargin = dp(10)
            }
            setOnClickListener { onClick() }
        }

    private fun createSwitchRow(
        title: String,
        subtitle: String,
        initialValue: Boolean,
        onToggle: (Boolean) -> Unit
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val labels = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(12)
            }
        }

        labels.addView(TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.key_text))
        })

        labels.addView(TextView(this).apply {
            text = subtitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(getColor(R.color.key_text))
            alpha = 0.7f
            setPadding(0, dp(2), 0, 0)
        })

        val toggle = Switch(this).apply {
            isChecked = initialValue
            setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
        }

        row.addView(labels)
        row.addView(toggle)
        return row
    }

    private fun roundedBox(color: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
        }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
}