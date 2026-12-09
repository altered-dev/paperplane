package tv.airplay.receiver.service

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import tv.airplay.receiver.ReceiverComponent

fun observeDeviceName(context: Context, receiver: ReceiverComponent) {
    context.contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.DEVICE_NAME), false,
        object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = receiver.deviceNameChanged()
        })
}
