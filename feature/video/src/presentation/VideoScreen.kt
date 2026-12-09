package tv.airplay.video.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.Flow
import tv.airplay.domain.Mode
import tv.airplay.domain.media.SessionRoute
import tv.airplay.video.presentation.player.SurfacePlayer
import tv.airplay.domain.media.SurfaceOutput
import tv.airplay.presentation.TransportEffect
import tv.airplay.ui.Busy
import tv.airplay.ui.Message
import tv.airplay.ui.MessageLayout
import tv.airplay.video.domain.VideoStatus

@Composable
internal fun VideoScreen(
    route: SessionRoute,
    ui: VideoUi,
    surface: SurfaceOutput,
    effects: Flow<TransportEffect>,
    onEvent: (VideoEvent) -> Unit,
) {
    BackHandler { onEvent(VideoEvent.Back) }
    val session = ui.session
    if (session == null) {
        Box(Modifier.fillMaxSize().background(Color.Black))
        return
    }
    val cover: (@Composable BoxScope.() -> Unit)? = when (val status = session.status) {
        VideoStatus.MirrorTimeout -> ({
            Message("Что-то пошло не так", "Проверьте подключение и снова выберите устройство для повтора экрана",
                "Переподключить" to { onEvent(VideoEvent.Retry) }, "Отключиться" to { onEvent(VideoEvent.Disconnect) },
                layout = MessageLayout.LongDescription)
        })
        is VideoStatus.Failed -> ({
            Message("Что-то пошло не так", status.message, "Повторить" to { onEvent(VideoEvent.Retry) },
                "Отключиться" to { onEvent(VideoEvent.Disconnect) }, layout = MessageLayout.ShortDescription)
        })
        VideoStatus.Finished -> ({
            Message("Просмотр завершён", null, "Смотреть снова" to { onEvent(VideoEvent.Replay) },
                "Готово" to { onEvent(VideoEvent.Disconnect) }, layout = MessageLayout.TitleOnly)
        })
        VideoStatus.Loading -> ({
            Busy(
                if (route.mode == Mode.MIRROR) "Загрузка повтора экрана" else "Загрузка видео",
                Modifier.align(Alignment.Center),
            )
        })
        VideoStatus.Ready -> null
    }
    SurfacePlayer(
        route, session.frameSize, surface,
        session.transport.playerState(), effects, ui.controls, session.sender, session.senderApp,
        onControls = { onEvent(VideoEvent.Controls(it)) },
        onCommand = { onEvent(VideoEvent.Transport(it)) },
        onDisconnect = { onEvent(VideoEvent.Disconnect) },
        title = session.title,
        attachSurface = session.status != VideoStatus.Finished && session.status !is VideoStatus.Failed,
        cover = cover,
    )
}
