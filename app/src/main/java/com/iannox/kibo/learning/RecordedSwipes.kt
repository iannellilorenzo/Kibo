package com.iannox.kibo.learning

import android.app.Activity
import android.os.Process
import com.iannox.kibo.ui.ifStillOpen
import com.iannox.kibo.ui.inBackground
import com.iannox.kibo.words.KiboDictionaryLoader

/** The [tally] of the recorded swipes: read, and checked against how Kibo reads them now, while the screen is open. */
internal class RecordedSwipes(private val activity: Activity, private val onProgress: () -> Unit, private val onRead: () -> Unit) {
    /** Null until the file is read, off the main thread as it runs to megabytes. */
    var tally: SwipeTally? = null
        private set(value) {
            field = value
            // Settings offers to review the misread words, so its count follows every move and deletion here.
            if (value?.misreads != null) LearningSettings.GLIDE_MISREAD_WORDS.set(activity, value.misreadWords)
        }

    /** Percent of the swipes replayed so far. */
    var checkedPct = 0
        private set
    private var isLoading = false
    private var isChecking = false

    @Volatile
    private var isClosed = false

    fun load() {
        if (isLoading) return
        isLoading = true
        val app = activity.applicationContext
        activity.inBackground({ GlideSampleRecorder.wordCounts(app).map { (word, n) -> LearnedVocabulary.Entry(word, n) } }) { counts ->
            isLoading = false
            if (counts == null) return@inBackground
            tally = SwipeTally(counts)
            if (counts.isNotEmpty()) check()
            onRead()
        }
    }

    /**
     * Replays every recorded swipe with the current tuning, in the background, so the words whose
     * swipes Kibo still gets wrong can be found and looked at.
     */
    private fun check() {
        if (isChecking) return
        isChecking = true
        val app = activity.applicationContext
        KiboDictionaryLoader.ensureLoadedAsync(activity)
        KiboDictionaryLoader.runAfterLoad {
            Thread {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                val found = GlideTuner.replayAll(app, cancelled = { isClosed }) { percent ->
                    activity.ifStillOpen {
                        checkedPct = percent
                        onProgress()
                    }
                } ?: return@Thread
                activity.ifStillOpen {
                    tally = tally?.copy(misreads = found)
                    onRead()
                }
            }.start()
        }
    }

    fun stop() {
        isClosed = true
    }

    fun delete(word: String) {
        GlideSampleRecorder.deleteWords(activity, listOf(word))
        tally = tally?.without(word)
    }

    fun deleteAll() {
        GlideSampleRecorder.clear(activity)
        tally = SwipeTally(emptyList(), emptyMap())
    }

    /** Keeps the [tally] in step with the file, as [SwipeTally.counting] tells. */
    fun count(word: String, read: Pair<Boolean, String>?, delta: Int) {
        tally = (tally ?: SwipeTally(emptyList())).counting(word, read, delta)
    }
}
