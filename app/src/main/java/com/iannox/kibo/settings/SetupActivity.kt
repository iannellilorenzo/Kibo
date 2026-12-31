package com.iannox.kibo.settings

import android.annotation.SuppressLint
import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedDispatcher
import com.iannox.kibo.R
import com.iannox.kibo.keyboard.KeyboardLayouts
import com.iannox.kibo.keyboard.KeyboardSettings
import com.iannox.kibo.themes.OwnThemes
import com.iannox.kibo.themes.ThemeSlot
import com.iannox.kibo.ui.BoxLook
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.MEDIUM_FONT
import com.iannox.kibo.ui.ScreenSettings
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.ToggleChip
import com.iannox.kibo.ui.accentPill
import com.iannox.kibo.ui.chipRow
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.oval
import com.iannox.kibo.ui.padForSystemBarsAndKeyboard
import com.iannox.kibo.ui.paintPage
import com.iannox.kibo.ui.plainPill
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.setBadge
import com.iannox.kibo.ui.smallButton
import com.iannox.kibo.ui.square
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.uiColor
import com.iannox.kibo.ui.withAlpha
import com.iannox.kibo.ui.wrapped
import com.iannox.kibo.words.AndroidLanguages
import com.iannox.kibo.words.ImportedDictionaries
import com.iannox.kibo.words.KiboDictionary
import com.iannox.kibo.words.LanguageSettings
import com.iannox.kibo.words.Languages

/**
 * Welcomes who opens Kibo for the first time, over the settings: turns it on, asks which languages they write in and how it
 * should look. Any of it can be skipped, and all of it is in the settings too.
 */
internal class SetupActivity : Activity() {
    private enum class Step { WELCOME, KEYBOARD, LANGUAGES, LOOK }

