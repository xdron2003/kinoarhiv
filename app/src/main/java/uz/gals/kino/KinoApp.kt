package uz.gals.kino

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import uz.gals.kino.data.Prefs
import java.io.PrintWriter
import java.io.StringWriter

class KinoApp : Application(), ImageLoaderFactory {

    /** Постеры кэшируются в памяти и на диске — повторные экраны открываются без сети и без мерцания. */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .crossfade(false)
        .respectCacheHeaders(false)
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.25).build() }
        .diskCache { DiskCache.Builder().directory(cacheDir.resolve("img")).maxSizeBytes(150L * 1024 * 1024).build() }
        .build()

    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        RemoteServer.start(this)
        Sync.start(this)

        // Сохраняем текст сбоя, чтобы показать его при следующем запуске
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                getSharedPreferences("crash", MODE_PRIVATE).edit()
                    .putString("last", "Поток: ${t.name}\n" + sw.toString().take(7000)).commit()
            } catch (_: Throwable) {
            }
            old?.uncaughtException(t, e)
        }
    }
}
