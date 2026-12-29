package uz.gals.kino

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.Toast
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import uz.gals.kino.data.HistoryItem
import uz.gals.kino.data.Movie
import uz.gals.kino.data.Prefs

/** Открыть ссылку во внешнем плеере (VLC, если установлен). */
fun openExternal(ctx: Context, url: String, title: String) {
    val mime = if (url.contains(".m3u8")) "application/x-mpegURL" else "video/*"
    val base = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(url), mime).putExtra("title", title)
    if (ctx !is android.app.Activity) base.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        ctx.startActivity(Intent(base).setPackage("org.videolan.vlc"))
    } catch (e: ActivityNotFoundException) {
        try { ctx.startActivity(Intent.createChooser(base, "Открыть в…")) } catch (_: Exception) {}
    }
}

class PlayerActivity : ComponentActivity() {

    companion object {
        fun start(ctx: Context, urls: List<String>, titles: List<String>, index: Int, live: Boolean, movie: Movie?) {
            val useVlc = Prefs.engine == "vlc" || (movie != null && Prefs.preferVlc(movie.url))
            val cls = if (useVlc) VlcPlayerActivity::class.java else PlayerActivity::class.java
            ctx.startActivity(Intent(ctx, cls).apply {
                putExtra("urls", urls.toTypedArray())
                putExtra("titles", titles.toTypedArray())
                putExtra("index", index)
                putExtra("live", live)
                if (movie != null) {
                    putExtra("m_title", movie.title); putExtra("m_url", movie.url)
                    putExtra("m_poster", movie.poster); putExtra("m_badge", movie.badge)
                    putExtra("m_genres", movie.genres)
                }
            })
        }
    }

    private var player: ExoPlayer? = null
    private lateinit var pv: PlayerView
    private lateinit var titleTv: TextView
    private lateinit var msgTv: TextView
    private var urls: Array<String> = emptyArray()
    private var titles: Array<String> = emptyArray()
    private var live = false
    private var movie: Movie? = null
    private var curIndex = 0
    private var curPos = C.TIME_UNSET
    private var errorState = false
    private var switching = false
    private val uiHandler = Handler(Looper.getMainLooper())

    private val saver = object : Runnable {
        override fun run() { saveProgress(); uiHandler.postDelayed(this, 10_000) }
    }
    private val hideTitle = Runnable { if (!pv.isControllerFullyVisible) titleTv.visibility = View.GONE }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(applicationContext)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        urls = intent.getStringArrayExtra("urls") ?: emptyArray()
        titles = intent.getStringArrayExtra("titles") ?: emptyArray()
        live = intent.getBooleanExtra("live", false)
        curIndex = intent.getIntExtra("index", 0).coerceIn(0, maxOf(0, urls.size - 1))
        intent.getStringExtra("m_url")?.let {
            movie = Movie(
                intent.getStringExtra("m_title") ?: "", it, intent.getStringExtra("m_poster") ?: "",
                intent.getStringExtra("m_badge") ?: "", intent.getStringExtra("m_genres") ?: ""
            )
        }
        if (urls.isEmpty()) { finish(); return }

        if (!live) {
            Prefs.progress(urls[curIndex])?.let { (pos, dur) ->
                if (pos > 10_000 && (dur <= 0 || pos < dur * 0.93)) curPos = pos
            }
        }

