package tv.airplay.receiver

interface ReceiverDisplay {
    fun listening()
    fun present(background: Boolean)
    fun backgroundMusic()
    fun failed(message: String)
}
