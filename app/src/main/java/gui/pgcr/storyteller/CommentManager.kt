package gui.pgcr.storyteller

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Gerenciador de comentários (só no app, sem mudar o servidor): lê a view story_comments_view e apaga em
 * story_comments, as mesmas tabelas que a folha de comentários já usa.
 *  - "Nas minhas histórias": comentários que OUTRAS pessoas fizeram nas histórias que você publicou.
 *  - "Meus comentários": os que VOCÊ postou em qualquer história.
 */
private const val MANAGER_VIEW = "story_comments_view"

private data class ManagedComment(val comment: RemoteComment, val storyTitle: String, val storyOwnerId: String?)

private suspend fun fetchCommentsOnStories(storyIds: List<String>, myId: String): List<RemoteComment> {
    if (storyIds.isEmpty()) return emptyList()
    return storyIds.chunked(40).flatMap { chunk ->
        supabase.from(MANAGER_VIEW)
            .select {
                filter {
                    isIn("story_id", chunk)
                    neq("user_id", myId)
                }
                order("created_at", Order.DESCENDING)
                limit(300)
            }
            .decodeList<RemoteComment>()
    }.sortedByDescending { it.createdAt.orEmpty() }
}

private suspend fun fetchMyComments(myId: String): List<RemoteComment> =
    supabase.from(MANAGER_VIEW)
        .select {
            filter { eq("user_id", myId) }
            order("created_at", Order.DESCENDING)
            limit(300)
        }
        .decodeList<RemoteComment>()

private suspend fun deleteManagedComment(id: String) {
    supabase.from("story_comments").delete { filter { eq("id", id) } }
}

private fun locationLabel(c: RemoteComment): String {
    val place = when {
        c.scope == "excerpt" -> "Trecho do capítulo ${(c.chapterIndex ?: 0) + 1}"
        c.scope == "chapter" -> "Capítulo ${(c.chapterIndex ?: 0) + 1}"
        else -> "História"
    }
    return if (c.parentId != null) "$place · resposta" else place
}

