package com.dastyar

import android.accessibilityservice.AccessibilityService
import android.content.*
import android.net.Uri
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

object Commands {
    // اسم فارسی به اسم انگلیسی برنامه؛ بازی و فیلترشکن خودت رو اینجا اضافه کن
    private val names = mapOf(
        "یوتیوب" to "youtube", "گوگل" to "google", "تلگرام" to "telegram",
        "اینستاگرام" to "instagram", "واتساپ" to "whatsapp", "سایفون" to "psiphon"
    )
    private val filler = listOf("وارد", "شو", "باز", "کن", "اجرا", "برو", "به", "تو", "توی",
        "داخل", "در", "برنامه", "بازی", "فیلتر", "شکن", "فیلترشکن", "روشن", "و", "رو", "را",
        "یوتیوب", "گوگل")

    fun run(context: Context, words: List<String>): Boolean {
        if ("زنگ" in words || "تماس" in words) return false
        val search = words.indexOfLast { it == "سرچ" || it == "جستجو" }
        if (search >= 0) {
            var q = words.drop(search + 1).dropWhile { it == "کن" }
            if (q.isEmpty()) q = words.take(search).dropWhile { it in filler }.dropLastWhile { it in filler }
            if (q.isEmpty()) return false
            val base = if ("یوتیوب" in words) "https://www.youtube.com/results?search_query="
                else "https://www.google.com/search?q="
            open(context, Intent(Intent.ACTION_VIEW, Uri.parse(base + Uri.encode(q.joinToString(" ")))))
            return true
        }
        if (words.none { it in listOf("وارد", "باز", "اجرا", "روشن") }) return false
        var name = words.filter { it !in filler || it in names }.joinToString("")
        if (name.isEmpty()) return false
        name = names[name] ?: name
        val pm = context.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(main, 0).map {
            it.loadLabel(pm).toString().lowercase().replace(" ", "") to it.activityInfo.packageName
        }
        val app = apps.firstOrNull { it.first == name } ?: apps.firstOrNull { name in it.first }
        if (app == null) {
            Toast.makeText(context, "برنامه‌ی «$name» پیدا نشد", Toast.LENGTH_LONG).show()
            return true
        }
        if ("روشن" in words) {
            TapService.target = app.second
            TapService.until = SystemClock.uptimeMillis() + 15000
        }
        pm.getLaunchIntentForPackage(app.second)?.let { open(context, it) }
        return true
    }

    private fun open(context: Context, intent: Intent) {
        try { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (e: Exception) { Toast.makeText(context, "باز نشد", Toast.LENGTH_LONG).show() }
    }
}

class TapService : AccessibilityService() {
    companion object {
        var target = ""
        var until = 0L
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (SystemClock.uptimeMillis() > until) return
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() == target) tap(root)
    }

    private fun tap(node: AccessibilityNodeInfo): Boolean {
        val label = (node.text ?: node.contentDescription)?.toString()?.trim()?.lowercase()
        if (label in listOf("connect", "start", "اتصال", "وصل شدن", "شروع")) {
            var n: AccessibilityNodeInfo? = node
            while (n != null && !n.isClickable) n = n.parent
            if (n?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) { until = 0; return true }
        }
        for (i in 0 until node.childCount) node.getChild(i)?.let { if (tap(it)) return true }
        return false
    }

    override fun onInterrupt() {}
}
