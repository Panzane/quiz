package com.panzane.quiz.game

import com.panzane.quiz.net.Phase
import com.panzane.quiz.net.PlayerView
import com.panzane.quiz.net.QuizServer
import com.panzane.quiz.net.RankEntry
import com.panzane.quiz.net.TimerView
import com.panzane.quiz.net.AudioView
import com.panzane.quiz.net.VideoView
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

data class Player(val id: Int, val name: String, val token: String, val score: Int = 0)

enum class Stage {
    /** Pas encore de partie : écran de création. */
    SETUP,
    /** Les joueurs rejoignent. */
    LOBBY,
    /** Question affichée, chrono en marche, buzzers ouverts. */
    OPEN,
    /** Un joueur a buzzé et répond à l'oral ; chrono en pause. */
    BUZZED,
    /** Réponse révélée, question terminée ; la suivante arrive toute seule. */
    ANSWER,
    FINISHED,
}

/** Horloge monotone en millisecondes (insensible aux changements d'heure du téléphone). */
fun nowMillis(): Long = System.nanoTime() / 1_000_000

/** Réglages choisis à la création de la partie. */
data class Settings(val timerSeconds: Int, val questionCount: Int, val categories: Set<Category>, val themeIndex: Int)

data class GameState(
    val stage: Stage = Stage.SETUP,
    val players: List<Player> = emptyList(),
    val connected: Set<String> = emptySet(),
    val questionCount: Int = 10,
    val timerSeconds: Int = 15,
    val categories: Set<Category> = Category.entries.toSet(),
    /** Index dans [com.panzane.quiz.data.blindtestThemes]. */
    val themeIndex: Int = 0,
    /** Extrait de la question de blindtest en cours, une fois son lien obtenu. */
    val audioUrl: String? = null,
    val questions: List<Question> = emptyList(),
    val index: Int = 0,
    val buzzerId: Int? = null,
    /** Joueurs bloqués après une mauvaise réponse -> fin du blocage ([nowMillis]). Retirés à l'expiration. */
    val lockedUntil: Map<Int, Long> = emptyMap(),
    val foundById: Int? = null,
    /** Fin du chrono ([nowMillis]) quand il tourne ; null quand il est en pause ou arrêté. */
    val timerEndsAt: Long? = null,
    /** Temps restant quand le chrono est en pause. */
    val timerLeftMs: Long = 0,
    /** La question s'est terminée faute de temps. */
    val timeUp: Boolean = false,
    /** Adresse du serveur, ex. « http://192.168.1.20:8080 ». */
    val address: String? = null,
    val error: String? = null,
) {
    val question: Question? get() = questions.getOrNull(index)
    fun player(id: Int?) = players.firstOrNull { it.id == id }
    val ranking: List<Player> get() = players.sortedWith(compareByDescending<Player> { it.score }.thenBy { it.name.lowercase() })
    val isLastQuestion: Boolean get() = index >= questions.size - 1
    val settings: Settings get() = Settings(timerSeconds, questionCount, categories, themeIndex)
    val timerRunning: Boolean get() = timerEndsAt != null
    fun timeLeftMs(now: Long = nowMillis()): Long = timerEndsAt?.let { (it - now).coerceAtLeast(0) } ?: timerLeftMs
}

/**
 * Règles du quiz « buzzer libre » arbitré par le MJ (le téléphone hôte, qui ne joue pas).
 * Les actions du MJ et des joueurs modifient [state] sous verrou, puis chaque changement
 * est envoyé aux téléphones et à la TV.
 */
