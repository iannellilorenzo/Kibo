package com.iannox.kibo

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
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
        internal const val REQ_EXPORT_SETTINGS = 207
        internal const val REQ_IMPORT_SETTINGS = 208
        private const val REQUEST_MEDIA_PERMISSION = 209

        /** Plain "w" may leave the end of a longer file in place. */
        internal const val OVERWRITE = "wt"

        internal const val DIVIDER_TAG = "divider"
        private const val STATE_PAGE = "page"
        private const val STATE_NOTICE = "notice"
        private const val STATE_BACKUP_CHOICES = "backup_choices"
        /** The title resource of the page to open on, as the keyboard asks for one. */
        const val EXTRA_PAGE = "open_page"
        /** Asks for access to the photos on opening, which a keyboard cannot do itself. */
        const val EXTRA_ASK_PHOTO_ACCESS = "request_media_permission"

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

    internal lateinit var pages: SettingsPages
        private set
    private lateinit var setupCard: LinearLayout

    internal val keyboardPreviews = ArrayList<KeyboardPreviewView>()
    // Rows that restate a saved setting, which a dialog, the preview or the keyboard may change.
    internal val settingRowRefreshers = ArrayList<() -> Unit>()
    // What to export, kept while the system file picker is open: the screen may be rebuilt behind it.
    internal var backupChoices = DEFAULT_BACKUP_CHOICES
    internal var openCardMenu: PopupWindow? = null
    // Shown once the screen is rebuilt: a notice goes away with the views recreate() drops.
    internal var noticeAfterRecreate: String? = null
    // Pickers whose colors follow the theme, filled in as their cards are built.
    internal val themeDependentRefreshers = ArrayList<() -> Unit>()
    internal var refreshSpellCheckerState: (() -> Unit)? = null

    // Any saved change may restyle the keyboard; redrawing the sketches is cheap.
    private val previewRefresher = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        for (preview in keyboardPreviews) preview.refresh()
        for (refresh in settingRowRefreshers) refresh()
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

        if (savedInstanceState == null) askPhotoAccess(intent)
        savedInstanceState?.getBooleanArray(STATE_BACKUP_CHOICES)?.let { backupChoices = it }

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
        pages = SettingsPages(this, root)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val hPad = dp(16)
            setPadding(hPad, dp(12), hPad, dp(16))
        }

        addTitle(container)

        setupCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }.also { container.addView(it) }
        refreshSetupCard()

        val categoriesIndex = container.childCount

        container.addView(createAppearanceCard())
        container.addView(createToolbarCustomizationCard())
        container.addView(createClipboardCard())
        container.addView(createLayoutCard())
        container.addView(createCorrectionCard())
        container.addView(createDictionariesCard())
        container.addView(createGlideCard())
        container.addView(createFeedbackCard())
        container.addView(createPreferencesCard())
        pages.addHomeTo(container, categoriesIndex)
        root.addView(container)

        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = true
            isFocusableInTouchMode = true
            // It only holds the focus so no field opens the keyboard: with a hardware keyboard the
            // highlight would grey out the whole screen.
            defaultFocusHighlightEnabled = false
            setBackgroundColor(uiColor(R.color.kb_background))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            addView(root)
            addView(createTestFooter())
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
            intent?.getIntExtra(EXTRA_PAGE, 0)
        } else {
            savedInstanceState.getInt(STATE_PAGE)
        }
        pages.open(page ?: 0, animate = false)
        savedInstanceState?.getString(STATE_NOTICE)?.let { showNotice(it, NoticeTone.SUCCESS) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        askPhotoAccess(intent)
        if (intent.hasExtra(EXTRA_PAGE)) pages.open(intent.getIntExtra(EXTRA_PAGE, 0))
    }

    private fun askPhotoAccess(intent: Intent) {
        if (intent.getBooleanExtra(EXTRA_ASK_PHOTO_ACCESS, false) && !ClipboardHistory.hasScreenshotReadPermission(this)) {
            requestPermissions(arrayOf(ClipboardHistory.screenshotReadPermission), REQUEST_MEDIA_PERMISSION)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_PAGE, pages.openTitle)
        outState.putString(STATE_NOTICE, noticeAfterRecreate)
        outState.putBooleanArray(STATE_BACKUP_CHOICES, backupChoices)
    }

    // Android 12 path: OnBackInvokedCallback needs API 33.
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!pages.handleBack()) super.onBackPressed()
    }

    internal fun noticeSaved(ok: Boolean, done: String) =
        if (ok) showNotice(done, NoticeTone.SUCCESS)
        else showNotice(getString(R.string.file_not_written), NoticeTone.ERROR, title = getString(R.string.not_saved))

    // Android 13 and later confirm every copy themselves; a second message would only repeat it.
    internal fun noticeCopied(message: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) showNotice(message, NoticeTone.SUCCESS)
    }

    override fun onResume() {
        super.onResume()
        learnedWordsButton?.text = getString(R.string.manage_words_count, LearnedVocabulary.entries(this).size)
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

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The input method picker is a dialog: closing it refocuses this window without onResume.
        if (hasFocus) {
            refreshSetupCard()
            refreshSpellCheckerState?.invoke()
        }
    }

    private fun refreshSetupCard() = refreshSetupCard(setupCard)

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return

        when (requestCode) {
            REQ_EXPORT_SETTINGS -> exportSettingsTo(uri)
            REQ_IMPORT_SETTINGS -> importSettingsFrom(uri)
            REQ_EXPORT_GLIDE_SAMPLES -> inBackground({
                contentResolver.openOutputStream(uri, OVERWRITE)?.use { GlideSampleRecorder.exportTo(this, it) }
            }) { noticeSaved(it != null, getString(R.string.swipes_exported)) }
            REQ_IMPORT_DICT -> importDictionaryFrom(uri)
            REQ_IMPORT_PERSONAL -> importPersonalWordsFrom(uri)
        }
    }

    /** Files can run to megabytes or come from a slow cloud: [work] runs off the main thread, and [done] gets null if it failed. */
    internal fun <T> inBackground(work: () -> T?, done: (T?) -> Unit) = Thread {
        val result = try {
            work()
        } catch (_: Exception) {
            null
        }
        runOnUiThread { if (!isDestroyed) done(result) }
    }.start()

    internal fun queryFileDisplayName(uri: Uri): String {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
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

    internal val mediumFont: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
}
