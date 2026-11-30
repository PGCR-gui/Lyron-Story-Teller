package gui.pgcr.storyteller

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Comentários (Supabase). Veja supabase_update.sql: tabelas story_comments e comment_reactions e a view
 * story_comments_view (nome do autor do comentário, selo de autor da história e contagem de like/dislike).
 *
 * Um comentário pode ser:
 *  - da HISTÓRIA toda          (scope = "story")
 *  - de um CAPÍTULO            (scope = "chapter", chapter_index = posição do capítulo, a partir de 0)
 *  - de um TRECHO do capítulo  (scope = "excerpt", com o texto do trecho e a posição dele no corpo do capítulo)
 * Respostas (parent_id) herdam o escopo do comentário respondido.
 */

@Serializable
internal data class RemoteComment(
    val id: String,
    @SerialName("story_id") val storyId: String,
    @SerialName("chapter_index") val chapterIndex: Int? = null,
    val scope: String = "story",
    @SerialName("excerpt_text") val excerptText: String? = null,
    @SerialName("excerpt_start") val excerptStart: Int? = null,
    @SerialName("excerpt_end") val excerptEnd: Int? = null,
    @SerialName("user_id") val userId: String,
    @SerialName("parent_id") val parentId: String? = null,
    val body: String = "",
    @SerialName("created_at") val createdAt: String? = null,
    val username: String? = null,
    val nickname: String? = null,
    /** Caminho no bucket avatars, se a view story_comments_view expuser avatar_path. */
    @SerialName("avatar_path") val avatarPath: String? = null,
    @SerialName("is_story_author") val isStoryAuthor: Boolean = false,
    val likes: Int = 0,
    val dislikes: Int = 0,
    @SerialName("my_reaction") val myReaction: Int = 0
) {
    val displayName: String get() = nickname?.takeIf { it.isNotBlank() } ?: username?.takeIf { it.isNotBlank() } ?: "Leitor"
}

@Serializable
private data class NewComment(
    @SerialName("story_id") val storyId: String,
    val scope: String,
    @SerialName("chapter_index") val chapterIndex: Int? = null,
    @SerialName("excerpt_text") val excerptText: String? = null,
    @SerialName("excerpt_start") val excerptStart: Int? = null,
    @SerialName("excerpt_end") val excerptEnd: Int? = null,
    @SerialName("parent_id") val parentId: String? = null,
    /** Comentário exato que está sendo respondido (parent_id aponta sempre para o comentário raiz). */
    @SerialName("reply_to_id") val replyToId: String? = null,
    val body: String
)

@Serializable
private data class ReactionRow(
    @SerialName("comment_id") val commentId: String,
    @SerialName("user_id") val userId: String,
    val value: Int
)

/** Para onde vai/de onde vem o comentário que a pessoa está vendo ou escrevendo. */
internal data class CommentTarget(
    val storyId: String,
    val storyTitle: String,
    val chapterIndex: Int? = null,
    val chapterTitle: String? = null,
    val excerptStart: Int? = null,
    val excerptEnd: Int? = null,
    val excerptText: String? = null,
    /** Comentário a destacar (vindo do toque numa notificação): a lista rola até ele. */
    val focusCommentId: String? = null
) {
    val scope: String get() = when {
        excerptText != null -> "excerpt"
        chapterIndex != null -> "chapter"
        else -> "story"
    }
}

/** Trecho que já tem comentários (para o símbolo ao lado direito da linha no leitor). */
internal data class ExcerptMark(val start: Int, val end: Int, val text: String, val count: Int)

private const val COMMENT_VIEW = "story_comments_view"
private const val MAX_COMMENT_LENGTH = 2000

internal suspend fun fetchStoryComments(storyId: String): List<RemoteComment> =
    supabase.from(COMMENT_VIEW)
        .select {
            filter { eq("story_id", storyId) }
            order("created_at", Order.ASCENDING)
            limit(1000)
        }
        .decodeList<RemoteComment>()

/** Um comentário pela id (usado ao abrir uma notificação). */
internal suspend fun fetchCommentById(commentId: String): RemoteComment? =
    supabase.from(COMMENT_VIEW)
        .select { filter { eq("id", commentId) } }
        .decodeSingleOrNull<RemoteComment>()

