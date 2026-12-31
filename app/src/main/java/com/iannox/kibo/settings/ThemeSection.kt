package com.iannox.kibo.settings

import android.app.AlertDialog
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.SettingsActivity.Companion.REQ_MORE_PHOTOS
import com.iannox.kibo.SettingsActivity.Companion.REQ_THEME_FILE
import com.iannox.kibo.SettingsActivity.Companion.REQ_THEME_PHOTO
import com.iannox.kibo.clipboard.KiboClipboardProvider
import com.iannox.kibo.clipboard.askClip
import com.iannox.kibo.keyboard.FeedbackSettings
import com.iannox.kibo.keyboard.KeySounds
import com.iannox.kibo.media.durationMs
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.stickers.Stickers
import com.iannox.kibo.stickers.editor.ClipPlayer
import com.iannox.kibo.themes.KeyFonts
import com.iannox.kibo.themes.KeyShape
import com.iannox.kibo.themes.KeyboardPalette
import com.iannox.kibo.themes.OwnTheme
import com.iannox.kibo.themes.OwnThemes
import com.iannox.kibo.themes.PhotoPlace
import com.iannox.kibo.themes.PhotoTurns
import com.iannox.kibo.themes.ReadyThemes
import com.iannox.kibo.themes.Scene
import com.iannox.kibo.themes.ScenePick
import com.iannox.kibo.themes.ThemeColors
import com.iannox.kibo.themes.ThemeFile
import com.iannox.kibo.themes.ThemeHours
import com.iannox.kibo.themes.ThemePhotos
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.themes.ThemeSettings
import com.iannox.kibo.themes.ThemeSlot
import com.iannox.kibo.themes.WaitingPhoto
import com.iannox.kibo.themes.arranged
import com.iannox.kibo.themes.changedWith
import com.iannox.kibo.themes.copyTurns
import com.iannox.kibo.themes.photos
import com.iannox.kibo.themes.pickFrom
import com.iannox.kibo.themes.showing
import com.iannox.kibo.themes.withPhoto
import com.iannox.kibo.themes.withPlace
import com.iannox.kibo.themes.withoutPhoto
import com.iannox.kibo.ui.BoxLook
import com.iannox.kibo.ui.CardDrag
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.UiStyle
import com.iannox.kibo.ui.actionButton
import com.iannox.kibo.ui.addButton
import com.iannox.kibo.ui.choiceButtons
import com.iannox.kibo.ui.colorSwatches
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.evenRows
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.margins
import com.iannox.kibo.ui.materialSwitch
import com.iannox.kibo.ui.orNull
import com.iannox.kibo.ui.oval
import com.iannox.kibo.ui.pickColor
import com.iannox.kibo.ui.pickMedia
import com.iannox.kibo.ui.pickPictures
import com.iannox.kibo.ui.rippleBackground
import com.iannox.kibo.ui.roundedBox
import com.iannox.kibo.ui.row
import com.iannox.kibo.ui.rowSubtitle
import com.iannox.kibo.ui.rowTitle
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.ui.shrinkToFit
import com.iannox.kibo.ui.smallButton
import com.iannox.kibo.ui.square
import com.iannox.kibo.ui.startWriting
import com.iannox.kibo.ui.stretched
import com.iannox.kibo.ui.textView
import com.iannox.kibo.ui.titledChoice
import com.iannox.kibo.ui.titledSection
import com.iannox.kibo.ui.toggleRow
import com.iannox.kibo.ui.uiColor
import com.iannox.kibo.ui.withAlpha
import com.iannox.kibo.ui.withButton
import java.lang.ref.WeakReference

/** The themes that come with Kibo, by their THEME_ number in [ThemeSettings], with their names. */
internal fun Context.builtInThemes() = listOf(
    ThemeSettings.THEME_DYNAMIC to getString(R.string.dynamic),
    ThemeSettings.THEME_DARK to getString(R.string.dark),
    ThemeSettings.THEME_AMOLED to "AMOLED",
    ThemeSettings.THEME_LIGHT to getString(R.string.light)
)