@Composable
internal fun CommentManagerScreen(
    isLoggedIn: Boolean,
    onOpenComment: (comment: RemoteComment, storyTitle: String, storyOwnerId: String?) -> Unit,
    onToast: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var incoming by remember { mutableStateOf<List<ManagedComment>>(emptyList()) }
    var mine by remember { mutableStateOf<List<ManagedComment>>(emptyList()) }
    var refreshTick by remember { mutableStateOf(0) }
    var pendingDelete by remember { mutableStateOf<ManagedComment?>(null) }
    var deleting by remember { mutableStateOf(false) }

    LaunchedEffect(refreshTick, isLoggedIn) {
        val myId = currentUserId()
        if (!isLoggedIn || myId == null) {
            incoming = emptyList(); mine = emptyList(); loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        try {
            withContext(Dispatchers.IO) {
                val myStories = fetchStoriesByOwner(myId, 100)
                val titles = myStories.mapNotNull { s -> s.id?.let { it to s.title } }.toMap()
                incoming = fetchCommentsOnStories(titles.keys.toList(), myId)
                    .map { ManagedComment(it, titles[it.storyId] ?: "História", myId) }
                val mineRaw = fetchMyComments(myId)
                val extra = mineRaw.map { it.storyId }.distinct().filter { it !in titles }.take(40)
                    .associateWith { id -> runCatching { fetchRemoteStoryById(id) }.getOrNull() }
                mine = mineRaw.map { c ->
                    val remote = extra[c.storyId]
                    ManagedComment(
                        c,
                        titles[c.storyId] ?: remote?.title ?: "História indisponível",
                        if (c.storyId in titles) myId else remote?.ownerId
                    )
                }
            }
        } catch (e: Exception) {
            error = e.message?.lineSequence()?.firstOrNull()?.take(140) ?: "Não foi possível carregar os comentários."
        } finally {
            loading = false
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!deleting) pendingDelete = null },
            title = { Text("Excluir comentário?") },
            text = { Text("As respostas a este comentário também podem ser removidas. Isso não pode ser desfeito.") },
            confirmButton = {
                TextButton(
                    enabled = !deleting,
                    onClick = {
                        deleting = true
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { deleteManagedComment(target.comment.id) }
                                onToast("Comentário excluído")
                                refreshTick += 1
                            } catch (e: Exception) {
                                val low = e.message.orEmpty().lowercase()
                                onToast(
                                    if ("row-level security" in low || "permission denied" in low)
                                        "Você não tem permissão para excluir este comentário."
                                    else "Não foi possível excluir. Tente de novo."
                                )
                            } finally {
                                deleting = false
                                pendingDelete = null
                            }
                        }
                    }
                ) { Text(if (deleting) "Excluindo…" else "Excluir", color = DangerColor) }
            },
            dismissButton = {
                TextButton(enabled = !deleting, onClick = { pendingDelete = null }) { Text("Cancelar", color = SecondaryText) }
            },
            containerColor = CardColor, titleContentColor = PrimaryText, textContentColor = SecondaryText
        )
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Gerenciar comentários", color = PrimaryText, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        if (!isLoggedIn) {
            Text("Entre na sua conta para ver e gerenciar seus comentários.", color = SecondaryText, fontSize = 14.sp)
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            listOf("Nas minhas histórias (${incoming.size})", "Meus comentários (${mine.size})").forEachIndexed { index, label ->
                Surface(
                    color = if (tab == index) Accent else SurfaceAlt,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f).clickable { tab = index }
                ) {
                    Text(
                        label,
                        color = if (tab == index) OnAccent else SecondaryText,
                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                    )
                }
            }
        }
        Text(
            if (tab == 0) "Comentários de outras pessoas nas histórias que você publicou."
            else "Comentários que você postou, em qualquer história.",
            color = SecondaryText, fontSize = 12.sp
        )
        val list = if (tab == 0) incoming else mine
        when {
            loading -> Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Accent)
            }
            error != null -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(error ?: "", color = DangerColor, fontSize = 13.sp)
                OutlinedButton(onClick = { refreshTick += 1 }) { Text("Tentar de novo", color = Accent) }
            }
            list.isEmpty() -> Text(
                if (tab == 0) "Ninguém comentou nas suas histórias ainda." else "Você ainda não comentou em nenhuma história.",
                color = SecondaryText, fontSize = 14.sp
            )
            else -> {
                val groups = list.groupBy { it.comment.storyId }.values.toList()
                LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    groups.forEach { group ->
                        item(key = "h-${group.first().comment.storyId}") {
                            Text(
                                "${group.first().storyTitle} · ${group.size}",
                                color = Accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        items(group, key = { it.comment.id }) { item ->
                            ManagedCommentCard(
                                item = item,
                                showAuthor = tab == 0,
                                onOpen = { onOpenComment(item.comment, item.storyTitle, item.storyOwnerId) },
                                onDelete = { pendingDelete = item }
                            )
                        }
                    }
                    item { Spacer(Modifier.padding(bottom = 24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun ManagedCommentCard(item: ManagedComment, showAuthor: Boolean, onOpen: () -> Unit, onDelete: () -> Unit) {
    val c = item.comment
    Card(
        colors = CardDefaults.cardColors(containerColor = CardColor),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val header = buildList {
                if (showAuthor) add(c.displayName + (c.username?.takeIf { it.isNotBlank() }?.let { " (@$it)" } ?: ""))
                add(locationLabel(c))
                formatManagerDate(c.createdAt)?.let { add(it) }
            }.joinToString(" · ")
            Text(header, color = SecondaryText, fontSize = 11.sp)
            if (!c.excerptText.isNullOrBlank()) {
                Text(
                    "“${c.excerptText}”", color = SecondaryText, fontSize = 12.sp, fontStyle = FontStyle.Italic,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
            }
            Text(c.body, color = PrimaryText, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 8, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("👍 ${c.likes}   👎 ${c.dislikes}", color = SecondaryText, fontSize = 12.sp)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onOpen) { Text("Abrir", color = Accent, fontSize = 12.sp) }
                TextButton(onClick = onDelete) { Text("Excluir", color = DangerColor, fontSize = 12.sp) }
            }
        }
    }
}

private fun formatManagerDate(iso: String?): String? {
    if (iso.isNullOrBlank()) return null
    return runCatching {
        val millis = java.time.Instant.parse(iso).toEpochMilli()
        java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale("pt", "BR")).format(java.util.Date(millis))
    }.getOrNull()
}
