package com.iannox.kibo.stickers

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.ScrollView
import com.iannox.kibo.R
import com.iannox.kibo.clipboard.KiboClipboardProvider
import com.iannox.kibo.emoji.EmojiData
import com.iannox.kibo.emoji.EmojiGridView
import com.iannox.kibo.emoji.EmojiSettings
import com.iannox.kibo.keyboard.KeySpec
import com.iannox.kibo.panels.Panel
import com.iannox.kibo.panels.PanelHost
import com.iannox.kibo.panels.PanelSearch
import com.iannox.kibo.panels.acrossButton
import com.iannox.kibo.panels.onTap
import com.iannox.kibo.panels.panelBar
import com.iannox.kibo.panels.panelIcon
import com.iannox.kibo.panels.tabColor
import com.iannox.kibo.panels.tapTo
import com.iannox.kibo.stickers.design.Drawing
import com.iannox.kibo.stickers.editor.DrawingSheet
import com.iannox.kibo.stickers.editor.MakerSource
import com.iannox.kibo.stickers.editor.StickerMakerActivity
import com.iannox.kibo.stickers.whatsapp.WhatsAppImportActivity
import com.iannox.kibo.stickers.whatsapp.WhatsAppNews
import com.iannox.kibo.ui.CardDrag
import com.iannox.kibo.ui.CardGestures
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.NearGrid
import com.iannox.kibo.ui.Thumbnails
import com.iannox.kibo.ui.WRAP
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.ui.readableOn
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.setFittingTextSize
import com.iannox.kibo.ui.shrinkToFit
import com.iannox.kibo.ui.square
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.withAlpha
import com.iannox.kibo.words.LanguageSettings
import java.io.File

/**
 * The user's [Stickers] in place of the keys, with a tab for each of the [StickerFolders]. A tap sends one;
 * holding one starts to choose some, to put in a folder or to delete.
 */
internal class StickersPanel(private val host: PanelHost) {
    private sealed interface Mode {
        object Browsing : Mode
        object Drawing : Mode
        class Choosing(val chosen: MutableSet<String>) : Mode

        /** One of the [StickerDrafts] was held. */
        class Discarding(val draft: String) : Mode

        /** For [folder], or for a new one to put [stickers] in. */
        class PickingEmoji(val folder: StickerFolder?, val stickers: Set<String> = emptySet()) : Mode
        class Editing(val folder: StickerFolder) : Mode
    }

    private val context = host.view.context
    private val palette get() = host.palette
    private val thumbnails = Thumbnails(Stickers.folder(context), MAX_CACHED)
    private val draftFaces = Thumbnails(StickerDrafts.folder(context), StickerSettings.STICKER_DRAFTS.max)
    private var content: FrameLayout? = null
    private var bar: FrameLayout? = null
    private var strip: FrameLayout? = null
    private var heightPx = 0
    private var mode: Mode = Mode.Browsing
    private val sheet = DrawingSheet(host)

    /** Those near sight, by the file name of their sticker or by their draft. */
    private val tiles = HashMap<String, FrameLayout>()

    /**
     * Only out of sight, until there is no time left to have them back: with their files, their folder, sound,
     * words and layers are all still there.
     */
    private val deleted = LinkedHashSet<String>()
    private val handler = Handler(Looper.getMainLooper())
    private val forgetDeleted = Runnable {
        deleteForGood()
        if (mode is Mode.Browsing) fillBar()
    }

    private val news = WhatsAppNews(context, ::fillStrip)
    private val heldSound = HeldSound(
        context, onNotRead = { bar?.let { host.tooltip.flash(it, context.getString(R.string.sticker_sound_not_read), 2500L) } }, onChange = ::fillStrip
    )

    /** The one on show, as it was left. */
    private var folder = StickerFolders.NONE

    /** What Enter in the [search] left on show, in place of the [folder]. */
    private var found: String? = null
    val search = PanelSearch(
        host, Panel.STICKERS, R.string.search_stickers, R.string.back_to_stickers, ::addResults, stripDp = TILE_DP, onDone = ::showFound
    )
    private fun dp(value: Int) = context.dp(value)

