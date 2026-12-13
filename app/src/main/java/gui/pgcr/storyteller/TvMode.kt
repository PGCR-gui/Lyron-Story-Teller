package gui.pgcr.storyteller

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------
// Modo TV: navegação por botões (controle remoto/teclado) e mouse.
// Base: instalação como app de TV, detecção, destaque de foco visível e leitor com setas/roda do mouse.
// ---------------------------------------------------------------------------

internal const val TV_MODE_AUTO = "auto"
internal const val TV_MODE_ON = "on"
internal const val TV_MODE_OFF = "off"

internal val TV_MODE_OPTIONS = listOf(TV_MODE_AUTO to "Automático", TV_MODE_ON to "Ligado", TV_MODE_OFF to "Desligado")

/** Ligado quando o app roda em modo TV (por dispositivo ou pela configuração). */
internal val tvModeState = mutableStateOf(false)

internal fun isTelevisionDevice(context: PlatformContext): Boolean {
    val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    if (uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) return true
    return context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
}

internal fun resolveTvMode(context: PlatformContext, setting: String): Boolean = when (setting) {
    TV_MODE_ON -> true
    TV_MODE_OFF -> false
    else -> isTelevisionDevice(context)
}

internal fun applyTvMode(context: PlatformContext, settings: AppSettings) {
    tvModeState.value = resolveTvMode(context, settings.tvMode)
}

/**
 * Indicação de foco para TV: em todo item clicável (botões, cartões, itens de lista) mostra um contorno grosso na cor
 * de destaque do tema quando o foco chega nele pelo controle remoto/teclado, e um leve realce ao passar o mouse
 * ou pressionar. Vale para o app todo, sem mexer tela por tela.
 */
internal object TvFocusIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = TvFocusNode(interactionSource)
    override fun equals(other: Any?): Boolean = other === TvFocusIndication
    override fun hashCode(): Int = -7
}

private class TvFocusNode(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
    private var focused = false
    private var hovered = false
    private var pressed = false

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect { interaction ->
                when (interaction) {
                    is FocusInteraction.Focus -> focused = true
                    is FocusInteraction.Unfocus -> focused = false
                    is HoverInteraction.Enter -> hovered = true
                    is HoverInteraction.Exit -> hovered = false
                    is PressInteraction.Press -> pressed = true
                    is PressInteraction.Release, is PressInteraction.Cancel -> pressed = false
                }
                invalidateDraw()
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val ring = Accent
        val overlay = when {
            pressed -> 0.16f
            focused -> 0.10f
            hovered -> 0.08f
            else -> 0f
        }
        val radius = CornerRadius(12.dp.toPx(), 12.dp.toPx())
        if (overlay > 0f) drawRoundRect(color = ring.copy(alpha = overlay), cornerRadius = radius)
        if (focused) {
            val stroke = 3.dp.toPx()
            drawRoundRect(
                color = ring,
                topLeft = Offset(stroke / 2f, stroke / 2f),
                size = Size(size.width - stroke, size.height - stroke),
                cornerRadius = radius,
                style = Stroke(width = stroke)
            )
        }
    }
}

/** Roda do mouse (ou touchpad) vira página: para baixo avança, para cima volta. Um giro por vez. */
internal fun Modifier.onWheelTurn(key: Any?, onForward: () -> Unit, onBack: () -> Unit): Modifier =
    pointerInput(key) {
        awaitPointerEventScope {
            var last = 0L
            while (true) {
                val event = awaitPointerEvent()
                if (event.type == PointerEventType.Scroll) {
                    val dy = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                    val now = System.currentTimeMillis()
                    if (dy != 0f && now - last > 350L) {
                        last = now
                        if (dy > 0f) onForward() else onBack()
                    }
                    event.changes.forEach { it.consume() }
                }
            }
        }
    }

/**
 * Campos de texto prendem o foco: em campo de várias linhas, cima/baixo só movem o cursor e a pessoa nunca sai dele
 * com o controle remoto. No modo TV, cima/baixo passam a mover o foco para o item de cima/de baixo (esquerda/direita
 * continuam movendo o cursor). Fora do modo TV não muda nada.
 */
@Composable
internal fun Modifier.tvFieldNavigation(): Modifier {
    if (!tvModeState.value) return this
    val focusManager = LocalFocusManager.current
    return onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        when (event.key) {
            Key.DirectionDown -> { focusManager.moveFocus(FocusDirection.Down); true }
            Key.DirectionUp -> { focusManager.moveFocus(FocusDirection.Up); true }
            else -> false
        }
    }
}
