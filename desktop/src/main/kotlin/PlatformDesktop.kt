package gui.pgcr.storyteller

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.TrayState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import javax.swing.JFileChooser
import javax.swing.JOptionPane
import javax.swing.UIManager
import javax.swing.filechooser.FileNameExtensionFilter
import kotlin.system.exitProcess

// ---------------------------------------------------------------------------
// Camada de plataforma: parte WINDOWS (desktop). Faz o papel de PlatformAndroid.kt, NotificationsAndroid.kt,
// ExternalFilesAndroid.kt e UpdaterAndroid.kt, com os mesmos nomes e assinaturas.
// ---------------------------------------------------------------------------

/** Versão do app de Windows: mantenha igual ao packageVersion do build.gradle.kts. */
internal const val DESKTOP_APP_VERSION = "1.0.0"

// ===== Contexto e endereços ==================================================

/** No Windows não há "contexto" do sistema: é só um ponto de entrada para as funções de plataforma. */
internal class PlatformContext {
    val applicationContext: PlatformContext get() = this
}

internal val DesktopContext = PlatformContext()

/** Endereço de um arquivo (file:///C:/...) ou de um recurso na internet. */
internal class PlatformUri(private val value: URI) {
    val scheme: String? get() = value.scheme
    val path: String? get() = value.path
    val host: String? get() = value.host
    val authority: String? get() = value.authority
    val lastPathSegment: String?
        get() = path?.trimEnd('/')?.substringAfterLast('/')?.takeIf { it.isNotEmpty() }

    /** O arquivo local que este endereço aponta, ou null se não for um arquivo. */
    fun toFile(): File? =
        if (scheme == null || scheme == "file") runCatching { File(value) }.getOrNull() else null

    override fun toString(): String = value.toString()
    override fun equals(other: Any?): Boolean = other is PlatformUri && other.value == value
    override fun hashCode(): Int = value.hashCode()
}

internal fun parsePlatformUri(value: String): PlatformUri {
    val parsed = runCatching { URI(value) }.getOrNull()
    // "C:\\pasta\\arquivo" vira um URI com esquema de uma letra: trata como caminho de arquivo.
    return PlatformUri(
        if (parsed != null && parsed.scheme != null && parsed.scheme.length > 1) parsed else File(value).toURI()
    )
}

internal fun platformUriFromFile(file: File): PlatformUri = PlatformUri(file.toURI())

internal fun decodeUriComponent(value: String): String =
    runCatching { java.net.URLDecoder.decode(value.replace("+", "%2B"), "UTF-8") }.getOrDefault(value)

// ===== Pastas ================================================================

private val dataRoot: File by lazy {
    File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "Lyron").also { it.mkdirs() }
}

internal fun PlatformContext.appFilesDir(): File = File(dataRoot, "files").also { it.mkdirs() }

internal fun PlatformContext.appCacheDir(): File =
    File(System.getenv("LOCALAPPDATA") ?: System.getProperty("java.io.tmpdir"), "Lyron/cache").also { it.mkdirs() }

// ===== Armazenamento chave-valor (arquivos JSON em %APPDATA%\Lyron\files\prefs) =====

private val stores = HashMap<String, JsonKeyValueStore>()

internal fun PlatformContext.keyValueStore(name: String): KeyValueStore = synchronized(stores) {
    stores.getOrPut(name) { JsonKeyValueStore(File(File(appFilesDir(), "prefs").also { it.mkdirs() }, "$name.json")) }
}

private class JsonKeyValueStore(private val file: File) : KeyValueStore {
    private val lock = Any()
    private var data: JSONObject = runCatching {
        if (file.exists()) JSONObject(file.readText(Charsets.UTF_8)) else JSONObject()
    }.getOrDefault(JSONObject())

    private fun has(key: String) = data.has(key) && !data.isNull(key)

    override fun getString(key: String, defValue: String?): String? =
        synchronized(lock) { if (has(key)) data.optString(key) else defValue }
    override fun getInt(key: String, defValue: Int): Int = synchronized(lock) { if (has(key)) data.optInt(key, defValue) else defValue }
    override fun getLong(key: String, defValue: Long): Long = synchronized(lock) { if (has(key)) data.optLong(key, defValue) else defValue }
    override fun getFloat(key: String, defValue: Float): Float =
        synchronized(lock) { if (has(key)) data.optDouble(key, defValue.toDouble()).toFloat() else defValue }
    override fun getBoolean(key: String, defValue: Boolean): Boolean =
        synchronized(lock) { if (has(key)) data.optBoolean(key, defValue) else defValue }
    override fun getStringSet(key: String, defValue: Set<String>?): Set<String>? = synchronized(lock) {
        val array = data.optJSONArray(key) ?: return@synchronized defValue
        (0 until array.length()).map { array.optString(it) }.toSet()
    }
    override fun contains(key: String): Boolean = synchronized(lock) { has(key) }
    override fun edit(): KeyValueEditor = Editor()

