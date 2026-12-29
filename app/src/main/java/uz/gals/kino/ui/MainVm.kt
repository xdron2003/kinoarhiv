package uz.gals.kino.ui

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import uz.gals.kino.data.*

/** Постраничная загрузка с защитой от гонок (gen) и бесконечных повторов при ошибке. */
class Pager(private val scope: CoroutineScope, private val load: suspend (Int) -> List<Movie>) {
    val items = mutableStateListOf<Movie>()
    var loading by mutableStateOf(false)
        private set
    var end by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var page = 0
    private var gen = 0

    fun clear() {
        gen++; items.clear(); page = 0; end = false; error = null; loading = false
    }

    fun reset() { clear(); loadMore() }
    fun retry() { error = null; loadMore() }

    fun loadMore() {
        if (loading || end || error != null) return
        loading = true
        val g = gen
        val p = page + 1
        scope.launch {
            try {
                val r = load(p)
                if (g != gen) return@launch
                val seen = items.map { it.url }.toHashSet()
                val fresh = r.filter { seen.add(it.url) }
                if (fresh.isEmpty()) end = true else { items.addAll(fresh); page = p }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (g == gen) error = e.message ?: "Ошибка сети"
            } finally {
                if (g == gen) loading = false
            }
        }
    }
}

class MainVm : ViewModel() {
    var tab by mutableIntStateOf(0)
    var tick by mutableIntStateOf(0)           // растёт при возврате из плеера
    val stack = mutableStateListOf<Movie>()    // открытые карточки фильмов

    val favorites = mutableStateListOf<Movie>().also { it.addAll(Prefs.favorites()) }
    val history = mutableStateListOf<HistoryItem>().also { it.addAll(Prefs.history()) }

    var category by mutableStateOf(CATEGORIES[0])
    val home = Pager(viewModelScope) { p -> Repo.listing(category.path, p) }

    var query by mutableStateOf("")
    private var searchedQuery = ""
    val search = Pager(viewModelScope) { p -> Repo.search(query.trim(), p) }

    val homeGrid = LazyGridState()
    val searchGrid = LazyGridState()
    val favGrid = LazyGridState()

    var channels by mutableStateOf<List<Channel>>(emptyList())
        private set
    var chLoading by mutableStateOf(false)
        private set
    var chError by mutableStateOf<String?>(null)
        private set

    fun runSearch() {
        val q = query.trim()
        if (q == searchedQuery) return
        searchedQuery = q
        if (q.length < 2) search.clear() else search.reset()
    }

    /** Открыть карточку (повторный быстрый тап по той же карточке игнорируется). */
    fun open(m: Movie) {
        if (stack.lastOrNull()?.url != m.url) stack.add(m)
    }

    /** Шаг «Назад» внутри приложения. true — обработано, false — выходить из приложения. */
    fun back(): Boolean {
        if (stack.isNotEmpty()) { stack.removeAt(stack.lastIndex); return true }
        if (tab != 0) { tab = 0; return true }
        return false
    }

    fun isFav(m: Movie) = favorites.any { it.url == m.url }
    fun toggleFav(m: Movie) {
        val i = favorites.indexOfFirst { it.url == m.url }
        if (i >= 0) favorites.removeAt(i) else favorites.add(0, m)
        Prefs.saveFavorites(favorites.toList())
    }

    fun refresh() {
        history.clear(); history.addAll(Prefs.history()); tick++
    }

    fun loadChannels(force: Boolean = false) {
        if (chLoading || (!force && channels.isNotEmpty())) return
        chLoading = true; chError = null
        viewModelScope.launch {
            try {
                channels = Repo.channels()
            } catch (e: Exception) {
                chError = e.message ?: "Не удалось загрузить плейлист"
                val c = Repo.cachedChannels()
                if (c.isNotEmpty()) channels = c
            } finally {
                chLoading = false
            }
        }
    }

    fun applySettings() {
        Repo.clearCache()
        home.reset(); search.clear(); searchedQuery = ""
        loadChannels(force = true)
    }
}
