package com.shieldstream.tv.data.repository

import com.shieldstream.tv.model.Lang
import com.shieldstream.tv.model.tr
import android.content.Context
import com.shieldstream.tv.model.CatalogItem
import com.shieldstream.tv.model.CatalogRow
import com.shieldstream.tv.model.Category
import com.shieldstream.tv.model.FeaturedBadge
import com.shieldstream.tv.model.FeaturedItem
import com.shieldstream.tv.model.HomeFilter
import com.shieldstream.tv.model.MediaType
import com.shieldstream.tv.model.WatchPlatform
import com.shieldstream.tv.model.WatchPlatformCatalog
import com.shieldstream.tv.domain.WatchPlatformRepository
import com.shieldstream.tv.network.api.TmdbApi
import com.shieldstream.tv.data.security.TokenStore
import com.shieldstream.tv.network.dto.TmdbContentRatingsDto
import com.shieldstream.tv.network.dto.TmdbImagesDto
import com.shieldstream.tv.network.dto.TmdbMovieDto
import com.shieldstream.tv.network.dto.TmdbReleaseDatesDto
import com.shieldstream.tv.network.dto.TmdbSearchResultDto
import com.shieldstream.tv.network.dto.TmdbTvDto
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.random.Random
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Portada grande (destacados de la semana) y pantallas de categoría del Inicio.
 * Separado de CatalogRepositoryImpl para no engordarlo; este delega aquí.
 */
