import tv.airplay.receiver.ReceiverController
import tv.airplay.receiver.MediaHandoff
import tv.airplay.domain.*
import kotlin.test.Test

class ReceiverTest {
    @Test
    fun restartInvalidatesOldCallbacksBeforeObserversSeeStarting() {
        val receiver = ReceiverController(object : SettingsStore {
            override fun load() = Settings()
            override fun save(settings: Settings) = Unit
        })
        val previous = receiver.starting()
        receiver.ready()
        val unsubscribe = receiver.subscribe { state ->
            if (state == ReceiverState.Starting) {
                check(!receiver.accepts(previous))
                receiver.disabled()
            }
        }
        val interrupted = receiver.starting()
        check(!receiver.accepts(interrupted))
        check(receiver.state == ReceiverState.Disabled)
        unsubscribe()
    }

    @Test fun receiverLifecycle() = checkReceiverLifecycle()
    @Test fun mediaHandoff() = checkMediaHandoff()
    @Test fun sameSenderArtwork() = checkSameSenderArtwork()

}

private fun checkReceiverLifecycle() {
    val store = object : SettingsStore {
        var value = Settings()
        override fun load() = value
        override fun save(settings: Settings) { value = settings }
    }
    val receiver = ReceiverController(store)
    val observed = mutableListOf<ReceiverState>()
    val unsubscribe = receiver.subscribe { observed.add(it) }
    check(observed.single() == ReceiverState.Disabled)
    receiver.configure(Settings("Телевизор"))
    check(store.load().name == "Телевизор")
    val old = receiver.starting()
    receiver.ready()
    receiver.pairing("0581")
    check(receiver.state == ReceiverState.Pairing("0581"))
    receiver.ready()
    check(receiver.state is ReceiverState.Pairing)
    receiver.ended(Mode.MIRROR)
    check(receiver.state is ReceiverState.Pairing)
    receiver.connection(true)
    check(receiver.state == ReceiverState.Connected())
    receiver.senderName("  iPhone Анны\n")
    check(receiver.state == ReceiverState.Connected("iPhone Анны"))
    receiver.pairing("0581")
    check(receiver.state == ReceiverState.Pairing("0581", "iPhone Анны"))
    receiver.connection(true)
    receiver.ended() // An expired PIN cannot end an authenticated idle session.
    check(receiver.state == ReceiverState.Connected("iPhone Анны"))
    receiver.active(Mode.MUSIC)
    check((receiver.state as ReceiverState.Active).senderName == "iPhone Анны")
    receiver.musicControls(true)
    receiver.track { it.copy(title = "Название") }
    receiver.ended(Mode.MIRROR)
    check((receiver.state as ReceiverState.Active).track.title == "Название")
    check((receiver.state as ReceiverState.Active).musicControls)
    receiver.musicControls(false)
    check(!(receiver.state as ReceiverState.Active).musicControls)
    receiver.pairing("1122")
    check(receiver.state is ReceiverState.Active)
    receiver.ended(Mode.MUSIC)
    check(receiver.state == ReceiverState.Connected("iPhone Анны"))
    receiver.connection(false)
    check(receiver.state == ReceiverState.Ready)
    receiver.pairing("0047")
    receiver.connection(false) // The sender closes its discovery socket while the prompt is open.
    check(receiver.state == ReceiverState.Pairing("0047"))
    receiver.ended()
    check(receiver.state == ReceiverState.Ready)
    receiver.connection(true) // A previously paired sender does not need a PIN screen.
    check(receiver.state == ReceiverState.Connected())
    check(receiver.starting() != old && !receiver.accepts(old))
    receiver.ready()
    check(receiver.state == ReceiverState.Ready)
    val tv = FrameSize(1920, 1080)
    val portrait = FrameSize(498, 1080)
    receiver.active(Mode.MIRROR, portrait)
    receiver.active(Mode.MIRROR, tv)
    receiver.musicControls(true)
    check((receiver.state as ReceiverState.Active).frameSize == tv)
    check(!(receiver.state as ReceiverState.Active).musicControls)
    receiver.fail("video error", listening = true)
    check(receiver.state == ReceiverState.Error("video error", listening = true))
    receiver.dismissPlaybackError()
    check(receiver.state == ReceiverState.Ready)
    receiver.fail("receiver error")
    receiver.dismissPlaybackError()
    check(receiver.state == ReceiverState.Error("receiver error"))
    unsubscribe()
    receiver.disabled()
    check(observed.last() == ReceiverState.Error("receiver error"))
}

