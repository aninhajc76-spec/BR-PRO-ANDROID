package com.viraplay.player

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.InputDevice
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A UI preference only: does not touch login, account, panel or streams. */
internal enum class BrProLayoutMode(val label: String) {
    AUTO("Automático"), TV("TV"), MOBILE("Celular");
}

internal class BrProLayoutPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("brpro_layout", Context.MODE_PRIVATE)
    var mode: BrProLayoutMode
        get() = runCatching {
            BrProLayoutMode.valueOf(prefs.getString("mode", "AUTO") ?: "AUTO")
        }.getOrDefault(BrProLayoutMode.AUTO)
        set(value) { prefs.edit().putString("mode", value.name).apply() }
}

/**
 * Do not use Build.FINGERPRINT or Build.MODEL to infer television:
 * a phone emulator is still a phone. Also do not use screen size alone:
 * tablets must keep their touch UI. The user can override AUTO explicitly.
 */
internal fun detectBrProTv(context: Context, configuration: Configuration): Boolean {
    val pm = context.packageManager
    val ui = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    val configMode = configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
    val declaredTv = ui?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        configMode == Configuration.UI_MODE_TYPE_TELEVISION ||
        pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
        pm.hasSystemFeature("android.hardware.type.television")
    if (declaredTv) return true

    // Compatibility for some AOSP-based TV emulators and Android TV boxes.
    val nonTouch = !pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
    val wide = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
        configuration.screenWidthDp >= 600
    val dpadNavigation = configuration.navigation == Configuration.NAVIGATION_DPAD ||
        InputDevice.getDeviceIds().any { id ->
            val device = InputDevice.getDevice(id)
            device != null && device.sources and InputDevice.SOURCE_DPAD == InputDevice.SOURCE_DPAD
        }
    return nonTouch && wide && dpadNavigation
}

@Composable
internal fun BrProLayoutPicker(
    selected: BrProLayoutMode,
    onSelected: (BrProLayoutMode) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Visual do aplicativo", color = Color.White, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BrProLayoutMode.entries.forEach { choice ->
                FilterChip(
                    selected = selected == choice,
                    onClick = { onSelected(choice) },
                    label = { Text(choice.label, fontSize = 12.sp) }
                )
            }
        }
    }
}
