package com.panzane.quiz.game

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.panzane.quiz.net.QuizHostService
import com.panzane.quiz.net.QuizServer
import com.panzane.quiz.net.localIpv4Address
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Relie le jeu, le serveur local et le service au premier plan au cycle de vie de l'écran. */
class QuizViewModel(app: Application) : AndroidViewModel(app) {

    val game = QuizGame(viewModelScope)
    val state = game.state
    private var server: QuizServer? = null

    fun createGame(timerSeconds: Int, questionCount: Int) {
        game.createGame(timerSeconds, questionCount)
        QuizHostService.start(getApplication())
        viewModelScope.launch(Dispatchers.IO) { startServer() }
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