/** Trechos comentados de um capítulo (um item por trecho, com o total de comentários + respostas). */
internal suspend fun fetchExcerptMarks(storyId: String, chapterIndex: Int): List<ExcerptMark> {
    val rows = supabase.from(COMMENT_VIEW)
        .select {
            filter {
                eq("story_id", storyId)
                eq("chapter_index", chapterIndex)
                eq("scope", "excerpt")
            }
            limit(1000)
        }
        .decodeList<RemoteComment>()
    return rows
        .filter { it.excerptStart != null && it.excerptEnd != null && !it.excerptText.isNullOrBlank() }
        .groupBy { it.excerptStart!! to it.excerptEnd!! }
        .map { (range, list) -> ExcerptMark(range.first, range.second, list.first().excerptText.orEmpty(), list.size) }
        .sortedBy { it.start }
}

private suspend fun postComment(target: CommentTarget, parent: RemoteComment?, body: String) {
    val payload = if (parent != null) {
        // A resposta herda o local do comentário respondido (o banco também garante isso).
        NewComment(
            storyId = parent.storyId, scope = parent.scope, chapterIndex = parent.chapterIndex,
            excerptText = parent.excerptText, excerptStart = parent.excerptStart, excerptEnd = parent.excerptEnd,
            parentId = parent.parentId ?: parent.id, replyToId = parent.id, body = body
        )
    } else {
        NewComment(
            storyId = target.storyId, scope = target.scope, chapterIndex = target.chapterIndex,
            excerptText = target.excerptText, excerptStart = target.excerptStart, excerptEnd = target.excerptEnd,
            body = body
        )
    }
    supabase.from("story_comments").insert(payload)
}

private suspend fun deleteComment(id: String) {
    supabase.from("story_comments").delete { filter { eq("id", id) } }
}

/** Like (1) / dislike (-1). Tocar de novo na mesma reação remove. */
private suspend fun reactToComment(comment: RemoteComment, value: Int) {
    val uid = currentUserId() ?: error("Entre na conta para reagir.")
    if (comment.myReaction == value) {
        supabase.from("comment_reactions").delete {
            filter {
                eq("comment_id", comment.id)
                eq("user_id", uid)
            }
        }
    } else {
        supabase.from("comment_reactions").upsert(ReactionRow(comment.id, uid, value))
    }
}

private fun friendlyCommentError(e: Throwable): String {
    val low = e.message.orEmpty().lowercase()
    return when {
        "story_comments" in low && ("does not exist" in low || "could not find" in low || "schema cache" in low) ->
            "Os comentários ainda não foram ativados no servidor (rode o supabase_update.sql)."
        "row-level security" in low || "permission denied" in low -> "Você não tem permissão para fazer isso."
        e is java.io.IOException || "unable to resolve" in low || "timeout" in low -> "Sem conexão. Tente de novo."
        else -> e.message?.lineSequence()?.firstOrNull()?.take(140) ?: "Não foi possível concluir."
    }
}

private fun formatCommentDate(iso: String?): String {
    if (iso.isNullOrBlank()) return ""
    return runCatching {
        val millis = java.time.Instant.parse(iso).toEpochMilli()
        val diff = System.currentTimeMillis() - millis
        val minutes = diff / 60_000
        when {
            minutes < 1 -> "agora"
            minutes < 60 -> "há $minutes min"
            minutes < 60 * 24 -> "há ${minutes / 60} h"
            minutes < 60 * 24 * 7 -> "há ${minutes / (60 * 24)} d"
            else -> java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale("pt", "BR")).format(java.util.Date(millis))
        }
    }.getOrDefault("")
}

// ---------------------------------------------------------------------------
// Interface
// ---------------------------------------------------------------------------

