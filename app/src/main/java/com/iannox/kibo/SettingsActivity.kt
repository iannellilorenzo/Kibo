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
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.iannox.kibo.learning.FuzzyMatcher
import com.iannox.kibo.learning.GlideSampleRecorder
import com.iannox.kibo.learning.GlideTuner
import com.iannox.kibo.learning.LearnedVocabulary
import com.iannox.kibo.learning.LearnedWordsActivity
import kotlin.math.roundToInt

class SettingsActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        SettingsTheme.applyTo(this, newBase)
    }

    companion object {
        private const val REQ_IMPORT_DICT = 204
        private const val REQ_IMPORT_PERSONAL = 205
        private const val REQ_EXPORT_GLIDE_SAMPLES = 206
        private const val REQ_EXPORT_SETTINGS = 207
        private const val REQ_IMPORT_SETTINGS = 208
        private const val REQUEST_MEDIA_PERMISSION = 209

        private const val DIVIDER_TAG = "divider"
        private const val BACK_TAG = "back"
        private const val STATE_PAGE = "page"
        /** The title of the page to open on, as the keyboard asks for one. */
        const val EXTRA_PAGE = "open_page"
        const val PAGE_TOOLBAR = "Command toolbar"
        // Material 3's "emphasized decelerate": quick to start, long to settle.
        private val EMPHASIZED_DECELERATE = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
        private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")

        private val PRESET_SWATCH_COLORS = intArrayOf(
            0xFF4F8EF7.toInt(), // Cobalt Blue
            0xFF10B981.toInt(), // Emerald
            0xFFF59E0B.toInt(), // Amber
            0xFFEF4444.toInt(), // Coral Red
            0xFFA855F7.toInt(), // Violet
            0xFFEC4899.toInt(), // Rose
            0xFF06B6D4.toInt()  // Cyan
        )

        private val DARK_SWATCH_COLORS = intArrayOf(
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
    private val hiddenBySearch = HashMap<View, Int>()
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
    private val tapRowRefreshers = ArrayList<() -> Unit>()
    // Export choices wait here while the system file picker is open.
    private var exportPersonalWords = true
    private var exportDictionaries = true
    private var openCardMenu: PopupWindow? = null
    // Pickers whose colors follow the theme, filled in as their cards are built.
    private val themeDependentRefreshers = ArrayList<() -> Unit>()

    // Any saved change may restyle the keyboard; redrawing the sketches is cheap.
    private val previewRefresher = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        for (preview in keyboardPreviews) preview.refresh()
        for (refresh in tapRowRefreshers) refresh()
    }

    private var importedDictsListContainer: LinearLayout? = null
    private var personalWordsListContainer: LinearLayout? = null
    private var learnedWordsButton: Button? = null
    private var glideSamplesSubtitle: TextView? = null
    private var glideRecordingSwitch: CompoundButton? = null
    private var refreshGlideTuning: (() -> Unit)? = null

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

    private fun createAppearanceCard(): View {
        val appearanceBody = verticalBody()
        appearanceBody.addView(createThemeSelectorRow(
            initialMode = KiboPrefs.getThemeMode(this)
        ) { selectedMode ->
            KiboPrefs.setThemeMode(this, selectedMode)
            themeDependentRefreshers.forEach { it() }
        })
        appearanceBody.addView(divider())
        appearanceBody.addView(createSwitchRow(
            title = "AMOLED settings",
            subtitle = "Pure black, always dark Settings screens",
            initialValue = KiboPrefs.isSettingsAmoledEnabled(this)
        ) { checked ->
            KiboPrefs.setSettingsAmoledEnabled(this, checked)
            // Every color on screen was resolved under the old theme.
            recreate()
        })
        appearanceBody.addView(divider())
        appearanceBody.addView(createSwitchRow(
            title = "Key borders",
            subtitle = "Draw subtle 1dp outlines around keys",
            initialValue = KiboPrefs.isKeyBordersEnabled(this)
        ) { checked ->
            KiboPrefs.setKeyBordersEnabled(this, checked)
        })
        appearanceBody.addView(divider())
        appearanceBody.addView(createSwitchRow(
            title = "Key press preview",
            subtitle = "Show floating character bubble above pressed keys",
            initialValue = KiboPrefs.isKeyPreviewEnabled(this)
        ) { checked ->
            KiboPrefs.setKeyPreviewEnabled(this, checked)
        })
        appearanceBody.addView(divider())
        appearanceBody.addView(createSwitchRow(
            title = "Animations",
            subtitle = "Scale keys as you press them and fade the suggestion row when it changes",
            initialValue = KiboPrefs.isAnimationsEnabled(this)
        ) { checked ->
            KiboPrefs.setAnimationsEnabled(this, checked)
        })
        // Picking a corner character only matters while the corner shows it or a swipe up types it.
        val cornerCharsGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(divider())
            addView(createTapRow("Corner characters", ::swipeUpCharsSummary, ::showSwipeUpCharsDialog))
        }
        fun updateCornerCharsGroup() {
            val used = KiboPrefs.isKeyHintsEnabled(this) || KiboPrefs.isSwipeUpAlternateEnabled(this)
            val visibility = if (used) View.VISIBLE else View.GONE
            // A search hiding the row restores its old visibility when cleared, so update that instead.
            if (cornerCharsGroup in hiddenBySearch) {
                hiddenBySearch[cornerCharsGroup] = visibility
            } else {
                cornerCharsGroup.visibility = visibility
            }
        }
        updateCornerCharsGroup()
        appearanceBody.addView(divider())
        appearanceBody.addView(createSwitchRow(
            title = "Key hints",
            subtitle = "Show each letter's corner character, like the 1 on q",
            initialValue = KiboPrefs.isKeyHintsEnabled(this)
        ) { checked ->
            KiboPrefs.setKeyHintsEnabled(this, checked)
            updateCornerCharsGroup()
        })
        val swipeUpPreviewRow = createSwitchRow(
            title = "Preview the swipe-up character",
            subtitle = "Show it above the key while a swipe up will type it",
            initialValue = KiboPrefs.isSwipeUpPreviewEnabled(this)
        ) { checked ->
            KiboPrefs.setSwipeUpPreviewEnabled(this, checked)
        }
        appearanceBody.addView(divider())
        appearanceBody.addView(createSwitchRow(
            title = "Swipe up for the corner character",
            subtitle = "A quick swipe up on a letter types its corner character, without holding",
            initialValue = KiboPrefs.isSwipeUpAlternateEnabled(this)
        ) { checked ->
            KiboPrefs.setSwipeUpAlternateEnabled(this, checked)
            setViewTreeEnabled(swipeUpPreviewRow, checked)
            updateCornerCharsGroup()
        })
        appearanceBody.addView(divider())
        appearanceBody.addView(swipeUpPreviewRow)
        appearanceBody.addView(cornerCharsGroup)
        appearanceBody.addView(divider())
        appearanceBody.addView(createIntSettingSlider(
            "Key corner radius", "From square keys to round pills", KiboPrefs.KEY_CORNER_RADIUS_DP, "dp"
        ))
        appearanceBody.addView(divider())
        appearanceBody.addView(createIntSettingSlider(
            "Key spacing", "Gap between neighbouring keys", KiboPrefs.KEY_GAP_DP, "dp"
        ))
        appearanceBody.addView(divider())
        appearanceBody.addView(createIntSettingSlider(
            "Key label size", "Scale of letters and key labels", KiboPrefs.KEY_LABEL_SCALE_PCT, "%"
        ))
        appearanceBody.addView(divider())
        appearanceBody.addView(createIntSettingSlider(
            "Glide trail width", "Thickness of the trail drawn while swiping", KiboPrefs.GLIDE_TRAIL_WIDTH_PCT, "%"
        ))

        return createLockableGroupCard(
            groupTitle = "Appearance & Theme",
            icon = R.drawable.ic_set_palette,
            summary = "Theme, key style, glide trail",
            body = appearanceBody,
            group = KiboPrefs.SettingsGroup.APPEARANCE,
            withPreview = true
        ) { locked ->
            // Unlocking enables the whole card: the preview still depends on swipe up being on.
            if (!locked) setViewTreeEnabled(swipeUpPreviewRow, KiboPrefs.isSwipeUpAlternateEnabled(this))
        }
    }

    private fun createClipboardCard(): View {
        val clipboardBody = verticalBody()
        clipboardBody.addView(createPrecisionSliderRow(
            title = "Clipboard history limit",
            subtitle = "Maximum number of saved items (oldest unpinned are removed first)",
            min = KiboPrefs.MIN_CLIPBOARD_ITEMS,
            max = KiboPrefs.MAX_CLIPBOARD_ITEMS,
            initial = KiboPrefs.getClipboardMaxItems(this),
            unit = "items"
        ) { maxItems ->
            KiboPrefs.setClipboardMaxItems(this, maxItems)
        })
        clipboardBody.addView(divider())
        clipboardBody.addView(createPrecisionSliderRow(
            title = "Auto-delete timer",
            subtitle = "Unpinned copied items are permanently destroyed after this time",
            min = KiboPrefs.MIN_CLIPBOARD_TTL_MIN,
            max = KiboPrefs.MAX_CLIPBOARD_TTL_MIN,
            initial = KiboPrefs.getClipboardTtlMinutes(this),
            unit = "min"
        ) { minutes ->
            KiboPrefs.setClipboardTtlMinutes(this, minutes)
        })
        clipboardBody.addView(divider())
        clipboardBody.addView(createPrecisionSliderRow(
            title = "Pinned items auto-delete",
            subtitle = "Pinned items are also permanently destroyed after this duration",
            min = KiboPrefs.MIN_CLIPBOARD_PINNED_TTL_MIN,
            max = KiboPrefs.MAX_CLIPBOARD_PINNED_TTL_MIN,
            initial = KiboPrefs.getClipboardPinnedTtlMinutes(this),
            unit = "min",
            step = 15,
            formatValue = { mins -> formatDurationMinutes(mins) }
        ) { minutes ->
            KiboPrefs.setClipboardPinnedTtlMinutes(this, minutes)
        })

        return createLockableGroupCard(
            groupTitle = "Clipboard",
            icon = R.drawable.ic_tb_clipboard,
            summary = "History size and auto-delete",
            body = clipboardBody,
            group = KiboPrefs.SettingsGroup.CLIPBOARD
        )
    }

    private fun createLayoutCard(): View {
        val layoutBody = verticalBody()
        layoutBody.addView(createSwitchRow(
            title = "Number row (letters)",
            subtitle = "Pin a dedicated 1-0 row above ABC letters",
            initialValue = KiboPrefs.isNumberRowEnabled(this)
        ) { checked ->
            KiboPrefs.setNumberRowEnabled(this, checked)
        })
        layoutBody.addView(divider())
        layoutBody.addView(createSwitchRow(
            title = "Number row (symbols)",
            subtitle = "Show 1-0 row inside ?123 special characters",
            initialValue = KiboPrefs.isSymbolsNumberRowEnabled(this)
        ) { checked ->
            KiboPrefs.setSymbolsNumberRowEnabled(this, checked)
        })
        layoutBody.addView(divider())
        layoutBody.addView(createSwitchRow(
            title = "Split layout in landscape",
            subtitle = "Separate left and right key clusters on wide screens",
            initialValue = KiboPrefs.isSplitLandscapeEnabled(this)
        ) { checked ->
            KiboPrefs.setSplitLandscapeEnabled(this, checked)
        })
        layoutBody.addView(divider())
        layoutBody.addView(createSwitchRow(
            title = "One-handed mode",
            subtitle = "Narrower keys on one side; the buttons beside them switch sides or go back to " +
                "full width. Also on the toolbar. A landscape split layout takes precedence",
            initialValue = KiboPrefs.isOneHandedEnabled(this)
        ) { checked ->
            KiboPrefs.setOneHandedEnabled(this, checked)
        })
        layoutBody.addView(divider())
        layoutBody.addView(createIntSettingSlider(
            "One-handed width", "How much of the screen the keys take in one-handed mode",
            KiboPrefs.ONE_HANDED_WIDTH_PCT, "%"
        ))
        layoutBody.addView(divider())
        layoutBody.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(6))
            addView(subsectionTitle("Emoji key"))
            addView(subsectionSubtitle(
                "Where the emoji panel opens from: a toolbar button (move it with the other tools), " +
                    "a long press on the comma, or a key of its own beside the space bar"
            ))
            addView(createSegmentedSelector(
                options = listOf(
                    KiboPrefs.EMOJI_KEY_TOOLBAR to "Toolbar",
                    KiboPrefs.EMOJI_KEY_COMMA to "Hold comma",
                    KiboPrefs.EMOJI_KEY_OWN to "Own key"
                ),
                current = { KiboPrefs.getEmojiKeyPlacement(this@SettingsActivity) }
            ) { placement ->
                KiboPrefs.setEmojiKeyPlacement(this@SettingsActivity, placement)
            })
        })
        layoutBody.addView(divider())
        val emojiTabSwatches = createColorSwatchRow(
            dialogTitle = "Emoji tab color",
            current = { KiboPrefs.getEmojiTabColor(this) },
            onPick = { KiboPrefs.setEmojiTabColor(this, it) }
        )
        val dynamicTheme = KiboPrefs.getThemeMode(this) == KiboPrefs.THEME_DYNAMIC
        setViewTreeEnabled(emojiTabSwatches, !dynamicTheme)
        layoutBody.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(4))
            addView(subsectionTitle("Emoji category color"))
            addView(subsectionSubtitle(
                if (dynamicTheme) "Inherited automatically from Material You wallpaper palette"
                else "Behind the emoji category you are looking at"
            ))
            addView(emojiTabSwatches)
        })
        layoutBody.addView(divider())
        layoutBody.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(4))
            addView(subsectionTitle("Emoji ABC key color"))
            addView(subsectionSubtitle("The key that leaves the emoji panel, in every theme"))
            addView(createColorSwatchRow(
                dialogTitle = "ABC key color",
                current = { KiboPrefs.getEmojiAbcColor(this@SettingsActivity) },
                presets = DARK_SWATCH_COLORS,
                onPick = { KiboPrefs.setEmojiAbcColor(this@SettingsActivity, it) }
            ))
        })
        layoutBody.addView(divider())
        layoutBody.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(6))
            addView(subsectionTitle("Default skin tone"))
            addView(subsectionSubtitle(
                "For every emoji that has skin tones; a tone picked by holding an emoji stays its own"
            ))
            addView(createSegmentedSelector(
                options = listOf("", "🏻", "🏼", "🏽", "🏾", "🏿")
                    .mapIndexed { tone, modifier -> tone to "👋$modifier" },
                current = { KiboPrefs.getDefaultEmojiTone(this@SettingsActivity) }
            ) { tone ->
                KiboPrefs.setDefaultEmojiTone(this@SettingsActivity, tone)
            })
        })
        layoutBody.addView(divider())
        layoutBody.addView(createPrecisionSliderRow(
            title = "Key row height",
            subtitle = "Vertical height of each keyboard row",
            min = KiboPrefs.MIN_KEY_HEIGHT_DP,
            max = KiboPrefs.MAX_KEY_HEIGHT_DP,
            initial = KiboPrefs.getKeyHeightDp(this),
            unit = "dp"
        ) { valueDp ->
            KiboPrefs.setKeyHeightDp(this, valueDp)
        })
        layoutBody.addView(divider())
        layoutBody.addView(createIntSettingSlider(
            "Bottom padding",
            "Extra space under the keyboard, so the bottom row sits where your thumbs rest",
            KiboPrefs.KEYBOARD_BOTTOM_PAD_DP,
            "dp"
        ))
        layoutBody.addView(divider())
        layoutBody.addView(subsectionSubtitle(
            "Row heights, relative to Key row height: make the rows your thumbs reach most taller"
        ))
        val rowNames = listOf(
            "Space bar row" to "?123, comma, space, period and Enter",
            "Bottom letter row" to "Between Shift and Backspace",
            "Middle letter row" to "The second row of letters",
            "Top letter row" to "The first row of letters",
            "Number row" to "Only shown while the number row is on"
        )
        for (i in rowNames.indices.reversed()) {
            layoutBody.addView(createIntSettingSlider(
                rowNames[i].first, rowNames[i].second, KiboPrefs.ROW_HEIGHT_PCT[i], "%"
            ))
        }
        layoutBody.addView(divider())
        layoutBody.addView(createKeyLayoutEditorSection())

        return createLockableGroupCard(
            groupTitle = "Layout & Geometry",
            icon = R.drawable.ic_set_keyboard,
            summary = "Number rows, one-handed, layouts",
            body = layoutBody,
            group = KiboPrefs.SettingsGroup.LAYOUT,
            withPreview = true
        )
    }

    private fun createCorrectionCard(): View {
        val correctionBody = verticalBody()
        val autoCorrectRow = createSwitchRow(
            title = "Auto-correction",
            subtitle = "Replace clear typos with the primary suggestion when a word ends with Space or punctuation",
            initialValue = KiboPrefs.isAutoCorrectEnabled(this)
        ) { checked ->
            KiboPrefs.setAutoCorrectEnabled(this, checked)
        }

        val accentPickerSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(4))
        }

        val accentSubtitleView = subsectionSubtitle("")
        accentPickerSection.addView(subsectionTitle("Replacement accent color"))
        accentPickerSection.addView(accentSubtitleView)

        val swatchesRow = createColorSwatchRow(
            dialogTitle = "Accent color",
            current = { KiboPrefs.getSuggestionAccentColor(this) },
            onPick = { KiboPrefs.setSuggestionAccentColor(this, it) }
        )
        accentPickerSection.addView(swatchesRow)

        fun updateAccentPickerState() {
            val suggestionsOn = KiboPrefs.isSuggestionsEnabled(this)
            val isAccentMode = KiboPrefs.getSuggestionHighlightMode(this) == KiboPrefs.SUGGESTION_HIGHLIGHT_ACCENT
            val isDynamicTheme = KiboPrefs.getThemeMode(this) == KiboPrefs.THEME_DYNAMIC

            accentSubtitleView.text = when {
                !isAccentMode -> "Switch highlight style to Accent to customize color"
                isDynamicTheme -> "Inherited automatically from Material You wallpaper palette"
                else -> "Choose accent color for static Dark, AMOLED, and Light themes"
            }
            val allowCustomColor = suggestionsOn && isAccentMode && !isDynamicTheme
            setViewTreeEnabled(swatchesRow, allowCustomColor)
        }

        // Segmented selector: Bold (default) vs Accent
        val highlightSelectorContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(6))
        }
        highlightSelectorContainer.addView(subsectionTitle("Replacement highlight style"))
        highlightSelectorContainer.addView(
            subsectionSubtitle("Visual indicator on the primary suggestion that Space will insert")
        )
        highlightSelectorContainer.addView(createSegmentedSelector(
            options = listOf(
                KiboPrefs.SUGGESTION_HIGHLIGHT_BOLD to "Bold",
                KiboPrefs.SUGGESTION_HIGHLIGHT_ACCENT to "Accent"
            ),
            current = { KiboPrefs.getSuggestionHighlightMode(this) }
        ) { modeVal ->
            KiboPrefs.setSuggestionHighlightMode(this, modeVal)
            updateAccentPickerState()
        })

        correctionBody.addView(createSwitchRow(
            title = "Suggestion strip",
            subtitle = "Show offline word predictions and corrections above the toolbar",
            initialValue = KiboPrefs.isSuggestionsEnabled(this)
        ) { checked ->
            KiboPrefs.setSuggestionsEnabled(this, checked)
            setViewTreeEnabled(autoCorrectRow, checked)
            updateAccentPickerState()
        })
        correctionBody.addView(divider())
        correctionBody.addView(autoCorrectRow)
        correctionBody.addView(divider())
        correctionBody.addView(createSwitchRow(
            title = "Backspace undoes a correction",
            subtitle = "Right after an auto-correction, Backspace brings back what you typed",
            initialValue = KiboPrefs.isUndoAutoCorrectEnabled(this)
        ) { checked ->
            KiboPrefs.setUndoAutoCorrectEnabled(this, checked)
        })
        correctionBody.addView(divider())
        correctionBody.addView(createSwitchRow(
            title = "Correct the word before a swipe",
            subtitle = "Swiping right after a typed word fixes that word as Space would; off, it stays as typed",
            initialValue = KiboPrefs.isCorrectBeforeGlideEnabled(this)
        ) { checked ->
            KiboPrefs.setCorrectBeforeGlideEnabled(this, checked)
        })
        correctionBody.addView(divider())
        correctionBody.addView(createSwitchRow(
            title = "Split words typed together",
            subtitle = "Offer “ciao come” for “ciaocome”, and correct to it when it is clear",
            initialValue = KiboPrefs.isSplitWordsEnabled(this)
        ) { checked ->
            KiboPrefs.setSplitWordsEnabled(this, checked)
        })
        correctionBody.addView(divider())
        correctionBody.addView(createSwitchRow(
            title = "Emoji suggestions",
            subtitle = "A word that names an emoji offers it in the suggestion bar (pizza \u2192 \uD83C\uDF55); a tap writes it after the word",
            initialValue = KiboPrefs.isEmojiSuggestionsEnabled(this)
        ) { checked ->
            KiboPrefs.setEmojiSuggestionsEnabled(this, checked)
        })
        correctionBody.addView(divider())

        correctionBody.addView(createSwitchRow(
            title = "Auto-capitalization",
            subtitle = "Capitalize first word and after sentence punctuation",
            initialValue = KiboPrefs.isAutoCapsEnabled(this)
        ) { checked ->
            KiboPrefs.setAutoCapsEnabled(this, checked)
        })
        correctionBody.addView(divider())
        correctionBody.addView(createSwitchRow(
            title = "Double-space period",
            subtitle = "Tap Space twice quickly after a word to end the sentence",
            initialValue = KiboPrefs.isDoubleSpacePeriodEnabled(this)
        ) { checked ->
            KiboPrefs.setDoubleSpacePeriodEnabled(this, checked)
        })
        correctionBody.addView(divider())
        correctionBody.addView(createAutoPairSection())
        correctionBody.addView(divider())

        correctionBody.addView(highlightSelectorContainer)
        correctionBody.addView(divider())
        correctionBody.addView(accentPickerSection)
        correctionBody.addView(divider())
        correctionBody.addView(createAutocorrectDiagnostics())
        updateAccentPickerState()
        themeDependentRefreshers += { updateAccentPickerState() }

        return createLockableGroupCard(
            groupTitle = "Text correction",
            icon = R.drawable.ic_set_typing,
            summary = "Autocorrect, suggestions, capitals",
            body = correctionBody,
            group = KiboPrefs.SettingsGroup.TYPING,
            onApplyExtraState = { locked ->
                if (!locked) {
                    updateAccentPickerState()
                    setViewTreeEnabled(autoCorrectRow, KiboPrefs.isSuggestionsEnabled(this))
                }
            }
        )
    }

    private fun createDictionariesCard(): View {
        val dictionaryBody = verticalBody()
        dictionaryBody.addView(createSwitchRow(
            title = "Built-in IT + EN dictionary",
            subtitle = "Use Kibo's bundled core vocabulary alongside imported dictionaries",
            initialValue = KiboPrefs.isBaseDictionaryEnabled(this)
        ) { checked ->
            KiboPrefs.setBaseDictionaryEnabled(this, checked)
            KiboDictionaryLoader.reloadAllAsync(this)
        })
        dictionaryBody.addView(divider())

        val dictsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        importedDictsListContainer = dictsBox
        dictionaryBody.addView(dictsBox)
        refreshImportedDictionariesList()

        dictionaryBody.addView(createActionButton("+ Import dictionary (.dict / .txt / .tsv)") {
            val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            @Suppress("DEPRECATION")
            startActivityForResult(picker, REQ_IMPORT_DICT)
        })
        dictionaryBody.addView(divider())

        // Personal Dictionary Section (Maximum Priority & Exact Case)
        dictionaryBody.addView(subsectionTitle("Personal dictionary (highest priority)"))
        dictionaryBody.addView(subsectionSubtitle(
            "Exact-case words (e.g. 'Something') that override standard dictionaries for selected languages"
        ))

        val personalInputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
        }

        val personalWordInput = EditText(this).apply {
            hint = "Word, exact case"
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(uiColor(R.color.key_text))
            setHintTextColor(withAlpha(uiColor(R.color.key_text), 0x99))
            background = roundedBox(uiColor(R.color.kb_background), 16)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }

        val personalShortcutInput = EditText(this).apply {
            hint = "Shortcut (optional)"
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(uiColor(R.color.key_text))
            setHintTextColor(withAlpha(uiColor(R.color.key_text), 0x99))
            background = roundedBox(uiColor(R.color.kb_background), 16)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }

        val langCheckRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
        }
        val personalLangBoxes = LinkedHashMap<String, CheckBox>()
        for (lang in KiboPrefs.SUPPORTED_LANGUAGES) {
            val cb = CheckBox(this).apply {
                text = lang
                isChecked = true
                setTextColor(uiColor(R.color.key_text))
                buttonTintList = ColorStateList.valueOf(uiColor(R.color.key_enter_bg))
                // Equal shares keep all five languages on narrow phones.
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            personalLangBoxes[lang] = cb
            langCheckRow.addView(cb)
        }

        val addPersonalBtn = Button(this).apply {
            text = "Add"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = mediumFont
            setTextColor(uiColor(R.color.key_enter_text))
            background = rippleBackground(22, uiColor(R.color.key_enter_bg))
            stateListAnimator = null
            minWidth = 0
            minHeight = 0
            minimumWidth = 0
            minimumHeight = 0
            setPadding(dp(22), dp(12), dp(22), dp(12))
            setOnClickListener {
                val rawWord = personalWordInput.text?.toString()?.trim().orEmpty()
                if (rawWord.isEmpty()) return@setOnClickListener
                val selectedLangs = personalLangBoxes.filterValues { it.isChecked }.keys.toSet()
                if (selectedLangs.isEmpty()) {
                    showNotice("Pick at least one language for the word.", NoticeTone.ERROR)
                    return@setOnClickListener
                }
                val rawShortcut = personalShortcutInput.text?.toString()?.trim().orEmpty()
                KiboPrefs.addOrUpdatePersonalWord(this@SettingsActivity, rawWord, selectedLangs, rawShortcut)
                personalWordInput.setText("")
                personalShortcutInput.setText("")
                refreshPersonalWordsList()
                KiboDictionaryLoader.reloadAllAsync(this@SettingsActivity)
            }
        }

        dictionaryBody.addView(personalWordInput)
        personalInputRow.addView(personalShortcutInput)
        personalInputRow.addView(addPersonalBtn)
        dictionaryBody.addView(personalInputRow)
        dictionaryBody.addView(langCheckRow)

        val pBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(6))
        }
        personalWordsListContainer = pBox
        dictionaryBody.addView(pBox)
        refreshPersonalWordsList()

        dictionaryBody.addView(createActionButton("+ Import personal word list (.txt / .tsv)") {
            val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            @Suppress("DEPRECATION")
            startActivityForResult(picker, REQ_IMPORT_PERSONAL)
        })

        dictionaryBody.addView(createActionButton("Copy personal dictionary as Gboard TSV") {
            val tsv = KiboPrefs.exportPersonalWordsTsv(this)
            if (tsv.isEmpty()) {
                showNotice("Your personal dictionary is empty: there is nothing to copy yet.")
            } else {
                val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("Kibo Personal Dictionary", tsv))
                noticeCopied("Personal dictionary copied as TSV")
            }
        })
        dictionaryBody.addView(divider())

        dictionaryBody.addView(subsectionTitle("Learned words"))
        dictionaryBody.addView(subsectionSubtitle(
            "Search and forget the words Kibo learned from your typing. Drag a suggestion on the keyboard up, or long-press it, to stop seeing it"
        ))
        learnedWordsButton = createActionButton("Manage learned and removed words") {
            startActivity(Intent(this, LearnedWordsActivity::class.java))
        }
        dictionaryBody.addView(learnedWordsButton)
        return createPlainCard("Dictionaries", R.drawable.ic_set_book, "Imported, personal and learned words", dictionaryBody)
    }

    private fun createGlideCard(): View {
        val glideBody = verticalBody()
        val glideTrailStyleSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(6))
            addView(subsectionTitle("Glide trail style"))
            addView(subsectionSubtitle("Tapered narrows toward your fingertip, Smooth keeps a uniform stroke"))
            addView(createSegmentedSelector(
                options = listOf(
                    KiboPrefs.GLIDE_TRAIL_STYLE_TAPERED to "Tapered",
                    KiboPrefs.GLIDE_TRAIL_STYLE_SMOOTH to "Smooth"
                ),
                current = { KiboPrefs.getGlideTrailStyle(this@SettingsActivity) }
            ) { styleVal ->
                KiboPrefs.setGlideTrailStyle(this@SettingsActivity, styleVal)
            })
        }

        val glideTrailColorSubtitle = subsectionSubtitle("")
        val glideTrailSwatches = createColorSwatchRow(
            dialogTitle = "Trail color",
            current = { KiboPrefs.getGlideTrailColor(this) },
            onPick = { KiboPrefs.setGlideTrailColor(this, it) }
        )
        val glideTrailColorSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(4))
            addView(subsectionTitle("Glide trail color"))
            addView(glideTrailColorSubtitle)
            addView(glideTrailSwatches)
        }

        lateinit var glideTrailRow: LinearLayout
        fun updateGlideTrailControlsState() {
            val glideOn = KiboPrefs.isGlideTypingEnabled(this)
            val trailOn = glideOn && KiboPrefs.isGlideTrailEnabled(this)
            val isDynamicTheme = KiboPrefs.getThemeMode(this) == KiboPrefs.THEME_DYNAMIC
            glideTrailColorSubtitle.text = if (isDynamicTheme) {
                "Inherited automatically from Material You wallpaper palette"
            } else {
                "Choose trail color for static Dark, AMOLED, and Light themes"
            }
            setViewTreeEnabled(glideTrailRow, glideOn)
            setViewTreeEnabled(glideTrailStyleSection, trailOn)
            setViewTreeEnabled(glideTrailColorSection, trailOn)
            if (trailOn && isDynamicTheme) {
                setViewTreeEnabled(glideTrailSwatches, false)
            }
        }

        glideTrailRow = createSwitchRow(
            title = "Show glide trail",
            subtitle = "Render a fading accent trail along your swipe path",
            initialValue = KiboPrefs.isGlideTrailEnabled(this)
        ) { checked ->
            KiboPrefs.setGlideTrailEnabled(this, checked)
            updateGlideTrailControlsState()
        }

        glideBody.addView(createSwitchRow(
            title = "Glide typing",
            subtitle = "Slide across letters to type whole words continuously",
            initialValue = KiboPrefs.isGlideTypingEnabled(this)
        ) { checked ->
            KiboPrefs.setGlideTypingEnabled(this, checked)
            updateGlideTrailControlsState()
        })
        glideBody.addView(divider())
        glideBody.addView(glideTrailRow)
        glideBody.addView(glideTrailStyleSection)
        glideBody.addView(glideTrailColorSection)
        glideBody.addView(divider())
        updateGlideTrailControlsState()
        themeDependentRefreshers += { updateGlideTrailControlsState() }

        val recordingRow = createSwitchRow(
            title = "Record swipes for tuning",
            subtitle = "Keep your swipes with the word you kept, to tune glide typing to you. Never in password or incognito fields",
            initialValue = KiboPrefs.isGlideRecordingEnabled(this)
        ) { checked ->
            KiboPrefs.setGlideRecordingEnabled(this, checked)
        }
        glideRecordingSwitch = recordingRow.findSwitch()
        glideBody.addView(recordingRow)
        glideSamplesSubtitle = subsectionSubtitle("")
        glideBody.addView(glideSamplesSubtitle)
        glideBody.addView(createActionButton("Export recorded swipes") {
            val picker = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "text/tab-separated-values"
                putExtra(Intent.EXTRA_TITLE, "kibo_glide_samples.tsv")
            }
            @Suppress("DEPRECATION")
            startActivityForResult(picker, REQ_EXPORT_GLIDE_SAMPLES)
        })
        glideBody.addView(createActionButton("Manage recorded swipes") {
            startActivity(Intent(this, LearnedWordsActivity::class.java).putExtra(LearnedWordsActivity.EXTRA_SHOW_SWIPES, true))
        })
        glideBody.addView(divider())
        glideBody.addView(createGlideTuningSection())

        return createLockableGroupCard(
            groupTitle = "Glide typing",
            icon = R.drawable.ic_set_gesture,
            summary = "Swipe to type, the trail it draws",
            body = glideBody,
            group = KiboPrefs.SettingsGroup.GLIDE,
            onApplyExtraState = { locked -> if (!locked) updateGlideTrailControlsState() }
        )
    }

    private fun createFeedbackCard(): View {
        val feedbackBody = verticalBody()
        val hapticMuteDndRow = createSwitchRow(
            title = "Disable in Do Not Disturb",
            subtitle = "Mute haptic feedback when DND interruption filter is active",
            initialValue = KiboPrefs.isHapticMuteDndEnabled(this)
        ) { checked ->
            KiboPrefs.setHapticMuteDndEnabled(this, checked)
        }

        val hapticMuteVibrateRow = createSwitchRow(
            title = "Disable in Vibrate mode",
            subtitle = "Mute haptic feedback when phone ringer is set to Vibrate",
            initialValue = KiboPrefs.isHapticMuteVibrateEnabled(this)
        ) { checked ->
            KiboPrefs.setHapticMuteVibrateEnabled(this, checked)
        }

        val hapticMuteSilentRow = createSwitchRow(
            title = "Disable in Silent mode",
            subtitle = "Mute haptic feedback when phone ringer is muted or silent",
            initialValue = KiboPrefs.isHapticMuteSilentEnabled(this)
        ) { checked ->
            KiboPrefs.setHapticMuteSilentEnabled(this, checked)
        }

        fun applyHapticSubRowsState(masterHapticOn: Boolean) {
            setViewTreeEnabled(hapticMuteDndRow, masterHapticOn)
            setViewTreeEnabled(hapticMuteVibrateRow, masterHapticOn)
            setViewTreeEnabled(hapticMuteSilentRow, masterHapticOn)
        }

        feedbackBody.addView(createSwitchRow(
            title = "Haptic feedback",
            subtitle = "Vibrate on key presses and cursor gestures",
            initialValue = KiboPrefs.isHapticEnabled(this)
        ) { checked ->
            KiboPrefs.setHapticEnabled(this, checked)
            applyHapticSubRowsState(checked)
        })

        feedbackBody.addView(divider())
        feedbackBody.addView(hapticMuteDndRow)
        feedbackBody.addView(divider())
        feedbackBody.addView(hapticMuteVibrateRow)
        feedbackBody.addView(divider())
        feedbackBody.addView(hapticMuteSilentRow)
        feedbackBody.addView(divider())

        val keySoundVolumeRow = createIntSettingSlider(
            "Key sound volume", "Loudness of the click, on the system sounds volume", KiboPrefs.KEY_SOUND_VOLUME_PCT, "%"
        )
        feedbackBody.addView(createSwitchRow(
            title = "Key press sound",
            subtitle = "Play a click on every key press",
            initialValue = KiboPrefs.isKeySoundEnabled(this)
        ) { checked ->
            KiboPrefs.setKeySoundEnabled(this, checked)
            setViewTreeEnabled(keySoundVolumeRow, checked)
        })
        feedbackBody.addView(divider())
        feedbackBody.addView(keySoundVolumeRow)
        feedbackBody.addView(divider())

        feedbackBody.addView(createPrecisionSliderRow(
            title = "Long-press delay (accents)",
            subtitle = "Hold duration before accented character popup opens",
            min = KiboPrefs.MIN_LONG_PRESS_MS,
            max = KiboPrefs.MAX_LONG_PRESS_MS,
            initial = KiboPrefs.getLongPressDelayMs(this),
            unit = "ms"
        ) { valueMs ->
            KiboPrefs.setLongPressDelayMs(this, valueMs)
        })
        feedbackBody.addView(divider())

        feedbackBody.addView(createPrecisionSliderRow(
            title = "Numpad long-press delay",
            subtitle = "Hold duration on ?123 key to open dedicated numeric pad",
            min = KiboPrefs.MIN_NUMPAD_LONG_PRESS_MS,
            max = KiboPrefs.MAX_NUMPAD_LONG_PRESS_MS,
            initial = KiboPrefs.getNumpadLongPressMs(this),
            unit = "ms"
        ) { valueMs ->
            KiboPrefs.setNumpadLongPressMs(this, valueMs)
        })
        feedbackBody.addView(divider())

        feedbackBody.addView(createPrecisionSliderRow(
            title = "Backspace char speed",
            subtitle = "Interval between character deletions while holding backspace",
            min = KiboPrefs.MIN_CHAR_DELETE_MS,
            max = KiboPrefs.MAX_CHAR_DELETE_MS,
            initial = KiboPrefs.getBackspaceCharSpeedMs(this),
            unit = "ms"
        ) { valueMs ->
            KiboPrefs.setBackspaceCharSpeedMs(this, valueMs)
        })
        feedbackBody.addView(divider())

        val wordSpeedSlider = createPrecisionSliderRow(
            title = "Backspace word speed",
            subtitle = "Interval between word deletions when holding or swiping",
            min = KiboPrefs.MIN_WORD_DELETE_MS,
            max = KiboPrefs.MAX_WORD_DELETE_MS,
            initial = KiboPrefs.getBackspaceWordSpeedMs(this),
            unit = "ms"
        ) { valueMs ->
            KiboPrefs.setBackspaceWordSpeedMs(this, valueMs)
        }

        feedbackBody.addView(createSwitchRow(
            title = "Backspace by word",
            subtitle = "Delete whole words on long-press escalation or leftward swipe",
            initialValue = KiboPrefs.isBackspaceByWordEnabled(this)
        ) { checked ->
            KiboPrefs.setBackspaceByWordEnabled(this, checked)
            setViewTreeEnabled(wordSpeedSlider, checked)
        })
        feedbackBody.addView(divider())
        feedbackBody.addView(wordSpeedSlider)

        return createLockableGroupCard(
            groupTitle = "Keys & feedback",
            icon = R.drawable.ic_set_vibration,
            summary = "Vibration, sound, long-press and backspace",
            body = feedbackBody,
            group = KiboPrefs.SettingsGroup.FEEDBACK,
            onApplyExtraState = { locked ->
                if (!locked) {
                    applyHapticSubRowsState(KiboPrefs.isHapticEnabled(this))
                    setViewTreeEnabled(wordSpeedSlider, KiboPrefs.isBackspaceByWordEnabled(this))
                    setViewTreeEnabled(keySoundVolumeRow, KiboPrefs.isKeySoundEnabled(this))
                }
            }
        )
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
    private fun noticeCopied(message: String) {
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

    private fun createPlainCard(title: String, icon: Int, summary: String, body: LinearLayout): View {
        val card = createCardContainer()
        card.addView(createCardHeader().apply { addView(cardTitle(title)) })
        card.addView(body)
        addSection(title, icon, summary, card, body)
        return card
    }

    private fun verticalBody() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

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

    private fun showLanguageSelectionDialog(
        title: String,
        initialSelected: Set<String>,
        onConfirm: (Set<String>) -> Unit
    ) {
        val langs = KiboPrefs.SUPPORTED_LANGUAGES.toTypedArray()
        val checked = BooleanArray(langs.size) { idx -> langs[idx] in initialSelected }
        lateinit var dialog: android.app.AlertDialog
        // Apply waits for a language instead of failing after the dialog is gone.
        fun syncApply() {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)?.isEnabled = checked.any { it }
        }
        dialog = android.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setMultiChoiceItems(langs, checked) { _, which, isChecked ->
                checked[which] = isChecked
                syncApply()
            }
            .setPositiveButton("Apply") { _, _ ->
                onConfirm(langs.indices.filter { checked[it] }.map { langs[it] }.toSet())
            }
            .setNegativeButton("Cancel", null)
            .showStyled()
        syncApply()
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
    private fun refreshPersonalWordsList() {
        val box = personalWordsListContainer ?: return
        box.removeAllViews()
        val entries = KiboPrefs.getPersonalWords(this)
        if (entries.isEmpty()) {
            box.addView(emptyListLabel("No personal words saved yet"))
            return
        }

        for ((i, entry) in entries.withIndex()) {
            val row = groupedRow(i, entries.size)
            row.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@SettingsActivity).apply {
                    text = entry.word
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                    typeface = mediumFont
                    setTextColor(uiColor(R.color.key_text))
                })
                addView(TextView(this@SettingsActivity).apply {
                    val langs = entry.languages.joinToString(" · ")
                    text = if (entry.shortcut.isNotEmpty()) "Shortcut “${entry.shortcut}” • $langs" else langs
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(uiColor(R.color.key_text))
                    alpha = 0.65f
                })
            })
            row.addView(iconButton(R.drawable.ic_set_close, "Delete ${entry.word}") {
                KiboPrefs.deletePersonalWord(this@SettingsActivity, entry.id)
                refreshPersonalWordsList()
                KiboDictionaryLoader.reloadAllAsync(this@SettingsActivity)
            })
            box.addView(row)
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

    private fun refreshImportedDictionariesList() {
        val box = importedDictsListContainer ?: return
        box.removeAllViews()
        val dicts = KiboPrefs.getImportedDictionaries(this)
        if (dicts.isEmpty()) {
            box.addView(emptyListLabel("No external dictionaries imported yet"))
            return
        }

        for ((i, dict) in dicts.withIndex()) {
            val row = groupedRow(i, dicts.size)

            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(8)
                }
            }
            infoCol.addView(TextView(this).apply {
                text = dict.displayName
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = mediumFont
                setTextColor(uiColor(R.color.key_text))
            })
            val countLabel = when {
                !dict.isBinaryDict -> "${dict.wordCount} words"
                dict.wordCount > 0 -> "${dict.wordCount} words (.dict)"
                dict.wordCount == 0 -> "Unreadable .dict, not loaded"
                else -> "Binary .dict"
            }
            infoCol.addView(TextView(this).apply {
                text = "$countLabel • ${dict.languages.joinToString(" · ")}"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(uiColor(R.color.key_text))
                alpha = 0.65f
            })
            row.addView(infoCol)

            val langBtn = Button(this).apply {
                text = "Lang"
                isAllCaps = false
                isSingleLine = true
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = mediumFont
                setTextColor(uiColor(R.color.key_text))
                background = rippleBackground(16, uiColor(R.color.key_action_bg))
                stateListAnimator = null
                minWidth = 0
                minHeight = 0
                minimumWidth = 0
                minimumHeight = 0
                setPadding(dp(12), dp(6), dp(12), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dp(6)
                }
                setOnClickListener {
                    showLanguageSelectionDialog("Languages for ${dict.displayName}", dict.languages) { updated ->
                        KiboPrefs.setImportedDictionaryLanguages(this@SettingsActivity, dict.id, updated)
                        refreshImportedDictionariesList()
                        KiboDictionaryLoader.reloadAllAsync(this@SettingsActivity)
                    }
                }
            }
            row.addView(langBtn)

            row.addView(materialSwitch(dict.enabled) {
                KiboPrefs.toggleImportedDictionary(this@SettingsActivity, dict.id)
                KiboDictionaryLoader.reloadAllAsync(this@SettingsActivity)
            })

            row.addView(iconButton(R.drawable.ic_set_close, "Delete ${dict.displayName}") {
                KiboPrefs.deleteImportedDictionary(this@SettingsActivity, dict.id)
                refreshImportedDictionariesList()
                KiboDictionaryLoader.reloadAllAsync(this@SettingsActivity)
            }.apply { (layoutParams as LinearLayout.LayoutParams).marginStart = dp(4) })

            box.addView(row)
        }
    }

    private fun formatDurationMinutes(minutes: Int): String =
        when {
            minutes < 60 -> "$minutes min"
            minutes % 60 == 0 -> "${minutes / 60} h"
            else -> "${minutes / 60} h ${minutes % 60} min"
        }

    private fun resolveVersionName(): String =
        try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "0.9.0"
        } catch (_: Exception) {
            "0.9.0"
        }

    private fun createKeyLayoutEditorSection(): LinearLayout {
        var activePage = 1
        var selectedSlot = -1
        var editLang = KiboPrefs.getActiveLanguage(this)

        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val labelCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }

        labelCol.addView(TextView(this).apply {
            text = "Customize key positions"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiColor(R.color.key_text))
        })

        labelCol.addView(TextView(this).apply {
            text = "Tap any key below and type its replacement (existing keys swap automatically). " +
                "Each language has its own letter layout"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(uiColor(R.color.key_text))
            alpha = 0.7f
            setPadding(0, dp(2), 0, 0)
        })

        val resetLayoutBtn = Button(this).apply {
            text = "Reset"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiColor(R.color.key_text))
            background = roundedBox(uiColor(R.color.key_action_bg), 10)
            setPadding(dp(10), 0, dp(10), 0)
            minimumWidth = 0
            minimumHeight = 0
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(34))
        }

        headerRow.addView(labelCol)
        headerRow.addView(resetLayoutBtn)
        wrapper.addView(headerRow)

        val tabsBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
                bottomMargin = dp(10)
            }
        }

        val tabOptions = listOf(1 to "?123", 2 to "=\\<", 0 to "ABC")
        val tabButtons = ArrayList<Button>(tabOptions.size)

        val langBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        val langButtons = ArrayList<Button>(KiboPrefs.SUPPORTED_LANGUAGES.size)

        val previewGrid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val editorBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            background = roundedBox(uiColor(R.color.key_action_bg), 10)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            }
        }

        val promptLabel = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiColor(R.color.key_text))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val charInput = EditText(this).apply {
            gravity = Gravity.CENTER
            isSingleLine = true
            filters = arrayOf(InputFilter.LengthFilter(1))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiColor(R.color.key_enter_text))
            background = roundedBox(uiColor(R.color.key_enter_bg), 8)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(38)).apply {
                marginEnd = dp(8)
            }
        }

        val applyBtn = Button(this).apply {
            text = "Swap"
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiColor(R.color.key_enter_text))
            background = roundedBox(uiColor(R.color.key_enter_bg), 8)
            setPadding(dp(12), 0, dp(12), 0)
            minimumWidth = 0
            minimumHeight = 0
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(38))
        }

        editorBar.addView(promptLabel)
        editorBar.addView(charInput)
        editorBar.addView(applyBtn)

        fun refreshLangBar() {
            langBar.visibility = if (activePage == 0) View.VISIBLE else View.GONE
            for ((i, lang) in KiboPrefs.SUPPORTED_LANGUAGES.withIndex()) {
                val sel = lang == editLang
                langButtons[i].setTextColor(uiColor(if (sel) R.color.key_enter_text else R.color.key_text))
                langButtons[i].background = roundedBox(uiColor(if (sel) R.color.key_enter_bg else R.color.key_bg), 16)
            }
        }

        fun refreshTabs() {
            refreshLangBar()
            for (i in tabOptions.indices) {
                val (pageId, _) = tabOptions[i]
                val sel = pageId == activePage
                tabButtons[i].apply {
                    setTextColor(uiColor(if (sel) R.color.key_enter_text else R.color.key_text))
                    background = roundedBox(
                        uiColor(if (sel) R.color.key_enter_bg else R.color.key_action_bg),
                        10
                    )
                }
            }
        }

        fun rebuildPreview() {
            previewGrid.removeAllViews()
            val rowsIndices: List<List<Int>>
            val chars: String

            when (activePage) {
                1 -> {
                    chars = KiboPrefs.getCustomSym1Chars(this)
                    rowsIndices = listOf(
                        (0..9).toList(),
                        (10..16).toList(),
                        listOf(17, 18)
                    )
                }
                2 -> {
                    chars = KiboPrefs.getCustomSym2Chars(this)
                    rowsIndices = listOf(
                        (0..9).toList(),
                        (10..19).toList(),
                        (20..26).toList(),
                        listOf(27, 28)
                    )
                }
                else -> {
                    val rows = KiboPrefs.getLetterRows(this, editLang)
                    chars = rows.joinToString("")
                    var start = 0
                    rowsIndices = rows.map { row -> (start until start + row.length).toList().also { start += row.length } }
                }
            }

            for (rowSlots in rowsIndices) {
                val rowView = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(38)
                    ).apply {
                        bottomMargin = dp(4)
                    }
                }
                for (slot in rowSlots) {
                    val ch = chars[slot]
                    val isSelected = slot == selectedSlot
                    val keyBtn = Button(this).apply {
                        text = ch.toString()
                        isAllCaps = false
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(uiColor(if (isSelected) R.color.key_enter_text else R.color.key_text))
                        background = roundedBox(
                            uiColor(if (isSelected) R.color.key_enter_bg else R.color.key_action_bg),
                            8
                        )
                        setPadding(0, 0, 0, 0)
                        minimumWidth = 0
                        minimumHeight = 0
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                            setMargins(dp(2), 0, dp(2), 0)
                        }
                        setOnClickListener {
                            selectedSlot = slot
                            promptLabel.text = "Replace '$ch' with:"
                            charInput.setText("")
                            editorBar.visibility = View.VISIBLE
                            rebuildPreview()
                            charInput.requestFocus()
                            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                            imm.showSoftInput(charInput, InputMethodManager.SHOW_IMPLICIT)
                        }
                    }
                    rowView.addView(keyBtn)
                }
                previewGrid.addView(rowView)
            }
        }

        applyBtn.setOnClickListener {
            val entered = charInput.text?.toString()
            if (!entered.isNullOrEmpty() && selectedSlot != -1) {
                val newChar = entered[0]
                if (!newChar.isWhitespace()) {
                    if (activePage == 0) {
                        if (KeyboardLayouts.isLetterKey(newChar)) {
                            KiboPrefs.assignLetterWithSwap(this, editLang, selectedSlot, newChar)
                        } else {
                            showNotice("Letter keys take a letter or an apostrophe. Symbols go on the symbol pages.", NoticeTone.ERROR)
                        }
                    } else {
                        KiboPrefs.assignSymbolWithSwap(this, activePage, selectedSlot, newChar)
                    }
                }
                selectedSlot = -1
                editorBar.visibility = View.GONE
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.hideSoftInputFromWindow(charInput.windowToken, 0)
                rebuildPreview()
            }
        }

        for (i in tabOptions.indices) {
            val (pageId, label) = tabOptions[i]
            val btn = Button(this).apply {
                text = label
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
                minimumWidth = 0
                minimumHeight = 0
                layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply {
                    if (i > 0) marginStart = dp(6)
                }
                setOnClickListener {
                    if (activePage != pageId) {
                        activePage = pageId
                        selectedSlot = -1
                        editorBar.visibility = View.GONE
                        refreshTabs()
                        rebuildPreview()
                    }
                }
            }
            tabButtons.add(btn)
            tabsBar.addView(btn)
        }

        resetLayoutBtn.setOnClickListener {
            android.app.AlertDialog.Builder(this)
                .setTitle("Reset key layout?")
                .setMessage("Every language's letters and both symbol pages go back to the standard order.")
                .setPositiveButton("Reset") { _, _ ->
                    KiboPrefs.resetCustomLayouts(this)
                    selectedSlot = -1
                    editorBar.visibility = View.GONE
                    rebuildPreview()
                }
                .setNegativeButton("Cancel", null)
                .showStyled()
        }

        for (lang in KiboPrefs.SUPPORTED_LANGUAGES) {
            val btn = Button(this).apply {
                text = KeyboardLayouts.spaceLabel(lang)
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.DEFAULT_BOLD
                minimumWidth = 0
                minimumHeight = 0
                setPadding(dp(12), 0, dp(12), 0)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)).apply {
                    marginEnd = dp(6)
                }
                setOnClickListener {
                    if (editLang != lang) {
                        editLang = lang
                        selectedSlot = -1
                        editorBar.visibility = View.GONE
                        refreshLangBar()
                        rebuildPreview()
                    }
                }
            }
            langButtons.add(btn)
            langBar.addView(btn)
        }
        langBar.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        langBar.addView(TextView(this).apply {
            text = "Copy to\u2026"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiColor(R.color.key_text))
            background = rippleBackground(14)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener {
                val targets = KiboPrefs.SUPPORTED_LANGUAGES.filter { it != editLang }
                val names = targets.map { KeyboardLayouts.spaceLabel(it) }.toTypedArray()
                val checked = BooleanArray(targets.size)
                android.app.AlertDialog.Builder(this@SettingsActivity)
                    .setTitle("Copy the ${KeyboardLayouts.spaceLabel(editLang)} letters to")
                    .setMultiChoiceItems(names, checked) { _, which, isChecked -> checked[which] = isChecked }
                    .setPositiveButton("Copy") { _, _ ->
                        val chosen = targets.filterIndexed { i, _ -> checked[i] }
                        if (chosen.isNotEmpty()) {
                            KiboPrefs.copyLetterRows(this@SettingsActivity, editLang, chosen)
                            showNotice("Layout copied to ${chosen.joinToString { KeyboardLayouts.spaceLabel(it) }}", NoticeTone.SUCCESS)
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .showStyled()
            }
        })

        refreshTabs()
        rebuildPreview()
        wrapper.addView(tabsBar)
        wrapper.addView(langBar)
        wrapper.addView(previewGrid)
        wrapper.addView(editorBar)
        return wrapper
    }

    private fun createToolbarCustomizationCard(): LinearLayout {
        var locked = KiboPrefs.isGroupLocked(this, KiboPrefs.SettingsGroup.TOOLBAR)
        var items = KiboPrefs.getToolbarConfig(this)

        val card = createCardContainer()
        val header = createCardHeader()
        header.addView(cardTitle(PAGE_TOOLBAR))

        lateinit var menu: CardMenu
        card.addView(header)

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val modeSelector = createTwoOptionSelectorRow(
            title = "Toolbar overflow behavior",
            subtitle = "Swipe horizontally on 1 row or wrap tools evenly onto multiple rows",
            leftLabel = "Scrollable (1 row)",
            rightLabel = "Multi-row wrap",
            initialRightSelected = KiboPrefs.isToolbarMultiRowEnabled(this)
        ) { multiRow ->
            KiboPrefs.setToolbarMultiRowEnabled(this, multiRow)
        }

        val listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val subtitleHint = TextView(this).apply {
            text = "Drag ⋮⋮ on the left to reorder • Check items to show in toolbar"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(uiColor(R.color.key_text))
            alpha = 0.7f
            setPadding(0, 0, 0, dp(10))
        }

        lateinit var sharedRow: View
        fun applySubControlsState(toolbarOn: Boolean) {
            setViewTreeEnabled(sharedRow, toolbarOn)
            // Sharing the suggestion row, the toolbar always scrolls on its one row.
            setViewTreeEnabled(modeSelector, toolbarOn && !KiboPrefs.isToolbarInSuggestionRow(this))
            setViewTreeEnabled(subtitleHint, toolbarOn)
            setViewTreeEnabled(listContainer, toolbarOn)
        }

        fun rebuildRows() {
            listContainer.removeAllViews()
            for (item in items) {
                listContainer.addView(buildDraggableToolbarRow(item, items, listContainer))
            }
            applySubControlsState(!locked && KiboPrefs.isToolbarEnabled(this))
        }

        body.addView(createSwitchRow(
            title = "Show command toolbar",
            subtitle = "Pin customizable action bar above keyboard",
            initialValue = KiboPrefs.isToolbarEnabled(this)
        ) { checked ->
            KiboPrefs.setToolbarEnabled(this, checked)
            applySubControlsState(checked)
        })
        sharedRow = createSwitchRow(
            title = "Share the suggestion row",
            subtitle = "Tools show while there are no words to suggest, so the keyboard is one row shorter",
            initialValue = KiboPrefs.isToolbarInSuggestionRow(this)
        ) { checked ->
            KiboPrefs.setToolbarInSuggestionRow(this, checked)
            applySubControlsState(KiboPrefs.isToolbarEnabled(this))
        }
        body.addView(divider())
        body.addView(sharedRow)
        body.addView(divider())
        body.addView(modeSelector)
        body.addView(divider())
        body.addView(subtitleHint)
        body.addView(listContainer)

        fun renderLockState() {
            setViewTreeEnabled(body, !locked)
            if (!locked) {
                applySubControlsState(KiboPrefs.isToolbarEnabled(this))
            }
            menu.renderLock(locked)
        }

        menu = CardMenu(
            title = PAGE_TOOLBAR,
            previewHost = body,
            isLocked = { locked },
            onToggleLock = {
                locked = !locked
                KiboPrefs.setGroupLocked(this, KiboPrefs.SettingsGroup.TOOLBAR, locked)
                renderLockState()
            },
            onReset = {
                items = KiboPrefs.resetToolbarConfig(this)
                rebuildRows()
            }
        )
        header.addView(menu.view)

        rebuildRows()
        renderLockState()
        card.addView(body)
        addSection(PAGE_TOOLBAR, R.drawable.ic_set_toolbar, "Which tools show, in what order", card, body)
        return card
    }

    private fun createTwoOptionSelectorRow(
        title: String,
        subtitle: String,
        leftLabel: String,
        rightLabel: String,
        initialRightSelected: Boolean,
        onSelectionChanged: (Boolean) -> Unit
    ): LinearLayout {
        var rightSelected = initialRightSelected

        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        wrapper.addView(TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiColor(R.color.key_text))
        })

        wrapper.addView(TextView(this).apply {
            text = subtitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(uiColor(R.color.key_text))
            alpha = 0.7f
            setPadding(0, dp(2), 0, dp(10))
        })

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val leftBtn = Button(this).apply {
            text = leftLabel
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            minimumWidth = 0
            minimumHeight = 0
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f)
        }

        val rightBtn = Button(this).apply {
            text = rightLabel
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            minimumWidth = 0
            minimumHeight = 0
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f).apply {
                marginStart = dp(8)
            }
        }

        fun refresh() {
            leftBtn.setTextColor(uiColor(if (!rightSelected) R.color.key_enter_text else R.color.key_text))
            leftBtn.background = roundedBox(
                uiColor(if (!rightSelected) R.color.key_enter_bg else R.color.key_action_bg),
                10
            )
            rightBtn.setTextColor(uiColor(if (rightSelected) R.color.key_enter_text else R.color.key_text))
            rightBtn.background = roundedBox(
                uiColor(if (rightSelected) R.color.key_enter_bg else R.color.key_action_bg),
                10
            )
        }

        leftBtn.setOnClickListener {
            if (rightSelected) {
                rightSelected = false
                refresh()
                onSelectionChanged(false)
            }
        }

        rightBtn.setOnClickListener {
            if (!rightSelected) {
                rightSelected = true
                refresh()
                onSelectionChanged(true)
            }
        }

        refresh()
        bar.addView(leftBtn)
        bar.addView(rightBtn)
        wrapper.addView(bar)
        return wrapper
    }

    private fun buildDraggableToolbarRow(
        item: KiboPrefs.ToolbarItemConfig,
        items: MutableList<KiboPrefs.ToolbarItemConfig>,
        listContainer: LinearLayout
    ): LinearLayout {
        val normalBg = roundedBox(uiColor(R.color.key_action_bg), 10)
        val draggingBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(10).toFloat()
            setColor(uiColor(R.color.key_action_bg))
            setStroke(dp(2), uiColor(R.color.key_enter_bg))
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = normalBg
            setPadding(dp(6), dp(6), dp(10), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(6)
            }
        }

        val dragHandle = ImageView(this).apply {
            setImageResource(R.drawable.ic_drag_handle)
            imageTintList = ColorStateList.valueOf(uiColor(R.color.key_text))
            alpha = 0.65f
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Drag to reorder ${item.tool.title}"
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
        }

        val badgeParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply {
            marginStart = dp(4)
            marginEnd = dp(10)
        }

        val badgeView: View = if (item.tool.textLabel != null) {
            TextView(this).apply {
                text = item.tool.textLabel
                gravity = Gravity.CENTER
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(uiColor(R.color.key_text))
                layoutParams = badgeParams
            }
        } else {
            ImageView(this).apply {
                setImageResource(item.tool.iconRes)
                imageTintList = ColorStateList.valueOf(uiColor(R.color.key_text))
                scaleType = ImageView.ScaleType.CENTER
                layoutParams = badgeParams
            }
        }

        val titleView = TextView(this).apply {
            text = item.tool.title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiColor(R.color.key_text))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val checkBox = CheckBox(this).apply {
            isChecked = item.enabled
            buttonTintList = ColorStateList.valueOf(uiColor(R.color.key_enter_bg))
            setOnCheckedChangeListener { _, isChecked ->
                item.enabled = isChecked
                KiboPrefs.saveToolbarConfig(this@SettingsActivity, items)
            }
        }

        dragHandle.setOnTouchListener { v, event ->
            if (!v.isEnabled) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    row.background = draggingBg
                    row.elevation = dp(4).toFloat()
                    row.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                }
                MotionEvent.ACTION_MOVE -> {
                    val currentIndex = listContainer.indexOfChild(row)
                    if (currentIndex == -1) return@setOnTouchListener true
                    val pointerYInRow = event.y + v.top
                    val rowCenterY = row.top + pointerYInRow

                    if (rowCenterY < row.top && currentIndex > 0) {
                        val prevView = listContainer.getChildAt(currentIndex - 1)
                        if (rowCenterY < prevView.top + prevView.height / 2f) {
                            val moved = items.removeAt(currentIndex)
                            items.add(currentIndex - 1, moved)
                            listContainer.removeViewAt(currentIndex)
                            listContainer.addView(row, currentIndex - 1)
                            row.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                    } else if (rowCenterY > row.bottom && currentIndex < listContainer.childCount - 1) {
                        val nextView = listContainer.getChildAt(currentIndex + 1)
                        if (rowCenterY > nextView.top + nextView.height / 2f) {
                            val moved = items.removeAt(currentIndex)
                            items.add(currentIndex + 1, moved)
                            listContainer.removeViewAt(currentIndex)
                            listContainer.addView(row, currentIndex + 1)
                            row.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    row.background = normalBg
                    row.elevation = 0f
                    KiboPrefs.saveToolbarConfig(this@SettingsActivity, items)
                }
            }
            true
        }

        row.addView(dragHandle)
        row.addView(badgeView)
        row.addView(titleView)
        row.addView(checkBox)
        return row
    }

    private fun createThemeSelectorRow(
        initialMode: Int,
        onThemeSelected: (Int) -> Unit
    ): LinearLayout {
        var current = initialMode
        val options = listOf(
            KiboPrefs.THEME_DYNAMIC to "Dynamic",
            KiboPrefs.THEME_DARK to "Dark",
            KiboPrefs.THEME_AMOLED to "AMOLED",
            KiboPrefs.THEME_LIGHT to "Light"
        )
        val buttons = ArrayList<Button>(options.size)

        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        wrapper.addView(TextView(this).apply {
            text = "Color theme"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiColor(R.color.key_text))
        })

        wrapper.addView(TextView(this).apply {
            text = "Material You wallpaper palette or fixed dark/light theme"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(uiColor(R.color.key_text))
            alpha = 0.7f
            setPadding(0, dp(2), 0, dp(10))
        })

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        fun refreshButtons() {
            for (i in options.indices) {
                val (mode, _) = options[i]
                val selected = mode == current
                buttons[i].apply {
                    setTextColor(uiColor(if (selected) R.color.key_enter_text else R.color.key_text))
                    background = roundedBox(
                        uiColor(if (selected) R.color.key_enter_bg else R.color.key_action_bg),
                        20
                    )
                }
            }
        }

        for (i in options.indices) {
            val (mode, label) = options[i]
            val btn = Button(this).apply {
                text = label
                isAllCaps = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(4), 0, dp(4), 0)
                minimumWidth = 0
                minimumHeight = 0
                layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f).apply {
                    if (i > 0) marginStart = dp(6)
                }
                setOnClickListener {
                    if (current != mode) {
                        current = mode
                        refreshButtons()
                        onThemeSelected(mode)
                    }
                }
            }
            buttons.add(btn)
            bar.addView(btn)
        }

        refreshButtons()
        wrapper.addView(bar)
        return wrapper
    }

    private fun createLockableGroupCard(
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
    private inner class CardMenu(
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

    private fun addSection(title: String, icon: Int, summary: String, card: View, body: LinearLayout) {
        body.background = roundedBox(uiColor(R.color.key_bg), 26)
        body.setPadding(dp(18), dp(16), dp(18), dp(16))
        sections.add(Section(title, icon, summary, card, body))
    }

    private fun createCardContainer() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(20) }
    }

    /** The page title row; its back arrow shows while the page is open on its own. */
    private fun createCardHeader() = LinearLayout(this).apply {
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

    private fun iconButton(icon: Int, label: String, onClick: () -> Unit) = ImageView(this).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(uiColor(R.color.key_text))
        scaleType = ImageView.ScaleType.CENTER
        background = rippleBackground(22)
        contentDescription = label
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        setOnClickListener { onClick() }
    }

    /** A row of a list drawn as one rounded group: round outer corners, nearly square inner ones. */
    private fun groupedRow(position: Int, count: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = roundedBox(
            uiColor(R.color.kb_background),
            if (position == 0) 18 else 4,
            if (position == count - 1) 18 else 4
        )
        setPadding(dp(16), dp(6), dp(4), dp(6))
        minimumHeight = dp(56)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(2) }
    }

    private fun emptyListLabel(label: String) = TextView(this).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(uiColor(R.color.key_text))
        alpha = 0.6f
        setPadding(0, dp(4), 0, dp(8))
    }

    private fun cardTitle(label: String) = TextView(this).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        setTextColor(uiColor(R.color.key_text))
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    }

    private val mediumFont: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha shl 24)

    private fun rippleBackground(
        radiusDp: Int,
        fill: Int = android.graphics.Color.TRANSPARENT,
        bottomRadiusDp: Int = radiusDp
    ): RippleDrawable = RippleDrawable(
        ColorStateList.valueOf(withAlpha(uiColor(R.color.key_text), 0x1F)),
        roundedBox(fill, radiusDp, bottomRadiusDp),
        roundedBox(android.graphics.Color.WHITE, radiusDp, bottomRadiusDp)
    )

    private fun setViewTreeEnabled(view: View, enabled: Boolean) {
        view.isEnabled = enabled
        if (view is ViewGroup) {
            view.alpha = if (enabled) 1f else 0.45f
            for (i in 0 until view.childCount) {
                setViewTreeEnabled(view.getChildAt(i), enabled)
            }
        }
    }

    /**
     * Fits glide decoding to the recorded swipes, on demand or by itself every
     * [GlideTuner.RETUNE_EVERY] new swipes. What it says, and the notices after a run, are meant
     * to answer "did it help?" and "what do I do next?" without opening anything else.
     */
    private fun createGlideTuningSection(): View {
        val section = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        val status = subsectionSubtitle("")
        val percent = { share: Float -> "${(share * 100).roundToInt()}%" }
        var recorded: Int? = null
        lateinit var tune: Button
        lateinit var reset: Button
        lateinit var review: Button

        fun render() {
            val fit = KiboPrefs.getGlideCalibrationResult(this)
            val running = GlideTuner.isRunning
            tune.isEnabled = !running
            tune.alpha = if (running) 0.5f else 1f
            tune.text = if (running) "Tuning\u2026" else "Tune to my swipes"
            reset.visibility = if (!running && fit != null && fit.spec.isNotEmpty()) View.VISIBLE else View.GONE
            // As of the last replay: after a tuning run, or the last visit to the Swipes tab.
            val misread = KiboPrefs.getGlideMisreadWords(this)
            review.visibility = if (!running && misread > 0) View.VISIBLE else View.GONE
            review.text = if (misread == 1) "Review the word Kibo misreads" else "Review $misread words Kibo misreads"
            val count = recorded
            status.text = when {
                running -> "Tuning\u2026 about a minute. You can keep using the keyboard meanwhile."
                fit != null -> {
                    val at = KiboPrefs.getGlideTunedAt(this)
                    val how = if (KiboPrefs.wasGlideTunedAutomatically(this)) "Retuned by itself" else "Last tuned"
                    val whenText = if (at > 0) " " + DateUtils.getRelativeTimeSpanString(
                        at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS
                    ).toString().replaceFirstChar { it.lowercase() } else ""
                    val outcome = when {
                        !fit.changed && fit.spec.isNotEmpty() ->
                            "the tuning in use still read them best, ${percent(fit.after)} right at the first guess"
                        !fit.changed -> "the default settings read them best, ${percent(fit.after)} right at the first guess"
                        fit.spec.isEmpty() ->
                            "the default settings read them better, so Kibo went back to them " +
                                "(${percent(fit.current)} \u2192 ${percent(fit.after)} right at the first guess)"
                        else -> "right at the first guess ${percent(fit.current)} \u2192 ${percent(fit.after)} of the time"
                    }
                    "$how$whenText, on ${fit.swipes} swipes: $outcome."
                }
                count != null && count < GlideTuner.MIN_SWIPES ->
                    "Kibo can learn where your finger lands and how you swipe. It needs ${GlideTuner.MIN_SWIPES} " +
                        "recorded swipes: $count so far." +
                        if (KiboPrefs.isGlideRecordingEnabled(this)) "" else " Turn on Record swipes for tuning above."
                else -> "Kibo can learn where your finger lands and how you swipe, from your recorded swipes."
            }
        }

        fun refreshCount() {
            val appCtx = applicationContext
            Thread {
                val n = GlideSampleRecorder.count(appCtx)
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    recorded = n
                    glideSamplesSubtitle?.text = "$n swipes recorded"
                    render()
                }
            }.start()
        }

        fun report(outcome: GlideTuner.Outcome) {
            when (outcome) {
                is GlideTuner.Outcome.NotEnough -> showNotice(
                    "Tuning uses only swipes drawn on the keyboard as it is now, in the same layout and " +
                        "orientation, and needs ${GlideTuner.MIN_SWIPES} of them. ${outcome.recorded} are recorded in all.",
                    title = "Not enough swipes on this layout"
                )
                GlideTuner.Outcome.Busy -> showNotice(
                    "Kibo is already tuning in the background. The result will show here when it is done."
                )
                is GlideTuner.Outcome.Done -> {
                    val fit = outcome.fit
                    when {
                        !fit.changed -> showNotice(
                            "Your current settings already read your swipes best: right at the first guess " +
                                "${percent(fit.current)} of the time. Nothing was changed.",
                            title = "Nothing to improve"
                        )
                        fit.spec.isEmpty() -> showNotice(
                            "On your recent swipes the default settings read better (${percent(fit.after)} " +
                                "against ${percent(fit.current)}), so Kibo went back to them.",
                            title = "Back to the default settings"
                        )
                        else -> showNotice(
                            "Right at the first guess ${percent(fit.current)} \u2192 ${percent(fit.after)} of the time, " +
                                "on swipes kept aside to check.",
                            NoticeTone.SUCCESS,
                            title = "Glide typing tuned to you"
                        )
                    }
                }
            }
        }

        tune = createActionButton("Tune to my swipes") {
            val count = recorded
            if (count != null && count < GlideTuner.MIN_SWIPES) {
                val recording = KiboPrefs.isGlideRecordingEnabled(this)
                showNotice(
                    "Tuning needs ${GlideTuner.MIN_SWIPES} recorded swipes and there are $count. " +
                        if (recording) "Keep swiping as usual and try again later."
                        else "Turn on recording, then swipe as usual for a while.",
                    title = "Not enough swipes yet",
                    actionLabel = if (recording) null else "Turn on",
                    action = {
                        glideRecordingSwitch?.isChecked = true
                        render()
                    }
                )
                return@createActionButton
            }
            GlideTuner.tune(this) { outcome ->
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    refreshCount()
                    render()
                    report(outcome)
                }
            }
            render()
        }
        review = createActionButton("") {
            startActivity(
                Intent(this, LearnedWordsActivity::class.java)
                    .putExtra(LearnedWordsActivity.EXTRA_SHOW_SWIPES, true)
                    .putExtra(LearnedWordsActivity.EXTRA_MISREAD_ONLY, true)
            )
        }.apply {
            setTextColor(uiColor(R.color.key_text))
            background = rippleBackground(24, uiColor(R.color.key_action_bg))
        }
        reset = createActionButton("Back to the default settings") {
            val previous = KiboPrefs.getGlideCalibrationResult(this)
            val previousAt = KiboPrefs.getGlideTunedAt(this)
            val previousAuto = KiboPrefs.wasGlideTunedAutomatically(this)
            KiboPrefs.setGlideCalibration(this, null)
            render()
            showNotice(
                "Glide typing is back to its default settings.",
                actionLabel = "Undo",
                action = {
                    KiboPrefs.setGlideCalibration(this, previous, previousAuto, previousAt)
                    render()
                }
            )
        }.apply {
            setTextColor(uiColor(R.color.key_text))
            background = rippleBackground(24, uiColor(R.color.key_action_bg))
        }
        section.addView(subsectionTitle("Personal tuning"))
        section.addView(status)
        section.addView(tune)
        section.addView(reset)
        section.addView(review)
        section.addView(createSwitchRow(
            title = "Keep tuning as you swipe",
            subtitle = "Every ${GlideTuner.RETUNE_EVERY} new swipes, while the keyboard is hidden. A new tuning " +
                "replaces the one in use only if it reads your swipes better",
            initialValue = KiboPrefs.isGlideAutoTuneEnabled(this)
        ) { checked ->
            KiboPrefs.setGlideAutoTuneEnabled(this, checked)
        })
        render()
        // onResume counts, also after the keyboard recorded more or retuned while Settings was away.
        refreshGlideTuning = ::refreshCount
        return section
    }

    private fun View.findSwitch(): CompoundButton? = when (this) {
        is CompoundButton -> this
        is ViewGroup -> (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findSwitch() }
        else -> null
    }

    private fun subsectionTitle(label: String): TextView = TextView(this).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = mediumFont
        setTextColor(uiColor(R.color.key_text))
    }

    private fun subsectionSubtitle(label: String): TextView = TextView(this).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        setTextColor(uiColor(R.color.key_text))
        alpha = 0.7f
        setPadding(0, dp(2), 0, dp(8))
    }

    /** One chip per pair, each turned on or off by itself. */
    private fun createAutoPairSection(): View {
        val section = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        section.addView(subsectionTitle("Close brackets and quotes"))
        section.addView(subsectionSubtitle(
            "Typing an opening one writes its pair with the cursor in between, or wraps the selected text. " +
                "Typing the closing one steps over it, and Backspace on an empty pair removes both"
        ))
        val perRow = 4
        for (rowPairs in KiboPrefs.AUTO_PAIRS.chunked(perRow)) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
            }
            for ((i, pair) in rowPairs.withIndex()) {
                row.addView(autoPairChip(pair).apply {
                    if (i == perRow - 1) (layoutParams as LinearLayout.LayoutParams).marginEnd = 0
                })
            }
            section.addView(row)
        }
        return section
    }

    private fun autoPairChip(pair: String) = TextView(this).apply {
        text = "${pair[0]} ${pair[1]}"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        typeface = mediumFont
        contentDescription = "Close $pair automatically"
        setPadding(0, dp(10), 0, dp(10))
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(6)
        }
        fun render() {
            val on = pair in KiboPrefs.getAutoPairs(this@SettingsActivity)
            isSelected = on
            setTextColor(uiColor(if (on) R.color.key_enter_text else R.color.key_text))
            background = rippleBackground(16, uiColor(if (on) R.color.key_enter_bg else R.color.kb_background))
        }
        render()
        setOnClickListener {
            KiboPrefs.setAutoPairEnabled(this@SettingsActivity, pair, !isSelected)
            render()
        }
    }

    private fun createSegmentedSelector(
        options: List<Pair<Int, String>>,
        current: () -> Int,
        onSelect: (Int) -> Unit
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBox(uiColor(R.color.key_action_bg), 22)
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        val buttons = ArrayList<TextView>(options.size)

        fun refresh() {
            val selected = current()
            for (i in options.indices) {
                val active = options[i].first == selected
                buttons[i].setTextColor(uiColor(if (active) R.color.key_enter_text else R.color.key_text))
                buttons[i].background = if (active) roundedBox(uiColor(R.color.key_enter_bg), 20) else null
            }
        }

        for ((value, label) in options) {
            val btn = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(12), dp(8), dp(12), dp(8))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    onSelect(value)
                    refresh()
                }
            }
            buttons.add(btn)
            row.addView(btn)
        }
        refresh()
        return row
    }

    /**
     * Type a word (and the one before it) to see how the engine reads it: its candidates with
     * scores and counts, and the score below which letters no dictionary knows are kept.
     */
    private fun createAutocorrectDiagnostics(): View {
        val section = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        section.addView(subsectionTitle("Autocorrect diagnostics"))
        section.addView(subsectionSubtitle(
            "Type a word (cjao, say) and the one before it to see the candidates Kibo weighs, with their scores and dictionary counts. " +
                "A word no dictionary knows stays as typed unless a candidate scores above the bar shown"
        ))
        fun input(hintText: String) = EditText(this).apply {
            hint = hintText
            setSingleLine()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(uiColor(R.color.key_text))
            background = roundedBox(uiColor(R.color.key_action_bg), 10)
            setHintTextColor(withAlpha(uiColor(R.color.key_text), 0x80))
            setPadding(dp(12), dp(8), dp(12), dp(8))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val prevInput = input("Previous word").apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(8)
        }
        val wordInput = input("Typed word")
        section.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(8))
            addView(prevInput)
            addView(wordInput)
        })
        val output = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(uiColor(R.color.key_text))
            setTextIsSelectable(true)
        }
        section.addView(output)
        fun refresh() {
            val typed = wordInput.text?.toString()?.trim().orEmpty()
            val prev = prevInput.text?.toString()?.trim()?.lowercase().orEmpty()
            if (typed.isEmpty()) {
                output.text = ""
                return
            }
            val learned = KiboPrefs.getLearnedWords(this)[KrustBridge.safeLearnableWord(typed.lowercase())]
            val learnedState = when {
                learned == null -> "no"
                learned.confirmed -> "yes (${learned.freq})"
                else -> "pending, needs another use (${learned.freq})"
            }
            output.text = "typed: $typed  after: ${prev.ifEmpty { "-" }}\nlearned from you: $learnedState\n" +
                KrustBridge.safeExplainPrediction(typed, prev)
        }
        section.addView(createActionButton("Copy result") {
            val text = output.text?.toString().orEmpty()
            if (text.isEmpty()) return@createActionButton
            val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Kibo autocorrect diagnostics", text))
            noticeCopied("Diagnostics copied")
        })
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = refresh()
        }
        wordInput.addTextChangedListener(watcher)
        prevInput.addTextChangedListener(watcher)
        return section
    }

    private fun createColorSwatchRow(
        dialogTitle: String,
        current: () -> Int,
        presets: IntArray = PRESET_SWATCH_COLORS,
        onPick: (Int) -> Unit
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val swatchViews = ArrayList<View>(presets.size)

        fun refresh() {
            val selected = current()
            for (i in presets.indices) {
                val c = presets[i]
                swatchViews[i].background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    if (c == selected) {
                        setStroke(dp(3), uiColor(R.color.key_text))
                    } else {
                        setStroke(dp(1), uiColor(R.color.key_bg))
                    }
                }
            }
        }

        // Swatches share what the Custom button leaves, so large fonts never squeeze the button.
        for (colorVal in presets) {
            val swatch = View(this).apply {
                layoutParams = FrameLayout.LayoutParams(dp(30), dp(30))
                setOnClickListener {
                    onPick(colorVal)
                    refresh()
                }
            }
            swatchViews.add(swatch)
            row.addView(FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(swatch)
            })
        }

        row.addView(Button(this).apply {
            text = "Custom"
            contentDescription = "$dialogTitle, pick any color"
            isAllCaps = false
            isSingleLine = true
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = mediumFont
            setTextColor(uiColor(R.color.key_text))
            background = rippleBackground(16, uiColor(R.color.key_action_bg))
            stateListAnimator = null
            minWidth = 0
            minHeight = 0
            minimumWidth = 0
            minimumHeight = 0
            setPadding(dp(12), dp(8), dp(14), dp(8))
            // A color wheel dot marks it as the way to any color, beyond the presets.
            setCompoundDrawablesRelativeWithIntrinsicBounds(GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.SWEEP_GRADIENT
                colors = IntArray(7) { android.graphics.Color.HSVToColor(floatArrayOf(it * 60f, 0.85f, 1f)) }
                setSize(dp(16), dp(16))
            }, null, null, null)
            compoundDrawablePadding = dp(6)
            setOnClickListener {
                val picker = ColorPickerView(this@SettingsActivity, current(), KiboPrefs.getRecentColors(this@SettingsActivity))
                android.app.AlertDialog.Builder(this@SettingsActivity)
                    .setTitle(dialogTitle)
                    .setView(ScrollView(this@SettingsActivity).apply { addView(picker) })
                    .setPositiveButton("Apply") { _, _ ->
                        onPick(picker.color)
                        KiboPrefs.addRecentColor(this@SettingsActivity, picker.color)
                        refresh()
                    }
                    .setNegativeButton("Cancel", null)
                    .showStyled()
            }
        })
        refresh()
        return row
    }

    private fun divider(): View = View(this).apply {
        tag = DIVIDER_TAG
        setBackgroundColor(uiColor(R.color.key_text))
        alpha = 0.08f
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(1)
        ).apply {
            topMargin = dp(12)
            bottomMargin = dp(12)
        }
    }

    private fun createActionButton(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiColor(R.color.key_enter_text))
            background = rippleBackground(24, uiColor(R.color.key_enter_bg))
            stateListAnimator = null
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
            typeface = mediumFont
            setTextColor(uiColor(R.color.key_text))
        })

        labels.addView(TextView(this).apply {
            text = subtitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(uiColor(R.color.key_text))
            alpha = 0.7f
            setPadding(0, dp(2), 0, 0)
        })

        val toggle = materialSwitch(initialValue, onToggle)

        row.addView(labels)
        row.addView(toggle)
        row.background = rippleBackground(14)
        row.setPadding(0, dp(6), 0, dp(6))
        row.setOnClickListener { if (toggle.isEnabled) toggle.toggle() }
        return row
    }

    /** A row that opens a dialog; [subtitle] is read again whenever a setting changes. */
    private fun createTapRow(title: String, subtitle: () -> String, onClick: () -> Unit): LinearLayout {
        val summary = TextView(this).apply {
            text = subtitle()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(uiColor(R.color.key_text))
            alpha = 0.7f
            setPadding(0, dp(2), 0, 0)
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@SettingsActivity).apply {
                text = title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                typeface = mediumFont
                setTextColor(uiColor(R.color.key_text))
            })
            addView(summary)
            background = rippleBackground(14)
            setPadding(0, dp(6), 0, dp(6))
            setOnClickListener { onClick() }
        }.also { tapRowRefreshers.add { summary.text = subtitle() } }
    }

    private fun swipeUpCharsSummary(): String = when (val picked = KiboPrefs.getSwipeUpChoices(this).size) {
        0 -> "Pick which long-press character each letter shows in its corner and types on a swipe up, " +
            "here or by tapping a letter in the preview"
        1 -> "1 letter uses a character you picked"
        else -> "$picked letters use a character you picked"
    }

    // Candidates come from the active language and layout; a pick they stop offering is skipped, not lost.
    private fun showSwipeUpCharsDialog() {
        val lang = KiboPrefs.getActiveLanguage(this)
        val rows = KiboPrefs.getLetterRows(this, lang)
        val topRow = rows.first()
        val choices = KiboPrefs.getSwipeUpChoices(this)
        val letters = rows.joinToString("").filter {
            !KeyboardLayouts.letterAlternates(it.code, lang, false, topRow).isNullOrEmpty()
        }
        val labels = letters.map { ch ->
            val hint = KeyboardLayouts.letterHint(ch.code, lang, false, topRow, choices[ch])
            if (hint == choices[ch]) "$ch   →   $hint   (picked)" else "$ch   →   $hint"
        }
        val builder = android.app.AlertDialog.Builder(this)
            .setTitle("Corner characters")
            .setItems(labels.toTypedArray()) { _, which -> showSwipeUpCharPicker(letters[which], lang, topRow, backToList = true) }
            .setNegativeButton("Done", null)
        if (choices.isNotEmpty()) {
            builder.setNeutralButton("Reset all") { _, _ -> KiboPrefs.clearSwipeUpChoices(this) }
        }
        builder.showStyled()
    }

    private fun showSwipeUpCharPicker(letter: Char, lang: String, topRow: String, backToList: Boolean) {
        val options = KeyboardLayouts.letterAlternates(letter.code, lang, false, topRow).orEmpty()
        val default = KeyboardLayouts.letterHint(letter.code, lang, false, topRow)
        val current = KeyboardLayouts.letterHint(letter.code, lang, false, topRow, KiboPrefs.getSwipeUpChoices(this)[letter])
        val labels = options.map { if (it == default) "$it   (default)" else it.toString() }
        android.app.AlertDialog.Builder(this)
            .setTitle("Corner character for $letter")
            .setSingleChoiceItems(labels.toTypedArray(), options.indexOf(current ?: ' ')) { dialog, which ->
                val picked = options[which]
                KiboPrefs.setSwipeUpChoice(this, letter, picked.takeIf { it != default })
                dialog.dismiss()
                if (backToList) showSwipeUpCharsDialog()
            }
            .setNegativeButton(if (backToList) "Back" else "Cancel") { _, _ -> if (backToList) showSwipeUpCharsDialog() }
            .showStyled()
    }

    /** A letter tapped in a preview: its picker, while the corner shows it or a swipe up types it. */
    private fun pickCornerCharFromPreview(letter: Char) {
        if (!KiboPrefs.isKeyHintsEnabled(this) && !KiboPrefs.isSwipeUpAlternateEnabled(this)) {
            showNotice("Turn on key hints or swipe up for the corner character to pick one.", NoticeTone.INFO)
            return
        }
        // The preview sits on other cards too, so it must not get round the Appearance lock.
        if (KiboPrefs.isGroupLocked(this, KiboPrefs.SettingsGroup.APPEARANCE)) {
            showNotice("Unlock Appearance & Theme to change corner characters.", NoticeTone.INFO)
            return
        }
        val lang = KiboPrefs.getActiveLanguage(this)
        val topRow = KiboPrefs.getLetterRows(this, lang).first()
        if (KeyboardLayouts.letterAlternates(letter.code, lang, false, topRow).isNullOrEmpty()) {
            showNotice("$letter has no other characters to pick from.", NoticeTone.INFO)
            return
        }
        showSwipeUpCharPicker(letter, lang, topRow, backToList = false)
    }

    private fun materialSwitch(checked: Boolean, onToggle: (Boolean) -> Unit): MaterialSwitch {
        val onSurface = uiColor(R.color.key_text)
        return MaterialSwitch(
            this,
            accent = uiColor(R.color.key_enter_bg),
            onAccent = uiColor(R.color.key_enter_text),
            outline = withAlpha(onSurface, 0x99),
            offTrack = withAlpha(onSurface, 0x14)
        ).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
        }
    }

    private fun createPrecisionSliderRow(
        title: String,
        subtitle: String,
        min: Int,
        max: Int,
        initial: Int,
        unit: String,
        step: Int = 1,
        formatValue: ((Int) -> String)? = null,
        defaultValue: Int? = null,
        onValueChanged: (Int) -> Unit
    ): LinearLayout {
        var current = initial.coerceIn(min, max)
        fun display(v: Int): String = formatValue?.invoke(v) ?: "$v $unit"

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
            setTextColor(uiColor(R.color.key_text))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })

        val valueText = TextView(this).apply {
            text = display(current)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiColor(R.color.key_enter_bg))
            background = rippleBackground(14, withAlpha(uiColor(R.color.key_enter_bg), 0x1F))
            setPadding(dp(12), dp(6), dp(12), dp(6))
            contentDescription = "$title: tap to type a value"
        }
        header.addView(valueText)
        wrapper.addView(header)

        wrapper.addView(TextView(this).apply {
            text = subtitle
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(uiColor(R.color.key_text))
            alpha = 0.7f
            setPadding(0, dp(2), 0, dp(8))
        })

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val seekBar = SeekBar(this).apply {
            val accent = ColorStateList.valueOf(uiColor(R.color.key_enter_bg))
            progressTintList = accent
            thumbTintList = accent
            progressBackgroundTintList = ColorStateList.valueOf(withAlpha(uiColor(R.color.key_text), 0x40))
            this.max = (max - min) / step
            progress = (current - min) / step
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(6)
                marginEnd = dp(6)
            }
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
                valueText.text = display(current)
                seekBar.progress = (current - min) / step
                onValueChanged(current)
            }
        }

        val decBtn = createStepButton("\u2212") { updateValue(current - step) }
        val incBtn = createStepButton("+") { updateValue(current + step) }
        valueText.setOnClickListener {
            promptNumber(title, min, max, step, unit, current, defaultValue) { updateValue(it) }
        }

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val v = (min + progress * step).coerceIn(min, max)
                    if (v != current) {
                        current = v
                        valueText.text = display(current)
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

    private fun createIntSettingSlider(
        title: String,
        subtitle: String,
        setting: KiboPrefs.IntSetting,
        unit: String
    ) = createPrecisionSliderRow(
        title = title,
        subtitle = subtitle,
        min = setting.min,
        max = setting.max,
        initial = setting.get(this),
        unit = unit,
        defaultValue = setting.default
    ) { setting.set(this, it) }

    /** Typed entry for a slider: out-of-range values are clamped and snapped to [step], never rejected. */
    private fun promptNumber(
        title: String,
        min: Int,
        max: Int,
        step: Int,
        unit: String,
        current: Int,
        defaultValue: Int?,
        onPick: (Int) -> Unit
    ) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or (if (min < 0) InputType.TYPE_NUMBER_FLAG_SIGNED else 0)
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setText(current.toString())
            selectAll()
            hint = "$min\u2013$max"
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), 0)
            addView(input)
            addView(subsectionSubtitle(
                "Between $min and $max $unit" + if (step > 1) ", in steps of $step" else ""
            ))
        }

        // False keeps the dialog open, with the problem shown on the field itself.
        fun commit(): Boolean {
            val typed = input.text?.toString()?.trim()?.toIntOrNull()
            if (typed == null) {
                input.error = "Enter a whole number"
                return false
            }
            val snapped = (min + Math.round((typed.coerceIn(min, max) - min) / step.toFloat()) * step).coerceIn(min, max)
            if (snapped != typed) {
                val steps = if (step > 1) ", in steps of $step" else ""
                showNotice("Set to $snapped $unit, the nearest allowed value ($min\u2013$max$steps).")
            }
            onPick(snapped)
            return true
        }

        val builder = android.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setPositiveButton("Set", null)
            .setNegativeButton("Cancel", null)
        if (defaultValue != null) {
            builder.setNeutralButton("Default ($defaultValue)") { _, _ -> onPick(defaultValue) }
        }
        val dialog = builder.create()
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                if (commit()) dialog.dismiss()
                true
            } else {
                false
            }
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        SettingsTheme.styleDialog(dialog)
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener { if (commit()) dialog.dismiss() }
        input.requestFocus()
    }

    private fun createStepButton(symbol: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = symbol
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(uiColor(R.color.key_text))
            background = rippleBackground(18, uiColor(R.color.key_action_bg))
            stateListAnimator = null
            setPadding(0, 0, 0, 0)
            minimumWidth = 0
            minimumHeight = 0
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            setOnClickListener { onClick() }
        }

    private fun roundedBox(color: Int, radiusDp: Int, bottomRadiusDp: Int = radiusDp): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            val top = dp(radiusDp).toFloat()
            val bottom = dp(bottomRadiusDp).toFloat()
            cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
            setColor(color)
        }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
}