    fun build(totalHeightPx: Int): View {
        // A drawing left halfway is still there.
        if (mode !is Mode.Drawing || sheet.isEmpty || !StickerSettings.STICKER_DRAW.get(context)) mode = Mode.Browsing
        heightPx = totalHeightPx
        news.look()
        val content = FrameLayout(context).also { this.content = it }
        val bar = FrameLayout(context).also { this.bar = it }
        val strip = FrameLayout(context).also { this.strip = it }
        fill()
        return context.column {
            layoutParams = fullWidth(totalHeightPx)
            addView(content, LayoutParams(MATCH, 0, 1f))
            addView(strip, fullWidth())
            addView(bar, fullWidth(dp(44)))
        }
    }

    /** Once another panel, or none, takes its place. */
    fun leave() {
        found = null
        heldSound.stop()
        deleteForGood()
    }

    private fun deleteForGood() {
        handler.removeCallbacks(forgetDeleted)
        if (deleted.isEmpty()) return
        Stickers.delete(context, deleted)
        deleted.clear()
    }

    private fun delete(stickers: Set<String>) {
        deleted += stickers
        handler.removeCallbacks(forgetDeleted)
        val seconds = StickerSettings.STICKER_UNDO_SECONDS.get(context)
        if (seconds > 0) handler.postDelayed(forgetDeleted, seconds * 1000L) else deleteForGood()
        switchTo(Mode.Browsing)
    }

    private fun undoDelete() {
        handler.removeCallbacks(forgetDeleted)
        deleted.clear()
        switchTo(Mode.Browsing)
    }

    fun stopSound() = heldSound.stop()

    fun detach() {
        content = null
        bar = null
        strip = null
        heldSound.stop()
        forgetTiles()
    }

    private fun forgetTiles() {
        for (tile in tiles.values) thumbnails.forget(tile.picture)
        tiles.clear()
    }

    /** Later: what asks is among what is replaced, and is still handling its touch. */
    private fun switchTo(next: Mode) {
        mode = next
        content?.post(::fill)
    }

    /** Leaves the stickers where they are: made anew they would scroll back. */
    private fun keepStickersIn(next: Mode) {
        mode = next
        for ((name, tile) in tiles) tile.showChosen(isChosen(name))
        bar?.post(::fillBar)
    }

    private fun isChosen(name: String) = when (val mode = mode) {
        is Mode.Choosing -> name in mode.chosen
        is Mode.Discarding -> name == mode.draft
        else -> false
    }

    private fun show(folder: Int) {
        this.folder = folder
        found = null
        switchTo(Mode.Browsing)
    }

    private fun fill() {
        val content = content ?: return
        val mode = mode
        forgetTiles()
        content.removeAllViews()
        content.addView(when (mode) {
            is Mode.Drawing -> sheet.build()
            is Mode.PickingEmoji -> ScrollView(context).apply {
                overScrollMode = View.OVER_SCROLL_NEVER
                addView(emojiGrid(mode))
            }
            else -> stickerGrid()
        })
        fillBar()
    }

    private fun fillBar() {
        fillStrip()
        val bar = bar ?: return
        bar.removeAllViews()
        bar.addView(when (val mode = mode) {
            is Mode.Browsing -> found?.let { modeBar(withUndo(title(it))) } ?: host.panelBar(
                withUndo(folderTabs()), R.string.search_stickers, ::openSearch, across = host.acrossButton(Panel.EMOJI, R.string.emoji, R.drawable.ic_key_emoji)
            )
            is Mode.Drawing -> drawingBar()
            is Mode.Choosing -> chosenBar(mode.chosen)
            is Mode.Discarding -> discardingBar(mode.draft)
            is Mode.PickingEmoji -> modeBar(title(context.getString(R.string.sticker_folder_emoji)))
            is Mode.Editing -> editingBar(mode.folder)
        })
    }

    /** [middle], after the way back for what was just deleted. */
    private fun withUndo(middle: View): View = if (deleted.isEmpty()) middle else context.row {
        addView(context.textView(context.getString(R.string.undo_count, deleted.size), 13f, host.labelFont, palette.keyEnterText) {
            gravity = Gravity.CENTER
            maxLines = 1
            contentDescription = resources.getQuantityString(R.plurals.stickers_undo_delete, deleted.size, deleted.size)
            background = host.keyBackground(KeySpec.STYLE_ENTER)
            setPadding(dp(10), 0, dp(10), 0)
            onTap(::undoDelete)
        }, LayoutParams(WRAP, MATCH).apply { marginEnd = dp(4) })
        addView(middle, stretched(MATCH))
    }