        val d = resources.displayMetrics.density
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        pv = PlayerView(this).apply {
            controllerShowTimeoutMs = 4000
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            setShowNextButton(urls.size > 1)
            setShowPreviousButton(urls.size > 1)
            if (live) { setShowRewindButton(false); setShowFastForwardButton(false) }
            setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v ->
                if (v == View.VISIBLE) titleTv.visibility = View.VISIBLE
                else uiHandler.postDelayed(hideTitle, 300)
            })
        }
        root.addView(pv, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        titleTv = TextView(this).apply {
            textSize = 18f
            setTextColor(Color.WHITE)
            setShadowLayer(6f, 0f, 0f, Color.BLACK)
            setPadding((32 * d).toInt(), (20 * d).toInt(), (32 * d).toInt(), 0)
            visibility = View.GONE
        }
        root.addView(titleTv, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START))

        msgTv = TextView(this).apply {
            textSize = 17f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setBackgroundColor(0xAA000000.toInt())
            setPadding((24 * d).toInt(), (16 * d).toInt(), (24 * d).toInt(), (16 * d).toInt())
            visibility = View.GONE
        }
        root.addView(msgTv, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        if (urls.isEmpty()) return
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(25_000)
            .setUserAgent("KinoArchive/1.4")
        val p = ExoPlayer.Builder(this, DefaultRenderersFactory(this).setEnableDecoderFallback(true))
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(http))
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(30_000, 90_000, 2_500, 5_000)
                    .build()
            )
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setPreferredAudioLanguage("ru").build()
        player = p
        pv.player = p
        val items = urls.mapIndexed { i, u ->
            MediaItem.Builder().setUri(u)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(titles.getOrNull(i) ?: "").build())
                .build()
        }
        p.setMediaItems(items, curIndex, curPos)
        p.addListener(listener)
        p.prepare()
        p.playWhenReady = true
        showTitle(titles.getOrNull(curIndex))
        if (!live) uiHandler.postDelayed(saver, 10_000)
    }

    override fun onStop() {
        uiHandler.removeCallbacks(saver)
        player?.let { p ->
            saveProgress()
            curIndex = p.currentMediaItemIndex
            curPos = if (live) C.TIME_UNSET else p.currentPosition
            p.removeListener(listener)
            p.release()
        }
        player = null
        if (::pv.isInitialized) pv.player = null
        super.onStop()
    }

    override fun onDestroy() {
        uiHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            errorState = false
            msgTv.visibility = View.GONE
            showTitle(mediaItem?.mediaMetadata?.title?.toString())
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int
        ) {
            if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION && !live) {
                val u = oldPosition.mediaItem?.localConfiguration?.uri?.toString() ?: return
                record(u, oldPosition.positionMs, oldPosition.positionMs) // серия досмотрена
            }
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_READY) { errorState = false; msgTv.visibility = View.GONE }
        }

        // ExoPlayer не умеет декодировать видео/звук этого файла (H.265, AC3, DTS…) — сразу VLC
        override fun onTrackSelectionParametersChanged(parameters: androidx.media3.common.TrackSelectionParameters) {
            val key = movie?.url ?: return
            val audio = player?.currentTracks?.groups?.filter { it.type == C.TRACK_TYPE_AUDIO } ?: return
            val i = audio.indexOfFirst { it.mediaTrackGroup in parameters.overrides }
            if (i >= 0) Prefs.setAudio(key, i)
        }

        override fun onTracksChanged(tracks: Tracks) {
            val p = player
            val key = movie?.url
            if (p != null && key != null && !live) {
                val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                val saved = Prefs.audio(key)
                if (saved in audio.indices && !audio[saved].isSelected && audio[saved].isTrackSupported(0)) {
                    p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                        .setOverrideForType(androidx.media3.common.TrackSelectionOverride(audio[saved].mediaTrackGroup, 0)).build()
                }
            }
            val videoBad = tracks.containsType(C.TRACK_TYPE_VIDEO) && !tracks.isTypeSupported(C.TRACK_TYPE_VIDEO)
            val audioBad = tracks.containsType(C.TRACK_TYPE_AUDIO) && !tracks.isTypeSupported(C.TRACK_TYPE_AUDIO)
            if (videoBad || audioBad) switchToVlc()
        }

        override fun onPlayerError(error: PlaybackException) {
            if (error.errorCode in 2000..2999) {
                // сетевая ошибка: VLC не поможет, предлагаем повторить
                errorState = true
                msgTv.text = "Нет связи с сервером (${error.errorCodeName}).\nНажмите ОК — повторить"
                msgTv.visibility = View.VISIBLE
            } else {
                switchToVlc()
            }
        }
    }

    /** Автоматически перейти на встроенный VLC с того же места и той же серии. */
    private fun switchToVlc() {
        if (switching) return
        switching = true
        val p = player
        val idx = p?.currentMediaItemIndex ?: curIndex
        val pos = p?.currentPosition ?: 0L
        if (!live && pos > 10_000) Prefs.setProgress(urls[idx.coerceIn(0, urls.size - 1)], pos, 0L)
        movie?.let { Prefs.setPreferVlc(it.url) }
        Toast.makeText(this, "Формат не поддерживается — включаю VLC", Toast.LENGTH_SHORT).show()
        startActivity(Intent(this, VlcPlayerActivity::class.java).putExtras(intent).putExtra("index", idx))
        finish()
    }

    private fun showTitle(t: String?) {
        if (t.isNullOrBlank()) return
        titleTv.text = t
        titleTv.visibility = View.VISIBLE
        uiHandler.removeCallbacks(hideTitle)
        uiHandler.postDelayed(hideTitle, 3500)
    }

    private fun record(url: String, pos: Long, dur: Long) {
        Prefs.setProgress(url, pos, dur)
        val m = movie ?: return
        if (pos > 15_000) {
            val i = urls.indexOf(url)
            Prefs.addHistory(HistoryItem(m, titles.getOrElse(i) { m.title }, url, pos, dur, System.currentTimeMillis()))
        }
    }

    private fun saveProgress() {
        val p = player ?: return
        if (live || p.mediaItemCount == 0) return
        val pos = p.currentPosition
        if (pos < 1000) return
        val dur = p.duration.takeIf { it > 0 } ?: 0L
        record(urls[p.currentMediaItemIndex.coerceIn(0, urls.size - 1)], pos, dur)
    }

    private fun zap(delta: Int) {
        val p = player ?: return
        val n = p.mediaItemCount
        if (n < 2) return
        p.seekTo((p.currentMediaItemIndex + delta + n) % n, C.TIME_UNSET)
        p.playWhenReady = true
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val key = movie?.url
        if (!live && key != null && (e.keyCode == KeyEvent.KEYCODE_0 || e.keyCode == KeyEvent.KEYCODE_9)) {
            val p = player
            if (p != null && e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
                if (e.keyCode == KeyEvent.KEYCODE_9) {
                    Prefs.setIntro(key, p.currentPosition)
                    Toast.makeText(this, "Конец заставки запомнен", Toast.LENGTH_SHORT).show()
                } else {
                    val t = Prefs.intro(key)
                    p.seekTo(if (t > p.currentPosition) t else p.currentPosition + 90_000)
                }
            }
            return true
        }
        val pl = player
        if (pl != null && e.keyCode in intArrayOf(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY,
                KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP,
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND)) {
            if (e.action == KeyEvent.ACTION_DOWN) when (e.keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY -> pl.play()
                KeyEvent.KEYCODE_MEDIA_PAUSE -> pl.pause()
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (pl.isPlaying) pl.pause() else pl.play()
                KeyEvent.KEYCODE_MEDIA_STOP -> finish()
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> pl.seekTo(pl.currentPosition + 30_000)
                else -> pl.seekTo(maxOf(0L, pl.currentPosition - 30_000))
            }
            return true
        }
        if (e.action == KeyEvent.ACTION_DOWN) {
            val k = e.keyCode
            if (errorState && (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER)) {
                errorState = false
                msgTv.visibility = View.GONE
                player?.let { it.prepare(); it.playWhenReady = true }
                return true
            }
            if (live) {
                when (k) {
                    KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> { zap(+1); return true }
                    KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> { zap(-1); return true }
                    KeyEvent.KEYCODE_DPAD_UP -> if (!pv.isControllerFullyVisible) { zap(+1); return true }
                    KeyEvent.KEYCODE_DPAD_DOWN -> if (!pv.isControllerFullyVisible) { zap(-1); return true }
                }
            }
        }
        return super.dispatchKeyEvent(e)
    }
}
