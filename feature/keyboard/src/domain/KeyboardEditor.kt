package tv.airplay.keyboard.android

/** Snapshot of one fully accessible, non-sensitive editor. Offsets count UTF-16 code units. */
data class KeyboardField(
    val text: String,
    val selectionStart: Int,
    val selectionEnd: Int,
    val label: String = "",
    val hint: String = "",
    val error: String = "",
    val inputType: Int = 1,
    val imeOptions: Int = 0,
    val actionLabel: String = "",
    val maxLength: Int? = null,
    val readOnly: Boolean = false,
)

/** Each focus generation gets a distinct instance. All callbacks execute on the Android main thread. */
interface KeyboardEditor {
    fun snapshot(): KeyboardField?
    fun edit(text: String, selectionStart: Int, selectionEnd: Int): Boolean
    fun action(): Boolean
}

data class KeyboardView(
    val address: String = "",
    val pin: String = "",
    val requirePin: Boolean = true,
    val connected: Boolean = false,
    val error: String? = null,
)
