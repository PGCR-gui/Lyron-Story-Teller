package gui.pgcr.storyteller

import java.util.Random
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

/**
 * Geradores dos passatempos "Palavras Cruzadas" e "Caça-Palavras". As palavras (e as frases-dica das
 * cruzadas) vêm do [WordIndex], isto é, do texto das histórias da biblioteca. Só lógica, sem Compose.
 */

// ---------------------------------------------------------------------------
// Palavras cruzadas
// ---------------------------------------------------------------------------

internal data class CrossEntry(
    val number: Int,
    val across: Boolean,
    val row: Int,
    val col: Int,
    val word: GameWord
) {
    val length: Int get() = word.key.length
    fun covers(r: Int, c: Int): Boolean =
        if (across) r == row && c >= col && c < col + length else c == col && r >= row && r < row + length
}

internal class CrosswordPuzzle(
    val rows: Int,
    val cols: Int,
    /** Letra de cada célula (a–z) ou ' ' onde não há letra. */
    val cells: Array<CharArray>,
    val entries: List<CrossEntry>,
    /** Número exibido no canto da célula (início de palavra), 0 se não houver. */
    val numbers: Array<IntArray>
) {
    /** Entradas na ordem em que aparecem nas dicas: por número, horizontal antes de vertical. */
    val ordered: List<CrossEntry> = entries.sortedWith(compareBy({ it.number }, { !it.across }))
    fun entryAt(r: Int, c: Int, across: Boolean): CrossEntry? = entries.firstOrNull { it.across == across && it.covers(r, c) }
    val letterCount: Int = cells.sumOf { row -> row.count { it != ' ' } }
}

private class PlacedWord(val word: GameWord, val row: Int, val col: Int, val across: Boolean)

private const val CROSS_WORK = 31

private class CrossBuilder(val maxDim: Int) {
    val g = Array(CROSS_WORK) { CharArray(CROSS_WORK) { ' ' } }
    val usedH = Array(CROSS_WORK) { BooleanArray(CROSS_WORK) }
    val usedV = Array(CROSS_WORK) { BooleanArray(CROSS_WORK) }
    val placed = ArrayList<PlacedWord>()
    var minR = CROSS_WORK
    var maxR = -1
    var minC = CROSS_WORK
    var maxC = -1

    private fun empty(r: Int, c: Int): Boolean = r < 0 || c < 0 || r >= CROSS_WORK || c >= CROSS_WORK || g[r][c] == ' '

    /** Quantos cruzamentos a posição tem (>= 0), ou -1 se não for possível colocar a palavra ali. */
    fun check(key: String, r: Int, c: Int, across: Boolean): Int {
        val len = key.length
        val dr = if (across) 0 else 1
        val dc = if (across) 1 else 0
        val endR = r + dr * (len - 1)
        val endC = c + dc * (len - 1)
        if (r < 0 || c < 0 || endR >= CROSS_WORK || endC >= CROSS_WORK) return -1
        if (!empty(r - dr, c - dc) || !empty(endR + dr, endC + dc)) return -1
        if (placed.isNotEmpty()) {
            val nMinR = minOf(minR, r)
            val nMaxR = maxOf(maxR, endR)
            val nMinC = minOf(minC, c)
            val nMaxC = maxOf(maxC, endC)
            if (nMaxR - nMinR + 1 > maxDim || nMaxC - nMinC + 1 > maxDim) return -1
        }
        // Vizinhos laterais (perpendiculares à palavra) de células novas precisam estar vazios.
        val pr = if (across) 1 else 0
        val pc = if (across) 0 else 1
        var cross = 0
        for (k in 0 until len) {
            val rr = r + dr * k
            val cc = c + dc * k
            val existing = g[rr][cc]
            if (existing != ' ') {
                if (existing != key[k]) return -1
                if (if (across) usedH[rr][cc] else usedV[rr][cc]) return -1
                cross++
            } else {
                if (!empty(rr - pr, cc - pc) || !empty(rr + pr, cc + pc)) return -1
            }
        }
        return cross
    }

