package gui.pgcr.storyteller

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Progresso salvo das Palavras Cruzadas e do Caça-Palavras (como o do Palavra da Estante): cada jogo tem o seu
 * arquivo de preferências, fora do backup de histórias. O jogo em andamento é regravado a cada jogada e apagado
 * quando termina ou quando o jogador pede um novo.
 */
private const val CROSS_PREFS = "lyron_crossword"
private const val SEARCH_PREFS = "lyron_wordsearch"

private fun GameWord.toJson(): JSONObject = JSONObject()
    .put("key", key)
    .put("display", display)
    .put("story", storyTitle)
    .put("chapter", chapterTitle)
    .put("clue", clue)

private fun JSONObject.toGameWord(): GameWord? {
    val key = optString("key", "")
    if (key.length !in INDEX_MIN_LEN..INDEX_MAX_LEN || !key.all { it in 'a'..'z' }) return null
    return GameWord(key, optString("display", key).ifBlank { key }, optString("story", ""), optString("chapter", ""), optString("clue", ""))
}

// ---------------------------------------------------------------------------
// Palavras Cruzadas
// ---------------------------------------------------------------------------

internal class CrosswordProgress(
    val puzzle: CrosswordPuzzle,
    /** Letras digitadas: índice da célula (linha * colunas + coluna) -> letra. */
    val typed: Map<Int, Char>,
    val hinted: Set<Int>,
    val wrong: Set<Int>,
    val selRow: Int,
    val selCol: Int,
    val selAcross: Boolean,
    val hintsUsed: Int
)

internal fun saveCrossword(context: Context, progress: CrosswordProgress?) {
    val edit = context.getSharedPreferences(CROSS_PREFS, Context.MODE_PRIVATE).edit()
    if (progress == null) {
        edit.remove("current")
    } else {
        val p = progress.puzzle
        val entries = JSONArray()
        for (e in p.entries) {
            entries.put(
                JSONObject()
                    .put("n", e.number)
                    .put("across", e.across)
                    .put("r", e.row)
                    .put("c", e.col)
                    .put("w", e.word.toJson())
            )
        }
        val typed = JSONObject()
        for ((k, ch) in progress.typed) typed.put(k.toString(), ch.toString())
        val o = JSONObject()
            .put("rows", p.rows)
            .put("cols", p.cols)
            .put("entries", entries)
            .put("typed", typed)
            .put("hinted", JSONArray(progress.hinted.toList()))
            .put("wrong", JSONArray(progress.wrong.toList()))
            .put("selRow", progress.selRow)
            .put("selCol", progress.selCol)
            .put("selAcross", progress.selAcross)
            .put("hintsUsed", progress.hintsUsed)
        edit.putString("current", o.toString())
    }
    edit.apply()
}

internal fun loadCrossword(context: Context): CrosswordProgress? {
    val raw = context.getSharedPreferences(CROSS_PREFS, Context.MODE_PRIVATE).getString("current", null) ?: return null
    return runCatching { parseCrossword(raw) }.getOrNull()
}

private fun parseCrossword(raw: String): CrosswordProgress? {
    val o = JSONObject(raw)
    val rows = o.getInt("rows")
    val cols = o.getInt("cols")
    if (rows !in 1..40 || cols !in 1..40) return null
    val cells = Array(rows) { CharArray(cols) { ' ' } }
    val numbers = Array(rows) { IntArray(cols) }
    val entries = ArrayList<CrossEntry>()
    val arr = o.getJSONArray("entries")
    for (i in 0 until arr.length()) {
        val eo = arr.getJSONObject(i)
        val word = eo.getJSONObject("w").toGameWord() ?: return null
        val across = eo.getBoolean("across")
        val r = eo.getInt("r")
        val c = eo.getInt("c")
        val number = eo.getInt("n")
        for (k in word.key.indices) {
            val rr = r + if (across) 0 else k
            val cc = c + if (across) k else 0
            if (rr !in 0 until rows || cc !in 0 until cols) return null
            if (cells[rr][cc] != ' ' && cells[rr][cc] != word.key[k]) return null
            cells[rr][cc] = word.key[k]
        }
        numbers[r][c] = number
        entries.add(CrossEntry(number, across, r, c, word))
    }
    if (entries.size < 4) return null
    val puzzle = CrosswordPuzzle(rows, cols, cells, entries, numbers)

    fun validCell(k: Int): Boolean = k in 0 until rows * cols && cells[k / cols][k % cols] != ' '
    val typed = HashMap<Int, Char>()
    val to = o.optJSONObject("typed")
    if (to != null) {
        val keys = to.keys()
        while (keys.hasNext()) {
            val ks = keys.next()
            val k = ks.toIntOrNull() ?: continue
            val ch = to.optString(ks, "").firstOrNull() ?: continue
            if (validCell(k) && ch in 'a'..'z') typed[k] = ch
        }
    }
    fun intSet(name: String): Set<Int> {
        val a = o.optJSONArray(name) ?: return emptySet()
        return (0 until a.length()).map { a.getInt(it) }.filter { validCell(it) }.toSet()
    }
    val selRow = o.optInt("selRow", entries[0].row)
    val selCol = o.optInt("selCol", entries[0].col)
    val selOk = selRow in 0 until rows && selCol in 0 until cols && cells[selRow][selCol] != ' '
    val first = puzzle.ordered.first()
    return CrosswordProgress(
        puzzle = puzzle,
        typed = typed,
        hinted = intSet("hinted").filter { it in typed }.toSet(),
        wrong = intSet("wrong").filter { it in typed }.toSet(),
        selRow = if (selOk) selRow else first.row,
        selCol = if (selOk) selCol else first.col,
        selAcross = if (selOk) o.optBoolean("selAcross", true) else first.across,
        hintsUsed = o.optInt("hintsUsed", 0).coerceAtLeast(0)
    )
}

