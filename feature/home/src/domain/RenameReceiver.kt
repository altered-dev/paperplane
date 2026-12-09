package tv.airplay.setup.domain

import javax.inject.Inject

import tv.airplay.setup.domain.controller.ReceiverSettings

internal sealed interface NameEdit {
    data class Accepted(val name: String) : NameEdit
    data class Rejected(val issue: ReceiverNameIssue) : NameEdit
}

internal fun validateReceiverName(value: String): NameEdit {
    val name = value.trim()
    val issue = receiverNameIssue(name)
    return if (issue == null) NameEdit.Accepted(name) else NameEdit.Rejected(issue)
}

internal class RenameReceiver @Inject constructor(private val settings: ReceiverSettings) {
    operator fun invoke(value: NameEdit.Accepted) =
        settings.update(settings.current().copy(name = value.name, usesDeviceName = false))
}
