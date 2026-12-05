package gui.pgcr.storyteller

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.input.VisualTransformation

/**
 * Modo "Estante": histórias em estantes de madeira (3 por linha), em Explorar (modo grade) e na Biblioteca.
 * Ligado em Configurações > Aparência. As texturas são res/drawable-nodpi/shelf_back.jpg (fundo, veios na
 * vertical) e shelf_board.jpg (tábua, veios na horizontal).
 */
internal val shelfViewState = mutableStateOf(false)

/** Explorar só usa o visual de estante no modo grade e com histórias; a tela avisa aqui (para a barra de cima/baixo). */
internal val exploreShelfLayoutState = mutableStateOf(false)

/** Altura da barra do topo + barra de status: o painel de madeira se estende por trás dela. */
internal val shelfTopInsetState = mutableStateOf(0.dp)

/** Fontes do modo estante (res/font). */
internal val StenaFamily by lazy { FontFamily(Font(R.font.stena)) }
internal val CorralFamily by lazy { FontFamily(Font(R.font.qtokcorral_ext)) }
internal val TuscanFamily by lazy { FontFamily(Font(R.font.open_antique_tuscan_regular)) }

/** Dentro de um [WoodInfoPanel]: o Text do app usa a Stena e cores claras que combinam com a madeira escura. */
internal val LocalWoodPanel = compositionLocalOf { false }
internal val WoodCream = Color(0xFFF5E6C8)
internal val WoodTan = Color(0xFFD8C39B)
/** Marrom-nogueira dos títulos sobre a tábua clara. */
internal val BoardInk = Color(0xFF4B2A0F)
/** Dourado-creme do texto sobre a placa. */
internal val PlaqueInk = Color(0xFFFFE6B0)

internal fun woodTone(c: Color): Color = when (c) {
    PrimaryText -> WoodCream
    SecondaryText -> WoodTan
    Accent -> lerp(Accent, WoodCream, 0.55f)
    else -> c
}

internal class ShelfEntry(
    val key: String,
    val title: String,
    val badge: String? = null,
    val favorite: Boolean = false,
    val onClick: () -> Unit,
    val cover: @Composable (Modifier) -> Unit,
    /** Imagem da capa, usada para tirar a cor da lombada do mockup 3D (null = capa padrão). */
    val source: CoverSource? = null
)

private const val SHELF_PER_ROW = 3
/** Igual ao contentPadding horizontal da LazyColumn onde a estante é usada (a estante vaza até a borda). */
private val SHELF_BLEED = 20.dp
/** Igual ao spacedBy da LazyColumn: a estante "come" esse espaço para as linhas ficarem coladas. */
private val SHELF_GAP = 14.dp
private val SHELF_SIDE_PAD = 34.dp   // > SHELF_BLEED, para as capas ficarem dentro da área que recebe toques
private val SHELF_COVER_GAP = 16.dp
/** Altura fixa da área de títulos: todas as tábuas ficam do mesmo tamanho (até 2 linhas por título). */
private val TITLE_AREA = 34.dp

/** Adiciona as linhas da estante a uma LazyColumn (contentPadding horizontal 20.dp, spacedBy 14.dp). */
internal fun LazyListScope.shelfRows(entries: List<ShelfEntry>, keyPrefix: String) {
    if (entries.isEmpty()) return
    val rows = entries.chunked(SHELF_PER_ROW)
    itemsIndexed(rows, key = { _, row -> "$keyPrefix:${row.first().key}" }) { index, row ->
        ShelfRow(row, index, Modifier.shelfFullBleed())
    }
}

/** Ocupa a largura toda da tela (ignora o contentPadding) e absorve o espaçamento entre itens. */
private fun Modifier.shelfFullBleed(trailing: Dp = SHELF_GAP): Modifier = layout { measurable, constraints ->
    val extra = SHELF_BLEED.roundToPx()
    val gap = trailing.roundToPx()
    val width = constraints.maxWidth + extra * 2
    val placeable = measurable.measure(Constraints.fixedWidth(width))
    layout(constraints.maxWidth, (placeable.height - gap).coerceAtLeast(0)) {
        placeable.place(-extra, 0)
    }
}

