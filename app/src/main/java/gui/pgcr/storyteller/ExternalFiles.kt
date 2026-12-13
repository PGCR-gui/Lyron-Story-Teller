package gui.pgcr.storyteller

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
    val uri: PlatformUri,
    val name: String,
    val kind: ExternalFileKind
)

/** Arquivo que o sistema pediu para o app abrir; a tela principal consome e zera. */
internal val pendingExternalFile = mutableStateOf<ExternalFileRequest?>(null)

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

internal fun readTextFile(context: PlatformContext, uri: PlatformUri): LoadedText {
    val bytes = (context.openInput(uri)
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

/**
 * Grava os bytes no próprio arquivo. Primeiro tenta pelo sistema (vale para content:// e file://);
 * se o app só recebeu permissão de leitura, e houver acesso a todos os arquivos, grava direto no caminho.
 */
internal fun writeBytesToFile(context: PlatformContext, uri: PlatformUri, bytes: ByteArray) {
    var failure: Exception? = null
    for (mode in listOf("wt", "rwt")) {
        try {
            val output = context.openOutput(uri, mode)
                ?: throw IOException("O sistema não abriu o arquivo para gravação.")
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
internal fun writeBytesToNewFile(context: PlatformContext, uri: PlatformUri, bytes: ByteArray) {
    val output = context.openOutput(uri, "wt")
        ?: throw IOException("O sistema não abriu o destino escolhido.")
    output.use { it.write(bytes) }
}

/** Nome sugerido ao exportar um capítulo como .txt. */
internal fun textFileName(title: String): String {
    val safe = title.trim()
        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        .replace(Regex("\\s+"), " ")
        .take(80)
        .ifBlank { "capitulo" }
    return "$safe.txt"
}
