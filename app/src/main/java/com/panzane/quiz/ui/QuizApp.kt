package com.panzane.quiz.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.panzane.quiz.game.GameState
import com.panzane.quiz.game.QuizGame
import com.panzane.quiz.game.QuizViewModel
import com.panzane.quiz.game.Stage
import com.panzane.quiz.game.demoQuestions

@Composable
fun QuizApp(vm: QuizViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var confirmQuit by remember { mutableStateOf(false) }

    // Android 13+ : autorise la notification « Partie en cours »
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    BackHandler(enabled = state.stage != Stage.SETUP) { confirmQuit = true }
    if (confirmQuit) {
        AlertDialog(
            onDismissRequest = { confirmQuit = false },
            title = { Text("Quitter la partie ?") },
            text = { Text("La TV et les téléphones des joueurs seront déconnectés.") },
            confirmButton = { TextButton(onClick = { confirmQuit = false; vm.quitGame() }) { Text("Quitter") } },
            dismissButton = { TextButton(onClick = { confirmQuit = false }) { Text("Continuer") } },
        )
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(QuizColors.Background)
            .safeDrawingPadding()
            .padding(20.dp),
    ) {
        when (state.stage) {
            Stage.SETUP -> SetupScreen(onCreate = vm::createGame)
            Stage.LOBBY -> LobbyScreen(state, vm.game, onRetry = vm::refreshAddress)
            Stage.OPEN, Stage.BUZZED, Stage.ANSWER -> GameScreen(state, vm.game)
            Stage.FINISHED -> ResultsScreen(state, vm.game, onQuit = { confirmQuit = true })
        }
    }
}

@Composable
private fun SetupScreen(onCreate: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Panzane Quiz", fontSize = 40.sp, fontWeight = FontWeight.Black, color = QuizColors.Accent)
        Spacer(Modifier.height(8.dp))
        Text("Le quiz avec buzzers sur téléphone", color = QuizColors.Muted)
        Spacer(Modifier.height(48.dp))
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(16) },
            label = { Text("Ton prénom (tu joues aussi)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) onCreate(name) }),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(20.dp))
        BigButton("Créer la partie", enabled = name.isNotBlank()) { onCreate(name) }
    }
}

