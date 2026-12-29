package com.iannox.kibo.settings

import android.os.Build
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.iannox.kibo.SettingsActivity
import com.iannox.kibo.keyboard.KeyboardLayouts
import com.iannox.kibo.learning.FuzzyMatcher
import com.iannox.kibo.ui.DIVIDER_TAG
import com.iannox.kibo.ui.FoldingText
import com.iannox.kibo.ui.HEADING_TAG
import com.iannox.kibo.ui.ScreenSettings
import com.iannox.kibo.ui.column
import com.iannox.kibo.ui.dp
import com.iannox.kibo.ui.isVisible
import com.iannox.kibo.words.Languages
import java.util.Locale

/**
 * A settings page: listed on the home page with [icon] and [summary], opened alone, and
 * filtered row by row through the children of its body by the search. Its [key] never changes: it is stored. Its
 * [card] is made the first time it is asked for: all of them at once would keep the home page waiting.
 */
internal class SettingsSection(
    val key: String,
    val title: Int,
    val icon: Int,
    val summary: Int,
    /** For a page that tells of the others, which the search would only find twice: it is looked for by its title alone. */
    val onShown: (() -> Unit)?,
    make: () -> SettingsCard
) {
    private val made = lazy(LazyThreadSafetyMode.NONE, make)
    val card by made
    val isMade get() = made.isInitialized()
}

/** The [view] of a page, with its title, and the [body] that holds its rows. */
internal class SettingsCard(val view: View, val body: ViewGroup)

/** Which settings page is on screen, the way back to the home page, and the search across all of them. */
internal class SettingsPages(private val activity: SettingsActivity, val scroll: ScrollView) {

    companion object {
        const val BACK_TAG = "back"
        // Material 3's "emphasized decelerate": quick to start, long to settle.
        private val EMPHASIZED_DECELERATE = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
    }

    private val sections = ArrayList<SettingsSection>()
    // The home page lists them under these titles.
    private val groups = LinkedHashMap<Int, MutableList<SettingsSection>>()
    // Visibility each view had before the search changed it, restored when the query changes.
    private val hiddenBySearch = HashMap<View, Int>()
    // The header, setup card, search bar and category list: the home page around the pages.
    private var homeViews: List<View> = emptyList()
    private var openSection: SettingsSection? = null
    private var homeScrollY = 0
    // Registered only while a page or search is open, so Back leaves the app from the home page.
    private var backToHome: OnBackInvokedCallback? = null

    private val searchBar = activity.createSettingsSearchBar(::search).apply {
        setOnFocusChangeListener { _, focused -> if (focused) makeAhead() }
    }
    private lateinit var categoryList: ViewGroup
    private val recentPages = activity.column()

    /** The title resource of the page on screen, 0 on the home page. */
    val openTitle get() = openSection?.title ?: 0

    /** The pages added from now on are listed under [title]. */
    fun startGroup(title: Int) {
        groups[title] = ArrayList()
    }

    val all: List<SettingsSection> get() = sections

    /** The page whose views are being made. */
    var making: SettingsSection? = null
        private set

    /** [onShown] runs each time the page comes on screen: see [SettingsSection.onShown]. */
    fun add(key: String, title: Int, icon: Int, summary: Int, onShown: (() -> Unit)? = null, make: () -> SettingsCard) {
        lateinit var section: SettingsSection
        section = SettingsSection(key, title, icon, summary, onShown) {
            making = section
            val card = make()
            making = null
            if (ScreenSettings.BRIEF_PAGES.get(activity)) foldTexts(card.body)
            card
        }
        sections.add(section)
        groups.values.last().add(section)
    }

    /** For what comes back to a page that may not be the one on screen. */
    fun make(title: Int) {
        sections.find { it.title == title }?.card
    }

    /**
     * Makes the pages never opened one by one, whenever there is nothing else to do: the search reads them all.
     * [onMade] runs once more with none left: the last one may have been made for someone else who asked.
     */
    fun makeAhead(onMade: () -> Unit = {}) = Looper.myQueue().addIdleHandler {
        val next = if (activity.isDestroyed) null else sections.find { !it.isMade }
        next?.card
        onMade()
        next != null
    }