    fun put(word: GameWord, r: Int, c: Int, across: Boolean) {
        val dr = if (across) 0 else 1
        val dc = if (across) 1 else 0
        for (k in word.key.indices) {
            val rr = r + dr * k
            val cc = c + dc * k
            g[rr][cc] = word.key[k]
            if (across) usedH[rr][cc] = true else usedV[rr][cc] = true
            minR = minOf(minR, rr); maxR = maxOf(maxR, rr)
            minC = minOf(minC, cc); maxC = maxOf(maxC, cc)
        }
        placed.add(PlacedWord(word, r, c, across))
    }
}

/**
 * Monta uma cruzadinha com até [target] palavras de [candidates] (que precisam ter dica). Tenta várias ordens
 * e fica com a que encaixou mais palavras; devolve null se nem 4 palavras se cruzarem.
 */
internal fun generateCrossword(candidates: List<GameWord>, target: Int, maxDim: Int, rnd: Random): CrosswordPuzzle? {
    if (candidates.size < 4) return null
    var best: CrossBuilder? = null
    for (attempt in 0 until 25) {
        val shuffled = candidates.shuffled(rnd)
        // Palavras mais longas primeiro (com um pouco de sorteio) formam um esqueleto melhor.
        val ordered = shuffled.take(60).sortedByDescending { it.key.length + rnd.nextInt(3) }
        val b = CrossBuilder(maxDim)
        for (w in ordered) {
            if (b.placed.size >= target) break
            if (b.placed.any { it.word.key == w.key }) continue
            if (b.placed.isEmpty()) {
                b.put(w, CROSS_WORK / 2, (CROSS_WORK - w.key.length) / 2, true)
                continue
            }
            var bestCross = 0
            val spots = ArrayList<IntArray>()
            for (r in 0 until CROSS_WORK) {
                for (c in 0 until CROSS_WORK) {
                    for (dir in 0..1) {
                        val x = b.check(w.key, r, c, dir == 0)
                        if (x < 1) continue
                        if (x > bestCross) {
                            bestCross = x
                            spots.clear()
                        }
                        if (x == bestCross) spots.add(intArrayOf(r, c, dir))
                    }
                }
            }
            if (spots.isNotEmpty()) {
                val s = spots[rnd.nextInt(spots.size)]
                b.put(w, s[0], s[1], s[2] == 0)
            }
        }
        val current = best
        if (current == null || b.placed.size > current.placed.size) best = b
        if (b.placed.size >= target) break
    }
    val b = best ?: return null
    if (b.placed.size < 4) return null

    val rows = b.maxR - b.minR + 1
    val cols = b.maxC - b.minC + 1
    val cells = Array(rows) { r -> CharArray(cols) { c -> b.g[b.minR + r][b.minC + c] } }
    // Numeração: início de palavra, em ordem de leitura (linha, depois coluna).
    val starts = b.placed.map { Pair(it.row - b.minR, it.col - b.minC) }.distinct()
        .sortedWith(compareBy({ it.first }, { it.second }))
    val numbers = Array(rows) { IntArray(cols) }
    starts.forEachIndexed { i, p -> numbers[p.first][p.second] = i + 1 }
    val entries = b.placed.map {
        val r = it.row - b.minR
        val c = it.col - b.minC
        CrossEntry(numbers[r][c], it.across, r, c, it.word)
    }
    return CrosswordPuzzle(rows, cols, cells, entries, numbers)
}

// ---------------------------------------------------------------------------
// Caça-palavras
// ---------------------------------------------------------------------------

internal data class WordSearchPlacement(val word: GameWord, val row: Int, val col: Int, val dr: Int, val dc: Int) {
    fun cells(): List<Pair<Int, Int>> = word.key.indices.map { Pair(row + dr * it, col + dc * it) }
}

internal class WordSearchPuzzle(
    val size: Int,
    val grid: Array<CharArray>,
    val placements: List<WordSearchPlacement>
) {
    val words: List<GameWord> get() = placements.map { it.word }
}

internal val WS_DIRS_EASY = listOf(Pair(0, 1), Pair(1, 0))
internal val WS_DIRS_MEDIUM = listOf(Pair(0, 1), Pair(1, 0), Pair(1, 1), Pair(-1, 1))
internal val WS_DIRS_HARD = listOf(
    Pair(0, 1), Pair(1, 0), Pair(1, 1), Pair(-1, 1),
    Pair(0, -1), Pair(-1, 0), Pair(-1, -1), Pair(1, -1)
)

