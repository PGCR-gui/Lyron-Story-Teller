package androidx.compose.ui.text.font

import gui.pgcr.storyteller.desktopResourcePath
import java.io.File

// ---------------------------------------------------------------------------
// Compatibilidade: Font(R.font.x) e Font(arquivo) existem no Android mas não no desktop.
// Aqui elas são fornecidas, no mesmo pacote, apoiadas nas versões do desktop (androidx.compose.ui.text.platform).
// ---------------------------------------------------------------------------

private val fontLoader: ClassLoader = object {}.javaClass.classLoader

fun Font(resId: Int, weight: FontWeight = FontWeight.Normal, style: FontStyle = FontStyle.Normal): Font {
    val path = desktopResourcePath(resId) ?: error("Fonte $resId não está em DesktopResources.kt")
    val bytes = fontLoader.getResourceAsStream(path)?.use { it.readBytes() }
        ?: error("Fonte não encontrada no classpath: $path")
    return androidx.compose.ui.text.platform.Font(identity = path, data = bytes, weight = weight, style = style)
}

fun Font(file: File, weight: FontWeight = FontWeight.Normal, style: FontStyle = FontStyle.Normal): Font =
    androidx.compose.ui.text.platform.Font(file = file, weight = weight, style = style)
