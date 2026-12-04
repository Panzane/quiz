package com.panzane.quiz.game

import com.panzane.quiz.net.Phase
import com.panzane.quiz.net.PlayerView
import com.panzane.quiz.net.QuizServer
import com.panzane.quiz.net.RankEntry
import com.panzane.quiz.net.TvPlayer
import com.panzane.quiz.net.TvView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

data class Player(val id: Int, val name: String, val token: String, val score: Int = 0, val isHost: Boolean = false)

enum class Stage {
    /** Pas encore de partie : écran de création. */
    SETUP,
    /** Les joueurs rejoignent. */
    LOBBY,
    /** Question affichée, buzzers ouverts. */
    OPEN,
    /** Un joueur a buzzé et répond à l'oral. */
    BUZZED,
    /** Réponse révélée, question terminée. */
    ANSWER,
    FINISHED,
}

data class GameState(
    val stage: Stage = Stage.SETUP,
    val players: List<Player> = emptyList(),
    val connected: Set<String> = emptySet(),
    val questionCount: Int = 10,
    val questions: List<Question> = emptyList(),
    val index: Int = 0,
    val buzzerId: Int? = null,
    val lockedOut: Set<Int> = emptySet(),
    /** Réponse affichée sur la TV (pendant que le joueur a la main, ou en fin de question). */
    val revealed: Boolean = false,
    val foundById: Int? = null,
    /** Adresse du serveur, ex. « http://192.168.1.20:8080 ». */
    val address: String? = null,
    val error: String? = null,
) {
    val question: Question? get() = questions.getOrNull(index)
    val host: Player? get() = players.firstOrNull { it.isHost }
    fun player(id: Int?) = players.firstOrNull { it.id == id }
    val ranking: List<Player> get() = players.sortedWith(compareByDescending<Player> { it.score }.thenBy { it.name.lowercase() })
    val isLastQuestion: Boolean get() = index >= questions.size - 1
}

/**
 * Règles du quiz « buzzer libre ». Les actions de l'hôte et des joueurs modifient [state] sous verrou,
 * puis chaque changement est envoyé aux téléphones et à la TV.
 */
class QuizGame(private val scope: CoroutineScope) : QuizServer.Handler {

    private val lock = Any()
    private val _state = MutableStateFlow(GameState())
    val state: StateFlow<GameState> = _state.asStateFlow()

    @Volatile var server: QuizServer? = null

    /** Buzz reçus pendant la fenêtre de départage : joueur -> instant estimé de l'appui. */
    private val pendingBuzzes = mutableMapOf<Int, Long>()
    private var buzzWindow: Job? = null

    private fun update(transform: (GameState) -> GameState) = synchronized(lock) {
        val old = _state.value
        val new = transform(old)
        if (new.stage != old.stage || new.index != old.index || new.lockedOut != old.lockedOut) {
            // La question ou les buzzers ont changé : les buzz en attente ne comptent plus
            if (new.stage != Stage.OPEN || new.index != old.index) {
                pendingBuzzes.clear()
                buzzWindow?.cancel()
                buzzWindow = null
            }
        }
        _state.value = new
        publish(new)
    }

    // --- Actions de l'hôte -------------------------------------------------------

    fun createGame(hostName: String) = update {
        GameState(
            stage = Stage.LOBBY,
            players = listOf(Player(id = 0, name = hostName.trim(), token = HOST_TOKEN, isHost = true)),
            questionCount = it.questionCount,
            address = it.address,
            error = it.error,
        )
    }

    fun setAddress(address: String?, error: String?) = update { it.copy(address = address, error = error) }

    fun setQuestionCount(count: Int) = update { it.copy(questionCount = count.coerceIn(MIN_QUESTIONS, demoQuestions.size)) }

    fun start() = update { s ->
        s.copy(
            stage = Stage.OPEN,
            players = s.players.map { it.copy(score = 0) },
            questions = demoQuestions.shuffled().take(s.questionCount),
            index = 0,
            buzzerId = null,
            lockedOut = emptySet(),
            revealed = false,
            foundById = null,
        )
    }

