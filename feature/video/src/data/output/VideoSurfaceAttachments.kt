package tv.airplay.video.data.output

import android.view.Surface
import tv.airplay.domain.Mode
import tv.airplay.domain.media.SessionRoute
import tv.airplay.domain.media.SurfaceConnections

class VideoSurfaceAttachments(
    private val mirror: MirrorOutput,
    private val video: VideoOutput,
    private val isCurrentSession: (SessionRoute) -> Boolean,
) : SurfaceConnections {
    private val bindings = mutableMapOf<Mode, () -> Unit>()

    override fun connectSurface(route: SessionRoute, surface: Surface): (() -> Unit)? {
        if (!isCurrentSession(route)) return null
        val detach: () -> Unit = when (route.mode) {
            Mode.MIRROR -> {
                mirror.attach(surface)
                ({ mirror.detach(surface) })
            }
            Mode.VIDEO -> {
                video.attachVideo(surface)
                ({ video.detachVideo(surface) })
            }
            Mode.MUSIC -> return null
        }
        bindings[route.mode] = detach
        return {
            // A previous NavEntry can dispose its surface after the replacement is attached.
            if (bindings[route.mode] === detach) {
                bindings.remove(route.mode)
                detach()
            }
        }
    }

    override fun close() {
        bindings.values.forEach { it() }
        bindings.clear()
    }
}
