package com.dastyar

import android.Manifest.permission.*
import android.app.Activity
import android.app.AlertDialog
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telecom.TelecomManager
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
    private var heard = ""
    private var simNumber: String? = null
    private var dialog: AlertDialog? = null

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
            setOnClickListener {
                if (service == null) listen() else { stop(); handle(heard) }
            }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            addView(text)
            addView(button)
        })
        requestPermissions(arrayOf(RECORD_AUDIO, READ_CONTACTS, CALL_PHONE, READ_PHONE_STATE), 1)
        StorageService.unpack(this, "model-fa", "model",
            { m: Model -> model = m; button.isEnabled = true; text.text = "آماده‌ام" },
            { e -> text.text = "خطا: ${e.message}" })
    }

    private fun listen() {
        try {
            heard = ""
            service = SpeechService(Recognizer(model, 16000f), 16000f)
            service?.startListening(this)
            button.text = "⏹ توقف"
        } catch (e: Exception) {
            text.text = "خطای میکروفون: ${e.message}"
        }
    }

    private fun stop() {
        service?.stop()
        service?.shutdown()
        service = null
        button.text = "🎤 صحبت کن"
    }

    private fun clean(s: String) =
        s.replace('ي', 'ی').replace('ك', 'ک').replace("\u200c", " ").trim()

    private fun handle(command: String) {
        if (command.isBlank()) return
        val number = simNumber
        if (number != null) {
            val words = command.split(" ")
            if (words.any { it in listOf("یک", "یکی", "اول") }) call(number, 0)
            else if (words.any { it in listOf("دو", "دوم") }) call(number, 1)
            return
        }
        val c = clean(command)
        val match = Regex("(?:زنگ بزن|تماس بگیر) به (.+)").find(c)
            ?: Regex("^(?:به )?(.+?) (?:زنگ|تماس)").find(c)
        if (match == null) text.text = "$command\n(این دستور رو هنوز بلد نیستم)"
        else find(match.groupValues[1])
    }

    private fun find(spoken: String) {
        if (checkSelfPermission(READ_CONTACTS) != 0) { text.text = "اجازه‌ی مخاطبین رو بده"; return }
        val all = mutableListOf<Pair<String, String>>()
        contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)?.use {
            while (it.moveToNext()) all.add((it.getString(0) ?: "") to (it.getString(1) ?: ""))
        }
        val base = spoken.removeSuffix(" رو").removeSuffix(" من")
        val names = listOf(base, base.removeSuffix(" ام"), base.removeSuffix("م"), base.removeSuffix("ی"))
            .filter { it.length > 1 }.distinct()
        var found = emptyList<Pair<String, String>>()
        for (n in names) { found = all.filter { clean(it.first) == n }; if (found.isNotEmpty()) break }
        if (found.isEmpty())
            for (n in names) { found = all.filter { n in clean(it.first) }; if (found.isNotEmpty()) break }
        found = found.distinctBy { it.second.filter(Char::isDigit).takeLast(10) }
        when (found.size) {
            0 -> text.text = "مخاطب «$spoken» پیدا نشد"
            1 -> askSim(found[0])
            else -> AlertDialog.Builder(this).setTitle("کدوم؟")
                .setItems(found.map { "${it.first}\n${it.second}" }.toTypedArray()) { _, i -> askSim(found[i]) }
                .show()
        }
    }

    private fun sims() =
        if (checkSelfPermission(READ_PHONE_STATE) == 0)
            getSystemService(TelecomManager::class.java).callCapablePhoneAccounts
        else emptyList()

    private fun askSim(contact: Pair<String, String>) {
        val accounts = sims()
        if (accounts.size < 2) { call(contact.second, 0); return }
        simNumber = contact.second
        text.text = "${contact.first}: با سیم‌کارت یک یا دو؟"
        dialog = AlertDialog.Builder(this).setTitle("${contact.first}: یک یا دو؟")
            .setItems(arrayOf("سیم‌کارت ۱", "سیم‌کارت ۲")) { _, i -> call(contact.second, i) }
            .setOnCancelListener { simNumber = null; stop() }
            .show()
        listen()
    }

    private fun call(number: String, sim: Int) {
        stop()
        simNumber = null
        dialog?.dismiss()
        if (checkSelfPermission(CALL_PHONE) != 0) { text.text = "اجازه‌ی تماس رو بده"; return }
        val extras = Bundle()
        sims().getOrNull(sim)?.let { extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, it) }
        getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", number, null), extras)
    }

    private fun value(json: String?, key: String) = JSONObject(json ?: "{}").optString(key)

    override fun onPartialResult(h: String?) {
        val s = value(h, "partial")
        if (s.isNotEmpty()) { heard = s; text.text = s }
    }

    override fun onResult(h: String?) {
        val s = value(h, "text")
        if (s.isEmpty() || service == null) return
        text.text = s
        if (simNumber == null) stop()
        handle(s)
    }

    override fun onFinalResult(h: String?) {}
    override fun onError(e: Exception?) { text.text = "خطا: ${e?.message}"; stop() }
    override fun onTimeout() = stop()

    override fun onDestroy() {
        stop()
        super.onDestroy()
    }
}
