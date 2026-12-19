package com.example.offlinevoice

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*
import android.widget.Toast
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer

/**
 * Stage 1: tiny recogniser restricted to a grammar of [wake word, unknown] -> cheap always-on wake word detection.
 * Stage 2: after the wake word, a full-vocabulary recogniser transcribes one command, then we return to stage 1.
 * Audio lives only in RAM; transcripts are never written anywhere.
 */
class VoiceService : Service() {
    companion object {
        @Volatile var running = false
        private const val RATE = 16000
    }

    private val main = Handler(Looper.getMainLooper())
    private val tone by lazy { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70) }
    private lateinit var executor: CommandExecutor

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() { super.onCreate(); executor = CommandExecutor(applicationContext) }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        val n = notification()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(1, n)
        if (!running) {
            running = true
            Thread { loop() }.apply { name = "voice-loop"; start() }
        }
        return START_STICKY
    }

    override fun onDestroy() { running = false; super.onDestroy() }

    private fun said(json: String) = JSONObject(json).optString("text")

    private fun loop() {
        var model: Model? = null; var wakeRec: Recognizer? = null; var rec: AudioRecord? = null
        var cmd: Recognizer? = null
        try {
            val wake = Prefs.wakeWord(this)
            val m = Model(ModelStore.ensure(this).absolutePath); model = m
            val w = Recognizer(m, RATE.toFloat(), "[\"$wake\", \"[unk]\"]"); wakeRec = w
            val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val r = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 4); rec = r
            check(r.state == AudioRecord.STATE_INITIALIZED) { "Microphone unavailable (permission?)" }
            r.startRecording()

            val buf = ByteArray(4096)
            var deadline = 0L
            while (running) {
                val n = r.read(buf, 0, buf.size)
                if (n <= 0) continue
                val cr = cmd
                if (cr == null) {
                    if (w.acceptWaveForm(buf, n) && said(w.result).contains(wake)) {
                        w.reset(); beep()
                        cmd = Recognizer(m, RATE.toFloat())
                        deadline = SystemClock.elapsedRealtime() + 8000
                    }
                } else {
                    val done = cr.acceptWaveForm(buf, n)
                    if (done || SystemClock.elapsedRealtime() > deadline) {
                        val text = said(if (done) cr.result else cr.finalResult)
                        cr.close(); cmd = null; w.reset()
                        if (text.isNotBlank()) handle(text)
                    }
                }
            }
        } catch (e: Exception) {
            main.post { Toast.makeText(this, "Voice service stopped: ${e.message}", Toast.LENGTH_LONG).show() }
        } finally {
            cmd?.close(); wakeRec?.close()
            rec?.run { try { stop() } catch (_: Exception) {}; release() }
            model?.close()
            running = false
            stopSelf()
        }
    }

    private fun handle(text: String) {
        val cmd = IntentParser.parse(text)
        main.post { Toast.makeText(this, "\"$text\"\n${executor.run(cmd)}", Toast.LENGTH_LONG).show() }
    }

    private fun beep() { tone.startTone(ToneGenerator.TONE_PROP_BEEP, 120) }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("voice", "Voice listening", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "voice")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Listening for \"${Prefs.wakeWord(this)}\"")
            .setContentText("Offline - audio never leaves this phone")
            .setContentIntent(open).setOngoing(true).build()
    }
}