/**
 * Completa a tela com prateleiras vazias até o fim da lista (como uma estante de verdade).
 * [usedRows] = linhas já desenhadas, para decidir quantas vazias faltam; [trailing] = espaço que vem depois
 * deste item na lista (espaçamento + margem inferior), que a madeira também cobre.
 */
internal fun LazyListScope.shelfFiller(usedRows: Int, trailing: Dp) {
    val count = (4 - usedRows).coerceIn(1, 3)
    item(key = "shelf-filler") {
        Column(Modifier.shelfFullBleed(trailing)) {
            repeat(count) { i -> ShelfRow(emptyList(), usedRows + i) }
        }
    }
}

/** Parede de madeira com uma placa (foto "placa") e o título da seção, entre grupos de prateleiras. */
internal fun LazyListScope.shelfHeader(key: String, title: String) {
    item(key = key) {
        Box(Modifier.shelfFullBleed().fillMaxWidth().height(PLAQUE_HEIGHT + 28.dp + SHELF_GAP)) {
            Image(
                painter = painterResource(R.drawable.shelf_back),
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
                alignment = BiasAlignment(0f, -0.4f)
            )
            Box(
                Modifier.fillMaxWidth().height(16.dp).align(Alignment.TopStart)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.32f), Color.Transparent)))
            )
            Box(
                Modifier.align(Alignment.TopCenter).padding(top = 14.dp)
                    .height(PLAQUE_HEIGHT).aspectRatio(PLAQUE_RATIO)
                    .shadow(8.dp, RoundedCornerShape(3.dp))
            ) {
                Image(
                    painter = painterResource(R.drawable.placa),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                androidx.compose.material3.Text(
                    title,
                    color = PlaqueInk,
                    fontFamily = TuscanFamily,
                    fontSize = 24.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.85f), Offset(0f, 2f), 4f)),
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 18.dp)
                )
            }
        }
    }
}

private val PLAQUE_HEIGHT = 58.dp
private const val PLAQUE_RATIO = 6.17f   // proporção do recorte da foto placa.jpg

/**
 * Painel de cabeçalho com a textura bg_info (Explorar, Biblioteca e Pesquisar). Vai de ponta a ponta e
 * encosta na primeira prateleira. Os textos dentro dele usam a fonte Stena e cores claras (veja [woodTone]).
 */
@Composable
internal fun WoodInfoPanel(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.shelfFullBleed().fillMaxWidth()) {
        Image(
            painter = painterResource(R.drawable.bg_info),
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop
        )
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.22f)))
        CompositionLocalProvider(LocalWoodPanel provides true) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(
                    start = SHELF_BLEED * 2, end = SHELF_BLEED * 2, top = 18.dp + shelfTopInsetState.value, bottom = 18.dp + SHELF_GAP
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content
            )
        }
    }
}