    /** Above the bar, where it moves none of the stickers about to be tapped: the sound of the one held, or what came to WhatsApp. */
    private fun fillStrip() {
        val held = heldWithSound()
        // It goes on only for as long as its sticker is held.
        if (heldSound.sticker != null && heldSound.sticker != held) return heldSound.stop()
        val strip = strip ?: return
        strip.removeAllViews()
        val row = when {
            held != null -> soundRow(held)
            news.count > 0 && mode is Mode.Browsing && found == null -> newsRow()
            else -> return
        }
        strip.addView(row, fullWidth(dp(44)))
    }

    private fun heldWithSound() = (mode as? Mode.Choosing)?.chosen?.singleOrNull()?.takeIf {
        StickerSettings.STICKER_LISTEN.get(context) != StickerSettings.LISTEN_NEVER && hasSound(it)
    }

    private fun hasSound(name: String) = StickerSounds.of(Stickers.file(context, name)).exists()

    private fun soundRow(held: String) = stripRow(context.getString(R.string.sticker_has_sound)) {
        if (heldSound.sticker == held) addStripButton(R.string.stop, KeySpec.STYLE_ACTION, palette.keyText, heldSound::stop)
        else addStripButton(R.string.listen, KeySpec.STYLE_ENTER, palette.keyEnterText) { heldSound.play(held) }
    }

    private fun newsRow() = stripRow(
        if (news.isAdding) context.getString(R.string.sticker_sound_working)
        else context.resources.getQuantityString(R.plurals.sticker_news_count, news.count, news.count)
    ) {
        if (news.isAdding) return@stripRow
        addStripButton(R.string.sticker_news_pick, KeySpec.STYLE_ACTION, palette.keyText) {
            news.handOver()
            open(Intent(context, WhatsAppImportActivity::class.java).putExtra(WhatsAppImportActivity.EXTRA_NEWS, true))
        }
        addStripButton(R.string.add, KeySpec.STYLE_ENTER, palette.keyEnterText, ::addNews)
        addView(context.panelIcon(R.drawable.ic_set_close, R.string.sticker_news_skip, palette.barText).apply { onTap(news::forget) }, LayoutParams(dp(44), MATCH))
    }

    private fun stripRow(told: String, addButtons: LinearLayout.() -> Unit) = context.row {
        setPadding(dp(12), dp(3), dp(4), dp(3))
        addView(context.textView(told, 13f, host.labelFont, palette.barText) {
            shrinkToFit(maxSp = 13)
            gravity = Gravity.CENTER_VERTICAL
        }, stretched(MATCH))
        addButtons()
    }

    private fun LinearLayout.addStripButton(label: Int, style: Int, color: Int, onClick: () -> Unit) = addView(
        context.textView(context.getString(label), 13f, host.labelFont, color) {
            gravity = Gravity.CENTER
            maxLines = 1
            background = host.keyBackground(style)
            setPadding(dp(12), 0, dp(12), 0)
            onTap(onClick)
        }, LayoutParams(WRAP, MATCH).apply { marginStart = dp(4) }
    )

    private fun addNews() {
        news.add(folder) { added ->
            // Closed meanwhile, or something else is being done here.
            if (content == null || mode !is Mode.Browsing) return@add
            switchTo(Mode.Browsing)
            val told = if (added == 0) context.getString(R.string.wa_import_not_added) else context.resources.getQuantityString(R.plurals.stickers_imported, added, added)
            bar?.let { host.tooltip.flash(it, told, 2500L) }
        }
    }

