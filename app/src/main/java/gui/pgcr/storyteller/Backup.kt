package gui.pgcr.storyteller

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Backup em .zip:
 *   manifest.json                  o que o backup contém
 *   settings (arquivos .json)       configurações (aparência/leitor/notificações, perfil local, favoritas, seguidos)
 *   fonts (arquivos de fonte)     fontes personalizadas
 *   stories (arquivos .lyr)        histórias autorais, cada uma como .lyr editável PROTEGIDO POR SENHA (AES-GCM)
 *
 * O .zip em si não é criptografado; o que exige senha são as histórias. As configurações não têm dado sensível
 * (a sessão da conta e a chave do Supabase não entram no backup).
 */
private const val BACKUP_FORMAT = "lyron-backup"
private const val BACKUP_VERSION = 1

internal data class BackupOptions(
    val appSettings: Boolean = true,
    val profile: Boolean = true,
    val favorites: Boolean = true,
    val followedAuthors: Boolean = true,
    val fonts: Boolean = true,
    val storyIds: Set<String> = emptySet(),
    val password: String = ""
)

internal data class BackupStoryInfo(val file: String, val id: String, val title: String, val remoteId: String?, val remoteUpdatedAt: String?, val remoteOwnerId: String?, val lastUpdated: Long)

internal data class BackupManifest(
    val createdAt: Long,
    val appVersion: String,
    val hasAppSettings: Boolean,
    val hasProfile: Boolean,
    val hasFavorites: Boolean,
    val hasFollowed: Boolean,
    val hasFonts: Boolean,
    val stories: List<BackupStoryInfo>
)

private fun dataPrefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
private fun notifyPrefs(context: Context) = context.getSharedPreferences("lyron_notify", Context.MODE_PRIVATE)
private fun fontsFolder(context: Context) = File(context.filesDir, "fonts")

private fun ZipOutputStream.putText(name: String, text: String) {
    putNextEntry(ZipEntry(name))
    write(text.toByteArray(Charsets.UTF_8))
    closeEntry()
}

internal fun authoredStories(stories: List<Story>): List<Story> = stories.filter { it.editable }

internal fun createBackup(context: Context, destination: OutputStream, stories: List<Story>, options: BackupOptions) {
    require(options.storyIds.isEmpty() || options.password.length >= LYR_MIN_PASSWORD_LENGTH) {
        "A senha das histórias precisa ter pelo menos $LYR_MIN_PASSWORD_LENGTH caracteres."
    }
    val chosen = authoredStories(stories).filter { it.id in options.storyIds }
    ZipOutputStream(destination.buffered()).use { zip ->
        val storiesJson = JSONArray()
        chosen.forEachIndexed { index, story ->
            val file = "stories/%02d.lyr".format(index + 1)
            val bytes = ByteArrayOutputStream().also { exportStoryToLyr(context, story, it, editable = true, password = options.password) }.toByteArray()
            zip.putNextEntry(ZipEntry(file))
            zip.write(bytes)
            zip.closeEntry()
            storiesJson.put(JSONObject().put("file", file).put("id", story.id).put("title", story.title)
                .put("remoteId", story.remoteId ?: JSONObject.NULL).put("remoteUpdatedAt", story.remoteUpdatedAt ?: JSONObject.NULL)
                .put("remoteOwnerId", story.remoteOwnerId ?: JSONObject.NULL).put("lastUpdated", story.lastUpdated))
        }
        val prefs = dataPrefs(context)
        if (options.appSettings) zip.putText("settings/app_settings.json", prefs.getString(APP_SETTINGS_KEY, null) ?: saveAndRead(context))
        if (options.profile) prefs.getString(USER_PROFILE_KEY, null)?.let { zip.putText("settings/user_profile.json", it) }
        if (options.favorites) zip.putText("settings/favorites.json", prefs.getString(FAVORITE_IDS_KEY, null) ?: "[]")
        if (options.followedAuthors) zip.putText("settings/followed_authors.json", notifyPrefs(context).getString("followed_authors", null) ?: "{}")
        var fontCount = 0
        if (options.fonts) fontsFolder(context).listFiles()?.filter { it.isFile }?.forEach { f ->
            zip.putNextEntry(ZipEntry("fonts/${f.name}"))
            f.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
            fontCount++
        }
        val manifest = JSONObject()
            .put("format", BACKUP_FORMAT).put("version", BACKUP_VERSION)
            .put("createdAt", System.currentTimeMillis()).put("appVersion", installedVersionName(context))
            .put("appSettings", options.appSettings).put("profile", options.profile && prefs.contains(USER_PROFILE_KEY))
            .put("favorites", options.favorites).put("followedAuthors", options.followedAuthors).put("fonts", fontCount > 0)
            .put("stories", storiesJson)
        zip.putText("manifest.json", manifest.toString(2))
    }
}

