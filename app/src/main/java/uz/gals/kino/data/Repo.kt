package uz.gals.kino.data

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit

/** Всё общение с сайтом (DLE, кодировка windows-1251) и с m3u-плейлистом. */
object Repo {
    private const val UA = "Mozilla/5.0 (Linux; Android 11; KinoArchive) AppleWebKit/537.36"
    private val cp1251: Charset = Charset.forName("windows-1251")

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val detailsCache = HashMap<String, Details>()
    private var searchPerPage = 20

    fun clearCache() = detailsCache.clear()

    // ------------------------------------------------------------ сеть
    private fun detectCharset(contentType: String?, b: ByteArray): Charset {
        fun cs(n: String?): Charset? =
            n?.let { runCatching { Charset.forName(it.trim().trim('"', '\'', ';')) }.getOrNull() }
        cs(Regex("charset=([^;\\s]+)", RegexOption.IGNORE_CASE).find(contentType ?: "")?.groupValues?.get(1))
            ?.let { return it }
        val head = String(b, 0, minOf(b.size, 3000), Charsets.ISO_8859_1)
        cs(Regex("charset=[\"']?([\\w-]+)", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1))
            ?.let { return it }
        return cp1251
    }

    private suspend fun html(url: String): String = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Сервер ответил ${r.code}")
            val bytes = r.body?.bytes() ?: ByteArray(0)
            String(bytes, detectCharset(r.header("Content-Type"), bytes))
        }
    }

    private suspend fun text(url: String): String = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Сервер ответил ${r.code}")
            String(r.body?.bytes() ?: ByteArray(0), Charsets.UTF_8)
        }
    }

    // ------------------------------------------------------------ списки
    /** path: "" (главная) или "/drama". */
    suspend fun listing(path: String, page: Int): List<Movie> {
        val b = Prefs.site
        val url = if (page <= 1) "$b$path/" else "$b$path/page/$page/"
        val h = html(url)
        return withContext(Dispatchers.Default) { parseListing(h, url) }
    }

    suspend fun search(query: String, page: Int): List<Movie> {
        val q = URLEncoder.encode(query, "windows-1251")
        var url = "${Prefs.site}/?do=search&subaction=search&story=$q"
        if (page > 1) url += "&search_start=$page&full_search=0&result_from=${(page - 1) * searchPerPage + 1}"
        val h = html(url)
        val res = withContext(Dispatchers.Default) { parseListing(h, url) }
        if (page == 1 && res.isNotEmpty()) searchPerPage = res.size
        return res
    }

    private fun parseListing(html: String, base: String): List<Movie> {
        val doc = Jsoup.parse(html, base)
        var els = doc.select("#dle-content .mov")
        if (els.isEmpty()) els = doc.select(".mov").not(".tcarusel-item")
        return els.mapNotNull { e ->
            val a = e.selectFirst("a.mov-t") ?: return@mapNotNull null
            val url = a.absUrl("href")
            if (url.isBlank()) return@mapNotNull null
            val img = e.selectFirst("img")
            val poster = img?.absUrl("src")?.ifBlank { img.absUrl("data-src") } ?: ""
            Movie(
                title = a.attr("title").ifBlank { a.text() },
                url = url,
                poster = poster,
                badge = e.selectFirst(".mov-m")?.text()?.trim() ?: "",
                genres = e.select(".mov-c a").joinToString(" • ") { it.text() }
            )
        }.distinctBy { it.url }
    }

    // ------------------------------------------------------------ страница фильма
    suspend fun details(url: String): Details {
        detailsCache[url]?.let { return it }
        val h = html(url)
        val d = withContext(Dispatchers.Default) { parseDetails(h, url) }
        detailsCache[url] = d
        return d
    }

    private fun parseDetails(html: String, pageUrl: String): Details {
        val doc = Jsoup.parse(html, pageUrl)
        val art = doc.selectFirst("article.full") ?: doc.body()
        val title = art.selectFirst("h1")?.text() ?: ""
        val poster = art.selectFirst(".mov-img img")?.absUrl("src") ?: ""
        val badge = art.selectFirst(".mov-img .mov-m")?.text()?.trim() ?: ""
        val rating = art.selectFirst(".r-kp")?.text()?.trim() ?: ""

        val info = art.select("ul.mov-list li").mapNotNull { li ->
            val k = li.selectFirst(".mov-label")?.text()?.trim()?.trimEnd(':')?.trim()
            val v = li.selectFirst(".mov-desc")?.text()?.trim()
            if (k.isNullOrBlank() || v.isNullOrBlank()) null else k to v
        }.filter { it.first != "Продюсер" }

        val descOwner = art.allElements.firstOrNull { it.ownText().trim().startsWith("Описание") }
        val descEl = descOwner?.let { if (it.text().length > 15) it else it.parent() }
        val description = (descEl?.text() ?: art.selectFirst(".full-text")?.text() ?: "")
            .replaceFirst(Regex("^\\s*Описание:?"), "").trim()

        val shots = art.select(".box-screens a[href], a.highslide[href]")
            .map { it.absUrl("href") }.filter { it.isNotBlank() }.distinct()

        val download = art.select("a[href]").firstOrNull {
            val h = it.attr("href").lowercase()
            h.endsWith(".mkv") || h.endsWith(".mp4") || h.endsWith(".avi")
        }?.absUrl("href")

        val genres = info.firstOrNull { it.first == "Жанр" }?.second ?: ""
        return Details(
            movie = Movie(title, pageUrl, poster, badge, genres),
            info = info.filter { it.first in setOf("Год", "Жанр", "Страна", "Режиссер", "Режиссёр", "В главных ролях", "Перевод") },
            rating = rating,
            description = description,
            screenshots = shots,
            seasons = findSeasons(doc, html, pageUrl),
            downloadUrl = download
        )
    }

    // ------------------------------------------------------------ поиск видео на странице
    private fun findSeasons(doc: Document, html: String, pageUrl: String): List<Season> {
        playerjsSeasons(doc, pageUrl).takeIf { it.isNotEmpty() }?.let { return it }

        // фильмы: <iframe src="/player/playerjs.html?file=URL&poster=...">
        for (f in doc.select("iframe[src], iframe[data-src]")) {
            val src = f.absUrl("src").ifBlank { f.absUrl("data-src") }
            if ("file=" in src) {
                val u = Uri.parse(src).getQueryParameter("file")?.let { pickFile(it) }
                if (!u.isNullOrBlank() && u.startsWith("http")) return listOf(Season("", listOf(Episode("Фильм", u))))
            }
        }
        // запасной вариант: любая mp4/m3u8 ссылка в коде страницы
        val m = Regex("""https?:(?:\\?/){2}[^"'\s<>]+?\.(?:mp4|m3u8)""").find(html)
        if (m != null) return listOf(Season("", listOf(Episode("Фильм", m.value.replace("\\/", "/")))))
        return emptyList()
    }

    private fun playerjsSeasons(doc: Document, pageUrl: String): List<Season> {
        for (s in doc.select("script")) {
            val code = s.data()
            val at = code.indexOf("Playerjs(")
            if (at < 0) continue
            val m = Regex("""\bfile\s*:\s*""").find(code, at) ?: continue
            val p = m.range.last + 1
            if (p >= code.length) continue
            when (code[p]) {
                '[' -> {
                    val end = matchBracket(code, p)
                    if (end > p) {
                        val arr = runCatching { JSONArray(code.substring(p, end + 1)) }.getOrNull()
                        if (arr != null) {
                            val r = seasonsFromJson(arr, pageUrl)
                            if (r.isNotEmpty()) return r
                        }
                    }
                }
                '"', '\'' -> {
                    val end = code.indexOf(code[p], p + 1)
                    if (end > p) {
                        val u = resolve(pickFile(code.substring(p + 1, end).replace("\\/", "/")), pageUrl)
                        return listOf(Season("", listOf(Episode("Фильм", u))))
                    }
                }
            }
        }
        return emptyList()
    }

    private fun matchBracket(s: String, start: Int): Int {
        var depth = 0
        var inStr = false
        var esc = false
        for (i in start until s.length) {
            val c = s[i]
            if (inStr) {
                if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false
            } else {
                when (c) {
                    '"' -> inStr = true
                    '[' -> depth++
                    ']' -> { depth--; if (depth == 0) return i }
                }
            }
        }
        return -1
    }

    private fun seasonsFromJson(arr: JSONArray, base: String): List<Season> {
        val out = ArrayList<Season>()
        val flat = ArrayList<Episode>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val title = o.optString("title", "")
            val folder = o.optJSONArray("folder")
            if (folder != null) {
                val hasSub = (0 until folder.length()).any { folder.optJSONObject(it)?.has("folder") == true }
                if (hasSub) {
                    for (j in 0 until folder.length()) {
                        val so = folder.optJSONObject(j) ?: continue
                        val eps = episodes(so.optJSONArray("folder"), base)
                        if (eps.isNotEmpty()) out.add(Season("$title · ${so.optString("title")}", eps))
                    }
                } else {
                    val eps = episodes(folder, base)
                    if (eps.isNotEmpty()) out.add(Season(title.ifBlank { "Сезон ${out.size + 1}" }, eps))
                }
            } else if (o.has("file")) {
                flat.add(Episode(title.ifBlank { "Серия ${flat.size + 1}" }, resolve(pickFile(o.optString("file")), base)))
            }
        }
        if (flat.isNotEmpty()) out.add(0, Season("Серии", flat))
        return out
    }

    private fun episodes(a: JSONArray?, base: String): List<Episode> {
        if (a == null) return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val f = o.optString("file")
            if (f.isBlank()) null
            else Episode(o.optString("title").ifBlank { "Серия ${i + 1}" }, resolve(pickFile(f), base))
        }
    }

    /** Playerjs иногда отдаёт "[480p]url,[720p]url" — берём лучшее (последнее). */
    private fun pickFile(raw: String): String {
        val m = Regex("""\[[^\]]*\]\s*(https?://[^,\s\[]+)""").findAll(raw).toList()
        return (if (m.isNotEmpty()) m.last().groupValues[1] else raw).trim()
    }

    private fun resolve(u: String, base: String): String =
        if (u.startsWith("http", ignoreCase = true)) u
        else runCatching { URI(base).resolve(u).toString() }.getOrDefault(u)

    // ------------------------------------------------------------ IPTV
    suspend fun channels(): List<Channel> {
        val t = if (Prefs.playlist == uz.gals.kino.RemoteServer.LOCAL) uz.gals.kino.RemoteServer.file.readText() else text(Prefs.playlist)
        val list = withContext(Dispatchers.Default) { parseM3u(t) }
        if (list.isNotEmpty()) Prefs.m3uCache = t
        return list
    }

    fun cachedChannels(): List<Channel> = parseM3u(Prefs.m3uCache)

    fun parseM3u(text: String): List<Channel> {
        val out = ArrayList<Channel>()
        var group = "Каналы"
        var name = ""
        var logo = ""
        var pending = false
        fun attr(line: String, key: String) =
            Regex("""$key="([^"]*)"""").find(line)?.groupValues?.get(1)
        for (raw in text.lineSequence()) {
            val l = raw.trim()
            when {
                l.startsWith("#EXTINF") -> {
                    name = l.substringAfterLast(',', "").trim()
                    logo = attr(l, "tvg-logo") ?: ""
                    attr(l, "group-title")?.takeIf { it.isNotBlank() }?.let { group = it }
                    pending = true
                }
                l.isEmpty() || l.startsWith("#") -> {}
                pending -> {
                    out.add(Channel(name.ifBlank { l.substringAfterLast('/') }, logo, group, l))
                    pending = false
                }
            }
        }
        return out
    }
}