class QuizGame(
    private val scope: CoroutineScope,
    /** Donne un lien d'extrait frais pour un morceau Deezer. */
    private val previewOf: suspend (Long) -> String?,
) : QuizServer.Handler {

    private val lock = Any()
    private val _state = MutableStateFlow(GameState())
    val state: StateFlow<GameState> = _state.asStateFlow()

    @Volatile var server: QuizServer? = null

    /** Buzz reçus pendant la fenêtre de départage : joueur -> instant estimé de l'appui. */
    private val pendingBuzzes = mutableMapOf<Int, Long>()
    private var buzzWindow: Job? = null
    private var timerJob: Job? = null
    private var advanceJob: Job? = null
    /** Fin programmée du blocage de chaque joueur. */
    private val unlockJobs = mutableMapOf<Int, Job>()
    /** Liens d'extraits déjà obtenus : morceau -> (lien, instant d'obtention). */
    private val previews = java.util.concurrent.ConcurrentHashMap<Long, Pair<String, Long>>()

    private fun update(transform: (GameState) -> GameState) = synchronized(lock) {
        val old = _state.value
        val new = transform(old)
        if (new.stage != Stage.OPEN || new.index != old.index) {
            // La question ou les buzzers ont changé : les buzz en attente ne comptent plus
            pendingBuzzes.clear()
            buzzWindow?.cancel()
            buzzWindow = null
        }
        _state.value = new
        schedule(old, new)
        publish(new)
    }

    /** Programme la fin du chrono et le passage automatique à la question suivante. */
    private fun schedule(old: GameState, new: GameState) {
        if (new.stage != old.stage || new.index != old.index || new.timerEndsAt != old.timerEndsAt) {
            timerJob?.cancel()
            timerJob = null
            val endsAt = new.timerEndsAt
            if (new.stage == Stage.OPEN && endsAt != null) {
                timerJob = scope.launch {
                    delay((endsAt - nowMillis()).coerceAtLeast(0))
                    onTimeUp()
                }
            }
        }
        if (new.stage != Stage.ANSWER) {
            advanceJob?.cancel()
            advanceJob = null
        } else if (old.stage != Stage.ANSWER || old.index != new.index) {
            advanceJob?.cancel()
            val index = new.index
            advanceJob = scope.launch {
                delay(ANSWER_DELAY_MS)
                update { s -> if (s.stage == Stage.ANSWER && s.index == index) nextQuestion(s) else s }
            }
        }
    }

    // --- Actions du MJ -----------------------------------------------------------

    fun createGame(settings: Settings) = update {
        GameState(
            stage = Stage.LOBBY,
            timerSeconds = settings.timerSeconds.coerceIn(MIN_TIMER, MAX_TIMER),
            questionCount = settings.questionCount.coerceIn(MIN_QUESTIONS, MAX_QUESTIONS),
            categories = settings.categories,
            themeIndex = settings.themeIndex,
            address = it.address,
            error = it.error,
        )
    }

    fun setAddress(address: String?, error: String?) = update { it.copy(address = address, error = error) }

    fun setQuestionCount(count: Int) = update { it.copy(questionCount = count.coerceIn(MIN_QUESTIONS, MAX_QUESTIONS)) }

    /** Change les réglages depuis le salon. */
    fun setSettings(settings: Settings) = update {
        it.copy(
            timerSeconds = settings.timerSeconds.coerceIn(MIN_TIMER, MAX_TIMER),
            questionCount = settings.questionCount.coerceIn(MIN_QUESTIONS, MAX_QUESTIONS),
            categories = settings.categories.ifEmpty { it.categories },
            themeIndex = settings.themeIndex,
        )
    }

    fun toggleCategory(category: Category) = update {
        val next = if (category in it.categories) it.categories - category else it.categories + category
        if (next.isEmpty()) it else it.copy(categories = next)
    }

    fun setTheme(index: Int) = update { it.copy(themeIndex = index) }

    fun setTimerSeconds(seconds: Int) = update { it.copy(timerSeconds = seconds.coerceIn(MIN_TIMER, MAX_TIMER)) }

    /** Lance la partie avec les contenus en ligne déjà chargés (musiques, images et extraits de films). */
    fun start(online: Online) {
        val now = nowMillis()
        online.songs.forEach { previews[it.id] = it.preview to now }
        update { s ->
            val questions = QuestionBank.draw(s.categories, s.questionCount, online)
            if (s.players.isEmpty() || questions.isEmpty()) return@update s
            startQuestion(s.copy(players = s.players.map { it.copy(score = 0) }, questions = questions), index = 0)
        }
    }

    /** Bonne réponse : un point, la réponse s'affiche et la question suivante arrive. */
    fun markCorrect() = update { s ->
        val id = s.buzzerId
        if (s.stage != Stage.BUZZED || id == null) return@update s
        s.copy(
            stage = Stage.ANSWER,
            players = s.players.map { if (it.id == id) it.copy(score = it.score + 1) else it },
            foundById = id,
        )
    }

    /** Mauvaise réponse : le joueur ne peut plus buzzer pendant [WRONG_LOCK_MS] et le chrono repart. */
    fun markWrong() = update { s ->
        val id = s.buzzerId
        if (s.stage != Stage.BUZZED || id == null) return@update s
        val now = nowMillis()
        unlockJobs.remove(id)?.cancel()
        unlockJobs[id] = scope.launch {
            delay(WRONG_LOCK_MS)
            update { it.copy(lockedUntil = it.lockedUntil - id) }
        }
        s.copy(stage = Stage.OPEN, buzzerId = null, lockedUntil = s.lockedUntil + (id to now + WRONG_LOCK_MS),
            timerEndsAt = now + s.timerLeftMs)
    }

    /** Arrête la question sans gagnant et révèle la réponse. */
    fun skip() = update { s ->
        if (s.stage != Stage.OPEN && s.stage != Stage.BUZZED) return@update s
        s.copy(stage = Stage.ANSWER, buzzerId = null, foundById = null, timerLeftMs = s.timeLeftMs(), timerEndsAt = null)
    }

    /** Passe tout de suite à la question suivante, sans attendre. */
    fun next() = update { s -> if (s.stage == Stage.ANSWER) nextQuestion(s) else s }

    fun finishEarly() = update { s -> if (s.stage in PLAYING) s.copy(stage = Stage.FINISHED, timerEndsAt = null) else s }

    /** Retour au salon avec les mêmes joueurs, pour une nouvelle partie. */
    fun backToLobby() = update { s ->
        s.copy(stage = Stage.LOBBY, players = s.players.map { it.copy(score = 0) }, questions = emptyList(), index = 0,
            buzzerId = null, lockedUntil = emptyMap(), foundById = null, timerEndsAt = null, timeUp = false)
    }

    fun kick(playerId: Int) {
        var token: String? = null
        update { s ->
            val p = s.player(playerId) ?: return@update s
            token = p.token
            val rest = s.copy(players = s.players - p, lockedUntil = s.lockedUntil - playerId)
            if (s.stage == Stage.BUZZED && s.buzzerId == playerId) {
                // Il avait la main : le chrono repart pour les autres
                rest.copy(stage = Stage.OPEN, buzzerId = null, timerEndsAt = nowMillis() + s.timerLeftMs)
            } else {
                rest
            }
        }
        token?.let { server?.kick(it) }
    }

    fun reset() = update {
        GameState(questionCount = it.questionCount, timerSeconds = it.timerSeconds, categories = it.categories, themeIndex = it.themeIndex)
    }

    private fun startQuestion(s: GameState, index: Int): GameState {
        unlockJobs.values.forEach { it.cancel() }
        unlockJobs.clear()
        val total = s.timerSeconds * 1000L
        val trackId = s.questions.getOrNull(index)?.trackId
        val audio = trackId?.let { freshPreview(it) }
        if (trackId != null && audio == null) fetchPreview(index, trackId)
        // Prépare le lien du prochain morceau pendant la question en cours
        s.questions.drop(index + 1).firstNotNullOfOrNull { it.trackId }?.let { next ->
            if (freshPreview(next) == null) scope.launch { previewOf(next)?.let { previews[next] = it to nowMillis() } }
        }
        return s.copy(
            audioUrl = audio,
            stage = Stage.OPEN,
            index = index,
            buzzerId = null,
            lockedUntil = emptyMap(),
            foundById = null,
            timeUp = false,
            timerLeftMs = total,
            timerEndsAt = nowMillis() + total,
        )
    }

    /** Lien d'extrait encore valable (obtenu il y a moins de 10 minutes ; il expire au bout d'environ 15). */
    private fun freshPreview(trackId: Long): String? =
        previews[trackId]?.takeIf { nowMillis() - it.second < PREVIEW_MAX_AGE_MS }?.first

    private fun fetchPreview(index: Int, trackId: Long) {
        scope.launch {
            val url = previewOf(trackId) ?: return@launch
            previews[trackId] = url to nowMillis()
            update { s -> if (s.index == index && s.questions.getOrNull(index)?.trackId == trackId) s.copy(audioUrl = url) else s }
        }
    }

    private fun nextQuestion(s: GameState): GameState =
        if (s.isLastQuestion) s.copy(stage = Stage.FINISHED) else startQuestion(s, s.index + 1)

    private fun onTimeUp() = update { s ->
        val endsAt = s.timerEndsAt
        when {
            s.stage != Stage.OPEN || endsAt == null || nowMillis() < endsAt -> s
            // Un buzz est arrivé juste avant la fin : il est départagé normalement
            pendingBuzzes.isNotEmpty() -> s
            else -> s.copy(stage = Stage.ANSWER, timerEndsAt = null, timerLeftMs = 0, timeUp = true, foundById = null)
        }
    }

    // --- Messages des téléphones -------------------------------------------------

    override fun onJoin(name: String, token: String?): QuizServer.JoinResult = synchronized(lock) {
        val s = _state.value
        if (s.stage == Stage.SETUP) return QuizServer.JoinResult.Rejected("Aucune partie en cours.")
        s.players.firstOrNull { token != null && it.token == token }?.let {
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
        if (player.id in s.lockedUntil || player.id in pendingBuzzes) return
        // Instant estimé de l'appui : on retire le délai réseau propre à ce téléphone
        val pressedAt = nowMillis() - oneWayMillis
        val endsAt = s.timerEndsAt
        if (endsAt != null && pressedAt > endsAt) return
        pendingBuzzes[player.id] = pressedAt
        if (buzzWindow == null) {
            buzzWindow = scope.launch {
                delay(BUZZ_WINDOW_MS)
                resolveBuzz()
            }
        }
    }

    /** Fin de la fenêtre de départage : le buzz appuyé le plus tôt prend la main et le chrono s'arrête. */
    private fun resolveBuzz() = update { s ->
        val winner = pendingBuzzes.minByOrNull { it.value }
        pendingBuzzes.clear()
        buzzWindow = null
        if (s.stage != Stage.OPEN) return@update s
        if (winner == null || s.player(winner.key) == null) {
            // Buzz annulé (joueur retiré) alors que le temps est écoulé : la question s'arrête
            val endsAt = s.timerEndsAt
            return@update if (endsAt != null && nowMillis() >= endsAt) {
                s.copy(stage = Stage.ANSWER, timerEndsAt = null, timerLeftMs = 0, timeUp = true, foundById = null)
            } else s
        }
        // Le chrono est arrêté à l'instant de l'appui, pas à l'arrivée du buzz
        val left = s.timerEndsAt?.let { (it - winner.value).coerceAtLeast(0) } ?: s.timerLeftMs
        s.copy(stage = Stage.BUZZED, buzzerId = winner.key, timerEndsAt = null, timerLeftMs = left)
    }

    override fun onConnectedChanged(tokens: Set<String>) = update { it.copy(connected = tokens) }

    /** Une TV vient de se connecter : on renvoie l'état, avec un chrono à jour. */
    override fun onTvConnected() = update { it }

    // --- Vues envoyées aux pages web --------------------------------------------

    private fun publish(s: GameState) {
        val srv = server ?: return
        val timer = timerView(s)
        val views = s.players.associate { it.token to playerView(s, it, timer) }
        srv.publish(views, tvView(s, timer))
    }

    private fun phaseOf(stage: Stage) = when (stage) {
        Stage.SETUP, Stage.LOBBY -> Phase.LOBBY
        Stage.OPEN, Stage.BUZZED -> Phase.QUESTION
        Stage.ANSWER -> Phase.ANSWER
        Stage.FINISHED -> Phase.FINISHED
    }

    private fun timerView(s: GameState) =
        if (s.stage in PLAYING) TimerView(totalMs = s.timerSeconds * 1000L, leftMs = s.timeLeftMs(), running = s.timerRunning) else null

    private fun answerOf(s: GameState) = if (s.stage == Stage.ANSWER) s.question?.answer else null

    private fun playerView(s: GameState, p: Player, timer: TimerView?) = PlayerView(
        name = p.name,
        score = p.score,
        phase = phaseOf(s.stage),
        questionNumber = s.index + 1,
        totalQuestions = s.questions.size,
        question = s.question?.text?.takeIf { s.stage in PLAYING },
        category = s.question?.category?.let { "${it.emoji} ${it.label}" }?.takeIf { s.stage in PLAYING },
        clue = s.question?.clue?.takeIf { s.stage in PLAYING },
        items = s.question?.items?.takeIf { s.stage in PLAYING }.orEmpty(),
        image = s.question?.image?.takeIf { s.stage in PLAYING },
        canBuzz = s.stage == Stage.OPEN && p.id !in s.lockedUntil,
        buzzerName = s.player(s.buzzerId)?.name?.takeIf { s.stage == Stage.BUZZED },
        youBuzzed = s.stage == Stage.BUZZED && s.buzzerId == p.id,
        lockedOut = p.id in s.lockedUntil,
        lockedMs = s.lockedUntil[p.id]?.let { (it - nowMillis()).coerceAtLeast(0) } ?: 0,
        answer = answerOf(s),
        foundBy = s.player(s.foundById)?.name,
        timeUp = s.timeUp,
        timer = timer,
        ranking = s.ranking.map { RankEntry(it.name, it.score, isYou = it.id == p.id) },
    )

    private fun tvView(s: GameState, timer: TimerView?) = TvView(
        phase = phaseOf(s.stage),
        players = s.players.map { TvPlayer(it.name, connected = it.token in s.connected) },
        questionNumber = s.index + 1,
        totalQuestions = s.questions.size,
        question = s.question?.text?.takeIf { s.stage in PLAYING },
        category = s.question?.category?.let { "${it.emoji} ${it.label}" }?.takeIf { s.stage in PLAYING },
        clue = s.question?.clue?.takeIf { s.stage in PLAYING },
        items = s.question?.items?.takeIf { s.stage in PLAYING }.orEmpty(),
        image = s.question?.image?.takeIf { s.stage in PLAYING },
        frames = s.question?.frames?.takeIf { s.stage in PLAYING }.orEmpty(),
        // L'extrait se met en pause quand un joueur a la main et continue pendant la révélation
        video = s.question?.video?.takeIf { s.stage in PLAYING }?.let {
            VideoView(youtubeId = it.youtubeId, start = it.start, key = s.index, playing = s.stage == Stage.OPEN || s.stage == Stage.ANSWER)
        },
        // La musique joue sur la TV, se tait quand un joueur a la main et continue pendant la révélation
        audio = s.audioUrl?.takeIf { s.stage in PLAYING }
            ?.let { AudioView(url = it, key = s.index, playing = s.stage == Stage.OPEN || s.stage == Stage.ANSWER) },
        buzzerName = s.player(s.buzzerId)?.name?.takeIf { s.stage == Stage.BUZZED },
        lockedOut = s.players.filter { it.id in s.lockedUntil }.map { it.name },
        answer = answerOf(s),
        foundBy = s.player(s.foundById)?.name,
        timeUp = s.timeUp,
        timer = timer,
        ranking = s.ranking.map { RankEntry(it.name, it.score) },
    )

    companion object {
        const val MAX_PLAYERS = 10
        const val MIN_QUESTIONS = 3
        const val MAX_QUESTIONS = 50
        private const val PREVIEW_MAX_AGE_MS = 10 * 60_000L
        const val MIN_TIMER = 5
        const val MAX_TIMER = 60
        const val TIMER_STEP = 5
        /** Durée d'affichage de la réponse avant la question suivante. */
        const val ANSWER_DELAY_MS = 5_000L
        /** Durée pendant laquelle un joueur ne peut plus buzzer après une mauvaise réponse. */
        const val WRONG_LOCK_MS = 5_000L
        private const val MAX_NAME_LENGTH = 16
        /** Délai pendant lequel des buzz quasi simultanés sont départagés selon le délai réseau de chacun. */
        private const val BUZZ_WINDOW_MS = 150L
        private val PLAYING = setOf(Stage.OPEN, Stage.BUZZED, Stage.ANSWER)
    }
}
