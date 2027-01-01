package com.shieldstream.tv.data.repository

/** Nombres españoles estables para los IDs de género que devuelve TMDB. */
internal object TmdbGenreNames {
    private val names = mapOf(
        12 to "Aventura", 14 to "Fantasía", 16 to "Animación", 18 to "Drama",
        27 to "Terror", 28 to "Acción", 35 to "Comedia", 36 to "Historia",
        37 to "Western", 53 to "Suspense", 80 to "Crimen", 99 to "Documental",
        878 to "Ciencia ficción", 9648 to "Misterio", 10402 to "Música",
        10749 to "Romance", 10751 to "Familia", 10752 to "Bélica",
        10759 to "Acción", 10762 to "Infantil", 10763 to "Noticias",
        10764 to "Reality", 10765 to "Ciencia ficción", 10766 to "Drama",
        10767 to "Talk show", 10768 to "Bélica", 10770 to "Película de TV",
    )

    fun resolve(ids: List<Int>): List<String> = ids.mapNotNull(names::get).distinct()
}
