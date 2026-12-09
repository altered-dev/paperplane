package tv.airplay.protocol

import java.nio.ByteBuffer

data class DmapMetadata internal constructor(
    val title: String?,
    val artist: String?,
    val videoTitle: String?,
    val album: String?,
) {
    companion object {
        private const val MAX_PACKET_BYTES = 32_768
        private const val MAX_VALUE_BYTES = 512
        private const val MAX_NESTING_DEPTH = 4
        private const val TAG_BYTES = 4
        private const val HEADER_BYTES = TAG_BYTES + Int.SIZE_BYTES

        fun parse(bytes: ByteArray, inspect: ((tag: String, size: Int, valid: Boolean) -> Unit)? = null): DmapMetadata? {
            if (bytes.size > MAX_PACKET_BYTES) return null
            val buffer = ByteBuffer.wrap(bytes)
            val tagBytes = ByteArray(TAG_BYTES)
            var album: String? = null
            var title: String? = null
            var artist: String? = null
            var videoTitle: String? = null

            fun readText(size: Int): String {
                val length = minOf(size, MAX_VALUE_BYTES)
                val start = buffer.position()
                return bytes.decodeToString(start, start + length)
            }

            fun read(end: Int, depth: Int) {
                while (end - buffer.position() >= HEADER_BYTES) {
                    buffer.get(tagBytes)
                    val tag = tagBytes.toString(Charsets.US_ASCII)
                    val size = buffer.int
                    val valid = size in 0..(end - buffer.position())
                    inspect?.invoke(if (tag.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }) tag else "????", size, valid)
                    if (!valid) return

                    val next = buffer.position() + size
                    when (tag) {
                        "minm" -> title = readText(size)
                        "asar" -> artist = readText(size)
                        "asal" -> album = readText(size)
                        "ppvt" -> videoTitle = readText(size)
                        "mlit", "mcon", "mlcl" -> if (depth < MAX_NESTING_DEPTH) read(next, depth + 1)
                    }
                    buffer.position(next)
                }
            }

            read(buffer.limit(), 0)
            return DmapMetadata(title, artist, videoTitle, album)
        }
    }
}
