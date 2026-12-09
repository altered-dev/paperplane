package tv.airplay.keyboard.android

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import tv.airplay.app.keyboardIsSelected

internal fun observeKeyboardSelection(context: Context) = callbackFlow {
    val resolver = context.contentResolver
    val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            trySend(keyboardIsSelected(context))
        }
    }
    resolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.DEFAULT_INPUT_METHOD), false, observer)
    trySend(keyboardIsSelected(context))
    awaitClose { resolver.unregisterContentObserver(observer) }
}