/** The themes to choose from, the user's own among them, and what the own one that is on is made of. */
internal class ThemeSection(private val activity: SettingsActivity) {
    val view = activity.column()
    /** The themes that go with a photo, by its number. */
    private var matching: Pair<Long, List<List<ThemeColors>>>? = null
    /** What one of [matching] took the place of, by the number of the theme. */
    private val replaced = HashMap<Int, ThemeColors>()

    init {
        latest = WeakReference(this)
        build()
        for (slot in ThemeSlot.entries) addChangeable(slot)
    }

    /** One of two themes counts only while there are two, and the one for good only while there are not. */
    private fun addChangeable(slot: ThemeSlot) = with(activity) {
        val ofTurn = when (slot) {
            ThemeSlot.ALWAYS -> null
            ThemeSlot.LIGHT -> R.string.theme_of_day
            ThemeSlot.DARK -> R.string.theme_of_night
        }
        changeables.add(
            slot.mode.key, SettingsGroup.APPEARANCE.name, listOfNotNull(R.string.color_theme, ofTurn).joinToString(": ", transform = ::getString),
            default = slot.mode.default,
            get = { if (slot in ThemeSlot.inUse(this)) slot.mode.get(this) else slot.mode.default },
            show = { themeName(ThemePick(it, slot.own.get(this))).orEmpty() },
            pick = {
                slot.mode.set(this, it)
                rebuild()
            }
        )
    }

    private fun build() = with(activity) {
        view.removeAllViews()
        val slot = shownThemeSlot
        if (slot != ThemeSlot.ALWAYS) {
            val byPhone = ThemeSettings.THEME_TURNS.get(this) == ThemeHours.AS_PHONE
            val pair = listOf(
                ThemeSlot.LIGHT to getString(if (byPhone) R.string.phone_light else R.string.theme_of_day),
                ThemeSlot.DARK to getString(if (byPhone) R.string.phone_dark else R.string.theme_of_night)
            )
            view.addView(choiceButtons(pair, initial = slot, radiusDp = 20, onPick = ::show).apply { setPadding(0, dp(6), 0, dp(12)) })
        }
        val active = OwnThemes.active(this, slot)
        val buttons = choiceButtons(builtInThemes(), initial = slot.mode.get(this), radiusDp = 20) { theme ->
            slot.mode.set(this, theme)
            rebuild()
        }
        view.addView(titledChoice(R.string.color_theme, R.string.color_theme_desc, buttons))
        view.addView(titledSection(R.string.own_themes, R.string.own_themes_desc, topDp = 14, bottomDp = 8))
        view.addView(themeButtons(active))
        view.addView(row {
            isBaselineAligned = false
            addView(actionButton(getString(R.string.new_theme), accent = false, onClick = ::addTheme), stretched().apply { marginEnd = dp(6) })
            addView(actionButton(getString(R.string.theme_from_file), accent = false) { pick { openFile(REQ_THEME_FILE, "*/*") } }, stretched())
        })
        view.addView(actionButton(getString(R.string.ready_themes), accent = false, onClick = ::showReady).margins { topMargin = dp(6) })
        if (active != null) addEditor(active)
    }

    /** Those of the user, in an order that is theirs too. */
    private fun themeButtons(active: OwnTheme?): View = with(activity) {
        val rows = column()
        val drag = CardDrag<Int>(rows) { order ->
            OwnThemes.sort(this, order)
            // Posted: the theme let go still has to see its finger leave.
            rows.post(::rebuild)
        }
        evenRows(OwnThemes.all(this).map { theme ->
            themeButton(theme, picked = theme.id == active?.id).also { drag.addButton(theme.id, it) }
        }).forEach(rows::addView)
        rows
    }

    fun rebuild() {
        build()
        activity.themeDependentRefreshers.forEach { it() }
    }

    /** Turns to the theme kept in [slot], or for null to the one of the moment. */
    fun show(slot: ThemeSlot?) {
        activity.pickedThemeSlot = slot
        activity.keyboardPreviews.forEach { it.refresh() }
        rebuild()
    }

    private fun change(theme: OwnTheme, edit: OwnTheme.() -> OwnTheme) {
        // What is on this screen may have had its turn since.
        OwnThemes.change(activity, theme.id) { changedWith(theme.photo, edit) }
        rebuild()
    }

