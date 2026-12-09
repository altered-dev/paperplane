package tv.airplay.receiver

private const val AIRPLAY_NAME_BYTES = 60

fun airPlayDeviceName(systemName: String?, model: String?): String {
    val name = sequenceOf(systemName, model, "Paperplane").filterNotNull()
        .map { value -> value.filterNot(Char::isISOControl).trim() }.first(String::isNotEmpty)
    var end = 0
    var bytes = 0
    while (end < name.length) {
        val point = name.codePointAt(end)
        val size = when { point < 0x80 -> 1; point < 0x800 -> 2; point < 0x10000 -> 3; else -> 4 }
        if (bytes + size > AIRPLAY_NAME_BYTES) break
        bytes += size
        end += Character.charCount(point)
    }
    return name.substring(0, end).trimEnd()
}
