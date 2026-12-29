package uz.gals.kino

import android.util.JsonReader
import androidx.compose.runtime.mutableStateOf
import java.net.URL
import kotlin.concurrent.thread

/** Логотипы из открытой базы iptv-org для каналов, у которых в плейлисте их нет. */
object Logos {
    val map = mutableStateOf<Map<String, String>>(emptyMap())
    private var started = false

    private fun norm(s: String) = s.lowercase().replace('ё', 'е')
        .replace(Regex("\\b(hd|fhd|uhd|sd|4k)\\b"), "").filter { it.isLetterOrDigit() || it == '+' }

    private fun exact(s: String) = s.lowercase().replace('ё', 'е').filter { it.isLetterOrDigit() || it == '+' }

    fun find(name: String): String = map.value[exact(name)] ?: map.value[norm(name)] ?: ""

    /** Значки из телепрограммы (XMLTV), ссылка на неё стоит в шапке плейлиста: url-tvg. */
    private fun fromEpg(wanted: Set<String>): HashMap<String, String> {
        val found = HashMap<String, String>()
        val header = uz.gals.kino.data.Prefs.m3uCache.take(1000).substringAfter("url-tvg=\"", "").substringBefore('"')
        for (address in header.split(',').map { it.trim() }.filter { it.startsWith("http") } + "http://epg.one/epg2.xml.gz") {
            runCatching {
                val c = URL(address).openConnection()
                c.connectTimeout = 10000; c.readTimeout = 30000
                val raw = c.getInputStream().buffered()
                raw.mark(2)
                val gz = raw.read() == 0x1f && raw.read() == 0x8b
                raw.reset()
                (if (gz) java.util.zip.GZIPInputStream(raw) else raw).use { stream ->
                    val x = android.util.Xml.newPullParser()
                    x.setInput(stream, null)
                    val names = ArrayList<String>()
                    var icon = ""
                    while (x.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                        if (x.eventType == org.xmlpull.v1.XmlPullParser.START_TAG) when (x.name) {
                            "channel" -> { names.clear(); icon = "" }
                            "display-name" -> names.add(x.nextText())
                            "icon" -> icon = x.getAttributeValue(null, "src") ?: ""
                            "programme" -> break // каналы идут первыми, дальше читать незачем
                        } else if (x.eventType == org.xmlpull.v1.XmlPullParser.END_TAG && x.name == "channel" && icon.isNotEmpty()) {
                            names.forEach { n ->
                                listOf(exact(n), norm(n)).filter { it in wanted }.forEach { found.putIfAbsent(it, icon) }
                            }
                        }
                    }
                }
            }
        }
        return found
    }

    @Synchronized
    fun load(names: List<String>) {
        if (!uz.gals.kino.data.Prefs.netLogos) { map.value = emptyMap(); started = false; return }
        if (started || names.isEmpty()) return
        started = true
        val wanted = names.flatMap { listOf(exact(it), norm(it)) }.toSet()
        thread(isDaemon = true) {
            val epg = fromEpg(wanted)
            android.os.Handler(android.os.Looper.getMainLooper()).post { map.value = epg }
            runCatching {
                val best = HashMap<String, String>() // имя из плейлиста -> id канала
                each("channels") { id, strings ->
                    val country = id.substringAfterLast('.')
                    if (country == "ru" || country == "uz") strings.map { norm(it) }.filter { it in wanted }.forEach {
                        if (it !in best || country == "ru") best[it] = id
                    }
                }
                val found = HashMap<String, String>()
                each("logos") { id, strings ->
                    val url = strings.lastOrNull()
                    if (url != null && !url.endsWith(".svg", true))
                        best.filterValues { it == id }.keys.forEach { found.putIfAbsent(it, url) }
                }
                android.os.Handler(android.os.Looper.getMainLooper()).post { map.value = found + epg }
            }.onFailure { started = false }
        }
    }

    /** Для channels: id и все названия; для logos: id канала и ссылка. */
    private fun each(file: String, f: (String, List<String>) -> Unit) {
        val c = URL("https://iptv-org.github.io/api/$file.json").openConnection()
        c.connectTimeout = 10000; c.readTimeout = 30000
        JsonReader(c.getInputStream().bufferedReader()).use { r ->
            r.beginArray()
            while (r.hasNext()) {
                var id = ""
                val out = ArrayList<String>()
                r.beginObject()
                while (r.hasNext()) when (r.nextName()) {
                    "id" -> if (file == "channels") id = r.nextString() else r.skipValue()
                    "channel" -> if (file == "logos") id = r.nextString() else r.skipValue()
                    "name", "url" -> out.add(r.nextString())
                    "alt_names" -> { r.beginArray(); while (r.hasNext()) out.add(r.nextString()); r.endArray() }
                    else -> r.skipValue()
                }
                r.endObject()
                f(id, out)
            }
            r.endArray()
        }
    }
}
