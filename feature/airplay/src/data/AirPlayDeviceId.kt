package tv.airplay.airplay.data

import android.content.Context
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton
import dagger.hilt.android.qualifiers.ApplicationContext

@Singleton
class AirPlayDeviceId @Inject constructor(@ApplicationContext context: Context) {
    // Keep using the original store so installed receivers retain their identity.
    private val preferences = context.getSharedPreferences("receiver", Context.MODE_PRIVATE)

    @Synchronized
    fun read(): ByteArray {
        preferences.getString("id", null)?.let { hex ->
            return hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        }
        return ByteArray(6).also { id ->
            SecureRandom().nextBytes(id)
            id[0] = ((id[0].toInt() and 0xfc) or 2).toByte()
            val encoded = id.joinToString("") { "%02x".format(it.toInt() and 0xff) }
            preferences.edit().putString("id", encoded).apply()
        }
    }
}
