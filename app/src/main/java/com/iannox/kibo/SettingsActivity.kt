package com.iannox.kibo

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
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

        container.addView(createActionButton("1. Enable Kibo in System Settings") {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })

        container.addView(createActionButton("2. Select Active Keyboard") {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        })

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

        card.addView(divider())

        card.addView(createPrecisionSliderRow(
            title = "Long-press delay",
            subtitle = "Hold duration before accented character popup opens",
            min = KiboPrefs.MIN_LONG_PRESS_MS,
            max = KiboPrefs.MAX_LONG_PRESS_MS,
            initial = KiboPrefs.getLongPressDelayMs(this)
        ) { valueMs ->
            KiboPrefs.setLongPressDelayMs(this, valueMs)
        })

        card.addView(divider())

        card.addView(createPrecisionSliderRow(
            title = "Backspace char speed",
            subtitle = "Interval between character deletions while holding backspace",
            min = KiboPrefs.MIN_CHAR_DELETE_MS,
            max = KiboPrefs.MAX_CHAR_DELETE_MS,
            initial = KiboPrefs.getBackspaceCharSpeedMs(this)
        ) { valueMs ->
            KiboPrefs.setBackspaceCharSpeedMs(this, valueMs)
        })

        card.addView(divider())

        val wordSpeedSlider = createPrecisionSliderRow(
            title = "Backspace word speed",
            subtitle = "Interval between word deletions when holding or swiping",
            min = KiboPrefs.MIN_WORD_DELETE_MS,
            max = KiboPrefs.MAX_WORD_DELETE_MS,
            initial = KiboPrefs.getBackspaceWordSpeedMs(this)
        ) { valueMs ->
            KiboPrefs.setBackspaceWordSpeedMs(this, valueMs)
        }

        val initialWordDelete = KiboPrefs.isBackspaceByWordEnabled(this)
        setSliderGroupEnabled(wordSpeedSlider, initialWordDelete)

        card.addView(createSwitchRow(
            title = "Backspace by word",
            subtitle = "Delete whole words on long-press escalation or leftward swipe",
            initialValue = initialWordDelete
        ) { checked ->
            KiboPrefs.setBackspaceByWordEnabled(this, checked)
            setSliderGroupEnabled(wordSpeedSlider, checked)
        })

        card.addView(divider())
        card.addView(wordSpeedSlider)

        container.addView(card)

        container.addView(EditText(this).apply {
            hint = "Tap here to test Kibo..."
            background = roundedBox(getColor(R.color.key_bg), 14)
            setTextColor(getColor(R.color.key_text))
            setHintTextColor(getColor(R.color.key_text) and 0x80FFFFFF.toInt())
            val p = dp(16)
            setPadding(p, p, p, p)
            minLines = 3
            gravity = Gravity.TOP or Gravity.START
        })

        root.addView(container)
        setContentView(root)
    }

    private fun setSliderGroupEnabled(group: LinearLayout, enabled: Boolean) {
        group.alpha = if (enabled) 1f else 0.45f
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            child.isEnabled = enabled
            if (child is LinearLayout) {
                for (j in 0 until child.childCount) {
                    child.getChildAt(j).isEnabled = enabled
                }
            }
        }
    }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(getColor(R.color.key_text))
        alpha = 0.12f
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(1)
        ).apply {
            topMargin = dp(14)
            bottomMargin = dp(14)
        }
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

    private fun createPrecisionSliderRow(
        title: String,
        subtitle: String,
        min: Int,
        max: Int,
        initial: Int,
        onValueChanged: (Int) -> Unit
    ): LinearLayout {
        var current = initial.coerceIn(min, max)

        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        header.addView(TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.key_text))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })

        val valueText = TextView(this).apply {
            text = "$current ms"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.key_enter_bg))
        }
        header.addView(valueText)
        wrapper.addView(header)

        wrapper.addView(TextView(this).apply {
            text = subtitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(getColor(R.color.key_text))
            alpha = 0.7f
            setPadding(0, dp(2), 0, dp(8))
        })

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val seekBar = SeekBar(this).apply {
            this.max = max - min
            progress = current - min
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(6)
                marginEnd = dp(6)
            }
            // Prevent parent ScrollView from stealing horizontal slider drags.
            setOnTouchListener { v, event ->
                if (event.action == MotionEvent.ACTION_DOWN || event.action == MotionEvent.ACTION_MOVE) {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                }
                false
            }
        }

        fun updateValue(newVal: Int) {
            val clamped = newVal.coerceIn(min, max)
            if (clamped != current) {
                current = clamped
                valueText.text = "$current ms"
                seekBar.progress = current - min
                onValueChanged(current)
            }
        }

        val decBtn = createStepButton("<") { updateValue(current - 1) }
        val incBtn = createStepButton(">") { updateValue(current + 1) }

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val v = min + progress
                    if (v != current) {
                        current = v
                        valueText.text = "$current ms"
                        onValueChanged(current)
                    }
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        controls.addView(decBtn)
        controls.addView(seekBar)
        controls.addView(incBtn)
        wrapper.addView(controls)

        return wrapper
    }

    private fun createStepButton(symbol: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = symbol
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.key_text))
            background = roundedBox(getColor(R.color.key_action_bg), 8)
            setPadding(0, 0, 0, 0)
            minimumWidth = 0
            minimumHeight = 0
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            setOnClickListener { onClick() }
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