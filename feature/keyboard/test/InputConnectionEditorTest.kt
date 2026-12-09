package tv.airplay.app

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InputConnectionEditorTest {
    private val info = EditorInfo().apply {
        inputType = InputType.TYPE_CLASS_TEXT
        hintText = "Введите запрос"
        imeOptions = EditorInfo.IME_ACTION_SEARCH
    }
    private val connection = TestConnection()
    private val editor = InputConnectionEditor(info, connection, 17)

    @Test
    fun updatesOnlyChangedRangeWithoutSplittingEmojiAndPreservesSelectionDirection() {
        val before = requireNotNull(editor.snapshot())
        assertEquals("Введите запрос", before.hint)
        assertEquals(EditorInfo.IME_ACTION_SEARCH, before.imeOptions)
        assertTrue(editor.edit("А😃Б", 3, 1))
        assertEquals(listOf(1 to 3, 3 to 1), connection.selections)
        assertEquals(listOf("😃"), connection.commits)
        assertEquals(0, connection.batchDepth)
        assertEquals("А😃Б", editor.snapshot()?.text)
    }

    @Test
    fun ignoresStaleEditsAndDoesNotPublishPartialText() {
        editor.snapshot()
        connection.value.text = "Приложение уже изменило текст"
        assertFalse(editor.edit("АБ", 1, 1))
        assertTrue(connection.commits.isEmpty())
        connection.value.partialStartOffset = 1
        assertNull(editor.snapshot())
        connection.value.partialStartOffset = -1
        connection.value.startOffset = 20
        assertNull(editor.snapshot())
    }

    @Test
    fun forwardsNativeActionAndDoesNotDispatchActionForMultilineEnter() {
        assertTrue(editor.action())
        assertEquals(EditorInfo.IME_ACTION_SEARCH, connection.action)
        info.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_ENTER_ACTION
        assertFalse(editor.action())
        info.actionLabel = "Опубликовать"
        info.actionId = 42
        assertTrue(editor.action())
        assertEquals(42, connection.action)
    }

    @Test
    fun neverAttachesRawAndPasswordEditors() {
        assertTrue(info.allowsRemoteEditing())
        for (type in listOf(
            InputType.TYPE_NULL,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
        )) {
            info.inputType = type
            assertFalse(info.allowsRemoteEditing(), "inputType = $type")
        }
    }

    private class TestConnection : InputConnectionWrapper(null, false) {
        val value = ExtractedText().apply {
            text = "А😀Б"
            partialStartOffset = -1
            partialEndOffset = -1
            selectionStart = 1
            selectionEnd = 1
        }
        val selections = mutableListOf<Pair<Int, Int>>()
        val commits = mutableListOf<String>()
        var action = 0
        var batchDepth = 0

        override fun getExtractedText(request: ExtractedTextRequest, flags: Int): ExtractedText {
            assertEquals(17, request.token)
            assertEquals(InputConnection.GET_EXTRACTED_TEXT_MONITOR, flags)
            return value
        }

        override fun beginBatchEdit(): Boolean { batchDepth++; return true }
        override fun endBatchEdit(): Boolean { batchDepth--; return true }
        override fun finishComposingText(): Boolean = true

        override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
            commits += text.toString()
            value.text = value.text.toString().replaceRange(value.selectionStart, value.selectionEnd, text)
            return true
        }

        override fun setSelection(start: Int, end: Int): Boolean {
            selections += start to end
            value.selectionStart = start
            value.selectionEnd = end
            return true
        }

        override fun performEditorAction(editorAction: Int): Boolean {
            action = editorAction
            return true
        }
    }
}
