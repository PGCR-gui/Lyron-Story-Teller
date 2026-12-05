package gui.pgcr.storyteller

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

/**
 * Lógica do minigame "Palavra da Estante" (estilo term.ooo): adivinhar uma palavra de 5 letras em 6 tentativas.
 * As palavras sorteadas vêm do texto dos capítulos das histórias da biblioteca. A parte visual está em
 * ToolsScreens.kt.
 */
internal const val WORD_MAX_TRIES = 6

/** Mínimo de palavras diferentes de um tamanho para o jogo valer a pena (senão a palavra repete sempre). */
internal const val WORD_POOL_MIN = 5

/** Tamanhos de palavra que o jogador pode escolher no "Palavra da Estante". */
internal val WORD_LENGTHS = listOf(4, 5, 6, 7)

/** Faixa de tamanhos indexada: serve ao Termo (4–7), às cruzadas e ao caça-palavras (4–10). */
internal const val INDEX_MIN_LEN = 4
internal const val INDEX_MAX_LEN = 10

/**
 * Uma palavra candidata. [key] é a forma "limpa" (a–z, sem acento) usada na comparação; [display] é como ela
 * aparece escrita na história (com acento). [storyTitle] / [chapterTitle] dizem de onde ela foi tirada.
 * [clue] é uma frase da história com a palavra trocada por "____" (vazio se não achou uma frase boa).
 */
internal data class GameWord(
    val key: String,
    val display: String,
    val storyTitle: String,
    val chapterTitle: String,
    val clue: String = ""
)

internal enum class LetterState { CORRECT, PRESENT, ABSENT }

/** Minúsculas e sem acentos (ç vira c, á vira a…). */
internal fun stripAccents(s: String): String =
    Normalizer.normalize(s, Normalizer.Form.NFD)
        .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
        .lowercase()

/** Palavras extraídas da biblioteca, de [INDEX_MIN_LEN] a [INDEX_MAX_LEN] letras. */
internal class WordIndex(val words: List<GameWord>) {
    fun ofLength(n: Int): List<GameWord> = words.filter { it.key.length == n }
    fun withClues(minLen: Int, maxLen: Int): List<GameWord> =
        words.filter { it.clue.isNotBlank() && it.key.length in minLen..maxLen }
    fun inRange(minLen: Int, maxLen: Int): List<GameWord> = words.filter { it.key.length in minLen..maxLen }
}

private fun isSentenceEnd(c: Char) = c == '.' || c == '!' || c == '?' || c == '…' || c == '\n'

/** Frase que contém o trecho [from, to) do texto, ou null se não achar limites razoáveis (até 220 letras). */
private fun sentenceAround(text: String, from: Int, to: Int): String? {
    var s = from
    var found = false
    for (k in 0 until 220) {
        if (s == 0 || isSentenceEnd(text[s - 1])) { found = true; break }
        s--
    }
    if (!found) return null
    var e = to
    found = false
    for (k in 0 until 220) {
        if (e >= text.length) { found = true; break }
        if (isSentenceEnd(text[e])) { e++; found = true; break }
        e++
    }
    if (!found) return null
    return text.substring(s, e).trim().trimStart('—', '–', '-', '"', '“', '”', '«', '»', ' ')
}

/** Troca toda ocorrência de [key] (comparando sem acento) na frase por sublinhados. */
private fun blankWord(sentence: String, key: String): String {
    val sb = StringBuilder()
    var i = 0
    while (i < sentence.length) {
        val c = sentence[i]
        if (c.isLetter()) {
            var j = i
            while (j < sentence.length && sentence[j].isLetter()) j++
            val tok = sentence.substring(i, j)
            if (tok.length == key.length && stripAccents(tok) == key) sb.append("_".repeat(key.length)) else sb.append(tok)
            i = j
        } else {
            sb.append(c)
            i++
        }
    }
    return sb.toString()
}

/**
 * Varre os capítulos e devolve as palavras comuns de [INDEX_MIN_LEN]..[INDEX_MAX_LEN] letras. Nomes próprios
 * ficam de fora: uma palavra só entra se aparecer escrita em minúscula em algum ponto do texto e se as
 * ocorrências com inicial maiúscula no meio da frase (típicas de nomes) não forem mais frequentes que as outras.
 * Pode ser pesada em bibliotecas grandes: chame fora da thread principal.
 */