    private var step = Step.WELCOME
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var dots: LinearLayout
    private lateinit var skip: View
    private lateinit var next: TextView
    /** The two that make Kibo the keyboard in use, while they are on screen. */
    private var keyboardSteps: LinearLayout? = null
    private var wasOn = false
    /** Shows the languages step as it is now, while it is on screen. */
    private var onDictionaryAdded: (() -> Unit)? = null
    private lateinit var screenLook: BoxLook

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        screenLook = BoxLook.ofScreens(this)
        if (savedInstanceState != null) step = Step.entries[savedInstanceState.getInt(STATE_STEP)]
        // Who only sees the steps again may write in the language Kibo came with, and never have picked it.
        else if (isWanted(this)) phoneLanguage(this)?.let { LanguageSettings.startFrom(this, it) }
        content = column {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        dots = row { gravity = Gravity.CENTER }
        skip = plainPill(getString(R.string.setup_skip), ::end)
        next = accentPill(getString(R.string.setup_next), ::goOn)
        setContentView(column {
            paintPage()
            padForSystemBarsAndKeyboard()
            addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
            addView(row {
                setPadding(dp(20), dp(8), dp(20), dp(16))
                // As wide as each other, for the dots to be in the middle.
                addView(row { addView(skip) }, stretched())
                addView(dots, wrapped())
                addView(row {
                    gravity = Gravity.END
                    addView(next)
                }, stretched())
            }, fullWidth())
        })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, ::goBack)
        }
        show(step, forward = null)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_STEP, step.ordinal)
    }

    // Android 12 path: OnBackInvokedCallback needs API 33.
    @SuppressLint("GestureBackNavigation", "MissingSuperCall")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = goBack()

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The input method picker is a dialog: closing it refocuses this window without onResume.
        if (!hasFocus || keyboardSteps == null) return
        fillKeyboardSteps()
        val state = KeyboardState.of(this)
        // Back from turning it on, there is only this left.
        if (state.isOn && !wasOn && !state.isInUse) {
            // Android turns it down for a window whose focus it has yet to hear of.
            content.postDelayed({ if (hasWindowFocus()) getSystemService(InputMethodManager::class.java).showInputMethodPicker() }, 300)
        }
        wasOn = state.isOn
    }

    private fun goOn() {
        val after = Step.entries.getOrNull(step.ordinal + 1) ?: return end()
        show(after, forward = true)
    }

    private fun goBack() {
        val before = Step.entries.getOrNull(step.ordinal - 1) ?: return end()
        show(before, forward = false)
    }

    /** Skipped or not, it does not come up by itself again. */
    private fun end() {
        ScreenSettings.SETUP_DONE.set(this, true)
        finish()
    }

    private fun show(step: Step, forward: Boolean?) {
        this.step = step
        keyboardSteps = null
        onDictionaryAdded = null
        content.removeAllViews()
        when (step) {
            Step.WELCOME -> content.addWelcome()
            Step.KEYBOARD -> content.addKeyboard()
            Step.LANGUAGES -> content.addLanguages()
            Step.LOOK -> content.addLook()
        }
        scroll.scrollTo(0, 0)
        val isLast = step == Step.entries.last()
        // Its place stays, for the dots not to move.
        skip.visibility = if (isLast) View.INVISIBLE else View.VISIBLE
        next.text = getString(if (isLast) R.string.setup_start else R.string.setup_next)
        showDots()
        if (forward == null) return
        content.animate().cancel()
        content.alpha = 0f
        content.translationX = dp(if (forward) 32 else -32).toFloat()
        content.animate().alpha(1f).translationX(0f).setDuration(220).start()
    }

    private fun showDots() {
        dots.removeAllViews()
        dots.contentDescription = getString(R.string.setup_step, step.ordinal + 1, Step.entries.size)
        val accent = uiColor(R.color.key_enter_bg)
        for (one in Step.entries) dots.addView(View(this).apply {
            background = oval(if (one == step) accent else withAlpha(accent, 0x40))
        }, square(dp(8)).apply { setMargins(dp(4), 0, dp(4), 0) })
    }

    private fun LinearLayout.addTitle(title: Int, about: Int) {
        addView(textView(getString(title), 28f, Typeface.create("sans-serif", Typeface.NORMAL)))
        addView(textView(getString(about), 15f) {
            alpha = 0.8f
            setPadding(0, dp(8), 0, dp(20))
        })
    }

    private fun LinearLayout.addWelcome() {
        addView(ImageView(context).apply { setImageDrawable(getDrawable(AppIcon.current(context).image)) }, square(dp(88)).apply { bottomMargin = dp(20) })
        addTitle(R.string.setup_welcome, R.string.setup_welcome_desc)
        addPoint(R.drawable.ic_set_gesture, R.string.setup_point_writing)
        addPoint(R.drawable.ic_tb_incognito, R.string.setup_point_privacy)
        addPoint(R.drawable.ic_set_palette, R.string.setup_point_look)
        addView(smallButton(getString(R.string.setup_has_backup)) {
            setResult(RESULT_OK, Intent().putExtra(EXTRA_PAGE, R.string.backup_title))
            end()
        }, wrapped().apply { topMargin = dp(16) })
    }

    private fun LinearLayout.addPoint(icon: Int, text: Int) = addView(row {
        setPadding(0, dp(8), 0, dp(8))
        val accent = uiColor(R.color.key_enter_bg)
        addView(ImageView(context).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(accent)
            setPadding(dp(9), dp(9), dp(9), dp(9))
            setBadge(withAlpha(accent, 0x26))
        }, square(dp(40)).apply { marginEnd = dp(16) })
        addView(textView(getString(text), 15f), stretched())
    })

    private fun LinearLayout.addKeyboard() {
        addTitle(R.string.setup_keyboard, R.string.setup_keyboard_desc)
        keyboardSteps = column {
            background = roundedBox(uiColor(R.color.key_bg), 24)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }.also { addView(it, fullWidth()) }
        wasOn = KeyboardState.of(context).isOn
        fillKeyboardSteps()
    }

    private fun fillKeyboardSteps() = keyboardSteps?.run {
        removeAllViews()
        addSetupSteps(KeyboardState.of(context))
    }

    private fun LinearLayout.addLanguages() {
        addTitle(R.string.setup_languages, R.string.setup_languages_desc)
        val picked = LanguageSettings.getWritingLanguages(context).toMutableSet()
        val dictionaries = column {
            setPadding(0, dp(14), 0, 0)
            // Room for all of them, for the languages not to move away from the finger.
            minimumHeight = dp(210)
        }
        val names = textView("", 16f) { setPadding(0, dp(14), 0, 0) }
        fun showPicked() {
            names.text = picked.sortedBy(Languages.SUPPORTED::indexOf).joinToString(transform = KeyboardLayouts::spaceLabel)
            dictionaries.showDictionaries(picked)
        }
        val chips = Languages.SUPPORTED.map { language ->
            ToggleChip(context, language, KeyboardLayouts.spaceLabel(language), isOn = { language in picked }, toggle = {
                // One has to stay.
                if (language !in picked) picked += language else if (picked.size > 1) picked -= language
                LanguageSettings.writeIn(context, picked)
                showPicked()
            })
        }
        showPicked()
        onDictionaryAdded = ::showPicked
        addView(chipRow(chips, perRow = chips.size))
        addView(names)
        addView(dictionaries)
        if (!AndroidLanguages.CAN_TURN_ON) addView(smallButton(getString(R.string.setup_languages_android)) {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SUBTYPE_SETTINGS))
        }, wrapped().apply { topMargin = dp(14) })
    }

    /** For the [picked] languages Kibo has no words of: the browser gets the dictionary, and then it has to be handed to Kibo. */
    private fun LinearLayout.showDictionaries(picked: Set<String>) {
        removeAllViews()
        val wanted = KiboDictionary.LANGUAGES.filter { it in picked }
        if (wanted.isEmpty()) return
        val here = ImportedDictionaries.list(context).filter { it.enabled }.flatMapTo(HashSet()) { it.languages }
        if (!here.containsAll(wanted)) addView(textView(getString(R.string.setup_dictionaries), 13f) {
            alpha = 0.7f
            setPadding(0, 0, 0, dp(6))
        })
        for (language in wanted) addView(row {
            setPadding(0, dp(4), 0, dp(4))
            val name = KeyboardLayouts.spaceLabel(language)
            addView(textView(if (language in here) getString(R.string.setup_dictionary_here, name) else name, 15f, MEDIUM_FONT), stretched())
            if (language in here) return@row
            fun addButton(label: Int, description: Int, onClick: () -> Unit) = addView(smallButton(getString(label), onClick).apply {
                contentDescription = getString(description, name)
            }, wrapped().apply { marginStart = dp(8) })
            addButton(R.string.setup_dictionary_download, R.string.setup_dictionary_download_desc) { downloadDictionary(language) }
            @Suppress("DEPRECATION")
            addButton(R.string.setup_dictionary_open, R.string.setup_dictionary_open_desc) {
                startActivityForResult(pickDownload(), REQ_DICTIONARY + Languages.SUPPORTED.indexOf(language))
            }
        }, fullWidth())
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val language = Languages.SUPPORTED.getOrNull(requestCode - REQ_DICTIONARY) ?: return
        val uri = data?.data?.takeIf { resultCode == RESULT_OK } ?: return
        readDictionary(uri) { file ->
            // One of Kibo's knows its own, whichever row it was opened from. The row says it is there, and a notice would be over the way on.
            importDictionary(file, setOf(if (file.isKibo) file.language else language), tellsOfSuccess = false) { onDictionaryAdded?.invoke() }
        }
    }

    private fun LinearLayout.addLook() {
        addTitle(R.string.setup_look, R.string.setup_look_desc)
        val preview = KeyboardPreviewView(context)
        val styles = column { setPadding(0, dp(12), 0, 0) }
        fun showStyles() {
            styles.removeAllViews()
            styleCells(BoxLook.ofKeys(context), keySampleColors(), heightDp = 84) { style ->
                val own = OwnThemes.active(context, ThemeSlot.current(context))
                if (own?.look != null) OwnThemes.change(context, own.id) { copy(look = look?.copy(style = style)) }
                else KeyboardSettings.KEY_STYLE.set(context, style.ordinal)
                // These screens follow the keys, unless told otherwise.
                if (BoxLook.ofScreens(context) != screenLook) return@styleCells recreate()
                preview.refresh()
                showStyles()
            }.forEach(styles::addView)
        }
        showStyles()
        val slot = ThemeSlot.current(context)
        addView(preview, fullWidth().apply { bottomMargin = dp(16) })
        addView(choiceButtons(builtInThemes(), initial = slot.mode.get(context), radiusDp = 20) {
            slot.mode.set(context, it)
            preview.refresh()
            showStyles()
        })
        addView(styles)
    }

    companion object {
        /** In its result: the page of the settings to go on from. */
        const val EXTRA_PAGE = "page"
        private const val STATE_STEP = "step"
        /** And the ones after it, one for each language. */
        private const val REQ_DICTIONARY = 100

        /** Whether whoever opens the settings is new here: not if they have been using Kibo since before there was a welcome. */
        fun isWanted(context: Context): Boolean {
            if (ScreenSettings.SETUP_DONE.get(context)) return false
            val app = context.packageManager.getPackageInfo(context.packageName, 0)
            return app.firstInstallTime == app.lastUpdateTime || !KeyboardState.of(context).isOn
        }

        /** The first one Kibo writes in. Not that of this app, which may be made to speak another: Android 13 gives that to its resources too. */
        private fun phoneLanguage(context: Context): String? {
            val all = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) context.getSystemService(LocaleManager::class.java).systemLocales
            else Resources.getSystem().configuration.locales
            return (0 until all.size()).firstNotNullOfOrNull { Languages.supported(all[it].language) }
        }
    }
}