@Composable
private fun ShelfRow(entries: List<ShelfEntry>, rowIndex: Int, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth()) {
        // Cada linha mostra um pedaço diferente da textura, para não parecer repetida.
        Image(
            painter = painterResource(R.drawable.shelf_back),
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
            alignment = BiasAlignment(0f, ((rowIndex * 0.55f) % 2f) - 1f)
        )
        // Sombra que a tábua de cima joga no fundo.
        Box(
            Modifier.fillMaxWidth().height(16.dp).align(Alignment.TopStart)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.32f), Color.Transparent)))
        )
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = SHELF_SIDE_PAD, end = SHELF_SIDE_PAD, top = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(SHELF_COVER_GAP),
                verticalAlignment = Alignment.Bottom
            ) {
                repeat(SHELF_PER_ROW) { i ->
                    val entry = entries.getOrNull(i)
                    if (entry == null) Spacer(Modifier.weight(1f).aspectRatio(0.72f)) else ShelfCover(entry, Modifier.weight(1f))
                }
            }
            // Tábua com os títulos. A faixa de baixo (22 dp) fica de fora de toques (parte vira "espaço" do LazyColumn).
            Box(Modifier.fillMaxWidth()) {
                Image(
                    painter = painterResource(R.drawable.shelf_board),
                    contentDescription = null,
                    modifier = Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop,
                    alignment = BiasAlignment(0f, ((rowIndex * 0.8f) % 2f) - 1f)
                )
                Box(
                    Modifier.fillMaxWidth().height(6.dp).align(Alignment.TopStart)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.30f), Color.Transparent)))
                )
                Box(Modifier.fillMaxWidth().height(1.5.dp).align(Alignment.TopStart).background(Color.White.copy(alpha = 0.45f)))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = SHELF_SIDE_PAD, end = SHELF_SIDE_PAD, top = 10.dp, bottom = 22.dp),
                    horizontalArrangement = Arrangement.spacedBy(SHELF_COVER_GAP)
                ) {
                    repeat(SHELF_PER_ROW) { i ->
                        val entry = entries.getOrNull(i)
                        if (entry == null) {
                            Spacer(Modifier.weight(1f).height(TITLE_AREA))
                        } else {
                            Box(
                                Modifier.weight(1f).height(TITLE_AREA).clickable(onClick = entry.onClick),
                                contentAlignment = Alignment.Center
                            ) {
                                // Text original (sem o contorno do app): aqui o efeito é de entalhe na madeira.
                                androidx.compose.material3.Text(
                                    entry.title,
                                    color = BoardInk,
                                    fontFamily = CorralFamily,
                                    fontSize = 14.sp,
                                    lineHeight = 16.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                    style = TextStyle(shadow = Shadow(Color.White.copy(alpha = 0.55f), Offset(0f, 1.5f), 1.5f)),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShelfCover(entry: ShelfEntry, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(2.dp)
    val spine = rememberDominantColor(entry.source)
    Box(
        modifier = modifier
            .aspectRatio(0.72f)
            .shadow(8.dp, shape)
            .clickable(onClick = entry.onClick)
    ) {
        // Mockup 3D: lombada na cor dominante da capa + folhas amontoadas no topo.
        Book3DCover(spineColor = spine, seed = entry.key.hashCode(), modifier = Modifier.fillMaxSize()) {
            entry.cover(Modifier.fillMaxSize())
            entry.badge?.let { text ->
                Surface(color = Accent, shape = RoundedCornerShape(50), modifier = Modifier.align(Alignment.TopStart).padding(4.dp)) {
                    Text(text, color = OnAccent, fontSize = 8.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
            if (entry.favorite) {
                AssetIcon(AssetIcons.FAVORITE, Modifier.align(Alignment.BottomStart).padding(3.dp).size(22.dp), contentDescription = "Favorita")
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Conversores
// ---------------------------------------------------------------------------

internal fun Story.toShelfEntry(onClick: () -> Unit): ShelfEntry {
    val story = this
    return ShelfEntry(
        key = story.id,
        title = story.title,
        onClick = onClick,
        source = story.coverImageUri?.let { CoverSource.Local(it) },
        cover = { m ->
            Box(m.background(SurfaceAlt), contentAlignment = Alignment.Center) {
                val uri = story.coverImageUri
                if (uri != null) StoredImage(uri, Modifier.fillMaxSize(), maxDimension = 384)
                else AssetIcon(AssetIcons.DEFAULT_COVER, Modifier.fillMaxSize(0.7f))
                Image(
                    painter = painterResource(id = classifDrawableRes(story.rating)),
                    contentDescription = story.rating,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(2.dp).height(16.dp).wrapContentWidth()
                )
            }
        }
    )
}

internal fun RemoteStory.toShelfEntry(badge: String?, isFavorite: Boolean, onClick: () -> Unit): ShelfEntry {
    val remote = this
    return ShelfEntry(
        key = remote.id ?: remote.title,
        title = remote.title,
        badge = badge,
        favorite = isFavorite,
        onClick = onClick,
        source = remote.coverPath?.takeIf { it.isNotBlank() }?.let { CoverSource.Remote(it, remote.updatedAt) },
        cover = { m ->
            Box(m.background(SurfaceAlt)) {
                RemoteCoverImage(remote.coverPath, Modifier.fillMaxSize(), version = remote.updatedAt, maxDimension = 384)
                Image(
                    painter = painterResource(id = classifDrawableRes(remote.rating)),
                    contentDescription = remote.rating,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(2.dp).height(16.dp).wrapContentWidth()
                )
            }
        }
    )
}


// ---------------------------------------------------------------------------
// Filtros e campo de busca para o painel de madeira
// ---------------------------------------------------------------------------

private val WoodChipBg = Color(0xF0291A0F)
internal val SearchInk = Color(0xFF3A2010)

/** Cor de fundo de um chip feito com Surface: dentro do painel de madeira os inativos ficam marrom-escuros e sólidos. */
@Composable
internal fun woodChipColor(selected: Boolean): Color =
    if (selected) Accent else if (LocalWoodPanel.current) WoodChipBg else CardColor

/** FilterChip que, dentro do painel de madeira, usa fundo escuro sólido e texto creme (bem legível). */
@Composable
internal fun WoodAwareFilterChip(selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit) {
    if (LocalWoodPanel.current) {
        androidx.compose.material3.FilterChip(
            selected = selected,
            onClick = onClick,
            label = label,
            colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                containerColor = WoodChipBg,
                labelColor = WoodCream,
                selectedContainerColor = Accent,
                selectedLabelColor = OnAccent
            )
        )
    } else {
        androidx.compose.material3.FilterChip(selected = selected, onClick = onClick, label = label)
    }
}

/** Campo de busca sobre a foto da placa de madeira clara (res/drawable-nodpi/search_plaque.jpg). */
@Composable
internal fun SearchPlaqueField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .fillMaxWidth()
            .height(58.dp)
            .shadow(6.dp, shape)
            .clip(shape)
            .border(1.dp, Color(0xFF6B4423), shape)
    ) {
        Image(
            painter = painterResource(R.drawable.search_plaque),
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop
        )
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.16f), Color.Transparent, Color.Black.copy(alpha = 0.12f)))
            )
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            textStyle = TextStyle(color = SearchInk, fontSize = 17.sp, fontFamily = StenaFamily),
            cursorBrush = SolidColor(SearchInk),
            modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
            decorationBox = { inner ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        androidx.compose.material3.Text(
                            placeholder,
                            color = SearchInk.copy(alpha = 0.6f),
                            fontFamily = StenaFamily,
                            fontSize = 17.sp
                        )
                    }
                    inner()
                }
            }
        )
    }
}


/**
 * Barra de navegação do modo estante: só ícones, numa cápsula semitransparente que flutua sobre o conteúdo.
 * Some ao rolar o conteúdo para cima e volta ao rolar para baixo ([visible]).
 */
@Composable
internal fun FloatingShelfNav(
    visible: Boolean,
    selectedTab: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val iconNames = listOf("explorar", "pesquisar", "biblioteca", "perfil")
    val labels = listOf("Explorar", "Pesquisar", "Biblioteca", "Perfil")
    // Ícones não selecionados em creme/branco para contrastar com a madeira e a bolha.
    val unselectedTint = ColorFilter.tint(Color(0xFFF5E6C8))
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        enter = androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn(),
        exit = androidx.compose.animation.slideOutVertically { it } + androidx.compose.animation.fadeOut(),
        modifier = modifier
    ) {
        Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp), contentAlignment = Alignment.BottomCenter) {
            val shape = RoundedCornerShape(30.dp)
            Row(
                modifier = Modifier
                    .shadow(14.dp, shape)
                    .clip(shape)
                    // Bolha mais clara e legível sobre a madeira (antes 0xB3140C06, quase preta).
                    .background(Color(0xCC3A2A1C))
                    .border(1.5.dp, Color.White.copy(alpha = 0.28f), shape)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                labels.forEachIndexed { index, label ->
                    val selected = selectedTab == index
                    Box(
                        modifier = Modifier
                            .size(width = 58.dp, height = 46.dp)
                            .clip(RoundedCornerShape(23.dp))
                            .background(if (selected) Accent.copy(alpha = 0.42f) else Color.Transparent)
                            .clickable { onSelect(index) },
                        contentAlignment = Alignment.Center
                    ) {
                        AssetIcon(
                            AssetIcons.nav(iconNames[index], selected),
                            Modifier.size(28.dp),
                            contentDescription = label,
                            colorFilter = if (selected) null else unselectedTint
                        )
                    }
                }
            }
        }
    }
}


