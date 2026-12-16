package com.panzane.quiz.net

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Messages échangés en JSON (champ "type") entre les pages web (joueurs, TV) et le téléphone hôte. */
val protocolJson = Json {
    classDiscriminator = "type"
    ignoreUnknownKeys = true
    encodeDefaults = true
}

// --- Page joueur -> hôte ---------------------------------------------------------

@Serializable
sealed interface ClientMessage

/** Inscription, ou reconnexion si [token] est celui reçu lors d'une inscription précédente. */
@Serializable
@SerialName("join")
data class JoinMessage(val name: String, val token: String? = null) : ClientMessage

@Serializable
@SerialName("buzz")
data object BuzzMessage : ClientMessage

/** Réponse à [PingMessage] : sert à mesurer le délai réseau de chaque téléphone. */
@Serializable
@SerialName("pong")
data class PongMessage(val id: Long) : ClientMessage

// --- Hôte -> pages ---------------------------------------------------------------

@Serializable
sealed interface ServerMessage

@Serializable
@SerialName("welcome")
data class WelcomeMessage(val token: String) : ServerMessage

@Serializable
@SerialName("rejected")
data class RejectedMessage(val reason: String) : ServerMessage

@Serializable
@SerialName("kicked")
data object KickedMessage : ServerMessage

@Serializable
@SerialName("ping")
data class PingMessage(val id: Long) : ServerMessage

@Serializable
enum class Phase {
    @SerialName("lobby") LOBBY,
    @SerialName("question") QUESTION,
    @SerialName("answer") ANSWER,
    @SerialName("finished") FINISHED,
}

/** Extrait de blindtest joué par la TV ; [key] change à chaque question. */
@Serializable
data class AudioView(val url: String, val key: Int, val playing: Boolean)

/** Extrait de film (vidéo YouTube) joué par la TV ; [key] change à chaque question. */
@Serializable
data class VideoView(val youtubeId: String, val start: Int, val key: Int, val playing: Boolean)

/** Chrono de la question : la page le fait défiler elle-même à partir de [leftMs] quand [running]. */
@Serializable
data class TimerView(val totalMs: Long, val leftMs: Long, val running: Boolean)

@Serializable
data class RankEntry(val name: String, val score: Int, val isYou: Boolean = false)

/** Ce que voit un joueur sur son téléphone ; renvoyé à chaque changement. */
@Serializable
@SerialName("state")
data class PlayerView(
    val name: String,
    val score: Int,
    val phase: Phase,
    val questionNumber: Int = 0,
    val totalQuestions: Int = 0,
    val question: String? = null,
    /** Catégorie de la question, ex. « 🎬 Films en consonnes ». */
    val category: String? = null,
    /** Indice affiché en grand (titre en consonnes). */
    val clue: String? = null,
    /** Liste affichée sous la consigne (films d'une filmographie). */
    val items: List<String> = emptyList(),
    /** Image servie par le téléphone hôte (drapeau, forme de pays). */
    val image: String? = null,
    val canBuzz: Boolean = false,
    /** Joueur qui a la main après un buzz. */
    val buzzerName: String? = null,
    val youBuzzed: Boolean = false,
    /** Mauvaise réponse : bloqué quelques secondes. */
    val lockedOut: Boolean = false,
    /** Temps de blocage restant. */
    val lockedMs: Long = 0,
    /** Bonne réponse, une fois révélée. */
    val answer: String? = null,
    val foundBy: String? = null,
    /** La question s'est terminée faute de temps. */
    val timeUp: Boolean = false,
    val timer: TimerView? = null,
    val ranking: List<RankEntry> = emptyList(),
) : ServerMessage

@Serializable
data class TvPlayer(val name: String, val connected: Boolean)

/** Ce qu'affiche la TV ; renvoyé à chaque changement. */
@Serializable
@SerialName("tv")
data class TvView(
    val phase: Phase,
    val players: List<TvPlayer> = emptyList(),
    val questionNumber: Int = 0,
    val totalQuestions: Int = 0,
    val question: String? = null,
    val category: String? = null,
    val clue: String? = null,
    val items: List<String> = emptyList(),
    val image: String? = null,
    /** Images d'un film (catégorie « Film en 3 images »), dévoilées une à une au fil du chrono. */
    val frames: List<String> = emptyList(),
    val audio: AudioView? = null,
    val video: VideoView? = null,
    val buzzerName: String? = null,
    val lockedOut: List<String> = emptyList(),
    val answer: String? = null,
    val foundBy: String? = null,
    val timeUp: Boolean = false,
    val timer: TimerView? = null,
    val ranking: List<RankEntry> = emptyList(),
) : ServerMessage
