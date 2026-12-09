package tv.airplay.app

import androidx.compose.ui.text.AnnotatedString
import org.jetbrains.compose.resources.stringResource

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tv.airplay.keyboard.android.KeyboardEditor
import tv.airplay.keyboard.android.KeyboardField
import tv.airplay.keyboard.android.KeyboardRuntime
import tv.airplay.keyboard.android.KeyboardView
import tv.airplay.keyboard.android.observeKeyboardSelection
import tv.airplay.network.LocalNetwork
import tv.airplay.ui.*

@Composable
fun KeyboardRoute(
    runtime: KeyboardRuntime,
    network: LocalNetwork,
    settings: () -> Unit,
    content: @Composable (pairing: Boolean, tab: @Composable () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val selection = remember(context) { observeKeyboardSelection(context) }
    val selected by selection.collectAsStateWithLifecycle(
        initialValue = keyboardIsSelected(context),
        minActiveState = Lifecycle.State.RESUMED,
    )
    val state by runtime.state.collectAsStateWithLifecycle()
    content(selected && state.pin.isNotEmpty()) {
        KeyboardTab(selected, state, network, settings, runtime::open, runtime::cancelPairing, runtime::setRequirePin,
            openSettings = { openKeyboardSettings(context, keyboardImeComponent(context)) }) {
            KeyboardTest(runtime::attachEditor, runtime::refreshEditor, runtime::detachEditor, runtime::disconnect)
        }
    }
}

@Composable
private fun KeyboardTab(
    selected: Boolean,
    state: KeyboardView,
    network: LocalNetwork,
    networkSettings: () -> Unit,
    retry: () -> Unit,
    cancelPairing: () -> Unit,
    requirePin: (Boolean) -> Unit,
    openSettings: () -> Unit,
    connected: @Composable () -> Unit,
) {
    when {
        !selected -> Message("Набирайте текст с телефона",
            "Выберите paperplane клавиатурой по умолчанию в настройках телевизора",
            "Настройки клавиатуры" to openSettings, initialFocus = false)
        state.connected -> connected()
        state.pin.isNotEmpty() -> {
            BackHandler(onBack = cancelPairing)
            PairingCodeScreen(state.pin, AnnotatedString("в браузере, чтобы подключить клавиатуру к устройству"),
                onCancel = cancelPairing)
        }
        else -> BoxWithConstraints(Modifier.fillMaxSize()) {
            BrowserWaiting(state.address, keyboardErrorText(state.error), "Клавиатура недоступна", network.name, network.ethernet,
                networkSettings, retry, maxHeight * .05f) {
                LabeledSwitch(stringResource(RequestCodeLabel), state.requirePin, glyph = "lock", onCheckedChange = requirePin)
            }
        }
    }
}

internal fun keyboardErrorText(error: String?): String? = when (error) {
    null -> null
    "no_network" -> "Подключите телевизор к Wi-Fi или Ethernet"
    else -> "Не удалось открыть подключение. Попробуйте ещё раз."
}

private fun openKeyboardSettings(context: Context, component: ComponentName) {
    val manager = context.getSystemService(InputMethodManager::class.java)
    if (manager.enabledInputMethodList.any { it.component == component }) {
        manager.showInputMethodPicker()
    } else openTvSettings(context, Settings.ACTION_INPUT_METHOD_SETTINGS)
}

internal fun openTvSettings(context: Context, action: String) {
    fun open(value: String) = context.startActivity(Intent(value).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    runCatching { open(action) }.recoverCatching { open(Settings.ACTION_SETTINGS) }.onFailure {
        Toast.makeText(context, "Откройте настройки телевизора", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun KeyboardTest(
    attach: (KeyboardEditor) -> Unit,
    refresh: (KeyboardEditor) -> Unit,
    detach: (KeyboardEditor) -> Unit,
    disconnect: () -> Unit,
) {
    var value by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        val text = "Работу клавиатуры можно проверить здесь"
        mutableStateOf(TextFieldValue(text, TextRange(text.length)))
    }
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val editor = remember(focus) {
        object : KeyboardEditor {
            override fun snapshot() = KeyboardField(value.text, value.selection.start, value.selection.end,
                label = "Проверка клавиатуры", imeOptions = EditorInfo.IME_ACTION_DONE)
            override fun edit(text: String, selectionStart: Int, selectionEnd: Int): Boolean {
                value = TextFieldValue(text, TextRange(selectionStart, selectionEnd))
                return true
            }
            override fun action() = focus.moveFocus(FocusDirection.Down)
        }
    }
    DisposableEffect(editor, detach) { onDispose { detach(editor) } }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(24.dp)) {
            Heading("Вводите текст в браузере")
            // The browser owns text entry. Keeping this local surface read-only prevents Android opening its IME.
            BasicTextField(value, {
                value = it
                refresh(editor)
            }, Modifier.width(650.dp).onPreviewKeyEvent { event ->
                val direction = when (event.key) {
                    Key.DirectionDown -> FocusDirection.Down
                    Key.DirectionUp -> FocusDirection.Up
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type == KeyEventType.KeyDown) focus.moveFocus(direction)
                true
            }.onFocusChanged {
                focused = it.isFocused
                if (focused) attach(editor) else detach(editor)
            }.paperplaneTextField(focused).padding(16.dp), readOnly = true, singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = Mint), cursorBrush = SolidColor(Mint))
            Action("Отключиться", disconnect)
        }
    }
}
