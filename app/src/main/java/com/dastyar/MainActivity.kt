package com.dastyar

import android.Manifest.permission.*
import android.app.Activity
import android.content.Intent
import android.media.MediaRecorder
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.*
import java.io.File

class MainActivity : Activity() {
    private var recorder: MediaRecorder? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }
        fun button(title: String, action: (Button) -> Unit) = Button(this).also { b ->
            b.text = title
            b.textSize = 20f
            b.setOnClickListener { action(b) }
            box.addView(b)
        }
        button("▶ روشن کردن لارک") { start() }
        button("⏹ خاموش کردن") { stopService(Intent(this, LarkService::class.java)) }
        button("🎙 ضبط «بله بفرما»") { record(it) }
        setContentView(box)
        requestPermissions(arrayOf(RECORD_AUDIO, READ_CONTACTS, CALL_PHONE, READ_PHONE_STATE, POST_NOTIFICATIONS), 1)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun start() {
        if (checkSelfPermission(RECORD_AUDIO) != 0) { toast("اجازه‌ی میکروفون رو بده"); return }
        if (!Settings.canDrawOverlays(this)) {
            toast("اجازه‌ی نمایش روی برنامه‌ها رو برای Dastyar روشن کن")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        startForegroundService(Intent(this, LarkService::class.java))
        toast("لارک روشن شد")
    }

    private fun record(b: Button) {
        if (checkSelfPermission(RECORD_AUDIO) != 0) return
        val r = recorder
        if (r != null) {
            try { r.stop() } catch (e: Exception) { File(filesDir, "yes.m4a").delete() }
            r.release()
            recorder = null
            b.text = "🎙 ضبط «بله بفرما»"
            toast("ضبط شد؛ لارک رو دوباره روشن کن")
            return
        }
        stopService(Intent(this, LarkService::class.java))
        recorder = MediaRecorder().apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setOutputFile(File(filesDir, "yes.m4a").path)
            prepare()
            start()
        }
        b.text = "⏹ پایان ضبط"
    }
}