    private fun save(): Boolean = runCatching {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(data.toString(), Charsets.UTF_8)
        if (file.exists()) file.delete()
        temp.renameTo(file)
    }.getOrDefault(false)

    private inner class Editor : KeyValueEditor {
        private val operations = ArrayList<(JSONObject) -> Unit>()
        private fun add(op: (JSONObject) -> Unit): KeyValueEditor { operations += op; return this }
        override fun putString(key: String, value: String?) = add { if (value == null) it.remove(key) else it.put(key, value) }
        override fun putInt(key: String, value: Int) = add { it.put(key, value) }
        override fun putLong(key: String, value: Long) = add { it.put(key, value) }
        override fun putFloat(key: String, value: Float) = add { it.put(key, value.toDouble()) }
        override fun putBoolean(key: String, value: Boolean) = add { it.put(key, value) }
        override fun putStringSet(key: String, values: Set<String>?) =
            add { if (values == null) it.remove(key) else it.put(key, JSONArray(values.toList())) }
        override fun remove(key: String) = add { it.remove(key) }
        override fun clear() = add { json -> json.keys().asSequence().toList().forEach { json.remove(it) } }
        override fun apply() { commit() }
        override fun commit(): Boolean = synchronized(lock) {
            operations.forEach { it(data) }
            operations.clear()
            save()
        }
    }
}

// ===== Arquivos ==============================================================

internal fun PlatformContext.openInput(uri: PlatformUri): InputStream? = runCatching {
    when (uri.scheme) {
        null, "file" -> uri.toFile()?.let { FileInputStream(it) }
        "http", "https" -> URI(uri.toString()).toURL().openStream()
        else -> null
    }
}.getOrNull()

internal fun PlatformContext.openOutput(uri: PlatformUri, mode: String = "w"): OutputStream? = runCatching {
    val file = uri.toFile() ?: return@runCatching null
    file.parentFile?.mkdirs()
    FileOutputStream(file, mode.contains('a'))
}.getOrNull()

/** No Windows o caminho escolhido continua acessível: nada a fazer. */
internal fun PlatformContext.retainReadAccess(uri: PlatformUri, write: Boolean = false): Boolean = true

internal fun PlatformContext.mimeTypeOf(uri: PlatformUri): String? =
    uri.toFile()?.let { runCatching { java.nio.file.Files.probeContentType(it.toPath()) }.getOrNull() }

internal fun PlatformContext.systemAnimationScale(): Float = 1f

internal fun displayNameOf(context: PlatformContext, uri: PlatformUri): String = uri.lastPathSegment ?: ""

/** Abre um recurso empacotado no app (pasta assets do Android). */
internal fun PlatformContext.openAsset(path: String): InputStream =
    PlatformContext::class.java.classLoader.getResourceAsStream(path) ?: throw FileNotFoundException(path)

// ===== Imagens (Skia) ========================================================

internal fun decodeImageBytes(bytes: ByteArray, maxDimension: Int): ImageBitmap? = runCatching {
    val image = org.jetbrains.skia.Image.makeFromEncoded(bytes)
    val longest = maxOf(image.width, image.height)
    if (longest <= maxDimension) {
        image.toComposeImageBitmap()
    } else {
        val scale = maxDimension.toFloat() / longest
        val width = (image.width * scale).toInt().coerceAtLeast(1)
        val height = (image.height * scale).toInt().coerceAtLeast(1)
        val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(width, height)
        surface.canvas.drawImageRect(image, org.jetbrains.skia.Rect.makeWH(width.toFloat(), height.toFloat()))
        surface.makeImageSnapshot().toComposeImageBitmap()
    }
}.getOrNull()

internal fun decodeImageStream(open: () -> InputStream?, maxDimension: Int): ImageBitmap? =
    open()?.use { decodeImageBytes(it.readBytes(), maxDimension) }

/** Corte central quadrado, fundo branco, em JPEG: usado na foto de perfil. */
internal fun ImageBitmap.toSquareJpegBytes(quality: Int = 85): ByteArray {
    val source = org.jetbrains.skia.Image.makeFromBitmap(asSkiaBitmap())
    val size = minOf(source.width, source.height)
    val surface = org.jetbrains.skia.Surface.makeRasterN32Premul(size, size)
    surface.canvas.clear(0xFFFFFFFF.toInt())
    surface.canvas.drawImage(source, -((source.width - size) / 2f), -((source.height - size) / 2f))
    val data = surface.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.JPEG, quality)
    return data?.bytes ?: error("Não foi possível gerar o JPEG.")
}

