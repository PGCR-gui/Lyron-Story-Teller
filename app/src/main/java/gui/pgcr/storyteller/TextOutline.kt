package gui.pgcr.storyteller

import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp

/**
 * Contorno fino nos textos do app (NÃO vale para o leitor de histórias).
 *
 * Como funciona: este arquivo define, no pacote do app, funções `Text` com a mesma assinatura do
 * `androidx.compose.material3.Text`. Em Kotlin, uma função do mesmo pacote tem prioridade sobre as
 * importadas com `import ...material3.*`, então todas as telas passam a usar este `Text` sem precisar
 * mudar nenhuma chamada. Os arquivos do leitor (ReaderScreen, PageCurl, ReaderBlocks) e as
 * pré-visualizações importam o `Text` original de forma explícita e ficam sem contorno.
 *
 * O contorno é desenhado ATRÁS do texto (traço de ~1,4 dp, metade fica coberta pelo preenchimento),
 * na cor que mais contrasta com a cor do texto: preto para textos claros, branco para textos escuros.
 */
internal val textOutlineState = mutableStateOf(true)

/** Cor contrária à do texto: a que dá mais contraste (branco ou preto). */
internal fun outlineColorFor(text: Color): Color {
    val onWhite = contrastRatio(text, Color.White)
    val onBlack = contrastRatio(text, Color.Black)
    return (if (onWhite >= onBlack) Color.White else Color.Black).copy(alpha = 0.9f)
}

@Composable
internal fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = LocalTextStyle.current
) {
    Text(
        text = AnnotatedString(text),
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        fontStyle = fontStyle,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        letterSpacing = letterSpacing,
        textDecoration = textDecoration,
        textAlign = textAlign,
        lineHeight = lineHeight,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
        onTextLayout = onTextLayout,
        style = style
    )
}

@Composable
internal fun Text(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = LocalTextStyle.current
) {
    val inWood = LocalWoodPanel.current
    val baseColor = color.takeIfSpecified() ?: style.color.takeIfSpecified() ?: LocalContentColor.current
    val tintedColor = if (inWood) woodTone(baseColor) else color
    val usedFont = if (inWood) StenaFamily else fontFamily
    val resolved = if (inWood) tintedColor else baseColor
    val outlineOn = textOutlineState.value && resolved.alpha > 0.35f
    if (!outlineOn) {
        androidx.compose.material3.Text(
            text = text,
            modifier = modifier,
            color = tintedColor,
            fontSize = fontSize,
            fontStyle = fontStyle,
            fontWeight = fontWeight,
            fontFamily = usedFont,
            letterSpacing = letterSpacing,
            textDecoration = textDecoration,
            textAlign = textAlign,
            lineHeight = lineHeight,
            overflow = overflow,
            softWrap = softWrap,
            maxLines = maxLines,
            minLines = minLines,
            inlineContent = inlineContent,
            onTextLayout = onTextLayout,
            style = style
        )
        return
    }
    val outline = outlineColorFor(resolved)
    val strokePx = with(LocalDensity.current) { 1.4.dp.toPx() }
    var layoutRef by remember { mutableStateOf<TextLayoutResult?>(null) }
    androidx.compose.material3.Text(
        text = text,
        modifier = modifier.drawBehind {
            // Desenha só o traço, atrás do texto; o preenchimento normal vem por cima e cobre a metade de dentro.
            layoutRef?.let { layout ->
                drawText(
                    layout,
                    color = outline,
                    drawStyle = Stroke(width = strokePx, join = StrokeJoin.Round)
                )
            }
        },
        color = tintedColor,
        fontSize = fontSize,
        fontStyle = fontStyle,
        fontWeight = fontWeight,
        fontFamily = usedFont,
        letterSpacing = letterSpacing,
        textDecoration = textDecoration,
        textAlign = textAlign,
        lineHeight = lineHeight,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
        inlineContent = inlineContent,
        onTextLayout = {
            layoutRef = it
            onTextLayout(it)
        },
        style = style
    )
}

private fun Color.takeIfSpecified(): Color? = if (this == Color.Unspecified) null else this
