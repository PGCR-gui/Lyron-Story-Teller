package gui.pgcr.storyteller

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner

// ---------------------------------------------------------------------------
// Arquivos externos: parte ANDROID (Intent de entrada, permissão de todos os arquivos, caminho real).
// A leitura/gravação de texto e os tipos estão em ExternalFiles.kt. No Windows, este arquivo terá versões
// equivalentes: detectExternalFile (argumento de linha de comando), hasAllFilesAccess = true,
// rememberHasAllFilesAccess/rememberAllFilesAccessRequest sem efeito, resolveRealPath = o próprio caminho.
// ---------------------------------------------------------------------------

/**
 * Interpreta o Intent que abriu o app. Devolve null quando não é um .lyr, .epub nem um texto,
 * quando é o retorno do link de e-mail do Supabase ou quando o app foi reaberto pelo histórico
 * (o Intent antigo ainda estaria lá e abriria o mesmo arquivo de novo).
 */
internal fun detectExternalFile(context: PlatformContext, intent: Intent?): ExternalFileRequest? {
    intent ?: return null
    if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
    if (intent.action != Intent.ACTION_VIEW && intent.action != Intent.ACTION_EDIT) return null
    val uri = intent.data ?: return null
    if (isAuthCallbackUri(uri)) return null
    if (uri.scheme != "content" && uri.scheme != "file") return null

    val name = displayNameOf(context, uri)
    val lowerName = name.lowercase()
    val mime = (intent.type ?: context.mimeTypeOf(uri)).orEmpty().lowercase()
    val kind = when {
        lowerName.endsWith(".lyr") -> ExternalFileKind.LYR
        lowerName.endsWith(".epub") || mime == "application/epub+zip" -> ExternalFileKind.EPUB
        lowerName.endsWith(".txt") || mime == "text/plain" -> ExternalFileKind.TXT
        mime.startsWith("text/") -> ExternalFileKind.TXT
        else -> return null
    }
    val fallbackName = when (kind) {
        ExternalFileKind.LYR -> "historia.lyr"
        ExternalFileKind.EPUB -> "livro.epub"
        ExternalFileKind.TXT -> "texto.txt"
    }
    return ExternalFileRequest(uri, name.ifBlank { fallbackName }, kind)
}

// ---------------------------------------------------------------------------
// Permissão: acesso a todos os arquivos
// ---------------------------------------------------------------------------

/**
 * Android 11+: "Acesso a todos os arquivos" (MANAGE_EXTERNAL_STORAGE).
 * Android 8–10: permissão comum de armazenamento (leitura + gravação).
 */
internal fun hasAllFilesAccess(context: PlatformContext): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
    }

internal tailrec fun Context.findLifecycleOwner(): LifecycleOwner? = when (this) {
    is LifecycleOwner -> this
    is ContextWrapper -> baseContext.findLifecycleOwner()
    else -> null
}

/** Estado "tem acesso a todos os arquivos?", reavaliado toda vez que o app volta ao primeiro plano. */
@Composable
internal fun rememberHasAllFilesAccess(): State<Boolean> {
    val context = LocalPlatformContext.current
    val state = remember { mutableStateOf(hasAllFilesAccess(context)) }
    val owner = remember(context) { context.findLifecycleOwner() }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) state.value = hasAllFilesAccess(context)
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }
    return state
}

/**
 * Devolve uma função que pede o acesso a todos os arquivos: abre a tela do sistema (Android 11+)
 * ou mostra o diálogo de permissão (Android 8–10). [onResult] recebe o estado depois da resposta.
 */
@Composable
internal fun rememberAllFilesAccessRequest(onResult: (Boolean) -> Unit = {}): () -> Unit {
    val context = LocalPlatformContext.current
    val currentOnResult by rememberUpdatedState(onResult)
    val legacyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        currentOnResult(hasAllFilesAccess(context))
    }
    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        currentOnResult(hasAllFilesAccess(context))
    }
    return remember(context, legacyLauncher, settingsLauncher) {
        val request: () -> Unit = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val forThisApp = Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    parsePlatformUri("package:${context.packageName}")
                )
                try {
                    settingsLauncher.launch(forThisApp)
                } catch (_: Exception) {
                    // Alguns aparelhos não têm a tela por app; abre a lista geral.
                    runCatching { settingsLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                }
            } else {
                legacyLauncher.launch(
                    arrayOf(
                        Manifest.permission.READ_EXTERNAL_STORAGE,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE
                    )
                )
            }
        }
        request
    }
}

/** Caminho real do arquivo no armazenamento (para gravar direto quando há acesso a todos os arquivos). */
internal fun resolveRealPath(uri: PlatformUri): String? {
    if (uri.scheme == "file") return uri.path
    if (uri.scheme != "content") return null
    val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
    return when (uri.authority) {
        "com.android.externalstorage.documents" -> {
            val volume = docId.substringBefore(':')
            val relative = docId.substringAfter(':', "")
            val base = if (volume.equals("primary", ignoreCase = true)) {
                Environment.getExternalStorageDirectory().path
            } else {
                "/storage/$volume"
            }
            "$base/$relative"
        }
        "com.android.providers.downloads.documents" ->
            docId.takeIf { it.startsWith("raw:") }?.removePrefix("raw:")
        else -> null
    }
}
