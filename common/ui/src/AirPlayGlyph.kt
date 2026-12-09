package tv.airplay.ui

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import org.jetbrains.compose.resources.painterResource
import ui.generated.resources.Res
import ui.generated.resources.pp_airplay
import ui.generated.resources.pp_audio
import ui.generated.resources.pp_mirror

enum class AirPlayGlyph { Mirror, Audio, Video }

@Composable
fun AirPlayIcon(glyph: AirPlayGlyph, modifier: Modifier = Modifier, tint: Color? = null) {
    val resource = when (glyph) {
        AirPlayGlyph.Mirror -> Res.drawable.pp_mirror
        AirPlayGlyph.Audio -> Res.drawable.pp_audio
        AirPlayGlyph.Video -> Res.drawable.pp_airplay
    }
    Image(painterResource(resource), contentDescription = null, modifier = modifier,
        colorFilter = tint?.let { ColorFilter.tint(it) })
}
