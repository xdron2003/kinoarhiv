package uz.gals.kino.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class TabItem(val title: String, val icon: ImageVector)

private val TABS = listOf(
    TabItem("Главная", Icons.Filled.Home),
    TabItem("Поиск", Icons.Filled.Search),
    TabItem("ТВ", Icons.Filled.LiveTv),
    TabItem("Избранное", Icons.Filled.Favorite),
    TabItem("Ещё", Icons.Filled.Settings)
)

@Composable
fun App(vm: MainVm) {
    val ctx = LocalContext.current
    val tv = remember { isTv(ctx) }
    // Читаем вершину стека ОДИН раз: дальше все решения принимаются по этому снимку,
    // поэтому пустой стек посреди перерисовки больше не может привести к падению.
    val top = vm.stack.lastOrNull()

    // Включён только когда есть куда возвращаться внутри приложения.
    // Иначе системный «Назад» / жест просто закрывает приложение штатным способом.
    LaunchedEffect(uz.gals.kino.RemoteServer.query.value) {
        if (uz.gals.kino.RemoteServer.query.value.isNotEmpty()) vm.tab = 1
    }
    LaunchedEffect(uz.gals.kino.Sync.changed.value) { vm.refresh() }
    BackHandler(enabled = top != null || vm.tab != 0) { vm.back() }

    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Scaffold(
            containerColor = Bg,
            bottomBar = {
                AnimatedVisibility(
                    visible = !tv && top == null,
                    enter = fadeIn(tween(150)),
                    exit = fadeOut(tween(100))
                ) {
                    NavigationBar(containerColor = Panel) {
                        TABS.forEachIndexed { i, t ->
                            NavigationBarItem(
                                selected = vm.tab == i,
                                onClick = { vm.tab = i },
                                icon = { Icon(t.icon, null) },
                                label = { Text(t.title, fontSize = 11.sp, maxLines = 1) },
                                colors = NavigationBarItemDefaults.colors(
                                    indicatorColor = Accent.copy(alpha = 0.25f),
                                    selectedIconColor = Accent, selectedTextColor = Accent,
                                    unselectedIconColor = Dim, unselectedTextColor = Dim
                                )
                            )
                        }
                    }
                }
            }
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize().background(Bg)) {
                Crossfade(targetState = top, animationSpec = tween(200), label = "screen") { movie ->
                    if (movie != null) DetailsScreen(vm, movie, tv, onBack = { vm.back() })
                    else MainContent(vm, tv)
                }
            }
        }
    }
}

@Composable
private fun MainContent(vm: MainVm, tv: Boolean) {
    Column(Modifier.fillMaxSize()) {
        if (tv) {
            Row(
                Modifier.fillMaxWidth().background(Panel).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Кино Архив", color = Accent, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Spacer(Modifier.width(12.dp))
                TABS.forEachIndexed { i, t -> Pill(t.title, vm.tab == i, t.icon) { vm.tab = i } }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Crossfade(targetState = vm.tab, animationSpec = tween(150), label = "tab") { tab ->
                when (tab) {
                    0 -> HomeScreen(vm, tv, vm::open)
                    1 -> SearchScreen(vm, tv, vm::open)
                    2 -> LiveScreen(vm, tv)
                    3 -> FavoritesScreen(vm, tv, vm::open)
                    else -> SettingsScreen(vm)
                }
            }
        }
    }
}
