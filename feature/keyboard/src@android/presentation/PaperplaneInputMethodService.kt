package tv.airplay.app

import android.inputmethodservice.InputMethodService
import android.os.Build
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import tv.airplay.keyboard.android.KeyboardRuntime
import tv.airplay.network.NetworkStatus
import tv.airplay.ui.PaperplaneTheme

@AndroidEntryPoint(InputMethodService::class)
class PaperplaneInputMethodService : Hilt_PaperplaneInputMethodService(), SavedStateRegistryOwner {
    @Inject lateinit var runtime: KeyboardRuntime
    @Inject lateinit var network: NetworkStatus
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry get() = savedStateController.savedStateRegistry
    private var inputPanel: ComposeView? = null
    private var editor: InputConnectionEditor? = null
    private var extractionToken = 0

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

    override fun onCreateInputView(): View {
        val decor = requireNotNull(window.window).decorView
        decor.setViewTreeLifecycleOwner(this)
        decor.setViewTreeSavedStateRegistryOwner(this)
        return ComposeView(this).also { panel ->
            inputPanel = panel
            panel.setContent {
                PaperplaneTheme(inputPanel = true) {
                    CompactKeyboard(runtime, network, ::openSystemKeyboard)
                }
            }
        }
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onEvaluateInputViewShown(): Boolean =
        super.onEvaluateInputViewShown() || currentInputEditorInfo?.isTextTarget() == true

    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean {
        if (currentInputEditorInfo?.isTestField() == true) return false
        // Some TV remotes advertise a hardware keyboard. Honor the app's show request for its editor.
        return super.onShowInputRequested(flags, configChange) || currentInputEditorInfo?.isTextTarget() == true
    }

    override fun onStartInput(info: EditorInfo, restarting: Boolean) {
        super.onStartInput(info, restarting)
        detachEditor()
        val connection = currentInputConnection ?: return
        if (info.isTestField() || !info.allowsRemoteEditing()) return
        val next = InputConnectionEditor(info, connection, ++extractionToken)
        editor = next
        runtime.attachEditor(next)
    }

    override fun onUpdateExtractedText(token: Int, text: ExtractedText?) {
        super.onUpdateExtractedText(token, text)
        // A notification may describe a partial replacement. Re-read the authoritative snapshot.
        editor?.takeIf { it.token == token }?.let(runtime::refreshEditor)
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        editor?.let(runtime::refreshEditor)
    }

    override fun onWindowShown() {
        super.onWindowShown()
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        inputPanel?.let { panel ->
            panel.post {
                if (isInputViewShown && !panel.hasFocus()) panel.requestFocus()
            }
        }
    }

    override fun onWindowHidden() {
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        super.onWindowHidden()
    }

    override fun onFinishInput() {
        detachEditor()
        super.onFinishInput()
    }

    override fun onUnbindInput() {
        detachEditor()
        super.onUnbindInput()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        handleRemoteKey(event) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        handleRemoteKey(event) || super.onKeyUp(keyCode, event)

    override fun onDestroy() {
        detachEditor()
        inputPanel?.disposeComposition()
        inputPanel = null
        super.onDestroy()
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
    }

    private fun detachEditor() {
        editor?.let(runtime::detachEditor)
        editor = null
    }

    private fun EditorInfo.isTestField(): Boolean =
        packageName == this@PaperplaneInputMethodService.packageName && privateImeOptions == "tv.airplay.app.keyboard.test"

    private fun EditorInfo.isTextTarget(): Boolean = inputType != InputType.TYPE_NULL && !isTestField()

    private fun handleRemoteKey(event: KeyEvent): Boolean {
        if (!isInputViewShown) return false
        // The editor window owns hardware focus. Deliver remote navigation to the compact panel.
        return when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> inputPanel?.dispatchKeyEvent(event) == true
            else -> false
        }
    }

    @Suppress("DEPRECATION")
    private fun openSystemKeyboard() {
        val manager = requireNotNull(getSystemService(InputMethodManager::class.java))
        val switched = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            switchToPreviousInputMethod()
        } else {
            manager.switchToLastInputMethod(window.window?.attributes?.token)
        }
        if (switched) return

        val alternative = manager.enabledInputMethodList.singleOrNull { it.packageName != packageName }
        if (alternative != null) switchInputMethod(alternative.id) else manager.showInputMethodPicker()
    }
}
