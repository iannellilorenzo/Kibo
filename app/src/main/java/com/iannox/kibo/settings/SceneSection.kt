package com.iannox.kibo.settings

import android.content.Context
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.themes.OwnTheme
import com.iannox.kibo.themes.Scene
import com.iannox.kibo.themes.ThemePhotos
import com.iannox.kibo.themes.ThemeSettings
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.titledSection

/** What Kibo draws behind the keys of every theme that has nothing of its own there. */
internal fun SettingsActivity.createSceneSection(): View = column {
    val rows = listOf(
        sliderRow(R.string.scene_strength, R.string.scene_strength_desc, ThemeSettings.SCENE_STRENGTH_PCT, "%", step = 5),
        sliderRow(R.string.key_opacity, R.string.scene_keys_desc, ThemeSettings.SCENE_KEY_OPACITY_PCT, "%", step = 5)
    ).onEach { it.setPadding(0, dp(12), 0, 0) } + motionRows()
    fun show() {
        val isOn = ThemeSettings.THEME_SCENE.get(context) != Scene.NONE
        for (row in rows) pages.setShown(row, isOn)
    }
    addView(titledSection(R.string.scene, R.string.scene_desc, segmentedSelector(R.string.scene, ThemeSettings.THEME_SCENE, sceneNames()), topDp = 0))
    addView(noteOfTheme(R.string.scene_of_theme) { ThemePhotos.exists(this@createSceneSection, it.photo) || it.scene != OwnTheme.SCENE_AS_OTHERS })
    rows.forEach(::addView)
    show()
    settingRowRefreshers += ::show
}

/** Each [Scene] by its number, and none. */
internal fun Context.sceneNames() = listOf(Scene.NONE to getString(R.string.scene_none)) + Scene.entries.map { it.number to getString(it.title) }

/** How what is behind the keys goes with the user and the phone; without the first ones for a photo that does not [move][moves]. */
internal fun SettingsActivity.motionRows(moves: Boolean = true): List<View> = buildList {
    if (moves) {
        add(switchRow(R.string.theme_motion, R.string.theme_motion_desc, ThemeSettings.THEME_MOTION))
        add(switchRow(R.string.theme_motion_typing, R.string.theme_motion_typing_desc, ThemeSettings.THEME_MOTION_TYPING))
    }
    add(sliderRow(
        R.string.theme_tilt, R.string.theme_tilt_desc, ThemeSettings.THEME_TILT_PCT, "%", step = 10,
        display = { if (it == 0) getString(R.string.theme_tilt_off) else getString(R.string.percent, it) }
    ).apply { setPadding(0, dp(12), 0, 0) })
    add(sliderRow(
        R.string.theme_motion_battery, R.string.theme_motion_battery_desc, ThemeSettings.THEME_MOTION_BATTERY_PCT, "%", step = 5,
        display = { if (it == 0) getString(R.string.theme_motion_battery_never) else getString(R.string.percent, it) }
    ).apply { setPadding(0, dp(12), 0, 0) })
}
