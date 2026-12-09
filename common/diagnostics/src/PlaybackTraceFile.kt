package tv.airplay.diagnostics

import android.util.Log
import java.io.File
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicLong

/** Single writer; receipt of a media callback never waits for the TV's storage. */
internal class PlaybackTraceFile(directory: File) {
    private val queue = ArrayBlockingQueue<String>(1024)
    private val skipped = AtomicLong()

    init {
        Thread({
            val output = TraceFiles(directory)
            val batch = ArrayList<String>(128)
            while (true) {
                batch.add(queue.take())
                queue.drainTo(batch, 127)
                try {
                    val missing = skipped.getAndSet(0)
                    if (missing > 0) batch.add(0, "[file queue full · missed $missing log lines]")
                    output.append(batch)
                } catch (failure: IOException) {
                    Log.w("PaperplaneTraceFile", "Could not write ${batch.size} lines: ${failure.javaClass.simpleName}")
                }
                batch.clear()
            }
        }, "Paperplane-trace-file").apply { isDaemon = true; start() }
    }

    fun offer(line: String) {
        if (!queue.offer(line)) skipped.incrementAndGet()
    }
}

internal class TraceFiles(private val directory: File, private val limitBytes: Long = 2L * 1024 * 1024) {
    fun append(lines: List<String>) {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Could not create trace directory")
        val current = File(directory, "current.log")
        val bytes = lines.joinToString("\n", postfix = "\n").toByteArray(Charsets.UTF_8)
        if (current.length() > 0 && current.length() + bytes.size > limitBytes) {
            java.nio.file.Files.move(current.toPath(), File(directory, "previous.log").toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
        current.appendBytes(bytes)
    }
}
