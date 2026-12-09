package tv.airplay.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import ui.generated.resources.Res
import ui.generated.resources.pp_brand

@Composable
fun PaperplaneMark(modifier: Modifier = Modifier) {
    Image(painterResource(Res.drawable.pp_brand), contentDescription = null, modifier = modifier)
}

@Composable
fun ScreenBrand(modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val mark = if (maxWidth < 600.dp) 36.dp else 48.dp
        // The ink starts at x=6 and ends at y=38 in the original 48-unit view box.
        PaperplaneMark(Modifier
            .offset(x = maxWidth * .05f - mark / 8, y = maxHeight * .05f + 40.dp - mark * (38f / 48f))
            .size(mark))
    }
}
