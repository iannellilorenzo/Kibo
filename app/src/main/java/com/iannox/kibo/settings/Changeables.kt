package com.iannox.kibo.settings

import android.app.AlertDialog
import android.view.View
import com.iannox.kibo.R
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.prefs.KiboPrefs
import com.iannox.kibo.prefs.Setting
import com.iannox.kibo.prefs.SettingsGroup
import com.iannox.kibo.ui.NoticeTone
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.orNull
import com.iannox.kibo.ui.showNotice
import com.iannox.kibo.ui.showStyled

/** Something a page lets the user change, listed by [ChangedSection] once it is not as Kibo came. */
internal class Changeable(
    /** What it is kept in, or stands for that. */
    val key: String,
    /** The [SettingsSection.key] of its page. */
    val page: String,
    val title: String,
    val isChanged: () -> Boolean,
    val describe: () -> String,
    val restore: () -> Unit,
    /** From how it is to a value it could be stored as, null for the one Kibo came with; null if that is not told in words. */
    val describeChange: (Any?) -> String? = { null }
)

/** What the pages made so far let change, by the setting it is kept in: a row made again takes the place of the one before. */
internal class Changeables(private val activity: SettingsActivity) {
    private val found = LinkedHashMap<String, Changeable>()

    /** By the [SettingsSection.key] of their page. */
    fun changed(): Map<String, List<Changeable>> = found.values.filter { it.isChanged() }.groupBy { it.page }

    fun find(key: String): Changeable? = found[key]

    /** [pick] does all that the user's own choice of a value would, the row on its page included. */
    fun <T> add(setting: Setting<T>, title: String, show: (T) -> String, pick: (T) -> Unit) {
        // No reset touches a setting without a group, but it still is on a page.
        val page = setting.group?.name ?: activity.pages.making?.key ?: return
        add(setting.key, page, title, setting.default, { setting.get(activity) }, show, pick) { stored ->
            // Of the same type as the default, as the backup has checked, but one of a later Kibo may have no name here.
            @Suppress("UNCHECKED_CAST")
            orNull { activity.getString(R.string.import_from_to, show(setting.get(activity)), show(stored as T? ?: setting.default)) }
        }
    }

    fun <T> add(
        key: String, page: String, title: String, default: T, get: () -> T, show: (T) -> String, pick: (T) -> Unit,
        describeChange: (Any?) -> String? = { null }
    ) {
        fun pickHere(value: T) {
            pick(value)
            // What depends on it, and the locks.
            activity.themeDependentRefreshers.toList().forEach { it() }
        }
        found[key] = Changeable(
            key, page, title,
            isChanged = { get() != default },
            describe = { activity.getString(R.string.changed_from, show(get()), show(default)) },
            restore = {
                val before = get()
                pickHere(default)
                activity.showNotice(
                    activity.getString(R.string.changed_restored, title, show(default)), NoticeTone.SUCCESS,
                    actionLabel = activity.getString(R.string.undo)
                ) { pickHere(before) }
            },
            describeChange
        )
    }

    /**
     * For what the user put together piece by piece: [describe] is null while nothing is. It is asked about before
     * [clear] loses it.
     */
    fun addArranged(key: String, page: String, title: String, describe: () -> String?, clear: () -> Unit) {
        found[key] = Changeable(
            key, page, title,
            isChanged = { describe() != null },
            describe = { describe().orEmpty() },
            restore = { confirm(title, clear) }
        )
    }

    /** The same, kept in the setting [key] of [group]. */
    fun addArranged(key: String, group: SettingsGroup, title: Int, describe: () -> String?) =
        addArranged(key, group.name, activity.getString(title), describe) { KiboPrefs.prefs(activity).edit().remove(key).apply() }

    private fun confirm(title: String, clear: () -> Unit) = with(activity) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(getString(R.string.changed_clear_message))
            .setPositiveButton(getString(R.string.reset)) { _, _ -> resetAndStartAgain(title, clear) }
            .setNegativeButton(getString(R.string.cancel), null)
            .showStyled()
    }
}

/** What to say of something with too many parts to list, or null while it is as Kibo came. */
internal fun SettingsActivity.arrangedIf(changed: Boolean): String? = if (changed) getString(R.string.changed_by_hand) else null

/** What [make] gives to choose the value of [setting] with, made again when it is put back. */
internal fun <T> SettingsActivity.boundTo(setting: Setting<T>, title: Int, show: (T) -> String, make: () -> View): View {
    val holder = column { addView(make()) }
    changeables.add(setting, getString(title), show) {
        setting.set(this, it)
        holder.removeAllViews()
        holder.addView(make())
    }
    return holder
}
