package com.iannox.kibo.ui

/** Time that only passes when a test lets it. */
internal class FakeTimer : Timer {
    var now = 1_000L
    private val due = LinkedHashMap<Runnable, Long>()

    override fun start(task: Runnable, delayMs: Long) {
        due[task] = now + delayMs
    }

    override fun cancel(task: Runnable) {
        due.remove(task)
    }

    fun pass(ms: Long) {
        val end = now + ms
        while (true) {
            val (task, time) = due.minByOrNull { it.value }?.takeIf { it.value <= end } ?: break
            due.remove(task)
            now = time
            task.run()
        }
        now = end
    }
}
