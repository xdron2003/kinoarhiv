package uz.gals.kino

import android.content.Context
import android.net.wifi.WifiManager
import uz.gals.kino.data.Prefs
import java.net.*
import kotlin.concurrent.thread

/** Обмен историей между приставками в одной сети. */
object Sync {
    val changed = androidx.compose.runtime.mutableStateOf(0)
    private const val PORT = 8766
    private const val ASK = "kino?"

    fun start(c: Context) {
        runCatching {
            (c.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .createMulticastLock("kino").acquire()
        }
        // отвечаем соседям
        thread(isDaemon = true) {
            runCatching {
                val s = DatagramSocket(PORT)
                val buf = ByteArray(16)
                while (true) {
                    val p = DatagramPacket(buf, buf.size)
                    s.receive(p)
                    if (Prefs.sync && String(p.data, 0, p.length) == ASK)
                        s.send(DatagramPacket("kino!".toByteArray(), 5, p.address, p.port))
                }
            }
        }
        // раз в 20 секунд спрашиваем соседей и забираем их историю
        thread(isDaemon = true) {
            while (true) {
                if (Prefs.sync) runCatching { pull() }
                Thread.sleep(20_000)
            }
        }
    }

    private fun pull() {
        val mine = NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
        val peers = mutableSetOf<String>()
        DatagramSocket().use { s ->
            s.broadcast = true
            s.soTimeout = 1500
            s.send(DatagramPacket(ASK.toByteArray(), ASK.length, InetAddress.getByName("255.255.255.255"), PORT))
            runCatching {
                while (true) {
                    val p = DatagramPacket(ByteArray(16), 16)
                    s.receive(p)
                    if (p.address !in mine) p.address.hostAddress?.let { peers.add(it) }
                }
            }
        }
        peers.forEach { ip ->
            runCatching {
                val u = URL("http://$ip:8765/sync").openConnection().apply { connectTimeout = 3000; readTimeout = 5000 }
                val before = Prefs.history()
                Prefs.merge(u.getInputStream().bufferedReader().readText())
                if (Prefs.history() != before) android.os.Handler(android.os.Looper.getMainLooper()).post { changed.value++ }
            }
        }
    }
}
