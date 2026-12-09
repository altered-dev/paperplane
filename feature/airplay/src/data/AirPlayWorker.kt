package tv.airplay.airplay.data

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** The native library and listening port are process-wide. A new listener starts after the old one drains. */
class AirPlayWorker {
    private val executor = ThreadPoolExecutor(
        1, 1, 30, TimeUnit.SECONDS, LinkedBlockingQueue(),
        { task -> Thread(task, "AirPlay lifecycle") },
    ).apply { allowCoreThreadTimeOut(true) }

    fun post(action: () -> Unit) = executor.execute(action)
}
