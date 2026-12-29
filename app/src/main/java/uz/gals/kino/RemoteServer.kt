package uz.gals.kino

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import androidx.compose.runtime.mutableStateOf
import uz.gals.kino.data.Prefs
import java.io.File
import java.net.*
import kotlin.concurrent.thread

/** Мини-страничка в локальной сети: поиск, плейлист и кнопки плеера с телефона. */
object RemoteServer {
    const val LOCAL = "local:playlist"
    val query = mutableStateOf("")
    lateinit var file: File
    private var current: Activity? = null

    fun address(): String? = NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback && (it.name.startsWith("wlan") || it.name.startsWith("eth")) }
        .flatMap { it.inetAddresses.toList() }
        .firstOrNull { it is Inet4Address }?.let { "http://${it.hostAddress}:8765" }

    fun start(app: Application) {
        file = File(app.filesDir, "playlist.m3u")
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(a: Activity) { current = a }
            override fun onActivityPaused(a: Activity) { if (current === a) current = null }
            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
        thread(isDaemon = true) {
            runCatching {
                val server = ServerSocket(8765)
                while (true) {
                    val s = server.accept()
                    thread { runCatching { s.use { handle(it) } } }
                }
            }
        }
    }

    private fun handle(s: Socket) {
        s.soTimeout = 15000
        val input = s.getInputStream().buffered()
        fun line(): String {
            val b = StringBuilder()
            while (true) {
                val c = input.read()
                if (c < 0 || c == '\n'.code || b.length > 4096) break
                if (c != '\r'.code) b.append(c.toChar())
            }
            return b.toString()
        }
        val path = line().split(' ').getOrElse(1) { "/" }
        var length = 0
        while (true) {
            val h = line()
            if (h.isEmpty()) break
            if (h.startsWith("content-length:", true)) length = h.substringAfter(':').trim().toInt()
        }
        if (length > 5_000_000) return
        val body = ByteArray(length)
        var got = 0
        while (got < length) {
            val n = input.read(body, got, length - got)
            if (n < 0) return
            got += n
        }
        val text = String(body, Charsets.UTF_8)
        val main = Handler(Looper.getMainLooper())
        var reply = "Готово"
        when (path) {
            "/search" -> main.post { query.value = text.trim() }
            "/playlist" -> if (text.contains("#EXTINF")) {
                file.writeText(text); Prefs.playlist = LOCAL; Prefs.m3uCache = ""
                reply = "Плейлист принят. На ТВ нажмите «Обновить»"
            } else reply = "Это не m3u"
            "/url" -> if (text.trim().startsWith("http://") || text.trim().startsWith("https://")) {
                Prefs.playlist = text.trim(); Prefs.m3uCache = ""
                reply = "Ссылка принята. На ТВ нажмите «Обновить»"
            } else reply = "Нужна ссылка, начинающаяся с http"
            "/key" -> {
                val code = when (text) {
                    "skip" -> KeyEvent.KEYCODE_0
                    "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
                    "back" -> KeyEvent.KEYCODE_MEDIA_REWIND
                    "next" -> KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
                    else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                }
                main.post {
                    current?.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                    current?.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
                }
            }
            "/sync" -> reply = Prefs.export()
            else -> reply = PAGE
        }
        val out = reply.toByteArray()
        s.getOutputStream().apply {
            write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${out.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(out); flush()
        }
    }

    private const val PAGE = """<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<style>body{font:18px sans-serif;margin:20px}input,button{font:inherit;padding:12px;margin:6px 0;width:100%;box-sizing:border-box}</style>
<h2>Кино Архив</h2><input id="q" placeholder="Название фильма"><button onclick="send('/search',q.value)">Найти на ТВ</button>
<button onclick="send('/key','play')">Пауза / играть</button><button onclick="send('/key','back')">Назад</button><button onclick="send('/key','next')">Вперёд</button>
<button onclick="send('/key','stop')">Стоп</button>
<button onclick="send('/key','skip')">Пропустить заставку</button>
<p>Плейлист ссылкой:</p><input id="u" type="url" placeholder="https://..."><button onclick="send('/url',u.value)">Отправить ссылку</button>
<p>Плейлист файлом:</p><input type="file" id="f"><button onclick="f.files[0]&&f.files[0].text().then(t=>send('/playlist',t))">Отправить на ТВ</button><p id="r"></p>
<script>function send(u,b){fetch(u,{method:'POST',body:b}).then(x=>x.text()).then(t=>r.textContent=t).catch(()=>r.textContent='Нет связи с ТВ')}</script>"""
}