    fun hostBuzz() = onBuzz(HOST_TOKEN, 0)

    /** Révèle la réponse : pendant qu'un joueur a la main, ou pour clore une question que personne ne trouve. */
    fun reveal() = update { s ->
        when (s.stage) {
            Stage.BUZZED -> s.copy(revealed = true)
            Stage.OPEN -> s.copy(stage = Stage.ANSWER, revealed = true, foundById = null)
            else -> s
        }
    }

    fun markCorrect() = update { s ->
        val id = s.buzzerId
        if (s.stage != Stage.BUZZED || id == null) return@update s
        s.copy(
            stage = Stage.ANSWER,
            players = s.players.map { if (it.id == id) it.copy(score = it.score + 1) else it },
            revealed = true,
            foundById = id,
        )
    }

    fun markWrong() = update { s ->
        val id = s.buzzerId
        if (s.stage != Stage.BUZZED || id == null) return@update s
        val locked = s.lockedOut + id
        val nobodyLeft = s.players.all { it.id in locked }
        if (s.revealed || nobodyLeft) {
            // Réponse déjà vue par tous, ou plus personne pour buzzer : la question s'arrête
            s.copy(stage = Stage.ANSWER, lockedOut = locked, revealed = true, foundById = null)
        } else {
            s.copy(stage = Stage.OPEN, buzzerId = null, lockedOut = locked)
        }
    }

    fun next() = update { s ->
        if (s.stage != Stage.ANSWER) return@update s
        if (s.isLastQuestion) {
            s.copy(stage = Stage.FINISHED)
        } else {
            s.copy(stage = Stage.OPEN, index = s.index + 1, buzzerId = null, lockedOut = emptySet(), revealed = false, foundById = null)
        }
    }

    fun finishEarly() = update { s -> if (s.stage in PLAYING) s.copy(stage = Stage.FINISHED) else s }

    /** Retour au salon avec les mêmes joueurs, pour une nouvelle partie. */
    fun backToLobby() = update { s ->
        s.copy(stage = Stage.LOBBY, players = s.players.map { it.copy(score = 0) }, questions = emptyList(), index = 0,
            buzzerId = null, lockedOut = emptySet(), revealed = false, foundById = null)
    }

    fun kick(playerId: Int) {
        var token: String? = null
        update { s ->
            val p = s.player(playerId) ?: return@update s
            if (p.isHost) return@update s
            token = p.token
            s.copy(
                players = s.players - p,
                lockedOut = s.lockedOut - playerId,
                buzzerId = s.buzzerId.takeIf { it != playerId },
                stage = if (s.stage == Stage.BUZZED && s.buzzerId == playerId) Stage.OPEN else s.stage,
            )
        }
        token?.let { server?.kick(it) }
    }

    fun reset() = update { GameState(questionCount = it.questionCount) }

    // --- Messages des téléphones -------------------------------------------------

    override fun onJoin(name: String, token: String?): QuizServer.JoinResult = synchronized(lock) {
        val s = _state.value
        if (s.stage == Stage.SETUP) return QuizServer.JoinResult.Rejected("Aucune partie en cours.")
        s.players.firstOrNull { token != null && it.token == token && !it.isHost }?.let {
            return QuizServer.JoinResult.Accepted(it.token)
        }
        val clean = name.trim().take(MAX_NAME_LENGTH)
        when {
            clean.isEmpty() -> return QuizServer.JoinResult.Rejected("Entre ton prénom.")
            s.players.any { it.name.equals(clean, ignoreCase = true) } ->
                return QuizServer.JoinResult.Rejected("« $clean » est déjà pris : choisis un autre prénom.")
            s.players.size >= MAX_PLAYERS ->
                return QuizServer.JoinResult.Rejected("La partie est complète ($MAX_PLAYERS joueurs).")
        }
        val player = Player(id = (s.players.maxOfOrNull { it.id } ?: 0) + 1, name = clean, token = UUID.randomUUID().toString())
        update { it.copy(players = it.players + player) }
        QuizServer.JoinResult.Accepted(player.token)
    }

