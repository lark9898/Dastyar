package com.dastyar

import android.Manifest.permission.*
import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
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
    private lateinit var root: LinearLayout
    private var active = false
    private var resumed = false
    private var simNumber: String? = null
    private var dialog: AlertDialog? = null
    private val timer = Handler(Looper.getMainLooper())
    private val sleep = Runnable { deactivate() }
    private val wake = listOf("لارک", "لارک‌", "لاک")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        text = TextView(this).apply {
            text = "در حال آماده‌سازی..."
            textSize = 22f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 40)
        }
        val size = (72 * resources.displayMetrics.density).toInt()
        val mic = ImageView(this).apply {
            setImageResource(R.drawable.ic_mic)
            setOnClickListener { if (service != null) activate() }
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            addView(text)
            addView(mic, LinearLayout.LayoutParams(size, size))
        }
        setContentView(root)
        requestPermissions(arrayOf(RECORD_AUDIO, READ_CONTACTS, CALL_PHONE, READ_PHONE_STATE), 1)
        StorageService.unpack(this, "model-fa", "model",
            { m: Model -> model = m; listen() },
            { e -> text.text = "خطا: ${e.message}" })
    }

    override fun onResume() { super.onResume(); resumed = true; listen() }

    override fun onPause() {
        resumed = false
        dialog?.dismiss()
        simNumber = null
        deactivate()
        stop()
        super.onPause()
    }

    private fun listen() {
        if (!resumed || model == null || service != null || checkSelfPermission(RECORD_AUDIO) != 0) return
        try {
            service = SpeechService(Recognizer(model, 16000f), 16000f)
            service?.startListening(this)
            text.text = "بگو «لارک»"
        } catch (e: Exception) {
            text.text = "خطای میکروفون: ${e.message}"
        }
    }

    private fun stop() {
        service?.stop()
        service?.shutdown()
        service = null
    }

    private fun activate() {
        active = true
        root.foreground = GradientDrawable().apply {
            setStroke(24, Color.parseColor("#2196F3"))
            cornerRadius = 48f
        }
        text.text = "بفرمایید..."
        timer.removeCallbacks(sleep)
        timer.postDelayed(sleep, 10000)
    }

    private fun deactivate() {
        active = false
        timer.removeCallbacks(sleep)
        root.foreground = null
    }

    private fun clean(s: String) =
        s.replace('ي', 'ی').replace('ك', 'ک').replace("\u200c", " ").trim()

    private fun handle(said: String) {
        val number = simNumber
        if (number != null) {
            val words = said.split(" ")
            if (words.any { it in listOf("یک", "یکی", "اول") }) call(number, 0)
            else if (words.any { it in listOf("دو", "دوم") }) call(number, 1)
            return
        }
        var words = said.split(" ")
        val i = words.indexOfFirst { it in wake }
        if (i >= 0) {
            activate()
            words = words.drop(i + 1)
        }
        if (!active) { text.text = "شنیدم: $said\nبگو «لارک»"; return }
        if (words.isEmpty()) return
        val c = clean(words.joinToString(" "))
        val match = Regex("(?:زنگ بزن|تماس بگیر) به (.+)").find(c)
            ?: Regex("^(?:به )?(.+?) (?:زنگ|تماس)").find(c)
        deactivate()
        if (match == null) text.text = "$c\n(این دستور رو هنوز بلد نیستم)"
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
            else -> dialog = AlertDialog.Builder(this).setTitle("کدوم؟")
                .setItems(found.map { "${it.first}\n${it.second}" }.toTypedArray()) { _, i -> askSim(found[i]) }
                .show()
        }
    }

    private fun sims() =
        if (checkSelfPermission(READ_PHONE_STATE) == 0)
            getSystemService(TelecomManager::class.java).callCapablePhoneAccounts
        else emptyList()

    private fun askSim(contact: Pair<String, String>) {
        if (sims().size < 2) { call(contact.second, 0); return }
        simNumber = contact.second
        text.text = "${contact.first}: با سیم‌کارت یک یا دو؟"
        dialog = AlertDialog.Builder(this).setTitle("${contact.first}: یک یا دو؟")
            .setItems(arrayOf("سیم‌کارت ۱", "سیم‌کارت ۲")) { _, i -> call(contact.second, i) }
            .setOnCancelListener { simNumber = null }
            .show()
    }

    private fun call(number: String, sim: Int) {
        simNumber = null
        dialog?.dismiss()
        if (checkSelfPermission(CALL_PHONE) != 0) { text.text = "اجازه‌ی تماس رو بده"; return }
        stop()
        val extras = Bundle()
        sims().getOrNull(sim)?.let { extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, it) }
        getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", number, null), extras)
    }

    private fun value(json: String?, key: String) = JSONObject(json ?: "{}").optString(key)

    override fun onPartialResult(h: String?) {
        val s = value(h, "partial")
        if (s.isNotEmpty() && (active || simNumber != null)) text.text = s
    }

    override fun onResult(h: String?) {
        val s = value(h, "text")
        if (s.isNotEmpty() && service != null) handle(s)
    }

    override fun onFinalResult(h: String?) {}
    override fun onError(e: Exception?) { text.text = "خطا: ${e?.message}"; stop() }
    override fun onTimeout() {}
}
