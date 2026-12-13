package gui.pgcr.storyteller

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------
// Notificações: parte ANDROID (canais, envio, JobScheduler, permissão do Android 13+).
// A lógica comum (quem seguir, o que mudou, a tela de configurações) está em Notifications.kt.
// O Windows terá um arquivo equivalente (bandeja do sistema) com estas mesmas funções:
//   createNotificationChannels, notificationsAllowed, postNotification, scheduleNewContentChecks,
//   checkNewContentNow, rememberNotificationPermissionRequest, requiresNotificationPermission,
//   openSystemNotificationSettings.
// ---------------------------------------------------------------------------

private val OLD_CHANNEL_IDS = listOf("new_chapters_favorites", "followed_authors")

private const val JOB_PERIODIC = 4101
private const val JOB_NOW = 4102

private const val EXTRA_NOTIF_KIND = "notif_kind"
private const val EXTRA_NOTIF_STORY = "notif_story_id"
private const val EXTRA_NOTIF_COMMENT = "notif_comment_id"
private const val EXTRA_NOTIF_OWNER = "notif_owner_id"

/** Escreve o destino da notificação no Intent que abre o app. */
internal fun NotificationTarget.writeTo(intent: Intent) {
    intent.putExtra(EXTRA_NOTIF_KIND, kind)
    storyId?.let { intent.putExtra(EXTRA_NOTIF_STORY, it) }
    commentId?.let { intent.putExtra(EXTRA_NOTIF_COMMENT, it) }
    ownerId?.let { intent.putExtra(EXTRA_NOTIF_OWNER, it) }
}

/** Lê o destino da notificação de um Intent (ou null se ele não veio de uma notificação). */
internal fun NotificationTarget.Companion.from(intent: Intent?): NotificationTarget? {
    val kind = intent?.getStringExtra(EXTRA_NOTIF_KIND) ?: return null
    return NotificationTarget(
        kind = kind,
        storyId = intent.getStringExtra(EXTRA_NOTIF_STORY)?.takeIf { it.isNotBlank() },
        commentId = intent.getStringExtra(EXTRA_NOTIF_COMMENT)?.takeIf { it.isNotBlank() },
        ownerId = intent.getStringExtra(EXTRA_NOTIF_OWNER)?.takeIf { it.isNotBlank() }
    )
}

/** No Android 13+ é preciso pedir permissão para notificar; antes disso (e no Windows) não. */
internal fun requiresNotificationPermission(): Boolean = Build.VERSION.SDK_INT >= 33

/** Abre a tela de ajustes de notificação do sistema para este app. */
internal fun openSystemNotificationSettings(context: PlatformContext) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

/** Áudio das notificações do app: res/raw/lyron_notify.ogg */
private fun notificationSoundUri(context: PlatformContext): PlatformUri =
    parsePlatformUri("android.resource://${context.packageName}/${R.raw.lyron_notify}")

internal fun createNotificationChannels(context: PlatformContext) {
    val manager = NotificationManagerCompat.from(context)
    OLD_CHANNEL_IDS.forEach { runCatching { manager.deleteNotificationChannel(it) } }
    val sound = notificationSoundUri(context)
    val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    manager.createNotificationChannel(
        NotificationChannelCompat.Builder(CHANNEL_FAVORITES, NotificationManagerCompat.IMPORTANCE_DEFAULT)
            .setName("Capítulos novos (favoritas)")
            .setDescription("Avisa quando uma história favoritada recebe capítulos novos.")
            .setSound(sound, attributes)
            .build()
    )
    manager.createNotificationChannel(
        NotificationChannelCompat.Builder(CHANNEL_AUTHORS, NotificationManagerCompat.IMPORTANCE_DEFAULT)
            .setName("Autores que você segue")
            .setDescription("Avisa quando um autor seguido publica uma história ou um capítulo novo.")
            .setSound(sound, attributes)
            .build()
    )
    manager.createNotificationChannel(
        NotificationChannelCompat.Builder(CHANNEL_STORY_COMMENTS, NotificationManagerCompat.IMPORTANCE_DEFAULT)
            .setName("Comentários nas suas histórias")
            .setDescription("Avisa quando alguém comenta em uma história sua.")
            .setSound(sound, attributes)
            .build()
    )
    manager.createNotificationChannel(
        NotificationChannelCompat.Builder(CHANNEL_COMMENT_REPLIES, NotificationManagerCompat.IMPORTANCE_DEFAULT)
            .setName("Respostas aos seus comentários")
            .setDescription("Avisa quando alguém responde a um comentário seu.")
            .setSound(sound, attributes)
            .build()
    )
}

