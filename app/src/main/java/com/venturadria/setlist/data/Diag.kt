package com.venturadria.setlist.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.venturadria.setlist.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Registro de diagnóstico local (sin servicios externos):
 *  - guarda eventos importantes y cierres inesperados en filesDir/diag.log
 *  - "Enviar informe" abre un issue de GitHub ya rellenado en el navegador; el usuario solo pulsa enviar.
 */
object Diag {
    private lateinit var file: File
    private lateinit var crashFlag: File
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
    private const val MAX_BYTES = 256 * 1024

    private lateinit var incFile: File

    /** Algo ha ido mal: queda en el registro y cuenta como incidencia pendiente de enviar. */
    fun incident(msg: String) {
        log("⚠ $msg")
        runCatching { incFile.writeText((countFile() + 1).toString()) }
    }

    private fun countFile(): Int = runCatching { incFile.readText().trim().toInt() }.getOrDefault(0)

    fun pendingIncidents(): Int = countFile() +
        (if (hasPendingCrash()) 1 else 0)

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "diag.log")
        crashFlag = File(ctx.filesDir, "crash.pending")
        incFile = File(ctx.filesDir, "incidents.count")
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { th, e ->
            runCatching {
                log("CRASH en hilo ${th.name}:\n${stack(e)}")
                crashFlag.writeText(System.currentTimeMillis().toString())
            }
            prev?.uncaughtException(th, e)
        }
        log("— inicio app v${BuildConfig.VERSION_NAME} · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
    }

    fun stack(e: Throwable): String = StringWriter().also { e.printStackTrace(PrintWriter(it)) }.toString()

    @Synchronized
    fun log(msg: String) {
        if (!::file.isInitialized) return
        runCatching {
            if (file.length() > MAX_BYTES) {
                val keep = file.readText().takeLast(MAX_BYTES / 2)
                file.writeText(keep)
            }
            file.appendText("${fmt.format(Date())}  $msg\n")
        }
        android.util.Log.i("Setlist", msg)
    }

    fun read(): String = runCatching { file.readText() }.getOrDefault("")

    fun hasPendingCrash(): Boolean = ::crashFlag.isInitialized && crashFlag.exists()
    fun clearPendingCrash() { runCatching { crashFlag.delete(); incFile.delete() } }

    /** Abre un issue de GitHub con el final del registro (la URL tiene límite de tamaño). */
    fun sendReport(ctx: Context, reason: String) {
        val tail = read().takeLast(5500)
        val body = buildString {
            append("**Motivo:** ").append(reason).append("\n\n")
            append("Versión ${BuildConfig.VERSION_NAME} · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}\n\n")
            append("Qué estaba haciendo (opcional): \n\n")
            append("```\n").append(tail).append("\n```\n")
        }
        val url = "https://github.com/${BuildConfig.GITHUB_REPO}/issues/new?labels=informe&title=" +
            Uri.encode("Informe: $reason") + "&body=" + Uri.encode(body)
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        clearPendingCrash()
    }
}
