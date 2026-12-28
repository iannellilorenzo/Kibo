package com.iannox.kibo.keyboard

import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.themes.KeyFont
import com.iannox.kibo.themes.KeyboardPalette
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.ui.MATCH
import com.iannox.kibo.ui.fullWidth
import com.iannox.kibo.words.LanguageSettings

/** The keys on show in [keyboard]: their views, and what a finger on one lights up, plays and brings up above it. */
internal class ShownKeys(
    private val keyboard: ViewGroup,
    private val pages: KeyPages,
    private val font: () -> KeyFont,
    private val palette: () -> KeyboardPalette
) {
    private val context = keyboard.context
    val grid = KeyGrid(keyboard)
    val altKeys = AltKeysPopup(keyboard, { font().letters }, palette)
    private val views = KeyViews(context, font, palette, pages::cornerChar)
    private val preview = KeyPreviewPopup(keyboard)
    private val feedback = KeyFeedback(keyboard)
    private val lights = KeyLightShow(keyboard, grid)
    private val effects = KeyEffectShow(keyboard)
    private var rowHeightDp = KeyboardSettings.KEY_HEIGHT_DP.default

    val cornerRadiusPx get() = views.cornerRadiusPx
    val isPreviewShowing get() = preview.isShowing

    fun background(style: Int) = views.background(style)

    fun reloadPreferences(theme: ThemePick) {
        val effect = KeyEffects.of(context, theme)
        views.reloadPreferences(bounce = if (effect.style == KeyEffects.BOUNCE) effect.strength / 100f else 0f)
        effects.effect = effect
        effects.themeColor = palette().keyEnterBg
        feedback.reloadPreferences(theme)
        lights.light = KeyLights.of(context, theme)
        lights.themeColor = palette().keyEnterBg
        lights.followGlides = KeyboardSettings.KEY_LIGHT_GLIDE.get(context)
        preview.setLook(palette(), font().letters)
    }

    /** Adds [rows] to [into], as tall as [heights] says. */
    fun build(rows: List<List<KeySpec>>, heights: KeyboardShape.KeyHeights, into: LinearLayout, screenReader: ScreenReaderKeys) {
        rowHeightDp = heights.unscaledDp
        val shiftState = KrustBridge.getShiftState()
        val lang = LanguageSettings.getActiveLanguage(context)
        for ((row, heightPx) in rows.zip(heights.rowsPx.asIterable())) {
            into.addView(LinearLayout(context).apply {
                for (spec in row) {
                    if (spec.isSpacer) {
                        addView(View(context), LinearLayout.LayoutParams(0, MATCH, spec.weight))
                        continue
                    }
                    val key = views.build(spec, rowHeightDp, pages.layoutMode, shiftState, lang)
                    key.accessibilityDelegate = screenReader.accessibilityOf(key, spec.code)
                    grid.add(key, spec)
                    addView(key)
                }
            }, fullWidth(heightPx))
        }
    }

    fun updateShift() {
        val shiftState = KrustBridge.getShiftState()
        val lang = LanguageSettings.getActiveLanguage(context)
        grid.forEach { view, spec -> views.updateShift(view, spec, shiftState, lang) }
    }

    fun draw(canvas: Canvas) {
        lights.draw(canvas, cornerRadiusPx)
        effects.draw(canvas)
    }

    fun press(key: Int, x: Float, y: Float) {
        val view = grid.view(key) ?: return
        val bounds = grid.boundsOf(view)
        view.drawableHotspotChanged(x - bounds.left, y - bounds.top)
        view.isPressed = true
        // They would go on showing what was pressed.
        if (pages.fieldKind == FieldKind.PASSWORD) return
        lights.press(key)
        effects.press(x, y)
    }

    fun release(key: Int) {
        grid.view(key)?.isPressed = false
    }

    fun glideOver(x: Float, y: Float) = lights.glideOver(x, y)
    fun haptic(constant: Int) = feedback.haptic(constant)
    fun click(code: Int) = feedback.click(code)

    fun showPreview(key: Int, text: String?) {
        if (!keyboard.isAttachedToWindow) return
        val spec = grid.spec(key) ?: return
        if (spec.code <= 0 || spec.code == ' '.code || spec.label.isEmpty()) return
        preview.show(text ?: (grid.view(key) as? TextView)?.text ?: spec.label, grid.boundsOf(key))
    }

    fun hidePreview() = preview.dismiss()

    fun showAlternates(pointerId: Int, texts: List<String>, key: Int) =
        altKeys.show(pointerId, texts, grid.boundsOf(key), rowHeightDp)

    /** The keys move the cursor and type nothing while [on]. */
    fun fade(on: Boolean) = grid.forEach { key, _ -> if (on) key.alpha *= FADED else key.alpha /= FADED }

    private companion object {
        const val FADED = 0.35f
    }
}
