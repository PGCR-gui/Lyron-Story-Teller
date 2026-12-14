package gui.pgcr.storyteller

import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.material3.Text // texto original: o leitor fica sem contorno
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import kotlin.math.sin
import androidx.compose.ui.unit.em
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
private fun ChapterInlineImage(image: ChapterImage, theme: ReaderThemeColors, fontFamily: FontFamily) {
    Card(
        colors = CardDefaults.cardColors(containerColor = theme.surface),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            StoredImage(
                image.uri,
                Modifier.fillMaxWidth().heightIn(max = 360.dp).clip(RoundedCornerShape(8.dp)),
                ContentScale.Fit,
                maxDimension = 1800
            )
            if (image.caption.isNotBlank()) {
                Text(image.caption, color = theme.secondary, fontSize = 12.sp, fontFamily = fontFamily)
            }
        }
    }
}

private fun chapterTextSlice(chapter: Chapter, start: Int, end: Int): Chapter {
    val safeStart = start.coerceIn(0, chapter.body.length)
    val safeEnd = end.coerceIn(safeStart, chapter.body.length)
    val slice = chapter.body.substring(safeStart, safeEnd)
    val spans = chapter.spans.mapNotNull { span ->
        val from = maxOf(span.start, safeStart)
        val to = minOf(span.end, safeEnd)
        if (from < to) span.copy(start = from - safeStart, end = to - safeStart) else null
    }
    val paragraphs = chapter.paragraphs.mapNotNull { paragraph ->
        val from = maxOf(paragraph.start, safeStart)
        val to = minOf(paragraph.end, safeEnd)
        if (from < to) paragraph.copy(start = from - safeStart, end = to - safeStart) else null
    }
    return chapter.copy(body = slice, spans = spans, paragraphs = paragraphs, images = emptyList())
}

@Composable
internal fun ChapterBodyContent(chapter: Chapter, fontSize: Float) {
    val annotated = chapter.toAnnotatedString()
    val images = chapter.images.sortedBy { it.position }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        var cursor = 0
        images.forEach { image ->
            val position = image.position.coerceIn(cursor, chapter.body.length)
            if (position > cursor) {
                Text(
                    annotated.subSequence(cursor, position),
                    color = PrimaryText, fontSize = fontSize.sp,
                    lineHeight = (fontSize * 1.45f).sp
                )
            }
            StoredImage(
                image.uri,
                Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 360.dp).clip(RoundedCornerShape(14.dp)),
                ContentScale.Fit
            )
            cursor = position
        }
        if (cursor < chapter.body.length) {
            Text(
                annotated.subSequence(cursor, chapter.body.length),
                color = PrimaryText, fontSize = fontSize.sp,
                lineHeight = (fontSize * 1.45f).sp
            )
        }
    }
}

