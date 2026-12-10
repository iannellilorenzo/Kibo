package com.iannox.kibo

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.iannox.kibo.learning.FuzzyMatcher
import com.iannox.kibo.learning.GlideSampleRecorder
import com.iannox.kibo.learning.LearnedVocabulary

class SettingsActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        SettingsTheme.applyTo(this, newBase)
    }

    companion object {
        internal const val REQ_IMPORT_DICT = 204
        internal const val REQ_IMPORT_PERSONAL = 205
        internal const val REQ_EXPORT_GLIDE_SAMPLES = 206
        private const val REQ_EXPORT_SETTINGS = 207
        private const val REQ_IMPORT_SETTINGS = 208
        private const val REQUEST_MEDIA_PERMISSION = 209

        internal const val DIVIDER_TAG = "divider"
        private const val BACK_TAG = "back"
        private const val STATE_PAGE = "page"
        /** The title of the page to open on, as the keyboard asks for one. */
        const val EXTRA_PAGE = "open_page"
        const val PAGE_TOOLBAR = "Command toolbar"
        // Material 3's "emphasized decelerate": quick to start, long to settle.
        private val EMPHASIZED_DECELERATE = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
        private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")

        internal val PRESET_SWATCH_COLORS = intArrayOf(
            0xFF4F8EF7.toInt(), // Cobalt Blue
            0xFF10B981.toInt(), // Emerald
            0xFFF59E0B.toInt(), // Amber
            0xFFEF4444.toInt(), // Coral Red
            0xFFA855F7.toInt(), // Violet
            0xFFEC4899.toInt(), // Rose
            0xFF06B6D4.toInt()  // Cyan
        )

        internal val DARK_SWATCH_COLORS = intArrayOf(
            0xFF000000.toInt(),
            KiboPrefs.DEFAULT_EMOJI_ABC_COLOR,
            0xFF2D2F33.toInt(),
            0xFF3C4043.toInt(),
            0xFF5F6368.toInt()
        )
    }

    /**
     * A settings page: listed on the home page with [icon] and [summary], opened alone, and
     * filtered row by row through the children of [body] by the search.
     */
    private class Section(val title: String, val icon: Int, val summary: String, val card: View, val body: ViewGroup)

    private val sections = ArrayList<Section>()
    // Visibility each view had before the search hid it, restored when the query changes.
    internal val hiddenBySearch = HashMap<View, Int>()
    private var scrollRoot: ScrollView? = null
    private var setupCard: LinearLayout? = null
    private var searchBar: EditText? = null
    private var categoryList: View? = null
    // The header, setup card, search bar and category list: the home page around the pages.
    private var homeViews: List<View> = emptyList()
    private var openSection: Section? = null
    private var homeScrollY = 0
    // Registered only while a page or search is open, so Back leaves the app from the home page.
    private var backToHome: OnBackInvokedCallback? = null

    private val keyboardPreviews = ArrayList<KeyboardPreviewView>()
    // Tap rows restate a saved pick, which a dialog or the preview may change.
    internal val tapRowRefreshers = ArrayList<() -> Unit>()
    // Export choices wait here while the system file picker is open.
    private var exportPersonalWords = true
    private var exportDictionaries = true
    private var openCardMenu: PopupWindow? = null
    // Pickers whose colors follow the theme, filled in as their cards are built.
    internal val themeDependentRefreshers = ArrayList<() -> Unit>()

    // Any saved change may restyle the keyboard; redrawing the sketches is cheap.
    private val previewRefresher = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        for (preview in keyboardPreviews) preview.refresh()
        for (refresh in tapRowRefreshers) refresh()
    }

    internal var importedDictsListContainer: LinearLayout? = null
    internal var personalWordsListContainer: LinearLayout? = null
    internal var learnedWordsButton: Button? = null
    internal var glideSamplesSubtitle: TextView? = null
    internal var glideRecordingSwitch: CompoundButton? = null
    internal var refreshGlideTuning: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Hide redundant system ActionBar so the custom Kibo header sits flush at the top
        actionBar?.hide()

        if (intent?.getBooleanExtra("request_media_permission", false) == true &&
            !ClipboardHistory.hasScreenshotReadPermission(this)
        ) {
            requestPermissions(arrayOf(ClipboardHistory.screenshotReadPermission), REQUEST_MEDIA_PERMISSION)
        }

        KiboPrefs.syncToRust(this)
        // The diagnostics read the engine, which the keyboard may not have filled in this process yet.
        KiboDictionaryLoader.ensureLoadedAsync(this)

        val root = ScrollView(this).apply {
            setBackgroundColor(uiColor(R.color.kb_background))
            isFillViewport = true
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val hPad = dp(16)
            setPadding(hPad, dp(12), hPad, dp(16))
        }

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
            text = "Your keyboard, offline and on your terms"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(uiColor(R.color.key_text))
            alpha = 0.7f
            setPadding(dp(4), dp(2), dp(4), dp(16))
        })

        setupCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }.also { container.addView(it) }
        refreshSetupCard()

        container.addView(createSettingsSearchBar().also { searchBar = it })
        val categoriesIndex = container.childCount

        container.addView(createAppearanceCard())
        container.addView(createToolbarCustomizationCard())
        container.addView(createClipboardCard())
        container.addView(createLayoutCard())
        container.addView(createCorrectionCard())
        container.addView(createDictionariesCard())
        container.addView(createGlideCard())
        container.addView(createFeedbackCard())
        container.addView(createBackupCard())
        container.addView(createCategoryList().also { categoryList = it }, categoriesIndex)
        homeViews = (0..categoriesIndex).map(container::getChildAt)
        scrollRoot = root
        root.addView(container)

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
            hint = "Test Kibo here\u2026"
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
            contentDescription = "Clear"
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener { testInput.setText("") }
        }

        stickyFooter.addView(testInput)
        stickyFooter.addView(clearBtn)

        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isFocusableInTouchMode = true
            setBackgroundColor(uiColor(R.color.kb_background))
            layoutParams = android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT
            )
            addView(root)
            addView(stickyFooter)
        }

        // Keep sticky footer above navigation bar when closed and docked above Kibo when open
        rootLayout.setOnApplyWindowInsetsListener { v, insets ->
            val sysBars = insets.getInsets(
                WindowInsets.Type.systemBars() or
                        WindowInsets.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsets.Type.ime())
            v.setPadding(
                sysBars.left,
                sysBars.top,
                sysBars.right,
                maxOf(sysBars.bottom, ime.bottom)
            )
            insets
        }

        setContentView(rootLayout)
        KiboPrefs.registerChangeListener(this, previewRefresher)
        rootLayout.requestApplyInsets()
        // A reset or an import recreates the activity: stay on the page it happened on, even home.
        val page = if (savedInstanceState == null) {
            intent?.getStringExtra(EXTRA_PAGE)
        } else {
            savedInstanceState.getString(STATE_PAGE)
        }
        showPage(sections.find { it.title == page }, animate = false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openPage(intent.getStringExtra(EXTRA_PAGE) ?: return)
    }

    // A search keeps rows hidden on every card, the page opened included.
    private fun openPage(title: String) {
        if (isSearching()) searchBar?.setText("")
        sections.find { it.title == title }?.let { showPage(it) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PAGE, openSection?.title)
    }

    /** Shows [section] alone, or the home page with every category for null. */
    private fun showPage(section: Section?, animate: Boolean = true) {
        val scroll = scrollRoot
        if (openSection == null && section != null) homeScrollY = scroll?.scrollY ?: 0
        if (animate && section !== openSection) {
            // A page comes in from the right; home comes back from the left.
            scroll?.getChildAt(0)?.let { content ->
                content.animate().cancel()
                content.alpha = 0f
                content.translationX = dp(if (section != null) 32 else -32).toFloat()
                content.animate().alpha(1f).translationX(0f)
                    .setDuration(260)
                    .setInterpolator(EMPHASIZED_DECELERATE)
                    .start()
            }
        }
        openSection = section
        val home = section == null
        for (view in homeViews) view.visibility = if (home) View.VISIBLE else View.GONE
        for (s in sections) {
            s.card.visibility = if (s === section) View.VISIBLE else View.GONE
            s.card.findViewWithTag<View>(BACK_TAG)?.visibility = if (home) View.GONE else View.VISIBLE
        }
        setBackToHome(!home)
        scroll?.post { scroll.scrollTo(0, if (home) homeScrollY else 0) }
    }

    private fun isSearching() = !searchBar?.text.isNullOrBlank()

    private fun goHome() {
        if (isSearching()) searchBar?.setText("") else showPage(null)
    }

    private fun setBackToHome(enabled: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val registered = backToHome
        if (enabled && registered == null) {
            backToHome = createBackCallback().also {
                onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it)
            }
        } else if (!enabled && registered != null) {
            onBackInvokedDispatcher.unregisterOnBackInvokedCallback(registered)
            backToHome = null
        }
    }

    /** On Android 14+ the page follows the back gesture before it lets go, as system pages do. */
    private fun createBackCallback(): OnBackInvokedCallback {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return OnBackInvokedCallback { goHome() }
        return object : OnBackAnimationCallback {
            private fun content() = scrollRoot?.getChildAt(0)

            override fun onBackProgressed(backEvent: BackEvent) {
                val direction = if (backEvent.swipeEdge == BackEvent.EDGE_RIGHT) -1 else 1
                content()?.apply {
                    translationX = direction * backEvent.progress * dp(48)
                    alpha = 1f - 0.4f * backEvent.progress
                }
            }

            override fun onBackCancelled() {
                content()?.animate()?.translationX(0f)?.alpha(1f)?.setDuration(150)?.start()
            }

            override fun onBackInvoked() = goHome()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Android 12 path: OnBackInvokedCallback needs API 33.
        if (openSection != null || isSearching()) goHome() else super.onBackPressed()
    }

    private fun noticeSaved(ok: Boolean, done: String) =
        if (ok) showNotice(done, NoticeTone.SUCCESS)
        else showNotice("The file could not be written. Try another folder.", NoticeTone.ERROR, title = "Not saved")

    // Android 13 and later confirm every copy themselves; a second message would only repeat it.
    internal fun noticeCopied(message: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) showNotice(message, NoticeTone.SUCCESS)
    }

    override fun onResume() {
        super.onResume()
        learnedWordsButton?.text = "Manage learned and removed words (${LearnedVocabulary.entries(this).size})"
        refreshSetupCard()
        // The recordings file runs to megabytes: counting it here would stall the screen.
        refreshGlideTuning?.invoke()
        // The keyboard counts .dict files imported before 0.11.0 the first time it loads them.
        refreshImportedDictionariesList()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_MEDIA_PERMISSION || grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) return
        // Once denied for good, Android answers without a dialog: the keyboard's button would look dead.
        if (!shouldShowRequestPermissionRationale(ClipboardHistory.screenshotReadPermission)) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }

    override fun onDestroy() {
        KiboPrefs.unregisterChangeListener(this, previewRefresher)
        openCardMenu?.dismiss()
        super.onDestroy()
    }

    private fun onSettingsImported(result: KiboPrefs.ImportResult?) {
        if (isDestroyed) return
        if (result == null) {
            showNotice("This file is not a Kibo settings backup, so nothing was changed.", NoticeTone.ERROR, title = "Can't import")
            return
        }
        KiboPrefs.syncToRust(this)
        KiboDictionaryLoader.reloadAllAsync(this)
        val summary = buildList {
            add("${result.settings} settings")
            if (result.personalWords > 0) add("${result.personalWords} personal words")
            if (result.dictionaries > 0) add("${result.dictionaries} dictionaries")
        }.joinToString(", ")
        showNotice("Imported $summary", NoticeTone.SUCCESS)
        // Every row was built from the old values.
        recreate()
    }

    private fun createKeyboardPreview(): KeyboardPreviewView = KeyboardPreviewView(this).apply {
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(14) }
        contentDescription = "Keyboard preview. Tap a letter to pick its corner character, or the toolbar to customize it."
        onLetterTap = ::pickCornerCharFromPreview
        onToolbarTap = { openPage(PAGE_TOOLBAR) }
        keyboardPreviews.add(this)
    }

    internal fun createPlainCard(title: String, icon: Int, summary: String, body: LinearLayout): View {
        val card = createCardContainer()
        card.addView(createCardHeader().apply { addView(cardTitle(title)) })
        card.addView(body)
        addSection(title, icon, summary, card, body)
        return card
    }

    private fun createBackupCard(): View {
        val body = verticalBody()
        body.addView(subsectionSubtitle(
            "Save theme, key style, layouts, toolbar and typing settings to a file, or load them on " +
                "another phone. You choose whether your personal and imported dictionaries come along; " +
                "learned words and the clipboard always stay out."
        ))
        body.addView(createActionButton("Export settings") {
            val choices = booleanArrayOf(true, true)
            android.app.AlertDialog.Builder(this)
                .setTitle("Also include")
                .setMultiChoiceItems(
                    arrayOf("Personal dictionary and shortcuts", "Imported dictionaries"),
                    choices
                ) { _, which, isChecked -> choices[which] = isChecked }
                .setPositiveButton("Choose file") { _, _ ->
                    exportPersonalWords = choices[0]
                    exportDictionaries = choices[1]
                    val picker = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "application/json"
                        putExtra(Intent.EXTRA_TITLE, "kibo_settings.json")
                    }
                    @Suppress("DEPRECATION")
                    startActivityForResult(picker, REQ_EXPORT_SETTINGS)
                }
                .setNegativeButton("Cancel", null)
                .showStyled()
        })
        body.addView(createActionButton("Import settings") {
            val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                // Some file managers report .json as text/plain or octet-stream.
                type = "*/*"
            }
            @Suppress("DEPRECATION")
            startActivityForResult(picker, REQ_IMPORT_SETTINGS)
        })
        return createPlainCard("Backup & restore", R.drawable.ic_set_backup, "Move your settings to another phone", body)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The input method picker is a dialog: closing it refocuses this window without onResume.
        if (hasFocus) refreshSetupCard()
    }

    private fun refreshSetupCard() {
        val card = setupCard ?: return
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val selected = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.startsWith("$packageName/") == true
        card.removeAllViews()
        val accent = uiColor(R.color.key_enter_bg)
        if (enabled && selected) {
            card.background = roundedBox(withAlpha(accent, 0x1F), 20)
            card.setPadding(dp(16), dp(12), dp(16), dp(12))
            card.addView(TextView(this).apply {
                text = "\u2713  Kibo is your active keyboard"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(accent)
            })
            return
        }
        card.background = roundedBox(uiColor(R.color.key_bg), 24)
        card.setPadding(dp(18), dp(16), dp(18), dp(10))
        card.addView(cardTitle("Get started").apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(4) }
        })
        card.addView(createSetupStep(1, "Enable Kibo", "Turn it on in the system keyboard list", enabled) {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        })
        card.addView(createSetupStep(2, "Switch to Kibo", "Make it the keyboard you type with", selected) {
            imm.showInputMethodPicker()
        })
    }

    private fun createSetupStep(number: Int, title: String, subtitle: String, done: Boolean, onClick: () -> Unit) =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(10), dp(8), dp(10))
            val accent = uiColor(R.color.key_enter_bg)
            addView(TextView(this@SettingsActivity).apply {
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
            addView(LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(subsectionTitle(title))
                addView(subsectionSubtitle(if (done) "Done" else subtitle).apply { setPadding(0, dp(2), 0, 0) })
            })
            if (!done) {
                addView(TextView(this@SettingsActivity).apply {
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

    private fun createSettingsSearchBar(): EditText = EditText(this).apply {
        hint = "Search settings"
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
            override fun afterTextChanged(s: Editable?) = applySettingsSearch(s?.toString().orEmpty())
        })
    }

    /** Hides every row whose text does not contain all query words; a matching card title keeps its card. */
    private fun applySettingsSearch(query: String) {
        for ((view, visibility) in hiddenBySearch) view.visibility = visibility
        hiddenBySearch.clear()
        val tokens = query.split(' ').filter { it.isNotBlank() }.map(FuzzyMatcher::Key)
        if (tokens.isEmpty()) {
            showPage(null)
            return
        }
        categoryList?.visibility = View.GONE
        for (section in sections) section.card.visibility = View.VISIBLE
        setBackToHome(true)

        fun hide(view: View) {
            hiddenBySearch[view] = view.visibility
            view.visibility = View.GONE
        }
        fun matches(text: String): Boolean {
            val words = text.split(NON_WORD).filter { it.isNotEmpty() }.map(FuzzyMatcher::Key)
            // Below 400 FuzzyMatcher only finds scattered letters, too loose for labels.
            return tokens.all { t -> words.any { (FuzzyMatcher.score(t, it) ?: 0) >= 400 } }
        }

        for (section in sections) {
            if (matches(section.title)) continue
            var anyVisible = false
            for (i in 0 until section.body.childCount) {
                val row = section.body.getChildAt(i)
                if (row.visibility == View.GONE) continue
                if (row.tag == DIVIDER_TAG || !matches(collectText(row))) hide(row) else anyVisible = true
            }
            if (!anyVisible) hide(section.card)
        }
        scrollRoot?.scrollTo(0, 0)
    }

    private fun collectText(view: View): String = when (view) {
        is EditText -> view.hint?.toString().orEmpty()
        is TextView -> view.text?.toString().orEmpty()
        is ViewGroup -> (0 until view.childCount).joinToString(" ") { collectText(view.getChildAt(it)) }
        else -> ""
    }

    /** The home page's list of pages, one rounded group, as in Android's own settings. */
    private fun createCategoryList(): View {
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
                addView(ImageView(this@SettingsActivity).apply {
                    setImageResource(section.icon)
                    imageTintList = ColorStateList.valueOf(accent)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(withAlpha(accent, 0x26))
                    }
                    setPadding(dp(10), dp(10), dp(10), dp(10))
                    layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(16) }
                })
                addView(LinearLayout(this@SettingsActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    addView(TextView(this@SettingsActivity).apply {
                        text = section.title
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f)
                        typeface = mediumFont
                        setTextColor(onSurface)
                    })
                    addView(TextView(this@SettingsActivity).apply {
                        text = section.summary
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                        setTextColor(withAlpha(onSurface, 0xB3))
                        setPadding(0, dp(2), 0, 0)
                    })
                })
                addView(ImageView(this@SettingsActivity).apply {
                    setImageResource(R.drawable.ic_set_chevron)
                    imageTintList = ColorStateList.valueOf(withAlpha(onSurface, 0x80))
                })
                contentDescription = "${section.title}: ${section.summary}"
                setOnClickListener { showPage(section) }
            })
        }
        return list
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return

        when (requestCode) {
            // Dictionaries can make the file several MB: encode, decode and copy off the main thread.
            REQ_EXPORT_SETTINGS -> {
                val withWords = exportPersonalWords
                val withDicts = exportDictionaries
                Thread {
                    val ok = try {
                        contentResolver.openOutputStream(uri)?.use {
                            it.write(KiboPrefs.exportSettings(this, withWords, withDicts).toByteArray(Charsets.UTF_8))
                        } != null
                    } catch (_: Exception) {
                        false
                    }
                    runOnUiThread {
                        noticeSaved(ok, "Settings exported")
                    }
                }.start()
            }
            REQ_IMPORT_SETTINGS -> {
                Thread {
                    val json = try {
                        contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                    } catch (_: Exception) {
                        null
                    }
                    val result = json?.let { KiboPrefs.importSettings(this, it) }
                    runOnUiThread { onSettingsImported(result) }
                }.start()
            }
            REQ_EXPORT_GLIDE_SAMPLES -> {
                val ok = try {
                    contentResolver.openOutputStream(uri)?.use { GlideSampleRecorder.exportTo(this, it) } != null
                } catch (_: Exception) {
                    false
                }
                noticeSaved(ok, "Swipes exported")
            }
            REQ_IMPORT_DICT -> {
                val displayName = queryFileDisplayName(uri)
                val bytes = try {
                    contentResolver.openInputStream(uri)?.use { it.readBytes() }
                } catch (_: Exception) {
                    null
                } ?: ByteArray(0)
                // A dictionary tagged with every language mixes them up ("pero" in Italian), so the
                // dialog starts from the one it is for.
                val suggested = setOf(KiboPrefs.dictionaryLanguage(this, bytes))
                showLanguageSelectionDialog("Assign languages to $displayName", suggested) { langs ->
                    val imported = KiboPrefs.importDictionaryBytes(this, bytes, displayName, langs)
                    if (imported != null) {
                        refreshImportedDictionariesList()
                        KiboDictionaryLoader.reloadAllAsync(this)
                        showNotice("${imported.displayName} is ready, with ${imported.wordCount} words.", NoticeTone.SUCCESS, title = "Dictionary imported")
                    } else {
                        val reason = if (displayName.endsWith(".dict", ignoreCase = true)) {
                            "Unsupported .dict: only AOSP main dictionaries (format 2) can be read"
                        } else {
                            "Could not read dictionary file"
                        }
                        showNotice(reason, NoticeTone.ERROR, title = "Couldn't import the dictionary")
                    }
                }
            }
        }
    }

    private fun queryFileDisplayName(uri: android.net.Uri): String {
        try {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) {
                        val name = c.getString(0)
                        if (!name.isNullOrBlank()) return name
                    }
                }
        } catch (_: Throwable) {
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "dictionary.txt"
    }

    private fun resolveVersionName(): String =
        try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "0.9.0"
        } catch (_: Exception) {
            "0.9.0"
        }

    internal fun createLockableGroupCard(
        groupTitle: String,
        icon: Int,
        summary: String,
        body: LinearLayout,
        group: KiboPrefs.SettingsGroup,
        withPreview: Boolean = false,
        onApplyExtraState: (Boolean) -> Unit = {}
    ): LinearLayout {
        var locked = KiboPrefs.isGroupLocked(this, group)
        val card = createCardContainer()
        val header = createCardHeader()
        header.addView(cardTitle(groupTitle))

        lateinit var menu: CardMenu
        fun renderLockState() {
            setViewTreeEnabled(body, !locked)
            onApplyExtraState(locked)
            menu.renderLock(locked)
        }
        menu = CardMenu(
            title = groupTitle,
            previewHost = if (withPreview) body else null,
            isLocked = { locked },
            onToggleLock = {
                locked = !locked
                KiboPrefs.setGroupLocked(this, group, locked)
                renderLockState()
            },
            onReset = {
                KiboPrefs.resetGroup(this, group)
                KiboPrefs.syncToRust(this)
                // Every row on screen was built from the old values.
                recreate()
            }
        )

        renderLockState()
        header.addView(menu.view)
        card.addView(header)
        card.addView(body)
        addSection(groupTitle, icon, summary, card, body)
        return card
    }

    /**
     * A card's header controls: a lock badge while the card is locked (tap to unlock) and a ⋮ menu
     * with the keyboard preview, reset and lock, so the header stays one button wide.
     */
    internal inner class CardMenu(
        private val title: String,
        private val previewHost: LinearLayout?,
        private val isLocked: () -> Boolean,
        private val onToggleLock: () -> Unit,
        private val onReset: () -> Unit
    ) {
        private var preview: KeyboardPreviewView? = null

        private val badge = ImageView(this@SettingsActivity).apply {
            setImageResource(R.drawable.ic_lock_closed)
            scaleType = ImageView.ScaleType.CENTER
            imageTintList = ColorStateList.valueOf(uiColor(R.color.key_enter_text))
            background = roundedBox(uiColor(R.color.key_enter_bg), 16)
            contentDescription = "Unlock $title"
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(4) }
            setOnClickListener { onToggleLock() }
        }

        private val more = TextView(this@SettingsActivity).apply {
            text = "\u22EE"
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiColor(R.color.key_text))
            background = rippleBackground(18)
            contentDescription = "$title options"
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            setOnClickListener { showMenu(it) }
        }

        val view: View = LinearLayout(this@SettingsActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(badge)
            addView(more)
        }

        fun renderLock(locked: Boolean) {
            badge.visibility = if (locked) View.VISIBLE else View.GONE
        }

        // A plain PopupWindow opens noticeably faster than PopupMenu, which inflates a themed list.
        private fun showMenu(anchor: View) {
            val list = LinearLayout(this@SettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            val popup = PopupWindow(
                list,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                true
            ).apply {
                setBackgroundDrawable(roundedBox(uiColor(R.color.key_action_bg), 16))
                elevation = dp(8).toFloat()
            }
            fun item(label: String, enabled: Boolean = true, action: () -> Unit) {
                list.addView(TextView(this@SettingsActivity).apply {
                    text = label
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    setTextColor(uiColor(R.color.key_text))
                    minWidth = dp(200)
                    setPadding(dp(18), dp(12), dp(18), dp(12))
                    background = rippleBackground(0)
                    isEnabled = enabled
                    alpha = if (enabled) 1f else 0.4f
                    setOnClickListener {
                        popup.dismiss()
                        action()
                    }
                })
            }
            if (previewHost != null) item(if (preview == null) "Show preview" else "Hide preview", action = ::togglePreview)
            item(if (isLocked()) "Unlock section" else "Lock section", action = onToggleLock)
            item("Reset to defaults…", enabled = !isLocked(), action = ::confirmReset)
            openCardMenu = popup
            popup.showAsDropDown(anchor, 0, 0, Gravity.END)
        }

        private fun togglePreview() {
            val host = previewHost ?: return
            val shown = preview
            if (shown != null) {
                host.removeView(shown)
                keyboardPreviews.remove(shown)
                preview = null
            } else {
                preview = createKeyboardPreview().also { host.addView(it, 0) }
            }
        }

        private fun confirmReset() {
            android.app.AlertDialog.Builder(this@SettingsActivity)
                .setTitle("Reset $title?")
                .setMessage("Every setting in this section goes back to its default.")
                .setPositiveButton("Reset") { _, _ -> onReset() }
                .setNegativeButton("Cancel", null)
                .showStyled()
        }
    }

    internal fun addSection(title: String, icon: Int, summary: String, card: View, body: LinearLayout) {
        body.background = roundedBox(uiColor(R.color.key_bg), 26)
        body.setPadding(dp(18), dp(16), dp(18), dp(16))
        sections.add(Section(title, icon, summary, card, body))
    }

    internal fun createCardContainer() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(20) }
    }

    /** The page title row; its back arrow shows while the page is open on its own. */
    internal fun createCardHeader() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(2), 0, 0, 0)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }
        addView(iconButton(R.drawable.ic_set_back, "Back") { goHome() }.apply {
            tag = BACK_TAG
            visibility = View.GONE
            (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(6)
        })
    }

    internal val mediumFont: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    internal fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
}