@Composable
private fun LobbyScreen(state: GameState, game: QuizGame, onRetry: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Title("Salon")
        val address = state.address
        if (address == null) {
            InfoCard {
                Text(state.error ?: "Démarrage…", color = if (state.error != null) QuizColors.Bad else QuizColors.Muted)
                if (state.error != null) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = onRetry) { Text("Réessayer") }
                }
            }
        } else {
            InfoCard {
                Text("📺  Sur la TV, ouvre le navigateur à l'adresse :", color = QuizColors.Muted)
                Spacer(Modifier.height(6.dp))
                // « http:// » en entier : sinon certains navigateurs tentent https:// (ERR_SSL_PROTOCOL_ERROR)
                Text("$address/tv", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = QuizColors.Accent)
                Spacer(Modifier.height(6.dp))
                Text("Tape bien « http:// » au début, pas « https:// ».", color = QuizColors.Muted, fontSize = 14.sp)
            }
            Spacer(Modifier.height(12.dp))
            InfoCard {
                Text("📱  Les joueurs scannent ce QR code (aussi affiché sur la TV) :", color = QuizColors.Muted)
                Spacer(Modifier.height(10.dp))
                QrCode("$address/", 180.dp, Modifier.align(Alignment.CenterHorizontally))
            }
        }
        Spacer(Modifier.height(20.dp))
        Text("Joueurs (${state.players.size}/${QuizGame.MAX_PLAYERS})", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Spacer(Modifier.height(8.dp))
        state.players.forEach { p ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val online = p.isHost || p.token in state.connected
                Box(Modifier.size(10.dp).clip(CircleShape).background(if (online) QuizColors.Good else QuizColors.Muted))
                Spacer(Modifier.size(10.dp))
                Text(p.name + if (p.isHost) "  (toi)" else "", Modifier.weight(1f), fontSize = 18.sp)
                if (!p.isHost) TextButton(onClick = { game.kick(p.id) }) { Text("Retirer", color = QuizColors.Muted) }
            }
        }
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Questions : ", fontSize = 18.sp)
            TextButton(onClick = { game.setQuestionCount(state.questionCount - 1) }) { Text("−", fontSize = 24.sp) }
            Text("${state.questionCount}", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = { game.setQuestionCount(state.questionCount + 1) }) { Text("+", fontSize = 24.sp) }
            Text("(max ${demoQuestions.size})", color = QuizColors.Muted)
        }
        Spacer(Modifier.height(20.dp))
        BigButton("Lancer la partie", enabled = state.players.size >= 2) { game.start() }
        if (state.players.size < 2) {
            Text("Il faut au moins un autre joueur.", color = QuizColors.Muted, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun GameScreen(state: GameState, game: QuizGame) {
    val host = state.host ?: return
    val buzzer = state.player(state.buzzerId)
    val found = state.player(state.foundById)
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(state.buzzerId) { if (state.buzzerId != null) haptics.performHapticFeedback(HapticFeedbackType.LongPress) }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Question ${state.index + 1} / ${state.questions.size}", color = QuizColors.Muted, modifier = Modifier.weight(1f))
            Text("${host.score} pt${if (host.score > 1) "s" else ""}", color = QuizColors.Accent, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(12.dp))
        Text(state.question?.text.orEmpty(), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        if (state.revealed) {
            InfoCard {
                Text("Réponse", color = QuizColors.Muted)
                Text(state.question?.answer.orEmpty(), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = QuizColors.Good)
            }
        }

        // Zone centrale : buzzer de l'hôte ou état du buzz
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when (state.stage) {
                Stage.OPEN -> {
                    val locked = host.id in state.lockedOut
                    HostBuzzer(enabled = !locked, label = if (locked) "Bloqué" else "BUZZ", onBuzz = game::hostBuzz)
                }
                Stage.BUZZED -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("🔔", fontSize = 56.sp)
                    Text(if (buzzer?.isHost == true) "Tu as la main !" else "${buzzer?.name} a la main",
                        fontSize = 30.sp, fontWeight = FontWeight.Black, color = QuizColors.Buzzer, textAlign = TextAlign.Center)
                    Text("Réponse à l'oral", color = QuizColors.Muted)
                }
                else -> Text(
                    if (found != null) "✅ ${found.name} a trouvé !" else "Personne n'a trouvé",
                    fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                )
            }
        }

        // Commandes de l'hôte
        when (state.stage) {
            Stage.OPEN -> {
                if (state.lockedOut.isNotEmpty()) {
                    Text("Bloqués : " + state.players.filter { it.id in state.lockedOut }.joinToString { it.name },
                        color = QuizColors.Muted, modifier = Modifier.padding(bottom = 8.dp))
                }
                OutlinedButton(onClick = game::reveal, modifier = Modifier.fillMaxWidth()) { Text("Personne ne trouve : révéler la réponse") }
            }
            Stage.BUZZED -> {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BigButton("Faux", color = QuizColors.Bad, modifier = Modifier.weight(1f)) { game.markWrong() }
                    BigButton("Juste", color = QuizColors.Good, modifier = Modifier.weight(1f)) { game.markCorrect() }
                }
                if (!state.revealed) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = game::reveal, modifier = Modifier.fillMaxWidth()) { Text("Pas sûr ? Révéler la réponse") }
                }
            }
            else -> BigButton(if (state.isLastQuestion) "Voir le classement" else "Question suivante") { game.next() }
        }
        TextButton(onClick = game::finishEarly, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Terminer la partie maintenant", color = QuizColors.Muted)
        }
    }
}

@Composable
private fun HostBuzzer(enabled: Boolean, label: String, onBuzz: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    var pressed by remember { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxWidth(0.7f)
            .aspectRatio(1f)
            .clip(CircleShape)
            .background(if (!enabled) QuizColors.Surface else if (pressed) QuizColors.Buzzer.copy(alpha = 0.7f) else QuizColors.Buzzer)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                // Buzz dès que le doigt touche l'écran, sans attendre qu'il se lève
                detectTapGestures(onPress = {
                    pressed = true
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onBuzz()
                    tryAwaitRelease()
                    pressed = false
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 40.sp, fontWeight = FontWeight.Black, color = if (enabled) Color.White else QuizColors.Muted)
    }
}

@Composable
private fun ResultsScreen(state: GameState, game: QuizGame, onQuit: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Title("Classement")
        val medals = listOf("🥇", "🥈", "🥉")
        state.ranking.forEachIndexed { i, p ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(medals.getOrElse(i) { "${i + 1}." }, fontSize = 24.sp, modifier = Modifier.size(48.dp))
                Text(p.name, fontSize = 22.sp, modifier = Modifier.weight(1f), fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Normal)
                Text("${p.score}", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = QuizColors.Accent)
            }
        }
        Spacer(Modifier.height(32.dp))
        BigButton("Nouvelle partie") { game.backToLobby() }
        TextButton(onClick = onQuit) { Text("Quitter", color = QuizColors.Muted) }
    }
}

// --- Petits composants -----------------------------------------------------------

@Composable
private fun Title(text: String) {
    Text(text, fontSize = 32.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(bottom = 16.dp))
}

@Composable
private fun InfoCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = QuizColors.Surface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) { Column(Modifier.padding(16.dp).fillMaxWidth(), content = content) }
}

@Composable
private fun BigButton(
    text: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    enabled: Boolean = true,
    color: Color = QuizColors.Accent,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = QuizColors.Background),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.height(60.dp),
    ) { Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
}
