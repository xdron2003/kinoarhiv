package uz.gals.kino.ui

import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import uz.gals.kino.PlayerActivity
import uz.gals.kino.data.*
import uz.gals.kino.openExternal

// =================================================================== сетка с подгрузкой
@Composable
fun PagedGrid(
    pager: Pager, state: LazyGridState, tv: Boolean, onOpen: (Movie) -> Unit,
    header: LazyGridScope.() -> Unit = {}
) {
    val near by remember {
        derivedStateOf {
            val l = state.layoutInfo
            val last = l.visibleItemsInfo.lastOrNull()?.index ?: 0
            l.totalItemsCount > 0 && last >= l.totalItemsCount - 12
        }
    }
    LaunchedEffect(near, pager.items.size, pager.loading) { if (near) pager.loadMore() }

    val scope = rememberCoroutineScope()
    val scrolled by remember { derivedStateOf { state.firstVisibleItemIndex > 0 } }
    androidx.activity.compose.BackHandler(enabled = scrolled) { scope.launch { state.scrollToItem(0) } }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (tv) 168.dp else 112.dp),
        state = state,
        contentPadding = PaddingValues(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            val dir = when (e.nativeKeyEvent.keyCode) { 92 -> -1; 93 -> 1; else -> 0 }
            if (dir != 0 && e.nativeKeyEvent.action == 0) scope.launch {
                state.animateScrollBy(dir * state.layoutInfo.viewportSize.height * 0.9f)
            }
            dir != 0
        }
    ) {
        header()
        items(pager.items, key = { it.url }, contentType = { "poster" }) { m -> PosterCard(m, onClick = { onOpen(m) }) }
        if (pager.items.size > 20) item(span = { GridItemSpan(maxLineSpan) }) {
            Pill("Наверх") { scope.launch { state.scrollToItem(0) } }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            when {
                pager.loading -> Loader()
                pager.error != null -> ErrorBox(pager.error ?: "", onRetry = { pager.retry() })
                pager.items.isEmpty() && pager.end ->
                    Text("Ничего не найдено", color = Dim, modifier = Modifier.padding(24.dp))
            }
        }
    }
}

// =================================================================== главная
@Composable
fun HomeScreen(vm: MainVm, tv: Boolean, onOpen: (Movie) -> Unit) {
    val pager = vm.home
    LaunchedEffect(Unit) { if (pager.items.isEmpty() && !pager.loading && !pager.end) pager.reset() }

    val fresh = remember { mutableStateListOf<Movie>() }
    LaunchedEffect(vm.history) {
        fresh.clear()
        vm.history.take(10).forEach { h ->
            runCatching {
                val n = uz.gals.kino.data.Repo.details(h.movie.url).seasons.sumOf { it.episodes.size }
                val old = Prefs.episodes(h.movie.url)
                if (old == 0) Prefs.setEpisodes(h.movie.url, n) else if (n > old) fresh.add(h.movie)
            }
        }
    }

    PagedGrid(pager, vm.homeGrid, tv, onOpen, header = {
        if (fresh.isNotEmpty() && vm.category.path.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    SectionTitle("Новые серии")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(4.dp)) {
                        items(fresh, key = { it.url }) { m ->
                            PosterCard(m, Modifier.width(if (tv) 150.dp else 110.dp), onClick = { onOpen(m) })
                        }
                    }
                }
            }
        }
        if (vm.history.isNotEmpty() && vm.category.path.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    SectionTitle("Продолжить просмотр")
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(vertical = 4.dp, horizontal = 4.dp)
                    ) {
                        items(vm.history, key = { it.movie.url }) { h ->
                            PosterCard(
                                h.movie, Modifier.width(if (tv) 150.dp else 110.dp),
                                progress = h.fraction, onClick = { onOpen(h.movie) }
                            )
                        }
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp)
            ) {
                items(CATEGORIES) { c ->
                    Pill(c.title, selected = c == vm.category) {
                        if (c != vm.category) {
                            vm.category = c
                            vm.homeGrid.requestScrollToItem(0)
                            pager.reset()
                        }
                    }
                }
            }
        }
    })
}

