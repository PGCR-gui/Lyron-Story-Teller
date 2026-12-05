package gui.pgcr.storyteller

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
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
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

// ---------------------------------------------------------------------------
// Abrir arquivos .lyr / .txt vindos de fora do app (VIEW / EDIT)
// ---------------------------------------------------------------------------

internal enum class ExternalFileKind { LYR, TXT, EPUB }

internal data class ExternalFileRequest(
    val uri: Uri,
    val name: String,
    val kind: ExternalFileKind
)

/** Arquivo que o sistema pediu para o app abrir; a tela principal consome e zera. */
internal val pendingExternalFile = mutableStateOf<ExternalFileRequest?>(null)

/** Nome de exibição do arquivo (coluna DISPLAY_NAME do provedor, ou o último trecho do caminho). */
internal fun displayNameOf(context: Context, uri: Uri): String {
    if (uri.scheme == "file") return uri.lastPathSegment.orEmpty()
    val fromProvider = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
    return fromProvider?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment.orEmpty()
}

/**
 * Interpreta o Intent que abriu o app. Devolve null quando não é um .lyr, .epub nem um texto,
 * quando é o retorno do link de e-mail do Supabase ou quando o app foi reaberto pelo histórico
 * (o Intent antigo ainda estaria lá e abriria o mesmo arquivo de novo).
 */
internal fun detectExternalFile(context: Context, intent: Intent?): ExternalFileRequest? {
    intent ?: return null
    if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return null
    if (intent.action != Intent.ACTION_VIEW && intent.action != Intent.ACTION_EDIT) return null
    val uri = intent.data ?: return null
    if (isAuthCallbackUri(uri)) return null
    if (uri.scheme != "content" && uri.scheme != "file") return null

    val name = displayNameOf(context, uri)
    val lowerName = name.lowercase()
    val mime = (intent.type ?: runCatching { context.contentResolver.getType(uri) }.getOrNull()).orEmpty().lowercase()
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
internal fun hasAllFilesAccess(context: Context): Boolean =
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
    val context = LocalContext.current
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
    val context = LocalContext.current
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
                    Uri.parse("package:${context.packageName}")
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

// ---------------------------------------------------------------------------
// Leitura e gravação de arquivos de texto
// ---------------------------------------------------------------------------

internal const val MAX_TXT_BYTES = 8 * 1024 * 1024

/**
 * Texto lido de um arquivo, já normalizado para "\n" (é assim que o editor trabalha).
 * [charset], [bom] e [lineBreak] guardam como o arquivo era, para gravar de volta do mesmo jeito.
 */
internal class LoadedText(
    val text: String,
    val charset: Charset,
    val bom: ByteArray,
    val lineBreak: String
)

private val WINDOWS_1252: Charset = runCatching { Charset.forName("windows-1252") }.getOrDefault(Charsets.ISO_8859_1)

internal fun readTextFile(context: Context, uri: Uri): LoadedText {
    val bytes = (context.contentResolver.openInputStream(uri)
        ?: throw IOException("O Android não abriu o arquivo."))
        .use { readBoundedBytes(it, MAX_TXT_BYTES) }
    return decodeText(bytes)
}

private fun decodeText(bytes: ByteArray): LoadedText {
    fun starts(vararg prefix: Int) =
        bytes.size >= prefix.size && prefix.indices.all { bytes[it] == prefix[it].toByte() }

    val (charset, bom) = when {
        starts(0xEF, 0xBB, 0xBF) -> Charsets.UTF_8 to bytes.copyOfRange(0, 3)
        starts(0xFF, 0xFE) -> Charsets.UTF_16LE to bytes.copyOfRange(0, 2)
        starts(0xFE, 0xFF) -> Charsets.UTF_16BE to bytes.copyOfRange(0, 2)
        else -> {
            val validUtf8 = try {
                Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                true
            } catch (_: CharacterCodingException) {
                false
            }
            // Arquivos antigos do Windows em português costumam ser windows-1252 (ã, ç, é…).
            (if (validUtf8) Charsets.UTF_8 else WINDOWS_1252) to ByteArray(0)
        }
    }
    val raw = String(bytes, bom.size, bytes.size - bom.size, charset)
    val lineBreak = if (raw.contains("\r\n")) "\r\n" else "\n"
    val normalized = raw.replace("\r\n", "\n").replace('\r', '\n')
    return LoadedText(normalized, charset, bom, lineBreak)
}

/** Codifica o texto como o arquivo original; se o novo texto não couber na codificação antiga, usa UTF-8. */
internal fun encodeText(text: String, charset: Charset, bom: ByteArray, lineBreak: String): ByteArray {
    val withBreaks = if (lineBreak == "\n") text else text.replace("\n", lineBreak)
    val canKeep = charset.newEncoder().canEncode(withBreaks)
    val finalCharset = if (canKeep) charset else Charsets.UTF_8
    val prefix = if (canKeep) bom else ByteArray(0)
    return prefix + withBreaks.toByteArray(finalCharset)
}

/** Caminho real do arquivo no armazenamento (para gravar direto quando há acesso a todos os arquivos). */
internal fun resolveRealPath(uri: Uri): String? {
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

/**
 * Grava os bytes no próprio arquivo. Primeiro tenta pelo Android (vale para content:// e file://);
 * se o app só recebeu permissão de leitura, e houver acesso a todos os arquivos, grava direto no caminho.
 */
internal fun writeBytesToFile(context: Context, uri: Uri, bytes: ByteArray) {
    var failure: Exception? = null
    for (mode in listOf("wt", "rwt")) {
        try {
            val output = context.contentResolver.openOutputStream(uri, mode)
                ?: throw IOException("O Android não abriu o arquivo para gravação.")
            output.use { it.write(bytes) }
            return
        } catch (e: Exception) {
            failure = e
        }
    }
    if (hasAllFilesAccess(context)) {
        val path = resolveRealPath(uri)
        if (path != null) {
            try {
                File(path).outputStream().use { it.write(bytes) }
                return
            } catch (e: Exception) {
                failure = e
            }
        }
    }
    throw IOException(failure?.message ?: "não foi possível gravar neste arquivo", failure)
}

/** Grava em um arquivo novo escolhido pela pessoa (CreateDocument). */
internal fun writeBytesToNewFile(context: Context, uri: Uri, bytes: ByteArray) {
    val output = context.contentResolver.openOutputStream(uri, "wt")
        ?: throw IOException("O Android não abriu o destino escolhido.")
    output.use { it.write(bytes) }
}
