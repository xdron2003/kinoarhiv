package uz.gals.kino.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

object Prefs {
    const val DEFAULT_SITE = "https://kino.galsmedia.uz"
    const val DEFAULT_PLAYLIST = "http://iptv.gt.uz/gt.m3u"

    private lateinit var sp: SharedPreferences

    fun init(c: Context) {
        if (!::sp.isInitialized) sp = c.applicationContext.getSharedPreferences("kino", Context.MODE_PRIVATE)
    }

    var site: String
        get() = (sp.getString("site", DEFAULT_SITE) ?: DEFAULT_SITE).trim().trimEnd('/')
        set(v) { sp.edit().putString("site", v.trim().trimEnd('/')).apply() }

    var playlist: String
        get() = (sp.getString("playlist", DEFAULT_PLAYLIST) ?: DEFAULT_PLAYLIST).trim()
        set(v) { sp.edit().putString("playlist", v.trim()).apply() }

    /** "exo" — Media3 ExoPlayer, "vlc" — встроенный libVLC */
    var engine: String
        get() = sp.getString("engine", "exo") ?: "exo"
        set(v) { sp.edit().putString("engine", v).apply() }

    /** Если ExoPlayer не справился с тайтлом — дальше сразу открываем его во встроенном VLC. */
    fun preferVlc(key: String): Boolean = sp.getBoolean("vlc:$key", false)
    fun setPreferVlc(key: String) { sp.edit().putBoolean("vlc:$key", true).apply() }

    var m3uCache: String
        get() = sp.getString("m3u_cache", "") ?: ""
        set(v) { sp.edit().putString("m3u_cache", v).apply() }

    // ---- избранное
    fun favorites(): List<Movie> = readMovies(sp.getString("fav", "[]"))
    fun saveFavorites(l: List<Movie>) {
        val a = JSONArray(); l.forEach { a.put(movieJson(it)) }
        sp.edit().putString("fav", a.toString()).apply()
    }

    // ---- прогресс и история
    fun progress(url: String): Pair<Long, Long>? {
        val s = sp.getString("p:$url", null) ?: return null
        val p = s.split("|")
        val pos = p.getOrNull(0)?.toLongOrNull() ?: return null
        return pos to (p.getOrNull(1)?.toLongOrNull() ?: 0L)
    }

    fun setProgress(url: String, pos: Long, dur: Long) {
        sp.edit().putString("p:$url", "$pos|$dur").apply()
    }

    fun history(): List<HistoryItem> {
        val a = runCatching { JSONArray(sp.getString("hist", "[]")) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val m = o.optJSONObject("m") ?: return@mapNotNull null
            HistoryItem(
                movie = movieFrom(m),
                title = o.optString("t"), videoUrl = o.optString("u"),
                positionMs = o.optLong("p"), durationMs = o.optLong("d"), time = o.optLong("ts")
            )
        }
    }

    fun addHistory(h: HistoryItem) {
        val list = history().filter { it.movie.url != h.movie.url }.toMutableList()
        list.add(0, h)
        val a = JSONArray()
        list.take(20).forEach {
            a.put(
                JSONObject().put("m", movieJson(it.movie)).put("t", it.title).put("u", it.videoUrl)
                    .put("p", it.positionMs).put("d", it.durationMs).put("ts", it.time)
            )
        }
        sp.edit().putString("hist", a.toString()).apply()
    }

    fun clearHistory() {
        val e = sp.edit().remove("hist")
        sp.all.keys.filter { it.startsWith("p:") }.forEach { e.remove(it) }
        e.apply()
    }

    var sync: Boolean
        get() = sp.getBoolean("sync", true)
        set(v) { sp.edit().putBoolean("sync", v).apply() }

    fun episodes(url: String) = sp.getInt("n:$url", 0)
    fun setEpisodes(url: String, n: Int) { sp.edit().putInt("n:$url", n).apply() }

    fun export(): String {
        if (!sync) return "{}"
        val p = JSONObject()
        sp.all.forEach { (k, v) -> if (k.startsWith("p:")) p.put(k, v) }
        return JSONObject().put("hist", JSONArray(sp.getString("hist", "[]"))).put("p", p).toString()
    }

    /** Новее по времени побеждает; отметки серий, которых тут нет, добавляются. */
    @Synchronized
    fun merge(json: String) {
        val o = JSONObject(json)
        val their = o.optJSONArray("hist") ?: return
        val prog = o.optJSONObject("p") ?: JSONObject()
        val all = LinkedHashMap<String, JSONObject>()
        val e = sp.edit()
        val mine = JSONArray(sp.getString("hist", "[]"))
        for (i in 0 until mine.length()) mine.getJSONObject(i).let { all[it.getJSONObject("m").getString("u")] = it }
        for (i in 0 until their.length()) {
            val h = their.getJSONObject(i)
            val key = h.getJSONObject("m").getString("u")
            if (h.optLong("ts") > (all[key]?.optLong("ts") ?: 0L)) {
                all[key] = h
                val pk = "p:" + h.optString("u")
                if (prog.has(pk)) e.putString(pk, prog.getString(pk))
            }
        }
        prog.keys().forEach { if (!sp.contains(it)) e.putString(it, prog.getString(it)) }
        e.putString("hist", JSONArray(all.values.sortedByDescending { it.optLong("ts") }.take(20)).toString()).apply()
    }

    fun favChannels(): Set<String> = sp.getStringSet("favch", emptySet()) ?: emptySet()
    fun toggleChannel(url: String): Set<String> {
        val s = favChannels().let { if (url in it) it - url else it + url }
        sp.edit().putStringSet("favch", s).apply(); return s
    }
    fun intro(key: String) = sp.getLong("intro:$key", 0L)
    fun setIntro(key: String, ms: Long) { sp.edit().putLong("intro:$key", ms).apply() }

    fun audio(key: String) = sp.getInt("aud:$key", -1)
    fun setAudio(key: String, i: Int) { sp.edit().putInt("aud:$key", i).apply() }

    var netLogos: Boolean
        get() = sp.getBoolean("netlogos", true)
        set(v) { sp.edit().putBoolean("netlogos", v).apply() }

    private fun movieJson(m: Movie) = JSONObject().put("t", m.title).put("u", m.url)
        .put("p", m.poster).put("b", m.badge).put("g", m.genres)

    private fun movieFrom(o: JSONObject) = Movie(
        o.optString("t"), o.optString("u"), o.optString("p"), o.optString("b"), o.optString("g")
    )

    private fun readMovies(s: String?): List<Movie> {
        val a = runCatching { JSONArray(s ?: "[]") }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::movieFrom) }
    }
}
