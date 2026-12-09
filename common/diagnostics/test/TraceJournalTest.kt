package tv.airplay.diagnostics

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TraceJournalTest {
    @Test
    fun privateLogRotatesOnUtf8BytesAndSurvivesWriterRestart() {
        val directory = java.nio.file.Files.createTempDirectory("paperplane-trace").toFile()
        try {
            TraceFiles(directory, 10).append(listOf("пр"))
            TraceFiles(directory, 10).append(listOf("ab"))
            assertEquals("пр\nab\n", directory.resolve("current.log").readText())
            TraceFiles(directory, 10).append(listOf("cd"))
            assertEquals("пр\nab\n", directory.resolve("previous.log").readText())
            assertEquals("cd\n", directory.resolve("current.log").readText())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun repeatedCallbacksRemainVisibleButUnchangedStateIsQuiet() {
        val log = mutableListOf<String>()
        val journal = TraceJournal({ 10L }, log::add)
        journal.record("RX", "title=A", false)
        journal.record("RX", "title=A", false)
        journal.record("UI", "absent", true)
        journal.record("UI", "absent", true)
        journal.record("UI", "title=A", true)
        val snapshot = journal.snapshot()
        assertEquals(log, snapshot.recent.reversed().map { it.line })
        assertEquals(listOf(2L, 4L), snapshot.latest.map { it.number })
    }

    @Test
    fun boundedHistoryRetainsTheEarlierStageInTheInventory() {
        val journal = TraceJournal({ 0L }) {}
        journal.record("mirror teardown", "done", false)
        repeat(320) { journal.record("music", it.toString(), false) }
        val snapshot = journal.snapshot()
        assertEquals(300, snapshot.recent.size)
        assertEquals(321L, snapshot.recent.first().number)
        assertEquals(1L, snapshot.latest.first { it.key == "mirror teardown" }.number)
    }

    @Test
    fun longTextIsRedactedAndPreservedAcrossLogcatEntries() {
        val log = mutableListOf<String>()
        val journal = TraceJournal({ 0L }, log::add)
        journal.record("RX", "https://example.org/?secret=123 token=hidden\n192.168.0.1 fe80::a2%wlan0 " + "x".repeat(1200), false)
        val record = journal.snapshot().recent.single()
        for (privateValue in listOf("example.org", "hidden", "192.168", "fe80", "\n")) assertFalse(privateValue in record.line)
        assertTrue(record.detail.endsWith("x".repeat(1200)))
        assertEquals(2, log.size)
        assertEquals(record.detail, log.mapIndexed { index, line -> line.substringAfter("[${index + 1}/2] ") }.joinToString(""))
    }
}
