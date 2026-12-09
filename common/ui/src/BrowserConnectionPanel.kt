package tv.airplay.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.jetbrains.compose.resources.stringResource

private val QrBackground = Color(0xff2b302e)

@Composable
fun QrWithAddress(address: String, qrSize: Dp, modifier: Modifier = Modifier) {
    if (address.isEmpty()) return
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Qr(address, Modifier.width(qrSize))
        Text(address.substringBefore('#'), color = Muted, fontSize = 16.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun Qr(address: String, modifier: Modifier) {
    val code = remember(address) { QRCodeWriter().encode(address, BarcodeFormat.QR_CODE, 1, 1) }
    Box(modifier.aspectRatio(1f).background(QrBackground, RoundedCornerShape(14.dp)).padding(8.dp),
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = "QR-код: " + address.substringBefore('#') }) {
            val scale = (size.minDimension / code.width).toInt()
            if (scale == 0) return@Canvas
            val width = code.width * scale.toFloat()
            val start = Offset(((size.width - width) / 2).toInt().toFloat(), ((size.height - width) / 2).toInt().toFloat())
            for (y in 0 until code.height) for (x in 0 until code.width) {
                if (code[x, y]) drawRect(Mint, start + Offset((x * scale).toFloat(), (y * scale).toFloat()), Size(scale.toFloat(), scale.toFloat()))
            }
        }
    }
}

@Composable
fun BrowserWaiting(address: String, error: String?, unavailableTitle: String, network: String, ethernet: Boolean,
                   settings: () -> Unit, retry: () -> Unit, safe: Dp,
                   modifier: Modifier = Modifier, actions: @Composable () -> Unit) {
    if (address.isEmpty() && error == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Busy("Запуск сервера")
        }
        return
    }
    BoxWithConstraints(modifier.fillMaxSize().padding(top = safe + 80.dp, bottom = safe)) {
        val portrait = maxWidth < maxHeight + safe * 2 + 80.dp
        val width = maxWidth
        val heading = if (width <= 850.dp) 42 else 52
        val style = MaterialTheme.typography.headlineLarge.copy(fontSize = heading.sp, lineHeight = (heading * 1.12f).sp)
        val qrSize = if (portrait) {
            val captionHeight = with(androidx.compose.ui.platform.LocalDensity.current) { 30.sp.toDp() }
            (minOf(491.dp, width * .7f, maxHeight - 80.dp) - captionHeight).coerceAtLeast(0.dp)
        } else {
            minOf(if (isTv()) 280.dp else 328.dp, width * .3f, maxHeight - 84.dp).coerceAtLeast(0.dp)
        }
        val copy: @Composable () -> Unit = {
            Column(horizontalAlignment = if (portrait) Alignment.CenterHorizontally else Alignment.Start,
                verticalArrangement = Arrangement.Top) {
                if (address.isEmpty()) {
                    Heading(unavailableTitle, heading)
                    error?.let {
                        Text(it, color = Muted)
                        Action("Обновить", retry)
                    }
                } else {
                    Text(stringResource(ScanQrCodeLabel), color = Ice, style = style)
                }
                NetworkConnection(network, ethernet, settings = settings)
            }
        }
        if (portrait) {
            val area = Modifier.align(Alignment.Center).padding(start = 24.dp, end = 24.dp, bottom = 96.dp)
            Column(area, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(32.dp)) {
                copy()
                QrWithAddress(address, qrSize)
            }
        } else {
            val gap = (width * .05625f).coerceIn(24.dp, 72.dp)
            val horizontalInset = width * .05f + 6.dp
            val copyWidth = (width - horizontalInset * 2 - qrSize - gap).coerceIn(0.dp, 608.dp)
            Row(Modifier.align(Alignment.Center).padding(bottom = 56.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
                if (address.isNotEmpty()) QrWithAddress(address, qrSize)
                Box(Modifier.width(copyWidth)) { copy() }
            }
        }
        FlowRow(Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            actions()
        }
    }
}
