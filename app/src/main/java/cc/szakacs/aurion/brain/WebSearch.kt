package cc.szakacs.aurion.brain

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Websuche ohne API-Schlüssel: DuckDuckGo (HTML-Version), Rückfall auf Wikipedia.
 * Liest zusätzlich die besten Treffer, damit das lokale Modell eine fundierte Antwort mit Quellen geben kann.
 */
object WebSearch {

    data class Hit(val title: String, val url: String, val snippet: String, var page: String? = null) {
        val host: String get() = runCatching { URL(url).host.removePrefix("www.") }.getOrDefault(url)
    }

    private const val UA =
        "Mozilla/5.0 (Linux; Android 15; Pixel 8a) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"

    private fun get(url: String, timeout: Int = 8000, accept: String = "text/html"): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeout; c.readTimeout = timeout
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept", accept)
        c.setRequestProperty("Accept-Language", "de-AT,de;q=0.9,en;q=0.7")
        try {
            if (c.responseCode !in 200..299) throw IllegalStateException("HTTP ${c.responseCode}")
            val type = c.contentType.orEmpty()
            if (accept == "text/html" && !type.contains("html") && !type.contains("text")) throw IllegalStateException("kein Text")
            // Große Seiten begrenzen
            val bytes = c.inputStream.use { ins ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16384)
                while (out.size() < 1_500_000) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
            val cs = Regex("charset=([\\w-]+)").find(type)?.groupValues?.get(1) ?: "UTF-8"
            return String(bytes, runCatching { charset(cs) }.getOrDefault(Charsets.UTF_8))
        } finally {
            c.disconnect()
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun unhtml(s: String) = s
        .replace(Regex("<[^>]+>"), "")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#x27;", "'").replace("&#39;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
        .replace(Regex("&#(\\d+);")) { m -> m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: "" }
        .replace(Regex("\\s+"), " ").trim()

    /** DuckDuckGo-Treffer (ohne Werbung) */
    private fun duck(query: String, lang: String): List<Hit> {
        val region = if (lang == "en") "us-en" else "at-de"
        val html = get("https://html.duckduckgo.com/html/?q=${enc(query)}&kl=$region")
        val hits = ArrayList<Hit>()
        val blocks = html.split("class=\"result ").drop(1)
        for (b in blocks) {
            if (b.startsWith("result--ad") || b.contains("result--ad")) continue
            val a = Regex("class=\"result__a\"[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).find(b) ?: continue
            var href = a.groupValues[1].replace("&amp;", "&")
            Regex("[?&]uddg=([^&]+)").find(href)?.let { href = URLDecoder.decode(it.groupValues[1], "UTF-8") }
            if (href.startsWith("//")) href = "https:$href"
            if (!href.startsWith("http") || href.contains("duckduckgo.com/y.js")) continue
            val snip = Regex("class=\"result__snippet\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).find(b)?.groupValues?.get(1).orEmpty()
            hits += Hit(unhtml(a.groupValues[2]), href, unhtml(snip))
            if (hits.size >= 6) break
        }
        return hits
    }

    /** Wikipedia als Rückfall (immer erreichbar, gute Zusammenfassungen) */
    private fun wiki(query: String, lang: String): List<Hit> {
        val l = if (lang == "en") "en" else "de"
        val js = JSONObject(get("https://$l.wikipedia.org/w/api.php?action=query&list=search&format=json&srlimit=3&srsearch=${enc(query)}", accept = "application/json"))
        val arr = js.optJSONObject("query")?.optJSONArray("search") ?: JSONArray()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val title = o.getString("title")
            Hit(title, "https://$l.wikipedia.org/wiki/${enc(title.replace(' ', '_')).replace("+", "%20")}", unhtml(o.optString("snippet")))
        }
    }

    /** Lesbaren Haupttext einer Seite holen */
    private fun pageText(url: String): String? = runCatching {
        if (url.contains("wikipedia.org/wiki/")) {
            val l = URL(url).host.substringBefore('.')
            val title = URLDecoder.decode(url.substringAfter("/wiki/"), "UTF-8")
            val js = JSONObject(get("https://$l.wikipedia.org/w/api.php?action=query&prop=extracts&explaintext=1&exintro=0&format=json&titles=${enc(title)}", accept = "application/json"))
            val pages = js.getJSONObject("query").getJSONObject("pages")
            return@runCatching pages.getJSONObject(pages.keys().next()).optString("extract").take(8000)
        }
        var h = get(url, timeout = 6000)
        h = h.replace(Regex("<(script|style|noscript|svg|nav|footer|header|aside|form)[^>]*>[\\s\\S]*?</\\1>", RegexOption.IGNORE_CASE), " ")
        // Bevorzugt den Artikel-Bereich
        val main = Regex("<(article|main)[^>]*>([\\s\\S]*?)</\\1>", RegexOption.IGNORE_CASE).find(h)?.groupValues?.get(2) ?: h
        val text = main
            .replace(Regex("<(br|/p|/div|/li|/h\\d|/tr)[^>]*>", RegexOption.IGNORE_CASE), "\n")
            .let { unhtmlKeepLines(it) }
        // Nur Zeilen mit echtem Inhalt
        text.lines().map { it.trim() }.filter { it.length > 40 }.joinToString("\n").take(8000).ifBlank { null }
    }.getOrNull()

    private fun unhtmlKeepLines(s: String) = s.lines().joinToString("\n") { unhtml(it) }

    /**
     * Sucht und liest die besten Treffer.
     * @return Treffer (die ersten [readPages] mit Seitentext), leer bei keiner Verbindung
     */
    suspend fun search(query: String, lang: String, readPages: Int = 2): List<Hit> = withContext(Dispatchers.IO) {
        var hits = runCatching { duck(query, lang) }.getOrDefault(emptyList())
        if (hits.isEmpty()) hits = runCatching { wiki(query, lang) }.getOrDefault(emptyList())
        if (hits.isEmpty()) return@withContext emptyList()
        coroutineScope {
            hits.take(readPages).map { h ->
                async { h.page = withTimeoutOrNull(7000) { pageText(h.url) } }
            }.awaitAll()
        }
        hits
    }
}
