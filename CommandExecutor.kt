package com.example.offlinevoice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.Settings
import java.text.DateFormat
import java.util.Date

class CommandExecutor(private val app: Context) {

    private val settingsActions = mapOf(
        "wifi" to Settings.ACTION_WIFI_SETTINGS, "bluetooth" to Settings.ACTION_BLUETOOTH_SETTINGS,
        "airplane" to Settings.ACTION_AIRPLANE_MODE_SETTINGS, "mobile data" to Settings.ACTION_DATA_ROAMING_SETTINGS,
        "location" to Settings.ACTION_LOCATION_SOURCE_SETTINGS, "hotspot" to Settings.ACTION_WIRELESS_SETTINGS,
        "nfc" to Settings.ACTION_NFC_SETTINGS, "dnd" to Settings.ACTION_SOUND_SETTINGS,
        "battery" to Settings.ACTION_BATTERY_SAVER_SETTINGS, "display" to Settings.ACTION_DISPLAY_SETTINGS,
        "sound" to Settings.ACTION_SOUND_SETTINGS, "storage" to Settings.ACTION_INTERNAL_STORAGE_SETTINGS,
        "settings" to Settings.ACTION_SETTINGS
    )
    private val switchable = setOf("wifi", "bluetooth", "airplane", "nfc", "location", "battery")

    fun run(c: Cmd): String = try {
        when (c) {
            is Cmd.OpenApp -> openApp(c.name, 0.6) ?: "No app called \"${c.name}\""
            is Cmd.Call -> call(c.target)
            is Cmd.Torch -> torch(c.on)
            is Cmd.Volume -> volume(c)
            is Cmd.Brightness -> brightness(c)
            is Cmd.Panel -> panel(c)
            is Cmd.Nav -> a11y { if (it.global(c.action)) "OK: ${c.action}" else "Could not do ${c.action}" }
            is Cmd.Tap -> a11y { if (it.clickByText(c.label)) "Tapped ${c.label}" else "No \"${c.label}\" on screen" }
            is Cmd.Scroll -> a11y { if (it.scroll(c.forward)) "Scrolled" else "Nothing to scroll" }
            is Cmd.Timer -> { start(Intent(AlarmClock.ACTION_SET_TIMER)
                .putExtra(AlarmClock.EXTRA_LENGTH, c.seconds).putExtra(AlarmClock.EXTRA_SKIP_UI, true))
                "Timer set for ${c.seconds / 60} min ${c.seconds % 60} s" }
            is Cmd.Alarm -> { start(Intent(AlarmClock.ACTION_SET_ALARM)
                .putExtra(AlarmClock.EXTRA_HOUR, c.hour).putExtra(AlarmClock.EXTRA_MINUTES, c.minute)
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true))
                "Alarm set for %02d:%02d".format(c.hour, c.minute) }
            is Cmd.Info -> info(c.what)
            is Cmd.Unknown -> openApp(c.text, 0.8) ?: "Didn't understand: \"${c.text}\""
        }
    } catch (e: SecurityException) { "Permission needed: ${e.message}" }
      catch (e: Exception) { "Failed: ${e.message}" }

    // Launch from the accessibility service context when possible (best chance to pass Android's background-launch rules).
    private fun start(i: Intent) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        (PhoneAccessibilityService.instance ?: app).startActivity(i)
    }

    private fun a11y(block: (PhoneAccessibilityService) -> String): String =
        PhoneAccessibilityService.instance?.let(block) ?: "Enable the Accessibility service first"

    private fun openApp(name: String, min: Double): String? {
        val pm = app.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val best = pm.queryIntentActivities(main, 0).map {
            val label = it.loadLabel(pm).toString()
            Triple(Fuzzy.score(name, label), label, it.activityInfo.packageName)
        }.maxByOrNull { it.first } ?: return null
        if (best.first < min) return null
        start(pm.getLaunchIntentForPackage(best.third) ?: return null)
        return "Opening ${best.second}"
    }

    private fun call(target: String): String {
        val number = Numbers.spokenDigits(target) ?: findContact(target) ?: return "No contact matching \"$target\""
        val uri = Uri.parse("tel:" + Uri.encode(number))
        val granted = app.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        start(Intent(if (granted) Intent.ACTION_CALL else Intent.ACTION_DIAL, uri))
        return "Calling $target"
    }

    private fun findContact(name: String): String? {
        if (app.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        var best: Pair<Double, String>? = null
        app.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val s = Fuzzy.score(name, c.getString(0) ?: "")
                if (s > (best?.first ?: 0.7)) best = s to (c.getString(1) ?: continue)
            }
        }
        return best?.second
    }

    private fun torch(on: Boolean): String {
        val cm = app.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return "No flashlight on this device"
        cm.setTorchMode(id, on)
        return "Flashlight ${if (on) "on" else "off"}"
    }

    private fun volume(c: Cmd.Volume): String {
        val am = app.getSystemService(AudioManager::class.java)
        val s = AudioManager.STREAM_MUSIC
        val max = am.getStreamMaxVolume(s)
        when (c.mode) {
            "up" -> am.adjustStreamVolume(s, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            "down" -> am.adjustStreamVolume(s, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            "mute" -> am.adjustStreamVolume(s, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
            else -> am.setStreamVolume(s, ((c.level ?: 50) * max / 100).coerceIn(0, max), AudioManager.FLAG_SHOW_UI)
        }
        return "Volume ${c.mode}"
    }

    private fun brightness(c: Cmd.Brightness): String {
        if (!Settings.System.canWrite(app)) {
            start(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${app.packageName}")))
            return "Allow \"Modify system settings\" for this app first"
        }
        val cr = app.contentResolver
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        val cur = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
        val v = when (c.mode) { "up" -> cur + 40; "down" -> cur - 40; else -> (c.level ?: 50) * 255 / 100 }.coerceIn(5, 255)
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, v)
        return "Brightness ${v * 100 / 255}%"
    }

    // Android 10+ forbids apps from flipping Wi-Fi/Bluetooth/airplane directly, so: open the screen, then press its switch.
    private fun panel(c: Cmd.Panel): String {
        val action = settingsActions[c.which] ?: return "Unknown setting"
        start(Intent(action))
        val want = c.on
        if (want != null && c.which in switchable) {
            Handler(Looper.getMainLooper()).postDelayed({ PhoneAccessibilityService.instance?.toggleFirstSwitch(want) }, 1000)
            return "${c.which} -> ${if (want) "on" else "off"}"
        }
        return "Opened ${c.which} settings"
    }

    private fun info(what: String): String = when (what) {
        "time" -> "It's " + android.text.format.DateFormat.getTimeFormat(app).format(Date())
        "date" -> DateFormat.getDateInstance(DateFormat.FULL).format(Date())
        else -> "Battery " + app.getSystemService(BatteryManager::class.java)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) + "%"
    }
}