// ---------------------------------------------------------------------------
// Caça-Palavras
// ---------------------------------------------------------------------------

/** Palavra extra (do dicionário, fora da lista) achada na grade: guarda só os extremos da linha marcada. */
internal data class WordSearchExtra(val key: String, val display: String, val sr: Int, val sc: Int, val er: Int, val ec: Int)

internal class WordSearchProgress(
    val puzzle: WordSearchPuzzle,
    /** Índices (em puzzle.placements) das palavras da lista já achadas. */
    val found: Set<Int>,
    val extras: List<WordSearchExtra>,
    val seconds: Int
)

internal fun saveWordSearch(context: Context, progress: WordSearchProgress?) {
    val edit = context.getSharedPreferences(SEARCH_PREFS, Context.MODE_PRIVATE).edit()
    if (progress == null) {
        edit.remove("current")
    } else {
        val p = progress.puzzle
        val grid = JSONArray()
        for (row in p.grid) grid.put(String(row))
        val placements = JSONArray()
        for (pl in p.placements) {
            placements.put(
                JSONObject()
                    .put("w", pl.word.toJson())
                    .put("r", pl.row)
                    .put("c", pl.col)
                    .put("dr", pl.dr)
                    .put("dc", pl.dc)
            )
        }
        val extras = JSONArray()
        for (x in progress.extras) {
            extras.put(
                JSONObject()
                    .put("key", x.key)
                    .put("display", x.display)
                    .put("sr", x.sr).put("sc", x.sc).put("er", x.er).put("ec", x.ec)
            )
        }
        val o = JSONObject()
            .put("size", p.size)
            .put("grid", grid)
            .put("placements", placements)
            .put("found", JSONArray(progress.found.toList()))
            .put("extras", extras)
            .put("seconds", progress.seconds)
        edit.putString("current", o.toString())
    }
    edit.apply()
}

internal fun loadWordSearch(context: Context): WordSearchProgress? {
    val raw = context.getSharedPreferences(SEARCH_PREFS, Context.MODE_PRIVATE).getString("current", null) ?: return null
    return runCatching { parseWordSearch(raw) }.getOrNull()
}

private fun parseWordSearch(raw: String): WordSearchProgress? {
    val o = JSONObject(raw)
    val size = o.getInt("size")
    if (size !in 4..20) return null
    val gridArr = o.getJSONArray("grid")
    if (gridArr.length() != size) return null
    val grid = Array(size) { CharArray(size) { ' ' } }
    for (r in 0 until size) {
        val s = gridArr.getString(r)
        if (s.length != size) return null
        for (c in 0 until size) grid[r][c] = s[c]
    }
    val pa = o.getJSONArray("placements")
    val placements = ArrayList<WordSearchPlacement>()
    for (i in 0 until pa.length()) {
        val po = pa.getJSONObject(i)
        val word = po.getJSONObject("w").toGameWord() ?: return null
        val pl = WordSearchPlacement(word, po.getInt("r"), po.getInt("c"), po.getInt("dr"), po.getInt("dc"))
        // A palavra tem que caber na grade e bater com as letras gravadas.
        for ((k, cell) in pl.cells().withIndex()) {
            if (cell.first !in 0 until size || cell.second !in 0 until size) return null
            if (grid[cell.first][cell.second] != word.key[k]) return null
        }
        placements.add(pl)
    }
    if (placements.size < 4) return null
    val fa = o.optJSONArray("found")
    val found = if (fa == null) emptySet() else (0 until fa.length()).map { fa.getInt(it) }.filter { it in placements.indices }.toSet()
    val ea = o.optJSONArray("extras")
    val extras = ArrayList<WordSearchExtra>()
    if (ea != null) {
        for (i in 0 until ea.length()) {
            val eo = ea.getJSONObject(i)
            val x = WordSearchExtra(eo.getString("key"), eo.optString("display", eo.getString("key")), eo.getInt("sr"), eo.getInt("sc"), eo.getInt("er"), eo.getInt("ec"))
            val inside = listOf(x.sr, x.sc, x.er, x.ec).all { it in 0 until size }
            if (inside && extras.none { it.key == x.key }) extras.add(x)
        }
    }
    return WordSearchProgress(WordSearchPuzzle(size, grid, placements), found, extras, o.optInt("seconds", 0).coerceAtLeast(0))
}