private fun saveAndRead(context: Context): String {
    saveAppSettings(context, loadAppSettings(context))
    return dataPrefs(context).getString(APP_SETTINGS_KEY, "{}") ?: "{}"
}

private fun copyUriToCache(context: Context, uri: Uri): File {
    val tmp = File(context.cacheDir, "restore_${System.currentTimeMillis()}.zip")
    val input = context.contentResolver.openInputStream(uri) ?: throw IllegalArgumentException("Não foi possível abrir o arquivo.")
    input.use { i -> tmp.outputStream().use { o -> copyBounded(i, o, 512L * 1024 * 1024) } }
    return tmp
}

internal fun readBackupManifest(context: Context, uri: Uri): Pair<File, BackupManifest> {
    val file = copyUriToCache(context, uri)
    try {
        ZipFile(file).use { zip ->
            val entry = zip.getEntry("manifest.json") ?: throw IllegalArgumentException("Este .zip não é um backup do Lyron Story Teller.")
            val json = JSONObject(zip.getInputStream(entry).use { String(readBoundedBytes(it, 1024 * 1024), Charsets.UTF_8) })
            require(json.optString("format") == BACKUP_FORMAT) { "Este .zip não é um backup do Lyron Story Teller." }
            val arr = json.optJSONArray("stories") ?: JSONArray()
            val stories = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                fun opt(k: String) = o.optString(k).takeIf { it.isNotBlank() && it != "null" }
                BackupStoryInfo(o.optString("file"), o.optString("id"), o.optString("title"), opt("remoteId"), opt("remoteUpdatedAt"), opt("remoteOwnerId"), o.optLong("lastUpdated"))
            }
            return file to BackupManifest(
                json.optLong("createdAt"), json.optString("appVersion"),
                zip.getEntry("settings/app_settings.json") != null, zip.getEntry("settings/user_profile.json") != null,
                zip.getEntry("settings/favorites.json") != null, zip.getEntry("settings/followed_authors.json") != null,
                json.optBoolean("fonts"), stories
            )
        }
    } catch (e: Throwable) {
        file.delete()
        throw e
    }
}

internal data class RestoreChoice(
    val appSettings: Boolean, val profile: Boolean, val favorites: Boolean, val followed: Boolean, val fonts: Boolean,
    val storyIds: Set<String>, val password: String
)

/** Restaura o que foi marcado. Devolve as histórias lidas (o chamador as mescla na biblioteca, trocando as de mesmo id). */
internal fun restoreBackup(context: Context, zipFile: File, manifest: BackupManifest, choice: RestoreChoice): List<Story> {
    val restored = ArrayList<Story>()
    ZipFile(zipFile).use { zip ->
        // Histórias primeiro: se a senha estiver errada, nada é alterado.
        manifest.stories.filter { it.id in choice.storyIds }.forEach { info ->
            val entry = zip.getEntry(info.file) ?: return@forEach
            val tmp = File(context.cacheDir, "restore_story_${System.currentTimeMillis()}.lyr")
            try {
                zip.getInputStream(entry).use { i -> tmp.outputStream().use { o -> copyBounded(i, o, MAX_LYR_FILE_BYTES.toLong()) } }
                val story = importStoryFromLyr(context, Uri.fromFile(tmp), choice.password)
                restored.add(story.copy(id = info.id.ifBlank { story.id }, remoteId = info.remoteId, remoteUpdatedAt = info.remoteUpdatedAt,
                    remoteOwnerId = info.remoteOwnerId, lastUpdated = info.lastUpdated.takeIf { it > 0 } ?: story.lastUpdated))
            } finally {
                tmp.delete()
            }
        }
        fun text(name: String) = zip.getEntry(name)?.let { e -> zip.getInputStream(e).use { String(readBoundedBytes(it, 4 * 1024 * 1024), Charsets.UTF_8) } }
        val edit = dataPrefs(context).edit()
        if (choice.appSettings) text("settings/app_settings.json")?.let { edit.putString(APP_SETTINGS_KEY, it) }
        if (choice.profile) text("settings/user_profile.json")?.let { edit.putString(USER_PROFILE_KEY, it) }
        if (choice.favorites) text("settings/favorites.json")?.let { edit.putString(FAVORITE_IDS_KEY, it) }
        edit.apply()
        if (choice.followed) text("settings/followed_authors.json")?.let { raw ->
            runCatching {
                val obj = JSONObject(raw)
                obj.keys().forEach { id -> storeFollowLocally(context, id, obj.optString(id, "Autor")) }
            }
            requestCloudSync(context)
        }
        if (choice.fonts) {
            val dir = fontsFolder(context).apply { mkdirs() }
            zip.entries().asSequence().filter { it.name.startsWith("fonts/") && !it.isDirectory }.forEach { e ->
                val name = File(e.name).name
                if (name.isNotBlank() && !name.contains("..")) zip.getInputStream(e).use { i -> File(dir, name).outputStream().use { o -> copyBounded(i, o, 20L * 1024 * 1024) } }
            }
        }
    }
    return restored
}

