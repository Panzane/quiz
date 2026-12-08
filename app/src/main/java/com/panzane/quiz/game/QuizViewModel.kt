package com.panzane.quiz.game

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.panzane.quiz.data.Deezer
import com.panzane.quiz.data.blindtestThemes
import com.panzane.quiz.net.QuizHostService
import com.panzane.quiz.net.QuizServer
import com.panzane.quiz.net.localIpv4Address
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Relie le jeu, le serveur local et le service au premier plan au cycle de vie de l'écran. */
class QuizViewModel(app: Application) : AndroidViewModel(app) {

    val game = QuizGame(viewModelScope, previewOf = Deezer::preview)
    val state = game.state
    private var server: QuizServer? = null

    /** Lancement en cours (chargement des musiques) et éventuelle erreur à afficher dans le salon. */
    data class Launch(val loading: Boolean = false, val error: String? = null)
    private val _launch = MutableStateFlow(Launch())
    val launch: StateFlow<Launch> = _launch.asStateFlow()

    fun createGame(settings: Settings) {
        game.createGame(settings)
        QuizHostService.start(getApplication())
        viewModelScope.launch(Dispatchers.IO) { startServer() }
    }

    /** Lance la partie, après avoir chargé les musiques si le blindtest est au programme. */
    fun startGame() {
        if (_launch.value.loading) return
        val s = state.value
        if (Category.BLINDTEST !in s.categories) {
            game.start(emptyList())
            return
        }
        _launch.value = Launch(loading = true)
        viewModelScope.launch {
            val songs = runCatching { Deezer.songs(blindtestThemes[s.themeIndex]) }.getOrNull()
            if (songs.isNullOrEmpty()) {
                _launch.value = Launch(error = "Impossible de charger les musiques du blindtest. Vérifie la connexion internet du téléphone, ou décoche le blindtest.")
            } else {
                _launch.value = Launch()
                game.start(songs)
            }
        }
    }

    /** (Re)vérifie l'adresse du téléphone, par exemple après s'être connecté au wifi. */
    fun refreshAddress() {
        viewModelScope.launch(Dispatchers.IO) { startServer() }
    }

    private fun startServer() {
        val srv = server ?: run {
            val assets = getApplication<Application>().assets
            QuizServer(
                playerHtml = assets.open("player.html").bufferedReader().readText(),
                tvHtml = assets.open("tv.html").bufferedReader().readText(),
                handler = game,
                image = { path -> runCatching { assets.open("img/$path").use { it.readBytes() } }.getOrNull() },
            ).also { server = it; game.server = it }
        }
        val port = runCatching { srv.start() }.getOrElse {
            game.setAddress(null, "Impossible de démarrer le serveur : ${it.message}")
            return
        }
        val ip = localIpv4Address()
        if (ip == null) {
            game.setAddress(null, "Ce téléphone n'est connecté à aucun wifi. Connecte-le au wifi de la TV, puis réessaie.")
        } else {
            game.setAddress("http://$ip:$port", null)
        }
    }

    fun quitGame() {
        game.reset()
        stopServer()
    }

    private fun stopServer() {
        server?.let { srv -> Thread { srv.stop() }.start() }
        server = null
        game.server = null
        QuizHostService.stop(getApplication())
    }

    override fun onCleared() {
        stopServer()
    }
}