// =================================================================== поиск
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SearchScreen(vm: MainVm, tv: Boolean, onOpen: (Movie) -> Unit) {
    val ctx = LocalContext.current
    val kb = LocalSoftwareKeyboardController.current
    LaunchedEffect(vm.query) { delay(500); vm.runSearch() }
    LaunchedEffect(uz.gals.kino.RemoteServer.query.value) {
        val q = uz.gals.kino.RemoteServer.query.value
        if (q.isNotEmpty()) { vm.query = q; uz.gals.kino.RemoteServer.query.value = "" }
    }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val voice = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { r ->
        r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            ?.let { vm.query = it; vm.runSearch() }
    }

    Column(Modifier.fillMaxSize()) {
        var typing by rememberSaveable { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
            Pill(if (typing) "Убрать строку" else "Набрать название", icon = Icons.Filled.Search) { typing = !typing }
        }
        if (typing) OutlinedTextField(
            value = vm.query,
            onValueChange = { vm.query = it },
            modifier = Modifier.fillMaxWidth().padding(12.dp).onPreInterceptKeyBeforeSoftKeyboard { e ->
                if (e.key == androidx.compose.ui.input.key.Key.Back) {
                    if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) { kb?.hide(); focus.clearFocus() }
                    true
                } else false
            },
            singleLine = true,
            placeholder = { Text("Название фильма или сериала…") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (vm.query.isNotEmpty()) IconButton(onClick = { vm.query = "" }) { Icon(Icons.Filled.Close, "Очистить") }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { vm.runSearch(); kb?.hide(); focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) })
        )
        Box(Modifier.padding(horizontal = 12.dp)) {
            Pill("Сказать голосом", icon = Icons.Filled.Search) {
                val i = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                try { voice.launch(i) } catch (e: android.content.ActivityNotFoundException) {
                    Toast.makeText(ctx, "Голосовой ввод на устройстве не найден", Toast.LENGTH_SHORT).show()
                }
            }
        }
        if (vm.query.trim().length < 2) {
            Text("Введите минимум 2 буквы — поиск идёт по всей базе сайта", color = Dim, modifier = Modifier.padding(16.dp))
        } else {
            PagedGrid(vm.search, vm.searchGrid, tv, onOpen)
        }
    }
}

// =================================================================== избранное
@Composable
fun FavoritesScreen(vm: MainVm, tv: Boolean, onOpen: (Movie) -> Unit) {
    if (vm.favorites.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Пока пусто. Нажмите ♥ на странице фильма", color = Dim)
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (tv) 168.dp else 112.dp),
        state = vm.favGrid,
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(vm.favorites, key = { it.url }, contentType = { "poster" }) { m -> PosterCard(m, onClick = { onOpen(m) }) }
    }
}

