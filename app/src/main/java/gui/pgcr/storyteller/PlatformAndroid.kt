package gui.pgcr.storyteller

import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import org.xmlpull.v1.XmlPullParser
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Lifecycle
import androidx.core.view.WindowCompat
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.SideEffect
import android.util.Xml
import android.graphics.Typeface
import android.content.res.Configuration
import android.content.pm.PackageManager
import android.app.UiModeManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.DisposableEffect
import androidx.activity.compose.BackHandler
import android.content.pm.ActivityInfo
import android.content.ContextWrapper
import android.app.Activity
import androidx.compose.runtime.remember
import androidx.compose.runtime.Composable
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.ManagedActivityResultLauncher
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream

// ---------------------------------------------------------------------------
// Camada de plataforma (parte Android). No projeto desktop/ existe um PlatformDesktop.kt equivalente,
// com PlatformContext próprio (pasta de dados do Windows) e armazenamento em arquivo.
// ---------------------------------------------------------------------------

/** Ponto de entrada da plataforma: no Android é o próprio Context. */
internal typealias PlatformContext = Context

/** Endereço de um arquivo escolhido pela pessoa (no Android, content:// ou file://; no Windows, um caminho). */
internal typealias PlatformUri = Uri

/** Cria um endereço a partir de um texto (como os guardados nas histórias). */
internal fun parsePlatformUri(value: String): PlatformUri = Uri.parse(value)

/** Endereço de um arquivo local. */
internal fun platformUriFromFile(file: File): PlatformUri = Uri.fromFile(file)

/** Desfaz a codificação de %XX de um trecho de endereço. */
internal fun decodeUriComponent(value: String): String = Uri.decode(value)

/** Abre o arquivo para leitura; devolve null se não for possível (quem chama decide o erro). */
internal fun PlatformContext.openInput(uri: PlatformUri): InputStream? = contentResolver.openInputStream(uri)

/** Abre o arquivo para escrita. [mode] como no Android: "w" (padrão, recria), "wt" (trunca), "wa" (acrescenta). */
internal fun PlatformContext.openOutput(uri: PlatformUri, mode: String = "w"): OutputStream? =
    contentResolver.openOutputStream(uri, mode)

/**
 * Pede para o sistema lembrar o acesso a um arquivo escolhido (vale depois de reiniciar o app). Devolve se conseguiu.
 * No Windows o caminho escolhido já continua acessível, então lá isto não faz nada e devolve true.
 */
