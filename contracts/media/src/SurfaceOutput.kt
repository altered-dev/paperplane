package tv.airplay.domain.media

import android.view.Surface

fun interface SurfaceOutput {
    fun connectSurface(route: SessionRoute, surface: Surface): (() -> Unit)?
}