// =================================================================== IPTV
@Composable
fun LiveScreen(vm: MainVm, tv: Boolean) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { vm.loadChannels() }
    var group by rememberSaveable { mutableStateOf("Все") }
    var q by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(vm.channels.isNotEmpty()) {
        if (tv && vm.channels.isNotEmpty()) { delay(300); runCatching { first.requestFocus() } }
    }
    val groups = remember(vm.channels) { listOf("Все", "★ Избранные") + vm.channels.map { it.group }.distinct() }
    LaunchedEffect(vm.channels) { uz.gals.kino.Logos.load(vm.channels.map { it.name }) }
    var favs by remember { mutableStateOf(Prefs.favChannels()) }
    val list = remember(vm.channels, group, q, favs) {
        vm.channels.filter { (group == "Все" || it.group == group || group == "★ Избранные" && it.url in favs) && it.name.contains(q.trim(), ignoreCase = true) }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (searching) OutlinedTextField(
                value = q, onValueChange = { q = it }, singleLine = true,
                modifier = Modifier.weight(1f),
                placeholder = { Text("Поиск канала") },
                leadingIcon = { Icon(Icons.Filled.Search, null) }
            ) else Spacer(Modifier.weight(1f))
            Pill("Поиск", icon = Icons.Filled.Search) { searching = !searching; if (!searching) q = "" }
            Pill("Обновить", icon = Icons.Filled.Refresh) { vm.loadChannels(force = true) }
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
        ) { items(groups) { g -> Pill(g, selected = g == group) { group = g } } }

        when {
            vm.chLoading && vm.channels.isEmpty() -> Loader()
            vm.channels.isEmpty() -> ErrorBox(
                (vm.chError ?: "Каналы не найдены") +
                    "\nЭфир работает только в сети провайдера", onRetry = { vm.loadChannels(force = true) }
            )
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(if (tv) 190.dp else 140.dp),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(list, key = { it.url }) { ch ->
                    Box(if (ch.url == list.firstOrNull()?.url) Modifier.focusRequester(first) else Modifier) {
                    FocusBox(onLongClick = {
                        favs = Prefs.toggleChannel(ch.url)
                        Toast.makeText(ctx, if (ch.url in favs) "Канал в избранном" else "Убран из избранного", Toast.LENGTH_SHORT).show()
                    }, onClick = {
                        PlayerActivity.start(
                            ctx, list.map { it.url }, list.map { it.name }, list.indexOf(ch), true, null
                        )
                    }) {
                        Column(Modifier.background(Panel)) {
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color(0xFF1F2530)),
                                contentAlignment = Alignment.Center
                            ) {
                                var broken by remember(ch.url) { mutableStateOf(false) }
                                AsyncImage(
                                    model = if (ch.logo.isEmpty() || broken) uz.gals.kino.Logos.find(ch.name) else ch.logo,
                                    onError = { broken = true }, contentDescription = ch.name, contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize().padding(14.dp)
                                )
                            }
                            Text(
                                ch.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }
                    }
                }
            }
        }
    }
}

