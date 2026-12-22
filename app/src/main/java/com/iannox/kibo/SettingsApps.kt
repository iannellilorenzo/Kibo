package com.iannox.kibo

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.CheckedTextView
import android.widget.ListView

private class LaunchedApp(val id: String, val name: String, val icon: Drawable) {
    override fun toString() = name
}

/** The app's name, or its package name once it is uninstalled. */
private fun Context.appName(app: String): String = try {
    packageManager.getApplicationInfo(app, 0).loadLabel(packageManager).toString()
} catch (_: PackageManager.NameNotFoundException) {
    app
}

internal fun SettingsActivity.createIncognitoAppsRow(): View = createTapRow(
    title = getString(R.string.incognito_apps),
    subtitle = {
        PerApp.incognitoApps(this).map(::appName).sortedWith(String.CASE_INSENSITIVE_ORDER).joinToString()
            .ifEmpty { getString(R.string.incognito_apps_desc) }
    },
    onClick = ::showIncognitoApps
)

/** Every app with an icon to open it from; a tap turns incognito on or off there at once. */
private fun SettingsActivity.showIncognitoApps() {
    val list = ListView(this).apply {
        choiceMode = ListView.CHOICE_MODE_MULTIPLE
        divider = null
        isFastScrollEnabled = true
    }
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.incognito_apps))
        .setView(list)
        .setPositiveButton(getString(R.string.done), null)
        .showStyled()

    // Names and icons come from every app's own files.
    inBackground({ launchedApps(first = PerApp.incognitoApps(this)) }) { apps ->
        if (apps == null) return@inBackground
        list.adapter = object : ArrayAdapter<LaunchedApp>(this, android.R.layout.simple_list_item_multiple_choice, apps) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                (super.getView(position, convertView, parent) as CheckedTextView).apply {
                    val icon = apps[position].icon
                    icon.setBounds(0, 0, dp(32), dp(32))
                    setCompoundDrawablesRelative(icon, null, null, null)
                    compoundDrawablePadding = dp(16)
                }
        }
        val chosen = PerApp.incognitoApps(this)
        apps.forEachIndexed { i, app -> list.setItemChecked(i, app.id in chosen) }
        list.setOnItemClickListener { _, _, i, _ -> PerApp.setIncognito(this, apps[i].id, list.isItemChecked(i)) }
    }
}

private fun Context.launchedApps(first: Set<String>): List<LaunchedApp> =
    packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        .map { it.activityInfo.applicationInfo }
        .distinctBy { it.packageName }
        .filter { it.packageName != packageName }
        .map { LaunchedApp(it.packageName, it.loadLabel(packageManager).toString(), it.loadIcon(packageManager)) }
        .sortedWith(compareBy<LaunchedApp> { it.id !in first }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })

internal fun SettingsActivity.createRememberedLanguagesRow(): View = createTapRow(
    title = getString(R.string.remembered_languages),
    subtitle = { rememberedLanguages().joinToString { it.second }.ifEmpty { getString(R.string.remembered_languages_none) } },
    onClick = {
        val remembered = rememberedLanguages()
        if (remembered.isNotEmpty()) {
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.forget_language_title))
                .setItems(remembered.map { it.second }.toTypedArray()) { _, i -> PerApp.forgetLanguage(this, remembered[i].first) }
                .setNegativeButton(getString(R.string.cancel), null)
                .showStyled()
        }
    }
)

private fun Context.rememberedLanguages(): List<Pair<String, String>> = PerApp.languages(this)
    .map { (app, language) -> app to "${appName(app)}: ${KeyboardLayouts.spaceLabel(language)}" }
    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.second })