/** Folha de comentários: abre por cima da tela atual (leitor, detalhes…) sem perder o lugar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CommentsSheet(
    target: CommentTarget,
    storyOwnerId: String?,
    isLoggedIn: Boolean,
    onNeedLogin: () -> Unit,
    onDismiss: () -> Unit,
    onAuthorClick: (userId: String, displayName: String) -> Unit = { _, _ -> }
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Background
    ) {
        CommentsPanel(
            target = target,
            storyOwnerId = storyOwnerId,
            isLoggedIn = isLoggedIn,
            onNeedLogin = onNeedLogin,
            onAuthorClick = onAuthorClick,
            modifier = Modifier.fillMaxWidth().heightIn(min = 320.dp, max = 640.dp)
        )
    }
}

private enum class CommentSort(val label: String) { RECENT("Recentes"), TOP("Mais curtidos") }

@Composable
internal fun CommentsPanel(
    target: CommentTarget,
    storyOwnerId: String?,
    isLoggedIn: Boolean,
    onNeedLogin: () -> Unit,
    onAuthorClick: (userId: String, displayName: String) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var comments by remember(target) { mutableStateOf<List<RemoteComment>>(emptyList()) }
    /** userId -> Uri local da foto (cache). */
    var avatarUris by remember(target) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var loading by remember(target) { mutableStateOf(true) }
    var error by remember(target) { mutableStateOf<String?>(null) }
    var draft by remember(target) { mutableStateOf("") }
    var replyingTo by remember(target) { mutableStateOf<RemoteComment?>(null) }
    var sending by remember(target) { mutableStateOf(false) }
    var sort by remember(target) { mutableStateOf(CommentSort.RECENT) }
    var confirmDelete by remember(target) { mutableStateOf<RemoteComment?>(null) }
    val myId = currentUserId()
    val iAmStoryOwner = myId != null && myId == storyOwnerId

    fun reload() {
        scope.launch {
            try {
                val list = withContext(Dispatchers.IO) { fetchStoryComments(target.storyId) }
                comments = list
                error = null
                // Fotos: usa avatar_path da view se existir; senão busca em profiles (só app).
                val uris = withContext(Dispatchers.IO) {
                    val pathByUser = linkedMapOf<String, String>()
                    list.forEach { c ->
                        val path = c.avatarPath?.takeIf { it.isNotBlank() }
                        if (path != null) pathByUser[c.userId] = path
                    }
                    val missing = list.map { it.userId }.distinct().filter { it !in pathByUser }
                    if (missing.isNotEmpty()) {
                        fetchProfilesByIds(missing).forEach { (id, profile) ->
                            profile.avatarPath?.takeIf { it.isNotBlank() }?.let { pathByUser[id] = it }
                        }
                    }
                    val out = mutableMapOf<String, String>()
                    pathByUser.forEach { (userId, path) ->
                        val cached = cachedAuthorAvatarUri(context, path)
                        if (cached != null) {
                            out[userId] = cached
                        } else {
                            runCatching {
                                val bytes = downloadAvatarBytes(path)
                                out[userId] = storeAuthorAvatarCached(context, path, bytes)
                            }
                        }
                    }
                    out
                }
                avatarUris = uris
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = friendlyCommentError(e)
            } finally {
                loading = false
            }
        }
    }
    LaunchedEffect(target) { reload() }

    // Só o que pertence a este "lugar": a história, o capítulo (e os trechos dele) ou um trecho específico.
    val visible = comments.filter { c ->
        when (target.scope) {
            "excerpt" -> c.scope == "excerpt" && c.chapterIndex == target.chapterIndex &&
                c.excerptStart == target.excerptStart && c.excerptEnd == target.excerptEnd
            "chapter" -> c.chapterIndex == target.chapterIndex
            else -> c.scope == "story"
        }
    }
    val roots = visible.filter { it.parentId == null }.let { list ->
        when (sort) {
            CommentSort.RECENT -> list.sortedByDescending { it.createdAt.orEmpty() }
            CommentSort.TOP -> list.sortedWith(compareByDescending<RemoteComment> { it.likes - it.dislikes }.thenByDescending { it.createdAt.orEmpty() })
        }
    }
    val repliesByParent = visible.filter { it.parentId != null }.groupBy { it.parentId }
    val listState = rememberLazyListState()
    var focusDone by remember(target) { mutableStateOf(false) }
    LaunchedEffect(roots, target) {
        val focusId = target.focusCommentId ?: return@LaunchedEffect
        if (focusDone || roots.isEmpty()) return@LaunchedEffect
        // Se o comentário é uma resposta, rola até o comentário raiz da conversa.
        val rootId = comments.firstOrNull { it.id == focusId }?.let { it.parentId ?: it.id } ?: return@LaunchedEffect
        val index = roots.indexOfFirst { it.id == rootId }
        if (index >= 0) {
            listState.scrollToItem(index)
            focusDone = true
        }
    }

    Column(modifier = modifier.imePadding().navigationBarsPadding()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
            Text(
                when (target.scope) {
                    "excerpt" -> "Comentários do trecho"
                    "chapter" -> "Comentários do capítulo"
                    else -> "Comentários da história"
                },
                color = PrimaryText, fontSize = 18.sp, fontWeight = FontWeight.Bold
            )
            Text(
                buildString {
                    append(target.storyTitle)
                    if (target.chapterTitle != null && target.scope != "story") append(" · ${target.chapterTitle}")
                },
                color = SecondaryText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (target.excerptText != null) {
                Spacer(Modifier.height(8.dp))
                ExcerptQuote(target.excerptText)
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
        ) {
            CommentSort.values().forEach { option ->
                FilterChip(selected = sort == option, onClick = { sort = option }, label = { Text(option.label, fontSize = 12.sp) })
            }
        }
        HorizontalDivider(color = SecondaryText.copy(alpha = 0.2f))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp), color = Accent, strokeWidth = 2.dp)
                error != null && comments.isEmpty() -> Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(error.orEmpty(), color = DangerColor, fontSize = 13.sp)
                    OutlinedButton(onClick = { loading = true; reload() }) { Text("Tentar de novo", color = Accent) }
                }
                roots.isEmpty() -> Text(
                    "Ainda não há comentários aqui. Seja a primeira pessoa a comentar!",
                    color = SecondaryText, fontSize = 13.sp,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp)
                )
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(roots, key = { it.id }) { root ->
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CommentCard(
                                comment = root,
                                avatarUri = avatarUris[root.userId],
                                canDelete = root.userId == myId || iAmStoryOwner,
                                showExcerpt = root.scope == "excerpt" && target.scope != "excerpt",
                                onReact = { v -> handleReaction(scope, isLoggedIn, onNeedLogin, root, v) { reload() } },
                                onReply = { if (isLoggedIn) replyingTo = root else onNeedLogin() },
                                onDelete = { confirmDelete = root },
                                onAuthorClick = { onAuthorClick(root.userId, root.displayName) }
                            )
                            repliesByParent[root.id].orEmpty().sortedBy { it.createdAt.orEmpty() }.forEach { reply ->
                                CommentCard(
                                    comment = reply,
                                    avatarUri = avatarUris[reply.userId],
                                    canDelete = reply.userId == myId || iAmStoryOwner,
                                    showExcerpt = false,
                                    modifier = Modifier.padding(start = 28.dp),
                                    onReact = { v -> handleReaction(scope, isLoggedIn, onNeedLogin, reply, v) { reload() } },
                                    onReply = { if (isLoggedIn) replyingTo = reply else onNeedLogin() },
                                    onDelete = { confirmDelete = reply },
                                    onAuthorClick = { onAuthorClick(reply.userId, reply.displayName) }
                                )
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = SecondaryText.copy(alpha = 0.2f))
        if (!isLoggedIn) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)
            ) {
                Text("Entre na sua conta para comentar e reagir.", color = SecondaryText, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Button(
                    onClick = onNeedLogin,
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent)
                ) { Text("Entrar") }
            }
        } else {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                replyingTo?.let { r ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Respondendo a ${r.displayName}",
                            color = Accent, fontSize = 12.sp, modifier = Modifier.weight(1f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        TextButton(onClick = { replyingTo = null }) { Text("Cancelar", color = SecondaryText, fontSize = 12.sp) }
                    }
                }
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { if (it.length <= MAX_COMMENT_LENGTH) draft = it },
                        modifier = Modifier.weight(1f),
                        maxLines = 4,
                        placeholder = { Text(if (replyingTo != null) "Escreva sua resposta…" else "Escreva um comentário…") }
                    )
                    Button(
                        enabled = draft.isNotBlank() && !sending,
                        onClick = {
                            val text = draft.trim()
                            sending = true
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { postComment(target, replyingTo, text) }
                                    draft = ""
                                    replyingTo = null
                                    error = null
                                    reload()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    error = friendlyCommentError(e)
                                } finally {
                                    sending = false
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent)
                    ) { Text(if (sending) "…" else "Enviar") }
                }
                if (error != null && comments.isNotEmpty()) Text(error.orEmpty(), color = DangerColor, fontSize = 12.sp)
            }
        }
    }

    confirmDelete?.let { c ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Excluir comentário?") },
            text = { Text("As respostas a este comentário também serão apagadas.") },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancelar") } },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { deleteComment(c.id) }
                            reload()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = friendlyCommentError(e)
                        }
                    }
                }) { Text("Excluir", color = DangerColor) }
            },
            containerColor = CardColor, titleContentColor = PrimaryText, textContentColor = SecondaryText
        )
    }
}