// ===== Seletores de arquivo (janelas padrão do Windows) =======================

private val lookAndFeelReady: Boolean by lazy {
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }.isSuccess
}

private fun extensionsFor(mimeTypes: Array<String>): List<String>? {
    val extensions = LinkedHashSet<String>()
    for (mime in mimeTypes) {
        when {
            mime == "*/*" || mime == "application/octet-stream" -> return null
            mime.startsWith("image/") -> extensions += listOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
            mime.startsWith("text/") -> extensions += "txt"
            mime == "application/epub+zip" -> extensions += "epub"
            mime == "application/zip" -> extensions += "zip"
            mime.contains("font") -> extensions += listOf("ttf", "otf")
            else -> return null
        }
    }
    return extensions.toList().takeIf { it.isNotEmpty() }
}

internal class OpenFilePicker(private val show: (Array<String>) -> Unit) {
    fun launch(mimeTypes: Array<String>) = show(mimeTypes)
}

@Composable
internal fun rememberOpenFilePicker(writable: Boolean = false, onResult: (PlatformUri?) -> Unit): OpenFilePicker {
    val latest by rememberUpdatedState(onResult)
    return remember {
        OpenFilePicker { mimeTypes ->
            lookAndFeelReady
            val chooser = JFileChooser()
            extensionsFor(mimeTypes)?.let { chooser.fileFilter = FileNameExtensionFilter(it.joinToString(", ") { e -> "*.$e" }, *it.toTypedArray()) }
            val approved = chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION
            latest(if (approved) PlatformUri(chooser.selectedFile.toURI()) else null)
        }
    }
}

internal class SaveFilePicker(private val show: (String) -> Unit) {
    fun launch(suggestedName: String) = show(suggestedName)
}

@Composable
internal fun rememberSaveFilePicker(mimeType: String, onResult: (PlatformUri?) -> Unit): SaveFilePicker {
    val latest by rememberUpdatedState(onResult)
    return remember(mimeType) {
        SaveFilePicker { suggested ->
            lookAndFeelReady
            val chooser = JFileChooser()
            chooser.selectedFile = File(suggested)
            val extension = suggested.substringAfterLast('.', "")
            if (extension.isNotEmpty()) chooser.fileFilter = FileNameExtensionFilter("*.$extension", extension)
            var result: PlatformUri? = null
            if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
                var file = chooser.selectedFile
                if (file.extension.isEmpty() && extension.isNotEmpty()) file = File(file.path + "." + extension)
                val overwrite = !file.exists() || JOptionPane.showConfirmDialog(
                    null, "O arquivo já existe. Substituir?", "Salvar", JOptionPane.YES_NO_OPTION
                ) == JOptionPane.YES_OPTION
                if (overwrite) result = PlatformUri(file.toURI())
            }
            latest(result)
        }
    }
}

// ===== Abrir e compartilhar ==================================================

internal fun PlatformContext.openUrl(url: String) {
    runCatching { Desktop.getDesktop().browse(URI(url)) }
}

/** No Windows "compartilhar" copia o texto para a área de transferência. */
internal fun PlatformContext.shareText(subject: String, text: String, chooserTitle: String) {
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
}

// ===== Contexto, botão voltar, janela e ciclo de vida ========================

internal val LocalPlatformContext: ProvidableCompositionLocal<PlatformContext> = staticCompositionLocalOf { DesktopContext }

/** Pilha de "voltar": a tecla Esc chama o último registrado que estiver ativo (como o botão voltar do Android). */
internal object DesktopBackStack {
    class Entry(var enabled: Boolean, var onBack: () -> Unit)
    private val entries = CopyOnWriteArrayList<Entry>()
    fun add(entry: Entry) { entries += entry }
    fun remove(entry: Entry) { entries -= entry }
    fun handleEscape(): Boolean {
        val target = entries.lastOrNull { it.enabled } ?: return false
        target.onBack()
        return true
    }
}

@Composable
internal fun PlatformBackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val entry = remember { DesktopBackStack.Entry(enabled, onBack) }
    entry.enabled = enabled
    entry.onBack = onBack
    DisposableEffect(entry) {
        DesktopBackStack.add(entry)
        onDispose { DesktopBackStack.remove(entry) }
    }
}