@Singleton
class HomeExtrasSource @Inject constructor(
    private val tmdb: TmdbApi,
    @ApplicationContext context: Context,
    private val store: TokenStore,
) : WatchPlatformRepository {
    /** Clave de TMDB de Ajustes (ver CatalogRepositoryImpl). */
    private val key: String get() = store.tmdbKey.orEmpty()
    private val prefs = context.getSharedPreferences("featured", Context.MODE_PRIVATE)
    private val keywordIds = ConcurrentHashMap<String, Int>()
    private val watchPlatformCache = ConcurrentHashMap<String, List<WatchPlatform>>()

    override suspend fun getPlatforms(region: String): List<WatchPlatform> = withContext(Dispatchers.IO) {
        if (key.isBlank()) return@withContext emptyList()
        watchPlatformCache[region]?.let { return@withContext it }
        val (movieProviders, tvProviders) = coroutineScope {
            val movies = async { tmdb.movieWatchProviders(key, region).results }
            val shows = async { tmdb.tvWatchProviders(key, region).results }
            movies.await() to shows.await()
        }
        val movieIds = movieProviders.mapTo(mutableSetOf()) { it.provider_id }
        val tvIds = tvProviders.mapTo(mutableSetOf()) { it.provider_id }
        val platforms = (movieProviders + tvProviders)
            .filter { it.provider_id > 0 && it.provider_name.isNotBlank() }
            .distinctBy { it.provider_id }
            .sortedWith(compareBy({ it.display_priority }, { it.provider_name.lowercase(Locale.ROOT) }))
            .map {
                WatchPlatform(
                    it.provider_id,
                    it.provider_name,
                    it.logo_path?.let { path -> "$IMG/w92$path" },
                    hasMovies = it.provider_id in movieIds,
                    hasTv = it.provider_id in tvIds,
                )
            }
        watchPlatformCache[region] = platforms
        platforms
    }

    override suspend fun getPlatformCatalog(platform: WatchPlatform, filter: HomeFilter): WatchPlatformCatalog =
        withContext(Dispatchers.IO) {
            check(key.isNotBlank()) { MISSING_TMDB_KEY }
            val providerParams = mapOf(
                "watch_region" to "ES",
                "with_watch_providers" to platform.id.toString(),
                "with_watch_monetization_types" to "flatrate|free|ads|rent|buy",
                "include_adult" to "false",
            )
            val since = Calendar.getInstance().apply { add(Calendar.YEAR, -2) }.time.let(::isoDate)
            val moviePopular = mapOf("sort_by" to "popularity.desc", "vote_count.gte" to "5")
            val tvPopular = mapOf("sort_by" to "popularity.desc", "first_air_date.lte" to isoDate(Date()), "vote_count.gte" to "3")
            val movieNew = mapOf("region" to "ES", "sort_by" to "primary_release_date.desc", "primary_release_date.gte" to since, "primary_release_date.lte" to isoDate(Date()))
            val tvNew = mapOf("sort_by" to "first_air_date.desc", "first_air_date.gte" to since, "first_air_date.lte" to isoDate(Date()))
            val (movies, shows, newMovies, newShows) = coroutineScope {
                val wantMovies = filter != HomeFilter.TV
                val wantTv = filter != HomeFilter.MOVIES
                val m = async { if (wantMovies) tmdb.discoverMovieQuery(key, providerParams + moviePopular).results.map { it.toPlatformItem() } else emptyList() }
                val t = async { if (wantTv) tmdb.discoverTvQuery(key, providerParams + tvPopular).results.map { it.toPlatformItem() } else emptyList() }
                val mn = async { if (wantMovies) tmdb.discoverMovieQuery(key, providerParams + movieNew).results.map { it.toPlatformItem() } else emptyList() }
                val tn = async { if (wantTv) tmdb.discoverTvQuery(key, providerParams + tvNew).results.map { it.toPlatformItem() } else emptyList() }
                listOf(m.await(), t.await(), mn.await(), tn.await())
            }
            val featured = (movies.take(3) + shows.take(3)).map { item ->
                FeaturedItem(item, FeaturedBadge.PLATFORM, null, item.genres.firstOrNull(), null, null)
            }
            val newest = (newMovies + newShows)
                .distinctBy { it.key }
                .sortedByDescending { it.year ?: 0 }
            val rows = buildList {
                if (newest.isNotEmpty()) add(CatalogRow("platform_${platform.id}_new", tr("Novedades", "New releases"), newest))
                if (movies.isNotEmpty()) {
                    add(CatalogRow("platform_${platform.id}_top_movies", tr("Top 10 películas", "Top 10 movies"), movies.take(10)))
                }
                if (shows.isNotEmpty()) {
                    add(CatalogRow("platform_${platform.id}_top_tv", tr("Top 10 series", "Top 10 TV shows"), shows.take(10)))
                }
                if (movies.size > 10) add(CatalogRow("platform_${platform.id}_movies", tr("Más películas", "More movies"), movies.drop(10)))
                if (shows.size > 10) add(CatalogRow("platform_${platform.id}_tv", tr("Más series", "More TV shows"), shows.drop(10)))
            }
            WatchPlatformCatalog(platform, featured, rows)
        }

    private fun TmdbMovieDto.toPlatformItem() = CatalogItem(
        id = id.toString(), imdbId = null, type = MediaType.MOVIE, title = title, overview = overview,
        posterUrl = poster_path?.let { "$IMG/w342$it" },
        backdropUrl = backdrop_path?.let { "$IMG/w1280$it" },
        year = release_date?.take(4)?.toIntOrNull(), rating = vote_average.toFloat(),
    )

    private fun TmdbTvDto.toPlatformItem() = CatalogItem(
        id = id.toString(), imdbId = null, type = MediaType.TV, title = name, overview = overview,
        posterUrl = poster_path?.let { "$IMG/w342$it" },
        backdropUrl = backdrop_path?.let { "$IMG/w1280$it" },
        year = first_air_date?.take(4)?.toIntOrNull(), rating = vote_average.toFloat(),
    )

    // =====================================================================================
    // Portada grande
    // =====================================================================================

    private data class Pick(val type: MediaType, val id: Int, val badge: FeaturedBadge)

    /**
     * Destacados de la semana. Se eligen el primer día que se abre la app en la semana (lunes a domingo) y
     * se guardan: toda la semana sale lo mismo (con datos frescos: nota, logo…). La semana siguiente, nuevos.
     */
    suspend fun featured(filter: HomeFilter): List<FeaturedItem> {
        // En la portada general las tendencias globales solo aportan películas.
        // Las series llegan exclusivamente de plataformas reconocidas disponibles en España.
        val picks = if (filter == HomeFilter.TV) emptyList()
        else choosePicks(if (filter == HomeFilter.ALL) HomeFilter.MOVIES else filter)
        val tmdbFeatured = coroutineScope {
            picks.map { pick -> async { runCatching { loadFeatured(pick) }.getOrNull() } }.awaitAll().filterNotNull()
        }
        val base = tmdbFeatured + platformFeatured(tmdbFeatured.map { it.item.key }.toSet(), filter)
        return base + extraFeatured(filter, base.map { it.item.key }.toSet())
    }

    private suspend fun extraFeatured(filter: HomeFilter, excludedKeys: Set<String>): List<FeaturedItem> = coroutineScope {
        if (key.isBlank()) return@coroutineScope emptyList()
        val today = isoDate(Date())
        val since = Calendar.getInstance().apply { add(Calendar.MONTH, -12) }.time.let(::isoDate)
        val movieBase = mapOf(
            "region" to "ES",
            "primary_release_date.gte" to "1900-01-01",
            "primary_release_date.lte" to today,
            "include_adult" to "false",
        )
        val wantMovies = filter != HomeFilter.TV
        val wantTv = filter != HomeFilter.MOVIES
        val knownTvProviders = if (wantTv) runCatching {
            getPlatforms("ES").filter { it.hasTv && it.isRecognizedStreamingPlatform() }.map { it.id }.distinct()
        }.getOrDefault(emptyList()) else emptyList()
        val tvBase = mapOf(
            "watch_region" to "ES",
            "with_watch_monetization_types" to "flatrate|free|ads|rent|buy",
            "first_air_date.lte" to today,
            "without_origin_country" to "IN",
            "include_adult" to "false",
        ) + if (knownTvProviders.isNotEmpty()) mapOf("with_watch_providers" to knownTvProviders.joinToString("|")) else emptyMap()
        val newMovies = async {
            if (wantMovies) runCatching {
                tmdb.discoverMovieQuery(key, movieBase + mapOf(
                    "primary_release_date.gte" to since,
                    "sort_by" to "primary_release_date.desc",
                    "page" to "1",
                )).results
            }.getOrDefault(emptyList()) else emptyList()
        }
        val newShows = async {
            if (wantTv && knownTvProviders.isNotEmpty()) runCatching {
                tmdb.discoverTvQuery(key, tvBase + mapOf(
                    "first_air_date.gte" to since,
                    "first_air_date.lte" to today,
                    "sort_by" to "first_air_date.desc",
                    "page" to "1",
                )).results
            }.getOrDefault(emptyList()) else emptyList()
        }
        val randomMovies = async {
            if (wantMovies) runCatching {
                tmdb.discoverMovieQuery(key, movieBase + mapOf(
                    "sort_by" to "popularity.desc",
                    "page" to Random.nextInt(1, 501).toString(),
                )).results
            }.getOrDefault(emptyList()) else emptyList()
        }
        val randomShows = async {
            if (wantTv && knownTvProviders.isNotEmpty()) runCatching {
                tmdb.discoverTvQuery(key, tvBase + mapOf(
                    "sort_by" to "popularity.desc",
                    "page" to Random.nextInt(1, 501).toString(),
                )).results
            }.getOrDefault(emptyList()) else emptyList()
        }
        val newMovieDtos = newMovies.await()
        val newShowDtos = newShows.await()
        val randomShowDtos = randomShows.await()
        val randomMovieDtos = randomMovies.await()
        val candidates = buildList {
            newMovieDtos.filter { it.poster_path != null && it.backdrop_path != null }
                .map { it.toPlatformItem() }.take(4)
                .forEach { add(FeaturedBadge.NEW to it) }
            newShowDtos.filter { it.poster_path != null && it.backdrop_path != null }
                .map { it.toPlatformItem() }.take(4)
                .forEach { add(FeaturedBadge.SERIES_NOW to it) }
            randomShowDtos.filter { it.poster_path != null && it.backdrop_path != null }
                .map { it.toPlatformItem() }.take(4)
                .forEach { add(FeaturedBadge.RISING to it) }
            randomMovieDtos.filter { it.poster_path != null && it.backdrop_path != null }
                .map { it.toPlatformItem() }.take(4)
                .forEach { add(FeaturedBadge.POPULAR to it) }
        }
        candidates.filter { it.second.key !in excludedKeys }
            .distinctBy { it.second.key }
            .map { (badge, item) -> FeaturedItem(item, badge, null, null, null, null) }
    }

    private fun WatchPlatform.isRecognizedStreamingPlatform(): Boolean {
        val provider = name.lowercase(Locale.ROOT)
        return listOf(
            "netflix", "hbo", "max", "disney", "prime video", "amazon",
            "apple tv", "paramount", "skyshowtime", "movistar", "filmin",
            "atresplayer", "crunchyroll", "rakuten", "pluto tv",
        ).any(provider::contains)
    }

    private suspend fun platformFeatured(excludedKeys: Set<String>, filter: HomeFilter): List<FeaturedItem> = withContext(Dispatchers.IO) {
        if (key.isBlank()) return@withContext emptyList()
        val providers = runCatching { getPlatforms("ES") }.getOrDefault(emptyList())
            .filter { it.isRecognizedStreamingPlatform() }
        val movieProviders = if (filter != HomeFilter.TV) providers.filter { it.hasMovies }.map { it.id } else emptyList()
        val tvProviders = if (filter != HomeFilter.MOVIES) providers.filter { it.hasTv }.map { it.id } else emptyList()
        if (movieProviders.isEmpty() && tvProviders.isEmpty()) return@withContext emptyList()

        val (movieDtos, tvDtos) = coroutineScope {
            val movies = async { if (movieProviders.isNotEmpty()) discoverPlatformMovies(movieProviders, excludedKeys) else emptyList() }
            val shows = async { if (tvProviders.isNotEmpty()) discoverPlatformShows(tvProviders, excludedKeys) else emptyList() }
            movies.await() to shows.await()
        }
        val movies = movieDtos.asSequence()
            .filter { it.id > 0 && !it.poster_path.isNullOrBlank() && !it.backdrop_path.isNullOrBlank() }
            .map { it.toPlatformItem() }
            .filter { it.key !in excludedKeys }
            .distinctBy { it.key }
            .shuffled()
            .take(3)
            .map { FeaturedItem(it, FeaturedBadge.PLATFORM, null, null, null, null) }
            .toList()
        val shows = tvDtos.asSequence()
            .filter { it.id > 0 && !it.poster_path.isNullOrBlank() && !it.backdrop_path.isNullOrBlank() }
            .map { it.toPlatformItem() }
            .filter { it.key !in excludedKeys }
            .distinctBy { it.key }
            .shuffled()
            .take(3)
            .map { FeaturedItem(it, FeaturedBadge.PLATFORM, null, null, null, null) }
            .toList()
        movies + shows
    }

    private suspend fun discoverPlatformMovies(providerIds: List<Int>, excludedKeys: Set<String>): List<TmdbMovieDto> {
        val providerParams = mapOf(
            "watch_region" to "ES",
            "with_watch_providers" to providerIds.joinToString("|"),
            "with_watch_monetization_types" to "flatrate|free|ads|rent|buy",
            "include_adult" to "false",
            "sort_by" to "popularity.desc",
            "vote_count.gte" to "10",
        )
        val randomPage = providerParams + ("page" to Random.nextInt(1, 11).toString())
        val randomResults = runCatching { tmdb.discoverMovieQuery(key, randomPage).results }.getOrDefault(emptyList())
        if (randomResults.count {
                !it.poster_path.isNullOrBlank() && !it.backdrop_path.isNullOrBlank() && "MOVIE_${it.id}" !in excludedKeys
            } >= 3
        ) return randomResults
        val firstPage = runCatching {
            tmdb.discoverMovieQuery(key, providerParams + ("page" to "1")).results
        }.getOrDefault(emptyList())
        return (randomResults + firstPage).distinctBy { it.id }
    }

    private suspend fun discoverPlatformShows(providerIds: List<Int>, excludedKeys: Set<String>): List<TmdbTvDto> {
        val providerParams = mapOf(
            "watch_region" to "ES",
            "with_watch_providers" to providerIds.joinToString("|"),
            "with_watch_monetization_types" to "flatrate|free|ads|rent|buy",
            "without_origin_country" to "IN",
            "include_adult" to "false",
            "sort_by" to "popularity.desc",
            "vote_count.gte" to "5",
        )
        val randomPage = providerParams + ("page" to Random.nextInt(1, 11).toString())
        val randomResults = runCatching { tmdb.discoverTvQuery(key, randomPage).results }.getOrDefault(emptyList())
        if (randomResults.count {
                !it.poster_path.isNullOrBlank() && !it.backdrop_path.isNullOrBlank() && "TV_${it.id}" !in excludedKeys
            } >= 3
        ) return randomResults
        val firstPage = runCatching {
            tmdb.discoverTvQuery(key, providerParams + ("page" to "1")).results
        }.getOrDefault(emptyList())
        return (randomResults + firstPage).distinctBy { it.id }
    }

    /**
     * Portada del perfil infantil: lo más popular para niños (películas de animación/familia hasta PG en EE. UU.
     * y series del género Infantil), no las tendencias generales. Sin guardar por semanas: va en la caché del Inicio.
     */
    suspend fun kidsFeatured(filter: HomeFilter): List<FeaturedItem> = coroutineScope {
        val movieParams = mapOf(
            "with_genres" to "16|10751",
            "certification_country" to "US",
            "certification.lte" to "PG",
            "include_adult" to "false",
        )
        val tvParams = mapOf("with_genres" to "10762", "include_adult" to "false")
        val popular = mapOf("sort_by" to "popularity.desc")
        val acclaimed = mapOf("sort_by" to "vote_average.desc", "vote_count.gte" to "300")
        val wantMovies = filter != HomeFilter.TV
        val wantTv = filter != HomeFilter.MOVIES

        val movies = async {
            if (wantMovies) prioritizedMovieResults(movieParams + popular)
            else emptyList<TmdbMovieDto>()
        }
        val shows = async {
            if (wantTv) prioritizedTvResults(tvParams + popular)
            else emptyList<TmdbTvDto>()
        }
        val bestMovies = async {
            if (wantMovies) prioritizedMovieResults(movieParams + acclaimed)
            else emptyList<TmdbMovieDto>()
        }

        val m = movies.await().filter { it.backdrop_path != null }
            .map { Pick(MediaType.MOVIE, it.id, FeaturedBadge.POPULAR) }
        val s = shows.await().filter { it.backdrop_path != null }
            .map { Pick(MediaType.TV, it.id, FeaturedBadge.POPULAR) }
        val best = bestMovies.await().filter { it.backdrop_path != null }
            .map { Pick(MediaType.MOVIE, it.id, FeaturedBadge.ACCLAIMED) }

        val picks = ArrayList<Pick>()
        fun add(p: Pick?, badge: FeaturedBadge) {
            if (p != null && picks.none { it.type == p.type && it.id == p.id }) {
                picks += p.copy(badge = badge)
            }
        }
        fun MutableList<Pick>.next() =
            firstOrNull { p -> picks.none { it.type == p.type && it.id == p.id } }

        val mm = m.toMutableList()
        val ss = s.toMutableList()

        when (filter) {
            HomeFilter.ALL -> {
                add(mm.next(), FeaturedBadge.POPULAR)
                add(ss.next(), FeaturedBadge.SERIES_NOW)
                add(mm.next(), FeaturedBadge.MOVIE_NOW)
                add(best.toMutableList().next(), FeaturedBadge.ACCLAIMED)
                add(ss.next(), FeaturedBadge.RISING)
            }
            HomeFilter.MOVIES -> {
                add(mm.next(), FeaturedBadge.POPULAR)
                add(mm.next(), FeaturedBadge.MOVIE_NOW)
                add(best.toMutableList().next(), FeaturedBadge.ACCLAIMED)
                add(mm.next(), FeaturedBadge.RISING)
            }
            HomeFilter.TV -> {
                add(ss.next(), FeaturedBadge.POPULAR)
                add(ss.next(), FeaturedBadge.SERIES_NOW)
                add(ss.next(), FeaturedBadge.RISING)
            }
        }

        picks.map { pick -> async { runCatching { loadFeatured(pick) }.getOrNull() } }
            .awaitAll().filterNotNull()
    }
    /** Tendencias de la semana (TMDB) → hasta 5 destacados con su "motivo". */
    private suspend fun choosePicks(filter: HomeFilter): List<Pick> {
        val trending = (tmdb.trendingAllWeek(key, 1).results + runCatching { tmdb.trendingAllWeek(key, 2).results }.getOrDefault(emptyList()))
            .filter { it.media_type == "movie" || it.media_type == "tv" }
            .filter { it.backdrop_path != null && it.poster_path != null }
            .filter {
                when (filter) {
                    HomeFilter.ALL -> true
                    HomeFilter.MOVIES -> it.media_type == "movie"
                    HomeFilter.TV -> it.media_type == "tv"
                }
            }
            .distinctBy { it.media_type + it.id }
        val prioritizedTrending = prioritizeTrending(trending)

        if (prioritizedTrending.isEmpty()) return emptyList()

        val today = isoDate(Date())
        val recentLimit = isoDate(Date(System.currentTimeMillis() - 60L * 24 * 3600 * 1000))
        val used = HashSet<String>()
        val picks = ArrayList<Pick>()
        fun add(dto: TmdbSearchResultDto?, badge: FeaturedBadge) {
            if (dto == null || !used.add(dto.media_type + dto.id)) return
            picks += Pick(if (dto.media_type == "tv") MediaType.TV else MediaType.MOVIE, dto.id, badge)
        }
        fun dateOf(d: TmdbSearchResultDto) = (d.release_date ?: d.first_air_date).orEmpty()
        fun unused(predicate: (TmdbSearchResultDto) -> Boolean) =
            prioritizedTrending.firstOrNull { it.media_type + it.id !in used && predicate(it) }
        fun unusedRandom(predicate: (TmdbSearchResultDto) -> Boolean) =
            prioritizedTrending.filter { it.media_type + it.id !in used && predicate(it) }.randomOrNull()

        // 1. Recién llegada: lo más visto de la semana estrenado en los últimos 60 días.
        add(unusedRandom { dateOf(it) in recentLimit..today }, FeaturedBadge.NEW)
        // 2. La más popular: el número 1 de la semana.
        add(unused { true }, FeaturedBadge.POPULAR)
        // 3. Del momento: la serie / película más vista que aún no haya salido.
        when (filter) {
            HomeFilter.ALL -> {
                add(unusedRandom { it.media_type == "tv" }, FeaturedBadge.SERIES_NOW)
                add(unusedRandom { it.media_type == "movie" }, FeaturedBadge.MOVIE_NOW)
            }
            else -> add(unusedRandom { true }, FeaturedBadge.RISING)
        }
        // 4. Aclamada: la mejor nota entre las tendencias con suficientes votos.
        add(
            prioritizedTrending.filter { it.media_type + it.id !in used && it.vote_count >= 300 }.maxByOrNull { it.vote_average },
            FeaturedBadge.ACCLAIMED,
        )
        return picks.take(5)
    }

    private suspend fun loadFeatured(pick: Pick): FeaturedItem? {
        return if (pick.type == MediaType.MOVIE) loadFeaturedMovie(pick) else loadFeaturedSeries(pick)
    }

    private suspend fun loadFeaturedMovie(pick: Pick): FeaturedItem? {
        val d = tmdb.movieDetails(pick.id, key, append = "images,release_dates")
        return FeaturedItem(
            item = CatalogItem(
                id = pick.id.toString(),
                imdbId = d.imdb_id,
                type = MediaType.MOVIE,
                title = d.title,
                overview = d.overview,
                posterUrl = d.poster_path?.let { "$IMG/w342$it" },
                backdropUrl = d.backdrop_path?.let { "$IMG/w1280$it" } ?: return null,
                year = d.release_date?.take(4)?.toIntOrNull(),
                rating = d.vote_average.toFloat(),
                genres = d.genres.map { it.name },
            ),
            badge = pick.badge,
            logoUrl = pickLogo(d.images),
            genre = d.genres.firstOrNull()?.name,
            durationText = d.runtime?.takeIf { it > 0 }?.let { formatRuntime(it) },
            certification = movieCertification(d.release_dates),
        )
    }

    private suspend fun loadFeaturedSeries(pick: Pick): FeaturedItem? {
        val d = tmdb.tvDetails(pick.id, key, append = "images,content_ratings,external_ids")
        val seasons = d.seasons.count { it.season_number > 0 }.takeIf { it > 0 } ?: d.number_of_seasons
        return FeaturedItem(
            item = CatalogItem(
                id = pick.id.toString(),
                imdbId = d.external_ids?.imdb_id,
                type = MediaType.TV,
                title = d.name,
                overview = d.overview,
                posterUrl = d.poster_path?.let { "$IMG/w342$it" },
                backdropUrl = d.backdrop_path?.let { "$IMG/w1280$it" } ?: return null,
                year = d.first_air_date?.take(4)?.toIntOrNull(),
                rating = d.vote_average.toFloat(),
                genres = d.genres.map { it.name },
            ),
            badge = pick.badge,
            logoUrl = pickLogo(d.images),
            genre = d.genres.firstOrNull()?.name,
            durationText = seasons.takeIf { it > 0 }?.let { if (it == 1) tr("1 temporada", "1 season") else tr("$it temporadas", "$it seasons") },
            certification = tvCertification(d.content_ratings),
        )
    }

    private fun readPicks(raw: String?, week: String): List<Pick>? {
        if (raw == null) return null
        val parts = raw.split('|')
        if (parts.size < 2 || parts[0] != week) return null
        return parts.drop(1).mapNotNull { token ->
            val (type, id, badge) = token.split(':').takeIf { it.size == 3 } ?: return@mapNotNull null
            Pick(
                type = runCatching { MediaType.valueOf(type) }.getOrNull() ?: return@mapNotNull null,
                id = id.toIntOrNull() ?: return@mapNotNull null,
                badge = runCatching { FeaturedBadge.valueOf(badge) }.getOrNull() ?: return@mapNotNull null,
            )
        }.takeIf { it.isNotEmpty() }
    }

    private fun writePicks(week: String, picks: List<Pick>) =
        week + "|" + picks.joinToString("|") { "${it.type.name}:${it.id}:${it.badge.name}" }

    /** Año + número de semana (lunes a domingo). */
    private fun weekKey(): String {
        val c = Calendar.getInstance(Locale("es", "ES"))
        c.firstDayOfWeek = Calendar.MONDAY
        c.minimalDaysInFirstWeek = 4
        return "${c.get(Calendar.YEAR)}-W${c.get(Calendar.WEEK_OF_YEAR)}"
    }

    // =====================================================================================
    // Categorías
    // =====================================================================================

    /** Consulta de TMDB discover para películas o series. Las palabras clave se traducen a id al usarlas. */
    private data class Query(
        val genres: String? = null,
        val keyword: String? = null,
        val language: String? = null,
        /** País de origen (ES, KR…): with_origin_country. */
        val country: String? = null,
    )

    private data class Spec(val movie: Query?, val tv: Query?)

    private fun spec(category: Category): Spec = when (category) {
        Category.DRAMAS -> Spec(Query("18"), Query("18"))
        Category.THRILLERS -> Spec(Query("53"), Query("9648")) // series: misterio (TMDB no tiene "thriller" en TV)
        Category.CRIME -> Spec(Query("80"), Query("80"))
        Category.ACTION -> Spec(Query("28"), Query("10759"))
        Category.BOOKS -> Spec(Query(keyword = "based on novel or book"), Query(keyword = "based on novel or book"))
        Category.COMEDY -> Spec(Query("35"), Query("35"))
        Category.HALLOWEEN -> Spec(Query(keyword = "halloween"), Query(keyword = "halloween"))
        Category.REALITY -> Spec(null, Query("10764"))
        Category.FANTASY -> Spec(Query("14"), Query("10765"))
        Category.SCIFI -> Spec(Query("878"), Query("10765"))
        Category.ANIMATION -> Spec(Query("16"), Query("16"))
        Category.ROMANCE -> Spec(Query("10749"), Query(keyword = "romance"))
        Category.FAMILY -> Spec(Query("10751"), Query("10751"))
        Category.ANIME -> Spec(Query("16", language = "ja"), Query("16", language = "ja"))
        Category.DOCUMENTARY -> Spec(Query("99"), Query("99"))
        Category.ASTROLOGY -> Spec(Query(keyword = "astrology"), Query(keyword = "astrology"))
        Category.STANDUP -> Spec(Query(keyword = "stand-up comedy"), Query(keyword = "stand-up comedy"))
        Category.MOODS -> Spec(null, null) // filas propias (ver moodRows)
        Category.HORROR -> Spec(Query("27"), Query(keyword = "horror")) // TMDB no tiene "terror" en series
        Category.SPANISH -> Spec(Query(country = "ES"), Query(country = "ES"))
        Category.ADVENTURE -> Spec(Query("12"), Query("10759"))
        Category.MYSTERY -> Spec(Query("9648"), Query("9648"))
        Category.KIDS -> Spec(Query("16,10751"), Query("10762"))
        Category.KOREAN -> Spec(Query(country = "KR"), Query(country = "KR"))
        Category.TRUE_CRIME -> Spec(Query("99,80"), Query("99,80"))
        Category.WAR_HISTORY -> Spec(Query("10752|36"), Query("10768"))
        Category.WESTERN -> Spec(Query("37"), Query("37"))
        Category.MUSIC -> Spec(Query("10402"), null)
    }

    suspend fun categoryRows(category: Category, filter: HomeFilter): List<CatalogRow> = coroutineScope {
        val loaders: List<Pair<String, suspend () -> List<CatalogItem>>> =
            if (category == Category.MOODS) moodRows(filter) else standardRows(category, filter)
        loaders.mapIndexed { index, (title, load) ->
            async {
                runCatching {
                    val items = load().filter { it.posterUrl != null }.distinctBy { it.key }
                    CatalogRow(id = "cat_${category.name}_$index", title = title, items = items)
                }.getOrNull()
            }
        }.awaitAll().filterNotNull().filter { it.items.isNotEmpty() }
    }

    private fun standardRows(category: Category, filter: HomeFilter): List<Pair<String, suspend () -> List<CatalogItem>>> {
        val s = spec(category)
        val movie = s.movie.takeIf { filter != HomeFilter.TV }
        val tv = s.tv.takeIf { filter != HomeFilter.MOVIES }
        val rows = ArrayList<Pair<String, suspend () -> List<CatalogItem>>>()
        val today = isoDate(Date())
        if (movie != null && tv != null) {
            rows += tr("Lo más popular", "Most popular") to suspend { mix(movies(movie, POPULAR), series(tv, POPULAR)) }
            rows += tr("Películas", "Movies") to suspend { movies(movie, POPULAR, page = 2) }
            rows += tr("Series", "TV shows") to suspend { series(tv, POPULAR, page = 2) }
            rows += tr("Las mejor valoradas", "Top rated") to suspend { mix(movies(movie, topRated(500)), series(tv, topRated(150))) }
            rows += tr("Novedades", "New releases") to suspend { mix(movies(movie, newest(today, movie = true)), series(tv, newest(today, movie = false))) }
            rows += tr("Más para descubrir", "More to discover") to suspend { mix(movies(movie, POPULAR, page = 3), series(tv, POPULAR, page = 3)) }
        } else if (movie != null) {
            rows += tr("Lo más popular", "Most popular") to suspend { movies(movie, POPULAR) }
            rows += tr("Las mejor valoradas", "Top rated") to suspend { movies(movie, topRated(500)) }
            rows += tr("Novedades", "New releases") to suspend { movies(movie, newest(today, movie = true)) }
            rows += tr("Más populares", "Most popular") to suspend { movies(movie, POPULAR, page = 2) }
            rows += tr("Más para descubrir", "More to discover") to suspend { movies(movie, POPULAR, page = 3) }
        } else if (tv != null) {
            rows += tr("Lo más popular", "Most popular") to suspend { series(tv, POPULAR) }
            rows += tr("Las mejor valoradas", "Top rated") to suspend { series(tv, topRated(150)) }
            rows += tr("Novedades", "New releases") to suspend { series(tv, newest(today, movie = false)) }
            rows += tr("Más populares", "Most popular") to suspend { series(tv, POPULAR, page = 2) }
            rows += tr("Más para descubrir", "More to discover") to suspend { series(tv, POPULAR, page = 3) }
        }
        return rows
    }

    /** "Estados de ánimo": una fila por estado. Géneros separados por | = cualquiera de ellos. */
    private fun moodRows(filter: HomeFilter): List<Pair<String, suspend () -> List<CatalogItem>>> {
        val moods = listOf(
            Triple(tr("Para reír", "For a laugh"), Query("35"), Query("35")),
            Triple(tr("Para emocionarse", "Feel the emotion"), Query("18,10749"), Query("18")),
            Triple(tr("Con el corazón en un puño", "On the edge of your seat"), Query("53"), Query("9648|80")),
            Triple(tr("Para pasar miedo", "For a scare"), Query("27"), Query("9648,10765")),
            Triple(tr("Para desconectar", "To unwind"), Query("16|10751"), Query("16|10751")),
            Triple(tr("Para soñar despierto", "To daydream"), Query("14|12"), Query("10765")),
            Triple(tr("Para pensar", "Food for thought"), Query("99|36"), Query("99")),
        )
        return moods.map { (title, movie, tv) ->
            title to suspend {
                when (filter) {
                    HomeFilter.MOVIES -> movies(movie, POPULAR)
                    HomeFilter.TV -> series(tv, POPULAR)
                    HomeFilter.ALL -> mix(movies(movie, POPULAR), series(tv, POPULAR))
                }
            }
        }
    }

    private suspend fun movies(q: Query, extra: Map<String, String>, page: Int = 1): List<CatalogItem> {
        val p = params(q, extra, page) ?: return emptyList()
        return prioritizedMovieResults(p).map { it.toItem() }
    }

    private suspend fun series(q: Query, extra: Map<String, String>, page: Int = 1): List<CatalogItem> {
        val p = params(q, extra, page) ?: return emptyList()
        return prioritizedTvResults(p).map { it.toItem() }
    }
    private suspend fun prioritizedMovieResults(params: Map<String, String>): List<TmdbMovieDto> = coroutineScope {
        val spanishRelease = mapOf(
            "watch_region" to "ES",
            "region" to "ES",
            "primary_release_date.gte" to "1900-01-01",
            "primary_release_date.lte" to isoDate(Date()),
        )
        val subscription = async {
            runCatching {
                tmdb.discoverMovieQuery(
                    key,
                    params + spanishRelease + ("with_watch_monetization_types" to "flatrate|free|ads"),
                ).results
            }.getOrDefault(emptyList())
        }
        val rent = async {
            runCatching {
                tmdb.discoverMovieQuery(
                    key,
                    params + spanishRelease + ("with_watch_monetization_types" to "rent|buy"),
                ).results
            }.getOrDefault(emptyList())
        }
        (subscription.await() + rent.await()).distinctBy { it.id }
    }

    private suspend fun prioritizedTvResults(params: Map<String, String>): List<TmdbTvDto> = coroutineScope {
        val subscription = async {
            runCatching {
                tmdb.discoverTvQuery(
                    key,
                    params + mapOf(
                        "watch_region" to "ES",
                        "with_watch_monetization_types" to "flatrate|free|ads",
                    ),
                ).results
            }.getOrDefault(emptyList())
        }
        val rent = async {
            runCatching {
                tmdb.discoverTvQuery(
                    key,
                    params + mapOf(
                        "watch_region" to "ES",
                        "with_watch_monetization_types" to "rent|buy",
                    ),
                ).results
            }.getOrDefault(emptyList())
        }
        (subscription.await() + rent.await()).distinctBy { it.id }
    }

    private suspend fun availabilityMovieIds(monetization: String): Set<Int> =
        runCatching {
            tmdb.discoverMovieQuery(
                key,
                mapOf(
                    "watch_region" to "ES",
                    "with_watch_monetization_types" to monetization,
                    "include_adult" to "false",
                ),
            ).results.map { it.id }.toSet()
        }.getOrDefault(emptySet())

    private suspend fun availabilityTvIds(monetization: String): Set<Int> =
        runCatching {
            tmdb.discoverTvQuery(
                key,
                mapOf(
                    "watch_region" to "ES",
                    "with_watch_monetization_types" to monetization,
                    "include_adult" to "false",
                ),
            ).results.map { it.id }.toSet()
        }.getOrDefault(emptySet())

    private suspend fun prioritizeTrending(
        trending: List<TmdbSearchResultDto>,
    ): List<TmdbSearchResultDto> = coroutineScope {
        val subscriptionMovies = async { availabilityMovieIds("flatrate|free|ads") }
        val rentMovies = async { availabilityMovieIds("rent|buy") }
        val subscriptionTv = async { availabilityTvIds("flatrate|free|ads") }
        val rentTv = async { availabilityTvIds("rent|buy") }

        val subM = subscriptionMovies.await()
        val rentM = rentMovies.await()
        val subT = subscriptionTv.await()
        val rentT = rentTv.await()

        // No enseñar destacados mundiales sin estreno/disponibilidad confirmada en España.
        trending.filter { item ->
            if (item.media_type == "movie") item.id in subM || item.id in rentM
            else item.id in subT || item.id in rentT
        }.sortedBy { item ->
            when {
                item.media_type == "movie" && item.id in subM -> 0
                item.media_type == "tv" && item.id in subT -> 0
                else -> 1
            }
        }
    }
    private suspend fun params(q: Query, extra: Map<String, String>, page: Int): Map<String, String>? {
        val p = HashMap<String, String>()
        p["include_adult"] = "false"
        p["page"] = page.toString()
        q.genres?.let { p["with_genres"] = it }
        q.language?.let { p["with_original_language"] = it }
        q.country?.let { p["with_origin_country"] = it }
        q.keyword?.let { p["with_keywords"] = (keywordId(it) ?: return null).toString() }
        p.putAll(extra)
        return p
    }

    /** Id de palabra clave de TMDB por su nombre ("halloween" → 3335). Se busca una vez y se recuerda. */
    private suspend fun keywordId(name: String): Int? {
        keywordIds[name]?.let { return it }
        val results = tmdb.searchKeyword(key, name).results
        val id = (results.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: results.firstOrNull())?.id ?: return null
        keywordIds[name] = id
        return id
    }

    /** Intercala películas y series: P, S, P, S… */
    private fun mix(a: List<CatalogItem>, b: List<CatalogItem>): List<CatalogItem> {
        val out = ArrayList<CatalogItem>(a.size + b.size)
        for (i in 0 until maxOf(a.size, b.size)) {
            a.getOrNull(i)?.let { out += it }
            b.getOrNull(i)?.let { out += it }
        }
        return out
    }

    private fun topRated(minVotes: Int) = mapOf("sort_by" to "vote_average.desc", "vote_count.gte" to minVotes.toString())

    private fun newest(today: String, movie: Boolean) = if (movie) {
        mapOf("sort_by" to "primary_release_date.desc", "primary_release_date.lte" to today, "vote_count.gte" to "20")
    } else {
        mapOf("sort_by" to "first_air_date.desc", "first_air_date.lte" to today, "vote_count.gte" to "10")
    }

    // =====================================================================================
    // Utilidades
    // =====================================================================================

    private fun TmdbMovieDto.toItem() = CatalogItem(
        id = id.toString(),
        imdbId = null,
        type = MediaType.MOVIE,
        title = title,
        overview = overview,
        posterUrl = poster_path?.let { "$IMG/w342$it" },
        backdropUrl = backdrop_path?.let { "$IMG/w1280$it" },
        year = release_date?.take(4)?.toIntOrNull(),
        rating = vote_average.toFloat(),
    )

    private fun TmdbTvDto.toItem() = CatalogItem(
        id = id.toString(),
        imdbId = null,
        type = MediaType.TV,
        title = name,
        overview = overview,
        posterUrl = poster_path?.let { "$IMG/w342$it" },
        backdropUrl = backdrop_path?.let { "$IMG/w1280$it" },
        year = first_air_date?.take(4)?.toIntOrNull(),
        rating = vote_average.toFloat(),
    )

    private fun pickLogo(images: TmdbImagesDto?): String? {
        val logos = images?.logos.orEmpty().filter { it.file_path.isNotBlank() && !it.file_path.endsWith(".svg") }
        val best = logos.sortedWith(
            compareBy<com.shieldstream.tv.network.dto.TmdbImageDto> {
                when (it.iso_639_1) {
                    Lang.current.code -> 0
                    "en" -> 1
                    null -> 2
                    else -> 3
                }
            }.thenByDescending { it.vote_average },
        ).firstOrNull()
        return best?.let { "$IMG/w500${it.file_path}" }
    }

    /** Edad recomendada: la del país del idioma (España / EE. UU.); si no hay, la del otro. Misma escala para ambos. */
    private fun movieCertification(dates: TmdbReleaseDatesDto?): String? {
        fun of(country: String) = dates?.results?.firstOrNull { it.iso_3166_1 == country }
            ?.release_dates?.map { it.certification.trim() }?.firstOrNull { it.isNotEmpty() }
        return certificationCountries().firstNotNullOfOrNull { normalizeCertification(of(it)) }
    }

    private fun tvCertification(ratings: TmdbContentRatingsDto?): String? {
        fun of(country: String) = ratings?.results?.firstOrNull { it.iso_3166_1 == country }?.rating?.trim()
        return certificationCountries().firstNotNullOfOrNull { normalizeCertification(of(it)) }
    }

    private fun certificationCountries() = if (Lang.isEnglish) listOf("US", "ES") else listOf("ES", "US")

    private fun normalizeCertification(raw: String?): String? {
        val c = raw?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            c == "A" || c == "TP" || c == "APTA" || c == "G" || c == "TV-G" || c == "TV-Y" || c == "ALL" -> tr("TP", "ALL")
            c.all { it.isDigit() } -> "$c+"
            c == "PG" || c == "TV-Y7" || c == "TV-PG" -> "7+"
            c == "PG-13" || c == "TV-14" -> "13+"
            c == "R" -> "16+"
            c == "NC-17" || c == "TV-MA" -> "18+"
            else -> null
        }
    }

    private fun formatRuntime(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> "$m min"
            m == 0 -> "$h h"
            else -> "$h h $m min"
        }
    }

    private fun isoDate(date: Date): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(date)

    private companion object {
        const val IMG = "https://image.tmdb.org/t/p"
        val POPULAR = mapOf("sort_by" to "popularity.desc", "vote_count.gte" to "30")
    }
}
