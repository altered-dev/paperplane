package tv.airplay.app

import android.app.Service
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import tv.airplay.receiver.session.ReceiverRun

@AndroidEntryPoint(Service::class)
class ReceiverService : Hilt_ReceiverService() {
    @Inject lateinit var reception: ReceiverRun
    private var latestStartId = 0

    override fun onCreate() {
        super.onCreate()
        reception.open { stopSelfResult(latestStartId) }
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        when (intent?.action) {
            START, null -> {
                startForeground(NOTIFICATION_ID, reception.foregroundNotification())
                reception.start()
            }
            STOP -> stopSelf()
            MEDIA -> reception.notificationCommand(intent)
        }
        return if (intent?.action == STOP) START_NOT_STICKY else START_STICKY
    }

    override fun onDestroy() {
        reception.close()
        super.onDestroy()
    }

    companion object {
        const val START = "tv.airplay.action.START"
        const val STOP = "tv.airplay.action.STOP"
        const val MEDIA = "tv.airplay.action.MEDIA"
        const val NOTIFICATION_ID = 1
    }
}
