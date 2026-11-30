package gui.pgcr.storyteller

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Recebe os pushes enviados pela Edge Function `notify-story-update`.
 * As mensagens são "data-only" (sem bloco notification): assim o app sempre monta o aviso,
 * no canal certo e com o mesmo id usado pela verificação local — se os dois chegarem, um só
 * aviso aparece (o segundo apenas atualiza o primeiro, sem tocar de novo).
 *
 * Campos esperados em message.data:
 *   kind = "favorite" | "author" | "story_comment" | "comment_reply", title, body, story_id, owner_id
 */
class PushService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        onFcmTokenRefreshed(applicationContext, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        val kind = data["kind"] ?: return
        val title = data["title"]?.takeIf { it.isNotBlank() } ?: return
        val body = data["body"].orEmpty()
        val settings = loadAppSettings(applicationContext)
        when (kind) {
            "favorite" -> {
                if (!settings.notifyFavorites) return
                postNotification(
                    applicationContext, CHANNEL_FAVORITES, "fav-${data["story_id"].orEmpty()}", title, body,
                    NotificationTarget("favorite", storyId = data["story_id"], ownerId = data["owner_id"])
                )
            }
            "author" -> {
                if (!settings.notifyFollowedAuthors) return
                postNotification(
                    applicationContext, CHANNEL_AUTHORS, "author-${data["owner_id"].orEmpty()}", title, body,
                    NotificationTarget("author", storyId = data["story_id"], ownerId = data["owner_id"])
                )
            }
            "story_comment" -> {
                if (!settings.notifyCommentsOnStory) return
                postNotification(applicationContext, CHANNEL_STORY_COMMENTS, "comment-${data["comment_id"].orEmpty()}", title, withStoryName(title, body, data["story_id"]),
                    NotificationTarget("story_comment", storyId = data["story_id"], commentId = data["comment_id"]))
            }
            "comment_reply" -> {
                if (!settings.notifyRepliesToComments) return
                postNotification(applicationContext, CHANNEL_COMMENT_REPLIES, "reply-${data["comment_id"].orEmpty()}", title, withStoryName(title, body, data["story_id"]),
                    NotificationTarget("comment_reply", storyId = data["story_id"], commentId = data["comment_id"]))
            }
        }
    }

    /**
     * Acrescenta "Em “Título da história”" ao texto do aviso, buscando o título no Supabase
     * (o push só traz o story_id). Se falhar ou demorar mais de 6 s, mostra o aviso como veio.
     */
    private fun withStoryName(title: String, body: String, storyId: String?): String {
        if (storyId.isNullOrBlank()) return body
        val storyTitle = runCatching {
            runBlocking(Dispatchers.IO) {
                withTimeoutOrNull(6_000) {
                    supabase.from("stories")
                        .select { filter { eq("id", storyId) } }
                        .decodeSingleOrNull<RemoteStory>()
                        ?.title
                }
            }
        }.getOrNull()?.trim().orEmpty()
        if (storyTitle.isEmpty() || title.contains(storyTitle, ignoreCase = true)) return body
        return if (body.isBlank()) "Em “$storyTitle”" else "Em “$storyTitle”: $body"
    }
}
