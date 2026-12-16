package com.panzane.quiz.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.panzane.quiz.game.GameState
import com.panzane.quiz.game.QuizGame
import com.panzane.quiz.game.QuizViewModel
import com.panzane.quiz.game.Stage
import com.panzane.quiz.game.Category
import com.panzane.quiz.game.Settings
import com.panzane.quiz.data.blindtestThemes
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.semantics.Role
import com.panzane.quiz.game.nowMillis

@Composable
fun QuizApp(vm: QuizViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val launch by vm.launch.collectAsStateWithLifecycle()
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
            Stage.LOBBY -> LobbyScreen(state, vm.game, launch, onStart = vm::startGame, onRetry = vm::refreshAddress)
            Stage.OPEN, Stage.BUZZED, Stage.ANSWER -> GameScreen(state, vm.game)
            Stage.FINISHED -> ResultsScreen(state, vm.game, onQuit = { confirmQuit = true })
        }
    }
}

@Composable
private fun SetupScreen(onCreate: (Settings) -> Unit) {
    var settings by remember { mutableStateOf(Settings(15, 10, Category.entries.toSet(), 0)) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(24.dp))
        Text("Panzane Quiz", fontSize = 40.sp, fontWeight = FontWeight.Black, color = QuizColors.Accent)
        Spacer(Modifier.height(8.dp))
        Text("Tu es le maître du jeu : tu valides les réponses des joueurs.", color = QuizColors.Muted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        SettingsCard(settings) { settings = it }
        Spacer(Modifier.height(24.dp))
        BigButton("Créer la partie") { onCreate(settings) }
    }
}

/** Réglages de la partie : catégories, thème du blindtest, chrono, nombre de questions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsCard(settings: Settings, onChange: (Settings) -> Unit) {
    InfoCard {
        CategoriesHeader(
            count = settings.categories.size,
            onAll = { onChange(settings.copy(categories = Category.entries.toSet())) },
            // Une partie demande au moins une catégorie : « Aucune » garde la première
            onNone = { onChange(settings.copy(categories = setOf(Category.entries.first()))) },
        )
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Category.entries.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { c ->
                        val on = c in settings.categories
                        CategoryTile(c, on, Modifier.weight(1f)) {
                            val next = if (on) settings.categories - c else settings.categories + c
                            if (next.isNotEmpty()) onChange(settings.copy(categories = next))
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        if (Category.BLINDTEST in settings.categories) {
            Spacer(Modifier.height(12.dp))
            Text("Thème du blindtest", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                blindtestThemes.forEachIndexed { i, theme ->
                    FilterChip(
                        selected = i == settings.themeIndex,
                        onClick = { onChange(settings.copy(themeIndex = i)) },
                        label = { Text(theme.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = QuizColors.Buzzer,
                            selectedLabelColor = Color.White,
                            labelColor = Color.White,
                        ),
                    )
                }
            }
            Text("Les musiques sont jouées par la TV et nécessitent internet.", color = QuizColors.Muted, fontSize = 13.sp)
        }
        Spacer(Modifier.height(12.dp))
        Stepper(
            label = "Chrono par question",
            value = "${settings.timerSeconds} s",
            onMinus = { onChange(settings.copy(timerSeconds = (settings.timerSeconds - QuizGame.TIMER_STEP).coerceAtLeast(QuizGame.MIN_TIMER))) },
            onPlus = { onChange(settings.copy(timerSeconds = (settings.timerSeconds + QuizGame.TIMER_STEP).coerceAtMost(QuizGame.MAX_TIMER))) },
        )
        Stepper(
            label = "Nombre de questions",
            value = "${settings.questionCount}",
            onMinus = { onChange(settings.copy(questionCount = (settings.questionCount - 1).coerceAtLeast(QuizGame.MIN_QUESTIONS))) },
            onPlus = { onChange(settings.copy(questionCount = (settings.questionCount + 1).coerceAtMost(QuizGame.MAX_QUESTIONS))) },
        )
    }
}

/** Titre « Catégories » avec le nombre choisi et les raccourcis Tout / Aucune. */
@Composable
private fun CategoriesHeader(count: Int, onAll: () -> Unit, onNone: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Catégories", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(8.dp))
        Text(
            "$count / ${Category.entries.size}",
            color = QuizColors.Background, fontSize = 12.sp, fontWeight = FontWeight.Black,
            modifier = Modifier.clip(CircleShape).background(QuizColors.Accent).padding(horizontal = 9.dp, vertical = 2.dp),
        )
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onAll) { Text("Tout", color = QuizColors.Accent, fontWeight = FontWeight.Bold) }
        TextButton(onClick = onNone) { Text("Aucune", color = QuizColors.Muted, fontWeight = FontWeight.Bold) }
    }
}

