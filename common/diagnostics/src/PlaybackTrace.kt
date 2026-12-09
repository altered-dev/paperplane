package tv.airplay.diagnostics

import android.os.SystemClock
import android.util.Log
import java.io.File

data class PlaybackRecord(val number: Long, val elapsedMs: Long, val key: String, val detail: String) {
    val line get() = "#$number +${elapsedMs}ms  $key  $detail"
}

data class TraceSnapshot(val recent: List<PlaybackRecord>, val latest: List<PlaybackRecord>)

private val receiverInputs = listOf("metadata", "artwork", "progress", "audio source", "audio setup", "audio teardown",
    "flush", "sender name", "sender model", "sender address", "DACP peer", "DACP ID", "mirror", "video source",
    "video play", "video frames", "connection open", "connection close", "connection reset", "socket verified",
    "socket lost", "pairing", "audio format accepted", "sender volume", "volume query", "video size", "video seek",
    "video rate", "video stop", "video poll", "native messages").map { "RX · $it" }

fun traceDacp(stage: String, detail: String) {
    if (stage == "command" || stage == "seek") PlaybackTrace.event("DACP · $stage") { detail }
    else PlaybackTrace.changed("DACP · $stage") { detail }
}

/** One ordered stream shared by logcat and the TV panel, across receiver and navigation lifetimes. */
internal class TraceJournal(private val clock: () -> Long, private val log: (String) -> Unit) {
    private val started = clock()
    private val recent = ArrayDeque<PlaybackRecord>()
    private val latest = mutableMapOf<String, PlaybackRecord>()
    @Volatile var number = 0L
        private set

    @Synchronized fun record(key: String, detail: String, changesOnly: Boolean) {
        if (changesOnly && latest[key]?.detail == detail) return
        val safe = traceText(detail)
        if (changesOnly && latest[key]?.detail == safe) return
        val next = PlaybackRecord(number + 1, clock() - started, key, safe)
        latest[key] = next
        if (recent.size >= 300) recent.removeFirst()
        recent.addLast(next)
        if (next.line.length <= 900) log(next.line)
        else {
            val parts = safe.chunked(800)
            parts.forEachIndexed { index, part -> log("#${next.number} +${next.elapsedMs}ms  $key  [${index + 1}/${parts.size}] $part") }
        }
        number = next.number
    }

    @Synchronized fun snapshot() = TraceSnapshot(recent.reversed(), latest.values.sortedBy { it.key })
}

private val controlText = Regex("[\\p{Cc}\\p{Cf}]")
private val url = Regex("(?i)[a-z][a-z0-9+.-]*://[^\\s]+")
private val credential = Regex("(?i)\\b(?:active-remote|dacp-id|authorization|password|pin|token)\\s*[:=]\\s*[^\\s,;]+")
private val address = Regex("(?i)\\b(?:[0-9]{1,3}\\.){3}[0-9]{1,3}\\b|(?<![\\w:])(?:[0-9a-f]{0,4}:){2,}[0-9a-f:]{0,16}(?:%[\\w.-]+)?(?![\\w:])")

private fun traceText(text: String): String {
    val safe = text.replace(controlText, " ").replace(url, "[url]").replace(credential, "[credential]").replace(address, "[address]")
    return safe
}

object PlaybackTrace {
    @Volatile private var journal: TraceJournal? = null
    val enabled get() = journal != null
    val number get() = journal?.number ?: 0L

    fun start(debuggable: Boolean, receiverPackage: String, directory: File) {
        if (!debuggable || enabled) return
        val file = PlaybackTraceFile(directory)
        journal = TraceJournal(SystemClock::elapsedRealtime) {
            Log.i("PaperplaneTrace", it)
            file.offer(it)
        }
        event("APP · receiver") { "package=$receiverPackage pid=${android.os.Process.myPid()} startEpochMs=${System.currentTimeMillis()}" }
        for (key in receiverInputs) event(key) { "пока не поступало с запуска приложения" }
    }

    fun event(key: String, detail: () -> String) {
        journal?.record(key, detail(), false)
    }
    fun changed(key: String, detail: () -> String) {
        journal?.record(key, detail(), true)
    }
    fun snapshot() = journal?.snapshot() ?: TraceSnapshot(emptyList(), emptyList())
}
