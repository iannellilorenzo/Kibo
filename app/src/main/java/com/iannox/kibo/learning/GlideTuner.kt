package com.iannox.kibo.learning

import android.content.Context
import android.os.Process
import com.iannox.kibo.KrustBridge
import com.iannox.kibo.words.KiboDictionaryLoader
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Fits glide decoding to the recorded swipes, on demand from Settings or by itself once enough new
 * swipes piled up. The engine keeps whichever of the defaults, the tuning in use and the new fit
 * reads best the swipes held out of the fit, so a retune never makes things worse on them.
 */
object GlideTuner {
    /** Matches MIN_CALIBRATION_SWIPES in krust-engine. */
    const val MIN_SWIPES = 40
    const val RETUNE_EVERY = 200
    // Persisting every swipe would rewrite the whole preferences file each time.
    private const val PERSIST_EVERY = 20

    sealed interface Outcome {
        /** [recorded] counts every layout, while tuning uses only swipes drawn on the current one. */
        class NotEnough(val recorded: Int) : Outcome
        object Busy : Outcome
        class Done(val fit: KrustBridge.GlideFit) : Outcome
    }

    private val running = AtomicBoolean(false)
    private var sinceTune: AtomicInteger? = null

    val isRunning: Boolean get() = running.get()

    /** Runs for a minute or two on a background thread of its own; [onDone] runs there too. */
    fun tune(context: Context, auto: Boolean = false, onDone: (Outcome) -> Unit) {
        val appCtx = context.applicationContext
        if (!running.compareAndSet(false, true)) {
            onDone(Outcome.Busy)
            return
        }
        // After any queued dictionary load, but the loader thread stays free for reloads.
        KiboDictionaryLoader.runAfterLoad {
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                val outcome = try {
                    val fit = KrustBridge.safeCalibrateGlide(GlideSampleRecorder.readAll(appCtx))
                    if (fit == null) {
                        Outcome.NotEnough(GlideSampleRecorder.count(appCtx))
                    } else {
                        LearningSettings.setGlideCalibration(appCtx, fit, auto)
                        // A new tuning reads swipes differently: refresh what Settings says is misread.
                        replayAll(appCtx)
                        Outcome.Done(fit)
                    }
                } finally {
                    counter(appCtx).set(0)
                    LearningSettings.GLIDE_SWIPES_SINCE_TUNE.set(appCtx, 0)
                    running.set(false)
                }
                onDone(outcome)
            }, "kibo-glide-tune").start()
        }
    }

    /**
     * Of a word's swipes the current keys can replay, how many Kibo reads as another word, and
     * which other word it reads most often ("" when it finds none), [topAsCount] times.
     */
    class Misread(val wrong: Int, val checked: Int, val topAs: String, val topAsCount: Int) {
        /** Every replayable swipe reads as the same other word: likely all filed under the wrong one. */
        val allAsOneWord: Boolean get() = checked >= 2 && topAs.isNotEmpty() && topAsCount == checked
    }

    /**
     * Replays every recorded swipe with the current tuning and keeps how many words Kibo misreads
     * for Settings. Blocks for seconds: off the main thread. Null when [cancelled] stops it.
     */
    fun replayAll(context: Context, cancelled: () -> Boolean = { false }, progress: (Int) -> Unit = {}): Map<String, Misread>? {
        val lines = GlideSampleRecorder.readAll(context).lines().filter { it.isNotBlank() }
        val checked = HashMap<String, Int>()
        val guesses = HashMap<String, HashMap<String, Int>>()
        var done = 0
        for (batch in lines.chunked(40)) {
            if (cancelled()) return null
            for ((line, read) in batch.zip(KrustBridge.safeReadRecordedSwipes(batch))) {
                val (right, guess) = read ?: continue
                val word = line.substringBefore('\t')
                checked.merge(word, 1, Int::plus)
                if (!right) guesses.getOrPut(word) { HashMap() }.merge(guess, 1, Int::plus)
            }
            done += batch.size
            progress((done * 100 / lines.size).coerceAtMost(99))
        }
        val result = checked.mapValues { (word, n) ->
            val counts = guesses[word].orEmpty()
            val top = counts.maxByOrNull { it.value }
            Misread(counts.values.sum(), n, top?.key.orEmpty(), top?.value ?: 0)
        }
        LearningSettings.GLIDE_MISREAD_WORDS.set(context, result.count { it.value.wrong > 0 })
        return result
    }

    fun onSwipeRecorded(context: Context) {
        val n = counter(context).incrementAndGet()
        if (n % PERSIST_EVERY == 0) LearningSettings.GLIDE_SWIPES_SINCE_TUNE.set(context, n)
    }

    /** Called when the keyboard hides, so the fit never competes with typing for the CPU. */
    fun retuneIfDue(context: Context) {
        if (!LearningSettings.GLIDE_AUTO_TUNE.get(context) || !LearningSettings.GLIDE_RECORDING.get(context)) return
        if (counter(context).get() >= RETUNE_EVERY) tune(context, auto = true) {}
    }

    @Synchronized
    private fun counter(context: Context): AtomicInteger =
        sinceTune ?: AtomicInteger(LearningSettings.GLIDE_SWIPES_SINCE_TUNE.get(context)).also { sinceTune = it }
}
