package tv.airplay.music.platform

import android.graphics.Bitmap

fun interface ArtworkSource {
    suspend fun artwork(key: Long): Bitmap?
}