@Composable
internal fun ReaderScreen(
    story: Story,
    chapterIndex: Int,
    initialPageIndex: Int,
    /** Posição salva no texto (modo paginado) e na rolagem (modo contínuo); -1 = não há. */
    initialBodyOffset: Int = -1,
    initialScrollFraction: Float = -1f,
    openMenuTick: Int,
    fontSize: Float,
    onFontSizeChange: (Float) -> Unit,
    lineHeightMult: Float,
    onLineHeightChange: (Float) -> Unit,
    pageMarginDp: Float,
    onPageMarginChange: (Float) -> Unit,
    readerThemeId: String,
    onReaderThemeChange: (String) -> Unit,
    readerTextColor: Long = 0L,
    onReaderTextColorChange: (Long) -> Unit = {},
    readerMode: String,
    onReaderModeChange: (String) -> Unit,
    readerOrientation: String = READER_ORIENTATION_PORTRAIT,
    onReaderOrientationChange: (String) -> Unit = {},
    readerDualPage: Boolean = false,
    onReaderDualPageChange: (Boolean) -> Unit = {},
    /** Tela cheia: some a barra do app e os botões; as barras do sistema continuam. */
    fullscreen: Boolean = false,
    onFullscreenChange: (Boolean) -> Unit = {},
    readerFontFamily: String,
    onReaderFontFamilyChange: (String) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onChoice: (StoryChoice) -> Unit,
    onFinishChapter: () -> Unit,
    canGoBack: Boolean,
    showEnding: Boolean,
    onDismissEnding: () -> Unit,
    /** Histórias com vínculo online permitem comentar trechos (segurar sobre o texto). */
    commentsEnabled: Boolean = false,
    excerptMarks: List<ExcerptMark> = emptyList(),
    onOpenExcerptComments: (start: Int, end: Int, text: String) -> Unit = { _, _, _ -> }
) {
    val context = LocalPlatformContext.current
    val chapter = story.chapters[chapterIndex]
    val scrollState = rememberScrollState()

    // Orientação escolhida (retrato por padrão) vale enquanto o leitor está aberto.
    ApplyReaderOrientation(readerOrientation)
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val isLandscape = configuration.screenWidthDp > configuration.screenHeightDp
    // Página dupla: só em paisagem e no modo paginado. Cada "virada" avança duas páginas.
    val dualActive = readerMode == "paginated" && readerDualPage && isLandscape
    val pageStep = if (dualActive) 2 else 1
    val fullscreenNow by rememberUpdatedState(fullscreen)
    val onFullscreenChangeNow by rememberUpdatedState(onFullscreenChange)
    val toggleFullscreen: () -> Unit = { onFullscreenChangeNow(!fullscreenNow) }
    // Em tela cheia o voltar do sistema primeiro sai da tela cheia.
    PlatformBackHandler(enabled = fullscreen) { onFullscreenChange(false) }
    val theme = readerThemeColors(readerThemeId).withTextColor(readerTextColor)
    val fontFamily = remember(readerFontFamily) { resolveFontFamily(readerFontFamily, loadCustom = true, context = context) }
    var showReaderMenu by remember { mutableStateOf(false) }

    // O contador openMenuTick só sobe (e é guardado fora do leitor). Se o menu abrisse sempre que o valor fosse > 0,
    // ele reabriria sozinho a cada vez que o leitor fosse aberto de novo. Por isso só reage a MUDANÇAS do contador.
    var handledMenuTick by remember { mutableStateOf(openMenuTick) }
    LaunchedEffect(openMenuTick) {
        if (openMenuTick != handledMenuTick) {
            handledMenuTick = openMenuTick
            showReaderMenu = true
        }
    }

    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    var pageContainerSize by remember { mutableStateOf(IntSize.Zero) }

    val marginPx = with(density) { pageMarginDp.dp.toPx() }
    // Reserva: padding vertical da página (16*2) + ~1 linha de segurança
    val verticalPadPx = with(density) { (32.dp + (fontSize * lineHeightMult).sp.toDp() + 8.dp).toPx() }

    val quoteHorizontalPx = with(density) { (QUOTE_PAD_H_DP * 2).dp.toPx() }
    val quoteVerticalPx = with(density) { (QUOTE_PAD_V_DP * 2).dp.toPx() }
    val gutterDp = if (commentsEnabled) readerGutterDp(pageMarginDp) else 0f
    val pages: List<ReaderPage> = remember(chapter.body, chapter.images, fontSize, readerMode, readerFontFamily, pageContainerSize, lineHeightMult, pageMarginDp, dualActive) {
        if (readerMode != "paginated") {
            listOf(ReaderPage(listOf(ReaderBlock(chapter.body, 0, false))))
        } else {
            val measured = pageContainerSize.width > 0 && pageContainerSize.height > 0
            // Em página dupla cada página ocupa metade da largura.
            val availableWidth = (pageContainerSize.width / pageStep - marginPx * 2f).toInt().coerceAtLeast(120)
            val availableHeight = (pageContainerSize.height - verticalPadPx).toInt().coerceAtLeast(120)
            val pageTextStyle = androidx.compose.ui.text.TextStyle(
                fontSize = fontSize.sp,
                lineHeight = (fontSize * lineHeightMult).sp,
                fontFamily = fontFamily
            )
            // Pagina só o trecho [start, end) do corpo; as posições dos blocos continuam relativas ao capítulo inteiro.
            fun paginateSlice(start: Int, end: Int): List<ReaderPage> {
                val slice = chapter.body.substring(start, end)
                if (slice.isBlank()) return emptyList()
                val raw = if (!measured) {
                    paginateTextFallback(slice, charsPerPage = (420 * (18f / fontSize)).toInt().coerceIn(180, 750))
                        .map { ReaderPage(listOf(ReaderBlock(it, 0, false))) }
                } else {
                    paginateReaderBlocks(
                        body = slice,
                        textMeasurer = textMeasurer,
                        style = pageTextStyle,
                        maxWidthPx = availableWidth,
                        maxHeightPx = availableHeight,
                        quoteHorizontalPx = quoteHorizontalPx,
                        quoteVerticalPx = quoteVerticalPx
                    )
                }
                return if (start == 0) raw else raw.map { page ->
                    page.copy(blocks = page.blocks.map { it.copy(bodyStart = it.bodyStart + start) })
                }
            }
            // As imagens ficam no lugar onde aparecem no texto (cada uma na sua página), e não todas no fim.
            // Um capítulo só de imagem (como a capa de um EPUB) não ganha página de texto em branco.
            val result = ArrayList<ReaderPage>()
            var cursor = 0
            for (image in chapter.images.sortedBy { it.position }) {
                val position = image.position.coerceIn(cursor, chapter.body.length)
                result += paginateSlice(cursor, position)
                result += ReaderPage(emptyList(), listOf(image))
                cursor = position
            }
            result += paginateSlice(cursor, chapter.body.length)
            if (result.isEmpty()) result += EMPTY_READER_PAGE
            result
        }
    }
    // Trecho escolhido por toque longo (posição no corpo do capítulo) e o diálogo de escolha de tamanho.
    var pickerOffset by remember(chapter.id) { mutableStateOf<Int?>(null) }
    var pickerSize by remember(chapter.id) { mutableStateOf(ExcerptSize.SENTENCE) }
    var showCuriosities by remember(chapter.id) { mutableStateOf(false) }
    val hitMap = remember(chapter.id, readerMode) { PageHitMap() }
    val hitMapRight = remember(chapter.id, readerMode) { PageHitMap() }
    var overlayRoot by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var overlayWidth by remember { mutableStateOf(0f) }
    val onLongPressText: ((Int) -> Unit)? = if (commentsEnabled) { offset -> pickerOffset = offset } else null
    val onMarkClick: (ExcerptMark) -> Unit = { m -> onOpenExcerptComments(m.start, m.end, m.text) }

    var pageIndex by remember(story.id, readerMode) {
        mutableStateOf(initialPageIndex.coerceAtLeast(0))
    }
    // A página salva só vale depois da paginação REAL (com a tela medida). Antes disso as páginas são provisórias
    // (poucas, sem posição) e aplicar a página ali zerava o progresso, que era regravado logo em seguida.
    var appliedInitial by remember(story.id) { mutableStateOf(false) }
    LaunchedEffect(pages, pageContainerSize, readerMode, initialPageIndex, initialBodyOffset, story.id) {
        val measured = readerMode != "paginated" || (pageContainerSize.width > 0 && pageContainerSize.height > 0)
        if (!appliedInitial && measured && pages.isNotEmpty()) {
            val target = if (readerMode == "paginated" && initialBodyOffset >= 0) {
                // Acha a página que contém o ponto do texto onde a pessoa parou (vale mesmo se a fonte/tela mudou).
                pages.indexOfLast { it.blocks.isNotEmpty() && it.blocks.first().bodyStart <= initialBodyOffset }
                    .coerceAtLeast(0)
            } else {
                initialPageIndex.coerceIn(0, pages.lastIndex.coerceAtLeast(0))
            }
            pageIndex = if (dualActive) target - target % 2 else target
            appliedInitial = true
        } else if (appliedInitial && pageIndex > pages.lastIndex) {
            pageIndex = pages.lastIndex.coerceAtLeast(0)
        }
    }

    // Ao entrar em página dupla, a página da esquerda é sempre uma de índice par.
    LaunchedEffect(dualActive) { if (dualActive && pageIndex % 2 != 0) pageIndex-- }

    // Girar a tela, entrar/sair da tela cheia ou mudar a fonte repagina o capítulo: guarda a posição de leitura
    // (onde começa a página atual no texto) e, depois de repaginar, volta para a página que contém esse ponto.
    var anchorBodyStart by remember(chapter.id) { mutableStateOf(0) }
    var anchoredPages by remember(chapter.id) { mutableStateOf<List<ReaderPage>?>(null) }
    LaunchedEffect(pages, pageIndex) {
        if (readerMode != "paginated" || pageContainerSize.width <= 0) return@LaunchedEffect
        if (anchoredPages === pages) {
            pages.getOrNull(pageIndex)?.blocks?.firstOrNull()?.let { anchorBodyStart = it.bodyStart }
        } else {
            if (anchoredPages != null) {
                val target = pages.indexOfLast { it.blocks.isNotEmpty() && it.blocks.first().bodyStart <= anchorBodyStart }
                    .coerceAtLeast(0)
                pageIndex = if (dualActive) target - target % 2 else target
            }
            anchoredPages = pages
        }
    }

    // --- Avanço controlado: só passa de capítulo depois de chegar ao fim dele (ou ao fazer uma escolha) ---
    LaunchedEffect(chapterIndex) { scrollState.scrollTo(0) }
    val scrollAtEnd by remember {
        derivedStateOf { scrollState.maxValue != Int.MAX_VALUE && scrollState.value >= scrollState.maxValue - 48 }
    }
    val atChapterEnd = if (readerMode == "paginated") pageIndex >= (pages.lastIndex - (pageStep - 1)).coerceAtLeast(0) else scrollAtEnd
    val latestAtChapterEnd by rememberUpdatedState(atChapterEnd)
    var finishedChapters by remember(story.id) { mutableStateOf(setOf<String>()) }
    LaunchedEffect(chapter.id, atChapterEnd) {
        if (atChapterEnd && chapter.id !in finishedChapters) {
            // Espera o layout do capítulo novo assentar para não marcar como lido por engano.
            kotlinx.coroutines.delay(200)
            if (latestAtChapterEnd) finishedChapters = finishedChapters + chapter.id
        }
    }
    // Capítulo já terminado antes pode ser atravessado de novo sem reler tudo.
    val canProceed = atChapterEnd || chapter.id in finishedChapters

    // Salva o progresso. Modo paginado: capítulo, página e o ponto do texto onde a página começa (só depois de
    // aplicar a posição salva, para não sobrescrevê-la). Modo contínuo: capítulo e posição da rolagem.
    LaunchedEffect(story.id, chapterIndex, pageIndex, pages, appliedInitial, readerMode) {
        if (readerMode == "paginated" && appliedInitial) {
            val offset = if (pageContainerSize.width > 0) pages.getOrNull(pageIndex)?.blocks?.firstOrNull()?.bodyStart ?: -1 else -1
            saveReadingProgress(context, story.id, chapterIndex, pageIndex, bodyOffset = offset)
        }
    }
    var scrollInitialDone by remember(story.id) { mutableStateOf(false) }
    // Modo contínuo: volta para onde a rolagem estava, assim que o texto é medido.
    LaunchedEffect(scrollState.maxValue, readerMode) {
        if (readerMode != "paginated" && !scrollInitialDone && scrollState.maxValue > 0 && scrollState.maxValue != Int.MAX_VALUE) {
            if (initialScrollFraction >= 0f) {
                scrollState.scrollTo((initialScrollFraction.coerceIn(0f, 1f) * scrollState.maxValue).toInt())
            }
            scrollInitialDone = true
        }
    }
    val scrollReady = readerMode == "paginated" || initialScrollFraction < 0f || scrollInitialDone
    LaunchedEffect(story.id, chapterIndex, readerMode, scrollReady) {
        if (readerMode == "paginated" || !scrollReady) return@LaunchedEffect
        var first = true
        snapshotFlow { scrollState.value to scrollState.maxValue }.collectLatest { (value, max) ->
            // O primeiro registro (ao entrar no capítulo) é imediato; os de rolagem esperam o dedo parar.
            if (!first) kotlinx.coroutines.delay(500)
            first = false
            val fraction = if (max > 0 && max != Int.MAX_VALUE) value.toFloat() / max else 0f
            saveReadingProgress(context, story.id, chapterIndex, 0, scrollFraction = fraction.coerceIn(0f, 1f))
        }
    }

    // Animação de troca de capítulo
    val chapterAnim = remember { Animatable(0f) }
    val coroutineScope = rememberCoroutineScope()
    var prevChapterIndex by remember { mutableStateOf(chapterIndex) }
    LaunchedEffect(chapterIndex) {
        if (prevChapterIndex != chapterIndex) {
            pageIndex = 0
            val forward = chapterIndex > prevChapterIndex
            chapterAnim.snapTo(if (forward) 0.18f else -0.18f)
            chapterAnim.animateTo(0f, animationSpec = tween(400, easing = FastOutSlowInEasing))
            prevChapterIndex = chapterIndex
        }
    }

    /**
     * Curl unificado:
     * - progress 0 = página atual parada
     * - progress 1 = página atual totalmente virada, revela under
     * - forward: under = próxima; ao terminar pageIndex++
     * - reverse: under = anterior; ao terminar pageIndex--
     * NÃO altera pageIndex no meio da animação.
     */
    val curlAnim = remember { Animatable(0f) }
    var curlDirection by remember { mutableStateOf(1) } // 1 frente, -1 trás
    var curlTouchYRatio by remember { mutableStateOf(0.55f) }

    // Em tela cheia não há botões "Anterior/Próximo": virar a página além do fim/início muda de capítulo
    // (ou, se há escolhas, sai da tela cheia para mostrá-las).
    val endHasChoices = chapter.choices.isNotEmpty() && !chapter.isEnding
    val endIsFinal = !endHasChoices && (chapter.isEnding || chapterIndex >= story.chapters.lastIndex)
    fun advancePastEnd() {
        when {
            endHasChoices -> onFullscreenChangeNow(false)
            endIsFinal -> onFinishChapter()
            else -> onNext()
        }
    }
    fun retreatBeforeStart() {
        if (canGoBack || (!story.isChoiceStory && chapterIndex > 0)) onPrevious()
    }
    // Modo contínuo em tela cheia: ao chegar ao fim da rolagem, volta a mostrar os botões.
    LaunchedEffect(scrollAtEnd, fullscreen) {
        if (fullscreen && readerMode != "paginated" && scrollAtEnd && scrollState.maxValue > 0 && scrollState.maxValue != Int.MAX_VALUE) {
            onFullscreenChange(false)
        }
    }

    // Página dupla: uma folha inteira vira em cima da outra, em torno da lombada (como num livro aberto).
    // flip: 0 = parado, 1 = folha totalmente virada. flipDir: 1 = avançar (folha da direita vai para a esquerda),
    // -1 = voltar. flipBase guarda a página da esquerda de quando a virada começou, para o desenho não depender
    // do momento exato em que pageIndex muda no fim da animação.
    val flip = remember { Animatable(0f) }
    var flipDir by remember { mutableStateOf(1) }
    var flipBase by remember { mutableStateOf(0) }
    fun canFlip(forward: Boolean) = if (forward) pageIndex + 2 <= pages.lastIndex else pageIndex > 0
    fun animateSpread(forward: Boolean) {
        if (flip.isRunning) return
        if (!canFlip(forward)) {
            if (fullscreenNow) { if (forward) advancePastEnd() else retreatBeforeStart() }
            return
        }
        coroutineScope.launch {
            flipDir = if (forward) 1 else -1
            flipBase = pageIndex
            flip.snapTo(0.001f)
            flip.animateTo(1f, tween(520, easing = FastOutSlowInEasing))
            pageIndex = if (forward) pageIndex + 2 else (pageIndex - 2).coerceAtLeast(0)
            flip.snapTo(0f)
        }
    }

    fun animatePageTurn(forward: Boolean, startYRatio: Float = 0.55f) {
        if (curlAnim.isRunning) return
        if (forward) {
            if (pageIndex >= pages.lastIndex) { if (fullscreenNow) advancePastEnd(); return }
            coroutineScope.launch {
                curlDirection = 1
                curlTouchYRatio = startYRatio
                curlAnim.snapTo(0.02f)
                curlAnim.animateTo(1f, animationSpec = tween(460, easing = FastOutSlowInEasing))
                pageIndex++
                curlAnim.snapTo(0f)
            }
        } else {
            if (pageIndex <= 0) { if (fullscreenNow) retreatBeforeStart(); return }
            coroutineScope.launch {
                curlDirection = -1
                curlTouchYRatio = startYRatio
                curlAnim.snapTo(0.02f)
                curlAnim.animateTo(1f, animationSpec = tween(460, easing = FastOutSlowInEasing))
                pageIndex--
                curlAnim.snapTo(0f)
            }
        }
    }

    // ---- Controle remoto, teclado e mouse (modo TV) ----
    // O foco fica na área de leitura; dali: setas esquerda/direita (ou PageUp/PageDown/Espaço) viram a página,
    // OK/Enter entra e sai da tela cheia, e no modo contínuo cima/baixo rolam o texto. Fora da área de leitura
    // (nos botões) as setas navegam normalmente entre os botões.
    val readerFocus = remember { FocusRequester() }
    var readerAreaFocused by remember { mutableStateOf(false) }
    fun turnPage(forward: Boolean) {
        if (dualActive) animateSpread(forward) else animatePageTurn(forward)
    }
    fun scrollReader(down: Boolean, fraction: Float) {
        val step = with(density) { configuration.screenHeightDp.dp.toPx() } * fraction
        coroutineScope.launch { scrollState.animateScrollBy(if (down) step else -step) }
    }
    fun handleReaderKey(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        val key = event.key
        val paginated = readerMode == "paginated"
        val forwardKey = key == Key.DirectionRight || key == Key.PageDown || key == Key.Spacebar
        val backKey = key == Key.DirectionLeft || key == Key.PageUp
        return when {
            key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter -> {
                if (event.nativeKeyEvent.repeatCount == 0) toggleFullscreen()
                true
            }
            paginated && forwardKey -> { turnPage(true); true }
            paginated && backKey -> { turnPage(false); true }
            // Modo contínuo: setas rolam; no fim/início deixa o foco seguir para os botões.
            !paginated && (key == Key.DirectionDown || key == Key.PageDown || key == Key.Spacebar) ->
                if (scrollAtEnd) false else { scrollReader(true, if (key == Key.DirectionDown) 0.3f else 0.8f); true }
            !paginated && (key == Key.DirectionUp || key == Key.PageUp) ->
                if (scrollState.value <= 0) false else { scrollReader(false, if (key == Key.DirectionUp) 0.3f else 0.8f); true }
            else -> false
        }
    }
    val keyArea = Modifier
        .focusRequester(readerFocus)
        .onFocusChanged { readerAreaFocused = it.isFocused }
        .focusable()
        .then(
            if (readerMode == "paginated") {
                Modifier.onWheelTurn(pageIndex * 2 + (if (dualActive) 1 else 0), { turnPage(true) }, { turnPage(false) })
            } else Modifier
        )
    // Ao abrir o leitor, ao mudar de modo ou ao entrar/sair da tela cheia (os botões somem), o foco volta para a leitura.
    LaunchedEffect(fullscreen, readerMode, dualActive, chapterIndex) {
        runCatching { readerFocus.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event -> if (readerAreaFocused) handleReaderKey(event) else false }
            // Temas com foto: a foto é pintada pelo Scaffold (cobrindo também barras de cima e de baixo).
            .then(if (theme.backgroundRes != null) Modifier else Modifier.readerBackground(theme))
            .graphicsLayer {
                val t = chapterAnim.value
                translationX = t * size.width * 0.28f
                alpha = 1f - kotlin.math.abs(t) * 1.2f
            }
    ) {
        if (readerMode == "paginated" && dualActive) {
            // ---- Página dupla: livro aberto, duas páginas lado a lado ----
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 2.dp)
                    .onSizeChanged { pageContainerSize = it }
                    .then(keyArea)
            ) {
                val flipP = flip.value
                val flipping = flipP > 0.001f
                // Durante a virada o desenho usa a página de quando ela começou (flipBase), não pageIndex.
                val base = if (flipping) flipBase else pageIndex
                val forwardFlip = flipDir == 1
                val curLeft = pages.getOrElse(base) { EMPTY_READER_PAGE }
                val curRight = pages.getOrElse(base + 1) { EMPTY_READER_PAGE }

                if (!flipping) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            BookSheetCard(
                                page = curLeft, marks = excerptMarks, showGutter = commentsEnabled, hit = hitMap,
                                fontSize = fontSize, lineHeightMult = lineHeightMult, pageMarginDp = pageMarginDp,
                                fontFamily = fontFamily, theme = theme, shadowIntensity = 0f
                            )
                        }
                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            BookSheetCard(
                                page = curRight, marks = excerptMarks, showGutter = commentsEnabled, hit = hitMapRight,
                                fontSize = fontSize, lineHeightMult = lineHeightMult, pageMarginDp = pageMarginDp,
                                fontFamily = fontFamily, theme = theme, shadowIntensity = 0f
                            )
                        }
                    }
                } else {
                    // Avançar: a folha da direita (frente = página direita atual, verso = próxima página esquerda)
                    // gira para a esquerda e revela a próxima página direita. Voltar é o movimento contrário.
                    val underLeft = if (forwardFlip) curLeft else pages.getOrElse(base - 2) { EMPTY_READER_PAGE }
                    val underRight = if (forwardFlip) pages.getOrElse(base + 3) { EMPTY_READER_PAGE } else curRight
                    val sheetFront = if (forwardFlip) curRight else curLeft
                    val sheetBack = if (forwardFlip) pages.getOrElse(base + 2) { EMPTY_READER_PAGE }
                                    else pages.getOrElse(base - 1) { EMPTY_READER_PAGE }
                    // A página que está sendo revelada recebe sombra da folha, que some conforme ela se afasta.
                    val revealShade = (1f - flipP) * 0.3f
                    Row(modifier = Modifier.fillMaxSize()) {
                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            BookSheetCard(
                                page = underLeft, fontSize = fontSize, lineHeightMult = lineHeightMult,
                                pageMarginDp = pageMarginDp, fontFamily = fontFamily, theme = theme,
                                shadowIntensity = if (forwardFlip) 0f else revealShade
                            )
                        }
                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            BookSheetCard(
                                page = underRight, fontSize = fontSize, lineHeightMult = lineHeightMult,
                                pageMarginDp = pageMarginDp, fontFamily = fontFamily, theme = theme,
                                shadowIntensity = if (forwardFlip) revealShade else 0f
                            )
                        }
                    }
                    // A folha girando: ocupa a metade de onde sai e gira em torno da lombada.
                    Row(modifier = Modifier.fillMaxSize()) {
                        if (forwardFlip) Spacer(Modifier.weight(1f).fillMaxHeight())
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .graphicsLayer {
                                    transformOrigin = TransformOrigin(if (forwardFlip) 0f else 1f, 0.5f)
                                    rotationY = (if (forwardFlip) -180f else 180f) * flipP
                                    cameraDistance = 14f * this.density
                                }
                        ) {
                            if (flipP < 0.5f) {
                                BookSheetCard(
                                    page = sheetFront, fontSize = fontSize, lineHeightMult = lineHeightMult,
                                    pageMarginDp = pageMarginDp, fontFamily = fontFamily, theme = theme,
                                    shadowIntensity = 0f
                                )
                            } else {
                                // Verso da folha: passou de 90°, então o conteúdo é desvirado para ler normalmente.
                                Box(modifier = Modifier.fillMaxSize().graphicsLayer { rotationY = 180f }) {
                                    BookSheetCard(
                                        page = sheetBack, fontSize = fontSize, lineHeightMult = lineHeightMult,
                                        pageMarginDp = pageMarginDp, fontFamily = fontFamily, theme = theme,
                                        shadowIntensity = 0f
                                    )
                                }
                            }
                            // A folha escurece quando está de lado (menos luz de frente).
                            Box(
                                modifier = Modifier.fillMaxSize().background(
                                    Color.Black.copy(alpha = kotlin.math.sin(Math.PI * flipP).toFloat() * 0.32f)
                                )
                            )
                        }
                        if (!forwardFlip) Spacer(Modifier.weight(1f).fillMaxHeight())
                    }
                }
                // Lombada: sombra suave no encontro das duas páginas.
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxHeight()
                        .width(28.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.22f), Color.Transparent)
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { c ->
                            overlayRoot = c.positionInRoot()
                            overlayWidth = c.size.width.toFloat()
                        }
                        .pointerInput(pageIndex, pages.size, chapterIndex, commentsEnabled, excerptMarks) {
                            detectTapGestures(onLongPress = { offset ->
                                if (commentsEnabled) {
                                    val map = if (offset.x < size.width / 2f) hitMap else hitMapRight
                                    map.bodyOffsetAt(overlayRoot.x + offset.x, overlayRoot.y + offset.y, 48.dp.toPx())
                                        ?.let { pickerOffset = it }
                                }
                            }) { offset ->
                                val w = size.width.coerceAtLeast(1).toFloat()
                                val pageW = w / 2f
                                val xInPage = if (offset.x < pageW) offset.x else offset.x - pageW
                                val map = if (offset.x < pageW) hitMap else hitMapRight
                                val mark = if (commentsEnabled && xInPage >= pageW - (pageMarginDp + 18f).dp.toPx())
                                    map.markAt(overlayRoot.y + offset.y, excerptMarks, 28.dp.toPx()) else null
                                if (mark != null) { onMarkClick(mark); return@detectTapGestures }
                                when {
                                    offset.x <= w * READER_EDGE_TAP_FRACTION -> animateSpread(false)
                                    offset.x >= w * (1f - READER_EDGE_TAP_FRACTION) -> animateSpread(true)
                                    else -> toggleFullscreen()
                                }
                            }
                        }
                        .pointerInput(pageIndex, pages.size, chapterIndex) {
                            // Arrastar acompanha o dedo: a folha vira junto; soltar depois de ~30% termina a virada.
                            var total = 0f
                            var dir = 0
                            detectHorizontalDragGestures(
                                onDragStart = { total = 0f; dir = 0 },
                                onHorizontalDrag = { change, amount ->
                                    change.consume()
                                    if (flip.isRunning && dir == 0) return@detectHorizontalDragGestures
                                    total += amount
                                    if (dir == 0 && kotlin.math.abs(total) > 14f) {
                                        if (total < 0f && canFlip(true)) {
                                            dir = 1; flipDir = 1; flipBase = pageIndex
                                        } else if (total > 0f && canFlip(false)) {
                                            dir = -1; flipDir = -1; flipBase = pageIndex
                                        }
                                    }
                                    if (dir != 0) {
                                        val p = (kotlin.math.abs(total) / (size.width * 0.8f)).coerceIn(0.001f, 1f)
                                        coroutineScope.launch { flip.snapTo(p) }
                                    }
                                },
                                onDragEnd = {
                                    val started = dir
                                    val progressNow = flip.value
                                    coroutineScope.launch {
                                        if (started != 0) {
                                            if (progressNow > 0.3f) {
                                                flip.animateTo(1f, tween(260, easing = FastOutSlowInEasing))
                                                pageIndex = if (started == 1) pageIndex + 2 else (pageIndex - 2).coerceAtLeast(0)
                                                flip.snapTo(0f)
                                            } else {
                                                flip.animateTo(0f, tween(200))
                                            }
                                        } else if (fullscreenNow) {
                                            // Em tela cheia, arrastar além do fim/início do capítulo muda de capítulo.
                                            val threshold = 60.dp.toPx()
                                            if (total <= -threshold) advancePastEnd() else if (total >= threshold) retreatBeforeStart()
                                        }
                                    }
                                },
                                onDragCancel = { coroutineScope.launch { flip.animateTo(0f, tween(160)) } }
                            )
                        }
                )
            }
        } else if (readerMode == "paginated") {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 2.dp)
                    .onSizeChanged { pageContainerSize = it }
                    .then(keyArea)
            ) {
                val progress = curlAnim.value
                val reverse = curlDirection == -1
                // Avançar: a página atual se enrola para a esquerda (progress 0 -> 1) e revela a próxima.
                // Voltar: é o movimento inverso, como num livro de verdade: a página anterior
                // volta da borda esquerda, desenrolando sobre a página atual (progresso invertido).
                val curlP = if (reverse) 1f - progress else progress
                val currentText = pages.getOrElse(pageIndex) { EMPTY_READER_PAGE }
                val underText = if (reverse) currentText else pages.getOrElse(pageIndex + 1) { EMPTY_READER_PAGE }
                val overText = if (reverse) pages.getOrElse(pageIndex - 1) { EMPTY_READER_PAGE } else currentText

                if (progress > 0.001f) {
                    BookSheetCard(
                        page = underText,
                        fontSize = fontSize,
                        lineHeightMult = lineHeightMult,
                        pageMarginDp = pageMarginDp,
                        fontFamily = fontFamily,
                        theme = theme,
                        shadowIntensity = (1f - curlP) * 0.28f
                    )
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    if (progress <= 0.001f) {
                        BookSheetCard(
                            page = currentText,
                            marks = excerptMarks,
                            showGutter = commentsEnabled,
                            hit = hitMap,
                            fontSize = fontSize,
                            lineHeightMult = lineHeightMult,
                            pageMarginDp = pageMarginDp,
                            fontFamily = fontFamily,
                            theme = theme,
                            shadowIntensity = 0f
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    clip = true
                                    shape = PageCurlClipShape(progress = curlP, touchYRatio = curlTouchYRatio)
                                }
                        ) {
                            BookSheetCard(
                                page = overText,
                                fontSize = fontSize,
                                lineHeightMult = lineHeightMult,
                                pageMarginDp = pageMarginDp,
                                fontFamily = fontFamily,
                                theme = theme,
                                shadowIntensity = 0f
                            )
                        }
                        PageCurlOverlay(
                            progress = curlP,
                            touchYRatio = curlTouchYRatio,
                            pageColor = theme.surface,
                            textColor = theme.text,
                            previewText = overText.plain,
                            fontSize = fontSize,
                            lineHeightMult = lineHeightMult,
                            fontFamily = fontFamily,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                // Toque nas laterais (25% de cada lado) vira a página; arrastar continua funcionando.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { c ->
                            overlayRoot = c.positionInRoot()
                            overlayWidth = c.size.width.toFloat()
                        }
                        .pointerInput(pageIndex, pages.size, chapterIndex, commentsEnabled, excerptMarks) {
                            detectTapGestures(onLongPress = { offset ->
                                if (commentsEnabled) {
                                    hitMap.bodyOffsetAt(overlayRoot.x + offset.x, overlayRoot.y + offset.y, 48.dp.toPx())
                                        ?.let { pickerOffset = it }
                                }
                            }) { offset ->
                                val w = size.width.coerceAtLeast(1).toFloat()
                                val yRatio = (offset.y / size.height.coerceAtLeast(1)).coerceIn(0.15f, 0.85f)
                                // Toque no símbolo de comentários (borda direita) abre o trecho em vez de virar a página.
                                val mark = if (commentsEnabled && offset.x >= w - (pageMarginDp + 18f).dp.toPx())
                                    hitMap.markAt(overlayRoot.y + offset.y, excerptMarks, 28.dp.toPx()) else null
                                if (mark != null) { onMarkClick(mark); return@detectTapGestures }
                                when {
                                    offset.x <= w * READER_EDGE_TAP_FRACTION -> animatePageTurn(false, yRatio)
                                    offset.x >= w * (1f - READER_EDGE_TAP_FRACTION) -> animatePageTurn(true, yRatio)
                                    else -> toggleFullscreen()
                                }
                            }
                        }
                        .pointerInput(pageIndex, pages.size, chapterIndex) {
                            var dragStartX = 0f
                            var totalDragX = 0f
                            var activeDir = 0
                            detectDragGestures(
                                onDragStart = { offset ->
                                    dragStartX = offset.x
                                    totalDragX = 0f
                                    activeDir = 0
                                    curlTouchYRatio = (offset.y / size.height.coerceAtLeast(1)).coerceIn(0.15f, 0.85f)
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    if (curlAnim.isRunning && activeDir == 0) return@detectDragGestures
                                    totalDragX += dragAmount.x
                                    val width = size.width.coerceAtLeast(1).toFloat()
                                    if (activeDir == 0 && kotlin.math.abs(totalDragX) > 14f) {
                                        if (totalDragX < 0f && pageIndex < pages.lastIndex) {
                                            activeDir = 1
                                            curlDirection = 1
                                        } else if (totalDragX > 0f && pageIndex > 0) {
                                            activeDir = -1
                                            curlDirection = -1
                                        }
                                    }
                                    if (activeDir == 1) {
                                        val p = (-totalDragX / (width * 0.80f)).coerceIn(0f, 1f)
                                        curlTouchYRatio = (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0.15f, 0.85f)
                                        coroutineScope.launch { curlAnim.snapTo(p) }
                                    } else if (activeDir == -1) {
                                        // Arraste para a direita aumenta o progresso (vira a página atual para revelar a anterior)
                                        val p = (totalDragX / (width * 0.80f)).coerceIn(0f, 1f)
                                        curlTouchYRatio = (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0.15f, 0.85f)
                                        coroutineScope.launch { curlAnim.snapTo(p) }
                                    }
                                },
                                onDragEnd = {
                                    val progressNow = curlAnim.value
                                    coroutineScope.launch {
                                        when (activeDir) {
                                            1 -> {
                                                if (progressNow > 0.28f) {
                                                    curlAnim.animateTo(1f, tween(280, easing = FastOutSlowInEasing))
                                                    pageIndex++
                                                    curlAnim.snapTo(0f)
                                                } else {
                                                    curlAnim.animateTo(0f, tween(200))
                                                }
                                            }
                                            -1 -> {
                                                if (progressNow > 0.28f) {
                                                    curlAnim.animateTo(1f, tween(280, easing = FastOutSlowInEasing))
                                                    pageIndex--
                                                    curlAnim.snapTo(0f)
                                                } else {
                                                    curlAnim.animateTo(0f, tween(200))
                                                }
                                            }
                                            else -> {
                                                // Toque simples nas faixas laterais (~22% cada lado)
                                                val w = size.width.toFloat()
                                                val leftZone = w * READER_EDGE_TAP_FRACTION
                                                val rightZone = w * (1f - READER_EDGE_TAP_FRACTION)
                                                when {
                                                    dragStartX <= leftZone -> animatePageTurn(false, curlTouchYRatio)
                                                    dragStartX >= rightZone -> animatePageTurn(true, curlTouchYRatio)
                                                }
                                            }
                                        }
                                    }
                                },
                                onDragCancel = {
                                    coroutineScope.launch { curlAnim.animateTo(0f, tween(160)) }
                                }
                            )
                        }
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .then(keyArea)
                    .onMiddleTap(from = READER_EDGE_TAP_FRACTION, to = 1f - READER_EDGE_TAP_FRACTION) { toggleFullscreen() }
                    .verticalScroll(scrollState)
                    .padding(start = pageMarginDp.dp, end = (pageMarginDp - gutterDp).coerceAtLeast(0f).dp, top = 8.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val images = chapter.images.sortedBy { it.position }
                var textStart = 0
                images.forEach { image ->
                    val imagePosition = image.position.coerceIn(textStart, chapter.body.length)
                    if (imagePosition > textStart) {
                        ReaderContinuousBlocks(
                            chapter = chapterTextSlice(chapter, textStart, imagePosition),
                            marks = excerptMarks,
                            theme = theme,
                            fontSize = fontSize,
                            lineHeightMult = lineHeightMult,
                            fontFamily = fontFamily,
                            pageMarginDp = pageMarginDp,
                            showGutter = commentsEnabled,
                            onLongPressOffset = onLongPressText,
                            onMarkClick = onMarkClick,
                            bodyOffset = textStart
                        )
                    }
                    ChapterInlineImage(image, theme, fontFamily)
                    textStart = imagePosition
                }
                if (textStart < chapter.body.length || images.isEmpty()) {
                    ReaderContinuousBlocks(
                        chapter = chapterTextSlice(chapter, textStart, chapter.body.length),
                        marks = excerptMarks,
                        theme = theme,
                        fontSize = fontSize,
                        lineHeightMult = lineHeightMult,
                        fontFamily = fontFamily,
                        pageMarginDp = pageMarginDp,
                        showGutter = commentsEnabled,
                        onLongPressOffset = onLongPressText,
                        onMarkClick = onMarkClick,
                        bodyOffset = textStart
                    )
                }
            }
        }

        if (!fullscreen) {
        if (chapter.curiosities.isNotBlank()) {
            TextButton(
                onClick = { showCuriosities = true },
                modifier = Modifier.padding(horizontal = 8.dp)
            ) { Text("✦ Curiosidades do capítulo", color = theme.accent, fontSize = 13.sp, fontFamily = fontFamily) }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onPrevious,
                enabled = canGoBack || (!story.isChoiceStory && chapterIndex > 0),
                border = BorderStroke(1.dp, theme.secondary.copy(alpha = 0.4f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = theme.text)
            ) { Text("Anterior") }

            if (readerMode == "paginated") {
                Text(
                    if (dualActive) "${pageIndex + 1}–${minOf(pageIndex + 2, pages.size).coerceAtLeast(1)} / ${pages.size.coerceAtLeast(1)}"
                    else "${pageIndex + 1} / ${pages.size.coerceAtLeast(1)}",
                    color = theme.secondary,
                    fontSize = 13.sp,
                    fontFamily = fontFamily
                )
            } else {
                Text(
                    "Cap. ${chapterIndex + 1}/${story.chapters.size}",
                    color = theme.secondary,
                    fontSize = 13.sp,
                    fontFamily = fontFamily
                )
            }

            val hasChoices = chapter.choices.isNotEmpty() && !chapter.isEnding
            // Botão "Fim": final alternativo ou último capítulo (sem escolhas).
            val isFinalButton = !hasChoices && (chapter.isEnding || chapterIndex >= story.chapters.lastIndex)
            // Os botões são só de capítulo; as páginas viram por arraste ou toque nas laterais.
            Button(
                onClick = {
                    if (isFinalButton) onFinishChapter() else onNext()
                },
                enabled = !hasChoices && canProceed,
                colors = ButtonDefaults.buttonColors(containerColor = theme.accent, contentColor = theme.background)
            ) {
                Text(
                    when {
                        hasChoices -> "Escolha"
                        isFinalButton -> "Fim"
                        else -> "Próximo"
                    }
                )
            }
        }

        if (chapter.choices.isNotEmpty() && !chapter.isEnding && canProceed) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                chapter.choices.forEach { choice ->
                    Button(
                        onClick = { onChoice(choice) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = theme.surface, contentColor = theme.text)
                    ) { Text(choice.text, fontFamily = fontFamily) }
                }
            }
        }
        } // fim de !fullscreen
    }

    if (showCuriosities) {
        AlertDialog(
            onDismissRequest = { showCuriosities = false },
            title = { Text("Curiosidades do capítulo") },
            text = { Text(chapter.curiosities, modifier = Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { showCuriosities = false }) { Text("Fechar", color = Accent) } },
            containerColor = CardColor, titleContentColor = PrimaryText, textContentColor = SecondaryText
        )
    }

    pickerOffset?.let { offset ->
        val (rs0, re0) = excerptRange(chapter.body, offset, pickerSize)
        val preview = chapter.body.substring(rs0.coerceIn(0, chapter.body.length), re0.coerceIn(0, chapter.body.length))
        AlertDialog(
            onDismissRequest = { pickerOffset = null },
            title = { Text("Comentar trecho") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ExcerptSize.values().forEach { size ->
                            FilterChip(selected = pickerSize == size, onClick = { pickerSize = size }, label = { Text(size.label, fontSize = 12.sp) })
                        }
                    }
                    Text("“$preview”", color = PrimaryText, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                        modifier = Modifier.verticalScroll(rememberScrollState()).heightIn(max = 180.dp))
                }
            },
            dismissButton = { TextButton(onClick = { pickerOffset = null }) { Text("Cancelar") } },
            confirmButton = {
                TextButton(onClick = {
                    pickerOffset = null
                    if (preview.isNotBlank()) onOpenExcerptComments(rs0, re0, preview)
                }) { Text("Ver / comentar", color = Accent) }
            },
            containerColor = CardColor, titleContentColor = PrimaryText, textContentColor = SecondaryText
        )
    }

    if (showReaderMenu) {
        AlertDialog(
            onDismissRequest = { showReaderMenu = false },
            title = { Text("Leitura", color = PrimaryText) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("Tema", color = SecondaryText, fontSize = 12.sp)
                    READER_THEME_OPTIONS.forEach { (id, label) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { onReaderThemeChange(id) }.padding(vertical = 2.dp)
                        ) {
                            RadioButton(selected = readerThemeId == id, onClick = { onReaderThemeChange(id) }, colors = RadioButtonDefaults.colors(selectedColor = Accent))
                            Text(label, color = PrimaryText, fontSize = 14.sp)
                        }
                    }
                    Text("Cor do texto", color = SecondaryText, fontSize = 12.sp)
                    ReaderTextColorPicker(
                        selected = readerTextColor,
                        themeText = readerThemeColors(readerThemeId).text,
                        onSelect = onReaderTextColorChange
                    )
                    Text("Fonte", color = SecondaryText, fontSize = 12.sp)
                    READER_FONT_OPTIONS.forEach { (id, label) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { onReaderFontFamilyChange(id) }.padding(vertical = 2.dp)
                        ) {
                            RadioButton(selected = readerFontFamily == id, onClick = { onReaderFontFamilyChange(id) }, colors = RadioButtonDefaults.colors(selectedColor = Accent))
                            ReaderFontSample(fontId = id, label = label, modifier = Modifier.weight(1f))
                        }
                    }
                    CustomFontSection(selectedId = readerFontFamily, onSelect = onReaderFontFamilyChange)
                    Text("Tamanho: ${fontSize.toInt()} sp", color = SecondaryText, fontSize = 12.sp)
                    Slider(
                        value = fontSize,
                        onValueChange = onFontSizeChange,
                        valueRange = 8f..32f,
                        steps = 23,
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent)
                    )
                    Text("Espaçamento de linhas: ${"%.2f".format(lineHeightMult)}×", color = SecondaryText, fontSize = 12.sp)
                    Slider(
                        value = lineHeightMult,
                        onValueChange = onLineHeightChange,
                        valueRange = 1.2f..2.2f,
                        steps = 19,
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent)
                    )
                    Text("Margem: ${pageMarginDp.toInt()} dp", color = SecondaryText, fontSize = 12.sp)
                    Slider(
                        value = pageMarginDp,
                        onValueChange = onPageMarginChange,
                        valueRange = 8f..40f,
                        steps = 15,
                        colors = SliderDefaults.colors(thumbColor = Accent, activeTrackColor = Accent)
                    )
                    Text("Modo de leitura", color = SecondaryText, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = readerMode == "continuous",
                            onClick = { onReaderModeChange("continuous") },
                            label = { Text("Contínuo") }
                        )
                        FilterChip(
                            selected = readerMode == "paginated",
                            onClick = { onReaderModeChange("paginated") },
                            label = { Text("Paginado") }
                        )
                    }
                    ReaderDisplayOptions(
                        orientation = readerOrientation,
                        onOrientationChange = onReaderOrientationChange,
                        dualPage = readerDualPage,
                        onDualPageChange = onReaderDualPageChange,
                        paginated = readerMode == "paginated"
                    )
                    Text("Dica: toque no meio da tela para ler em tela cheia.", color = SecondaryText, fontSize = 11.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = { showReaderMenu = false }) { Text("Fechar", color = Accent) }
            },
            containerColor = CardColor,
            titleContentColor = PrimaryText,
            textContentColor = SecondaryText
        )
    }

    if (showEnding) {
        val endTitle = when {
            chapter.isEnding -> "Fim"
            story.status == STATUS_COMPLETE -> "Fim da história"
            story.status == STATUS_CANCELLED -> "História cancelada"
            else -> "História em andamento"
        }
        val endMessage = when {
            // Final alternativo: mostra a mensagem escrita pelo autor para ESTE final.
            chapter.isEnding ->
                chapter.endingMessage.ifBlank { "Você chegou a um desfecho desta história." }
            story.status == STATUS_COMPLETE ->
                "Você chegou ao fim dessa história!"
            story.status == STATUS_CANCELLED ->
                "O autor decidiu que não irá mais continuar essa história."
            else -> {
                val date = java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale("pt", "BR"))
                    .format(java.util.Date(story.lastUpdated))
                "Esta história ainda está incompleta…\nAtualizado pela última vez em: $date"
            }
        }
        AlertDialog(
            onDismissRequest = onDismissEnding,
            title = { Text(endTitle) },
            text = { Text(endMessage) },
            confirmButton = { TextButton(onClick = onDismissEnding) { Text("OK") } },
            containerColor = CardColor, titleContentColor = PrimaryText, textContentColor = SecondaryText
        )
    }
}