internal fun PlatformContext.retainReadAccess(uri: PlatformUri, write: Boolean = false): Boolean = runCatching {
    val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or (if (write) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
    contentResolver.takePersistableUriPermission(uri, flags)
}.isSuccess

/** Tipo (MIME) do arquivo, quando o sistema sabe. */
internal fun PlatformContext.mimeTypeOf(uri: PlatformUri): String? = runCatching { contentResolver.getType(uri) }.getOrNull()

/** Escala das animações do sistema: 0 = a pessoa desligou as animações. */
internal fun PlatformContext.systemAnimationScale(): Float =
    Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

/** Pasta de dados do app (histórias, mídia, fontes, avatares). No Windows: %APPDATA%\\Lyron. */
internal fun PlatformContext.appFilesDir(): File = filesDir

/** Pasta de arquivos temporários (pode ser apagada pelo sistema). */
internal fun PlatformContext.appCacheDir(): File = cacheDir

/** Abre (ou cria) um armazenamento chave-valor com esse nome. */
internal fun PlatformContext.keyValueStore(name: String): KeyValueStore =
    AndroidKeyValueStore(getSharedPreferences(name, Context.MODE_PRIVATE))

private class AndroidKeyValueStore(private val prefs: SharedPreferences) : KeyValueStore {
    override fun getString(key: String, defValue: String?): String? = prefs.getString(key, defValue)
    override fun getInt(key: String, defValue: Int): Int = prefs.getInt(key, defValue)
    override fun getLong(key: String, defValue: Long): Long = prefs.getLong(key, defValue)
    override fun getFloat(key: String, defValue: Float): Float = prefs.getFloat(key, defValue)
    override fun getBoolean(key: String, defValue: Boolean): Boolean = prefs.getBoolean(key, defValue)
    override fun getStringSet(key: String, defValue: Set<String>?): Set<String>? = prefs.getStringSet(key, defValue)
    override fun contains(key: String): Boolean = prefs.contains(key)
    override fun edit(): KeyValueEditor = AndroidKeyValueEditor(prefs.edit())
}

private class AndroidKeyValueEditor(private val editor: SharedPreferences.Editor) : KeyValueEditor {
    override fun putString(key: String, value: String?): KeyValueEditor { editor.putString(key, value); return this }
    override fun putInt(key: String, value: Int): KeyValueEditor { editor.putInt(key, value); return this }
    override fun putLong(key: String, value: Long): KeyValueEditor { editor.putLong(key, value); return this }
    override fun putFloat(key: String, value: Float): KeyValueEditor { editor.putFloat(key, value); return this }
    override fun putBoolean(key: String, value: Boolean): KeyValueEditor { editor.putBoolean(key, value); return this }
    override fun putStringSet(key: String, values: Set<String>?): KeyValueEditor { editor.putStringSet(key, values); return this }
    override fun remove(key: String): KeyValueEditor { editor.remove(key); return this }
    override fun clear(): KeyValueEditor { editor.clear(); return this }
    override fun apply() = editor.apply()
    override fun commit(): Boolean = editor.commit()
}

/** Nome de exibição do arquivo (coluna DISPLAY_NAME do provedor, ou o último trecho do caminho). */
internal fun displayNameOf(context: PlatformContext, uri: PlatformUri): String {
    if (uri.scheme == "file") return uri.lastPathSegment.orEmpty()
    val fromProvider = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
    return fromProvider?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment.orEmpty()
}

// --- Imagens: o resto do app usa ImageBitmap (do Compose); só esta camada conhece Bitmap/BitmapFactory ---

private fun sampleSizeFor(width: Int, height: Int, maxDimension: Int): Int {
    var sample = 1
    while (width / sample > maxDimension || height / sample > maxDimension) sample *= 2
    return sample
}

/** Decodifica uma imagem em bytes, reduzindo (potências de 2) até o maior lado caber em [maxDimension]. */
internal fun decodeImageBytes(bytes: ByteArray, maxDimension: Int): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxDimension)
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
}

/** Igual a [decodeImageBytes], lendo de um fluxo; [open] é chamado duas vezes (medir e decodificar). */
internal fun decodeImageStream(open: () -> InputStream?, maxDimension: Int): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    (open() ?: return null).use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxDimension)
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return open()?.use { BitmapFactory.decodeStream(it, null, options) }?.asImageBitmap()
}

/** Abre um recurso empacotado no app (ícones). No Windows: recursos do aplicativo. */
internal fun PlatformContext.openAsset(path: String): InputStream = applicationContext.assets.open(path)

/** Corte central quadrado, fundo branco, em JPEG: usado na foto de perfil. */
internal fun ImageBitmap.toSquareJpegBytes(quality: Int = 85): ByteArray {
    val source = asAndroidBitmap()
    val size = minOf(source.width, source.height)
    val square = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(square)
    canvas.drawColor(android.graphics.Color.WHITE)
    canvas.drawBitmap(source, -((source.width - size) / 2f), -((source.height - size) / 2f), null)
    val output = ByteArrayOutputStream()
    square.compress(Bitmap.CompressFormat.JPEG, quality, output)
    return output.toByteArray()
}

// --- Seletores de arquivo (caixa de diálogo do sistema). No Windows: janelas de abrir/salvar do próprio Windows. ---

/** Escolhe um arquivo existente. Use [launch] com os tipos aceitos (ex.: qualquer imagem, ou só texto). */
internal class OpenFilePicker(private val launcher: ManagedActivityResultLauncher<Array<String>, Uri?>) {
    fun launch(mimeTypes: Array<String>) = launcher.launch(mimeTypes)
}

/**
 * [onResult] recebe o arquivo escolhido ou null se a pessoa cancelou. Com [writable], o acesso também permite
 * salvar no próprio arquivo e fica guardado (usado ao editar um .txt no lugar).
 */
@Composable
internal fun rememberOpenFilePicker(writable: Boolean = false, onResult: (PlatformUri?) -> Unit): OpenFilePicker {
    val contract = remember(writable) {
        if (writable) {
            object : ActivityResultContracts.OpenDocument() {
                override fun createIntent(context: Context, input: Array<String>): Intent =
                    super.createIntent(context, input).addFlags(
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                    )
            }
        } else {
            ActivityResultContracts.OpenDocument()
        }
    }
    val launcher = rememberLauncherForActivityResult(contract, onResult)
    return remember(launcher) { OpenFilePicker(launcher) }
}

