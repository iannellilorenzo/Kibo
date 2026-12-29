package com.iannox.kibo.clipboard

import android.content.Context
import com.iannox.kibo.answers.CalendarEvents
import com.iannox.kibo.pictures.RetouchSettings
import com.iannox.kibo.prefs.SettingsArea
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.ui.CardDrag

/** What the clipboard keeps, for how long, and what it offers to do with it. */
internal object ClipboardSettings : SettingsArea() {
    // Reading the history drops what the new limits no longer allow.
    private val trimClipboard: (Context, Int) -> Unit = { context, _ -> ClipboardHistory.entries(context) }

    /** Whether the suggestion bar offers a text just copied. */
    val CLIPBOARD_SUGGESTION = bool("clipboard_suggestion", true, SettingsGroup.CLIPBOARD)

    /** Whether holding that text pins it, or puts it in one of [ClipFolders]. */
    val CLIP_KEEP_FROM_BAR = bool("clip_keep_from_bar", true, SettingsGroup.CLIPBOARD)

    /** Whether the suggestion bar offers to pin the selected text, copied or not. */
    val CLIP_PIN_SELECTED = bool("clip_pin_selected", true, SettingsGroup.CLIPBOARD)

    /** Whether other apps can share a text or a picture to Kibo, to pin it: see [ClipShareActivity]. */
    val CLIP_SHARE = bool("clip_share", true, SettingsGroup.CLIPBOARD) { context, _ -> ClipShareActivity.sync(context) }

    /** Whether a copied message offers its codes, links, addresses and numbers by themselves. */
    val CLIPBOARD_PIECES = bool("clipboard_pieces", true, SettingsGroup.CLIPBOARD)

    /** After how many characters of a pinned text the suggestion bar offers the rest of it, 0 for never: see [ClipCompletion]. */
    val CLIP_COMPLETION = int("clip_completion", 3, 0..5, SettingsGroup.CLIPBOARD)

    /** Whether the name of a pinned clip, once typed, offers its text as well. */
    val CLIP_NAMES = bool("clip_names", true, SettingsGroup.CLIPBOARD)

    /** Whether [Screenshots] become clips by themselves, where Android lets Kibo see them. */
    val CLIPBOARD_SCREENSHOTS = bool("clipboard_screenshots", true, SettingsGroup.CLIPBOARD)

    /** Whether copied pictures are looked at for a QR code, to offer what it says. */
    val CLIPBOARD_CODES = bool("clipboard_codes", true, SettingsGroup.CLIPBOARD)

    /** Whether links are pasted without what [CleanLinks] takes out. */
    val CLEAN_LINKS = bool("clean_links", true, SettingsGroup.CLIPBOARD)
    fun cleanLinks(context: Context, text: String): String = if (CLEAN_LINKS.get(context)) CleanLinks.of(text) else text

    /** Whether a held clip can be opened, called, written to or seen on a map, see [ClipAction]. */
    val CLIP_ACTIONS = bool("clip_actions", true, SettingsGroup.CLIPBOARD)

    const val EVENTS_NEVER = 0
    const val EVENTS_WHEN_HELD = 1
    const val EVENTS_IN_BAR = 2

    /** Where a clip that tells of one of [CalendarEvents] offers to put it in the calendar: in the bar, it does so in its menu too. */
    val CLIP_EVENTS = int("clip_events", EVENTS_IN_BAR, EVENTS_NEVER..EVENTS_IN_BAR, SettingsGroup.CLIPBOARD)

    /** How long an event lasts when nothing tells. */
    val CLIP_EVENT_MINUTES = int("clip_event_minutes", 60, 30..120, SettingsGroup.CLIPBOARD)

    /** Whether a clip can be edited before it is pasted, see [ClipEditActivity]. */
    val CLIP_EDIT = bool("clip_edit", true, SettingsGroup.CLIPBOARD)

    /** Whether what was pasted that way becomes a clip as well. */
    val CLIP_EDIT_KEEP = bool("clip_edit_keep", true, SettingsGroup.CLIPBOARD)

    /** Whether saving an edited clip that is pinned corrects it, instead of making another. */
    val CLIP_EDIT_PINNED = bool("clip_edit_pinned", true, SettingsGroup.CLIPBOARD)

    const val VIEW_GRID = 0
    const val VIEW_LIST = 1

    /** How the panel shows the clips: side by side, or one for each row. */
    val CLIP_VIEW = int("clip_view", VIEW_GRID, VIEW_GRID..VIEW_LIST, SettingsGroup.CLIPBOARD)

    /** Whether what was just copied comes before what is pinned. */
    val CLIP_COPIED_FIRST = bool("clip_copied_first", false, SettingsGroup.CLIPBOARD)

    const val OPENS_RECENT = 0
    const val OPENS_LAST = 1
    const val OPENS_FIRST_FOLDER = 2

    /** What the panel opens on: see [ClipFolders.first]. */
    val CLIP_OPENS = int("clip_opens", OPENS_RECENT, OPENS_RECENT..OPENS_FIRST_FOLDER, SettingsGroup.CLIPBOARD)

    /** Whether holding a pinned clip and moving it puts it somewhere else among them, see [CardDrag]. */
    val CLIP_DRAG = bool("clip_drag", true, SettingsGroup.CLIPBOARD)

    /** Whether the menu of a pinned clip offers to keep it for one of [ClipboardHistory.DURATIONS]. */
    val CLIP_DURATIONS = bool("clip_durations", true, SettingsGroup.CLIPBOARD)

    /** For how many seconds what was deleted can come back, 0 for never. */
    val CLIP_UNDO_SECONDS = int("clip_undo_seconds", 5, 0..10, SettingsGroup.CLIPBOARD)

    /** Whether the panel asks before it deletes all that is not pinned. */
    val CLIP_CLEAR_CONFIRM = bool("clip_clear_confirm", true, SettingsGroup.CLIPBOARD)

    /** What goes between clips pasted together: one of [CLIPBOARD_JOINTS]. */
    val CLIPBOARD_JOINT = int("clipboard_joint", 0, 0..2, SettingsGroup.CLIPBOARD)
    val CLIPBOARD_JOINTS = listOf("\n", " ", ", ")

    val CLIPBOARD_MAX_ITEMS = int("clipboard_max_items", 20, 1..50, SettingsGroup.CLIPBOARD, onChange = trimClipboard)

    val CLIPBOARD_TTL_MINUTES = int(
        "clipboard_ttl_minutes",
        10,
        1..120,
        SettingsGroup.CLIPBOARD,
        onChange = trimClipboard
    )

    /** Whether it tells for how long clips are kept. */
    fun isClipboardTtlKey(key: String?): Boolean =
        key == RetouchSettings.RETOUCH_DRAFTS.key || key == CLIP_PINNED_FOREVER.key || key == CLIPBOARD_TTL_MINUTES.key || key == CLIPBOARD_PINNED_TTL_MINUTES.key || key == ClipFolders.KEY

    val CLIPBOARD_PINNED_TTL_MINUTES = int(
        "clipboard_pinned_ttl_minutes",
        120,
        15..1440,
        SettingsGroup.CLIPBOARD,
        onChange = trimClipboard
    )

    /**
     * Whether no timer takes the pinned clips away, in a folder or not; [ClipboardHistory.keepPinnedForever] changes it.
     * In no reset and no backup: turned off by one, it would take with it what was pinned long ago.
     */
    val CLIP_PINNED_FOREVER = bool("clip_pinned_forever", false, group = null, portable = false)
}
