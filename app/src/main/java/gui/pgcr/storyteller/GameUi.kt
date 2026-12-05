package gui.pgcr.storyteller

import android.os.Bundle
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.security.SecureRandom
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import gui.pgcr.storyteller.ui.theme.MyComposeApplicationTheme
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import kotlinx.coroutines.delay

// ---------------------------------------------------------------------------
// Peças compartilhadas pelos passatempos (Palavra da Estante, Cruzadas, Caça-Palavras)
// ---------------------------------------------------------------------------

internal fun emphasisColor(): Color = if (shelfViewState.value) PlaqueInk else Accent

/** Cartão que vira placa de madeira escura no modo estante. */
@Composable
internal fun AdaptiveCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    if (shelfViewState.value) {
        WoodPlaqueCard(modifier, contentPadding = contentPadding, content = content)
    } else {
        Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = CardColor), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.padding(contentPadding), content = content)
        }
    }
}

/** Botão que vira tábua de madeira clara no modo estante. */
@Composable
internal fun AdaptiveButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: String? = null,
    compact: Boolean = false
) {
    if (shelfViewState.value) {
        WoodBoardButton(text = text, onClick = onClick, modifier = modifier, enabled = enabled, icon = icon, compact = compact)
    } else {
        OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth()) {
            Text(if (icon != null) "$icon  $text" else text, color = Accent)
        }
    }
}

/**
 * Moldura de tela de jogo: cabeçalho próprio (seta de voltar + título + [actions]) no lugar da barra superior
 * do app, que não aparece nessas telas. Assim o título não fica fixo por cima do jogo e sobra mais espaço.
 * O [body] ocupa o resto da tela e não rola: quem usa deve usar `weight(1f)` para se ajustar ao espaço.
 */
@Composable
internal fun GameFrame(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    body: @Composable ColumnScope.() -> Unit
) {
    val shelf = shelfViewState.value
    CompositionLocalProvider(LocalWoodPanel provides shelf) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AdaptiveCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onBack) { Text("‹", color = emphasisColor(), fontSize = 30.sp) }
                    Text(
                        title,
                        color = emphasisColor(),
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    actions()
                }
            }
            body()
        }
    }
}

/** Botão de texto pequeno para o cabeçalho do jogo ("?", "Novo", "Dicas"…). */
@Composable
internal fun GameHeaderAction(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 10.dp)) {
        Text(label, color = emphasisColor(), fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

/** Opção selecionável ("5 letras", "Fácil"…). Na estante é uma tábua; a escolhida ganha tom dourado. */
@Composable
internal fun GameChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    sublabel: String? = null
) {
    val shelf = shelfViewState.value
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .shadow(if (selected) 2.dp else 5.dp, shape)
            .clip(shape)
            .border(if (selected) 2.5.dp else 1.dp, if (selected) PlaqueInk else if (shelf) Color(0xFF6B4423) else SecondaryText.copy(alpha = 0.5f), shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (shelf) {
            Image(
                painter = painterResource(R.drawable.shelf_board),
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
                alignment = BiasAlignment(((label.hashCode() and 0xFF) / 127.5f) - 1f, 0f)
            )
            Box(Modifier.matchParentSize().background(if (selected) Color(0xFFE0A412).copy(alpha = 0.55f) else Color.Transparent))
        } else {
            Box(Modifier.matchParentSize().background(if (selected) Accent.copy(alpha = 0.35f) else CardColor))
        }
        Column(Modifier.padding(horizontal = 6.dp, vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            androidx.compose.material3.Text(
                label,
                color = if (shelf) BoardInk else PrimaryText,
                fontFamily = StenaFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 17.sp,
                maxLines = 1
            )
            if (sublabel != null) {
                androidx.compose.material3.Text(
                    sublabel,
                    color = (if (shelf) BoardInk else SecondaryText).copy(alpha = 0.8f),
                    fontFamily = StenaFamily,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
    }
}

/** Fundo de uma letra/tecla: tábua clara (ou placa escura se a letra não existe) com a cor do resultado por cima. */
@Composable
internal fun BoxScope.WordCellBackground(state: LetterState?, shelf: Boolean, seed: Int) {
    if (shelf) {
        Image(
            painter = painterResource(if (state == LetterState.ABSENT) R.drawable.placa else R.drawable.shelf_board),
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
            alignment = BiasAlignment(((seed and 0xFF) / 127.5f) - 1f, (((seed shr 8) and 0xFF) / 127.5f) - 1f)
        )
        val tint = when (state) {
            LetterState.CORRECT -> Color(0xFF2F8A3E).copy(alpha = 0.80f)
            LetterState.PRESENT -> Color(0xFFE0A412).copy(alpha = 0.82f)
            LetterState.ABSENT -> Color.Black.copy(alpha = 0.25f)
            null -> Color.Transparent
        }
        Box(Modifier.matchParentSize().background(tint))
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.18f), Color.Transparent, Color.Black.copy(alpha = 0.14f)))
            )
        )
    } else {
        val bg = when (state) {
            LetterState.CORRECT -> Color(0xFF2F8A3E)
            LetterState.PRESENT -> Color(0xFFB8860B)
            LetterState.ABSENT -> lerp(CardColor, Color.Black, 0.35f)
            null -> CardColor
        }
        Box(Modifier.matchParentSize().background(bg))
    }
}

