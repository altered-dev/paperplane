package tv.airplay.receiver

internal class ReceiverVisibility {
    private var screens = 0
    private var recreating = false
    val visible get() = screens > 0
    val background get() = !visible && !recreating

    fun started() {
        screens++
        recreating = false
    }

    fun stopped(rotating: Boolean) {
        if (screens == 0) return
        screens--
        if (!visible) recreating = rotating
    }
}
