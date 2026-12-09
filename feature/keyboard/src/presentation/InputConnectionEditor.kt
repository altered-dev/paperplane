package tv.airplay.app

import android.os.Build
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import tv.airplay.keyboard.android.KeyboardEditor
import tv.airplay.keyboard.android.KeyboardField

internal class InputConnectionEditor(
    private val info: EditorInfo,
    private val connection: InputConnection,
    val token: Int,
) : KeyboardEditor {
    private val request = ExtractedTextRequest().also { it.token = token }
    private var lastField: KeyboardField? = null

    override fun snapshot(): KeyboardField? = readField().also { lastField = it }

    private fun readField(): KeyboardField? {
        val extracted = connection.getExtractedText(request, InputConnection.GET_EXTRACTED_TEXT_MONITOR) ?: return null
        val text = extracted.text?.toString() ?: return null
        if (extracted.startOffset != 0 || extracted.partialStartOffset >= 0 ||
            extracted.selectionStart !in 0..text.length || extracted.selectionEnd !in 0..text.length
        ) return null

        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) extracted.hint else null
        // Android has no standard validation-error or length-limit property on EditorInfo.
        // Cooperating editors can expose these two properties through their input extras.
        val extras = info.extras
        return KeyboardField(
            text = text,
            selectionStart = extracted.selectionStart,
            selectionEnd = extracted.selectionEnd,
            label = info.label?.toString().orEmpty(),
            hint = (hint ?: info.hintText)?.toString().orEmpty(),
            error = extras?.getCharSequence("tv.airplay.keyboard.error")?.toString().orEmpty(),
            inputType = info.inputType,
            imeOptions = info.imeOptions,
            actionLabel = info.actionLabel?.toString().orEmpty(),
            maxLength = extras?.getInt("tv.airplay.keyboard.maxLength", -1)?.takeIf { it >= 0 },
        )
    }

    override fun edit(text: String, selectionStart: Int, selectionEnd: Int): Boolean {
        if (selectionStart !in 0..text.length || selectionEnd !in 0..text.length) return false
        val current = lastField ?: return false
        if (readField() != current) return false
        connection.beginBatchEdit()
        try {
            if (current.text != text) {
                // Leave unchanged spans in the app intact, including styling either side of the edit.
                val start = current.text.commonPrefixWith(text).length
                val suffix = current.text.substring(start).commonSuffixWith(text.substring(start)).length
                if (!connection.finishComposingText() || !connection.setSelection(start, current.text.length - suffix)) {
                    return false
                }
                if (!connection.commitText(text.substring(start, text.length - suffix), 1)) return false
            }
            return connection.setSelection(selectionStart, selectionEnd)
        } finally {
            connection.endBatchEdit()
        }
    }

    override fun action(): Boolean {
        if (info.actionLabel != null) return connection.performEditorAction(info.actionId)
        val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0 ||
            action == EditorInfo.IME_ACTION_NONE || action == EditorInfo.IME_ACTION_UNSPECIFIED
        ) return false
        return connection.performEditorAction(action)
    }
}

internal fun EditorInfo.allowsRemoteEditing(): Boolean {
    val variation = inputType and InputType.TYPE_MASK_VARIATION
    return when (inputType and InputType.TYPE_MASK_CLASS) {
        InputType.TYPE_CLASS_TEXT -> variation != InputType.TYPE_TEXT_VARIATION_PASSWORD &&
            variation != InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD &&
            variation != InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
        InputType.TYPE_CLASS_NUMBER -> variation != InputType.TYPE_NUMBER_VARIATION_PASSWORD
        InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME -> true
        else -> false
    }
}