/** Tuile de catégorie : jaune avec un badge ✓ quand elle est choisie, sombre avec un emoji grisé sinon. */
@Composable
private fun CategoryTile(c: Category, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .clip(shape)
                .background(if (on) QuizColors.Accent else TileOff)
                .border(2.dp, if (on) QuizColors.Accent else TileOffBorder, shape)
                .toggleable(value = on, role = Role.Checkbox, onValueChange = { onClick() })
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(c.emoji, fontSize = 24.sp, modifier = if (on) Modifier else Modifier.grayscale().alpha(0.45f))
            Spacer(Modifier.width(10.dp))
            Text(
                c.label,
                color = if (on) QuizColors.Background else QuizColors.Muted,
                fontSize = 14.sp,
                lineHeight = 17.sp,
                fontWeight = if (on) FontWeight.ExtraBold else FontWeight.Medium,
            )
        }
        if (on) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 6.dp, y = (-6).dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(QuizColors.Background)
                    .border(2.dp, QuizColors.Accent, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.size(12.dp)) {
                    val path = Path().apply {
                        moveTo(size.width * 0.21f, size.height * 0.52f)
                        lineTo(size.width * 0.40f, size.height * 0.71f)
                        lineTo(size.width * 0.79f, size.height * 0.31f)
                    }
                    drawPath(path, QuizColors.Accent, style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
        }
    }
}

private val TileOff = Color(0xFF1A1638)
private val TileOffBorder = Color(0xFF2E2858)

/** Affiche le contenu en niveaux de gris. */
private fun Modifier.grayscale() = drawWithContent {
    val paint = Paint().apply { colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) }
    drawIntoCanvas { it.saveLayer(Rect(Offset.Zero, size), paint) }
    drawContent()
    drawIntoCanvas { it.restore() }
}

@Composable
private fun LobbyScreen(state: GameState, game: QuizGame, launch: QuizViewModel.Launch, onStart: () -> Unit, onRetry: () -> Unit) {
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
        if (state.players.isEmpty()) Text("En attente des joueurs…", color = QuizColors.Muted)
        state.players.forEach { p ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                val online = p.token in state.connected
                Box(Modifier.size(10.dp).clip(CircleShape).background(if (online) QuizColors.Good else QuizColors.Muted))
                Spacer(Modifier.size(10.dp))
                Text(p.name, Modifier.weight(1f), fontSize = 18.sp)
                TextButton(onClick = { game.kick(p.id) }) { Text("Retirer", color = QuizColors.Muted) }
            }
        }
        Spacer(Modifier.height(16.dp))
        SettingsCard(state.settings, game::setSettings)
        Spacer(Modifier.height(20.dp))
        if (launch.error != null) {
            Text(launch.error, color = QuizColors.Bad, modifier = Modifier.padding(bottom = 8.dp))
        }
        BigButton(
            if (launch.loading) "Chargement en ligne…" else "Lancer la partie",
            enabled = state.players.isNotEmpty() && !launch.loading,
            onClick = onStart,
        )
    }
}

