package uz.gals.kino

import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import uz.gals.kino.data.HistoryItem
import uz.gals.kino.data.Movie
import uz.gals.kino.data.Prefs

/**
 * Второй движок: встроенный libVLC. Играет почти всё (mkv, AC3/DTS, avi, внешние субтитры…).
 * Получает те же extras, что и PlayerActivity.
 */
class VlcPlayerActivity : ComponentActivity() {

    private var libVlc: LibVLC? = null
    private var mp: MediaPlayer? = null
    private lateinit var videoLayout: VLCVideoLayout
    private lateinit var titleTv: TextView
    private lateinit var msgTv: TextView
    private lateinit var controls: LinearLayout
    private lateinit var seek: SeekBar
    private lateinit var timeTv: TextView
    private lateinit var durTv: TextView
    private lateinit var playBtn: TextView
    private lateinit var seekRow: LinearLayout

    private var urls: Array<String> = emptyArray()
    private var titles: Array<String> = emptyArray()
    private var live = false
    private var movie: Movie? = null
    private var curIndex = 0
    private var startPos = 0L
    private var lengthMs = 0L
    private var userSeeking = false
    private var scaleIdx = 0
    private val uiHandler = Handler(Looper.getMainLooper())
    private var dialog: AlertDialog? = null

    private val scales = listOf(
        "По размеру" to MediaPlayer.ScaleType.SURFACE_BEST_FIT,
        "Во весь экран" to MediaPlayer.ScaleType.SURFACE_FILL,
        "16:9" to MediaPlayer.ScaleType.SURFACE_16_9,
        "4:3" to MediaPlayer.ScaleType.SURFACE_4_3,
        "Оригинал" to MediaPlayer.ScaleType.SURFACE_ORIGINAL
    )

    private val hideControls = Runnable { controls.visibility = View.GONE; titleTv.visibility = View.GONE }
    private val saver = object : Runnable {
        override fun run() { saveProgress(); uiHandler.postDelayed(this, 10_000) }
    }

