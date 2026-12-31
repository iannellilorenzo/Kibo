package com.iannox.kibo

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import com.iannox.kibo.clipboard.ClipShareActivity
import com.iannox.kibo.clipboard.Screenshots
import com.iannox.kibo.learning.GlideSampleRecorder
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.settings.AppIcon
import com.iannox.kibo.settings.Changeables
import com.iannox.kibo.settings.ChangedSection
import com.iannox.kibo.settings.DEFAULT_BACKUP_CHOICES
import com.iannox.kibo.settings.FontSection
import com.iannox.kibo.settings.GlideTuningSection
import com.iannox.kibo.settings.KeyboardPreviewView
import com.iannox.kibo.settings.OwnIcon
import com.iannox.kibo.settings.OwnIconSection
import com.iannox.kibo.settings.PersonalWordsSection
import com.iannox.kibo.settings.SettingsBackup.Part
import com.iannox.kibo.settings.SettingsPages
import com.iannox.kibo.settings.SetupActivity
import com.iannox.kibo.settings.ThemeSection
import com.iannox.kibo.settings.WhatsAppSection
import com.iannox.kibo.settings.addTitle
import com.iannox.kibo.settings.backupChoicesFrom
import com.iannox.kibo.settings.createAppearanceCard
import com.iannox.kibo.settings.createBackupCard
import com.iannox.kibo.settings.createClipboardCard
import com.iannox.kibo.settings.createCorrectionCard
import com.iannox.kibo.settings.createEmojiCard
import com.iannox.kibo.settings.createFeedbackCard
import com.iannox.kibo.settings.createGesturesCard
import com.iannox.kibo.settings.createGlideCard
import com.iannox.kibo.settings.createHelpersCard
import com.iannox.kibo.settings.createLanguagesCard
import com.iannox.kibo.settings.createLayoutCard
import com.iannox.kibo.settings.createPreferencesCard
import com.iannox.kibo.settings.createStatsCard
import com.iannox.kibo.settings.createStickersCard
import com.iannox.kibo.settings.createTestField
import com.iannox.kibo.settings.createToolbarCustomizationCard
import com.iannox.kibo.settings.exportSettingsTo
import com.iannox.kibo.settings.exportStickersTo
import com.iannox.kibo.settings.goBackToCopy
import com.iannox.kibo.settings.importDictionaryFrom
import com.iannox.kibo.settings.importPersonalWordsFrom
import com.iannox.kibo.settings.importSettingsFrom
import com.iannox.kibo.settings.importStickersFrom
import com.iannox.kibo.settings.onBackupFolderPicked
import com.iannox.kibo.settings.plainCard
import com.iannox.kibo.settings.refreshImportedDictionaries
import com.iannox.kibo.settings.refreshLearnedCount
import com.iannox.kibo.settings.refreshSetup
import com.iannox.kibo.settings.reloadDictionaries
import com.iannox.kibo.settings.storedBackupChoices
import com.iannox.kibo.stickers.StickerSharing
import com.iannox.kibo.stickers.readUpTo
import com.iannox.kibo.themes.OwnThemes
import com.iannox.kibo.themes.ThemeSlot
import com.iannox.kibo.ui.BoxLook
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.ScreenTheme
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.follow
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.padForSystemBarsAndKeyboard
import com.iannox.kibo.ui.paintPage
import com.iannox.kibo.ui.pickedMedia
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.words.ContactNames
import com.iannox.kibo.words.KiboDictionaryLoader
import com.iannox.kibo.words.LanguageSettings

