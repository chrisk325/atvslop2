package dev.orchard.launcher.data

import android.os.Process
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Where pictures are decoded, painted and blurred. These threads only get what drawing leaves over: on a TV with four
 * slow cores two ordinary ones painting a logo are enough to make every animation meanwhile miss its frames.
 *
 * One step above Android's own background priority: that would also confine them to a single core shared with every sync
 * and update on the TV, and artwork would come late.
 */
val Quiet = Executors.newFixedThreadPool(2, object : java.util.concurrent.ThreadFactory {
    private val count = AtomicInteger()

    override fun newThread(work: Runnable) = Thread({
        // There are no thread priorities off the device.
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND + Process.THREAD_PRIORITY_MORE_FAVORABLE) }
        work.run()
    }, "quiet-${count.incrementAndGet()}").apply { isDaemon = true }
}).asCoroutineDispatcher()
