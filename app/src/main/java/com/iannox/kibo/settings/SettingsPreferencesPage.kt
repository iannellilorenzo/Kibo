package com.iannox.kibo.settings

import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.prefs.Incognito
import com.iannox.kibo.ui.ScreenSettings
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.titledSection

internal fun SettingsActivity.createPreferencesCard(): SettingsCard = plainCard(
    title = R.string.page_preferences,
    body = column {
        addGroup(createAppLanguageSection())
        addGroup(createAppIconSection())
        addGroup(OwnIconSection(this@createPreferencesCard).also { ownIconSection = it }.view)
        addGroup(createScreenStyleSection())
        addGroup(switchRow(R.string.amoled_settings, R.string.amoled_settings_desc, ScreenSettings.SETTINGS_AMOLED) {
            // Every color on screen was resolved under the old theme.
            recreate()
        })
        addGroup(switchRow(R.string.recent_pages, R.string.recent_pages_desc, ScreenSettings.RECENT_PAGES) { pages.refreshRecent() })
        // Every page was built the other way.
        addGroup(switchRow(R.string.brief_pages, R.string.brief_pages_desc, ScreenSettings.BRIEF_PAGES) { recreate() })
        addGroup(tapRow(R.string.setup_again, { getString(R.string.setup_again_desc) }, ::openSetup))

        addHeading(R.string.section_privacy)
        addGroup(switchRow(R.string.incognito, R.string.incognito_desc, Incognito.ON))
        addGroup(createIncognitoAppsRow())
    }
)

private fun SettingsActivity.createAppLanguageSection() = titledSection(
    R.string.app_language, R.string.app_language_desc,
    segmentedSelector(
        R.string.app_language, ScreenSettings.APP_LANGUAGE,
        // Each language under its own name, so it can be found from any other.
        listOf(
            ScreenSettings.APP_LANGUAGE_SYSTEM to getString(R.string.app_language_system),
            ScreenSettings.APP_LANGUAGE_ENGLISH to "English",
            ScreenSettings.APP_LANGUAGE_ITALIAN to "Italiano"
        ),
        onPick = ::recreate
    ),
    topDp = 0
)
