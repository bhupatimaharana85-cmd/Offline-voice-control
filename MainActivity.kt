package com.example.offlinevoice

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.*

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var wakeInput: EditText

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val d = resources.displayMetrics.density
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * d).toInt(), (24 * d).toInt(), (16 * d).toInt(), (16 * d).toInt())
        }
        fun label(s: String, size: Float = 14f) = TextView(this).apply {
            text = s; textSize = size; setPadding(0, (8 * d).toInt(), 0, (8 * d).toInt())
        }.also { col.addView(it) }
        fun button(s: String, onClick: () -> Unit) = Button(this).apply {
            text = s; isAllCaps = false; setOnClickListener { onClick() }
        }.also { col.addView(it) }

        label("Offline Voice Control", 24f)
        label("No internet permission. Speech is recognised on-device; audio and transcripts are never stored.")
        button("1. Grant microphone / calls / contacts") { requestPermissions(perms(), 1) }
        button("2. Enable Accessibility service") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        button("3. Allow modifying system settings (brightness)") {
            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
        }
        button("4. Allow display over other apps (reliable app launching)") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        label("Wake word (ordinary English words; 2-3 words works best)")
        wakeInput = EditText(this).apply { setText(Prefs.wakeWord(this@MainActivity)); setSingleLine() }
        col.addView(wakeInput)
        button("Save wake word") {
            Prefs.setWakeWord(this, wakeInput.text.toString())
            if (VoiceService.running) { stopService(Intent(this, VoiceService::class.java)); startListening() }
            refresh()
        }
        button("Start listening") { startListening(); refresh() }
        button("Stop listening") { stopService(Intent(this, VoiceService::class.java)); refresh() }
        status = label("")
        setContentView(ScrollView(this).apply { addView(col) })
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun perms() = buildList {
        add(Manifest.permission.RECORD_AUDIO); add(Manifest.permission.CALL_PHONE); add(Manifest.permission.READ_CONTACTS)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    private fun startListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(perms(), 1); return
        }
        startForegroundService(Intent(this, VoiceService::class.java))
    }

    private fun refresh() {
        fun ok(b: Boolean) = if (b) "\u2713" else "\u2717"
        status.postDelayed({
            status.text = "Microphone ${ok(checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)}\n" +
                "Accessibility ${ok(PhoneAccessibilityService.instance != null)}\n" +
                "System settings ${ok(Settings.System.canWrite(this))}\n" +
                "Overlay ${ok(Settings.canDrawOverlays(this))}\n" +
                "Listening ${ok(VoiceService.running)}\n" +
                "Wake word: \"${Prefs.wakeWord(this)}\""
        }, 300)
    }
}