    private fun stickerGrid(): View {
        val found = found
        val stickers = (if (found != null) StickerSearch.find(context, found) else Stickers.all(context, folder)) - deleted
        val cells = ArrayList<() -> View>()
        if (found == null) {
            cells += ::addTile
            if (StickerSettings.STICKER_DRAW.get(context)) cells += ::drawTile
            if (folder == StickerFolders.NONE) StickerDrafts.all(context).mapTo(cells) { { keepTile(it, draftTile(it)) } }
        }
        stickers.mapTo(cells) { { keepTile(it, tile(it)) } }
        val grid = NearGrid(context, cells, PER_ROW, dp(TILE_DP), heightPx, ::cell, onGone = {
            if (it is FrameLayout && tiles.values.remove(it)) thumbnails.forget(it.picture)
        })
        grid.body.setPadding(dp(4), dp(4), dp(4), dp(4))
        if (stickers.isEmpty()) {
            val hint = when {
                found != null -> R.string.no_stickers_found
                folder == StickerFolders.NONE -> R.string.stickers_empty
                else -> R.string.sticker_folder_empty
            }
            grid.body.addView(context.textView(context.getString(hint), 13f, host.keyFont, palette.barText) {
                setFittingTextSize(13f)
                alpha = 0.7f
                setPadding(dp(8), dp(8), dp(8), dp(8))
            })
        }
        return grid
    }

    /** One that comes back in sight may have been chosen before. */
    private fun keepTile(name: String, tile: FrameLayout) = tile.also {
        tiles[name] = it
        it.showChosen(isChosen(name))
    }

    private val FrameLayout.picture get() = getChildAt(0) as ImageView

