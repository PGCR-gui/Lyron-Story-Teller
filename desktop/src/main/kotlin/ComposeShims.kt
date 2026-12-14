package androidx.compose.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import gui.pgcr.storyteller.desktopResourcePath

// ---------------------------------------------------------------------------
// Compatibilidade: o código compartilhado chama painterResource(R.drawable.x) como no Android.
// No Compose para desktop essa versão (com Int) não existe, então ela é fornecida aqui, no mesmo pacote,
// para os imports `androidx.compose.ui.res.painterResource` do código compartilhado continuarem valendo.
// ---------------------------------------------------------------------------

private val resourceLoader: ClassLoader = object {}.javaClass.classLoader

@Composable
fun painterResource(id: Int): Painter {
    val path = desktopResourcePath(id) ?: error("Recurso $id não está em DesktopResources.kt")
    return remember(id) {
        val stream = resourceLoader.getResourceAsStream(path) ?: error("Recurso não encontrado no classpath: $path")
        BitmapPainter(stream.use { loadImageBitmap(it) })
    }
}