internal object DesktopLifecycle {
    private val stopCallbacks = CopyOnWriteArrayList<() -> Unit>()
    fun addStopCallback(callback: () -> Unit) { stopCallbacks += callback }
    fun removeStopCallback(callback: () -> Unit) { stopCallbacks -= callback }
    /** Chamado ao fechar a janela: salva o que estiver em edição. */
    fun fireStop() { stopCallbacks.forEach { runCatching { it() } } }
}

@Composable
internal fun OnAppStopped(onStopped: () -> Unit) {
    val latest by rememberUpdatedState(onStopped)
    DisposableEffect(Unit) {
        val callback: () -> Unit = { latest() }
        DesktopLifecycle.addStopCallback(callback)
        onDispose { DesktopLifecycle.removeStopCallback(callback) }
    }
}

/** No Windows a janela é redimensionável: não há orientação para fixar. */
@Composable
internal fun ApplyReaderOrientation(orientation: String) {}

@Composable
internal fun ApplySystemBars(background: Color, darkTheme: Boolean) {}

@Composable
internal fun rememberWindowSizeDp(): Pair<Int, Int> {
    val size = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current.density
    return (size.width / density).toInt() to (size.height / density).toInt()
}

/** O AWT não informa repetição de tecla: no Windows, segurar um atalho o repete. */
internal fun isKeyRepeat(event: KeyEvent): Boolean = false

internal fun isTelevisionDevice(context: PlatformContext): Boolean = false

internal fun newXmlPullParser(): XmlPullParser = org.kxml2.io.KXmlParser()

internal fun verifyFontFileLoads(file: File) {
    java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, file)
}

// ===== Notificações (bandeja do Windows) =====================================

internal object DesktopNotifier {
    /** Definido pela janela principal (Main.kt). */
    @Volatile var tray: TrayState? = null
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    var periodicJob: Job? = null
}

internal fun requiresNotificationPermission(): Boolean = false

internal fun openSystemNotificationSettings(context: PlatformContext) {
    runCatching { Runtime.getRuntime().exec(arrayOf("cmd", "/c", "start", "ms-settings:notifications")) }
}

internal fun createNotificationChannels(context: PlatformContext) {}

internal fun notificationsAllowed(context: PlatformContext): Boolean = true

internal fun postNotification(
    context: PlatformContext, channel: String, key: String, title: String, text: String,
    target: NotificationTarget? = null
): Boolean {
    val tray = DesktopNotifier.tray ?: return false
    tray.sendNotification(Notification(title, text))
    return true
}

/** Confere novidades a cada hora enquanto o app estiver aberto (o Android usa o JobScheduler). */
internal fun scheduleNewContentChecks(context: PlatformContext) {
    synchronized(DesktopNotifier) {
        if (DesktopNotifier.periodicJob?.isActive == true) return
        DesktopNotifier.periodicJob = DesktopNotifier.scope.launch {
            while (isActive) {
                delay(60L * 60L * 1000L)
                runCatching { checkForNewContent(context) }
            }
        }
    }
}

internal fun checkNewContentNow(context: PlatformContext) {
    DesktopNotifier.scope.launch { runCatching { checkForNewContent(context) } }
}

@Composable
internal fun rememberNotificationPermissionRequest(onResult: (Boolean) -> Unit = {}): (Boolean) -> Unit {
    val latest by rememberUpdatedState(onResult)
    return remember { { _: Boolean -> latest(true) } }
}

// ===== Arquivos externos =====================================================

internal fun hasAllFilesAccess(context: PlatformContext): Boolean = true

@Composable
internal fun rememberHasAllFilesAccess(): State<Boolean> = remember { mutableStateOf(true) }

@Composable
internal fun rememberAllFilesAccessRequest(onResult: (Boolean) -> Unit = {}): () -> Unit {
    val latest by rememberUpdatedState(onResult)
    return remember { { latest(true) } }
}

internal fun resolveRealPath(uri: PlatformUri): String? = uri.toFile()?.absolutePath

// ===== Atualizador ===========================================================

internal fun isInstallerAsset(name: String): Boolean = name.endsWith(".msi", ignoreCase = true)

internal fun installerFileName(): String = "update.msi"

internal fun installedVersionName(context: PlatformContext): String = DESKTOP_APP_VERSION

/** Sem data de instalação conhecida: com a mesma versão, nunca oferece atualização. */
internal fun installedUpdateTime(context: PlatformContext): Long = Long.MAX_VALUE

/** Abre o instalador .msi e fecha o app para a instalação poder substituir os arquivos. */
internal fun installUpdate(context: PlatformContext, apk: File): InstallStart {
    return try {
        ProcessBuilder("msiexec", "/i", apk.absolutePath).start()
        DesktopLifecycle.fireStop()
        exitProcess(0)
    } catch (e: Exception) {
        InstallStart.FAILED
    }
}
