package gui.pgcr.storyteller

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import android.graphics.Bitmap
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Animação de abrir o livro ao entrar no leitor: a capa da história cobre a tela inteira e gira em torno da
 * borda esquerda (a lombada), como a capa de um livro sendo aberta, revelando a primeira página (o leitor, que
 * já está montado por baixo). Chama [onFinished] quando termina, para quem usa remover o overlay.
 */
@Composable
internal fun BookOpenOverlay(story: Story, pageFlips: Int = 0, theme: ReaderThemeColors? = null, onFinished: () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val finished by rememberUpdatedState(onFinished)
    var loaded by remember(story.id) { mutableStateOf(false) }
    val bitmap by produceState<Bitmap?>(initialValue = null, story.coverImageUri) {
        val uri = story.coverImageUri
        value = if (uri.isNullOrBlank()) null else withContext(Dispatchers.IO) { decodeStoredImage(context, uri, 1280) }
        loaded = true
    }
    val progress = remember(story.id) { Animatable(0f) }
    // Livro aberto no meio: depois da capa, [pageFlips] folhas viram em sequência até chegar na página certa
    // (o leitor, já posicionado, fica por baixo e aparece quando a última folha sai).
    val riffleUnits = if (pageFlips > 0) (pageFlips - 1) * RIFFLE_OVERLAP + 1f else 0f
    val riffle = remember(story.id) { Animatable(0f) }

    LaunchedEffect(loaded) {
        if (!loaded) return@LaunchedEffect
        // Quem desligou as animações do sistema não vê a capa girar: o leitor aparece direto.
        val scale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        if (scale == 0f) {
            finished()
            return@LaunchedEffect
        }
        delay(200) // a capa fica parada um instante, "fechada", antes de abrir
        progress.animateTo(1f, tween(durationMillis = 1050, easing = CubicBezierEasing(0.45f, 0f, 0.25f, 1f)))
        if (pageFlips > 0) {
            val ms = (riffleUnits * 300f).toInt().coerceIn(500, 2600)
            riffle.animateTo(riffleUnits, tween(durationMillis = ms, easing = LinearEasing))
        }
        finished()
    }

    val p = progress.value
    // 100° em vez de 90°: com a perspectiva, a capa some de vez pela esquerda antes do fim.
    val angle = 100f * p

    Box(
        Modifier
            .fillMaxSize()
            // Enquanto a capa abre, toques não passam para o leitor por baixo.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent().changes.forEach { it.consume() }
                }
            }
    ) {
        // Sombra que a capa projeta no miolo e some conforme ela se afasta.
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.55f * (1f - p)), Color.Transparent)))
        )
        // Pilha de folhas sob a capa: a de cima vira primeiro; cada uma que sai revela a seguinte.
        for (i in pageFlips - 1 downTo 0) {
            val sheetProgress = (riffle.value - i * RIFFLE_OVERLAP).coerceIn(0f, 1f)
            if (sheetProgress < 1f) RiffleSheet(index = i, progress = sheetProgress, theme = theme, density = density)
        }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    transformOrigin = TransformOrigin(0f, 0.5f)
                    rotationY = -angle
                    cameraDistance = 16f * density
                }
                .clipToBounds()
        ) {
            val cover = bitmap
            if (cover != null) {
                Image(
                    bitmap = cover.asImageBitmap(),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                // Capa sem imagem (ou ainda carregando): papelão com o título.
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(Color(0xFFC49A5A), Color(0xFF8A6A3A)))),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        story.title,
                        color = Color(0xFF2B1B0C),
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 36.dp)
                    )
                }
            }
            // Dobra da lombada, na esquerda.
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .width(28.dp)
                    .background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent)))
            )
            // Brilho fino logo depois da dobra.
            Box(
                Modifier
                    .padding(start = 28.dp)
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .width(1.dp)
                    .background(Color.White.copy(alpha = 0.18f))
            )
            // A capa escurece ao virar, porque deixa de receber a luz de frente.
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f * p)))
        }
    }
}

/** Quanto uma folha começa a virar depois da anterior (1 = uma só por vez; menor = folheando mais rápido). */
private const val RIFFLE_OVERLAP = 0.6f

/**
 * Quantas folhas passam ao abrir o livro: nenhuma no começo (capítulo 1, página 1); no meio do livro, uma por
 * página já lida no capítulo e algumas por capítulo anterior, de 2 a 14, para o efeito ser visível e rápido.
 */
internal fun bookRiffleFlips(chapterIndex: Int, pageIndex: Int): Int =
    if (chapterIndex <= 0 && pageIndex <= 0) 0 else (chapterIndex * 4 + pageIndex).coerceIn(2, 14)

/** Uma folha em branco (com linhas de texto simuladas) que gira em torno da lombada, como a capa. */
@Composable
private fun RiffleSheet(index: Int, progress: Float, theme: ReaderThemeColors?, density: Float) {
    val eased = FastOutSlowInEasing.transform(progress)
    val paper = if (theme != null) Modifier.readerBackground(theme, page = true) else Modifier.background(Color(0xFFF4ECD8))
    val ink = (theme?.text ?: Color(0xFF3B2A1A)).copy(alpha = 0.16f)
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                transformOrigin = TransformOrigin(0f, 0.5f)
                rotationY = -100f * eased
                cameraDistance = 16f * density
            }
            .then(paper)
    ) {
        Canvas(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 56.dp)) {
            val step = 22.dp.toPx()
            var y = 0f
            var row = 0
            while (y < size.height) {
                val last = (row + index) % 7 == 6
                val width = if (last) size.width * 0.45f else size.width * (0.9f + ((row * 37 + index * 11) % 10) / 100f).coerceAtMost(1f)
                drawRoundRect(
                    color = ink,
                    topLeft = Offset(0f, y),
                    size = Size(width, 5.dp.toPx()),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                )
                y += step
                row++
                if (last) y += step * 0.6f
            }
        }
        // A folha escurece ao virar, porque deixa de receber a luz de frente.
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f * eased)))
    }
}
