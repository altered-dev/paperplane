package tv.airplay.receiver.presentation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import tv.airplay.domain.media.Commands
import tv.airplay.domain.media.MediaItem
import tv.airplay.app.ReceiverService

internal data class MediaNotice(
    val item: MediaItem,
    val title: String,
    val detail: String,
    val playing: Boolean?,
    val commands: Commands,
)

internal class ReceiverNotification(private val context: Context, private val screenIntent: () -> Intent) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun createChannel() {
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "AirPlay", NotificationManager.IMPORTANCE_LOW))
    }

    fun openPlayer(): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        screenIntent().addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun update(detail: String, notice: MediaNotice?, token: MediaSession.Token) {
        manager.notify(ReceiverService.NOTIFICATION_ID, build(detail, notice, token))
    }

    fun build(detail: String, notice: MediaNotice?, token: MediaSession.Token): Notification {
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentIntent(openPlayer())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (notice == null) {
            val stop = PendingIntent.getService(
                context,
                1,
                Intent(context, ReceiverService::class.java).setAction(ReceiverService.STOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
            return builder.setContentTitle("AirPlay").setContentText(detail)
                .addAction(Notification.Action.Builder(null, "Выключить", stop).build())
                .build()
        }

        val item = notice.item
        val route = item.route
        var count = 0
        fun button(command: Long, icon: Int, text: String) {
            val action = Intent(context, ReceiverService::class.java).setAction(ReceiverService.MEDIA)
                .putExtra("mode", route.mode.name)
                .putExtra("action", command)
                .putExtra("sessionId", route.id)
                .putExtra("contentId", item.id)
                .setData(Uri.parse("paperplane:media/${route.id}/${item.id}/$command"))
            val pending = PendingIntent.getService(
                context,
                route.mode.ordinal * 10_000 + command.toInt(),
                action,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(Notification.Action.Builder(icon, text, pending).build())
            count++
        }

        if (notice.commands.previous) {
            button(PlaybackState.ACTION_SKIP_TO_PREVIOUS, android.R.drawable.ic_media_previous, "Предыдущий трек")
        }
        if (notice.commands.playPause) {
            when (notice.playing) {
                true -> button(PlaybackState.ACTION_PAUSE, android.R.drawable.ic_media_pause, "Пауза")
                false -> button(PlaybackState.ACTION_PLAY, android.R.drawable.ic_media_play, "Продолжить")
                null -> button(PlaybackState.ACTION_PLAY_PAUSE, android.R.drawable.ic_media_play, "Воспроизведение / пауза")
            }
        }
        if (notice.commands.next) {
            button(PlaybackState.ACTION_SKIP_TO_NEXT, android.R.drawable.ic_media_next, "Следующий трек")
        }
        button(PlaybackState.ACTION_STOP, android.R.drawable.ic_menu_close_clear_cancel, "Завершить трансляцию")
        return builder.setContentTitle(notice.title).setContentText(notice.detail)
            .setStyle(
                Notification.MediaStyle().setMediaSession(token)
                    .setShowActionsInCompactView(*IntArray(minOf(3, count)) { it }),
            )
            .build()
    }

    companion object {
        private const val CHANNEL = "receiver"
    }
}
