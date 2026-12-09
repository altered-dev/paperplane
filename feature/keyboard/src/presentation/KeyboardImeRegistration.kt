package tv.airplay.app

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.provider.Settings

// Android stores this exact component name as the selected input method across updates.
internal fun keyboardImeComponent(context: Context) =
    ComponentName(context.packageName, "tv.airplay.app.PaperplaneInputMethodService")

fun keyboardIsSelected(context: Context): Boolean {
    val selected = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
    return selected != null &&
        ComponentName.unflattenFromString(selected) == keyboardImeComponent(context)
}

fun syncKeyboardImeComponent(context: Context) {
    val manager = context.packageManager
    // PackageManager can parse manifest booleans against the default configuration at install time.
    // Resolve the form factor on the running device before the system enumerates its keyboards.
    val uiMode = context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
    val state = if (uiMode == Configuration.UI_MODE_TYPE_TELEVISION) {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    } else {
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    }
    val component = keyboardImeComponent(context)
    if (manager.getComponentEnabledSetting(component) != state) {
        manager.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
    }
}
