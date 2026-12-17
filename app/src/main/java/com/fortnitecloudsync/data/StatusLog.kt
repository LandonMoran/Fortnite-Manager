package com.fortnitecloudsync.data

/**
 * The one place a plain object can write a line into the app's status log, the
 * log that CopyLog reads and copies.
 *
 * The screen owns that log, so it sets [sink] when it starts. With no sink the
 * lines are dropped, and no caller has to know where the log lives.
 */
object StatusLog {

    @Volatile
    var sink: ((String) -> Unit)? = null

    /** The running session's generation, when a screen owns one. */
    @Volatile
    var generation: (() -> Long?)? = null

    /** The generation bound on this thread, for one worker or call. */
    private val boundGeneration = ThreadLocal<Long?>()

    /** Run [block] with [gen] bound, so its log lines belong to that session. */
    fun <T> withGeneration(gen: Long?, block: () -> T): T {
        val previous = boundGeneration.get()
        if (gen == null) boundGeneration.remove() else boundGeneration.set(gen)
        try {
            return block()
        } finally {
            if (previous == null) boundGeneration.remove() else boundGeneration.set(previous)
        }
    }

    /** The bound session generation, or the current session's generation. */
    fun currentGeneration(): Long? = boundGeneration.get() ?: generation?.invoke()

    fun add(line: String) {
        sink?.invoke(line)
    }

    /**
     * A detail line for the copy log only.
     *
     * The screens draw the status list, and a drawn line is also spoken, so a
     * developer dump of the shape `book_level 21, book_xp 78,025` must not go
     * there. It goes to [SessionLog], which the Copy control copies and no screen
     * reads in the status list.
     */
    fun detail(line: String) {
        val gen = currentGeneration()
        val session = generation?.invoke()
        if (gen != null && session != null && gen != session) return
        SessionLog.add(line)
    }
}

/**
 * The status list, appended under one lock.
 *
 * Two writers can run at the same time: a sign-in line and a party line, or a
 * screen and a worker. Each used to read the list, add its line and write the
 * list back, so the slower writer put its copy over the faster one and one line
 * was lost. [appendTo] reads, adds and writes inside one lock, so no line is
 * dropped and the newest line is never out of order.
 */
object StatusLines {

    /** The most lines the Log screen keeps. */
    const val CAP = 200

    private val lock = Any()

    /** One list with [entry] added, and the oldest lines dropped over [cap]. */
    fun append(current: List<String>, entry: String, cap: Int = CAP): List<String> {
        val next = current.toMutableList()
        next.add(entry)
        while (next.size > cap) next.removeAt(0)
        return next
    }

    /**
     * Append one line to a list held outside this object.
     *
     * [read] and [write] both run inside the one lock, so a second writer waits
     * for the first to finish and then adds to the list the first one wrote.
     */
    fun appendTo(
        read: () -> List<String>,
        write: (List<String>) -> Unit,
        entry: String,
        cap: Int = CAP
    ) = synchronized(lock) {
        write(append(read(), entry, cap))
    }
}