@Composable
internal fun cellInk(state: LetterState?, shelf: Boolean): Color = when {
    state == LetterState.CORRECT || state == LetterState.PRESENT -> Color.White
    shelf && state == LetterState.ABSENT -> WoodTan
    shelf -> BoardInk
    state == LetterState.ABSENT -> SecondaryText
    else -> PrimaryText
}

/** Tecla do teclado na tela. Fica verde/amarela/escura conforme o que já se sabe da letra. */
@Composable
internal fun WordKey(label: String, state: LetterState?, onClick: () -> Unit, modifier: Modifier = Modifier, small: Boolean = false) {
    val shelf = shelfViewState.value
    val shape = RoundedCornerShape(7.dp)
    // Feedback ao tocar: a tecla "afunda" e clareia enquanto o dedo está nela e o aparelho dá uma vibração leve.
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.86f else 1f, tween(70), label = "keyScale")
    val haptic = LocalHapticFeedback.current
    Box(
        modifier = modifier
            .height(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(if (pressed) 1.dp else 3.dp, shape)
            .clip(shape)
            .border(1.dp, if (shelf) Color(0xFF6B4423) else SecondaryText.copy(alpha = 0.5f), shape)
            .clickable(interactionSource = interaction, indication = null) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        WordCellBackground(state, shelf, seed = label.hashCode())
        if (pressed) Box(Modifier.matchParentSize().background(Color.White.copy(alpha = 0.40f)))
        androidx.compose.material3.Text(
            label,
            color = cellInk(state, shelf),
            fontFamily = StenaFamily,
            fontWeight = FontWeight.Bold,
            fontSize = if (small) 12.sp else 18.sp,
            maxLines = 1
        )
    }
}

/** Altura do teclado (3 fileiras de 48dp + 2 espaços de 6dp): quem o troca por outro cartão usa a mesma altura. */
internal val GAME_KEYBOARD_HEIGHT = 156.dp

/** Teclado QWERTY na tela. [onEnter] null esconde o ENTER (as cruzadas não precisam). */
@Composable
internal fun GameKeyboard(
    keyStates: Map<Char, LetterState>,
    onLetter: (Char) -> Unit,
    onDelete: () -> Unit,
    onEnter: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Column(
        modifier.widthIn(max = 460.dp).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            "qwertyuiop".forEach { ch ->
                WordKey(ch.uppercaseChar().toString(), keyStates[ch], { onLetter(ch) }, Modifier.weight(1f))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Spacer(Modifier.weight(0.5f))
            "asdfghjkl".forEach { ch ->
                WordKey(ch.uppercaseChar().toString(), keyStates[ch], { onLetter(ch) }, Modifier.weight(1f))
            }
            Spacer(Modifier.weight(0.5f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (onEnter != null) WordKey("ENTER", null, onEnter, Modifier.weight(1.5f), small = true) else Spacer(Modifier.weight(1.5f))
            "zxcvbnm".forEach { ch ->
                WordKey(ch.uppercaseChar().toString(), keyStates[ch], { onLetter(ch) }, Modifier.weight(1f))
            }
            WordKey("⌫", null, onDelete, Modifier.weight(1.5f), small = true)
        }
    }
}

/** Aviso curto (ex.: "Faltam letras") que aparece sobre o jogo por alguns instantes. */
@Composable
internal fun GameToast(message: String?, modifier: Modifier = Modifier) {
    if (message == null) return
    Box(
        modifier
            .shadow(6.dp, RoundedCornerShape(10.dp))
            .background(Color(0xE61A110A), RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        androidx.compose.material3.Text(message, color = WoodCream, fontFamily = StenaFamily, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

/** Mensagem que ocupa o centro quando falta algo (biblioteca vazia, sem palavras suficientes…). */
@Composable
internal fun GameNotice(title: String, text: String) {
    AdaptiveCard(Modifier.fillMaxWidth()) {
        Text(title, color = emphasisColor(), fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(text, color = SecondaryText, fontSize = 13.sp, lineHeight = 19.sp)
    }
}