// ---------------------------------------------------------------------------
// Tela: Configurações → Backup e restauração
// ---------------------------------------------------------------------------

@Composable
internal fun SettingsBackupScreen(
    stories: List<Story>,
    onStoriesRestored: (List<Story>) -> Unit,
    onSettingsRestored: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val authored = remember(stories) { authoredStories(stories) }
    var optSettings by remember { mutableStateOf(true) }
    var optProfile by remember { mutableStateOf(true) }
    var optFavorites by remember { mutableStateOf(true) }
    var optFollowed by remember { mutableStateOf(true) }
    var optFonts by remember { mutableStateOf(true) }
    val selectedStories = remember(authored) { mutableStateListOf<String>().apply { addAll(authored.map { it.id }) } }
    var password by remember { mutableStateOf("") }
    var password2 by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    // restauração
    var pendingFile by remember { mutableStateOf<File?>(null) }
    var pendingManifest by remember { mutableStateOf<BackupManifest?>(null) }

    val createLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val options = BackupOptions(optSettings, optProfile, optFavorites, optFollowed, optFonts, selectedStories.toSet(), password)
        scope.launch {
            busy = true
            message = try {
                withContext(Dispatchers.IO) {
                    val out = context.contentResolver.openOutputStream(uri) ?: throw IllegalStateException("O Android não abriu o destino escolhido.")
                    createBackup(context, out, stories, options)
                }
                "Backup criado com ${options.storyIds.size} história(s). Guarde a senha: sem ela as histórias não podem ser restauradas."
            } catch (e: Exception) {
                "Não foi possível criar o backup: ${e.message ?: "erro"}"
            } finally {
                busy = false
            }
        }
    }
    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            try {
                val (file, manifest) = withContext(Dispatchers.IO) { readBackupManifest(context, uri) }
                pendingFile = file
                pendingManifest = manifest
            } catch (e: Exception) {
                message = "Não foi possível abrir o backup: ${e.message ?: "arquivo inválido"}"
            } finally {
                busy = false
            }
        }
    }

    val passwordOk = selectedStories.isEmpty() || (password.length >= LYR_MIN_PASSWORD_LENGTH && password == password2)

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Criar backup", color = PrimaryText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text("Gera um arquivo .zip com o que você marcar. As histórias vão protegidas por senha.", color = SecondaryText, fontSize = 13.sp)
        BackupCard {
            BackupCheck("Aparência, leitor e notificações", optSettings) { optSettings = it }
            BackupCheck("Perfil local (nome, apelido, bio)", optProfile) { optProfile = it }
            BackupCheck("Favoritas", optFavorites) { optFavorites = it }
            BackupCheck("Autores que sigo", optFollowed) { optFollowed = it }
            BackupCheck("Fontes personalizadas", optFonts) { optFonts = it }
        }
        Text("Histórias autorais", color = PrimaryText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        if (authored.isEmpty()) {
            Text("Você ainda não tem histórias autorais (editáveis).", color = SecondaryText, fontSize = 13.sp)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { selectedStories.clear(); selectedStories.addAll(authored.map { it.id }) }) { Text("Marcar todas", color = Accent, fontSize = 12.sp) }
                OutlinedButton(onClick = { selectedStories.clear() }) { Text("Desmarcar", color = Accent, fontSize = 12.sp) }
            }
            BackupCard {
                authored.forEach { s ->
                    BackupCheck(s.title.ifBlank { "(sem título)" }, s.id in selectedStories) { on ->
                        if (on) { if (s.id !in selectedStories) selectedStories.add(s.id) } else selectedStories.remove(s.id)
                    }
                }
            }
            if (selectedStories.isNotEmpty()) {
                OutlinedTextField(
                    value = password, onValueChange = { password = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Senha das histórias (mín. $LYR_MIN_PASSWORD_LENGTH caracteres)") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                )
                OutlinedTextField(
                    value = password2, onValueChange = { password2 = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Repita a senha") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                )
                if (password2.isNotEmpty() && password != password2) Text("As senhas não são iguais.", color = DangerColor, fontSize = 12.sp)
            }
        }
        val anything = optSettings || optProfile || optFavorites || optFollowed || optFonts || selectedStories.isNotEmpty()
        Button(
            onClick = {
                val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.US).format(java.util.Date())
                createLauncher.launch("lyron_backup_$stamp.zip")
            },
            enabled = !busy && anything && passwordOk,
            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "Trabalhando…" else "Criar backup (.zip)") }

        Text("Restaurar", color = PrimaryText, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
        Text(
            "Histórias restauradas voltam como autorais; as que já existem na biblioteca (mesmo id) são substituídas. " +
                "O histórico de leitura e as estatísticas não fazem parte do backup.",
            color = SecondaryText, fontSize = 12.sp
        )
        OutlinedButton(onClick = { openLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text("Escolher backup para restaurar", color = Accent)
        }
        if (busy) CircularProgressIndicator(Modifier.padding(4.dp), color = Accent, strokeWidth = 2.dp)
        message?.let { Text(it, color = if (it.startsWith("Não foi")) DangerColor else SuccessColor, fontSize = 13.sp) }
    }

    val manifest = pendingManifest
    val file = pendingFile
    if (manifest != null && file != null) {
        RestoreDialog(
            manifest = manifest,
            onDismiss = { file.delete(); pendingFile = null; pendingManifest = null },
            onRestore = { choice ->
                scope.launch {
                    busy = true
                    try {
                        val restored = withContext(Dispatchers.IO) { restoreBackup(context, file, manifest, choice) }
                        if (choice.appSettings || choice.profile || choice.favorites || choice.fonts || choice.followed) onSettingsRestored()
                        if (restored.isNotEmpty()) onStoriesRestored(restored)
                        message = "Backup restaurado (${restored.size} história(s))."
                        file.delete(); pendingFile = null; pendingManifest = null
                    } catch (e: LyrPasswordException) {
                        message = "Não foi possível restaurar: ${e.message}"
                    } catch (e: Exception) {
                        message = "Não foi possível restaurar: ${e.message ?: "erro"}"
                        file.delete(); pendingFile = null; pendingManifest = null
                    } finally {
                        busy = false
                    }
                }
            }
        )
    }
}

@Composable
private fun RestoreDialog(manifest: BackupManifest, onDismiss: () -> Unit, onRestore: (RestoreChoice) -> Unit) {
    var s by remember { mutableStateOf(manifest.hasAppSettings) }
    var p by remember { mutableStateOf(manifest.hasProfile) }
    var f by remember { mutableStateOf(manifest.hasFavorites) }
    var fo by remember { mutableStateOf(manifest.hasFollowed) }
    var fn by remember { mutableStateOf(manifest.hasFonts) }
    val chosen = remember { mutableStateListOf<String>().apply { addAll(manifest.stories.map { it.id }) } }
    var password by remember { mutableStateOf("") }
    val date = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale("pt", "BR")).format(java.util.Date(manifest.createdAt))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Restaurar backup") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Criado em $date (app ${manifest.appVersion})", color = SecondaryText, fontSize = 12.sp)
                if (manifest.hasAppSettings) BackupCheck("Aparência, leitor e notificações", s) { s = it }
                if (manifest.hasProfile) BackupCheck("Perfil local", p) { p = it }
                if (manifest.hasFavorites) BackupCheck("Favoritas", f) { f = it }
                if (manifest.hasFollowed) BackupCheck("Autores que sigo", fo) { fo = it }
                if (manifest.hasFonts) BackupCheck("Fontes personalizadas", fn) { fn = it }
                manifest.stories.forEach { st ->
                    BackupCheck(st.title.ifBlank { "(sem título)" }, st.id in chosen) { on -> if (on) chosen.add(st.id) else chosen.remove(st.id) }
                }
                if (chosen.isNotEmpty()) {
                    OutlinedTextField(
                        value = password, onValueChange = { password = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        label = { Text("Senha das histórias") }, visualTransformation = PasswordVisualTransformation()
                    )
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
        confirmButton = {
            TextButton(
                enabled = chosen.isEmpty() || password.isNotEmpty(),
                onClick = { onRestore(RestoreChoice(s, p, f, fo, fn, chosen.toSet(), password)) }
            ) { Text("Restaurar", color = Accent) }
        },
        containerColor = CardColor, titleContentColor = PrimaryText, textContentColor = SecondaryText
    )
}

@Composable
private fun BackupCard(content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = CardColor), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 4.dp, horizontal = 8.dp)) { content() }
    }
}

@Composable
private fun BackupCheck(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Checkbox(checked = checked, onCheckedChange = onChange, colors = CheckboxDefaults.colors(checkedColor = Accent, checkmarkColor = OnAccent))
        Text(label, color = PrimaryText, fontSize = 14.sp, modifier = Modifier.weight(1f))
    }
}