private fun checkMediaHandoff() {
    var clock = 0L
    val pending = mutableListOf<Pair<Long,()->Unit>>()
    val published = mutableListOf<Track>()
    val handoff = MediaHandoff({ published.add(it) }, { delay, task -> pending.add(clock+delay to task) }, { clock })
    fun advance(ms: Long) {
        val end = clock+ms
        while (true) {
            val next = pending.minByOrNull { it.first }?.takeIf { it.first <= end } ?: break
            pending.remove(next)
            clock = next.first
            next.second()
        }
        clock = end
    }
    val film = byteArrayOf(1,2)
    val album = byteArrayOf(3,4)
    handoff.video("Фильм")
    handoff.artwork(film)
    handoff.ended(Mode.VIDEO)
    handoff.metadata("Фильм",null)
    handoff.music()
    handoff.ended(Mode.VIDEO) // Late callback after music format arrived.
    handoff.artwork(film.copyOf())
    advance(2100)
    check(published.isEmpty())
    handoff.metadata("Песня","Исполнитель")
    advance(500)
    handoff.artwork(album)
    advance(749)
    check(published.isEmpty())
    advance(1)
    check(published.single() == Track("Песня","Исполнитель",album))
    handoff.metadata("Фильм", null)
    handoff.artwork(film)
    check(published.size==1)

    published.clear()
    handoff.video()
    handoff.music()
    handoff.metadata("Поздний фильм",null)
    handoff.artwork(film)
    advance(250)
    handoff.metadata("Свежий трек", null)
    handoff.artwork(album)
    advance(750)
    check(published.single() == Track("Свежий трек","",album))

    published.clear()
    handoff.video()
    handoff.music()
    handoff.metadata("Сольная пьеса",null)
    advance(1999)
    check(published.isEmpty())
    advance(1)
    check(published.single() == Track("Сольная пьеса"))

    published.clear()
    handoff.video()
    handoff.music()
    handoff.metadata("Фильм с задержкой", null)
    handoff.artwork(film)
    advance(500)
    handoff.videoMetadata("Фильм с задержкой")
    advance(2000)
    check(published.isEmpty())
    handoff.metadata("Трек без обложки","Исполнитель")
    handoff.artwork(film.copyOf())
    advance(750)
    check(published.single() == Track("Трек без обложки","Исполнитель"))

    published.clear()
    handoff.video()
    handoff.music()
    handoff.metadata("Уже закрытый сеанс", null)
    handoff.reset()
    advance(3000)
    check(published.isEmpty())
    handoff.music()
    handoff.metadata("Первая песня","Исполнитель")
    check(published.single() == Track("Первая песня","Исполнитель"))

    // On some senders the new cover arrives once, before both audio format and title.
    published.clear()
    handoff.reset()
    handoff.artwork(album)
    handoff.music()
    handoff.metadata("Новый альбом","Группа")
    check(published.last() == Track("Новый альбом","Группа",album))

    published.clear()
    handoff.video()
    handoff.music()
    handoff.artwork(album)
    handoff.metadata("Трек с ранней картинкой","Группа")
    advance(750)
    check(published.single() == Track("Трек с ранней картинкой","Группа",album))

    // A late film title and repeat thumbnail may be interleaved with the next album JPEG.
    published.clear()
    handoff.video("Фильм")
    handoff.artwork(film)
    handoff.ended(Mode.VIDEO)
    handoff.metadata("Фильм",null)
    handoff.artwork(album)
    handoff.artwork(film.copyOf())
    handoff.metadata("Новый альбом","Группа")
    handoff.music()
    advance(750)
    val fresh = Track("Новый альбом","Группа",album)
    check(published.single() == fresh)
    advance(7000)
    handoff.metadata("Фильм",null)
    handoff.artwork(film.copyOf(), "Новый альбом")
    handoff.artwork(byteArrayOf(99), "Старый трек")
    check(published.single() == fresh)
    val verified = byteArrayOf(5,6)
    handoff.artwork(verified, "Новый альбом")
    check(published.last() == fresh.copy(artwork=verified))

    // Two covers precede the second title in a single burst.
    published.clear()
    handoff.video()
    handoff.music()
    handoff.metadata("Другая передача",null)
    handoff.artwork(film)
    handoff.artwork(album)
    handoff.metadata("Свежий трек","Группа")
    advance(750)
    check(published.single() == Track("Свежий трек","Группа",album))
}