// ---------------------------------------------------------------------------
// Componentes de madeira para telas de conteúdo (Perfil, Oficina, minigame)
// ---------------------------------------------------------------------------

private val PlaqueEdge = Color(0xFF24130A)
private val BoardEdge = Color(0xFF6B4423)
private val BoardDanger = Color(0xFF8C1D18)

/**
 * Placa escura (placa.jpg) para informações: cartões de nome, números, avisos. Os textos de dentro usam a
 * Stena e tons claros (via [LocalWoodPanel]), igual ao [WoodInfoPanel].
 */
@Composable
internal fun WoodPlaqueCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier
            .shadow(8.dp, shape)
            .clip(shape)
            .border(1.dp, PlaqueEdge, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Image(
            painter = painterResource(R.drawable.placa),
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop
        )
        // Brilho em cima e sombra embaixo: dá volume à placa e garante contraste para o texto claro.
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.10f), Color.Black.copy(alpha = 0.18f), Color.Black.copy(alpha = 0.34f))
                )
            )
        )
        CompositionLocalProvider(LocalWoodPanel provides true) {
            Column(Modifier.fillMaxWidth().padding(contentPadding), content = content)
        }
    }
}

/**
 * Botão de madeira clara (shelf_board.jpg) com texto escuro "entalhado", no mesmo estilo dos títulos das
 * tábuas da estante. [icon] é um emoji opcional antes do texto.
 */