// =================================================================== настройки
@Composable
fun SettingsScreen(vm: MainVm) {
    val ctx = LocalContext.current
    var site by remember { mutableStateOf(Prefs.site) }
    var list by remember { mutableStateOf(Prefs.playlist) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Настройки", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        var edit_site by remember { mutableStateOf(false) }
        if (edit_site) OutlinedTextField(site, { site = it }, label = { Text("Адрес сайта с фильмами") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        else Pill("Адрес сайта с фильмами: " + site) { edit_site = true }
        var edit_list by remember { mutableStateOf(false) }
        if (edit_list) OutlinedTextField(list, { list = it }, label = { Text("Плейлист IPTV (m3u)") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        else Pill("Плейлист IPTV (m3u): " + list) { edit_list = true }
        val url = remember { uz.gals.kino.RemoteServer.address() }
        if (url != null) {
            Text("С телефона (тот же Wi-Fi): $url")
            val qr = remember(url) {
                val m = com.google.zxing.qrcode.QRCodeWriter().encode(url, com.google.zxing.BarcodeFormat.QR_CODE, 320, 320)
                android.graphics.Bitmap.createBitmap(320, 320, android.graphics.Bitmap.Config.RGB_565).apply {
                    for (x in 0 until 320) for (y in 0 until 320) setPixel(x, y, if (m.get(x, y)) -16777216 else -1)
                }.asImageBitmap()
            }
            androidx.compose.foundation.Image(qr, "QR", Modifier.size(160.dp))
        }
        var sync by remember { mutableStateOf(Prefs.sync) }
        Pill(if (sync) "Синхронизация: вкл" else "Синхронизация: выкл", selected = sync) { sync = !sync; Prefs.sync = sync }
        val pick = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.GetContent()
        ) { uri ->
            val t = uri?.let { runCatching { ctx.contentResolver.openInputStream(it)?.bufferedReader()?.use { r -> r.readText() } }.getOrNull() }
            if (t != null && t.contains("#EXTINF")) {
                uz.gals.kino.RemoteServer.file.writeText(t)
                Prefs.playlist = uz.gals.kino.RemoteServer.LOCAL; Prefs.m3uCache = ""; list = Prefs.playlist
                Toast.makeText(ctx, "Плейлист загружен, нажмите «Обновить» на ТВ", Toast.LENGTH_LONG).show()
            } else if (uri != null) Toast.makeText(ctx, "Это не m3u", Toast.LENGTH_SHORT).show()
        }
        Pill("Выбрать файл m3u") {
            try { pick.launch("*/*") } catch (e: android.content.ActivityNotFoundException) {
                Toast.makeText(ctx, "Проводника нет, отправьте файл с телефона", Toast.LENGTH_LONG).show()
            }
        }
        var logos by remember { mutableStateOf(Prefs.netLogos) }
        Pill(if (logos) "Логотипы из интернета: вкл" else "Логотипы из интернета: выкл", selected = logos) {
            logos = !logos; Prefs.netLogos = logos
        }
        Text("Плеер по умолчанию", fontWeight = FontWeight.SemiBold)
        var engine by remember { mutableStateOf(Prefs.engine) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill("ExoPlayer + авто-VLC", selected = engine == "exo") { engine = "exo"; Prefs.engine = "exo" }
            Pill("Всегда VLC", selected = engine == "vlc") { engine = "vlc"; Prefs.engine = "vlc" }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActionButton("Сохранить", Icons.Filled.Check, primary = true) {
                Prefs.site = site; Prefs.playlist = list
                vm.applySettings()
                Toast.makeText(ctx, "Сохранено", Toast.LENGTH_SHORT).show()
            }
            ActionButton("По умолчанию") {
                site = Prefs.DEFAULT_SITE; list = Prefs.DEFAULT_PLAYLIST
            }
        }
        ActionButton("Очистить историю просмотра", Icons.Filled.Delete) {
            Prefs.clearHistory(); vm.refresh()
            Toast.makeText(ctx, "История очищена", Toast.LENGTH_SHORT).show()
        }
        Text(
            "Кино Архив 1.5 Т • два встроенных плеера. ExoPlayer запускается первым, а если файл ему не по силам " +
                "(H.265, AC3, DTS…), приложение само переключается на встроенный VLC и запоминает это для тайтла.",
            color = Dim, fontSize = 13.sp
        )
    }
}

// =================================================================== карточка фильма
@Composable
fun DetailsScreen(vm: MainVm, movie: Movie, tv: Boolean, onBack: () -> Unit) {
    var state by remember(movie.url) { mutableStateOf<Result<Details>?>(null) }
    var attempt by remember(movie.url) { mutableIntStateOf(0) }
    LaunchedEffect(movie.url, attempt) {
        state = null
        state = runCatching { Repo.details(movie.url) }
    }
    Column(Modifier.fillMaxSize().background(Bg)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FocusBox(shape = CircleShape, onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад", Modifier.padding(10.dp))
            }
            Text(
                movie.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontSize = 18.sp, fontWeight = FontWeight.SemiBold
            )
            val fav = vm.isFav(movie)
            FocusBox(shape = CircleShape, onClick = { vm.toggleFav(movie) }) {
                Icon(
                    if (fav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "Избранное",
                    Modifier.padding(10.dp), tint = if (fav) Accent else Color.White
                )
            }
        }
        val s = state
        when {
            s == null -> Loader()
            s.isFailure -> ErrorBox(s.exceptionOrNull()?.message ?: "Ошибка загрузки", onRetry = { attempt++ })
            else -> DetailsBody(vm, s.getOrThrow(), tv)
        }
    }
}

private fun fmtTime(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailsBody(vm: MainVm, d: Details, tv: Boolean) {
    val ctx = LocalContext.current
    val tick = vm.tick
    LaunchedEffect(d.movie.url) {
        val n = d.seasons.sumOf { it.episodes.size }
        if (n > 0) Prefs.setEpisodes(d.movie.url, n)
    }
    val hist = remember(tick, d.movie.url) { Prefs.history().firstOrNull { it.movie.url == d.movie.url } }

    var foundS = -1
    var foundE = -1
    if (hist != null) d.seasons.forEachIndexed { si, s ->
        s.episodes.forEachIndexed { ei, e -> if (e.url == hist.videoUrl) { foundS = si; foundE = ei } }
    }
    var sel by remember(d) { mutableIntStateOf(maxOf(foundS, 0)) }
    val series = d.seasons.sumOf { it.episodes.size } > 1
    val cur = d.seasons.getOrNull(sel)

    fun play(si: Int, ei: Int) {
        val s = d.seasons[si]
        val titles = s.episodes.map { e ->
            when {
                !series -> d.movie.title
                d.seasons.size > 1 -> "${d.movie.title} • ${s.title} • ${e.title}"
                else -> "${d.movie.title} • ${e.title}"
            }
        }
        PlayerActivity.start(ctx, s.episodes.map { it.url }, titles, ei, false, d.movie)
    }

    // что делает главная кнопка
    var ts = 0
    var te = 0
    var label = "Смотреть"
    if (hist != null && foundS >= 0) {
        ts = foundS; te = foundE
        if (hist.fraction >= 0.92f) {
            val s = d.seasons[ts]
            if (te + 1 < s.episodes.size) { te++; label = "Следующая: ${s.episodes[te].title}" }
            else label = "Смотреть снова"
        } else {
            label = "Продолжить" + (if (series) " • ${d.seasons[ts].episodes[te].title}" else "") +
                " (${fmtTime(hist.positionMs)})"
        }
    } else if (series) {
        label = "Смотреть • " + (d.seasons.firstOrNull()?.episodes?.firstOrNull()?.title ?: "")
    }
    val primaryUrl = d.seasons.getOrNull(ts)?.episodes?.getOrNull(te)?.url

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                AsyncImage(
                    d.movie.poster, d.movie.title,
                    Modifier.width(if (tv) 220.dp else 120.dp).aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(12.dp)).background(Panel2),
                    contentScale = ContentScale.Crop
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(d.movie.title, fontSize = if (tv) 28.sp else 20.sp, fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (d.rating.isNotBlank()) Tag("★ ${d.rating}", Accent, Color.Black)
                        if (d.movie.badge.isNotBlank()) Tag(d.movie.badge)
                    }
                    d.info.forEach { (k, v) ->
                        Text(
                            buildAnnotatedString {
                                withStyle(SpanStyle(color = Dim)) { append("$k: ") }
                                append(v)
                            },
                            fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        if (d.description.isNotBlank()) item { Text(d.description, fontSize = 14.sp, lineHeight = 20.sp) }

        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (primaryUrl != null) {
                    ActionButton(label, Icons.Filled.PlayArrow, primary = true) { play(ts, te) }
                    ActionButton("В VLC", Icons.Filled.OpenInNew) { openExternal(ctx, primaryUrl, d.movie.title) }
                }
                d.downloadUrl?.let { u ->
                    ActionButton("Оригинал (mkv)", Icons.Filled.Movie) {
                        PlayerActivity.start(ctx, listOf(u), listOf(d.movie.title), 0, false, d.movie)
                    }
                }
            }
        }
        if (d.seasons.isEmpty()) item {
            Text("На странице не найдено видео. Возможно, оно ещё не загружено.", color = Dim)
        }
        if (d.seasons.size > 1) item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                d.seasons.forEachIndexed { i, s -> Pill(s.title, selected = i == sel) { sel = i } }
            }
        }
        if (series && cur != null) {
            item(key = "ep_title") { SectionTitle("Серии") }
            val cols = if (tv) 6 else 3
            val rows = cur.episodes.chunked(cols)
            itemsIndexed(rows, key = { i, _ -> "ep_${sel}_$i" }) { ci, row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEachIndexed { j, e ->
                        val ei = ci * cols + j
                        val pr = remember(tick, e.url) { Prefs.progress(e.url) }
                        val watched = pr != null && pr.second > 0 && pr.first >= pr.second * 0.9
                        val mark = when {
                            watched -> "✓ "
                            pr != null && pr.first > 10_000 -> "◐ "
                            else -> ""
                        }
                        Pill(mark + e.title, modifier = Modifier.weight(1f), fill = true) { play(sel, ei) }
                    }
                    repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        if (d.screenshots.isNotEmpty()) item {
            Column {
                SectionTitle("Кадры")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(d.screenshots) { u ->
                        AsyncImage(
                            u, null,
                            Modifier.height(if (tv) 180.dp else 110.dp).aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(8.dp)).background(Panel2),
                            contentScale = ContentScale.Crop
                        )
                    }
                }
            }
        }
    }
}
