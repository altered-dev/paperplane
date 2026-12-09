package tv.airplay.keyboard.android

internal class KeyboardRequestRejected(val status: Int, val code: String) : RuntimeException(code)

internal fun requireKeyboardRequest(condition: Boolean, status: Int, code: String) {
    if (!condition) throw KeyboardRequestRejected(status, code)
}
