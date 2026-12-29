package uz.gals.kino.ui

import androidx.compose.foundation.combinedClickable
import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import uz.gals.kino.data.Movie

val Accent = Color(0xFFFFB020)
val Bg = Color(0xFF0D1117)
val Panel = Color(0xFF161B22)
val Panel2 = Color(0xFF262C36)
val Dim = Color(0xFF9AA4B2)

fun isTv(ctx: Context): Boolean {
    val ui = ctx.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    return ui?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        !ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
}

@Composable
fun KinoTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent, onPrimary = Color.Black, secondary = Accent,
            background = Bg, onBackground = Color.White,
            surface = Panel, onSurface = Color.White, surfaceVariant = Panel2
        ),
        content = content
    )
}

/** Кликабельный блок с подсветкой при фокусе пульта (D-pad). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun FocusBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(10.dp),
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, tween(120), label = "focusScale")
    Box(
        modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape)
            .then(if (focused) Modifier.border(3.dp, Accent, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) { content() }
}

@Composable
fun Pill(
    text: String, selected: Boolean = false, icon: ImageVector? = null,
    modifier: Modifier = Modifier, fill: Boolean = false, onClick: () -> Unit
) {
    val fg = if (selected) Color.Black else Color.White
    FocusBox(modifier, shape = RoundedCornerShape(50), onClick = onClick) {
        Row(
            (if (fill) Modifier.fillMaxWidth() else Modifier)
                .background(if (selected) Accent else Panel2).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
        ) {
            if (icon != null) Icon(icon, null, tint = fg, modifier = Modifier.size(18.dp))
            Text(
                text, color = fg, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ActionButton(text: String, icon: ImageVector? = null, primary: Boolean = false, onClick: () -> Unit) {
    val fg = if (primary) Color.Black else Color.White
    FocusBox(shape = RoundedCornerShape(12.dp), onClick = onClick) {
        Row(
            Modifier.background(if (primary) Accent else Panel2).padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (icon != null) Icon(icon, null, tint = fg)
            Text(text, color = fg, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
    }
}

@Composable
fun Tag(text: String, bg: Color = Panel2, fg: Color = Color.White) {
    Text(
        text, color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        modifier = Modifier.background(bg, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
fun SectionTitle(text: String) {
    Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 6.dp))
}

@Composable
fun Loader() {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = Accent)
    }
}

@Composable
fun ErrorBox(msg: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(msg, color = Dim)
        ActionButton("Повторить", primary = true, onClick = onRetry)
    }
}

@Composable
fun PosterCard(m: Movie, modifier: Modifier = Modifier, progress: Float? = null, onClick: () -> Unit) {
    FocusBox(modifier, onClick = onClick) {
        Column(Modifier.background(Panel)) {
            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
                AsyncImage(
                    model = m.poster, contentDescription = m.title, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().background(Panel2)
                )
                if (m.badge.isNotBlank()) {
                    Text(
                        m.badge.take(14), color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                            .background(Accent, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                if (progress != null && progress > 0f) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp),
                        color = Accent, trackColor = Color.Black.copy(alpha = 0.55f)
                    )
                }
            }
            Text(
                m.title, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }
    }
}
