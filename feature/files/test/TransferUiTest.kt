package tv.airplay.transfer.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import tv.airplay.transfer.FileView
import tv.airplay.transfer.FileState
import tv.airplay.transfer.TransferView

class TransferUiTest {
    @Test
    fun byteProgressAdvancesBeforeLargeFileIsPublished() {
        val done = FileView("1", "photo.jpg", 10, 10, FileState.SAVED)
        val writing = FileView("2", "video.mp4", 90, 40, FileState.WRITING)
        val before = TransferUi(TransferView(files = listOf(done, writing)))
        val after = TransferUi(before.snapshot.copy(files = listOf(done, writing.copy(written = 60))))
        assertEquals(1, before.saved)
        assertEquals(before.saved, after.saved)
        assertEquals(.5f, before.ratio)
        assertEquals(.7f, after.ratio)
        assertTrue(after.active)
    }

    @Test
    fun emptyPayloadsReachCompletionOnlyAfterPublication() {
        val empty = FileView("1", "empty.txt", 0, 0, FileState.COMMITTING)
        val current = TransferUi(TransferView(files = listOf(empty)))
        val saved = TransferUi(TransferView(files = listOf(empty.copy(state = FileState.SAVED))))
        assertEquals(0f, current.ratio)
        assertFalse(current.complete)
        assertEquals(1f, saved.ratio)
        assertTrue(saved.complete)
        assertFalse(saved.active)
        assertFalse(TransferUi(TransferView()).complete)
    }

    @Test
    fun fileSizesAndCountsMatchReceiverCopy() {
        assertEquals("1,2 МБ", bytes(1_200_000))
        assertEquals("Загружено 0 файлов из 1", receivedFileCount(0, 1))
        assertEquals("Загружен 1 файл из 2", receivedFileCount(1, 2))
        assertEquals("Загружено 2 файла из 11", receivedFileCount(2, 11))
        assertEquals("Загружено 11 файлов", receivedFileCount(11, 11))
        assertEquals("Загружено 14 файлов из 21", receivedFileCount(14, 21))
        assertEquals("Загружен 21 файл", receivedFileCount(21, 21))
        assertEquals("Загружено 22 файла", receivedFileCount(22, 22))
        assertEquals("Загружено 111 файлов", receivedFileCount(111, 111))
    }
}
