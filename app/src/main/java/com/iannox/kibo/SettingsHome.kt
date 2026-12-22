package com.iannox.kibo

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

internal fun SettingsActivity.addTitle(container: LinearLayout) {
    val titleRow = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(12), dp(4), 0)
    }

    titleRow.addView(TextView(this).apply {
        text = "Kibo"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 36f)
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        setTextColor(uiColor(R.color.key_text))
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    })

    titleRow.addView(TextView(this).apply {
        text = "v${resolveVersionName()}"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(uiColor(R.color.key_enter_bg))
        background = roundedBox(withAlpha(uiColor(R.color.key_enter_bg), 0x26), 12)
        setPadding(dp(12), dp(5), dp(12), dp(5))
    })
    container.addView(titleRow)

    container.addView(TextView(this).apply {
        text = getString(R.string.tagline)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(uiColor(R.color.key_text))
        alpha = 0.7f
        setPadding(dp(4), dp(2), dp(4), dp(16))
    })
}

private fun SettingsActivity.resolveVersionName(): String =
    try {
        packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
    } catch (_: Exception) {
        ""
    }

/** The steps that make Kibo the keyboard in use, and a line that says so once they are done. */
internal fun SettingsActivity.refreshSetupCard(card: LinearLayout) {
    val imm = getSystemService(InputMethodManager::class.java)
    val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
    val selected = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        ?.startsWith("$packageName/") == true
    card.removeAllViews()
    val accent = uiColor(R.color.key_enter_bg)
    if (enabled && selected) {
        card.background = roundedBox(withAlpha(accent, 0x1F), 20)
        card.setPadding(dp(16), dp(12), dp(16), dp(12))
        card.addView(TextView(this).apply {
            text = getString(R.string.kibo_active)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(accent)
        })
        return
    }
    card.background = roundedBox(uiColor(R.color.key_bg), 24)
    card.setPadding(dp(18), dp(16), dp(18), dp(10))
    card.addView(cardTitle(getString(R.string.get_started)).apply {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(4) }
    })
    card.addView(createSetupStep(1, getString(R.string.enable_kibo), getString(R.string.enable_kibo_desc), enabled) {
        startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
    })
    card.addView(createSetupStep(2, getString(R.string.switch_to_kibo), getString(R.string.switch_to_kibo_desc), selected) {
        imm.showInputMethodPicker()
    })
}

private fun SettingsActivity.createSetupStep(number: Int, title: String, subtitle: String, done: Boolean, onClick: () -> Unit) =
    LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(10), dp(8), dp(10))
        val accent = uiColor(R.color.key_enter_bg)
        addView(TextView(this@createSetupStep).apply {
            text = if (done) "\u2713" else "$number"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (done) accent else uiColor(R.color.key_enter_text))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (done) withAlpha(accent, 0x26) else accent)
            }
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(14) }
        })
        addView(LinearLayout(this@createSetupStep).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(subsectionTitle(title))
            addView(subsectionSubtitle(if (done) getString(R.string.done) else subtitle).apply { setPadding(0, dp(2), 0, 0) })
        })
        if (!done) {
            addView(TextView(this@createSetupStep).apply {
                text = "\u203A"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
                setTextColor(accent)
            })
            background = rippleBackground(16)
            setOnClickListener { onClick() }
        } else {
            alpha = 0.75f
        }
    }

internal fun SettingsActivity.createSettingsSearchBar(onQuery: (String) -> Unit): EditText = EditText(this).apply {
    hint = getString(R.string.search_settings)
    setCompoundDrawablesRelativeWithIntrinsicBounds(
        getDrawable(R.drawable.ic_set_search)?.mutate()?.apply { setTint(withAlpha(uiColor(R.color.key_text), 0xB3)) },
        null, null, null
    )
    compoundDrawablePadding = dp(12)
    setTextColor(uiColor(R.color.key_text))
    setHintTextColor(withAlpha(uiColor(R.color.key_text), 0x80))
    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
    isSingleLine = true
    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
    background = roundedBox(uiColor(R.color.key_bg), 28)
    setPadding(dp(18), dp(14), dp(18), dp(14))
    layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(16) }
    addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) = onQuery(s?.toString().orEmpty())
    })
}

/** The home page's list of pages, one rounded group, as in Android's own settings. */
internal fun SettingsActivity.createCategoryList(sections: List<SettingsSection>, onOpen: (SettingsSection) -> Unit): View {
    val list = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(16) }
    }
    val accent = uiColor(R.color.key_enter_bg)
    val onSurface = uiColor(R.color.key_text)
    for ((i, section) in sections.withIndex()) {
        val top = if (i == 0) 26 else 6
        val bottom = if (i == sections.lastIndex) 26 else 6
        list.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(76)
            setPadding(dp(16), dp(12), dp(12), dp(12))
            background = rippleBackground(top, uiColor(R.color.key_bg), bottom)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { if (i > 0) topMargin = dp(2) }
            addView(ImageView(this@createCategoryList).apply {
                setImageResource(section.icon)
                imageTintList = ColorStateList.valueOf(accent)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(withAlpha(accent, 0x26))
                }
                setPadding(dp(10), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(16) }
            })
            addView(LinearLayout(this@createCategoryList).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@createCategoryList).apply {
                    text = getString(section.title)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f)
                    typeface = mediumFont
                    setTextColor(onSurface)
                })
                addView(TextView(this@createCategoryList).apply {
                    text = getString(section.summary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    setTextColor(withAlpha(onSurface, 0xB3))
                    setPadding(0, dp(2), 0, 0)
                })
            })
            addView(ImageView(this@createCategoryList).apply {
                setImageResource(R.drawable.ic_set_chevron)
                imageTintList = ColorStateList.valueOf(withAlpha(onSurface, 0x80))
            })
            contentDescription = getString(R.string.page_content_description, getString(section.title), getString(section.summary))
            setOnClickListener { onOpen(section) }
        })
    }
    return list
}

/** Always at the bottom: a field to try the keyboard in, and a button that empties it. */
internal fun SettingsActivity.createTestFooter(): LinearLayout {
    val onSurface = uiColor(R.color.key_text)
    // A 1dp line above the bar: the surface below shows through the layer's top inset.
    val stickyFooter = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = LayerDrawable(arrayOf(
            roundedBox(withAlpha(onSurface, 0x1F), 0),
            roundedBox(uiColor(R.color.key_bg), 0)
        )).apply { setLayerInset(1, 0, dp(1), 0, 0) }
        elevation = dp(6).toFloat()
        setPadding(dp(16), dp(10), dp(16), dp(10))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }

    val testInput = EditText(this).apply {
        hint = getString(R.string.test_kibo_here)
        setTextColor(onSurface)
        setHintTextColor(withAlpha(onSurface, 0x99))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        maxLines = 2
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        background = roundedBox(uiColor(R.color.kb_background), 24)
        setPadding(dp(18), dp(12), dp(18), dp(12))
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            .apply { marginEnd = dp(10) }
    }

    val clearBtn = ImageView(this).apply {
        setImageResource(R.drawable.ic_set_close)
        imageTintList = ColorStateList.valueOf(uiColor(R.color.key_enter_text))
        scaleType = ImageView.ScaleType.CENTER
        background = rippleBackground(24, uiColor(R.color.key_enter_bg))
        contentDescription = getString(R.string.clear)
        layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
        setOnClickListener { testInput.setText("") }
    }

    stickyFooter.addView(testInput)
    stickyFooter.addView(clearBtn)
    return stickyFooter
}
