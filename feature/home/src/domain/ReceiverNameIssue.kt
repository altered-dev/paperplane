package tv.airplay.setup.domain

private const val AIRPLAY_NAME_BYTES = 60

enum class ReceiverNameIssue { EMPTY, CONTROL_CHARACTER, TOO_LONG }

fun receiverNameIssue(name: String): ReceiverNameIssue? = when {
    name.isBlank() -> ReceiverNameIssue.EMPTY
    name.any(Char::isISOControl) -> ReceiverNameIssue.CONTROL_CHARACTER
    name.toByteArray(Charsets.UTF_8).size > AIRPLAY_NAME_BYTES -> ReceiverNameIssue.TOO_LONG
    else -> null
}
