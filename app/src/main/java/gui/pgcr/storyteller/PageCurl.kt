package gui.pgcr.storyteller

import androidx.compose.material3.Text // texto original: o leitor fica sem contorno

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.rememberTextMeasurer
import kotlin.math.atan2
import kotlin.math.sin
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun BookSheetCard(
    page: ReaderPage,
    fontSize: Float,
    lineHeightMult: Float = 1.55f,
    pageMarginDp: Float = 20f,
    fontFamily: FontFamily,
    theme: ReaderThemeColors,
    shadowIntensity: Float,
    marks: List<ExcerptMark> = emptyList(),
    showGutter: Boolean = false,
    hit: PageHitMap? = null
) {
    // Página limpa: sem contador interno (fica só no rodapé) e sem bordas
    Box(
        modifier = Modifier
            .fillMaxSize()
            .readerBackground(theme, page = true)
    ) {
        val gutter = if (showGutter) readerGutterDp(pageMarginDp) else 0f
        ReaderPageBlocks(
            page = page,
            marks = marks,
            theme = theme,
            fontSize = fontSize,
            lineHeightMult = lineHeightMult,
            fontFamily = fontFamily,
            pageMarginDp = pageMarginDp,
            showGutter = showGutter,
            hit = hit,
            modifier = Modifier
                .fillMaxSize()
                .padding(start = pageMarginDp.dp, end = (pageMarginDp - gutter).coerceAtLeast(0f).dp, top = 16.dp, bottom = 16.dp)
        )
        if (shadowIntensity > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = shadowIntensity))
            )
        }
    }
}

/** Shape que recorta a página atual exatamente até a linha de dobra dinâmica. */
internal class PageCurlClipShape(
    private val progress: Float,
    private val touchYRatio: Float
) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        density: androidx.compose.ui.unit.Density
    ): androidx.compose.ui.graphics.Outline {
        val w = size.width
        val h = size.height
        val foldX = w * (1f - progress * 1.15f)
        val tilt = (touchYRatio - 0.5f) * h * 0.38f * sin(progress * Math.PI).toFloat()
        val topX = (foldX - tilt * 0.5f).coerceIn(-w * 0.5f, w * 1.5f)
        val bottomX = (foldX + tilt * 0.5f).coerceIn(-w * 0.5f, w * 1.5f)
        val path = Path().apply {
            moveTo(0f, 0f)
            lineTo(topX, 0f)
            lineTo(bottomX, h)
            lineTo(0f, h)
            close()
        }
        return androidx.compose.ui.graphics.Outline.Generic(path)
    }
}

/** Desenha o verso enrolado da folha, o cilindro com reflexo de luz e a sombra projetada. */
@Composable
internal fun PageCurlOverlay(
    progress: Float,
    touchYRatio: Float,
    pageColor: Color,
    textColor: Color,
    previewText: String,
    fontSize: Float,
    lineHeightMult: Float = 1.55f,
    fontFamily: FontFamily,
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    val backPaperColor = lerp(pageColor, Color.White, 0.14f)
    val foldHighlight = lerp(pageColor, Color.White, 0.35f)
    val foldCrease = lerp(pageColor, Color.Black, 0.22f)

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val foldX = w * (1f - progress * 1.15f)
        val tilt = (touchYRatio - 0.5f) * h * 0.38f * sin(progress * Math.PI).toFloat()
        val topFoldX = foldX - tilt * 0.5f
        val bottomFoldX = foldX + tilt * 0.5f

        val curlGrow = (progress / 0.08f).coerceIn(0f, 1f)
        val curlWidth = (w * 0.34f * sin((progress * 0.85f + 0.1f) * Math.PI).toFloat() * curlGrow).coerceAtLeast(18f * curlGrow)
        val backTopX = topFoldX - curlWidth
        val backBottomX = bottomFoldX - curlWidth

        // 1. Sombra projetada pela folha dobrada sobre a página seguinte (à direita da dobra)
        val shadowWidth = curlWidth * 0.85f
        val shadowPath = Path().apply {
            moveTo(topFoldX, 0f)
            lineTo(topFoldX + shadowWidth, 0f)
            lineTo(bottomFoldX + shadowWidth, h)
            lineTo(bottomFoldX, h)
            close()
        }
        drawPath(
            path = shadowPath,
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Black.copy(alpha = 0.28f * (1f - progress * 0.5f)),
                    Color.Transparent
                ),
                startX = minOf(topFoldX, bottomFoldX),
                endX = maxOf(topFoldX, bottomFoldX) + shadowWidth
            )
        )

        // 2. Verso da folha (cilindro enrolado com gradiente cilíndrico realista)
        val backPath = Path().apply {
            moveTo(backTopX, 0f)
            lineTo(topFoldX, 0f)
            lineTo(bottomFoldX, h)
            lineTo(backBottomX, h)
            close()
        }
        val minBackX = minOf(backTopX, backBottomX)
        val maxFoldX = maxOf(topFoldX, bottomFoldX)
        if (maxFoldX > minBackX + 1f) {
            drawPath(
                path = backPath,
                brush = Brush.horizontalGradient(
                    0.0f to foldCrease,
                    0.22f to backPaperColor,
                    0.55f to foldHighlight,
                    0.88f to backPaperColor,
                    1.0f to foldCrease,
                    startX = minBackX,
                    endX = maxFoldX
                )
            )
        }

        // 3. Texto espelhado sutilmente visível no verso da folha (transparência do papel)
        if (curlWidth > 36f && previewText.isNotBlank()) {
            val angleDeg = Math.toDegrees(atan2((bottomFoldX - topFoldX).toDouble(), h.toDouble())).toFloat()
            clipPath(backPath) {
                rotate(degrees = -angleDeg, pivot = Offset((topFoldX + bottomFoldX) / 2f, h / 2f)) {
                    drawContext.canvas.save()
                    val centerX = (minBackX + maxFoldX) / 2f
                    drawContext.canvas.translate(centerX, 0f)
                    drawContext.canvas.scale(-0.85f, 1f)
                    drawContext.canvas.translate(-centerX, 0f)
                    val layoutResult = textMeasurer.measure(
                        text = AnnotatedString(previewText.take(450)),
                        style = androidx.compose.ui.text.TextStyle(
                            color = textColor.copy(alpha = 0.24f),
                            fontSize = fontSize.sp,
                            lineHeight = (fontSize * lineHeightMult).sp,
                            fontFamily = fontFamily
                        ),
                        constraints = androidx.compose.ui.unit.Constraints(
                            maxWidth = (w * 0.85f).toInt().coerceAtLeast(100),
                            maxHeight = h.toInt().coerceAtLeast(100)
                        )
                    )
                    drawContext.canvas.restore()
                }
            }
        }

        // 4. Borda externa do rolo (sombra suave à esquerda do cilindro)
        val outerShadowWidth = curlWidth * 0.35f
        val outerShadowPath = Path().apply {
            moveTo(backTopX - outerShadowWidth, 0f)
            lineTo(backTopX, 0f)
            lineTo(backBottomX, h)
            lineTo(backBottomX - outerShadowWidth, h)
            close()
        }
        drawPath(
            path = outerShadowPath,
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.Black.copy(alpha = 0.20f)
                ),
                startX = minBackX - outerShadowWidth,
                endX = minBackX
            )
        )
    }
}