/** Sorteia até [wordCount] palavras e as espalha na grade [size]×[size] nas direções permitidas. */
internal fun generateWordSearch(
    candidates: List<GameWord>,
    size: Int,
    wordCount: Int,
    dirs: List<Pair<Int, Int>>,
    rnd: Random
): WordSearchPuzzle? {
    val pool = candidates.filter { it.key.length in INDEX_MIN_LEN..size }.shuffled(rnd)
    // Evita palavras contidas em outras (achar "casa" dentro de "casaco" confundiria).
    val chosen = ArrayList<GameWord>()
    for (w in pool) {
        if (chosen.size >= wordCount) break
        val rev = w.key.reversed()
        if (chosen.any { it.key.contains(w.key) || w.key.contains(it.key) || it.key.contains(rev) || rev.contains(it.key) }) continue
        chosen.add(w)
    }
    if (chosen.size < 4) return null
    chosen.sortByDescending { it.key.length }

    val grid = Array(size) { CharArray(size) { ' ' } }
    val placements = ArrayList<WordSearchPlacement>()
    for (w in chosen) {
        var done = false
        for (attempt in 0 until 250) {
            val d = dirs[rnd.nextInt(dirs.size)]
            val r = rnd.nextInt(size)
            val c = rnd.nextInt(size)
            val endR = r + d.first * (w.key.length - 1)
            val endC = c + d.second * (w.key.length - 1)
            if (endR < 0 || endR >= size || endC < 0 || endC >= size) continue
            var ok = true
            for (k in w.key.indices) {
                val ch = grid[r + d.first * k][c + d.second * k]
                if (ch != ' ' && ch != w.key[k]) { ok = false; break }
            }
            if (!ok) continue
            for (k in w.key.indices) grid[r + d.first * k][c + d.second * k] = w.key[k]
            placements.add(WordSearchPlacement(w, r, c, d.first, d.second))
            done = true
            break
        }
        if (!done) continue
    }
    if (placements.size < 4) return null

    // Preenche o resto com letras das próprias palavras (metade) e letras quaisquer (metade).
    val letters = placements.joinToString("") { it.word.key }
    val alphabet = "abcdefghijklmnopqrstuvwxyz"
    for (r in 0 until size) {
        for (c in 0 until size) {
            if (grid[r][c] == ' ') {
                grid[r][c] = if (rnd.nextBoolean()) letters[rnd.nextInt(letters.length)] else alphabet[rnd.nextInt(alphabet.length)]
            }
        }
    }
    return WordSearchPuzzle(size, grid, placements)
}

/**
 * Converte um arrasto do dedo (célula inicial → célula do dedo) numa linha reta de células: "gruda" na direção
 * (horizontal, vertical ou diagonal) mais próxima e não sai da grade.
 */
internal fun snapSelection(sr: Int, sc: Int, er: Int, ec: Int, n: Int): List<Pair<Int, Int>> {
    val dr = er - sr
    val dc = ec - sc
    if (dr == 0 && dc == 0) return listOf(Pair(sr, sc))
    val octant = (atan2(dr.toDouble(), dc.toDouble()) / (Math.PI / 4)).roundToInt()
    val dirs = mapOf(
        0 to Pair(0, 1), 1 to Pair(1, 1), 2 to Pair(1, 0), 3 to Pair(1, -1),
        4 to Pair(0, -1), -4 to Pair(0, -1), -3 to Pair(-1, -1), -2 to Pair(-1, 0), -1 to Pair(-1, 1)
    )
    val d = dirs[octant] ?: Pair(0, 1)
    val norm = d.first * d.first + d.second * d.second
    var steps = ((dr * d.first + dc * d.second).toDouble() / norm).roundToInt()
    steps = abs(steps)
    val out = ArrayList<Pair<Int, Int>>()
    for (k in 0..steps) {
        val r = sr + d.first * k
        val c = sc + d.second * k
        if (r < 0 || r >= n || c < 0 || c >= n) break
        out.add(Pair(r, c))
    }
    return out
}