private fun checkSameSenderArtwork() {
    var clock=0L
    val jobs=mutableListOf<Pair<Long,()->Unit>>()
    val published=mutableListOf<Track>()
    val handoff=MediaHandoff(published::add,{ delay,job -> jobs.add(clock+delay to job) },{ clock })
    fun advance(ms:Long) {
        val end=clock+ms
        while(true) {
            val next=jobs.minByOrNull { it.first }?.takeIf { it.first<=end } ?: break
            jobs.remove(next)
            clock=next.first
            next.second()
        }
        clock=end
    }
    val album=byteArrayOf(9,3)
    val film=byteArrayOf(9,4)
    val song=Track("Same title","Artist",album)
    handoff.sender("verified A")
    handoff.music()
    handoff.metadata(song.title,song.artist)
    handoff.artwork(album)
    check(published.last()==song)
    handoff.ended(Mode.MUSIC)
    handoff.video("Film")
    handoff.artwork(film)
    handoff.metadata(song.title,song.artist)
    handoff.ended(Mode.VIDEO)
    handoff.music()
    advance(800)
    check(published.last()==song) // Returning to the same song without another push.
    handoff.video("Film")
    handoff.ended(Mode.VIDEO)
    handoff.music()
    published.clear()
    handoff.confirmSong("Film","Director")
    advance(2200)
    check(published.isEmpty())
    handoff.confirmSong(song.title,song.artist)
    advance(2200)
    check(published.single()==song) // The sender's current-item reply confirms the cached cover.
    handoff.metadata(song.title,"Another artist")
    check(published.last().artwork==null)
    handoff.artwork(album, song.title,song.artist)
    check(published.last().artwork==null) // A stale pull for a different performance.

    handoff.video("Film")
    handoff.artwork(film)
    handoff.metadata("Ahead of format","New artist")
    handoff.artwork(album)
    handoff.ended(Mode.VIDEO)
    handoff.music()
    advance(800)
    check(published.last()==Track("Ahead of format","New artist",album))

    handoff.video()
    handoff.metadata("Unidentified item","Possible director")
    handoff.artwork(film)
    handoff.music()
    published.clear()
    advance(2400)
    check(published.isEmpty()) // Ambiguous film metadata alone cannot supply a music cover.
    handoff.metadata("New song","New artist")
    advance(2400)
    check(published.single()==Track("New song","New artist"))

    handoff.sender("verified B")
    handoff.metadata(song.title,song.artist)
    check(published.last().artwork==null)
    handoff.artwork(album)
    handoff.ended(Mode.MUSIC)
    advance(31*60_000)
    handoff.music()
    handoff.metadata(song.title,song.artist)
    check(published.last().artwork==null)
}