@Composable
private fun GameScreen(state: GameState, game: QuizGame) {
    val buzzer = state.player(state.buzzerId)
    val found = state.player(state.foundById)
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(state.buzzerId) { if (state.buzzerId != null) haptics.performHapticFeedback(HapticFeedbackType.LongPress) }

    Column(Modifier.fillMaxSize()) {
        val question = state.question
        Text(
            "Question ${state.index + 1} / ${state.questions.size}" + (question?.category?.let { " · ${it.emoji} ${it.label}" } ?: ""),
            color = QuizColors.Muted,
        )
        Spacer(Modifier.height(8.dp))
        if (!question?.text.isNullOrBlank()) Text(question?.text.orEmpty(), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        question?.clue?.let { Text(it, fontSize = 30.sp, fontWeight = FontWeight.Black, color = QuizColors.Accent, letterSpacing = 3.sp) }
        question?.items?.forEach { Text("• $it", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = QuizColors.Accent) }
        if (question?.image != null) Text("🖼️ L'image est affichée sur la TV", color = QuizColors.Muted)
        if (question?.frames?.isNotEmpty() == true) Text("🎞️ Les images s'affichent une à une sur la TV", color = QuizColors.Muted)
        if (question?.video != null) Text("📽️ L'extrait joue sur la TV", color = QuizColors.Muted)
        if (question?.category == Category.BLINDTEST) {
            Text(if (state.audioUrl == null) "🎵 Chargement de l'extrait…" else "🎵 L'extrait joue sur la TV", color = QuizColors.Muted)
        }
        Spacer(Modifier.height(12.dp))
        // Le MJ voit toujours la réponse, pour juger
        InfoCard {
            Text("Réponse attendue", color = QuizColors.Muted)
            Text(state.question?.answer.orEmpty(), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = QuizColors.Good)
        }
        Spacer(Modifier.height(16.dp))
        if (state.stage != Stage.ANSWER) TimerBar(state)

        // Zone centrale : état de la question
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when (state.stage) {
                Stage.OPEN -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Buzzers ouverts", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = QuizColors.Muted)
                    if (state.lockedUntil.isNotEmpty()) {
                        Text("Bloqués : " + state.players.filter { it.id in state.lockedUntil }.joinToString { it.name },
                            color = QuizColors.Muted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                    }
                }
                Stage.BUZZED -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("🔔", fontSize = 56.sp)
                    Text("${buzzer?.name} a la main", fontSize = 30.sp, fontWeight = FontWeight.Black,
                        color = QuizColors.Buzzer, textAlign = TextAlign.Center)
                    Text("Chrono en pause · réponse à l'oral", color = QuizColors.Muted)
                }
                else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        when {
                            found != null -> "✅ ${found.name} a trouvé !"
                            state.timeUp -> "⏱️ Temps écoulé"
                            else -> "Personne n'a trouvé"
                        },
                        fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    )
                    Text(
                        if (state.isLastQuestion) "Classement dans quelques secondes…" else "Question suivante dans quelques secondes…",
                        color = QuizColors.Muted, modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }

        // Commandes du MJ
        when (state.stage) {
            Stage.OPEN -> OutlinedButton(onClick = game::skip, modifier = Modifier.fillMaxWidth()) { Text("Passer la question") }
            Stage.BUZZED -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BigButton("Faux", color = QuizColors.Bad, modifier = Modifier.weight(1f)) { game.markWrong() }
                BigButton("Juste", color = QuizColors.Good, modifier = Modifier.weight(1f)) { game.markCorrect() }
            }
            else -> BigButton(if (state.isLastQuestion) "Voir le classement" else "Question suivante") { game.next() }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            state.ranking.joinToString("   ") { "${it.name} ${it.score}" },
            color = QuizColors.Muted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
        TextButton(onClick = game::finishEarly, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Terminer la partie maintenant", color = QuizColors.Muted)
        }
    }
}

/** Compte à rebours de la question, rafraîchi à chaque image tant qu'il tourne. */
@Composable
private fun TimerBar(state: GameState) {
    var now by remember { mutableLongStateOf(nowMillis()) }
    LaunchedEffect(state.timerEndsAt) {
        now = nowMillis()
        while (state.timerEndsAt != null) withFrameMillis { now = nowMillis() }
    }
    val total = state.timerSeconds * 1000f
    val left = state.timeLeftMs(now)
    val urgent = left <= 5_000
    Row(verticalAlignment = Alignment.CenterVertically) {
        LinearProgressIndicator(
            progress = { (left / total).coerceIn(0f, 1f) },
            color = if (urgent) QuizColors.Bad else QuizColors.Accent,
            trackColor = QuizColors.Surface,
            drawStopIndicator = {},
            modifier = Modifier.weight(1f).height(12.dp).clip(RoundedCornerShape(6.dp)),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            "${(left + 999) / 1000} s" + if (state.timerRunning) "" else " ⏸",
            fontSize = 22.sp, fontWeight = FontWeight.Bold, color = if (urgent) QuizColors.Bad else Color.White,
        )
    }
}

@Composable
private fun ResultsScreen(state: GameState, game: QuizGame, onQuit: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Title("Classement")
        val medals = listOf("🥇", "🥈", "🥉")
        state.ranking.forEachIndexed { i, p ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (p.score > 0) medals.getOrElse(i) { "${i + 1}." } else "${i + 1}.", fontSize = 24.sp, modifier = Modifier.size(48.dp))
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
private fun InfoCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = QuizColors.Surface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) { Column(Modifier.padding(16.dp).fillMaxWidth(), content = content) }
}

@Composable
private fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 17.sp, modifier = Modifier.weight(1f))
        TextButton(onClick = onMinus) { Text("−", fontSize = 24.sp) }
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.width(56.dp))
        TextButton(onClick = onPlus) { Text("+", fontSize = 24.sp) }
    }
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
