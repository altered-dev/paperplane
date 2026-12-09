package tv.airplay.transfer.android

import tv.airplay.transfer.FileState
import tv.airplay.transfer.Offer
import tv.airplay.transfer.OfferState
import tv.airplay.transfer.QueueFailure
import tv.airplay.transfer.SourceFile
import tv.airplay.transfer.TransferFile
import tv.airplay.transfer.UploadFailure

internal data class ClientRegistration(val token: String, val revision: Long, val trustCookie: String?)

internal data class FileReceipt(
    val id: String,
    val offerId: String,
    val source: SourceFile,
    val state: FileState,
    val written: Long,
    val attempt: Int,
    val failure: UploadFailure?,
    val storedName: String?,
)

internal data class OfferReceipt(val id: String, val state: OfferState, val files: List<FileReceipt>, val failure: QueueFailure?)
internal data class QueueReceipt(val revision: Long, val receiverName: String, val offers: List<OfferReceipt>, val visibleFiles: List<FileReceipt>)

internal fun TransferFile.receipt() = FileReceipt(id, offerId, source, state, written, attempt, failure, storedName)
internal fun Offer.receipt() = OfferReceipt(id, state, files.map(TransferFile::receipt), failure)