private fun handleReaction(
    scope: kotlinx.coroutines.CoroutineScope,
    isLoggedIn: Boolean,
    onNeedLogin: () -> Unit,
    comment: RemoteComment,
    value: Int,
    reload: () -> Unit
) {
    if (!isLoggedIn) { onNeedLogin(); return }
    scope.launch {
        runCatching { withContext(Dispatchers.IO) { reactToComment(comment, value) } }
        reload()
    }
}

@Composable
private fun ExcerptQuote(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(SurfaceAlt)
            .padding(10.dp)
    ) {
        Box(Modifier.width(3.dp).height(36.dp).clip(CircleShape).background(Accent))
        Spacer(Modifier.width(10.dp))
        Text(
            "“${text.trim()}”",
            color = PrimaryText, fontSize = 13.sp, fontStyle = FontStyle.Italic,
            maxLines = 4, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CommentCard(
    comment: RemoteComment,
    avatarUri: String?,
    canDelete: Boolean,
    showExcerpt: Boolean,
    onReact: (Int) -> Unit,
    onReply: () -> Unit,
    onDelete: () -> Unit,
    onAuthorClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    androidx.compose.material3.Card(
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = CardColor),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Accent.copy(alpha = 0.25f))
                        .clickable(onClick = onAuthorClick),
                    contentAlignment = Alignment.Center
                ) {
                    if (!avatarUri.isNullOrBlank()) {
                        StoredImage(avatarUri, Modifier.fillMaxSize(), ContentScale.Crop, maxDimension = 128)
                    } else {
                        Text(
                            comment.displayName.take(1).uppercase(),
                            color = Accent,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            comment.displayName,
                            color = PrimaryText,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .clickable(onClick = onAuthorClick)
                        )
                        if (comment.isStoryAuthor) AuthorBadge()
                    }
                    val sub = listOfNotNull(comment.username?.takeIf { it.isNotBlank() }?.let { "@$it" }, formatCommentDate(comment.createdAt).ifBlank { null })
                    if (sub.isNotEmpty()) {
                        Text(
                            sub.joinToString(" · "),
                            color = SecondaryText,
                            fontSize = 11.sp,
                            modifier = Modifier.clickable(onClick = onAuthorClick)
                        )
                    }
                }
            }
            if (showExcerpt && !comment.excerptText.isNullOrBlank()) ExcerptQuote(comment.excerptText)
            Text(comment.body, color = PrimaryText, fontSize = 14.sp, lineHeight = 20.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ReactionButton(
                    isLike = true,
                    count = comment.likes,
                    myReaction = comment.myReaction,
                    onClick = { onReact(1) }
                )
                ReactionButton(
                    isLike = false,
                    count = comment.dislikes,
                    myReaction = comment.myReaction,
                    onClick = { onReact(-1) }
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onReply) { Text("Responder", color = Accent, fontSize = 12.sp) }
                if (canDelete) TextButton(onClick = onDelete) { Text("Excluir", color = DangerColor, fontSize = 12.sp) }
            }
        }
    }
}

/** Selo que destaca o(a) autor(a) da história dos demais comentaristas. */
@Composable
internal fun AuthorBadge() {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Accent)
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text("✍ AUTOR", color = OnAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun ReactionButton(
    isLike: Boolean,
    count: Int,
    myReaction: Int,
    onClick: () -> Unit
) {
    val expected = if (isLike) 1 else -1
    val selected = myReaction == expected
    val iconPath = AssetIcons.commentReaction(isLike, myReaction, count)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Accent.copy(alpha = 0.22f) else SurfaceAlt.copy(alpha = 0.5f))
            .then(if (selected) Modifier.androidxBorder(Accent) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        AssetIcon(
            path = iconPath,
            modifier = Modifier.size(18.dp),
            contentDescription = if (isLike) "Curtir" else "Não curtir"
        )
        Text(
            count.toString(),
            color = if (selected) Accent else SecondaryText,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

private fun Modifier.androidxBorder(color: androidx.compose.ui.graphics.Color): Modifier =
    this.then(Modifier.border(BorderStroke(1.dp, color), RoundedCornerShape(50)))
