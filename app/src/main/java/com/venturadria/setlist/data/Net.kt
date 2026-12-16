package com.venturadria.setlist.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.core.content.FileProvider
import com.venturadria.setlist.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Lo único que usa internet: sincronizar setlists y buscar actualizaciones en GitHub. */
object Net {
    private const val API = "https://api.github.com/repos/${BuildConfig.GITHUB_REPO}"

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 8000
        readTimeout = 15000
        setRequestProperty("Accept", "application/vnd.github+json")
        setRequestProperty("User-Agent", "setlist-android")
    }

    private fun get(url: String): String {
        val c = open(url)
        try {
            val code = c.responseCode
            if (code !in 200..299) throw RuntimeException("HTTP $code")
            return c.inputStream.bufferedReader().readText()
        } finally { c.disconnect() }
    }

    suspend fun fetchSetlists(knownShas: Set<String>): List<Repository.RemoteFile> = withContext(Dispatchers.IO) {
        val arr = JSONArray(get("$API/contents/setlists?ref=main&t=${System.currentTimeMillis()}"))
        (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { it.optString("type") == "file" && it.optString("name").endsWith(".json") }
            .map { o ->
                if (o.getString("sha") in knownShas) return@map Repository.RemoteFile(o.getString("name"), o.getString("sha"), "")
                // el contenido se pide por sha (inmutable) → nunca llega una copia cacheada vieja
                val blob = JSONObject(get("$API/git/blobs/${o.getString("sha")}"))
                val bytes = android.util.Base64.decode(blob.getString("content").replace("\n", ""), android.util.Base64.DEFAULT)
                Repository.RemoteFile(o.getString("name"), o.getString("sha"), String(bytes, Charsets.UTF_8))
            }
    }

    data class Release(val version: String, val apkUrl: String, val notes: String)

    suspend fun latestRelease(): Release? = withContext(Dispatchers.IO) {
        val o = JSONObject(get("$API/releases/latest"))
        val assets = o.optJSONArray("assets") ?: return@withContext null
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
            .firstOrNull { it.optString("name").endsWith(".apk") } ?: return@withContext null
        Release(o.optString("tag_name").removePrefix("v"), apk.getString("browser_download_url"), o.optString("body"))
    }

    fun isNewer(remote: String, local: String = BuildConfig.VERSION_NAME): Boolean {
        val r = remote.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val l = local.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }; val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    suspend fun downloadApk(ctx: Context, url: String, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val out = File(dir, "setlist.apk")
        var u = url
        var c: HttpURLConnection
        // seguir redirecciones (GitHub → CDN)
        while (true) {
            c = open(u).apply { instanceFollowRedirects = false; setRequestProperty("Accept", "application/octet-stream") }
            val code = c.responseCode
            if (code in 300..399) { u = c.getHeaderField("Location"); c.disconnect(); continue }
            if (code !in 200..299) throw RuntimeException("HTTP $code")
            break
        }
        val total = c.contentLengthLong
        c.inputStream.use { input ->
            out.outputStream().use { o ->
                val b = ByteArray(64 * 1024)
                var done = 0L
                while (true) {
                    val n = input.read(b); if (n < 0) break
                    o.write(b, 0, n); done += n
                    if (total > 0) progress(done.toFloat() / total)
                }
            }
        }
        c.disconnect()
        out
    }

    /** Lanza el instalador del sistema (si falta el permiso, abre la pantalla para darlo). */
    fun install(ctx: Context, apk: File): Boolean {
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(
                Intent(AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return true
    }
}
