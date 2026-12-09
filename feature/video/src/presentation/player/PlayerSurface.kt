package tv.airplay.video.presentation.player

import tv.airplay.player.*

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import tv.airplay.domain.FrameSize
import tv.airplay.ui.graphics.fitSize
import tv.airplay.domain.media.SessionRoute
import tv.airplay.domain.media.SurfaceOutput

@Composable
fun PlayerSurface(route: SessionRoute, size: FrameSize?, repository: SurfaceOutput, modifier: Modifier) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val maxWidth = constraints.maxWidth.coerceAtLeast(1)
        val maxHeight = constraints.maxHeight.coerceAtLeast(1)
        val (width, height) = if (size != null && size.width > 0 && size.height > 0)
            fitSize(size.width, size.height, maxWidth, maxHeight)
        else maxWidth to maxHeight
        AndroidView(
            modifier = Modifier.align(Alignment.Center).size(with(density) { width.toDp() }, with(density) { height.toDp() }),
            factory = { context -> SurfaceView(context).apply {
                isFocusable = false
                isFocusableInTouchMode = false
                holder.addCallback(object : SurfaceHolder.Callback {
                    private var detach: (() -> Unit)? = null
                    override fun surfaceCreated(holder: SurfaceHolder) {
                        detach?.invoke()
                        detach = repository.connectSurface(route, holder.surface)
                    }
                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        detach?.invoke()
                        detach = null
                    }
                })
            } },
        )
    }
}
