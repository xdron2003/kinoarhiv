package uz.gals.kino.data

data class Movie(
    val title: String,
    val url: String,
    val poster: String = "",
    val badge: String = "",
    val genres: String = ""
)

data class Episode(val title: String, val url: String)
data class Season(val title: String, val episodes: List<Episode>)

data class Details(
    val movie: Movie,
    val info: List<Pair<String, String>>,
    val rating: String,
    val description: String,
    val screenshots: List<String>,
    val seasons: List<Season>,
    val downloadUrl: String?
)

data class Channel(val name: String, val logo: String, val group: String, val url: String)

data class HistoryItem(
    val movie: Movie,
    val title: String,
    val videoUrl: String,
    val positionMs: Long,
    val durationMs: Long,
    val time: Long
) {
    val fraction: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

data class Cat(val title: String, val path: String)

val CATEGORIES = listOf(
    Cat("Новинки", ""), Cat("Сериалы", "/serial"), Cat("Боевик", "/action_war"),
    Cat("Драма", "/drama"), Cat("Комедии", "/comedy"), Cat("Триллеры", "/thriller"),
    Cat("Фантастика", "/fantastic"), Cat("Фэнтези", "/fantasy"), Cat("Ужасы", "/horror"),
    Cat("Криминал", "/criminal"), Cat("Детектив", "/detective"), Cat("Мелодрама", "/melodrama"),
    Cat("Приключения", "/adventures"), Cat("Азиатские", "/aziat"), Cat("Аниме", "/anime"),
    Cat("Мультфильмы", "/cartoon"), Cat("Семейные", "/family"), Cat("Документальные", "/documentals"),
    Cat("Исторические", "/history"), Cat("Военные", "/war"), Cat("Вестерн", "/vestern"),
    Cat("Индийские", "/india"), Cat("Спорт", "/sport"), Cat("ТВ-Шоу", "/tv_show"),
    Cat("Концерты", "/konzerti"), Cat("3D", "/3d"), Cat("HD-BD", "/hd-bd")
)
