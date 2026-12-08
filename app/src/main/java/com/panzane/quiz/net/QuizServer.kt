package com.panzane.quiz.net

import io.ktor.http.ContentType
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.origin
import io.ktor.http.CacheControl
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.cacheControl
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.DefaultWebSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Petit serveur web lancé sur le téléphone hôte. Il sert la page joueur (« / ») et la page TV
 * (« /tv »), puis échange avec elles par WebSocket. Les décisions de jeu sont déléguées à [handler].
 */
class QuizServer(
    private val playerHtml: String,
    private val tvHtml: String,
    private val handler: Handler,
    /** Lit une image embarquée dans l'appli (dossier assets/img), ou null si elle n'existe pas. */
    private val image: (String) -> ByteArray?,
) {

    interface Handler {
        /** Appelé depuis un thread du serveur ; doit être thread-safe. */
        fun onJoin(name: String, token: String?): JoinResult

        /** [oneWayMillis] : délai estimé entre l'appui sur le téléphone et l'arrivée du buzz. */
        fun onBuzz(token: String, oneWayMillis: Long)

        fun onConnectedChanged(tokens: Set<String>)

        /** Une TV vient de se connecter. */
        fun onTvConnected()
    }

    sealed interface JoinResult {
        data class Accepted(val token: String) : JoinResult
        data class Rejected(val reason: String) : JoinResult
    }

    private var engine: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private val nextId = AtomicLong()
    private val sessions = ConcurrentHashMap<Long, DefaultWebSocketSession>()
    private val tvSessions = ConcurrentHashMap<Long, DefaultWebSocketSession>()
    /** Session -> token du joueur, une fois inscrit. */
    private val tokens = ConcurrentHashMap<Long, String>()
    /** Délai aller-retour lissé de chaque session, en millisecondes. */
    private val roundTrips = ConcurrentHashMap<Long, Double>()
    private val lastViews = ConcurrentHashMap<String, PlayerView>()
    @Volatile private var lastTv: TvView? = null

    var port: Int? = null
        private set

    /** Démarre le serveur sur le premier port libre à partir de [PREFERRED_PORT]. Bloquant. */
    fun start(): Int {
        port?.let { return it }
        var lastError: Exception? = null
        for (candidate in PREFERRED_PORT until PREFERRED_PORT + 10) {
            try {
                engine = embeddedServer(CIO, port = candidate, host = "0.0.0.0") {
                    install(WebSockets) {
                        pingPeriodMillis = 5_000
                        timeoutMillis = 15_000
                    }
                    routing {
                        get("/") { call.respondText(playerHtml, ContentType.Text.Html) }
                        get("/tv") { call.respondText(tvHtml, ContentType.Text.Html) }
                        get("/qr.svg") {
                            // Adresse de la page joueur, telle que la TV voit le téléphone hôte
                            val o = call.request.origin
                            call.respondText(qrSvg("http://${o.localAddress}:${o.localPort}/"), ContentType.Image.SVG)
                        }
                        get("/img/{path...}") {
                            // Drapeaux et formes de pays : uniquement des fichiers simples du dossier img
                            val path = call.parameters.getAll("path").orEmpty().joinToString("/")
                            val bytes = path.takeIf { IMAGE_PATH.matches(it) }?.let(image)
                            if (bytes == null) {
                                call.respondText("Introuvable", status = HttpStatusCode.NotFound)
                            } else {
                                call.response.cacheControl(CacheControl.MaxAge(maxAgeSeconds = 86_400))
                                call.respondBytes(bytes, ContentType.Image.SVG)
                            }
                        }
                        webSocket("/ws") { handlePlayer(this) }
                        webSocket("/ws/tv") { handleTv(this) }
                    }
                }.start(wait = false)
                port = candidate
                return candidate
            } catch (e: Exception) {
                lastError = e
                engine?.stop(0, 0)
                engine = null
            }
        }
        throw lastError ?: IllegalStateException("Aucun port disponible")
    }

    fun stop() {
        engine?.stop(500, 1000)
        engine = null
        port = null
        sessions.clear()
        tvSessions.clear()
        tokens.clear()
        roundTrips.clear()
        lastViews.clear()
        lastTv = null
    }

    /** Met à jour l'écran de chaque joueur et de la TV ; seuls les états qui ont changé sont envoyés. */
    fun publish(views: Map<String, PlayerView>, tv: TvView) {
        views.forEach { (token, view) ->
            if (lastViews.put(token, view) != view) sendTo(token, view)
        }
        lastViews.keys.retainAll(views.keys)
        if (tv != lastTv) {
            lastTv = tv
            val text = encode(tv)
            tvSessions.values.forEach { it.outgoing.trySend(Frame.Text(text)) }
        }
    }

    /** Déconnecte un joueur retiré par l'hôte. */
    fun kick(token: String) {
        lastViews.remove(token)
        sessionsOf(token).forEach { (id, session) ->
            session.outgoing.trySend(Frame.Text(encode(KickedMessage)))
            tokens.remove(id)
        }
        refreshConnected()
    }

    private suspend fun handlePlayer(session: DefaultWebSocketSession) {
        val id = nextId.incrementAndGet()
        sessions[id] = session
        val pings = ConcurrentHashMap<Long, Long>()
        // Mesure régulière du délai réseau, pour départager équitablement les buzz
        val pinger = session.launch {
            var n = 0L
            while (isActive) {
                n++
                pings[n] = System.nanoTime()
                session.outgoing.trySend(Frame.Text(encode(PingMessage(n))))
                delay(if (n < 5) 300 else 2_000)
            }
        }
        try {
            for (frame in session.incoming) {
                if (frame !is Frame.Text) continue
                val message = runCatching {
                    protocolJson.decodeFromString(ClientMessage.serializer(), frame.readText())
                }.getOrNull() ?: continue
                when (message) {
                    is JoinMessage -> when (val result = handler.onJoin(message.name, message.token)) {
                        is JoinResult.Accepted -> {
                            tokens[id] = result.token
                            session.send(WelcomeMessage(result.token))
                            lastViews[result.token]?.let { session.send(it) }
                            refreshConnected()
                        }
                        is JoinResult.Rejected -> session.send(RejectedMessage(result.reason))
                    }
                    BuzzMessage -> tokens[id]?.let { token ->
                        val rtt = roundTrips[id] ?: DEFAULT_RTT_MS
                        handler.onBuzz(token, (rtt / 2).toLong())
                    }
                    is PongMessage -> pings.remove(message.id)?.let { sentAt ->
                        val sample = (System.nanoTime() - sentAt) / 1_000_000.0
                        // Les mesures aberrantes (téléphone occupé) sont écrêtées
                        val clipped = sample.coerceAtMost(MAX_RTT_MS)
                        roundTrips[id] = roundTrips[id]?.let { it * 0.7 + clipped * 0.3 } ?: clipped
                    }
                }
            }
        } finally {
            pinger.cancel()
            sessions.remove(id)
            tokens.remove(id)
            roundTrips.remove(id)
            refreshConnected()
        }
    }

    private suspend fun handleTv(session: DefaultWebSocketSession) {
        val id = nextId.incrementAndGet()
        tvSessions[id] = session
        lastTv?.let { session.send(it) }
        handler.onTvConnected()
        try {
            for (frame in session.incoming) { /* la TV ne fait qu'afficher */ }
        } finally {
            tvSessions.remove(id)
        }
    }

    private fun sendTo(token: String, message: ServerMessage) {
        val text = encode(message)
        sessionsOf(token).forEach { (_, session) -> session.outgoing.trySend(Frame.Text(text)) }
    }

    private fun sessionsOf(token: String): List<Pair<Long, DefaultWebSocketSession>> =
        tokens.filterValues { it == token }.keys.mapNotNull { id -> sessions[id]?.let { id to it } }

    private fun DefaultWebSocketSession.send(message: ServerMessage) {
        outgoing.trySend(Frame.Text(encode(message)))
    }

    private fun refreshConnected() = handler.onConnectedChanged(tokens.values.toSet())

    private fun encode(message: ServerMessage) = protocolJson.encodeToString(ServerMessage.serializer(), message)

    companion object {
        const val PREFERRED_PORT = 8080
        private val IMAGE_PATH = Regex("[a-z]+/[a-z0-9_-]+\\.svg")
        private const val DEFAULT_RTT_MS = 60.0
        private const val MAX_RTT_MS = 400.0
    }
}
