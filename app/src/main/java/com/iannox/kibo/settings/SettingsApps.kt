package com.iannox.kibo.settings

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.TextView
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.KeyboardLayouts
import com.iannox.kibo.prefs.Incognito
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.themes.AppThemes
import com.iannox.kibo.themes.OwnThemes
import com.iannox.kibo.themes.ThemePick
import com.iannox.kibo.themes.ThemeSettings
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.ui.showStyled
import com.iannox.kibo.words.AppLanguages

private class LaunchedApp(val id: String, val name: String, val icon: Drawable)

/** The app's name, or its package name once it is uninstalled. */
internal fun Context.appName(app: String): String = try {
    packageManager.getApplicationInfo(app, 0).loadLabel(packageManager).toString()
} catch (_: PackageManager.NameNotFoundException) {
    app
}

internal fun SettingsActivity.createIncognitoAppsRow(): View {
    fun chosen() = Incognito.apps(this).map(::appName).sortedWith(String.CASE_INSENSITIVE_ORDER).joinToString().ifEmpty { null }
    pages.making?.let { page ->
        changeables.addArranged("incognito_apps", page.key, getString(R.string.incognito_apps), ::chosen) {
            for (app in Incognito.apps(this)) Incognito.setInApp(this, app, false)
        }
    }
    return tapRow(R.string.incognito_apps, { chosen() ?: getString(R.string.incognito_apps_desc) }, ::showIncognitoApps)
}

/** A tap turns incognito on or off in an app at once. */
private fun SettingsActivity.showIncognitoApps() {
    val chosen = Incognito.apps(this)
    showApps(R.string.incognito_apps, android.R.layout.simple_list_item_multiple_choice, first = chosen) { list, apps ->
        list.choiceMode = ListView.CHOICE_MODE_MULTIPLE
        apps.forEachIndexed { i, app -> list.setItemChecked(i, app.id in chosen) }
        list.setOnItemClickListener { _, _, i, _ -> Incognito.setInApp(this, apps[i].id, list.isItemChecked(i)) }
    }
}

internal fun SettingsActivity.createAppThemesRow(): View {
    fun chosen() = AppThemes.all(this).map { (app, theme) -> "${appName(app)}: ${themeName(theme)}" }.sortedWith(String.CASE_INSENSITIVE_ORDER)
        .joinToString().ifEmpty { null }
    changeables.addArranged(AppThemes.KEY, SettingsGroup.APPEARANCE, R.string.app_themes, ::chosen)
    return tapRow(R.string.app_themes, { chosen() ?: getString(R.string.app_themes_desc) }, ::showAppThemes)
}

internal fun Context.themeName(theme: ThemePick): String? =
    if (theme.mode == ThemeSettings.THEME_OWN) OwnThemes.find(this, theme.own)?.name else builtInThemes().toMap()[theme.mode]

private fun SettingsActivity.showAppThemes() {
    var themes = AppThemes.all(this)
    fun label(app: LaunchedApp) = themes[app.id]?.let { "${app.name}: ${themeName(it)}" } ?: app.name
    showApps(R.string.app_themes, android.R.layout.simple_list_item_1, first = themes.keys, ::label) { list, apps ->
        list.setOnItemClickListener { _, _, i, _ ->
            pickAppTheme(apps[i]) {
                themes = AppThemes.all(this)
                list.invalidateViews()
            }
        }
    }
}

private fun SettingsActivity.pickAppTheme(app: LaunchedApp, onPicked: () -> Unit) {
    val choices = listOf(null) + builtInThemes().map { ThemePick(it.first) } +
        OwnThemes.all(this).map { ThemePick(ThemeSettings.THEME_OWN, it.id) }
    val names = choices.map { if (it == null) getString(R.string.app_theme_none) else themeName(it) }
    AlertDialog.Builder(this)
        .setTitle(app.name)
        .setSingleChoiceItems(names.toTypedArray(), choices.indexOf(AppThemes.all(this)[app.id])) { dialog, i ->
            AppThemes.set(this, app.id, choices[i])
            themeDependentRefreshers.forEach { it() }
            onPicked()
            dialog.dismiss()
        }
        .setNegativeButton(getString(R.string.cancel), null)
        .showStyled()
}

/** Asks for one app, by its package name; those [first] are on top. */
internal fun SettingsActivity.pickApp(title: Int, first: Set<String>, onPick: (String) -> Unit) {
    lateinit var dialog: AlertDialog
    dialog = showApps(title, android.R.layout.simple_list_item_1, first) { list, apps ->
        list.setOnItemClickListener { _, _, i, _ ->
            dialog.dismiss()
            onPick(apps[i].id)
        }
    }
}

/** Lists every app with an icon to open it from, the [first] ones on top, and leaves the rest to [onListed]. */
private fun SettingsActivity.showApps(
    title: Int,
    rowLayout: Int,
    first: Set<String>,
    label: (LaunchedApp) -> String = LaunchedApp::name,
    onListed: (ListView, List<LaunchedApp>) -> Unit
): AlertDialog {
    val list = ListView(this).apply {
        divider = null
        isFastScrollEnabled = true
    }
    val dialog = AlertDialog.Builder(this)
        .setTitle(getString(title))
        .setView(list)
        .setPositiveButton(getString(R.string.done), null)
        .showStyled()

    // Names and icons come from every app's own files.
    inBackground({ launchedApps(first) }) { apps ->
        if (apps == null) return@inBackground
        list.adapter = object : ArrayAdapter<LaunchedApp>(this, rowLayout, apps) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getView(position, convertView, parent) as TextView).apply {
                    text = label(apps[position])
                    val icon = apps[position].icon
                    icon.setBounds(0, 0, dp(32), dp(32))
                    setCompoundDrawablesRelative(icon, null, null, null)
                    compoundDrawablePadding = dp(16)
                }
        }
        onListed(list, apps)
    }
    return dialog
}

private fun Context.launchedApps(first: Set<String>): List<LaunchedApp> {
    val launched = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { it.activityInfo.applicationInfo }
        .distinctBy { it.packageName }
        .filter { it.packageName != packageName }
        .map { LaunchedApp(it.packageName, it.loadLabel(packageManager).toString(), it.loadIcon(packageManager)) }
    // Uninstalled since, they can still be taken off the list.
    val gone = (first - launched.mapTo(HashSet()) { it.id }).map { LaunchedApp(it, appName(it), packageManager.defaultActivityIcon) }
    return (launched + gone).sortedWith(compareBy<LaunchedApp> { it.id !in first }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
}

internal fun SettingsActivity.createRememberedLanguagesRow(): View = tapRow(
    title = R.string.remembered_languages,
    subtitle = { rememberedLanguages().joinToString { it.second }.ifEmpty { getString(R.string.remembered_languages_none) } },
    onClick = {
        val remembered = rememberedLanguages()
        if (remembered.isNotEmpty()) {
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.forget_language_title))
                .setItems(remembered.map { it.second }.toTypedArray()) { _, i -> AppLanguages.forget(this, remembered[i].first) }
                .setNegativeButton(getString(R.string.cancel), null)
                .showStyled()
        }
    }
)

private fun Context.rememberedLanguages(): List<Pair<String, String>> = AppLanguages.all(this)
    .map { (app, language) -> app to "${appName(app)}: ${KeyboardLayouts.spaceLabel(language)}" }
    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.second })