@Composable
internal fun WoodBoardButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: String? = null,
    danger: Boolean = false,
    subtitle: String? = null,
    compact: Boolean = false
) {
    val shape = RoundedCornerShape(10.dp)
    val ink = if (danger) BoardDanger else BoardInk
    Box(
        modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = if (enabled) 1f else 0.5f }
            .shadow(6.dp, shape)
            .clip(shape)
            .border(1.dp, BoardEdge, shape)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Image(
            painter = painterResource(R.drawable.shelf_board),
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
            alignment = BiasAlignment(0f, ((text.length * 0.37f) % 2f) - 1f)
        )
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.Transparent, Color.Black.copy(alpha = 0.14f)))
            )
        )
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (compact) 8.dp else 13.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                if (icon != null) {
                    androidx.compose.material3.Text(icon, fontSize = 18.sp)
                    Spacer(Modifier.width(10.dp))
                }
                androidx.compose.material3.Text(
                    text,
                    color = ink,
                    fontFamily = CorralFamily,
                    fontSize = 17.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    style = TextStyle(shadow = Shadow(Color.White.copy(alpha = 0.55f), Offset(0f, 1.5f), 1.5f))
                )
            }
            if (subtitle != null) {
                androidx.compose.material3.Text(
                    subtitle,
                    color = ink.copy(alpha = 0.78f),
                    fontFamily = StenaFamily,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

/**
 * Título de seção em placa escura (placa.jpg), sem faixa de parede por trás: serve para telas que mostram a
 * parede de madeira contínua (Oficina), onde o [shelfHeader] deixaria uma emenda visível.
 */
@Composable
internal fun WoodPlaqueTitle(title: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier
            .fillMaxWidth()
            .height(PLAQUE_HEIGHT)
            .shadow(8.dp, shape)
            .clip(shape)
            .border(1.dp, PlaqueEdge, shape),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(R.drawable.placa),
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop
        )
        androidx.compose.material3.Text(
            title,
            color = PlaqueInk,
            fontFamily = TuscanFamily,
            fontSize = 24.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.85f), Offset(0f, 2f), 4f)),
            modifier = Modifier.padding(horizontal = 18.dp)
        )
    }
}

/**
 * Cartão de pergaminho/madeira clara (search_plaque.jpg) para opções clicáveis. O texto de dentro deve usar
 * [SearchInk] (tinta escura): use androidx.compose.material3.Text, não o Text do app.
 */
@Composable
internal fun WoodParchmentCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier
            .shadow(6.dp, shape)
            .clip(shape)
            .border(1.dp, BoardEdge, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    ) {
        Image(
            painter = painterResource(R.drawable.search_plaque),
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop
        )
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.20f), Color.Transparent, Color.Black.copy(alpha = 0.10f)))
            )
        )
        Column(Modifier.fillMaxWidth().padding(contentPadding), content = content)
    }
}
