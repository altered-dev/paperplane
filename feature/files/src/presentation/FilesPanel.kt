package tv.airplay.transfer.ui

import androidx.compose.ui.text.AnnotatedString

import android.Manifest
import android.content.Context
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.LocalActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import tv.airplay.domain.ReceiverStart
import tv.airplay.transfer.android.FileTransferRuntime
import tv.airplay.transfer.android.ReceivedFiles
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import tv.airplay.transfer.TransferView
import tv.airplay.transfer.FileState
import tv.airplay.ui.Action
import tv.airplay.ui.PairingCodeScreen

@Composable
fun rememberFilesPanel(network: String, ethernet: Boolean, settings: () -> Unit): FilesPanel {
    val model: FilesViewModel = hiltViewModel()
    val actions = remember(model) { model.actions }
    val ui by model.state.collectAsStateWithLifecycle()
    val current = ui.snapshot
    val context = LocalContext.current
    val activity = LocalActivity.current
    var canWrite by remember { mutableStateOf(hasDownloadAccess(context)) }
    var requestedWrite by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        canWrite = granted
    }
    androidx.lifecycle.compose.LifecycleResumeEffect(context) {
        canWrite = hasDownloadAccess(context)
        onPauseOrDispose {}
    }
    val askWrite = {
        val permanent = requestedWrite && activity?.shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE) == false
        if (permanent) {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        } else {
            requestedWrite = true
            request.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }
    val grid = rememberLazyGridState()
    val folderFocus = remember { FocusRequester() }
    val openFile: (String) -> Unit = { uri ->
        if (!launchViewer(context, model.fileIntent(uri))) {
            Toast.makeText(context, "Нет приложения для открытия файла", Toast.LENGTH_SHORT).show()
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            result.data?.data?.takeIf { it.scheme == "content" }?.let { openFile(it.toString()) }
        }
    }
    val showFolder = {
        val intent = model.folderIntent()
        val launched = if (intent?.action == Intent.ACTION_OPEN_DOCUMENT) try {
            picker.launch(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        } else launchViewer(context, intent)
        if (!launched) Toast.makeText(context, "Не удалось открыть папку в проводнике", Toast.LENGTH_SHORT).show()
    }
    return FilesPanel(
        pairing = current.pin.isNotEmpty(),
        hasFiles = current.files.isNotEmpty(),
        progress = ui.ratio.takeIf { ui.active },
        progressLabel = "Загрузка ${ui.saved}/${current.files.size}".takeIf { ui.active },
        onTabClick = {
            if (!canWrite && !requestedWrite && Build.VERSION.SDK_INT < 29) askWrite()
        },
        cancelPairing = { actions.cancelPairing(current.pairingId) },
        pairingContent = {
            PairingCodeScreen(current.pin, AnnotatedString("в браузере, чтобы передать файлы")) {
                actions.cancelPairing(current.pairingId)
            }
        },
        content = { safe ->
            when {
                !canWrite -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Action("Разрешить запись в Загрузки", askWrite)
                }
                current.files.isEmpty() -> TransferWaiting(current, network, ethernet, settings, model::open, actions.setRequirePin, safe,
                    folderFocus, showFolder)
                else -> TransferQueue(ui, actions, grid, safe, folderFocus, showFolder, openFile)
            }
        },
    )
}

class FilesPanel internal constructor(
    val pairing: Boolean,
    val hasFiles: Boolean,
    val progress: Float?,
    val progressLabel: String?,
    val onTabClick: () -> Unit,
    val cancelPairing: () -> Unit,
    val pairingContent: @Composable () -> Unit,
    val content: @Composable (androidx.compose.ui.unit.Dp) -> Unit,
)

internal data class TransferUi(val snapshot: TransferView) {
    val saved = snapshot.files.count { it.state == FileState.SAVED }
    val complete = snapshot.files.isNotEmpty() && saved == snapshot.files.size
    val active = snapshot.files.any { it.state.live }
    val total = snapshot.files.sumOf { it.size }
    val written = snapshot.files.sumOf { it.written }
    val ratio = if (total > 0L) (written.toDouble() / total).toFloat().coerceIn(0f, 1f) else if (complete) 1f else 0f
}

internal class FileQueueActions(
    val cancelPairing: (String) -> Unit,
    val cancelFile: (String) -> Unit,
    val cancelAll: () -> Unit,
    val dismiss: () -> Unit,
    val setRequirePin: (Boolean) -> Unit,
)

@HiltViewModel
internal class FilesViewModel @Inject constructor(
    runtime: FileTransferRuntime,
    private val receiver: ReceiverStart,
    private val received: ReceivedFiles,
) : ViewModel() {
    val state = runtime.state.map(::TransferUi)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), TransferUi(runtime.state.value))
    val actions = FileQueueActions(runtime::cancelPairing, runtime::cancelFile, runtime::cancelAll, runtime::dismiss, runtime::setRequirePin)

    fun open() = receiver.requestStart()
    fun folderIntent() = received.folderIntent()
    fun fileIntent(uri: String) = received.fileIntent(uri)
}

private fun launchViewer(context: Context, intent: Intent?): Boolean = try {
    if (intent == null) false else {
        context.startActivity(intent)
        true
    }
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

private fun hasDownloadAccess(context: Context) = Build.VERSION.SDK_INT >= 29 ||
    context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
