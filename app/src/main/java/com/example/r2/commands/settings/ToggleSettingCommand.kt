package com.example.r2.commands.settings

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.provider.Settings
import com.example.r2.accessibility.R1AccessibilityService
import com.example.r2.commands.Command
import com.example.r2.commands.CommandResult
import com.example.r2.commands.SettingType

/**
 * Command for "turn on/off <setting>", e.g. "turn on flashlight", "turn off wifi".
 *
 * These three settings need genuinely different approaches:
 *  - FLASHLIGHT is a true one-shot toggle - CameraManager can switch it
 *    on/off directly, no user interaction needed, no permission required.
 *  - WIFI/BLUETOOTH are NOT directly toggleable: since Android 10, apps
 *    can no longer silently flip radios on/off (a privacy restriction so
 *    apps can't secretly enable them to track you). If the R1
 *    Accessibility Service is enabled, we get around this the same way a
 *    person would - opening Quick Settings and tapping the tile - via
 *    [R1AccessibilityService.watchForToggle]. Without it, we fall back to
 *    opening the settings screen for you to tap yourself.
 */
class ToggleSettingCommand(
    private val setting: SettingType,
    private val turnOn: Boolean
) : Command {

    override fun execute(context: Context): CommandResult {
        return when (setting) {
            SettingType.FLASHLIGHT -> toggleFlashlight(context)
            SettingType.WIFI -> toggleRadio(
                context, tile = "wifi", panelAction = Settings.Panel.ACTION_WIFI, fallbackAction = Settings.ACTION_WIFI_SETTINGS, name = "wifi"
            )
            // Settings.Panel has no Bluetooth panel action, so the fallback
            // always opens the full Bluetooth settings screen.
            SettingType.BLUETOOTH -> toggleRadio(
                context, tile = "bluetooth", panelAction = null, fallbackAction = Settings.ACTION_BLUETOOTH_SETTINGS, name = "bluetooth"
            )
        }
    }

    /**
     * Tries the real, hands-free toggle via the Accessibility Service's
     * Quick Settings tile tap; falls back to opening a settings screen for
     * you to tap if the service isn't enabled.
     */
    private fun toggleRadio(
        context: Context,
        tile: String,
        panelAction: String?,
        fallbackAction: String,
        name: String
    ): CommandResult {
        val service = R1AccessibilityService.instance
        if (service != null) {
            service.watchForToggle(tile, turnOn)
            service.openQuickSettings()
            return CommandResult(
                success = true,
                message = "Trying to turn $name ${if (turnOn) "on" else "off"} via Quick Settings..."
            )
        }
        return openSettingsScreen(context, panelAction, fallbackAction, name)
    }

    private fun toggleFlashlight(context: Context): CommandResult {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager

        return try {
            val cameraId = cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return CommandResult(success = false, message = "This device doesn't report a flash to toggle.")

            cameraManager.setTorchMode(cameraId, turnOn)
            CommandResult(success = true, message = if (turnOn) "Flashlight on." else "Flashlight off.")
        } catch (e: Exception) {
            // Covers CameraAccessException plus device-specific quirks (e.g.
            // the flash being busy because the camera app is open).
            CommandResult(success = false, message = "Couldn't toggle the flashlight right now.")
        }
    }

    /**
     * Opens [panelAction] (a lightweight quick-toggle panel) when one exists
     * and we're on Android 10+; otherwise falls back to the full settings
     * screen at [fallbackAction].
     */
    private fun openSettingsScreen(
        context: Context,
        panelAction: String?,
        fallbackAction: String,
        name: String
    ): CommandResult {
        val intent = if (panelAction != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(panelAction)
        } else {
            Intent(fallbackAction)
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        return try {
            context.startActivity(intent)
            CommandResult(
                success = true,
                message = "Opening $name settings - tap the switch. Enable the R1 Accessibility " +
                    "Service (Settings → Accessibility → R1) for hands-free toggling next time."
            )
        } catch (e: Exception) {
            CommandResult(success = false, message = "Couldn't open $name settings.")
        }
    }
}
