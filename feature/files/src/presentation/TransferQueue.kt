package tv.airplay.transfer.ui

import org.jetbrains.compose.resources.stringResource

import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Size as AndroidSize
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tv.airplay.transfer.FileView
import tv.airplay.transfer.FileState
import tv.airplay.transfer.TransferView
import tv.airplay.ui.*

@Composable
internal fun TransferQueue(ui: TransferUi, component: FileQueueActions, grid: LazyGridState, safe: Dp,
                           folderFocus: FocusRequester, openFolder: () -> Unit, openFile: (String) -> Unit) {
    val view = ui.snapshot
    val tv = isTv()
    val panel = remember { FocusRequester() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val portrait = maxHeight > maxWidth
        val sideWidth = minOf(maxWidth * .34f, 352.dp)
        val gap = if (portrait) 12.dp else 24.dp
        val columns = if (tv) 3 else if (maxWidth < 600.dp) 2 else 4
        val content = Modifier.fillMaxSize().padding(start = maxWidth * .05f, end = maxWidth * .05f, top = safe + 68.dp)
        if (portrait) {
            Column(content.padding(bottom = safe), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FileGrid(view.files, grid, columns, tv, portrait, component.cancelFile, openFile, panel, Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
                    Column(Modifier.weight(.8f), horizontalAlignment = Alignment.CenterHorizontally) {
                        ConnectionCard(view, 168.dp, component.cancelPairing, folderFocus)
                    }
                    Column(Modifier.weight(1.2f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Summary(ui)
                        BatchActions(view, component, panel, folderFocus, openFolder)
                    }
                }
            }
        } else {
            Row(content, horizontalArrangement = Arrangement.spacedBy(gap)) {
                FileGrid(view.files, grid, columns, tv, portrait, component.cancelFile, openFile, panel, Modifier.weight(1f))
                BoxWithConstraints(Modifier.width(sideWidth).fillMaxHeight().padding(bottom = safe, top = 16.dp)) {
                    val panelHeight = maxHeight
                    val qrSize = minOf(288.dp, panelHeight * .38f)
                    Column(Modifier.verticalScroll(rememberScrollState()).heightIn(min = panelHeight).fillMaxWidth().padding(6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ConnectionCard(view, qrSize, component.cancelPairing, folderFocus)
                        Spacer(Modifier.weight(1f))
                        Summary(ui)
                        BatchActions(view, component, panel, folderFocus, openFolder)
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionCard(view: TransferView, qrSize: Dp, cancel: (String) -> Unit, folderFocus: FocusRequester) {
    if (view.pin.isEmpty()) {
        QrWithAddress(view.address, qrSize)
        return
    }
    Column(Modifier.fillMaxWidth().background(CardFill, RoundedCornerShape(16.dp)).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Введите код", color = Muted, fontSize = 16.sp)
        Text(view.pin, color = Ice, fontSize = 40.sp, lineHeight = 46.sp, letterSpacing = 3.sp)
        Text("в браузере, чтобы передать файлы", color = Muted, fontSize = 16.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Action("Отменить", {
            folderFocus.requestFocus()
            cancel(view.pairingId)
        })
    }
}

@Composable
private fun Summary(ui: TransferUi) {
    val total = bytes(ui.total)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(receivedFileCount(ui.saved, ui.snapshot.files.size),
            color = Ice, fontWeight = FontWeight.SemiBold, fontSize = 24.sp)
        Text(if (ui.complete) total else "${bytes(ui.written)} из $total", color = Muted, fontSize = 16.sp)
        LinearProgressIndicator(progress = { ui.ratio }, modifier = Modifier.fillMaxWidth(), color = Mint, trackColor = Rail)
    }
}

@Composable
private fun BatchActions(view: TransferView, component: FileQueueActions, panel: FocusRequester, folderFocus: FocusRequester,
                         open: () -> Unit) {
    LabeledSwitch(stringResource(RequestCodeLabel), view.requirePin, glyph = "lock", onCheckedChange = component.setRequirePin)
    Action("Открыть папку", open, Modifier.fillMaxWidth().focusRequester(folderFocus))
    val done = view.files.all { it.state == FileState.SAVED }
    Action(if (done) "Готово" else "Отменить всё", if (done) component.dismiss else component.cancelAll,
        Modifier.fillMaxWidth().focusRequester(panel))
}

@Composable
private fun FileGrid(files: List<FileView>, grid: LazyGridState, columns: Int, tv: Boolean, portrait: Boolean,
                     cancel: (String) -> Unit, openFile: (String) -> Unit, panel: FocusRequester, modifier: Modifier) {
    val requesters = remember { mutableMapOf<String, FocusRequester>() }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var previousIndex by rememberSaveable { mutableIntStateOf(0) }
    val ids = files.filter { it.state.live || it.state == FileState.FAILED || (it.state == FileState.SAVED && it.uri != null) }.map { it.id }
    LaunchedEffect(ids) {
        if (!tv || selected == null || selected in ids) return@LaunchedEffect
        val next = files.indices.filter { files[it].id in ids }.minByOrNull { kotlin.math.abs(it - previousIndex) }
        if (next == null) {
            selected = null
            panel.requestFocus()
        } else {
            grid.scrollToItem(next)
            withFrameNanos {}
            requesters[files[next].id]?.requestFocus()
        }
    }
    Box(modifier.fillMaxHeight()) {
        LazyVerticalGrid(GridCells.Fixed(columns), Modifier.fillMaxSize().padding(end = 8.dp)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val maxDepth = 32.dp.toPx()
                val depth = if (grid.firstVisibleItemIndex == 0) grid.firstVisibleItemScrollOffset.toFloat().coerceAtMost(maxDepth) else maxDepth
                if (depth > 0) drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), endY = depth),
                    size = Size(size.width, depth), blendMode = BlendMode.DstIn)
                if (portrait && grid.canScrollForward) {
                    val last = grid.layoutInfo.visibleItemsInfo.lastOrNull()
                    val remaining = if (last?.index == files.lastIndex && last != null)
                        (last.offset.y + last.size.height + grid.layoutInfo.afterContentPadding - grid.layoutInfo.viewportEndOffset)
                            .toFloat().coerceIn(0f, maxDepth) else maxDepth
                    if (remaining > 0) drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent),
                        startY = size.height - remaining, endY = size.height),
                        Offset(0f, size.height - remaining), Size(size.width, remaining), blendMode = BlendMode.DstIn)
                }
            }, state = grid, contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 24.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(files, key = { _, f -> f.id }) { index, file ->
                val requester = remember(file.id) { FocusRequester() }
                DisposableEffect(requester) {
                    requesters[file.id] = requester
                    onDispose { requesters.remove(file.id) }
                }
                FileCard(file, tv, requester, { selected = file.id; previousIndex = index }, cancel, openFile)
            }
        }
        Canvas(Modifier.align(Alignment.CenterEnd).width(4.dp).fillMaxHeight()) {
            if (!grid.canScrollForward && !grid.canScrollBackward) return@Canvas
            val visible = grid.layoutInfo.visibleItemsInfo
            val count = grid.layoutInfo.totalItemsCount.coerceAtLeast(1)
            val height = (size.height * visible.size / count).coerceIn(8.dp.toPx(), size.height)
            val ratio = if (!grid.canScrollForward) 1f else (grid.firstVisibleItemIndex.toFloat() /
                (count - visible.size).coerceAtLeast(1)).coerceIn(0f, 1f)
            drawRoundRect(Rail, Offset(0f, (size.height - height) * ratio), Size(size.width, height), CornerRadius(size.width / 2))
        }
    }
}

@Composable
private fun FileCard(file: FileView, tv: Boolean, requester: FocusRequester, onFocus: () -> Unit, cancel: (String) -> Unit, openFile: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    val reveal = remember { BringIntoViewRequester() }
    val margin = with(LocalDensity.current) { 6.dp.toPx() }
    LaunchedEffect(focused, bounds) {
        if (focused && tv && bounds.height > 0) {
            reveal.bringIntoView(Rect(-margin, -margin, bounds.width + margin, bounds.height + margin))
        }
    }
    val cancellable = file.state.live || file.state == FileState.FAILED
    val savedUri = file.uri?.takeIf { file.state == FileState.SAVED }
    val ratio = if (file.size > 0) (file.written.toDouble() / file.size).toFloat().coerceIn(0f, 1f) else 0f
    Column(Modifier.bringIntoViewRequester(reveal).onSizeChanged { bounds = it }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(if (tv) 1.75f else 1f)
            .focusRequester(requester).onFocusChanged { focused = it.isFocused; if (focused) onFocus() }
            .focusRing(focused, 14).clip(RoundedCornerShape(14.dp)).background(CardFill)
            .clickable(enabled = cancellable || savedUri != null,
                onClickLabel = if (savedUri == null) "Отменить загрузку ${file.name}" else "Открыть ${file.name}") {
                if (savedUri != null) openFile(savedUri) else cancel(file.id)
            },
            contentAlignment = Alignment.Center) {
            Symbol("description", Modifier.size(44.dp), Muted)
            FileThumbnail(file)
            if (file.state.live) Perimeter(ratio)
            if (focused && cancellable) Box(Modifier.align(Alignment.TopEnd).padding(7.dp).size(40.dp)
                .background(Ink, CircleShape), contentAlignment = Alignment.Center) {
                Symbol("close", Modifier.size(22.dp))
            }
        }
        Box(Modifier.height(44.dp), contentAlignment = Alignment.CenterStart) {
            Text(file.name, color = Ice, fontSize = 18.sp, lineHeight = 22.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Text(if (file.state == FileState.FAILED) "Ошибка" else bytes(file.size), color = if (file.state == FileState.FAILED) Color(0xffffb4ab) else Muted,
            fontSize = 16.sp, maxLines = 1)
    }
}

@Composable
private fun BoxScope.Perimeter(ratio: Float) {
    Canvas(Modifier.matchParentSize().padding(2.dp)) {
        val radius = CornerRadius(12.dp.toPx())
        val path = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, radius)) }
        drawPath(path, Rail, style = Stroke(3.dp.toPx()))
        val measure = PathMeasure().apply { setPath(path, false) }
        val progress = Path()
        measure.getSegment(0f, measure.length * ratio, progress, true)
        drawPath(progress, Mint, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
internal fun BoxScope.FileThumbnail(file: FileView) {
    val resolver = LocalContext.current.contentResolver
    val preview = file.thumbnail
    val source = file.uri?.takeIf { file.state == FileState.SAVED }
    val thumbnail by produceState<ImageBitmap?>(null, preview, source, resolver) {
        value = null
        value = withContext(Dispatchers.IO) {
            preview?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.let { return@withContext it.asImageBitmap() }
            if (source == null) return@withContext null
            runCatching {
                val uri = Uri.parse(source)
                if (Build.VERSION.SDK_INT >= 29) resolver.loadThumbnail(uri, AndroidSize(240, 240), null).asImageBitmap()
                else if (resolver.getType(uri)?.startsWith("image/") == true) {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                    opts.inSampleSize = (maxOf(opts.outHeight, opts.outWidth) / 240).coerceAtLeast(1)
                    opts.inJustDecodeBounds = false
                    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts)?.asImageBitmap() }
                } else null
            }.getOrNull()
        }
    }
    thumbnail?.let { Image(it, "Миниатюра ${file.name}", Modifier.matchParentSize(), contentScale = ContentScale.Crop) }
}