/** Escolhe onde salvar um arquivo novo. Use [launch] com o nome sugerido (ex.: "backup.zip"). */
internal class SaveFilePicker(private val launcher: ManagedActivityResultLauncher<String, Uri?>) {
    fun launch(suggestedName: String) = launcher.launch(suggestedName)
}

@Composable
internal fun rememberSaveFilePicker(mimeType: String, onResult: (PlatformUri?) -> Unit): SaveFilePicker {
    val contract = remember(mimeType) { ActivityResultContracts.CreateDocument(mimeType) }
    val launcher = rememberLauncherForActivityResult(contract, onResult)
    return remember(launcher) { SaveFilePicker(launcher) }
}

// --- Abrir e compartilhar ---

/** Abre um link no navegador padrão. Não faz nada se não houver navegador. No Windows: o navegador padrão do sistema. */
internal fun PlatformContext.openUrl(url: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

/** Compartilha um texto (no Android, a folha de compartilhamento; no Windows, copia para a área de transferência). */
internal fun PlatformContext.shareText(subject: String, text: String, chooserTitle: String) {
    val share = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    startActivity(Intent.createChooser(share, chooserTitle))
}

// --- Contexto da composição, botão voltar e janela ---

/** O PlatformContext dentro da composição (no Android, o LocalContext). */
internal val LocalPlatformContext: ProvidableCompositionLocal<PlatformContext> get() = LocalContext

/** Botão voltar do sistema (no Windows: a tecla Esc). */
@Composable
internal fun PlatformBackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    BackHandler(enabled = enabled, onBack = onBack)
}

// Orientação da tela do leitor (no Windows não existe: a janela é redimensionável).
/** Valor de ActivityInfo.SCREEN_ORIENTATION_* para cada modo. */
internal fun readerOrientationRequested(id: String): Int = when (id) {
    READER_ORIENTATION_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    READER_ORIENTATION_SENSOR -> ActivityInfo.SCREEN_ORIENTATION_SENSOR
    READER_ORIENTATION_SYSTEM -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Aplica a orientação escolhida enquanto o leitor está na tela e devolve o app ao comportamento normal
 * (segue o sistema) quando ele sai.
 */
@Composable
internal fun ApplyReaderOrientation(orientation: String) {
    val context = LocalPlatformContext.current
    DisposableEffect(orientation) {
        val activity = context.findActivity()
        activity?.requestedOrientation = readerOrientationRequested(orientation)
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
}

// --- Sistema: TV, barras da janela, ciclo de vida, XML e fontes ---

/** O aparelho é uma TV (Android TV)? No Windows: sempre falso. */
internal fun isTelevisionDevice(context: PlatformContext): Boolean {
    val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    if (uiMode?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) return true
    return context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
}

/** Pinta a barra de status e a de navegação com a cor do tema. No Windows não faz nada. */
@Composable
internal fun ApplySystemBars(background: Color, darkTheme: Boolean) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = background.toArgb()
            window.navigationBarColor = background.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
            window.setBackgroundDrawableResource(android.R.color.transparent)
        }
    }
}

/** Chama [onStopped] quando o app vai para segundo plano (Android) ou a janela é fechada (Windows). */
@Composable
internal fun OnAppStopped(onStopped: () -> Unit) {
    val context = LocalPlatformContext.current
    val latest by rememberUpdatedState(onStopped)
    DisposableEffect(context) {
        val owner = context.findLifecycleOwner()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) latest()
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }
}

/** Leitor de XML por eventos (usado no EPUB). No Windows: o mesmo contrato XmlPullParser, via kxml2. */
internal fun newXmlPullParser(): XmlPullParser = Xml.newPullParser()

/** Confere se o sistema consegue carregar a fonte; lança exceção se não conseguir. */
internal fun verifyFontFileLoads(file: File) {
    Typeface.createFromFile(file)
}

// --- Janela e teclado ---

/** Largura e altura da janela (ou tela), em dp. Muda ao girar a tela ou redimensionar a janela. */
@Composable
internal fun rememberWindowSizeDp(): Pair<Int, Int> {
    val configuration = LocalConfiguration.current
    return configuration.screenWidthDp to configuration.screenHeightDp
}

/** A tecla está sendo repetida por ficar segurada? */
internal fun isKeyRepeat(event: KeyEvent): Boolean = event.nativeKeyEvent.repeatCount > 0
