package com.venturadria.setlist.data

import com.venturadria.setlist.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * El repo privado de datos, a través de la API de GitHub con la clave de este móvil.
 * La clave solo tiene permiso sobre ese repo (contenido); nunca sale de aquí ni se escribe en el registro.
 */
class GitHubStore(private val token: String, private val repo: String = BuildConfig.DATA_REPO) : RemoteStore {
    class AuthError(msg: String) : Exception(msg)

    private val api = "https://api.github.com/repos/$repo"

    private fun call(method: String, url: String, body: JSONObject? = null): Pair<Int, String> {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 8000
            readTimeout = 15000
            useCaches = false
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "setlist-android")
            if (body != null) { doOutput = true; setRequestProperty("Content-Type", "application/json; charset=utf-8") }
        }
        try {
            if (body != null) c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
            return code to text
        } finally { c.disconnect() }
    }

    private fun check(code: Int, what: String) {
        when (code) {
            401 -> throw AuthError("La clave no es válida o ha caducado")
            403 -> throw AuthError("La clave no tiene permiso de escritura en ${repo.substringAfter('/')}")
            in 200..299 -> Unit
            else -> throw RuntimeException("$what: HTTP $code")
        }
    }

    override fun list(dir: String): List<RemoteStore.Entry> {
        val (code, text) = call("GET", "$api/contents/$dir?ref=main&t=${System.currentTimeMillis()}")
        if (code == 404) {
            if (dir.isEmpty()) throw AuthError("No se encuentra el repositorio ${repo.substringAfter('/')} (¿la clave da acceso a él?)")
            return emptyList()
        }
        check(code, "listar $dir")
        val arr = JSONArray(text)
        return (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { it.optString("type") == "file" }
            .map { RemoteStore.Entry(it.getString("name"), it.getString("sha")) }
    }

    override fun read(sha: String): String {
        val (code, text) = call("GET", "$api/git/blobs/$sha")
        check(code, "leer")
        val b64 = JSONObject(text).getString("content").replace("\n", "")
        return String(android.util.Base64.decode(b64, android.util.Base64.DEFAULT), Charsets.UTF_8)
    }

    override fun write(path: String, text: String, sha: String?, message: String): String {
        val body = JSONObject()
            .put("message", message)
            .put("branch", "main")
            .put("content", android.util.Base64.encodeToString(text.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP))
        if (sha != null) body.put("sha", sha)
        val (code, resp) = call("PUT", "$api/contents/$path", body)
        // 409 = sha viejo; 422 = el fichero ya existe (otro móvil lo ha creado antes)
        if (code == 409 || code == 422) throw RemoteStore.Conflict("$path ha cambiado en GitHub")
        check(code, "subir $path")
        return JSONObject(resp).getJSONObject("content").getString("sha")
    }

    /** Comprueba la clave al pegarla: que se pueda leer el repo. */
    fun verify() { list("") }
}