internal fun notificationsAllowed(context: PlatformContext): Boolean =
    NotificationManagerCompat.from(context).areNotificationsEnabled()


@SuppressLint("MissingPermission")
internal fun postNotification(
    context: PlatformContext, channel: String, key: String, title: String, text: String,
    target: NotificationTarget? = null
): Boolean {
    if (!notificationsAllowed(context)) return false
    createNotificationChannels(context)
    val openIntent = Intent(context, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    target?.writeTo(openIntent)
    val open = PendingIntent.getActivity(
        context,
        key.hashCode(),
        openIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    val notification = NotificationCompat.Builder(context, channel)
        .setSmallIcon(R.drawable.ic_stat_notify)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setContentIntent(open)
        .setAutoCancel(true)
        .setOnlyAlertOnce(true)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .build()
    return runCatching { NotificationManagerCompat.from(context).notify(key.hashCode(), notification) }.isSuccess
}

/**
 * Verificação em segundo plano feita pelo JobScheduler do Android (sem bibliotecas extras).
 * Roda quando há internet; se falhar, o Android tenta de novo mais tarde.
 */
class NewContentJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            val failed = try {
                checkForNewContent(applicationContext)
                false
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                true
            }
            jobFinished(params, failed) // failed = true -> reagenda com espera crescente
        }
        return true // trabalho continua em segundo plano
    }

    override fun onStopJob(params: JobParameters): Boolean {
        scope.cancel()
        return true // reagenda
    }
}

private fun jobScheduler(context: PlatformContext): JobScheduler? =
    context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler

private fun jobBuilder(context: PlatformContext, id: Int) =
    JobInfo.Builder(id, ComponentName(context, NewContentJobService::class.java))
        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)

/** Agenda a verificação a cada hora (o Android pode agrupar/atrasar para poupar bateria). */
internal fun scheduleNewContentChecks(context: PlatformContext) {
    createNotificationChannels(context)
    val scheduler = jobScheduler(context) ?: return
    if (scheduler.getPendingJob(JOB_PERIODIC) != null) return // já agendado: não reinicia o relógio
    val job = jobBuilder(context, JOB_PERIODIC)
        .setPeriodic(60L * 60L * 1000L)
        .setPersisted(true) // sobrevive a reinício do aparelho
        .build()
    runCatching { scheduler.schedule(job) }
}

/** Faz uma verificação agora (ao seguir um autor, pelo botão das configurações). */
internal fun checkNewContentNow(context: PlatformContext) {
    val scheduler = jobScheduler(context) ?: return
    runCatching { scheduler.schedule(jobBuilder(context, JOB_NOW).build()) }
}

// ---------------------------------------------------------------------------
// Permissão de notificação (Android 13+)
// ---------------------------------------------------------------------------

/**
 * Devolve uma função que pede a permissão POST_NOTIFICATIONS quando ela ainda falta.
 * Com force = false pergunta só uma vez (ao favoritar/seguir); com force = true sempre tenta
 * (botão das configurações).
 */
@Composable
internal fun rememberNotificationPermissionRequest(onResult: (Boolean) -> Unit = {}): (Boolean) -> Unit {
    val context = LocalPlatformContext.current
    val currentOnResult by rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        currentOnResult(granted)
    }
    return remember(context, launcher) {
        val request: (Boolean) -> Unit = { force ->
            if (Build.VERSION.SDK_INT >= 33 && !notificationsAllowed(context)) {
                val prefs = notificationsStore(context)
                if (force || !prefs.getBoolean(KEY_PERMISSION_ASKED, false)) {
                    prefs.edit().putBoolean(KEY_PERMISSION_ASKED, true).apply()
                    launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
        request
    }
}