    private fun foldTexts(view: View) {
        when (view) {
            is FoldingText -> view.folds = true
            is ViewGroup -> for (i in 0 until view.childCount) foldTexts(view.getChildAt(i))
        }
    }

    /** Shows or hides [row], at the end of the search if that is what hides it. */
    fun setShown(row: View, shown: Boolean) {
        if (row in hiddenBySearch) hiddenBySearch[row] = if (shown) View.VISIBLE else View.GONE else row.isVisible = shown
    }

    /** Puts the search and the list of the pages added so far in [container], at [index], below the home page's header. */
    fun addHomeTo(container: ViewGroup, index: Int) {
        container.addView(searchBar, index)
        categoryList = activity.createCategoryList(groups) { show(it) }
        categoryList.addView(recentPages, 0)
        container.addView(categoryList, index + 1)
        homeViews = (0..index + 1).map(container::getChildAt)
        show(null, animate = false)
    }

    fun refreshRecent() {
        recentPages.removeAllViews()
        if (!ScreenSettings.RECENT_PAGES.get(activity)) return
        val recent = ScreenSettings.getRecentPages(activity).mapNotNull { key -> sections.find { it.key == key } }
        if (recent.isNotEmpty()) recentPages.addView(activity.createRecentPages(recent) { show(it) })
    }

    // A search keeps rows hidden on every card, the page opened included.
    fun open(title: Int, animate: Boolean = true) {
        if (isSearching()) searchBar.setText("")
        sections.find { it.title == title }?.let { show(it, animate) }
    }

    /** Shows [section] alone, or the home page with every category for null. */
    private fun show(section: SettingsSection?, animate: Boolean = true) {
        if (openSection == null && section != null) homeScrollY = scroll.scrollY
        if (animate && section !== openSection) {
            // A page comes in from the right; home comes back from the left.
            scroll.getChildAt(0)?.let { content ->
                content.animate().cancel()
                content.alpha = 0f
                content.translationX = activity.dp(if (section != null) 32 else -32).toFloat()
                content.animate().alpha(1f).translationX(0f)
                    .setDuration(260)
                    .setInterpolator(EMPHASIZED_DECELERATE)
                    .start()
            }
        }
        openSection = section
        if (section != null) ScreenSettings.addRecentPage(activity, section.key) else refreshRecent()
        val home = section == null
        for (view in homeViews) view.visibility = if (home) View.VISIBLE else View.GONE
        section?.card
        val made = sections.filter { it.isMade }
        for (s in made) {
            s.card.view.isVisible = s === section
            s.card.view.findViewWithTag<View>(BACK_TAG)?.isVisible = !home
        }
        arrange(made)
        setBackToHome(!home)
        section?.onShown?.invoke()
        scroll.post { scroll.scrollTo(0, if (home) homeScrollY else 0) }
    }

    private fun isSearching() = !searchBar.text.isNullOrBlank()

    fun goHome() {
        if (isSearching()) searchBar.setText("") else show(null)
    }

    /** Whether Back had a page or a search to close. */
    fun handleBack(): Boolean {
        if (openSection == null && !isSearching()) return false
        goHome()
        return true
    }

