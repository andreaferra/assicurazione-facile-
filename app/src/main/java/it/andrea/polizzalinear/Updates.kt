package it.andrea.polizzalinear

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

data class AppUpdate(val version: String, val apkUrl: String)

/** Cerca una versione più nuova tra le release pubbliche del repo. */
object Updates {
    private const val REPO = "andreaferra/assicurazione-facile-"

    /** Null se l'app è già aggiornata. */
    fun find(currentVersion: String): AppUpdate? {
        val connection = URL("https://api.github.com/repos/$REPO/releases?per_page=20").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 20_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            val code = connection.responseCode
            if (code != 200) throw HttpException(code, "elenco versioni non disponibile")
            return newest(connection.inputStream.bufferedReader().use { it.readText() }, currentVersion)
        } finally {
            connection.disconnect()
        }
    }

    fun newest(releasesJson: String, currentVersion: String): AppUpdate? {
        val releases = JSONArray(releasesJson)
        val found = mutableListOf<AppUpdate>()
        for (i in 0 until releases.length()) {
            val release = releases.getJSONObject(i)
            val assets = release.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val url = assets.getJSONObject(j).optString("browser_download_url")
                if (url.startsWith("https://github.com/$REPO/releases/download/") && url.endsWith(".apk")) {
                    found += AppUpdate(release.optString("tag_name").removePrefix("v"), url)
                }
            }
        }
        return found.filter { compare(it.version, currentVersion) > 0 }.maxWithOrNull { a, b -> compare(a.version, b.version) }
    }

    private fun compare(a: String, b: String): Int {
        val left = a.split('.').map { it.toIntOrNull() ?: 0 }
        val right = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(left.size, right.size)) {
            val difference = left.getOrElse(i) { 0 }.compareTo(right.getOrElse(i) { 0 })
            if (difference != 0) return difference
        }
        return 0
    }
}