    private fun cell() = stretched(MATCH).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }

    private fun addTile() = actionKey(R.drawable.ic_sticker_add, R.string.sticker_add) {
        open(Intent(context, StickerPickerActivity::class.java).putExtra(StickerPickerActivity.EXTRA_FOLDER, folder))
    }

    private fun drawTile() = actionKey(R.drawable.ic_sticker_draw, R.string.sticker_draw) { switchTo(Mode.Drawing) }

    private fun actionKey(icon: Int, name: Int, action: View.() -> Unit) = context.panelIcon(icon, name, palette.keyText).apply {
        background = host.keyBackground(KeySpec.STYLE_ACTION)
        onTap { action() }
    }

    private fun drawingBar() = modeBar(
        sheet.buttons(),
        actionKey(R.drawable.ic_drawing_save, R.string.drawing_save) {
            makeSticker(this, { Stickers.addDrawing(context, it, folder) }) { true }
        },
        context.panelIcon(R.drawable.ic_key_enter_send, R.string.drawing_send, palette.keyEnterText).apply {
            background = host.keyBackground(KeySpec.STYLE_ENTER)
            onTap {
                makeSticker(this, { Stickers.prepareDrawing(context, it) }) { name ->
                    // Closed meanwhile, the field may be another one.
                    isAttachedToWindow && send(name)
                }
            }
        }
    )

    /** What is drawn goes through [make] off the main thread; if [use] then tells it worked, the sheet is for the next one. */
    private fun <T : Any> makeSticker(button: View, make: (Bitmap) -> T, use: (T) -> Boolean) {
        if (sheet.isLocked || sheet.isEmpty) return
        sheet.isLocked = true
        host.makeSticker(button, sheet.toBitmap(), make) { made ->
            sheet.isLocked = false
            if (made != null && use(made)) {
                sheet.clear()
                if (content != null) switchTo(Mode.Browsing)
            }
        }
    }

    private fun open(screen: Intent) = try {
        // One left open behind another app would come back as it was, for the sticker it was opened with.
        context.startActivity(screen.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    } catch (_: ActivityNotFoundException) {
        // Until the phone is first unlocked there are no pictures to pick, nor any of these screens.
    }

    private fun openSearch() {
        search.start()
        // Names of the folders' emoji, read before the first key.
        EmojiData.preload(context, LanguageSettings.getActiveLanguage(context))
        host.tapTo(Panel.STICKER_SEARCH)
    }

    private fun showFound(query: String) {
        found = query.trim().ifEmpty { null }
        host.switchTo(Panel.STICKERS)
    }

    private fun addResults(results: LinearLayout, query: String) {
        val stickers = StickerSearch.find(context, query).take(MAX_RESULTS)
        for (name in stickers) results.addView(picture(name).apply { onTap { send(name) } }, square(dp(TILE_DP - 6)).apply { marginEnd = dp(6) })
        if (stickers.isEmpty()) results.addView(context.textView(context.getString(R.string.no_stickers_found), 13f, host.keyFont, palette.barText) {
            gravity = Gravity.CENTER_VERTICAL
            maxWidth = (resources.displayMetrics.widthPixels * 0.55f).toInt()
        }, LayoutParams(WRAP, MATCH))
    }

    private fun picture(name: String) = framed(R.string.sticker, KeySpec.STYLE_NORMAL) { thumbnails.show(name, it) }.apply {
        if (hasSound(name)) mark(R.drawable.ic_sticker_sound, R.string.sticker_has_sound)
    }

    private fun framed(description: Int, style: Int, show: (ImageView) -> Unit) = FrameLayout(context).apply {
        contentDescription = context.getString(description)
        background = host.keyBackground(style)
        addView(ImageView(context).apply {
            setPadding(dp(4), dp(4), dp(4), dp(4))
            show(this)
        }, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun draftTile(draft: String) = framed(R.string.sticker_draft_resume, KeySpec.STYLE_ACTION) { view ->
        StickerDrafts.face(context, draft)?.let { draftFaces.show(it, view) }
    }.apply {
        mark(R.drawable.ic_sticker_edit)
        onTap {
            keepStickersIn(Mode.Browsing)
            open(Intent(context, StickerMakerActivity::class.java).putExtra(MakerSource.EXTRA_DRAFT, draft))
        }
        onHold { keepStickersIn(Mode.Discarding(draft)) }
    }

    private fun View.send(name: String) = host.sendSticker(this, name)

    private fun tile(name: String) = picture(name).apply {
        onTap {
            val chosen = (mode as? Mode.Choosing)?.chosen
            if (chosen != null) {
                if (!chosen.remove(name)) chosen.add(name)
                if (chosen.isEmpty()) {
                    keepStickersIn(Mode.Browsing)
                } else {
                    showChosen(name in chosen)
                    // What can be done with one can not always be with more.
                    fillBar()
                }
            } else {
                send(name)
            }
        }
        onHold {
            if (mode is Mode.Choosing) return@onHold
            keepStickersIn(Mode.Choosing(mutableSetOf(name)))
            if (StickerSettings.STICKER_LISTEN.get(context) == StickerSettings.LISTEN_AT_ONCE && hasSound(name)) heldSound.play(name)
        }
    }

    private fun FrameLayout.showChosen(chosen: Boolean) {
        if (chosen == isSelected) return
        isSelected = chosen
        picture.alpha = if (chosen) 0.4f else 1f
        if (chosen) addView(chosenMark(), FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER)) else removeViewAt(childCount - 1)
    }

    /** In a corner of it. */
    private fun FrameLayout.mark(icon: Int, description: Int? = null) = addView(ImageView(context).apply {
        contentDescription = description?.let(context::getString)
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(palette.keyText)
        background = context.roundedBox(withAlpha(palette.keyBg, 0xCC), 10)
        setPadding(dp(3), dp(3), dp(3), dp(3))
    }, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.BOTTOM or Gravity.END))

    private fun chosenMark() = ImageView(context).apply {
        setImageResource(R.drawable.ic_key_enter_done)
        imageTintList = ColorStateList.valueOf(readableOn(palette.keyEnterBg))
        background = context.roundedBox(palette.keyEnterBg, 16)
        setPadding(dp(5), dp(5), dp(5), dp(5))
    }

    private fun emojiGrid(mode: Mode.PickingEmoji) = EmojiGridView(context).apply {
        setContent(EmojiData.categories(context), palette.barText, palette.keyBg, "")
        tones = EmojiSettings.getEmojiTones(context)
        defaultTone = EmojiSettings.EMOJI_DEFAULT_TONE.get(context)
        onPick = { pickEmoji(it, mode) }
        // Screen readers offer the skin tones by name.
        onPickForm = { _, form -> pickEmoji(form, mode) }
    }

    private fun pickEmoji(emoji: String, mode: Mode.PickingEmoji) {
        if (mode.folder != null) {
            StickerFolders.rename(context, mode.folder.id, emoji)
            show(mode.folder.id)
        } else {
            moveTo(StickerFolders.add(context, emoji).id, mode.stickers)
        }
    }

    private fun moveTo(folder: Int, stickers: Set<String>) {
        StickerFolders.move(context, stickers, folder)
        show(folder)
    }

    /** All the stickers, each folder, and a new one. */
    private fun folderTabs(): View {
        val folders = StickerFolders.all(context)
        // The first tab, that of all the stickers, when none of the folders is on show.
        val shown = folders.indexOfFirst { it.id == folder } + 1
        return scrollingRow { addFolderTabs(folders) }.apply {
            // Made anew at each tap, they would go back to the start and leave the one on show out of sight.
            addOnLayoutChangeListener { _, _, _, _, _, _, _, oldRight, _ ->
                if (oldRight == 0) scrollX = shown * dp(TAB_DP) - (width - dp(TAB_DP)) / 2
            }
        }
    }

    private fun LinearLayout.addFolderTabs(folders: List<StickerFolder>) {
        addView(folderTab(ALL_ICON, context.getString(R.string.stickers_all), StickerFolders.NONE), tabSize())
        val drag = if (folders.size > 1) CardDrag<Int>(this, across = true) { order ->
            host.haptic(HapticFeedbackConstants.KEYBOARD_TAP)
            StickerFolders.arrange(context, order)
            // Posted: the tab let go still has to see its finger leave.
            post { show(folder) }
        } else null
        for (one in folders) {
            val tab = folderTab(one.emoji, folderName(one), one.id)
            fun edit() {
                folder = one.id
                switchTo(Mode.Editing(one))
            }
            drag?.add(one.id, tab)
            // For the screen readers: fingers go through the gestures.
            tab.onHold(::edit)
            tab.setOnTouchListener(CardGestures(tab, object : CardGestures.Listener {
                override fun onTap() {
                    tab.performClick()
                }
                override fun onHeld() = host.haptic(HapticFeedbackConstants.LONG_PRESS)
                override fun onAsked() = edit()
            }, drag))
            addView(tab, tabSize())
        }
        addView(newFolderButton(emptySet()), tabSize())
    }

    private fun folderTab(icon: String, name: String, id: Int) = emojiButton(icon, name) { show(id) }.apply {
        isSelected = id == folder
        if (isSelected) background = context.roundedBox(host.tabColor, 10)
    }

    /** Where the [chosen] can go. */
    private fun chosenBar(chosen: Set<String>) = modeBar(
        scrollingRow {
            // Those found are from anywhere.
            val folder = if (found == null) folder else StickerFolders.NONE
            if (folder != StickerFolders.NONE) {
                addView(emojiButton(ALL_ICON, context.getString(R.string.sticker_folder_leave)) { moveTo(StickerFolders.NONE, chosen) }, tabSize())
            }
            for (one in StickerFolders.all(context)) if (one.id != folder) {
                addView(emojiButton(one.emoji, folderName(one)) { moveTo(one.id, chosen) }, tabSize())
            }
            addView(newFolderButton(chosen), tabSize())
        },
        // Each sticker has a sound of its own.
        if (chosen.size == 1) actionKey(R.drawable.ic_sticker_sound, R.string.sticker_sound) {
            val sticker = chosen.first()
            keepStickersIn(Mode.Browsing)
            open(Intent(context, StickerSoundActivity::class.java).putExtra(StickerSoundActivity.EXTRA_STICKER, sticker))
        } else null,
        if (chosen.size == 1) actionKey(R.drawable.ic_sticker_edit, R.string.sticker_edit) {
            val sticker = chosen.first()
            keepStickersIn(Mode.Browsing)
            open(Intent(context, StickerMakerActivity::class.java)
                .putExtra(StickerPickerActivity.EXTRA_FOLDER, StickerFolders.places(context)[sticker]?.folder ?: StickerFolders.NONE)
                .apply { clipData = ClipData.newRawUri(null, KiboClipboardProvider.getUriForSticker(context, File(sticker))) })
        } else null,
        actionKey(R.drawable.ic_sticker_words, R.string.sticker_words) {
            val stickers = chosen.toList()
            keepStickersIn(Mode.Browsing)
            StickerWordsActivity.open(context, stickers)
        },
        context.panelIcon(R.drawable.ic_sugg_remove, R.string.sticker_delete, palette.keyText).apply {
            background = host.keyBackground(KeySpec.STYLE_ACTION)
            var asked = emptySet<String>()
            onTap {
                // One is held and then deleted, two steps already; several at once may have no way back.
                if (chosen.size > 1 && asked != chosen && StickerSettings.STICKER_UNDO_SECONDS.get(context) == 0) {
                    asked = chosen.toSet()
                    host.tooltip.flash(this, context.resources.getQuantityString(R.plurals.stickers_delete_again, chosen.size, chosen.size), 2500L)
                } else {
                    delete(chosen)
                }
            }
        }
    )

    private fun discardingBar(draft: String) = modeBar(
        title(context.getString(R.string.sticker_draft)),
        // Held and then thrown away, two steps already.
        actionKey(R.drawable.ic_sugg_remove, R.string.sticker_draft_delete) {
            StickerDrafts.delete(context, draft)
            switchTo(Mode.Browsing)
        }
    )

    private fun editingBar(folder: StickerFolder) = modeBar(context.row {
        fun button(label: Int, onClick: () -> Unit) = context.textView(context.getString(label), 13f, host.labelFont, palette.keyText) {
            shrinkToFit(maxSp = 13)
            gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(8), 0)
            background = host.keyBackground(KeySpec.STYLE_ACTION)
            onTap(onClick)
        }
        addView(button(R.string.sticker_folder_share) {
            switchTo(Mode.Browsing)
            open(Intent(context, StickerShareActivity::class.java).putExtra(StickerShareActivity.EXTRA_FOLDER, folder.id))
        }, stretched(MATCH))
        addView(button(R.string.sticker_folder_change_emoji) { switchTo(Mode.PickingEmoji(folder)) }, stretched(MATCH).apply { marginStart = dp(4) })
        addView(button(R.string.sticker_folder_delete) {
            StickerFolders.delete(context, folder.id)
            bar?.let { host.tooltip.flash(it, context.getString(R.string.sticker_folder_deleted), 2500L) }
            show(StickerFolders.NONE)
        }, stretched(MATCH).apply { marginStart = dp(4) })
    })

    /** The bar while something is asked: a way out, the [middle], and maybe something at the [end]. */
    private fun modeBar(middle: View, vararg end: View?) = context.row {
        setPadding(dp(4), dp(3), dp(4), dp(3))
        addView(context.panelIcon(R.drawable.ic_set_close, R.string.cancel, palette.barText).apply {
            onTap {
                when (mode) {
                    is Mode.PickingEmoji, is Mode.Drawing -> switchTo(Mode.Browsing)
                    is Mode.Browsing -> show(folder)
                    else -> keepStickersIn(Mode.Browsing)
                }
            }
        }, LayoutParams(dp(48), MATCH))
        addView(middle, stretched(MATCH))
        for (button in end.filterNotNull()) addView(button, LayoutParams(dp(52), MATCH).apply { marginStart = dp(4) })
    }

    private fun newFolderButton(stickers: Set<String>) =
        context.panelIcon(R.drawable.ic_folder_add, R.string.sticker_folder_new, palette.barText).apply {
            onTap { switchTo(Mode.PickingEmoji(folder = null, stickers)) }
        }

    private fun emojiButton(emoji: String, name: String, onClick: () -> Unit) = context.textView(emoji, 18f, color = palette.barText) {
        setFittingTextSize(18f)
        gravity = Gravity.CENTER
        contentDescription = name
        onTap(onClick)
    }

    private fun title(text: String) = context.textView(text, 13f, host.labelFont, palette.barText) {
        shrinkToFit(maxSp = 13)
        gravity = Gravity.CENTER
    }

    private fun folderName(folder: StickerFolder) = context.getString(R.string.sticker_folder_name, folder.emoji)

    private fun tabSize() = LayoutParams(dp(TAB_DP), MATCH)

    private fun scrollingRow(init: LinearLayout.() -> Unit) = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(context.row(init), FrameLayout.LayoutParams(WRAP, MATCH))
    }

    private fun View.onTap(action: () -> Unit) = onTap(host, action)

    private fun View.onHold(action: () -> Unit) = setOnLongClickListener {
        host.haptic(HapticFeedbackConstants.LONG_PRESS)
        action()
        true
    }

    private companion object {
        const val PER_ROW = 4
        const val TILE_DP = 84
        const val TAB_DP = 44
        const val MAX_CACHED = 60
        const val MAX_RESULTS = 40
        const val ALL_ICON = "🗂️"
    }
}