    /** Named in its own colors. */
    private fun themeButton(theme: OwnTheme, picked: Boolean): View = with(activity) {
        textView(theme.name, 13f, Typeface.DEFAULT_BOLD, theme.palette(hasPhoto = false).barText) {
            gravity = Gravity.CENTER
            shrinkToFit()
            setPadding(dp(6), 0, dp(6), 0)
            isSelected = picked
            background = roundedBox(theme.background, 20).apply { outline(picked, theme.accent) }
            setOnClickListener {
                if (picked) return@setOnClickListener
                OwnThemes.select(activity, shownThemeSlot, theme)
                rebuild()
            }
        }
    }

    private fun addTheme() {
        // Settings may be forced dark by its AMOLED option, which is not how the keyboard looks.
        val context = activity.applicationContext
        val slot = activity.shownThemeSlot
        OwnThemes.add(context, slot, newName(), KeyboardPalette.plain(context, slot.pick(context)))
        rebuild()
    }

    /** Those that come ready, to have a copy of. */
    private fun showReady() = with(activity) {
        lateinit var dialog: AlertDialog
        val cells = ReadyThemes.all.map { ready ->
            val theme = ready.theme(this)
            sampleCell(StyleSample(this, ready.look, theme.sampleColors(), theme.sampleScene(this)), theme.name) {
                OwnThemes.addCopy(this, shownThemeSlot, theme)
                dialog.dismiss()
                rebuild()
            }
        }
        val list = column {
            setPadding(dp(14), dp(8), dp(14), 0)
            evenRows(cells, heightDp = 104).forEach(::addView)
        }
        dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.ready_themes))
            .setView(ScrollView(this).apply { addView(list) })
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    }

    private fun newName(): String {
        val names = OwnThemes.all(activity).map { it.name }
        return generateSequence(1) { it + 1 }.map { activity.getString(R.string.theme_name, it) }.first { it !in names }
    }

    private fun addEditor(theme: OwnTheme) = with(activity) {
        view.addView(rowTitle(theme.name, Typeface.DEFAULT_BOLD).apply { setPadding(0, dp(6), 0, dp(4)) })
        evenRows(listOf(
            smallButton(getString(R.string.rename)) { askName(theme) },
            smallButton(getString(R.string.duplicate)) {
                OwnThemes.duplicate(this, shownThemeSlot, theme)
                rebuild()
            },
            smallButton(getString(R.string.delete)) { confirmDelete(theme) }
        ).onEach {
            // Android does not shrink those of a single line.
            it.isSingleLine = false
            it.shrinkToFit()
        }).forEach(view::addView)
        view.addView(colorRow(theme, R.string.theme_background, theme.background) { copy(background = it) })
        view.addView(colorRow(theme, R.string.theme_keys, theme.keys) { copy(keys = it) })
        view.addView(colorRow(theme, R.string.theme_letters, theme.text) { copy(text = it) })
        view.addView(colorRow(theme, R.string.theme_accent, theme.accent) { copy(accent = it) })
        if (!theme.isReadable) view.addView(rowSubtitle(getString(R.string.theme_hard_to_read), bottomDp = 6))

        view.addView(choiceRow(R.string.theme_font, theme.font, KeyFonts.USUAL, KeyFonts.all(this)) {
            change(theme) { copy(font = it) }
        })
        view.addView(choiceRow(R.string.theme_sound, theme.sound, KeySounds.USUAL, KeySounds.all(this)) {
            change(theme) { copy(sound = it) }
            val sound = KeySounds.of(this, ThemePick(ThemeSettings.THEME_OWN, theme.id))
            KeySounds.preview(this, sound, FeedbackSettings.KEY_SOUND_VOLUME_PCT.get(this) / 100f)
        })
        addLookRows(theme)
        addShapeRows(theme)

        val hasPhoto = ThemePhotos.exists(this, theme.photo)
        view.addView(buttonsRow(
            rowTitle(getString(if (theme.photos.size > 1) R.string.photos_on_show else R.string.theme_photo)),
            smallButton(getString(if (hasPhoto) R.string.change else R.string.choose_photo), ::openPhoto),
            if (hasPhoto) smallButton(getString(R.string.remove)) { remove(theme, theme.photo) } else null
        ))
        // The others can be managed even if the one on show got lost.
        if (hasPhoto || theme.photos.size > 1) addPhotoRows(theme) else addSceneRows(theme)
        view.addView(actionButton(getString(R.string.share_theme), accent = false) { share(theme) }.margins { topMargin = dp(12) })
    }

    /** What the keys of [theme] are made of. */
    private fun addLookRows(theme: OwnTheme) = with(activity) {
        val styles = UiStyle.entries.map { it.ordinal to getString(it.title) }
        view.addView(choiceRow(R.string.key_style, theme.look?.style?.ordinal ?: AS_OTHERS, AS_OTHERS, styles) { picked ->
            val style = UiStyle.entries.getOrNull(picked)
            // As strong as that of the other themes, to begin with.
            change(theme) { copy(look = style?.let { (look ?: BoxLook.ofAllKeys(activity)).copy(style = it) }) }
        })
        val style = theme.look?.style ?: return@with
        if (style == UiStyle.MATERIAL) return@with
        fun add(row: View, bottomDp: Int = 6) = view.addView(row.apply { setPadding(0, dp(12), 0, dp(bottomDp)) })
        if (style == UiStyle.GLASS) glassRows(OwnThemes.CLEAR.of(theme.id), OwnThemes.FROST.of(theme.id), OwnThemes.BEND.of(theme.id)).forEach(::add)
        if (style.isThick) add(sliderRow(R.string.style_depth, R.string.key_style_depth_desc, OwnThemes.DEPTH.of(theme.id), "dp"))
        // Over a photo or a scene there is no other background.
        if (!ThemePhotos.exists(this, theme.photo) && ScenePick.of(this, ThemePick(ThemeSettings.THEME_OWN, theme.id)) == null) {
            add(sliderRow(R.string.style_backdrop, R.string.key_style_backdrop_desc, OwnThemes.BACKDROP.of(theme.id), "%", step = 10))
        }
        add(secondColorRow(colorSwatches(R.string.style_second, OwnThemes.SECOND.of(theme.id), orAsTheme = true)), bottomDp = 12)
    }

    /** How the keys of [theme] are cut. */
    private fun addShapeRows(theme: OwnTheme) = with(activity) {
        val shape = theme.shape
        view.addView(toggleRow(R.string.theme_shape, R.string.theme_shape_desc, materialSwitch(shape != null) { isOwn ->
            // As that of the other themes, to begin with.
            change(theme) { copy(shape = if (isOwn) KeyShape.ofAll(activity) else null) }
        }))
        if (shape == null) return@with
        fun add(row: View) = view.addView(row.apply { setPadding(0, dp(12), 0, 0) })
        add(sliderRow(R.string.key_corner_radius, R.string.key_corner_radius_desc, OwnThemes.RADIUS.of(theme.id), "dp"))
        add(sliderRow(R.string.key_spacing, R.string.key_spacing_desc, OwnThemes.GAP.of(theme.id), "dp"))
        add(toggleRow(R.string.key_borders, R.string.key_borders_desc, materialSwitch(shape.hasBorders) { on ->
            OwnThemes.change(activity, theme.id) { copy(shape = this.shape?.copy(hasBorders = on)) }
        }))
    }

    /** What goes with the photo of [theme]. */
    private fun addPhotoRows(theme: OwnTheme) = with(activity) {
        fun add(slider: View) = view.addView(slider.apply { setPadding(0, dp(12), 0, 0) })
        addMorePhotos(theme)
        if (ThemePhotos.exists(this, theme.photo)) view.addView(buttonsRow(rowTitle(getString(R.string.photo_place)), smallButton(getString(R.string.change)) { askPlace(theme, theme.photo) }, null))
        view.addView(photoColors(theme))
        add(sliderRow(R.string.key_opacity, R.string.key_opacity_desc, OwnThemes.KEY_OPACITY.of(theme.id), "%"))
        add(sliderRow(R.string.photo_veil, R.string.photo_veil_desc, OwnThemes.VEIL.of(theme.id), "%"))
        motionRows(moves = theme.photos.any { ThemePhotos.moves(this, it) }).forEach(view::addView)
    }

    /** What Kibo draws behind the keys of [theme], for want of a photo. */
    private fun addSceneRows(theme: OwnTheme) = with(activity) {
        view.addView(choiceRow(R.string.scene, theme.scene, OwnTheme.SCENE_AS_OTHERS, sceneNames()) { change(theme) { copy(scene = it) } })
        if (Scene.of(theme.scene) == null) return@with
        fun add(slider: View) = view.addView(slider.apply { setPadding(0, dp(12), 0, 0) })
        add(sliderRow(R.string.scene_strength, R.string.scene_strength_desc, OwnThemes.SCENE_STRENGTH.of(theme.id), "%", step = 5))
        add(sliderRow(R.string.key_opacity, R.string.scene_keys_desc, OwnThemes.KEY_OPACITY.of(theme.id), "%", step = 5))
        motionRows().forEach(view::addView)
    }

    /** The photos that take turns under the keys of [theme], and how. */
    private fun addMorePhotos(theme: OwnTheme) = with(activity) {
        view.addView(titledSection(R.string.photos_more, R.string.photos_more_desc, topDp = 6, bottomDp = 2))
        val photos = theme.photos
        if (photos.size > 1) view.addView(column {
            val drag = CardDrag<Long>(this) { order ->
                // Posted: the photo let go still has to see its finger leave.
                post { changePhotos(theme) { arranged(order) } }
            }
            evenRows(photos.mapIndexed { i, photo ->
                thumbnail(theme, photo, getString(R.string.photos_one, i + 1, photos.size)).also { drag.addButton(photo, it) }
            }, perRow = 4, heightDp = 64).forEach(::addView)
            addView(rowSubtitle(getString(R.string.photos_drag), bottomDp = 10))
        })
        if (photos.size < PhotoTurns.MOST) view.addView(actionButton(getString(R.string.photos_add), accent = false) {
            pick { pickPictures(PhotoTurns.MOST - photos.size, REQ_MORE_PHOTOS) }
        })
        if (photos.size == 1) return@with
        view.addView(rowTitle(getString(R.string.photos_change)).apply { setPadding(0, dp(10), 0, dp(8)) })
        val turns = listOf(false to getString(R.string.photos_every_day), true to getString(R.string.photos_every_hour))
        view.addView(choiceButtons(turns, initial = theme.turns.isHourly, radiusDp = 20) { hourly -> change(theme) { copyTurns { copy(isHourly = hourly) } } })
        view.addView(toggleRow(R.string.photos_own_colors, R.string.photos_own_colors_desc, materialSwitch(theme.turns.hasOwnColors) { on ->
            if (on) giveOwnColors(theme) else change(theme) { copyTurns { copy(hasOwnColors = false) } }
        }).apply { setPadding(0, dp(10), 0, dp(6)) })
    }

    private fun thumbnail(theme: OwnTheme, photo: Long, name: String): View = with(activity) {
        val isShown = photo == theme.photo
        ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = name
            background = roundedBox(theme.background, 14)
            clipToOutline = true
            isSelected = isShown
            // Drawn over the photo, which would cover it.
            foreground = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                outline(isShown, uiColor(R.color.key_enter_bg))
            }
            inBackground({ ThemePhotos.thumbnail(activity, photo) }) { if (it != null) setImageBitmap(it) }
            setOnClickListener {
                AlertDialog.Builder(activity)
                    .setTitle(name)
                    .setNegativeButton(getString(R.string.remove)) { _, _ -> remove(theme, photo) }
                    .setNeutralButton(getString(R.string.photo_place)) { _, _ -> askPlace(theme, photo) }
                    .apply {
                        if (!isShown) setPositiveButton(getString(R.string.photos_show_now)) { _, _ -> changePhotos(theme) { showing(photo) } }
                    }
                    .showStyled()
            }
        }
    }

    private fun askPlace(theme: OwnTheme, photo: Long) = activity.askPhotoPlace(theme, photo) { place ->
        OwnThemes.change(activity, theme.id) { withPlace(photo, place) }
        rebuild()
    }

    private fun remove(theme: OwnTheme, photo: Long) = changePhotos(theme) { withoutPhoto(photo) }

    private fun changePhotos(theme: OwnTheme, edit: OwnTheme.() -> OwnTheme) {
        // Those of before were for another photo.
        replaced.remove(theme.id)
        OwnThemes.change(activity, theme.id, edit)
        rebuild()
    }

    private fun giveOwnColors(theme: OwnTheme) = with(activity) {
        inBackground({
            val found = theme.turns.waiting.associate { it.photo to fittingColors(theme, it.photo) }
            OwnThemes.change(this, theme.id) {
                copyTurns { copy(hasOwnColors = true, waiting = waiting.map { it.copy(colors = found[it.photo] ?: it.colors) }) }
            }
        }) { rebuild() }
    }

    /** Those of a [photo] that are as dark or as light as [theme] is. */
    private fun fittingColors(theme: OwnTheme, photo: Long): ThemeColors? =
        orNull { theme.pickFrom(ThemeColors.matching(ThemePhotos.mainColors(activity, photo))) }

    fun onMorePicked(pictures: List<Uri>) = with(activity) {
        val theme = OwnThemes.active(this, shownThemeSlot) ?: return@with
        if (pictures.isEmpty()) return@with
        val wanted = pictures.take(PhotoTurns.MOST - theme.photos.size)
        showNotice(getString(R.string.photos_adding), NoticeTone.INFO)
        inBackground({
            wanted.count { picture ->
                val photo = orNull { ThemePhotos.save(this, picture) } ?: return@count false
                val colors = fittingColors(theme, photo)
                // One at a time: a photo that is in no theme does not last.
                OwnThemes.change(this, theme.id) { withPhoto(photo, colors) }
                true
            }
        }, evenIfGone = true) { added ->
            // The phone may have been turned meanwhile, with another screen in the place of this one.
            val section = latest?.get() ?: return@inBackground
            section.rebuild()
            if (added != wanted.size) section.activity.showNotice(getString(R.string.photos_some_not_read), NoticeTone.ERROR)
        }
    }

    /** The [matching] themes to pick from, once they are worked out. */
    private fun photoColors(theme: OwnTheme) = activity.column().apply {
        val known = matching?.takeIf { it.first == theme.photo }
        if (known != null) return@apply fillPhotoColors(this, theme, known.second)
        activity.inBackground({ ThemeColors.matching(ThemePhotos.mainColors(activity, theme.photo)) }) { found ->
            if (found == null) return@inBackground
            matching = theme.photo to found
            fillPhotoColors(this, theme, found)
            // On a locked page these have to be locked too.
            activity.themeDependentRefreshers.forEach { it() }
        }
    }

    private fun fillPhotoColors(section: LinearLayout, theme: OwnTheme, themes: List<List<ThemeColors>>) = with(activity) {
        val before = replaced[theme.id]
        section.addView(rowTitle(getString(R.string.photo_colors)).apply { setPadding(0, dp(6), 0, 0) })
        section.addView(rowSubtitle(getString(R.string.photo_colors_desc), bottomDp = 8))
        val names = listOf(R.string.photo_colors_dark, R.string.photo_colors_light)
        for ((name, choices) in names.zip(themes)) evenRows(choices.mapIndexed { i, choice ->
            colorsButton(choice, picked = choice == theme.colors) {
                if (before == null) replaced[theme.id] = theme.colors
                change(theme) { withColors(choice) }
            }.apply { contentDescription = getString(name, i + 1) }
        }, perRow = choices.size).forEach(section::addView)
        // Below, not to move the colors under the finger trying them.
        if (before != null) section.addView(actionButton(getString(R.string.photo_colors_undo), accent = false) {
            replaced.remove(theme.id)
            change(theme) { withColors(before) }
        })
    }

    /** A bit of a keyboard in [colors]: a key, and Enter. */
    private fun colorsButton(colors: ThemeColors, picked: Boolean, onPick: () -> Unit): View = with(activity) {
        row {
            gravity = Gravity.CENTER
            isSelected = picked
            background = roundedBox(colors.background, 20).apply { outline(picked, colors.accent) }
            addView(textView("A", 14f, Typeface.DEFAULT_BOLD, colors.text) {
                gravity = Gravity.CENTER
                shrinkToFit()
                includeFontPadding = false
                background = roundedBox(colors.keys, 6)
            }, square(dp(26)))
            addView(View(context).apply { background = roundedBox(colors.accent, 6) }, square(dp(26)).apply { marginStart = dp(6) })
            setOnClickListener { if (!picked) onPick() }
        }
    }

    private fun GradientDrawable.outline(picked: Boolean, accent: Int) = with(activity) {
        if (picked) setStroke(dp(3), accent) else setStroke(dp(1), withAlpha(uiColor(R.color.key_text), 0x40))
    }

    private fun buttonsRow(title: View, first: View, second: View?) = with(activity) {
        val buttons = row {
            addView(first)
            if (second != null) addView(second.margins { marginStart = dp(6) })
        }
        withButton(title.apply { layoutParams = stretched() }, buttons).apply { setPadding(0, dp(6), 0, dp(6)) }
    }

    private fun colorRow(theme: OwnTheme, title: Int, color: Int, write: OwnTheme.(Int) -> OwnTheme): LinearLayout = with(activity) {
        row {
            background = rippleBackground(14)
            setPadding(0, dp(8), 0, dp(8))
            addView(rowTitle(getString(title)).apply { layoutParams = stretched() })
            addView(View(context).apply {
                background = oval(color).apply { setStroke(dp(1), uiColor(R.color.key_text)) }
                layoutParams = square(dp(30))
            })
            contentDescription = getString(R.string.pick_any_color, getString(title))
            setOnClickListener { pickColor(title, color) { picked ->
                replaced.remove(theme.id)
                change(theme) { write(picked) }
            } }
        }
    }

    /** A row whose button names what is [picked], and opens a list to pick another: [usual], as the other themes, or one of [others]. */
    private fun choiceRow(title: Int, picked: Int, usual: Int, others: List<Pair<Int, String>>, onPick: (Int) -> Unit): View =
        with(activity) {
            val choices = listOf(usual to getString(R.string.as_other_themes)) + others
            val current = choices.find { it.first == picked } ?: choices[0]
            buttonsRow(rowTitle(getString(title)), smallButton(current.second) {
                AlertDialog.Builder(this)
                    .setTitle(getString(title))
                    .setSingleChoiceItems(choices.map { it.second }.toTypedArray(), choices.indexOf(current)) { dialog, i ->
                        onPick(choices[i].first)
                        dialog.dismiss()
                    }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .showStyled()
            }, null)
        }

    private fun askName(theme: OwnTheme) = with(activity) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSingleLine()
            setText(theme.name)
            selectAll()
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.rename))
            .setView(column {
                setPadding(dp(22), dp(8), dp(22), 0)
                addView(input)
            })
            .setPositiveButton(getString(R.string.set)) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) change(theme) { copy(name = name) }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
            .startWriting(input)
    }

    private fun confirmDelete(theme: OwnTheme) = with(activity) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.delete_theme, theme.name))
            .setPositiveButton(getString(R.string.delete)) { _, _ ->
                OwnThemes.delete(this, theme.id)
                // The next theme may get its number.
                replaced.remove(theme.id)
                rebuild()
                showNotice(getString(R.string.theme_deleted, theme.name), actionLabel = getString(R.string.undo)) {
                    OwnThemes.undoDelete(this)
                    rebuild()
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    }

    private fun openPhoto() = pick { pickMedia(null, REQ_THEME_PHOTO) }

    private fun pick(open: SettingsActivity.() -> Unit) {
        // What comes back is for this theme, even if the phone turns dark meanwhile.
        activity.pickedThemeSlot = activity.shownThemeSlot
        activity.open()
    }

    fun onPhotoPicked(uri: Uri) = with(activity) {
        val theme = OwnThemes.active(this, shownThemeSlot) ?: return@with
        if (!Stickers.isVideo(this, uri)) return@with savePhoto(theme) { ThemePhotos.save(this, uri) }
        inBackground({ durationMs(this, uri, "video/") }) { length ->
            if (length == null || length == 0) showNotice(getString(R.string.photo_not_read), NoticeTone.ERROR) else askClip(theme, uri, length)
        }
    }

    private fun savePhoto(theme: OwnTheme, save: () -> Long) = with(activity) {
        inBackground({
            val photo = save()
            // Here and not once done: turning the phone meanwhile would lose it.
            OwnThemes.change(this, theme.id) { changedWith(theme.photo) { copy(photo = photo, place = PhotoPlace()) } }
            photo
        }) { photo -> if (photo == null) showNotice(getString(R.string.photo_not_read), NoticeTone.ERROR) else rebuild() }
    }

    /** What the video being chosen from plays in, for the screen to stop it. */
    var player: ClipPlayer? = null
        private set

    /** Which part of a [video] goes under the keys. */
    private fun askClip(theme: OwnTheme, video: Uri, durationMs: Int) = with(activity) {
        player = askClip(video, durationMs, R.string.photo_clip, onClose = { player = null }) { clip ->
            showNotice(getString(R.string.photo_clip_working), NoticeTone.INFO)
            savePhoto(theme) { ThemePhotos.save(this, video, clip) }
        }
    }

    private fun share(theme: OwnTheme) = with(activity) {
        inBackground({ ThemeFile.prepare(this, theme) }) { file ->
            if (file == null) return@inBackground showNotice(getString(R.string.file_not_written), NoticeTone.ERROR)
            val uri = KiboClipboardProvider.getUriForTheme(this, file)
            val send = Intent(Intent.ACTION_SEND).setType(ThemeFile.MIME).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // The chooser passes the permission on only for what is in the clip.
            send.clipData = ClipData.newRawUri(theme.name, uri)
            startActivity(Intent.createChooser(send, theme.name))
        }
    }

    /** [asked] if the user went for this file in Kibo, rather than another app opening it here. */
    fun onFilePicked(uri: Uri, asked: Boolean) = with(activity) {
        inBackground({ readText(uri, MAX_FILE_BYTES)?.let(ThemeFile::read) }) { content ->
            when {
                content == null -> {
                    themeToOpen = null
                    showNotice(getString(R.string.not_a_theme), NoticeTone.ERROR)
                }
                asked -> addFrom(content)
                SettingsGroup.APPEARANCE.isLocked(this) -> {
                    themeToOpen = null
                    showNotice(getString(R.string.theme_locked), NoticeTone.INFO)
                }
                else -> AlertDialog.Builder(this)
                    .setTitle(getString(R.string.add_theme, content.theme.name.ifEmpty { newName() }))
                    .setMessage(getString(R.string.add_theme_message))
                    .setPositiveButton(getString(R.string.add)) { _, _ -> addFrom(content) }
                    .setNegativeButton(getString(R.string.cancel), null)
                    .setOnDismissListener { themeToOpen = null }
                    .showStyled()
            }
        }
    }

    private fun addFrom(content: ThemeFile.Content) = with(activity) {
        val name = content.theme.name.ifEmpty { newName() }
        val slot = shownThemeSlot
        inBackground({
            val photo = orNull {
                content.photo?.let { ThemePhotos.save(this, it, content.motion) }
            }
            val font = orNull {
                content.font?.let { KeyFonts.add(this, it) }
            }
            val waiting = if (photo == null) emptyList() else content.waiting.mapNotNull { more ->
                orNull { ThemePhotos.save(this, more.photo, more.motion) }?.let { WaitingPhoto(it, more.colors, more.place) }
            }
            // Here and not once done: turning the phone meanwhile would lose the theme.
            OwnThemes.add(this, slot, content.theme.copy(name = name, photo = photo ?: 0, font = font ?: content.theme.font).copyTurns { copy(waiting = waiting) })
            content.photo == null || photo != null && waiting.size == content.waiting.size
        }) { complete ->
            rebuild()
            fontSection?.build()
            if (complete == true) showNotice(getString(R.string.theme_added, name), NoticeTone.SUCCESS)
            else showNotice(getString(R.string.photo_not_read), NoticeTone.ERROR)
        }
    }

    private companion object {
        const val AS_OTHERS = -1

        /** The one on the screen now, or the last that was. */
        var latest: WeakReference<ThemeSection>? = null

        /** More than a photo that moves and a font as Kibo keeps them. */
        const val MAX_FILE_BYTES = 20 * 1024 * 1024
    }
}