internal fun buildWordIndex(stories: List<Story>): WordIndex {
    class Stat {
        var lower = 0
        var proper = 0
        var display = ""
        var story = ""
        var chapter = ""
        var clue = ""
    }

    val stats = HashMap<String, Stat>()
    for (story in stories) {
        for ((chapterIndex, chapter) in story.chapters.withIndex()) {
            val chapterName = chapter.title.takeIf { it.isNotBlank() } ?: "Capítulo ${chapterIndex + 1}"
            val text = chapter.body
            val n = text.length
            var i = 0
            var sentenceStart = true
            while (i < n) {
                val c = text[i]
                if (c.isLetter()) {
                    var j = i
                    while (j < n && text[j].isLetter()) j++
                    val glued = (i > 0 && text[i - 1] == '-') || (j < n && text[j] == '-')
                    val len = j - i
                    if (len in INDEX_MIN_LEN..INDEX_MAX_LEN && !glued) {
                        val token = text.substring(i, j)
                        val key = stripAccents(token)
                        if (key.length == len && key.all { it in 'a'..'z' }) {
                            val shouting = token.all { it.isUpperCase() }
                            val capital = token[0].isUpperCase() && !shouting
                            val stat = stats.getOrPut(key) { Stat() }
                            if (capital && !sentenceStart) {
                                stat.proper++
                            } else {
                                // Maiúscula no começo da frase não diz nada (pode ser qualquer palavra): não conta.
                                if (!capital) {
                                    stat.lower++
                                    if (stat.display.isEmpty()) {
                                        stat.display = token.lowercase()
                                        stat.story = story.title
                                        stat.chapter = chapterName
                                    }
                                }
                                if (stat.clue.isEmpty()) {
                                    val sentence = sentenceAround(text, i, j)
                                    if (sentence != null && sentence.length in 28..130 && sentence.count { it == ' ' } >= 4) {
                                        stat.clue = blankWord(sentence, key)
                                        if (stat.story.isEmpty()) {
                                            stat.story = story.title
                                            stat.chapter = chapterName
                                        }
                                    }
                                }
                            }
                        }
                    }
                    sentenceStart = false
                    i = j
                } else {
                    if (isSentenceEnd(c)) sentenceStart = true
                    i++
                }
            }
        }
    }
    val words = stats.entries
        .filter { it.value.lower >= 1 && it.value.proper <= it.value.lower }
        .sortedBy { it.key }
        .map { GameWord(it.key, it.value.display, it.value.story, it.value.chapter, it.value.clue) }
    return WordIndex(words)
}

/** Compara a tentativa com a resposta como no Termo/Wordle (letras repetidas contam só quantas existem). */
internal fun evaluateGuess(guess: String, answer: String): List<LetterState> {
    val n = answer.length
    val result = MutableList(n) { LetterState.ABSENT }
    val remaining = IntArray(26)
    for (i in 0 until n) {
        if (guess[i] == answer[i]) result[i] = LetterState.CORRECT else remaining[answer[i] - 'a']++
    }
    for (i in 0 until n) {
        if (result[i] == LetterState.CORRECT) continue
        val idx = guess[i] - 'a'
        if (remaining[idx] > 0) {
            result[i] = LetterState.PRESENT
            remaining[idx]--
        }
    }
    return result
}

// ---------------------------------------------------------------------------
// Estatísticas e partida em andamento (arquivo de preferências próprio, fora do backup de histórias)
// ---------------------------------------------------------------------------

private const val WORD_PREFS = "lyron_word_game"

internal data class WordGameStats(val played: Int = 0, val wins: Int = 0, val streak: Int = 0, val best: Int = 0)

internal fun loadWordStats(context: Context): WordGameStats {
    val p = context.getSharedPreferences(WORD_PREFS, Context.MODE_PRIVATE)
    return WordGameStats(p.getInt("played", 0), p.getInt("wins", 0), p.getInt("streak", 0), p.getInt("best", 0))
}

/** Soma uma partida terminada às estatísticas e devolve o novo total. */
internal fun recordWordResult(context: Context, won: Boolean): WordGameStats {
    val old = loadWordStats(context)
    val streak = if (won) old.streak + 1 else 0
    val updated = WordGameStats(
        played = old.played + 1,
        wins = old.wins + if (won) 1 else 0,
        streak = streak,
        best = maxOf(old.best, streak)
    )
    context.getSharedPreferences(WORD_PREFS, Context.MODE_PRIVATE).edit()
        .putInt("played", updated.played)
        .putInt("wins", updated.wins)
        .putInt("streak", updated.streak)
        .putInt("best", updated.best)
        .apply()
    return updated
}

internal data class WordGameSave(val word: GameWord, val guesses: List<String>)

internal fun loadWordGame(context: Context): WordGameSave? {
    val raw = context.getSharedPreferences(WORD_PREFS, Context.MODE_PRIVATE).getString("current", null) ?: return null
    return runCatching {
        val o = JSONObject(raw)
        val key = o.getString("key")
        if (key.length !in WORD_LENGTHS || !key.all { it in 'a'..'z' }) return null
        val arr = o.getJSONArray("guesses")
        val guesses = (0 until arr.length()).map { arr.getString(it) }
            .filter { it.length == key.length && it.all { c -> c in 'a'..'z' } }
            .take(WORD_MAX_TRIES)
        WordGameSave(
            GameWord(key, o.optString("display", key), o.optString("story", ""), o.optString("chapter", "")),
            guesses
        )
    }.getOrNull()
}

internal fun saveWordGame(context: Context, save: WordGameSave?) {
    val edit = context.getSharedPreferences(WORD_PREFS, Context.MODE_PRIVATE).edit()
    if (save == null) {
        edit.remove("current")
    } else {
        val o = JSONObject()
            .put("key", save.word.key)
            .put("display", save.word.display)
            .put("story", save.word.storyTitle)
            .put("chapter", save.word.chapterTitle)
            .put("guesses", JSONArray(save.guesses))
        edit.putString("current", o.toString())
    }
    edit.apply()
}

/** Último tamanho de palavra escolhido no Palavra da Estante (5 na primeira vez). */
internal fun loadWordLength(context: Context): Int =
    context.getSharedPreferences(WORD_PREFS, Context.MODE_PRIVATE).getInt("length", 5).takeIf { it in WORD_LENGTHS } ?: 5

internal fun saveWordLength(context: Context, length: Int) {
    context.getSharedPreferences(WORD_PREFS, Context.MODE_PRIVATE).edit().putInt("length", length).apply()
}
