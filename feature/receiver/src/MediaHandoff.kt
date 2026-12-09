package tv.airplay.receiver

import tv.airplay.domain.Mode
import tv.airplay.domain.Track
import java.util.zip.CRC32

/** RAOP sends title and artwork separately, sometimes after a video has already stopped. Main-thread only. */
internal class MediaHandoff(
    private val publish: (Track) -> Unit,
    private val schedule: (Long, () -> Unit) -> Unit,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val observe: ((String, () -> String) -> Unit)? = null,
) : ReceiverMetadataInput {
    private var mode: Mode? = null
    private var afterVideo = false
    private var waiting = false
    private var filmPacket = false
    private var replaced = false
    private var track = Track()
    private var previousTitle = ""
    private var previousArt: Long? = null
    private var senderId: String? = null
    override var senderGeneration = 0L
        private set
    private data class AlbumArt(val bytes: ByteArray, val time: Long)
    private val covers = LinkedHashMap<Pair<String,String>, AlbumArt>(8, .75f, true)
    private var stagedSong: Track? = null
    private var stagedAt = 0L
    private var earlyArt: ByteArray? = null
    private var earlyAt = 0L
    private var uncertainFilmArt = false
    private val filmTitles = linkedSetOf<String>()
    private val filmArt = linkedSetOf<Long>()
    private var epoch = 0L
    private var timer = false
    private var scheduledAt = 0L
    private var changedAt = 0L
    private var publishedAt: Long? = null

    private fun decision(reason: String) {
        observe?.invoke("music.handoff") {
            "$reason mode=$mode afterVideo=$afterVideo waiting=$waiting filmPacket=$filmPacket " +
                "track='${track.title}' artist='${track.artist}' bytes=${track.artwork?.size} staged='${stagedSong?.title}' " +
                "earlyBytes=${earlyArt?.size} filmTitles=${filmTitles.size} filmArt=${filmArt.size} senderGeneration=$senderGeneration"
        }
    }

    /** Scope the RAM-only cache to a verified peer. Ordinary format/teardown changes retain it. */
    override fun sender(id: String?) {
        if (id == senderId) return
        val hadSender = senderId != null
        senderId = id
        senderGeneration++
        covers.clear()
        if (hadSender) {
            val oldMode = mode
            reset()
            mode = oldMode
            afterVideo = oldMode == Mode.VIDEO
            if (oldMode == Mode.MUSIC) publish(track)
        }
    }

    fun reset() {
        decision("reset previous state")
        epoch++
        mode = null
        afterVideo = false
        waiting = false
        filmPacket = false
        replaced = false
        track = Track()
        previousTitle = ""
        previousArt = null
        earlyArt = null
        stagedSong = null
        uncertainFilmArt = false
        filmTitles.clear()
        filmArt.clear()
        timer = false
        publishedAt = null
    }

    fun video(title: String? = null) {
        if (mode != Mode.VIDEO) {
            val prior = track
            reset()
            mode = Mode.VIDEO
            afterVideo = true
            previousTitle = prior.title
            previousArt = prior.artwork?.let(::fingerprint)
        }
        title?.let(::videoMetadata)
    }

    override fun videoMetadata(title: String) {
        if (!afterVideo || title.isBlank()) return decision("ignore film title: outside video handoff or blank")
        val name = title.trim()
        remember(filmTitles,name)
        covers.entries.removeAll { it.key.first == name }
        stagedSong?.takeIf { it.title == name }?.let { song ->
            song.artwork?.let { remember(filmArt,fingerprint(it)) }
            stagedSong=null
        }
        if (previousTitle == name) previousArt?.let { remember(filmArt,it) }
        if (track.title == name) {
            track.artwork?.let { remember(filmArt,fingerprint(it)) }
            track = Track()
            filmPacket = true
            if (mode == Mode.MUSIC && !waiting) publish(track)
        }
    }

    fun music() {
        if (mode == Mode.MUSIC) return
        mode = Mode.MUSIC
        waiting = afterVideo
        // A sender may attach an artist to a movie too. If nothing identifies the previous
        // movie, wait for matching music metadata or a confirmed song from this peer.
        stagedSong?.takeIf { now()-stagedAt <= 8_000 && it.title !in filmTitles &&
            (filmTitles.isNotEmpty() || covers.containsKey(it.title to it.artist)) }?.let {
            track=it
            filmPacket=false
            stagedSong=null
        }
        track = attachEarly(track)
        stagedSong?.let { staged ->
            observe?.invoke("music.handoff.staged") {
                "kept unpublished title='${staged.title}' artist='${staged.artist}' expired=${now()-stagedAt > 8_000} " +
                    "film=${staged.title in filmTitles} knownFilm=${filmTitles.isNotEmpty()} cachedSong=${covers.containsKey(staged.title to staged.artist)}"
            }
        }
        decision("entered music")
        if (track.title.isNotBlank() || track.artwork != null) changed()
    }

    fun ended(mode: Mode? = null) {
        if (mode != null && mode != this.mode) return decision("end ignored: another metadata mode")
        if (this.mode == Mode.VIDEO) {
            this.mode = null // Keep video fingerprints across VIDEO -> READY -> MUSIC.
            decision("ended video; retain film quarantine")
            return
        }
        reset()
    }

    override fun confirmSong(title: String, artist: String) {
        if (mode != Mode.MUSIC) return decision("ignore confirmation outside music")
        if (track.title.isNotBlank()) return decision("ignore confirmation: title already known")
        if (title.isBlank()) return decision("ignore confirmation: empty title")
        if (title in filmTitles) return decision("ignore confirmation: known film title")
        val staged = stagedSong
        if (afterVideo && (artist.isBlank() || !(covers.containsKey(title to artist) ||
            staged?.title == title && staged.artist == artist))) return decision("ignore uncorroborated song after video")
        metadata(title, artist)
    }

    override fun metadata(title: String?, artist: String?) {
        if (mode == Mode.VIDEO) {
            val name=title?.trim().orEmpty()
            val performer=artist?.trim().orEmpty()
            if (name.isBlank()) return decision("ignore blank title in video")
            // Untagged RAOP packets can straddle onAudioFormat. Do not label a song as film
            // simply because the old decoder is still active. An explicit film title wins.
            if (name in filmTitles || performer.isEmpty() && filmTitles.isEmpty()) {
                videoMetadata(name)
                filmPacket=true
                decision("classified as film")
            } else {
                val prior=stagedSong
                stagedSong=if(prior?.title==name && (performer.isBlank() || performer==prior.artist)) prior
                    else Track(name, performer)
                stagedAt=now()
                filmPacket=false
                decision("staged potential song while in video")
            }
            return
        }
        val name = title?.trim()
        if (afterVideo && name != null && name in filmTitles) {
            filmPacket = true
            return decision("reject known film title")
        }
        if (!name.isNullOrBlank()) filmPacket = false
        if (filmPacket) return decision("ignore film metadata continuation")
        if (title == null && artist == null) return decision("ignore absent title and artist")
        val staged=stagedSong
        if(staged!=null && name!=null) {
            stagedSong=null
            if(now()-stagedAt<=8_000 && staged.title==name && (artist.isNullOrBlank() || artist==staged.artist)) {
                track=staged.copy(artist=artist?.takeIf { it.isNotBlank() } ?: staged.artist)
                decision("accepted matching staged song")
                changed()
                return
            }
        }
        var next = track
        if (afterVideo && publishedAt == null && !name.isNullOrBlank() && name != track.title) {
            if (track.title.isNotBlank()) {
                // A different item replaced the whole provisional pair during the handoff.
                videoMetadata(track.title)
                replaced = true
                filmPacket = false
                next = Track()
            }
        }
        val differentTitle = !name.isNullOrBlank() && next.title.isNotBlank() && name != next.title
        val differentArtist = !artist.isNullOrBlank() && next.artist.isNotBlank() && artist != next.artist
        if (differentTitle || differentArtist) {
            next = Track(name ?: next.title, artist ?: "")
        } else next = next.copy(title = name ?: next.title, artist = artist ?: next.artist)
        next = attachEarly(next)
        if (next != track) {
            track = next
            decision("updated music metadata")
            changed()
        } else decision("metadata unchanged")
    }

    override fun artwork(bytes: ByteArray, confirmedFor: String?, confirmedArtist: String?) {
        if (bytes.size > 2_000_000) return decision("reject cover: exceeds byte limit")
        if (confirmedFor != null && (mode != Mode.MUSIC || confirmedFor.isBlank() || confirmedFor != track.title)) return decision("reject cover: track/mode mismatch")
        if (confirmedArtist != null && confirmedArtist != track.artist) return decision("reject cover: artist mismatch")
        val key = if (afterVideo && bytes.isNotEmpty()) fingerprint(bytes) else null
        if (key != null && key in filmArt) return decision("reject previously seen film cover")
        if(mode==Mode.VIDEO && !filmPacket && stagedSong!=null && now()-stagedAt<=8_000) {
            if(bytes.isNotEmpty()) stagedSong=stagedSong?.copy(artwork=bytes)
            return decision("staged cover with potential song")
        }
        if (mode == Mode.VIDEO && (filmArt.isEmpty() || filmPacket)) {
            if (key != null) remember(filmArt,key)
            return decision("quarantined film cover")
        }
        val nextCandidate = waiting && track.artwork != null && bytes.isNotEmpty() && !bytes.contentEquals(track.artwork)
        if (confirmedFor == null && (mode != Mode.MUSIC || afterVideo && (track.title.isBlank() || filmPacket || nextCandidate))) {
            // A sender may send its new JPEG before either the audio-format event or DMAP title.
            // Keep one candidate separate; an unrelated late film packet cannot replace the visible cover.
            if (bytes.isNotEmpty()) {
                earlyArt = bytes
                earlyAt = now()
                uncertainFilmArt = filmPacket && filmArt.isEmpty()
            }
            return decision("staged early cover")
        }
        earlyArt = null
        val art = bytes.takeIf { it.isNotEmpty() }
        if (!art.contentEquals(track.artwork)) {
            track = track.copy(artwork=art)
            changed()
        }
    }

    private fun changed() {
        if (mode != Mode.MUSIC) return decision("retained without publish: outside music")
        if (!waiting) {
            publishMusic()
            return
        }
        if (track.title.isBlank()) return decision("wait for title")
        changedAt = now()
        val wait = delay()
        if (!timer || changedAt + wait < scheduledAt) arm(++epoch, wait)
    }

    private fun delay(): Long =
        if (!replaced && track.artist.isBlank() && (filmTitles.isEmpty() || track.title == previousTitle)) 2000L else 750L

    private fun arm(id: Long, time: Long) {
        observe?.invoke("music.handoff.timer") { "armed delayMs=$time epoch=$id" }
        timer = true
        scheduledAt = now() + time
        schedule(time) {
            if (id != epoch) return@schedule decision("discard obsolete timer")
            timer = false
            if (!waiting || track.title.isBlank() || track.title in filmTitles) return@schedule decision("timer omitted: no longer waiting, blank or film title")
            val left = changedAt + delay() - now()
            if (left > 0) arm(id,left) else {
                waiting = false
                publishedAt = now()
                track = attachEarly(track)
                publishMusic()
            }
        }
    }

    private fun publishMusic() {
        if (senderId != null && track.title.isNotBlank() && track.artist.isNotBlank()) {
            covers.entries.removeAll { now()-it.value.time > 30*60_000L }
            val key=track.title to track.artist
            val cached=covers[key]
            val art=track.artwork
            if(art!=null && cached?.bytes !== art) {
                covers[key]=AlbumArt(art,now())
                var total=covers.values.sumOf { it.bytes.size }
                val oldest=covers.entries.iterator()
                while((covers.size>8 || total>6_000_000) && oldest.hasNext()) {
                    total-=oldest.next().value.bytes.size
                    oldest.remove()
                }
            } else if(art==null && cached!=null && (!afterVideo || fingerprint(cached.bytes) !in filmArt)) {
                track=track.copy(artwork=cached.bytes)
            }
        }
        decision("publish music")
        publish(track)
    }

    private fun attachEarly(item: Track): Track {
        val bytes = earlyArt ?: return item
        if (now()-earlyAt > 8000 || afterVideo && fingerprint(bytes) in filmArt) {
            earlyArt = null
            decision("discard expired or film early cover")
            return item
        }
        if (afterVideo && item.title.isBlank() || filmPacket || uncertainFilmArt) {
            decision("hold early cover: ambiguous movie or missing title")
            return item
        }
        val fresh = !afterVideo || item.artist.isNotBlank() || replaced || filmTitles.isNotEmpty()
        if (!fresh) {
            decision("hold early cover: no confirming song evidence")
            return item
        }
        earlyArt = null
        return item.copy(artwork = bytes)
    }

    private fun <T> remember(items: MutableSet<T>, item: T) {
        if (items.add(item) && items.size > 6) items.remove(items.first())
    }

    private fun fingerprint(bytes: ByteArray): Long = CRC32().apply { update(bytes) }.value
}
