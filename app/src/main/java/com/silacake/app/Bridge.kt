package com.silacake.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.webkit.JavascriptInterface
import androidx.core.content.FileProvider
import java.io.File

/** Methods the web layer calls through window.SilaNative. */
class Bridge(private val activity: MainActivity) {

    private val dir: File get() = activity.filesDir
    private val dbFile get() = File(dir, "sila-db.json")

    @JavascriptInterface
    fun loadDb(): String = synchronized(this) {
        if (dbFile.exists()) dbFile.readText() else ""
    }

    /** Atomic write: temp file then rename, keeping the previous copy as a fallback. */
    @JavascriptInterface
    fun saveDb(json: String): Boolean = synchronized(this) {
        try {
            val tmp = File(dir, "sila-db.tmp")
            tmp.writeText(json)
            if (dbFile.exists()) dbFile.copyTo(File(dir, "sila-db.prev.json"), overwrite = true)
            tmp.renameTo(dbFile)
        } catch (e: Exception) {
            false
        }
    }

    /** Writes a generated file (invoice, backup, Excel) and opens the share sheet. */
    @JavascriptInterface
    fun saveFile(name: String, base64: String): Boolean {
        return try {
            val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120)
            val out = File(activity.cacheDir, "share").apply { mkdirs() }
            out.listFiles()?.forEach { it.delete() }
            val file = File(out, safe)
            file.writeBytes(Base64.decode(base64, Base64.DEFAULT))
            val uri = FileProvider.getUriForFile(activity, activity.packageName + ".files", file)
            val mime = when (safe.substringAfterLast('.', "").lowercase()) {
                "pdf" -> "application/pdf"
                "png" -> "image/png"
                "json" -> "application/json"
                "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                else -> "application/octet-stream"
            }
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.runOnUiThread {
                activity.startActivity(Intent.createChooser(send, safe))
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Shares a PNG straight to one app (Instagram / WhatsApp), falling back to the share sheet. */
    @JavascriptInterface
    fun shareImage(name: String, base64: String, pkg: String, text: String, jid: String): Boolean {
        return try {
            val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120)
            val out = File(activity.cacheDir, "share").apply { mkdirs() }
            out.listFiles()?.forEach { it.delete() }
            val file = File(out, safe)
            file.writeBytes(Base64.decode(base64, Base64.DEFAULT))
            val uri = FileProvider.getUriForFile(activity, activity.packageName + ".files", file)
            fun build(target: String?): Intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                if (text.isNotBlank()) putExtra(Intent.EXTRA_TEXT, text)
                if (target != null) setPackage(target)
                if (target == "com.whatsapp" && jid.isNotBlank()) putExtra("jid", jid)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.runOnUiThread {
                try {
                    if (pkg.isBlank()) throw IllegalStateException()
                    activity.startActivity(build(pkg))
                } catch (_: Exception) {
                    activity.startActivity(Intent.createChooser(build(null), safe))
                }
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun openUrl(url: String) {
        val uri = Uri.parse(url)
        activity.runOnUiThread { activity.openExternal(uri) }
    }

    @JavascriptInterface
    fun copy(text: String) {
        val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Sila Cake", text))
    }

    @JavascriptInterface
    fun scheduleReminders(json: String) {
        Reminders.saveAndSchedule(activity, json)
    }

    @JavascriptInterface
    fun setTheme(dark: Boolean) = activity.setDarkBars(dark)

    @JavascriptInterface
    fun canBiometric(): Boolean = try { activity.canBiometric() } catch (e: Exception) { false }

    @JavascriptInterface
    fun biometric() = activity.showBiometric()

    @JavascriptInterface
    fun printHtml(html: String, title: String) {
        if (html.length > 8_000_000) return
        val safe = title.replace(Regex("[^\\p{L}\\p{N} ._-]"), "_").take(80).ifBlank { "Sila-Cake" }
        activity.printHtml(html, safe)
    }

    @JavascriptInterface
    fun testNotification() {
        Reminders.scheduleOne(
            activity, 999999, System.currentTimeMillis() + 10_000,
            "سيلا كيك", "الإشعارات تعمل ✓"
        )
    }
}