    override fun onBuzz(token: String, oneWayMillis: Long) = synchronized(lock) {
        val s = _state.value
        if (s.stage != Stage.OPEN) return
        val player = s.players.firstOrNull { it.token == token } ?: return
        if (player.id in s.lockedOut || player.id in pendingBuzzes) return
        // Instant estimé de l'appui : on retire le délai réseau propre à ce téléphone
        pendingBuzzes[player.id] = System.currentTimeMillis() - oneWayMillis
        if (buzzWindow == null) {
            buzzWindow = scope.launch {
                delay(BUZZ_WINDOW_MS)
                resolveBuzz()
            }
        }
    }

    /** Fin de la fenêtre de départage : le buzz appuyé le plus tôt prend la main. */
    private fun resolveBuzz() = update { s ->
        val winner = pendingBuzzes.minByOrNull { it.value }?.key
        pendingBuzzes.clear()
        buzzWindow = null
        if (s.stage == Stage.OPEN && winner != null && s.player(winner) != null) s.copy(stage = Stage.BUZZED, buzzerId = winner) else s
    }

    override fun onConnectedChanged(tokens: Set<String>) = update { it.copy(connected = tokens) }

    // --- Vues envoyées aux pages web --------------------------------------------

    private fun publish(s: GameState) {
        val srv = server ?: return
        val views = s.players.filterNot { it.isHost }.associate { it.token to playerView(s, it) }
        srv.publish(views, tvView(s))
    }

    private fun phaseOf(stage: Stage) = when (stage) {
        Stage.SETUP, Stage.LOBBY -> Phase.LOBBY
        Stage.OPEN, Stage.BUZZED -> Phase.QUESTION
        Stage.ANSWER -> Phase.ANSWER
        Stage.FINISHED -> Phase.FINISHED
    }

    private fun answerOf(s: GameState) = if (s.revealed) s.question?.answer else null

    private fun playerView(s: GameState, p: Player) = PlayerView(
        name = p.name,
        score = p.score,
        phase = phaseOf(s.stage),
        questionNumber = s.index + 1,
        totalQuestions = s.questions.size,
        question = s.question?.text?.takeIf { s.stage in PLAYING },
        canBuzz = s.stage == Stage.OPEN && p.id !in s.lockedOut,
        buzzerName = s.player(s.buzzerId)?.name?.takeIf { s.stage == Stage.BUZZED },
        youBuzzed = s.stage == Stage.BUZZED && s.buzzerId == p.id,
        lockedOut = p.id in s.lockedOut,
        answer = answerOf(s),
        foundBy = s.player(s.foundById)?.name,
        ranking = s.ranking.map { RankEntry(it.name, it.score, isYou = it.id == p.id) },
    )

    private fun tvView(s: GameState) = TvView(
        phase = phaseOf(s.stage),
        players = s.players.map { TvPlayer(it.name, connected = it.isHost || it.token in s.connected) },
        questionNumber = s.index + 1,
        totalQuestions = s.questions.size,
        question = s.question?.text?.takeIf { s.stage in PLAYING },
        buzzerName = s.player(s.buzzerId)?.name?.takeIf { s.stage == Stage.BUZZED },
        lockedOut = s.players.filter { it.id in s.lockedOut }.map { it.name },
        answer = answerOf(s),
        foundBy = s.player(s.foundById)?.name,
        ranking = s.ranking.map { RankEntry(it.name, it.score) },
    )

    companion object {
        const val HOST_TOKEN = "host"
        const val MAX_PLAYERS = 10
        const val MIN_QUESTIONS = 3
        private const val MAX_NAME_LENGTH = 16
        /** Délai pendant lequel des buzz quasi simultanés sont départagés selon le délai réseau de chacun. */
        private const val BUZZ_WINDOW_MS = 150L
        private val PLAYING = setOf(Stage.OPEN, Stage.BUZZED, Stage.ANSWER)
    }
}
