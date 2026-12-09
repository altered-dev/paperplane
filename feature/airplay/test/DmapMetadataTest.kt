package tv.airplay.protocol

import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class DmapMetadataTest {
    @Test
    fun readsNestedMusicFieldsAndDirectVideoTitle() {
        val track = tag("mlit", tag("minm", "Ночной рейс".encodeToByteArray()) + tag("asar", "Pilot".encodeToByteArray()))
        val fields = assertNotNull(DmapMetadata.parse(tag("mcon", track) + tag("ppvt", "Episode".encodeToByteArray())))
        assertEquals("Ночной рейс", fields.title)
        assertEquals("Pilot", fields.artist)
        assertEquals("Episode", fields.videoTitle)
    }

    @Test
    fun inspectsNestedAlbumAndUnknownHeadersWithoutTheirPayloads() {
        val headers = mutableListOf<Triple<String, Int, Boolean>>()
        val invalid = ByteBuffer.allocate(8).put("asar".encodeToByteArray()).putInt(-5).array()
        val children = tag("asal", "EP".encodeToByteArray()) + tag("xtr1", byteArrayOf(1)) + invalid
        val fields = assertNotNull(DmapMetadata.parse(tag("mlit", children)) { name, size, valid ->
            headers += Triple(name, size, valid)
        })
        assertEquals("EP", fields.album)
        assertEquals(listOf(Triple("mlit", children.size, true), Triple("asal", 2, true),
            Triple("xtr1", 1, true), Triple("asar", -5, false)), headers)
    }

    @Test
    fun ignoresAnIncompleteChildWithoutDiscardingLaterSiblings() {
        val incomplete = ByteBuffer.allocate(8).put("asar".encodeToByteArray()).putInt(6).array()
        val fields = assertNotNull(DmapMetadata.parse(tag("mlit", incomplete) + tag("minm", "Track".encodeToByteArray())))
        assertNull(fields.artist)
        assertEquals("Track", fields.title)
    }

    @Test
    fun capsFieldLengthAndRejectsPacketsOverTheBudget() {
        val fields = assertNotNull(DmapMetadata.parse(tag("minm", "a".repeat(520).encodeToByteArray())))
        assertEquals("a".repeat(512), fields.title)
        assertNull(DmapMetadata.parse(ByteArray(32_769)))
    }

    private fun tag(name: String, value: ByteArray): ByteArray =
        ByteBuffer.allocate(8 + value.size).put(name.encodeToByteArray()).putInt(value.size).put(value).array()
}