    // ----------------------------------------------------------------- UI
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun button(text: String, onClick: () -> Unit): TextView = TextView(this).apply {
        this.text = text
        textSize = 15f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(dp(14), dp(10), dp(14), dp(10))
        isFocusable = true
        isClickable = true
        fun bg(c: Int) = GradientDrawable().apply { setColor(c); cornerRadius = dp(10).toFloat() }
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), bg(0xFFFFB020.toInt()))
            addState(intArrayOf(android.R.attr.state_pressed), bg(0xFFFFB020.toInt()))
            addState(intArrayOf(), bg(0xFF262C36.toInt()))
        }
        setOnFocusChangeListener { v, f -> (v as TextView).setTextColor(if (f) Color.BLACK else Color.WHITE) }
        setOnClickListener { onClick(); showControls() }
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { setMargins(dp(4), 0, dp(4), 0) }
    }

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
        resumePositionFor(curIndex)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        videoLayout = VLCVideoLayout(this)
        root.addView(videoLayout, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        titleTv = TextView(this).apply {
            textSize = 18f; setTextColor(Color.WHITE); setShadowLayer(6f, 0f, 0f, Color.BLACK)
            setPadding(dp(32), dp(20), dp(32), 0)
        }
        root.addView(titleTv, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP or Gravity.START))

        msgTv = TextView(this).apply {
            textSize = 17f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setBackgroundColor(0xAA000000.toInt()); setPadding(dp(24), dp(16), dp(24), dp(16))
            visibility = View.GONE
        }
        root.addView(msgTv, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))

        // --- панель управления
        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xB3000000.toInt())
            setPadding(dp(24), dp(10), dp(24), dp(14))
        }
        timeTv = TextView(this).apply { setTextColor(Color.WHITE); text = "0:00"; minWidth = dp(56) }
        durTv = TextView(this).apply { setTextColor(Color.WHITE); text = "0:00"; minWidth = dp(56); gravity = Gravity.END }
        seek = SeekBar(this).apply {
            max = 1000
            keyProgressIncrement = 10
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                    if (fromUser && lengthMs > 0) {
                        mp?.setTime(lengthMs * p / 1000)
                        timeTv.text = fmt(lengthMs * p / 1000)
                        showControls()
                    }
                }
                override fun onStartTrackingTouch(s: SeekBar) { userSeeking = true }
                override fun onStopTrackingTouch(s: SeekBar) { userSeeking = false }
            })
        }
        seekRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(timeTv)
            addView(seek, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(durTv)
        }
        if (live) seekRow.visibility = View.GONE
        controls.addView(seekRow)

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        if (urls.size > 1) buttons.addView(button("⏮") { go(-1) })
        if (!live) buttons.addView(button("⏪ 10") { seekBy(-10_000) })
        playBtn = button("⏸") { togglePlay() }
        buttons.addView(playBtn)
        if (!live) buttons.addView(button("10 ⏩") { seekBy(10_000) })
        if (urls.size > 1) buttons.addView(button("⏭") { go(+1) })
        buttons.addView(button("Аудио") { pickAudio() })
        buttons.addView(button("Субтитры") { pickSubs() })
        buttons.addView(button("Формат") { cycleScale() })
        controls.addView(buttons)
        root.addView(controls, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        setContentView(root)
    }

    // ----------------------------------------------------------------- жизненный цикл
    override fun onStart() {
        super.onStart()
        if (urls.isEmpty()) return
        val opts = arrayListOf("--network-caching=2000", "--http-reconnect", "--audio-time-stretch", "--audio-language=rus,ru")
        val lib = LibVLC(this, opts)
        libVlc = lib
        val p = MediaPlayer(lib)
        mp = p
        p.attachViews(videoLayout, null, true, false)
        p.setEventListener(MediaPlayer.EventListener { e ->
            // объект события libVLC переиспользуется — копируем значения сразу
            val type = e.type
            val time = e.timeChanged
            val length = e.lengthChanged
            val buffering = e.buffering
            runOnUiThread { onVlcEvent(type, time, length, buffering) }
        })
        playIndex(curIndex, startPos)
        showControls()
        if (!live) uiHandler.postDelayed(saver, 10_000)
    }

    override fun onStop() {
        uiHandler.removeCallbacks(saver)
        uiHandler.removeCallbacks(hideControls)
        dialog?.dismiss(); dialog = null
        mp?.let { p ->
            saveProgress()
            startPos = if (live) 0 else p.time
            p.setEventListener(null)
            p.stop()
            p.detachViews()
            p.release()
        }
        mp = null
        libVlc?.release()
        libVlc = null
        super.onStop()
    }

    override fun onDestroy() {
        uiHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ----------------------------------------------------------------- воспроизведение
    private fun resumePositionFor(i: Int) {
        startPos = 0
        if (live) return
        Prefs.progress(urls[i])?.let { (pos, dur) ->
            if (pos > 10_000 && (dur <= 0 || pos < dur * 0.93)) startPos = pos
        }
    }

    private fun playIndex(i: Int, from: Long) {
        val p = mp ?: return
        val lib = libVlc ?: return
        curIndex = i
        lengthMs = 0
        msgTv.visibility = View.GONE
        val media = Media(lib, Uri.parse(urls[i]))
        media.setHWDecoderEnabled(true, false)
        if (from > 0) media.addOption(":start-time=${from / 1000.0}")
        p.setMedia(media)
        media.release()
        p.play()
        titleTv.text = titles.getOrNull(i) ?: ""
        showControls()
    }

    private fun go(delta: Int) {
        val n = urls.size
        if (n < 2) return
        saveProgress()
        val i = (curIndex + delta + n) % n
        resumePositionFor(i)
        playIndex(i, startPos)
    }

    private fun togglePlay() {
        val p = mp ?: return
        if (p.isPlaying) p.pause() else p.play()
    }

    private fun seekBy(ms: Long) {
        val p = mp ?: return
        if (live) return
        val target = (p.time + ms).coerceAtLeast(0)
        p.setTime(if (lengthMs > 0) target.coerceAtMost(lengthMs - 500) else target)
        showControls()
    }

    private fun onVlcEvent(type: Int, time: Long, length: Long, buffering: Float) {
        when (type) {
            MediaPlayer.Event.Playing -> { playBtn.text = "⏸"; msgTv.visibility = View.GONE }
            MediaPlayer.Event.Paused -> playBtn.text = "▶"
            MediaPlayer.Event.LengthChanged -> {
                lengthMs = length
                durTv.text = fmt(lengthMs)
            }
            MediaPlayer.Event.TimeChanged -> {
                if (!userSeeking && lengthMs > 0) {
                    seek.progress = (time * 1000 / lengthMs).toInt().coerceIn(0, 1000)
                }
                timeTv.text = fmt(time)
            }
            MediaPlayer.Event.Buffering -> {
                if (buffering < 100f) { msgTv.text = "Буферизация ${buffering.toInt()}%"; msgTv.visibility = View.VISIBLE }
                else msgTv.visibility = View.GONE
            }
            MediaPlayer.Event.EndReached -> onEnded()
            MediaPlayer.Event.EncounteredError -> {
                msgTv.text = "Не удалось воспроизвести.\nПроверьте сеть / адрес источника"
                msgTv.visibility = View.VISIBLE
            }
        }
    }

    private fun onEnded() {
        if (live) return
        record(urls[curIndex], lengthMs, lengthMs)   // досмотрено
        if (curIndex + 1 < urls.size) {
            resumePositionFor(curIndex + 1)
            playIndex(curIndex + 1, 0)
        } else finish()
    }

    // ----------------------------------------------------------------- дорожки и формат
    private fun pickAudio() {
        val p = mp ?: return
        val tracks = p.audioTracks
        if (tracks.isNullOrEmpty()) { Toast.makeText(this, "Нет дорожек", Toast.LENGTH_SHORT).show(); return }
        val checked = tracks.indexOfFirst { it.id == p.audioTrack }.coerceAtLeast(0)
        dialog = AlertDialog.Builder(this).setTitle("Звуковая дорожка")
            .setSingleChoiceItems(tracks.map { it.name }.toTypedArray(), checked) { d, which ->
                p.setAudioTrack(tracks[which].id); d.dismiss()
            }.show()
    }

    private fun pickSubs() {
        val p = mp ?: return
        val tracks = p.spuTracks
        if (tracks.isNullOrEmpty()) { Toast.makeText(this, "Субтитров нет", Toast.LENGTH_SHORT).show(); return }
        val checked = tracks.indexOfFirst { it.id == p.spuTrack }.coerceAtLeast(0)
        dialog = AlertDialog.Builder(this).setTitle("Субтитры")
            .setSingleChoiceItems(tracks.map { it.name }.toTypedArray(), checked) { d, which ->
                p.setSpuTrack(tracks[which].id); d.dismiss()
            }.show()
    }

    private fun cycleScale() {
        scaleIdx = (scaleIdx + 1) % scales.size
        mp?.setVideoScale(scales[scaleIdx].second)
        Toast.makeText(this, scales[scaleIdx].first, Toast.LENGTH_SHORT).show()
    }

    // ----------------------------------------------------------------- прогресс
    private fun record(url: String, pos: Long, dur: Long) {
        Prefs.setProgress(url, pos, dur)
        val m = movie ?: return
        if (pos > 15_000) {
            val i = urls.indexOf(url)
            Prefs.addHistory(HistoryItem(m, titles.getOrElse(i) { m.title }, url, pos, dur, System.currentTimeMillis()))
        }
    }

    private fun saveProgress() {
        val p = mp ?: return
        if (live) return
        val pos = p.time
        if (pos < 1000) return
        record(urls[curIndex], pos, lengthMs)
    }

    // ----------------------------------------------------------------- управление
    private fun fmt(ms: Long): String {
        val s = ms / 1000
        val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    private fun showControls() {
        controls.visibility = View.VISIBLE
        titleTv.visibility = View.VISIBLE
        uiHandler.removeCallbacks(hideControls)
        uiHandler.postDelayed(hideControls, 4500)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            if (controls.visibility == View.VISIBLE) { uiHandler.removeCallbacks(hideControls); hideControls.run() }
            else showControls()
        }
        return true
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(e)
        val k = e.keyCode
        val shown = controls.visibility == View.VISIBLE
        when (k) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_SPACE -> { togglePlay(); showControls(); return true }
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> { go(+1); return true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> { go(-1); return true }
            KeyEvent.KEYCODE_MEDIA_STOP -> { finish(); return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(30_000); return true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { seekBy(-30_000); return true }
        }
        if (!shown) {
            when (k) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { showControls(); return true }
                KeyEvent.KEYCODE_DPAD_LEFT -> if (!live) { seekBy(-10_000); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (!live) { seekBy(10_000); return true }
                KeyEvent.KEYCODE_DPAD_UP -> if (live) { go(+1); return true } else { showControls(); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> if (live) { go(-1); return true } else { showControls(); return true }
            }
        } else {
            showControls()
        }
        return super.dispatchKeyEvent(e)
    }
}
