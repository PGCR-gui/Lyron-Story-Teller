package gui.pgcr.storyteller

import androidx.compose.ui.graphics.ImageBitmap
import android.net.Uri
import java.io.File
import java.io.InputStream
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.ui.unit.em
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun retainImageReadPermission(context: PlatformContext, uri: PlatformUri): Boolean {
    return context.retainReadAccess(uri)
}

private fun openStoredImageStream(context: PlatformContext, uri: PlatformUri): InputStream? {
    if (uri.scheme.equals("file", ignoreCase = true)) {
        val path = uri.path ?: return null
        return File(path).takeIf { it.isFile }?.inputStream()
    }
    return context.openInput(uri)
}

/**
 * Imagens já decodificadas ficam em memória. Sem isso, toda vez que uma página era recomposta em outro lugar da tela
 * (ao começar a virar a página, por exemplo), a imagem do capítulo voltava ao marcador de carregamento até ser
 * decodificada de novo, e piscava.
 */
private val storedImageMemory = LruMemoryCache<String, ImageBitmap>(48 * 1024 * 1024) { it.byteSize() }

private fun storedImageKey(uri: String, maxDimension: Int) = "$uri@$maxDimension"

/** Mesma coisa que [decodeStoredImage], mas passando pelo cache em memória. */
internal fun decodeStoredImageCached(context: PlatformContext, uriString: String, maxDimension: Int): ImageBitmap? {
    val key = storedImageKey(uriString, maxDimension)
    storedImageMemory.get(key)?.let { return it }
    return decodeStoredImage(context, uriString, maxDimension)?.also { storedImageMemory.put(key, it) }
}

internal fun decodeStoredImage(context: PlatformContext, uriString: String, maxDimension: Int = 1600): ImageBitmap? {
    return try {
        val uri = parsePlatformUri(uriString)
        decodeImageStream({ openStoredImageStream(context, uri) }, maxDimension)
    } catch (_: Exception) {
        null
    }
}

@Composable
internal fun RemoteCoverImage(
    coverPath: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    /** Ex.: updatedAt da história; entra na chave do cache para uma capa trocada não ficar velha. */
    version: String? = null,
    /** Maior lado decodificado: miniaturas usam valores menores (menos memória), a capa dos detalhes usa o padrão. */
    maxDimension: Int = 1024
) {
    val context = LocalPlatformContext.current
    val bitmap by produceState<ImageBitmap?>(initialValue = peekCoverBitmap(coverPath, version, maxDimension), coverPath, version, maxDimension) {
        if (value != null) return@produceState
        // memória → disco → rede (veja OfflineCache.kt); funciona sem internet depois da 1ª vez.
        value = if (coverPath.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            runCatching { loadCoverBitmap(context, coverPath, version, maxDimension) }.getOrNull()
        }
    }
    if (bitmap != null) {
        Image(bitmap = bitmap!!, contentDescription = null, modifier = modifier, contentScale = contentScale)
    } else {
        DefaultCoverPlaceholder(modifier)
    }
}

@Composable
internal fun StoredImage(
    uri: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    maxDimension: Int = 1400
) {
    val context = LocalPlatformContext.current
    val bitmap by produceState<ImageBitmap?>(
        initialValue = storedImageMemory.get(storedImageKey(uri, maxDimension)),
        uri, maxDimension
    ) {
        if (value == null) value = withContext(Dispatchers.IO) { decodeStoredImageCached(context, uri, maxDimension) }
    }
    val loaded = bitmap
    if (loaded != null) {
        Image(bitmap = loaded, contentDescription = null, modifier = modifier, contentScale = contentScale)
    } else {
        Box(
            modifier = modifier.background(SurfaceAlt, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) { Text("▧", color = Accent, fontSize = 28.sp) }
    }
}

/** Foto de perfil quadrada (corte central), 512 px no máximo, em JPEG — leve para subir ao bucket. */
internal fun avatarJpegBytes(context: PlatformContext, uriString: String): ByteArray? {
    val source = decodeStoredImage(context, uriString, 512) ?: return null
    return source.toSquareJpegBytes()
}

/** Pasta da foto de perfil do próprio usuário (armazenamento privado do app). */
private fun ownAvatarDir(context: PlatformContext): File = File(context.appFilesDir(), "avatars").apply { mkdirs() }

/**
 * Guarda a foto de perfil DO USUÁRIO no armazenamento privado e devolve a Uri (nome novo a cada vez).
 * Não apaga mais nada aqui: o arquivo em uso só é removido por [pruneOwnAvatars], depois que o
 * perfil já aponta para o arquivo novo. Antes, esta função limpava a pasta inteira e, como o perfil
 * de autor também a usava, abrir qualquer perfil apagava a foto do próprio usuário.
 */
internal fun storeAvatarLocally(context: PlatformContext, bytes: ByteArray): String {
    val file = File(ownAvatarDir(context), "avatar_${System.currentTimeMillis()}.jpg")
    file.writeBytes(bytes)
    return platformUriFromFile(file).toString()
}

/** Remove fotos antigas do usuário, mantendo só a que o perfil usa agora ([keepUri]). */
internal fun pruneOwnAvatars(context: PlatformContext, keepUri: String?) {
    runCatching {
        ownAvatarDir(context).listFiles()?.forEach { f ->
            if (platformUriFromFile(f).toString() != keepUri) f.delete()
        }
    }
}

/**
 * Foto de OUTRO autor: fica no cache (o sistema pode limpar), com um arquivo por caminho do bucket,
 * sem mexer na foto do usuário.
 */
internal fun storeAuthorAvatarCached(context: PlatformContext, remotePath: String, bytes: ByteArray): String {
    val dir = File(context.appCacheDir(), "author_avatars").apply { mkdirs() }
    val file = File(dir, "a_${remotePath.hashCode().toUInt().toString(16)}.jpg")
    file.writeBytes(bytes)
    return platformUriFromFile(file).toString()
}

/** Se a foto desse caminho do bucket já estiver no cache, devolve a Uri local; senão null. */
internal fun cachedAuthorAvatarUri(context: PlatformContext, remotePath: String): String? {
    val dir = File(context.appCacheDir(), "author_avatars")
    val file = File(dir, "a_${remotePath.hashCode().toUInt().toString(16)}.jpg")
    return if (file.isFile && file.length() > 0L) platformUriFromFile(file).toString() else null
}

/** Copia a foto escolhida na galeria para o armazenamento privado (quadrada, 512 px, JPEG). */
internal fun importPickedAvatar(context: PlatformContext, pickedUri: String): String? {
    val bytes = avatarJpegBytes(context, pickedUri) ?: return null
    return runCatching {
        val file = File(ownAvatarDir(context), "avatar_${System.currentTimeMillis()}.jpg")
        file.writeBytes(bytes)
        platformUriFromFile(file).toString()
    }.getOrNull()
}

/** true se a imagem ainda pode ser lida (arquivo existe / permissão da Uri continua valendo). */
internal fun isImageReadable(context: PlatformContext, uriString: String): Boolean {
    return runCatching {
        context.openInput(parsePlatformUri(uriString))?.use { true } ?: false
    }.getOrDefault(false)
}
