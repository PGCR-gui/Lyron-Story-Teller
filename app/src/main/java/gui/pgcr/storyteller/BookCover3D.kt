package gui.pgcr.storyteller

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------------------
// Mockup 3D das capas no modo estante: a capa ganha uma lombada à esquerda (na cor dominante da imagem) e,
// por cima, a borda de um bloco de folhas amontoadas, como num livro visto levemente de cima e da esquerda.
// ---------------------------------------------------------------------------

/** De onde tirar a imagem da capa para calcular a cor dominante (a mesma que a miniatura da estante mostra). */
internal sealed class CoverSource(val cacheKey: String) {
    class Local(val uri: String) : CoverSource("l:$uri")
    class Remote(val path: String, val version: String?) : CoverSource("r:$path@${version.orEmpty()}")
}

/** Lombada das capas sem imagem: o tom de papelão da foto de exemplo. */
private val DEFAULT_SPINE = Color(0xFFC49A5A)

/** Cores já calculadas (rolar a estante recompõe as capas; sem cache cada uma seria decodificada de novo). */
private val dominantCache = LruCache<String, Int>(400)

/**
 * Cor dominante da capa. Conta os pixels por "faixa" de cor (4 bits por canal) dando mais peso às cores vivas e
 * pouco peso a quase-branco e quase-preto (fundos e contornos), e devolve a média da faixa vencedora.
 */
internal fun dominantColorOf(bitmap: Bitmap): Color {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return DEFAULT_SPINE
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    val weight = FloatArray(4096)
    val sumR = FloatArray(4096)
    val sumG = FloatArray(4096)
    val sumB = FloatArray(4096)
    for (p in pixels) {
        if ((p ushr 24) < 128) continue
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        val mx = maxOf(r, g, b) / 255f
        val mn = minOf(r, g, b) / 255f
        val sat = if (mx == 0f) 0f else (mx - mn) / mx
        var wt = 1f + 2f * sat
        if (mx < 0.12f || (mx > 0.92f && sat < 0.12f)) wt *= 0.15f
        val bucket = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
        weight[bucket] += wt
        sumR[bucket] += r * wt
        sumG[bucket] += g * wt
        sumB[bucket] += b * wt
    }
    var best = -1
    for (i in 0 until 4096) if (weight[i] > 0f && (best < 0 || weight[i] > weight[best])) best = i
    if (best < 0) return DEFAULT_SPINE
    return Color(sumR[best] / weight[best] / 255f, sumG[best] / weight[best] / 255f, sumB[best] / weight[best] / 255f)
}

@Composable
internal fun rememberDominantColor(source: CoverSource?): Color {
    val context = LocalContext.current
    val key = source?.cacheKey
    val state: State<Color?> = produceState<Color?>(initialValue = key?.let { dominantCache.get(it) }?.let { Color(it) }, key) {
        if (source != null && value == null) {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    when (source) {
                        is CoverSource.Local -> decodeStoredImage(context, source.uri, 64)
                        is CoverSource.Remote -> loadCoverBitmap(context, source.path, source.version, 64)
                    }
                }.getOrNull()
            }
            if (bitmap != null) {
                val c = withContext(Dispatchers.Default) { dominantColorOf(bitmap) }
                dominantCache.put(source.cacheKey, c.toArgb())
                value = c
            }
        }
    }
    return state.value ?: DEFAULT_SPINE
}

/**
 * Capa em 3D: [content] (a capa de verdade) fica na frente; à esquerda aparece a lombada em [spineColor] e no topo
 * as folhas. O tamanho total é o mesmo da capa lisa, então a estante não muda de layout. [seed] deixa o amontoado
 * de folhas diferente (mas sempre igual para a mesma história).
 */
@Composable
internal fun Book3DCover(
    spineColor: Color,
    seed: Int,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    BoxWithConstraints(modifier) {
        val sw = maxWidth * 0.055f
        val th = maxHeight * 0.04f
        Canvas(Modifier.matchParentSize()) { drawBookSides(spineColor, seed, sw.toPx(), th.toPx()) }
        Box(Modifier.fillMaxSize().padding(start = sw, top = th)) {
            content()
            // Sombra da dobra entre a lombada e a capa.
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .width(sw * 0.9f)
                    .background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.30f), Color.Transparent)))
            )
        }
    }
}

/**
 * Projeção oblíqua: o "fundo" do livro fica deslocado (-sw, -th) em relação à frente, o que deixa visíveis a face
 * da esquerda (lombada) e a de cima (folhas). Frente = retângulo de (sw, th) até (w, h).
 */
private fun DrawScope.drawBookSides(spine: Color, seed: Int, sw: Float, th: Float) {
    val w = size.width
    val h = size.height

    // ----- Lombada: clara na borda externa, escura perto da dobra -----
    val spinePath = Path().apply {
        moveTo(sw, th)
        lineTo(sw, h)
        lineTo(0f, h - th)
        lineTo(0f, 0f)
        close()
    }
    drawPath(
        spinePath,
        Brush.horizontalGradient(
            listOf(lerp(spine, Color.White, 0.14f), spine, lerp(spine, Color.Black, 0.32f)),
            startX = 0f,
            endX = sw
        )
    )
    drawLine(Color.White.copy(alpha = 0.28f), Offset(0.5f, 0f), Offset(0.5f, h - th), strokeWidth = 1f)

    // ----- Topo: pilha de folhas -----
    // Ponto do topo: t = profundidade (0 = fundo, 1 = frente), u = posição ao longo da largura.
    val depthW = w - sw
    fun pt(t: Float, u: Float) = Offset(sw * t + u, th * t)
    val topPath = Path().apply {
        moveTo(0f, 0f)
        lineTo(depthW, 0f)
        lineTo(w, th)
        lineTo(sw, th)
        close()
    }
    clipPath(topPath) {
        drawPath(topPath, Color(0xFFE6DCC4))
        val rnd = java.util.Random(seed.toLong() * 7919L + 13L)
        val sheets = 9
        val jitter = depthW * 0.025f
        for (i in 0 until sheets) {
            val t0 = i / sheets.toFloat()
            val t1 = (i + 1) / sheets.toFloat()
            // Cada folha começa e termina um pouco fora de esquadro: dá a impressão de amontoado.
            val uL = (rnd.nextFloat() - 0.35f) * jitter
            val uR = depthW - (rnd.nextFloat() - 0.35f) * jitter
            val tone = 0.84f + rnd.nextFloat() * 0.14f
            val paper = Color(tone, tone * 0.965f, tone * 0.88f)
            val quad = Path().apply {
                val a = pt(t0, uL)
                val b = pt(t0, uR)
                val c = pt(t1, uR)
                val d = pt(t1, uL)
                moveTo(a.x, a.y)
                lineTo(b.x, b.y)
                lineTo(c.x, c.y)
                lineTo(d.x, d.y)
                close()
            }
            drawPath(quad, paper)
            drawLine(Color(0xFF6E5F45).copy(alpha = 0.40f), pt(t1, uL), pt(t1, uR), strokeWidth = 0.8f)
        }
        // Sombra de contato com a capa e escurecimento leve do fundo.
        drawLine(Color.Black.copy(alpha = 0.40f), pt(1f, 0f), pt(1f, depthW), strokeWidth = 1.4f)
        drawPath(
            topPath,
            Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.18f), Color.Transparent, Color.Black.copy(alpha = 0.10f)))
        )
    }
}
