package gui.pgcr.storyteller

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import gui.pgcr.storyteller.ui.theme.MyComposeApplicationTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Casca Android do app: recebe os Intents (link de confirmação de e-mail, "Abrir com", toque em notificação)
 * e mostra a raiz comum, StoryVerseApp (em StoryVerseApp.kt). No Windows, esta casca é substituída pela janela
 * do desktop/.
 */
class MainActivity : ComponentActivity() {
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAuthIntent(intent)
        handleExternalFileIntent(intent)
        NotificationTarget.from(intent)?.let { pendingNotificationTarget.value = it }
    }

    /** "Abrir com" de outro app (gerenciador de arquivos, WhatsApp…): .lyr importa a história, .txt pergunta o que fazer. */
    private fun handleExternalFileIntent(intent: Intent?) {
        val request = detectExternalFile(this, intent) ?: return
        pendingExternalFile.value = request
    }

    /** Link de confirmação de e-mail do Supabase: gui.pgcr.storyteller://login-callback#access_token=... */
    private fun handleAuthIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (!isAuthCallbackUri(data)) return
        lifecycleScope.launch {
            accountNotice.value = withContext(Dispatchers.IO) { handleAuthCallback(data) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            handleAuthIntent(intent)
            handleExternalFileIntent(intent)
            NotificationTarget.from(intent)?.let { pendingNotificationTarget.value = it }
        }
        setContent {
            MyComposeApplicationTheme {
                StoryVerseApp()
            }
        }
    }
}
