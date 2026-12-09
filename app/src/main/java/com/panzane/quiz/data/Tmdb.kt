package com.panzane.quiz.data

import com.panzane.quiz.BuildConfig
import com.panzane.quiz.game.FilmClip
import com.panzane.quiz.game.FilmFrames
import com.panzane.quiz.game.Video
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Accès à l'API TMDB (themoviedb.org) pour les catégories « Film en 3 images » et « Extrait de film ».
 * La clé vient de la propriété Gradle TMDB_API_KEY (hors du dépôt, dans ~/.gradle/gradle.properties).
 */
object Tmdb {
    private val json = Json { ignoreUnknownKeys = true }
    private const val API = "https://api.themoviedb.org/3"
    private const val IMAGES = "https://image.tmdb.org/t/p/w1280"

    val hasKey: Boolean get() = BuildConfig.TMDB_API_KEY.isNotBlank()

    @Serializable private data class Movie(val id: Long, val title: String = "")
    @Serializable private data class Movies(val results: List<Movie> = emptyList())
    @Serializable private data class Image(val file_path: String = "", val vote_count: Int = 0, val vote_average: Double = 0.0)
    @Serializable private data class Images(val backdrops: List<Image> = emptyList())
    @Serializable private data class VideoInfo(
        val key: String = "",
        val site: String = "",
        val type: String = "",
        val iso_639_1: String? = null,
        val official: Boolean = false,
    )
    @Serializable private data class Videos(val results: List<VideoInfo> = emptyList())

    /**
     * Tire [count] films connus, chacun avec 3 images sans texte (pas de titre incrusté).
     * Lève une exception sans clé ou sans connexion internet.
     */
    suspend fun films(count: Int): List<FilmFrames> = pick(count) { frames(it) }

    /**
     * Tire [count] films connus, chacun avec un extrait vidéo YouTube, de préférence en français.
     * Lève une exception sans clé ou sans connexion internet.
     */
    suspend fun clips(count: Int): List<FilmClip> = pick(count) { clip(it) }

    /** Films connus mélangés, puis [build] sur les premiers jusqu'à en avoir [count] (certains films n'ont pas ce qu'il faut). */
    private suspend fun <T : Any> pick(count: Int, build: (Movie) -> T?): List<T> {
        check(hasKey) { "Clé TMDB absente" }
        val movies = withContext(Dispatchers.IO) { knownMovies() }
        val picked = mutableListOf<T>()
        // Par lots, pour ne pas multiplier les requêtes inutiles
        for (batch in movies.chunked(count + 5)) {
            val built: List<T?> = withContext(Dispatchers.IO) {
                batch.map { m -> async { runCatching { build(m) }.getOrNull() } }.awaitAll()
            }
            picked.addAll(built.filterNotNull())
            if (picked.size >= count) break
        }
        return picked.take(count)
    }

    /**
     * Les films les plus notés (donc les plus connus), plus une part de films français,
     * limités à « tous publics » et « -12 ans » pour écarter le cinéma d'auteur trop cru. Mélangés.
     */
    private suspend fun knownMovies(): List<Movie> = coroutineScope {
        val lists = (1..5).map { "/discover/movie?language=fr-FR&sort_by=vote_count.desc&page=$it" } +
            (1..2).map { "/discover/movie?language=fr-FR&sort_by=vote_count.desc&with_original_language=fr" +
                "&certification_country=FR&certification.lte=12&page=$it" }
        lists.map { async { json.decodeFromString(Movies.serializer(), get(it)).results } }.awaitAll()
            .flatten().filter { it.title.isNotBlank() }.distinctBy { it.id }.shuffled()
    }

    /**
     * Extrait du film : de préférence un extrait (« Clip ») en français, puis une bande-annonce en français,
     * puis les mêmes dans une autre langue. Seulement des vidéos lisibles hors de YouTube.
     */
    private fun clip(m: Movie): FilmClip? {
        val videos = json.decodeFromString(Videos.serializer(), get("/movie/${m.id}/videos?include_video_language=fr,en,null")).results
            .filter { it.site == "YouTube" && it.key.isNotBlank() && it.type in setOf("Clip", "Trailer", "Teaser") }
        // Au hasard parmi les mieux classées, en évitant celles qui ne peuvent pas être intégrées
        val video = videos.shuffled().sortedBy { (if (it.iso_639_1 == "fr") 0 else 2) + (if (it.type == "Clip") 0 else 1) }.take(4).firstOrNull { embeddable(it.key) } ?: return null
        // Les bandes-annonces commencent souvent par des logos : on saute le début
        return FilmClip(m.title, Video(video.key, start = if (video.type == "Clip") 0 else 15))
    }

    /** YouTube refuse (401) ou ne trouve pas (404) les vidéos interdites d'intégration ou supprimées. */
    private fun embeddable(youtubeId: String): Boolean = runCatching {
        val c = URL("https://www.youtube.com/oembed?format=json&url=" +
            URLEncoder.encode("https://www.youtube.com/watch?v=$youtubeId", "UTF-8")).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000
        c.readTimeout = 8_000
        try { c.responseCode == 200 } finally { c.disconnect() }
    }.getOrDefault(false)

    private fun frames(m: Movie): FilmFrames? {
        val backdrops = json.decodeFromString(Images.serializer(), get("/movie/${m.id}/images?include_image_language=null")).backdrops
            .filter { it.file_path.isNotBlank() }
            .sortedByDescending { it.vote_count * 10 + it.vote_average }
            .take(12)
        if (backdrops.size < 3) return null
        return FilmFrames(m.title, backdrops.shuffled().take(3).map { IMAGES + it.file_path })
    }

    private fun get(path: String): String {
        val key = BuildConfig.TMDB_API_KEY
        // Clé d'API v3 (courte) ou jeton d'accès v4 (long, commence par « eyJ »)
        val bearer = key.startsWith("eyJ")
        // Toutes les requêtes ont déjà des paramètres (« ? »)
        val url = if (bearer) API + path else API + path + "&api_key=" + URLEncoder.encode(key, "UTF-8")
        val c = URL(url).openConnection() as HttpURLConnection
        if (bearer) c.setRequestProperty("Authorization", "Bearer $key")
        c.connectTimeout = 8_000
        c.readTimeout = 8_000
        try {
            if (c.responseCode != 200) error("TMDB a répondu ${c.responseCode}")
            return c.inputStream.bufferedReader().readText()
        } finally {
            c.disconnect()
        }
    }
}