class SettingsActivity : Activity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        ScreenTheme.applyTo(this, newBase)
    }

    companion object {
        internal const val REQ_IMPORT_DICT = 204
        internal const val REQ_IMPORT_PERSONAL = 205
        internal const val REQ_EXPORT_GLIDE_SAMPLES = 206
        internal const val REQ_EXPORT_SETTINGS = 207
        internal const val REQ_IMPORT_SETTINGS = 208
        internal const val REQ_THEME_PHOTO = 210
        internal const val REQ_THEME_FILE = 211
        internal const val REQ_FONT = 212
        internal const val REQ_EXPORT_STICKERS = 213
        internal const val REQ_IMPORT_STICKERS = 214
        private const val REQUEST_MEDIA_PERMISSION = 209
        private const val REQUEST_CONTACTS_PERMISSION = 215
        private const val REQ_BACKUP_FOLDER = 216
        internal const val REQ_OWN_ICON = 217
        private const val REQ_SETUP = 218
        internal const val REQ_MORE_PHOTOS = 219

        /** What the settings had on screen, for those that take their place in [startAgainFrom]. */
        private var handedOver: Bundle? = null

        /** Plain "w" may leave the end of a longer file in place. */
        internal const val OVERWRITE = "wt"

        private const val STATE_PAGE = "page"
        private const val STATE_SCROLL = "scroll"
        private const val STATE_NOTICE = "notice"
        private const val STATE_OFFERS_COPY = "offers_copy"
        private const val STATE_BACKUP_CHOICES = "backup_choices"
        private const val STATE_BACKUP_LEFT_OUT = "backup_left_out"
        private const val STATE_THEME = "theme_to_open"
        private const val STATE_THEME_SLOT = "theme_slot"
        /** The title resource of the page to open on, as the keyboard asks for one. */
        private const val EXTRA_PAGE = "open_page"
        /** Asks for access to the photos on opening, which a keyboard cannot do itself. */
        private const val EXTRA_ASK_PHOTO_ACCESS = "request_media_permission"

        /** From the keyboard: an open Settings is reused, and switches to [page] in [onNewIntent]. */
        internal fun open(context: Context, page: Int? = null, askPhotoAccess: Boolean = false) {
            val intent = Intent(context, SettingsActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (page != null) intent.putExtra(EXTRA_PAGE, page)
            if (askPhotoAccess) intent.putExtra(EXTRA_ASK_PHOTO_ACCESS, true)
            context.startActivity(intent)
        }

        internal val DARK_SWATCH_COLORS = intArrayOf(
            0xFF000000.toInt(),
            0xFF202124.toInt(),
            0xFF2D2F33.toInt(),
            0xFF3C4043.toInt(),
            0xFF5F6368.toInt()
        )
    }

    internal lateinit var pages: SettingsPages
        private set
    internal val changeables = Changeables(this)
    /** What all on screen was made in. */
    private lateinit var screenLook: BoxLook
    private lateinit var setupCard: LinearLayout
    private lateinit var versionSign: TextView
    internal val titleIcon by lazy { ImageView(this) }
    internal var ownIconSection: OwnIconSection? = null
    internal var whatsAppSection: WhatsAppSection? = null

    internal val keyboardPreviews = ArrayList<KeyboardPreviewView>()
    // Rows that restate a saved setting, which a dialog, the preview or the keyboard may change.
    internal val settingRowRefreshers = ArrayList<() -> Unit>()
    // What to export, kept while the system file picker is open: the screen may be rebuilt behind it.
    internal var backupChoices = DEFAULT_BACKUP_CHOICES
    internal var backupLeftOut = emptyMap<Part, Set<String>>()
    internal var backupPassword: String? = null
    internal var openCardMenu: PopupWindow? = null
    // Shown once the screen is rebuilt: a notice goes away with the views recreate() drops.
    internal var noticeAfterRecreate: String? = null
    internal var offersCopyAfterRecreate = false
    // Pickers whose colors follow the theme, filled in as their cards are built.
    internal val themeDependentRefreshers = ArrayList<() -> Unit>()
    internal var refreshSpellCheckerState: (() -> Unit)? = null

    // Any saved change may restyle the keyboard; redrawing the sketches is cheap.
    private val previewRefresher = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        for (preview in keyboardPreviews) preview.refresh()
        for (refresh in settingRowRefreshers) refresh()
        followLook()
    }

    internal var importedDictionaries: LinearLayout? = null
    internal var personalWords: PersonalWordsSection? = null
    internal var learnedWordsButton: Button? = null
    internal var glideTuning: GlideTuningSection? = null
    internal var themeSection: ThemeSection? = null
    internal var fontSection: FontSection? = null
    /** Null until the user turns to one: see [shownThemeSlot]. */
    internal var pickedThemeSlot: ThemeSlot? = null
    /** Which of two themes [themeSection] is on: the one of the moment, until the user turns to the other. */
    internal val shownThemeSlot: ThemeSlot
        get() = pickedThemeSlot?.takeIf { it in ThemeSlot.inUse(this) } ?: ThemeSlot.current(this)
    /** A theme from another app the user has yet to accept, asked about again if the phone turns. */
    internal var themeToOpen: Uri? = null

    /** How strong the style of the screens is shows at once; another one takes a screen made anew. */
    private fun followLook() {
        val look = BoxLook.ofScreens(this)
        if (look == screenLook || look.style != screenLook.style) return
        // Buttons are of it too.
        if (look.second != screenLook.second || look.tint != screenLook.tint) return recreate()
        screenLook = look
        window.decorView.follow(look)
        // Pages made ahead are in no window until one is opened.
        for (page in pages.all) if (page.isMade && !page.card.view.isAttachedToWindow) page.card.view.follow(look)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Hide redundant system ActionBar so the custom Kibo header sits flush at the top
        actionBar?.hide()
        screenLook = BoxLook.ofScreens(this)

        val state = savedInstanceState ?: handedOver
        handedOver = null
        AppIcon.noteDown(this)
        OwnIcon.moveOnlyOne(this)

        if (state == null) askPhotoAccess(intent)
        state?.getString(STATE_BACKUP_CHOICES)?.let { backupChoices = backupChoicesFrom(it) }
        state?.getBundle(STATE_BACKUP_LEFT_OUT)?.let { out -> backupLeftOut = out.keySet().associate { Part.valueOf(it) to out.getStringArray(it).orEmpty().toSet() } }
        state?.getString(STATE_THEME_SLOT)?.let { pickedThemeSlot = ThemeSlot.valueOf(it) }

        EngineSettings.sync(this)
        // A reset or an import, which lead here, may have changed them.
        StickerSharing.sync(this)
        ClipShareActivity.sync(this)
        // The diagnostics read the engine, which the keyboard may not have filled in this process yet.
        KiboDictionaryLoader.ensureLoadedAsync(this)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
        }
        pages = SettingsPages(this, scroll)
        scroll.addView(createPages())
        val (openTest, testBar) = createTestField()
        val root = column {
            isFocusable = true
            isFocusableInTouchMode = true
            // It only holds the focus so no field opens the keyboard: with a hardware keyboard the
            // highlight would grey out the whole screen.
            defaultFocusHighlightEnabled = false
            paintPage()
            padForSystemBarsAndKeyboard()
            addView(FrameLayout(context).apply {
                addView(scroll)
                addView(openTest, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(16), dp(16)) })
            }, LinearLayout.LayoutParams(MATCH, 0, 1f))
            addView(testBar)
        }
        setContentView(root)
        KiboPrefs.registerChangeListener(this, previewRefresher)
        root.requestApplyInsets()
        // A reset or an import recreates the activity: stay on the page it happened on, even home.
        val page = if (state == null) intent?.getIntExtra(EXTRA_PAGE, 0) else state.getInt(STATE_PAGE)
        pages.open(page ?: 0, animate = false)
        // After that of the page, which starts from its top.
        state?.getInt(STATE_SCROLL)?.let { scroll.post { scroll.scrollTo(0, it) } }
        state?.getString(STATE_NOTICE)?.let {
            if (state.getBoolean(STATE_OFFERS_COPY)) {
                showNotice(it, NoticeTone.SUCCESS, actionLabel = getString(R.string.settings_before)) { goBackToCopy() }
            } else showNotice(it, NoticeTone.SUCCESS)
        }
        if (state == null && intent?.action != Intent.ACTION_VIEW && page == 0 && SetupActivity.isWanted(this)) openSetup()
        if (state == null) openThemeFile(intent)
        else state.getString(STATE_THEME)?.let { askAboutTheme(Uri.parse(it)) }
    }

    @Suppress("DEPRECATION")
    internal fun openSetup() = startActivityForResult(Intent(this, SetupActivity::class.java), REQ_SETUP)

    /** A theme touched in another app, as a chat it was sent in. */
    private fun openThemeFile(intent: Intent) {
        val uri = intent.data?.takeIf { intent.action == Intent.ACTION_VIEW } ?: return
        // Coming back from the recent apps brings the same intent again.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        askAboutTheme(uri)
    }

    private fun askAboutTheme(uri: Uri) {
        themeToOpen = uri
        pages.open(R.string.page_appearance, animate = false)
        // It becomes the keyboard's theme, not the one for later.
        themeSection?.show(null)
        themeSection?.onFilePicked(uri, asked = false)
    }

    /** The home page: its header and what lists the pages, which come below it as they are opened. */
    private fun createPages() = column {
        // The last row can be scrolled clear of the button over the page.
        setPadding(dp(16), dp(12), dp(16), dp(88))
        versionSign = addTitle(this)
        setupCard = column { layoutParams = fullWidth().apply { bottomMargin = dp(12) } }
        addView(setupCard)
        refreshSetupCard()
        val listAt = childCount
        pages.startGroup(R.string.home_look)
        pages.add(SettingsGroup.APPEARANCE.name, R.string.page_appearance, R.drawable.ic_set_palette, R.string.page_appearance_summary) { createAppearanceCard() }
        pages.add(SettingsGroup.LAYOUT.name, R.string.page_layout, R.drawable.ic_set_keyboard, R.string.page_layout_summary) { createLayoutCard() }
        pages.add(SettingsGroup.TOOLBAR.name, R.string.page_toolbar, R.drawable.ic_set_toolbar, R.string.page_toolbar_summary) { createToolbarCustomizationCard() }
        pages.startGroup(R.string.home_writing)
        pages.add(SettingsGroup.TYPING.name, R.string.page_typing, R.drawable.ic_set_typing, R.string.page_typing_summary) { createCorrectionCard() }
        pages.add(SettingsGroup.GLIDE.name, R.string.page_glide, R.drawable.ic_set_gesture, R.string.page_glide_summary) { createGlideCard() }
        pages.add("LANGUAGES", R.string.page_dictionaries, R.drawable.ic_set_book, R.string.page_dictionaries_summary) { createLanguagesCard() }
        pages.add(SettingsGroup.HELPERS.name, R.string.page_helpers, R.drawable.ic_set_helpers, R.string.page_helpers_summary) { createHelpersCard() }
        pages.startGroup(R.string.home_touch)
        pages.add(SettingsGroup.GESTURES.name, R.string.page_gestures, R.drawable.ic_set_touch, R.string.page_gestures_summary) { createGesturesCard() }
        pages.add(SettingsGroup.FEEDBACK.name, R.string.page_feedback, R.drawable.ic_set_vibration, R.string.page_feedback_summary) { createFeedbackCard() }
        pages.startGroup(R.string.home_content)
        pages.add(SettingsGroup.EMOJI.name, R.string.page_emoji, R.drawable.ic_key_emoji, R.string.page_emoji_summary) { createEmojiCard() }
        pages.add(SettingsGroup.STICKERS.name, R.string.page_stickers, R.drawable.ic_tb_stickers, R.string.page_stickers_summary) { createStickersCard() }
        pages.add(SettingsGroup.CLIPBOARD.name, R.string.page_clipboard, R.drawable.ic_tb_clipboard, R.string.page_clipboard_summary) { createClipboardCard() }
        pages.startGroup(R.string.home_kibo)
        pages.add("STATS", R.string.page_stats, R.drawable.ic_set_stats, R.string.page_stats_summary) { createStatsCard() }
        pages.add("PREFERENCES", R.string.page_preferences, R.drawable.ic_tb_settings, R.string.page_preferences_summary) { createPreferencesCard() }
        val changed = ChangedSection(this@SettingsActivity)
        pages.add("CHANGED", R.string.page_changed, R.drawable.ic_set_changed, R.string.page_changed_summary, changed::onShown) {
            plainCard(R.string.page_changed, changed.body)
        }
        pages.add("BACKUP", R.string.backup_title, R.drawable.ic_set_backup, R.string.page_backup_summary) { createBackupCard() }
        pages.addHomeTo(this, listAt)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        askPhotoAccess(intent)
        openThemeFile(intent)
        if (intent.hasExtra(EXTRA_PAGE)) pages.open(intent.getIntExtra(EXTRA_PAGE, 0))
    }

    /** Closes the settings and opens them from another of Kibo's [icons][icon], as they are left. */
    internal fun startAgainFrom(icon: ComponentName) {
        handedOver = Bundle().also(::onSaveInstanceState)
        // A task of its own: Android closes the whole of one that has anything from an icon no longer there.
        startActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(icon)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        )
        finishAndRemoveTask()
    }

    private fun askPhotoAccess(intent: Intent) {
        if (intent.getBooleanExtra(EXTRA_ASK_PHOTO_ACCESS, false) && !Screenshots.canRead(this)) askForPhotos()
    }

    internal fun askForPhotos() = requestPermissions(arrayOf(Screenshots.readPermission), REQUEST_MEDIA_PERMISSION)

    internal fun askForContacts() = requestPermissions(arrayOf(ContactNames.PERMISSION), REQUEST_CONTACTS_PERMISSION)

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_PAGE, pages.openTitle)
        outState.putInt(STATE_SCROLL, pages.scroll.scrollY)
        outState.putString(STATE_NOTICE, noticeAfterRecreate)
        outState.putBoolean(STATE_OFFERS_COPY, offersCopyAfterRecreate)
        outState.putString(STATE_BACKUP_CHOICES, storedBackupChoices(backupChoices))
        outState.putBundle(STATE_BACKUP_LEFT_OUT, Bundle().apply { for ((part, ids) in backupLeftOut) putStringArray(part.name, ids.toTypedArray()) })
        outState.putString(STATE_THEME, themeToOpen?.toString())
        outState.putString(STATE_THEME_SLOT, pickedThemeSlot?.name)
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

    internal fun copyText(label: String, text: String, done: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
        // Android 13 and later confirm every copy themselves; a second message would only repeat it.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) showNotice(done, NoticeTone.SUCCESS)
    }

    override fun onResume() {
        super.onResume()
        refreshLearnedCount()
        refreshSetupCard()
        glideTuning?.refresh()
        whatsAppSection?.refresh()
        themeSection?.player?.resume()
        // The keyboard counts .dict files imported before 0.11.0 the first time it loads them.
        refreshImportedDictionaries()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        if (requestCode == REQUEST_CONTACTS_PERMISSION) {
            if (granted) reloadDictionaries() else LanguageSettings.CONTACT_NAMES.set(this, false)
        }
        // Some rows are there only while a permission is missing.
        for (refresh in themeDependentRefreshers) refresh()
        // Once denied for good, Android answers without a dialog: what asked for it would look dead.
        val asked = permissions.firstOrNull() ?: return
        if (!granted && !shouldShowRequestPermissionRationale(asked)) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }

    override fun onPause() {
        super.onPause()
        themeSection?.player?.pause()
    }

    override fun onDestroy() {
        KiboPrefs.unregisterChangeListener(this, previewRefresher)
        openCardMenu?.dismiss()
        themeSection?.player?.release()
        // The notice that offers it back goes with the screen.
        if (isFinishing) OwnThemes.forgetDeleted(this)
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

    private fun refreshSetupCard() = refreshSetup(setupCard, versionSign)

    /** Any file: managers give the types Kibo reads all sorts of names, and some of them none. */
    internal fun openFile(request: Int, vararg types: String = arrayOf("*/*")) = pickFile(
        Intent(Intent.ACTION_OPEN_DOCUMENT).setType(types.singleOrNull() ?: "*/*").putExtra(Intent.EXTRA_MIME_TYPES, types), request
    )

    internal fun createFile(name: String, type: String, request: Int) =
        pickFile(Intent(Intent.ACTION_CREATE_DOCUMENT).setType(type).putExtra(Intent.EXTRA_TITLE, name), request)

    private fun pickFile(picker: Intent, request: Int) = pick(picker.addCategory(Intent.CATEGORY_OPENABLE), request)

    /** Wherever the settings have the icon in use, once it is another. */
    internal fun showOwnIcon() {
        titleIcon.setImageDrawable(OwnIcon.current(this)?.let { OwnIcon.drawable(this, it) } ?: getDrawable(AppIcon.current(this).image))
        ownIconSection?.refresh()
    }

    internal fun pickBackupFolder() = pick(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_BACKUP_FOLDER)

    @Suppress("DEPRECATION")
    private fun pick(picker: Intent, request: Int) = startActivityForResult(picker, request)

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_SETUP) {
            data?.getIntExtra(SetupActivity.EXTRA_PAGE, 0)?.let { pages.open(it, animate = false) }
            // Every row was built from the choices of before.
            return recreate()
        }
        if (resultCode != RESULT_OK) return
        if (requestCode == REQ_OWN_ICON) return showOwnIcon()
        if (requestCode == REQ_MORE_PHOTOS) {
            pages.make(R.string.page_appearance)
            themeSection?.onMorePicked(data?.pickedMedia().orEmpty())
            return
        }
        val uri = data?.data ?: return
        // Picked from the search, and the screen was built again meanwhile without that page.
        if (requestCode in REQ_THEME_PHOTO..REQ_FONT) pages.make(R.string.page_appearance)

        when (requestCode) {
            REQ_EXPORT_SETTINGS -> exportSettingsTo(uri)
            REQ_IMPORT_SETTINGS -> importSettingsFrom(uri)
            REQ_BACKUP_FOLDER -> onBackupFolderPicked(uri)
            REQ_THEME_PHOTO -> themeSection?.onPhotoPicked(uri)
            REQ_THEME_FILE -> themeSection?.onFilePicked(uri, asked = true)
            REQ_FONT -> fontSection?.onFilePicked(uri)
            REQ_EXPORT_STICKERS -> exportStickersTo(uri)
            REQ_IMPORT_STICKERS -> importStickersFrom(uri)
            REQ_EXPORT_GLIDE_SAMPLES -> inBackground({
                contentResolver.openOutputStream(uri, OVERWRITE)?.use { GlideSampleRecorder.exportTo(this, it) }
            }) { noticeSaved(it != null, getString(R.string.swipes_exported)) }
            REQ_IMPORT_DICT -> importDictionaryFrom(uri)
            REQ_IMPORT_PERSONAL -> importPersonalWordsFrom(uri)
        }
    }

    /** The text at [uri], null past [maxBytes]: what another app sends may be any size. */
    internal fun readText(uri: Uri, maxBytes: Int): String? =
        contentResolver.openInputStream(uri)?.use { it.readUpTo(maxBytes) }?.toString(Charsets.UTF_8)
}
