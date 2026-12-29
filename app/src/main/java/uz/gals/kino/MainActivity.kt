package uz.gals.kino

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import uz.gals.kino.ui.App
import uz.gals.kino.ui.KinoTheme
import uz.gals.kino.ui.MainVm

class MainActivity : ComponentActivity() {
    private val vm: MainVm by viewModels()
    private var crashMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val crash = getSharedPreferences("crash", MODE_PRIVATE).getString("last", null)
        if (crash != null) {
            crashMode = true
            showCrash(crash)
            return
        }
        setContent { KinoTheme { App(vm) } }
    }

    override fun onResume() {
        super.onResume()
        if (!crashMode) vm.refresh()   // подтянуть прогресс/историю после возврата из плеера
    }

    /** Экран с текстом последнего сбоя — на обычных View, чтобы не зависеть от Compose. */
    private fun showCrash(trace: String) {
        val d = resources.displayMetrics.density
        val pad = (16 * d).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0D1117"))
            setPadding(pad, pad * 2, pad, pad)
        }
        root.addView(TextView(this).apply {
            text = "Приложение упало в прошлый раз. Скопируйте текст ниже и отправьте разработчику."
            setTextColor(Color.WHITE); textSize = 16f
        })
        val tv = TextView(this).apply {
            text = trace; setTextColor(Color.parseColor("#FFB020")); textSize = 11f
            setTextIsSelectable(true)
        }
        root.addView(ScrollView(this).apply { addView(tv) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER }
        row.addView(Button(this).apply {
            text = "Копировать"
            setOnClickListener {
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                    .setPrimaryClip(ClipData.newPlainText("crash", trace))
                Toast.makeText(context, "Скопировано", Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        row.addView(Button(this).apply {
            text = "Запустить снова"
            setOnClickListener {
                getSharedPreferences("crash", MODE_PRIVATE).edit().remove("last").commit()
                recreate()
            }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        root.addView(row)
        setContentView(root)
    }
}
