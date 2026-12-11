package com.ahmad016.tvtube

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

internal object UpdateFeed {
    val base = URL(BuildConfig.UPDATE_BASE_URL)

    fun <T> read(url: URL, block: (HttpURLConnection) -> T): T {
        require(url.protocol == "https" || (BuildConfig.DEBUG && url.protocol == "http" && url.host == base.host))
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8000
            connection.readTimeout = 20000
            connection.useCaches = false
            check(connection.responseCode == 200) { "HTTP ${connection.responseCode} for ${url.path}" }
            return block(connection)
        } finally {
            connection.disconnect()
        }
    }

    fun text(path: String, limit: Int) = read(URL(base, path)) { connection ->
        connection.inputStream.bufferedReader().use { reader ->
            val result = StringBuilder()
            val buffer = CharArray(4096)
            while (true) {
                val count = reader.read(buffer)
                if (count < 0) break
                require(result.length + count <= limit)
                result.append(buffer, 0, count)
            }
            result.toString()
        }
    }
}

internal data class AdScript(val version: Int, val body: String, val source: String)

internal class ScriptStore(private val context: Context) {
    // Publish version and body in one rename so a failed fetch cannot split the pair.
    private val cache = AtomicFile(File(context.filesDir, "adstrip.js"))
    private val header = "// TVTube script version "

    fun current(): AdScript {
        try {
            val raw = cache.openRead().bufferedReader().use { it.readText() }
            val version = raw.substringBefore('\n').removePrefix(header).toInt()
            return AdScript(version, raw, "cache")
        } catch (_: Exception) {
            return AdScript(1, context.assets.open("adstrip.js").bufferedReader().use { it.readText() }, "bundled")
        }
    }

    fun refresh(active: AdScript): AdScript? {
        val version = UpdateFeed.text("adstrip.version", 64).trim().toInt()
        if (version <= active.version) return null
        val body = UpdateFeed.text("adstrip.js", 2_000_000)
        require(body.isNotBlank())
        val out = cache.startWrite()
        try {
            out.write(("$header$version\n" + body).toByteArray())
            cache.finishWrite(out)
        } catch (e: Exception) {
            cache.failWrite(out)
            throw e
        }
        return AdScript(version, body, "cache")
    }
}

internal data class Release(val code: Long, val name: String, val apk: URL, val changes: List<String>) {
    companion object {
        fun parse(raw: String): Release {
            val json = JSONObject(raw)
            val notes = json.getJSONArray("changelog")
            return Release(json.getLong("versionCode"), json.getString("versionName"),
                URL(UpdateFeed.base, json.getString("apkUrl")),
                (0 until minOf(notes.length(), 5)).map { notes.getString(it).take(140) })
        }
    }
}
