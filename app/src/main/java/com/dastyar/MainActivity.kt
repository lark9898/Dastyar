package com.dastyar

import android.Manifest
import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.*

class MainActivity : Activity(), RecognitionListener {
    private var model: Model? = null
    private var service: SpeechService? = null
    private lateinit var text: TextView
    private lateinit var button: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        text = TextView(this).apply {
            text = "در حال آماده‌سازی..."
            textSize = 24f
            gravity = Gravity.CENTER
        }
        button = Button(this).apply {
            text = "🎤 صحبت کن"
            textSize = 22f
            isEnabled = false
            setOnClickListener { toggle() }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            addView(text)
            addView(button)
        })
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        StorageService.unpack(this, "model-fa", "model",
            { m: Model -> model = m; button.isEnabled = true; text.text = "آماده‌ام" },
            { e -> text.text = "خطا: ${e.message}" })
    }

    private fun toggle() {
        if (service != null) { stop(); return }
        try {
            service = SpeechService(Recognizer(model, 16000f), 16000f)
            service?.startListening(this)
            text.text = "گوش می‌دم..."
            button.text = "⏹ توقف"
        } catch (e: Exception) {
            text.text = "اجازه‌ی میکروفون رو بررسی کن: ${e.message}"
        }
    }

    private fun stop() {
        service?.stop()
        service?.shutdown()
        service = null
        button.text = "🎤 صحبت کن"
    }

    private fun show(json: String?, key: String) {
        val s = JSONObject(json ?: "{}").optString(key)
        if (s.isNotEmpty()) text.text = s
    }

    override fun onPartialResult(h: String?) = show(h, "partial")
    override fun onResult(h: String?) = show(h, "text")
    override fun onFinalResult(h: String?) = show(h, "text")
    override fun onError(e: Exception?) { text.text = "خطا: ${e?.message}"; stop() }
    override fun onTimeout() = stop()

    override fun onDestroy() {
        stop()
        super.onDestroy()
    }
}