    private fun setBackToHome(enabled: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val registered = backToHome
        if (enabled && registered == null) {
            backToHome = createBackCallback().also {
                activity.onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it)
            }
        } else if (!enabled && registered != null) {
            activity.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(registered)
            backToHome = null
        }
    }

    /** On Android 14+ the page follows the back gesture before it lets go, as system pages do. */
    private fun createBackCallback(): OnBackInvokedCallback {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return OnBackInvokedCallback { goHome() }
        return object : OnBackAnimationCallback {
            private fun content() = scroll.getChildAt(0)

            override fun onBackProgressed(backEvent: BackEvent) {
                val direction = if (backEvent.swipeEdge == BackEvent.EDGE_RIGHT) -1 else 1
                content()?.apply {
                    translationX = direction * backEvent.progress * activity.dp(48)
                    alpha = 1f - 0.4f * backEvent.progress
                }
            }

            override fun onBackCancelled() {
                content()?.animate()?.translationX(0f)?.alpha(1f)?.setDuration(150)?.start()
            }

            // Leaving a search changes no page, so nothing else would put the content back in place.
            override fun onBackInvoked() {
                onBackCancelled()
                goHome()
            }
        }
    }

    /** Hides every row whose text does not contain all query words; a page with them in its title stays whole, before the others. */
    private fun search(query: String) {
        for ((view, visibility) in hiddenBySearch) view.visibility = visibility
        hiddenBySearch.clear()
        if (query.isBlank()) {
            show(null)
            return
        }
        categoryList.visibility = View.GONE
        for (section in sections) section.card.view.isVisible = true
        setBackToHome(true)

        fun show(view: View, visibility: Int) {
            hiddenBySearch.putIfAbsent(view, view.visibility)
            view.visibility = visibility
        }
        fun hide(view: View) = show(view, View.GONE)
        val wanted = SettingsQuery(query)
        val (named, others) = sections.partition { wanted.matches(activity.getString(it.title)) }
        arrange(named + others)
        for (section in named) section.onShown?.invoke()
        for (section in others) {
            if (section.onShown != null) {
                hide(section.card.view)
                continue
            }
            var anyVisible = false
            val rows = (0 until section.card.body.childCount).map(section.card.body::getChildAt)
            for (more in rows) if (more is MoreRow) {
                more.rows.forEach { show(it, View.VISIBLE) }
                hide(more)
            }
            for (row in rows) {
                if (row.visibility == View.GONE) continue
                if (row.tag == DIVIDER_TAG || row.tag == HEADING_TAG || !wanted.matches(collectText(row))) hide(row) else anyVisible = true
            }
            if (!anyVisible) hide(section.card.view)
        }
        scroll.scrollTo(0, 0)
    }

    /** Puts the pages on screen in the order of [wanted]. */
    private fun arrange(wanted: List<SettingsSection>) {
        val container = categoryList.parent as ViewGroup
        val first = container.indexOfChild(categoryList) + 1
        for ((i, section) in wanted.withIndex()) {
            val card = section.card.view
            if (container.getChildAt(first + i) === card) continue
            container.removeView(card)
            container.addView(card, first + i)
        }
    }

    private fun collectText(view: View): String = when (view) {
        is EditText -> view.hint?.toString().orEmpty()
        is FoldingText -> view.whole.toString()
        is TextView -> withLanguageNames(view.text?.toString().orEmpty(), activity.resources.configuration.locales[0])
        is ViewGroup -> (0 until view.childCount).joinToString(" ") { collectText(view.getChildAt(it)) }
        else -> ""
    }
}

/** A language's code with the names it is looked for by: its own, and the one in [locale]. Any other [text] as it is. */
internal fun withLanguageNames(text: String, locale: Locale): String {
    if (text !in Languages.ALL) return text
    return "$text ${KeyboardLayouts.spaceLabel(text)} ${Locale.forLanguageTag(text).getDisplayLanguage(locale)}"
}

/** What was typed in the search: a text matches when it has every word, or one close to it. */
internal class SettingsQuery(query: String) {
    private val wanted = query.split(' ').filter { it.isNotBlank() }.map(FuzzyMatcher::Key)

    fun matches(text: String): Boolean {
        val words = text.split(NON_WORD).filter { it.isNotEmpty() }.map(FuzzyMatcher::Key)
        // Below 400 FuzzyMatcher only finds scattered letters, too loose for labels.
        return wanted.all { t -> words.any { (FuzzyMatcher.score(t, it) ?: 0) >= 400 } }
    }

    private companion object {
        val NON_WORD = Regex("[^\\p{L}\\p{N}]+")
    }
}
