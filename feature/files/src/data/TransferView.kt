package tv.airplay.transfer

data class TransferView(
    val address: String = "",
    val pin: String = "",
    val files: List<FileView> = emptyList(),
    val error: String? = null,
    val requirePin: Boolean = true,
    val pairingId: String = "",
    val connectedClients: Int = 0,
)

data class FileView(
    val id: String,
    val name: String,
    val size: Long,
    val written: Long,
    val state: FileState,
    val uri: String? = null,
    val thumbnail: ByteArray? = null,
)

internal fun TransferFile.view() = FileView(id, storedName ?: source.name, source.size, written, state, uri, thumbnail)
