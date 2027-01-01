package com.dastyar

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.*
import android.media.*
import android.net.Uri
import android.os.*
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telecom.TelecomManager
import android.view.*
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.*
import java.io.File
import kotlin.math.sin

class Contact(val name: String, val number: String)

class LarkService : Service(), RecognitionListener {
    private var speech: SpeechService? = null
    private var waves: Waves? = null
    private val handler = Handler(Looper.getMainLooper())
    private val sleep = Runnable { hide() }
    private var choices = listOf<Contact>()
    private var target: Contact? = null
    private var alive = true

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("lark", "Lark", NotificationManager.IMPORTANCE_LOW))
        val note = Notification.Builder(this, "lark")
            .setContentTitle("لارک گوش می‌دهد")
            .setSmallIcon(R.drawable.ic_mic)
            .build()
        if (Build.VERSION.SDK_INT >= 30) startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(1, note)
        if (speech == null) StorageService.unpack(this, "model-fa", "model",
            { m: Model ->
                if (alive && speech == null) {
                    speech = SpeechService(Recognizer(m, 16000f), 16000f)
                    speech?.startListening(this)
                }
            },
            { stopSelf() })
        return START_NOT_STICKY
    }

    private fun show(message: String) {
        if (waves == null) {
            val params = WindowManager.LayoutParams(
                -1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT)
            params.alpha = 0.8f
            if (Build.VERSION.SDK_INT >= 28) params.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            waves = Waves()
            getSystemService(WindowManager::class.java).addView(waves, params)
        }
        waves?.message = message
        handler.removeCallbacks(sleep)
        handler.postDelayed(sleep, 12000)
    }

    private fun hide() {
        handler.removeCallbacks(sleep)
        waves?.let { getSystemService(WindowManager::class.java).removeView(it) }
        waves = null
        choices = emptyList()
        target = null
    }

    private fun answer() {
        speech?.setPause(true)
        val done = { speech?.reset(); speech?.setPause(false) }
        val file = File(filesDir, "yes.m4a")
        if (file.exists()) {
            MediaPlayer().apply {
                setDataSource(file.path)
                setOnCompletionListener { it.release(); done() }
                prepare()
                start()
            }
        } else {
            ToneGenerator(AudioManager.STREAM_MUSIC, 80).startTone(ToneGenerator.TONE_PROP_BEEP, 200)
            handler.postDelayed({ done() }, 300)
        }
    }

    private fun clean(s: String) =
        s.replace('ي', 'ی').replace('ك', 'ک').replace('آ', 'ا').replace("\u200c", " ").trim()

    private fun distance(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val next = IntArray(b.length + 1)
            next[0] = i
            for (j in 1..b.length) next[j] = minOf(
                next[j - 1] + 1, row[j] + 1,
                row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            row = next
        }
        return row[b.length]
    }

    private fun score(said: String, name: String): Double {
        val a = said.replace(" ", "")
        val b = name.replace(" ", "")
        if (b.isEmpty()) return 0.0
        val letters = 1.0 - distance(a, b).toDouble() / maxOf(a.length, b.length)
        val s = said.split(" ")
        val n = name.split(" ")
        val words = if (s.containsAll(n) || n.containsAll(s)) 0.9 else 0.0
        return maxOf(letters, words)
    }

    private fun search(said: String) {
        if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != 0) return
        val all = mutableListOf<Contact>()
        contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)?.use {
            while (it.moveToNext()) all.add(Contact(it.getString(0) ?: "", it.getString(1) ?: ""))
        }
        val ranked = all.map { it to score(said, clean(it.name)) }
            .filter { it.second >= 0.5 }
            .sortedByDescending { it.second }
            .distinctBy { it.first.number.filter(Char::isDigit).takeLast(10) }
        if (ranked.isEmpty()) { show("مخاطب «$said» پیدا نشد"); return }
        val best = ranked.filter { it.second >= ranked[0].second - 0.05 }.take(3).map { it.first }
        if (best.size == 1) confirm(best[0])
        else {
            choices = best
            show(best.mapIndexed { i, c -> "${i + 1}) ${c.name}" }.joinToString("   ") + "\nکدوم؟")
        }
    }

    private fun sims() =
        if (checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) == 0)
            getSystemService(TelecomManager::class.java).callCapablePhoneAccounts
        else emptyList()

    private fun confirm(c: Contact) {
        choices = emptyList()
        target = c
        show(c.name + if (sims().size > 1) "\nسیم‌کارت یک یا دو؟" else "\nزنگ بزنم؟ بله یا نه")
    }

    private fun call(c: Contact, sim: Int) {
        hide()
        if (checkSelfPermission(android.Manifest.permission.CALL_PHONE) != 0) return
        val extras = Bundle()
        sims().getOrNull(sim)?.let { extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, it) }
        getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", c.number, null), extras)
    }

    private fun handle(text: String) {
        if (getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL) return
        var words = clean(text).split(" ")
        val wake = words.indexOfFirst { it in listOf("لارک", "لاک", "لارگ") }
        if (wake >= 0) {
            hide()
            show("بله بفرما")
            words = words.drop(wake + 1)
            if (words.isEmpty()) { answer(); return }
        }
        if (waves == null) return
        if (words.any { it in listOf("لغو", "نه", "ولش") }) { hide(); return }
        val number = when {
            words.any { it in listOf("یک", "یه", "یکی", "اول") } -> 0
            words.any { it in listOf("دو", "دوم") } -> 1
            words.any { it in listOf("سه", "سوم") } -> 2
            else -> -1
        }
        val chosen = target
        if (chosen != null) {
            if (sims().size > 1) { if (number == 0 || number == 1) call(chosen, number) }
            else if (words.any { it in listOf("بله", "اره", "بزن") }) call(chosen, 0)
            return
        }
        if (choices.isNotEmpty()) {
            choices.getOrNull(number)?.let { confirm(it) }
            return
        }
        if (Commands.run(this, words)) { hide(); return }
        if (words.any { it == "زنگ" || it == "تماس" }) {
            val name = words.filter { it !in listOf("زنگ", "بزن", "تماس", "بگیر", "به", "با", "رو", "را") }
            if (name.isNotEmpty()) search(name.joinToString(" "))
        }
    }

    private fun value(json: String?, key: String) = JSONObject(json ?: "{}").optString(key)

    override fun onPartialResult(h: String?) {
        if (value(h, "partial").isNotEmpty()) waves?.level = 1f
    }

    override fun onResult(h: String?) {
        val s = value(h, "text")
        if (s.isNotEmpty()) handle(s)
    }

    override fun onFinalResult(h: String?) {}
    override fun onError(e: Exception?) { stopSelf() }
    override fun onTimeout() {}

    override fun onDestroy() {
        alive = false
        speech?.stop()
        speech?.shutdown()
        hide()
        super.onDestroy()
    }

    inner class Waves : View(this@LarkService) {
        var level = 0f
        var message = ""
        private var phase = 0f
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 6f }
        private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 48f }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            listOf("#2196F3", "#00BCD4", "#3F51B5").forEachIndexed { n, color ->
                line.color = Color.parseColor(color)
                val path = Path()
                var d = 0f
                val total = 2 * (w + h)
                while (d <= total) {
                    val o = 4f + (10f + 30f * level) * (1f + sin(d / (35f + n * 15f) + phase * (n + 1)))
                    val x = when { d < w -> d; d < w + h -> w - o; d < 2 * w + h -> 2 * w + h - d; else -> o }
                    val y = when { d < w -> o; d < w + h -> d - w; d < 2 * w + h -> h - o; else -> total - d }
                    if (d == 0f) path.moveTo(x, y) else path.lineTo(x, y)
                    d += 12f
                }
                canvas.drawPath(path, line)
            }
            val rows = message.split("\n")
            label.color = Color.parseColor("#DD000000")
            canvas.drawRoundRect(60f, h * 0.72f, w - 60f, h * 0.72f + 70f * rows.size + 30f, 30f, 30f, label)
            label.color = Color.WHITE
            rows.forEachIndexed { i, s -> canvas.drawText(s, w / 2, h * 0.72f + 70f * (i + 1), label) }
            phase += 0.12f
            level *= 0.95f
            postInvalidateOnAnimation()
        }
    }
}
