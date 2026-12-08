package com.panzane.quiz.data

import com.panzane.quiz.game.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URL

/** Thème de blindtest : une ou plusieurs playlists éditoriales Deezer (null = classement du moment). */
data class BlindtestTheme(val label: String, val playlists: List<Long>?)

val blindtestThemes = listOf(
    BlindtestTheme("Tubes du moment", null),
    BlindtestTheme("Années 80", listOf(867825522, 791349661)),
    BlindtestTheme("Années 90", listOf(878989033, 1051470831)),
    BlindtestTheme("Années 2000", listOf(248297032, 713806955)),
    BlindtestTheme("Années 2010", listOf(715215865, 2051712324)),
    BlindtestTheme("Variété française", listOf(1420459465)),
    BlindtestTheme("Rap français", listOf(1605267425)),
    BlindtestTheme("Rock", listOf(1306931615)),
    BlindtestTheme("Disney", listOf(14511914743)),
)

/** Accès à l'API publique Deezer (sans compte). Les liens d'extraits expirent au bout d'environ 15 minutes. */
object Deezer {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable private data class Artist(val name: String = "")
    @Serializable private data class Track(
        val id: Long,
        val title: String = "",
        val title_short: String = "",
        val preview: String = "",
        val readable: Boolean = true,
        val artist: Artist = Artist(),
    )
    @Serializable private data class Tracks(val data: List<Track> = emptyList())

    /** Morceaux du thème, avec extrait, mélangés. Lève une exception sans connexion internet. */
    suspend fun songs(theme: BlindtestTheme): List<Song> = withContext(Dispatchers.IO) {
        val urls = theme.playlists?.map { "https://api.deezer.com/playlist/$it/tracks?limit=200" }
            ?: listOf("https://api.deezer.com/chart/0/tracks?limit=100")
        urls.flatMap { json.decodeFromString(Tracks.serializer(), get(it)).data }
            .filter { it.readable && it.preview.isNotBlank() }
            .distinctBy { it.id }
            .map { Song(it.id, cleanTitle(it.title_short.ifBlank { it.title }), it.artist.name, it.preview) }
            .distinctBy { it.title.lowercase() to it.artist.lowercase() }
            .shuffled()
    }

    /** Lien d'extrait tout frais pour un morceau, ou null en cas d'échec. */
    suspend fun preview(trackId: Long): String? = withContext(Dispatchers.IO) {
        runCatching { json.decodeFromString(Track.serializer(), get("https://api.deezer.com/track/$trackId")).preview }
            .getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8_000
        c.readTimeout = 8_000
        try {
            if (c.responseCode != 200) error("Deezer a répondu ${c.responseCode}")
            return c.inputStream.bufferedReader().readText()
        } finally {
            c.disconnect()
        }
    }

    /** « Heroes (2017 Remaster) » -> « Heroes » ; « Titre - Radio Edit » -> « Titre ». */
    private fun cleanTitle(title: String): String =
        title.replace(Regex("\\s*[(\\[].*?[)\\]]"), "").replace(Regex("\\s+-\\s+.*$"), "").trim().ifBlank { title }
}
