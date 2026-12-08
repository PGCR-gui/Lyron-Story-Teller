package gui.pgcr.storyteller

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.paint
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import gui.pgcr.storyteller.ui.theme.MyComposeApplicationTheme

// ---------------------------------------------------------------------------
// Cada minigame tem uma Activity própria, exportada, para poder ser aberta por outro app
// (por exemplo, um app "lançador de minigames").
//
// Como abrir de fora:
//   1) Por ação:      Intent("gui.pgcr.storyteller.action.PLAY_HANGMAN").setPackage("gui.pgcr.storyteller")
//   2) Por componente: Intent().setClassName("gui.pgcr.storyteller", "gui.pgcr.storyteller.HangmanActivity")
//   3) Descobrindo todos: Intent(Intent.ACTION_MAIN).addCategory("gui.pgcr.storyteller.category.MINIGAME")
//                          + packageManager.queryIntentActivities(...)   (precisa de <queries> no app lançador)
// ---------------------------------------------------------------------------

/** Categoria presente em todos os minigames deste app; serve para o lançador descobri-los. */
const val MINIGAME_CATEGORY = "gui.pgcr.storyteller.category.MINIGAME"

/** Os minigames do Lyron, com a ação e o nome da classe da Activity de cada um. */
enum class Minigame(val id: String, val action: String, val activityClass: String, val title: String) {
    WORD_GAME("word_game", "gui.pgcr.storyteller.action.PLAY_WORD_GAME", "gui.pgcr.storyteller.WordGameActivity", "Palavra da Estante"),
    CROSSWORD("crossword", "gui.pgcr.storyteller.action.PLAY_CROSSWORD", "gui.pgcr.storyteller.CrosswordActivity", "Palavras Cruzadas"),
    WORD_SEARCH("word_search", "gui.pgcr.storyteller.action.PLAY_WORD_SEARCH", "gui.pgcr.storyteller.WordSearchActivity", "Caça-Palavras"),
    HANGMAN("hangman", "gui.pgcr.storyteller.action.PLAY_HANGMAN", "gui.pgcr.storyteller.HangmanActivity", "Jogo da Forca");

    /** Intent explícita para abrir este minigame a partir de dentro do próprio app. */
    fun intent(context: Context): Intent = Intent().setClassName(context.packageName, activityClass)
}

/** Base das Activities de minigame: aplica o tema/estante salvos nas configurações e mostra só o jogo. */
abstract class BaseMinigameActivity(private val game: Minigame) : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Mesmo preparo que o MainActivity faz: o tema escolhido vale também aqui.
        val settings = loadAppSettings(this)
        appThemeState.value = themeColorsFor(settings)
        textOutlineState.value = settings.textOutline
        shelfViewState.value = settings.shelfView
        applyTvMode(this, settings)
        setContent {
            MyComposeApplicationTheme {
                MinigameHost(game = game, onBack = { finish() })
            }
        }
    }
}

/** Fundo (parede de madeira no modo estante) + o jogo escolhido, com as palavras vindas das histórias da biblioteca. */
@Composable
internal fun MinigameHost(game: Minigame, onBack: () -> Unit) {
    val context = LocalContext.current
    val stories = remember { (loadUserStories(context) + sampleStories).distinctBy { it.id } }
    val backdrop = if (shelfViewState.value) {
        Modifier.paint(painterResource(R.drawable.shelf_back), contentScale = ContentScale.Crop)
    } else {
        Modifier.background(Background)
    }
    Box(modifier = Modifier.fillMaxSize().then(backdrop)) {
        when (game) {
            Minigame.WORD_GAME -> WordGameScreen(stories = stories, onBack = onBack)
            Minigame.CROSSWORD -> CrosswordScreen(stories = stories, onBack = onBack)
            Minigame.WORD_SEARCH -> WordSearchScreen(stories = stories, onBack = onBack)
            Minigame.HANGMAN -> HangmanScreen(stories = stories, onBack = onBack)
        }
    }
}

class WordGameActivity : BaseMinigameActivity(Minigame.WORD_GAME)

class CrosswordActivity : BaseMinigameActivity(Minigame.CROSSWORD)

class WordSearchActivity : BaseMinigameActivity(Minigame.WORD_SEARCH)

class HangmanActivity : BaseMinigameActivity(Minigame.HANGMAN)