/**
 * Paginação exata usando TextMeasurer: calcula quantas linhas inteiras cabem na altura útil
 * da página para a fonte/tamanho escolhidos, garantindo que nenhuma linha seja picotada.
 */
internal fun paginateTextByLayout(
    body: String,
    textMeasurer: androidx.compose.ui.text.TextMeasurer,
    style: androidx.compose.ui.text.TextStyle,
    maxWidthPx: Int,
    maxHeightPx: Int
): List<String> {
    if (body.isBlank()) return listOf("")
    val layout = textMeasurer.measure(
        text = AnnotatedString(body),
        style = style,
        constraints = androidx.compose.ui.unit.Constraints(maxWidth = maxWidthPx)
    )
    val lineCount = layout.lineCount
    if (lineCount == 0) return listOf(body)

    val pages = mutableListOf<String>()
    var pageStartLine = 0
    while (pageStartLine < lineCount) {
        val pageTopY = layout.getLineTop(pageStartLine)
        var lastFittingLine = pageStartLine
        for (line in pageStartLine until lineCount) {
            val lineBottom = layout.getLineBottom(line)
            // folga generosa para não cortar a última linha (descenders + padding visual)
            if (lineBottom - pageTopY <= maxHeightPx - 8f) {
                lastFittingLine = line
            } else {
                break
            }
        }
        val startOffset = layout.getLineStart(pageStartLine)
        val endOffset = layout.getLineEnd(lastFittingLine, visibleEnd = true)
        val slice = body.substring(startOffset, endOffset.coerceIn(startOffset, body.length)).trimEnd()
        if (slice.isNotEmpty()) {
            pages.add(slice)
        }
        pageStartLine = lastFittingLine + 1
    }
    return pages.ifEmpty { listOf("") }
}

internal fun paginateTextFallback(body: String, charsPerPage: Int): List<String> {
    if (body.isBlank()) return listOf("")
    val pages = mutableListOf<String>()
    var i = 0
    while (i < body.length) {
        var end = (i + charsPerPage).coerceAtMost(body.length)
        if (end < body.length) {
            val space = body.lastIndexOf(' ', end)
            if (space > i + charsPerPage / 3) end = space
        }
        pages.add(body.substring(i, end).trim())
        i = end
        while (i < body.length && body[i].isWhitespace()) i++
    }
    return pages.ifEmpty { listOf("") }
}
