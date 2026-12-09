package tv.airplay.airplay.session

import tv.airplay.diagnostics.PlaybackTrace

import android.os.Handler
import android.util.Log
import tv.airplay.domain.Mode
import tv.airplay.domain.ReceiverState
import tv.airplay.protocol.DacpController
import tv.airplay.receiver.ReceiverBinding

internal class ReceiverArtwork(
    private val main: Handler,
    private val controller: ReceiverBinding,
    private val dacp: DacpController,
) {
    private var artworkKey: Pair<String,String>? = null
    private var artworkGeneration = 0L
    private var artworkSenderGeneration = -1L
    private var pendingArtwork: Runnable? = null
    fun reset() {
        artworkGeneration++
        dacp.cancelArtwork()
        artworkKey=null
        pendingArtwork?.let(main::removeCallbacks)
        pendingArtwork=null
    }

    fun request() {
        val active=controller.state as? ReceiverState.Active ?: return
        val track=active.track
        if(active.mode!=Mode.MUSIC || !dacp.available || track.title.isBlank() || track.artwork!=null) {
            PlaybackTrace.changed("music.art.request") {
                "skipped mode=${active.mode} dacp=${dacp.available} blankTitle=${track.title.isBlank()} haveCover=${track.artwork != null}"
            }
            if(artworkKey!=null) reset()
            return
        }
        val key=track.title to track.artist
        val metadata = controller.metadata ?: return
        val sender=metadata.senderGeneration
        if(artworkKey==key && artworkSenderGeneration==sender) return
        PlaybackTrace.changed("music.art.request") { "scheduled title='${key.first}' artist='${key.second}' senderGeneration=$sender" }
        reset()
        artworkKey=key
        artworkSenderGeneration=sender
        val generation=artworkGeneration
        val backoff=longArrayOf(650, 1_250, 2_500, 5_000)
        fun stillNeeded(): Boolean {
            val current=controller.state as? ReceiverState.Active
            return generation==artworkGeneration && controller.metadata === metadata && metadata.senderGeneration==sender && dacp.available &&
                current?.mode==Mode.MUSIC && current.track.title==key.first &&
                current.track.artist==key.second && current.track.artwork==null
        }
        fun attempt(index: Int) {
            val request=Runnable {
                pendingArtwork=null
                if(!stillNeeded()) {
                    PlaybackTrace.event("music.art.fetch") { "attempt=${index + 1} skipped=stale" }
                    return@Runnable
                }
                dacp.requestArtwork { data ->
                    PlaybackTrace.event("music.art.fetch") { "attempt=${index + 1} bytes=${data?.size} scopeCurrent=${stillNeeded()}" }
                    if(stillNeeded()) {
                        if(data!=null) metadata.artwork(data,confirmedFor=key.first,confirmedArtist=key.second)
                        if(stillNeeded()) {
                            if(index+1<backoff.size) attempt(index+1)
                            else Log.i("AirPlayTV","Music artwork unavailable after DACP retries")
                        } else if(data!=null) Log.i("AirPlayTV","Music artwork received from DACP")
                    }
                }
            }
            pendingArtwork=request
            main.postDelayed(request,backoff[index])
        }
        attempt(0)
    }

}
