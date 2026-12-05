package gui.pgcr.storyteller

import android.content.Context
import android.net.Uri
import android.util.Base64
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.Charset
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

// ---------------------------------------------------------------------------
// Importação / exportação de EPUB ↔ Story (somente leitura na importação)
// ---------------------------------------------------------------------------

private const val MAX_EPUB_FILE_BYTES = 80L * 1024 * 1024
private const val MAX_EPUB_ENTRY_BYTES = 12L * 1024 * 1024
private const val MAX_EPUB_CHAPTERS = 500
private const val MAX_EPUB_CHAPTER_CHARS = 400_000
private const val MAX_EPUB_TOTAL_TEXT_CHARS = 2_500_000
private const val MAX_EPUB_ENTRIES = 4_000
private const val MAX_EPUB_CHAPTER_IMAGES = 40
private const val MAX_EPUB_TOTAL_IMAGES = 200
private const val MAX_EPUB_IMAGE_BYTES = 12L * 1024 * 1024
private const val MAX_EPUB_TOTAL_IMAGE_BYTES = 48L * 1024 * 1024

/**
 * Importa um arquivo .epub como história somente leitura.
 * Extrai título, autor, descrição, capa, capítulos (texto + imagens) e títulos do TOC quando possível.
 */
internal fun importStoryFromEpub(context: Context, uri: Uri): Story {
    val stagingDir = File(context.cacheDir, "epub_import_${UUID.randomUUID()}").apply { mkdirs() }
    val importedFiles = mutableListOf<File>()
    try {
        val epubFile = File(stagingDir, "book.epub")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(epubFile).use { output ->
                copyStreamBounded(input, output, MAX_EPUB_FILE_BYTES)
            }
        } ?: throw IllegalArgumentException("Não foi possível abrir o arquivo selecionado.")

        val entries = readZipEntries(epubFile)
        require(entries.size > 0) { "O arquivo EPUB está vazio ou inválido." }

        val containerXml = entries.entryBytes("META-INF/container.xml")
            ?: throw IllegalArgumentException("EPUB sem META-INF/container.xml (arquivo inválido).")
        val opfPath = parseContainerRootfile(containerXml)
            ?: throw IllegalArgumentException("Não foi possível localizar o conteúdo do EPUB (OPF).")

        val opfBytes = entries.entryBytes(opfPath)
            ?: throw IllegalArgumentException("Arquivo de conteúdo do EPUB não encontrado: $opfPath")
        val opfDir = opfPath.substringBeforeLast('/', missingDelimiterValue = "").let {
            if (it.isEmpty()) "" else "$it/"
        }
        val opf = parseOpf(opfBytes)

        // Títulos do índice (NCX ou nav.xhtml)
        val tocTitles = parseTocTitles(entries, opf, opfDir)

        val mediaDir = File(context.filesDir, "lyr_story_media").apply { mkdirs() }
        var totalImages = 0
        var totalImageBytes = 0L

        fun storeImageBytes(bytes: ByteArray, hintPath: String): String? {
            if (bytes.isEmpty() || !isLikelyImage(hintPath, bytes)) return null
            if (bytes.size > MAX_EPUB_IMAGE_BYTES) return null
            if (totalImages >= MAX_EPUB_TOTAL_IMAGES || totalImageBytes + bytes.size > MAX_EPUB_TOTAL_IMAGE_BYTES) return null
            val permanent = File(mediaDir, "${UUID.randomUUID()}.img")
            permanent.writeBytes(bytes)
            importedFiles.add(permanent)
            totalImages++
            totalImageBytes += bytes.size
            return Uri.fromFile(permanent).toString()
        }

        var coverUri: String? = null
        if (!opf.coverHref.isNullOrBlank()) {
            val coverPath = resolveEpubPath(opfDir, opf.coverHref)
            val coverBytes = entries.entryBytes(coverPath)
            if (coverBytes != null) {
                coverUri = storeImageBytes(coverBytes, coverPath)
            }
        }

        var totalText = 0
        val chapters = ArrayList<Chapter>(minOf(opf.spine.size, MAX_EPUB_CHAPTERS))
        for (itemId in opf.spine) {
            if (chapters.size >= MAX_EPUB_CHAPTERS) break
            val href = opf.manifest[itemId] ?: continue
            val mediaType = opf.manifestTypes[itemId].orEmpty().lowercase()
            if (mediaType.isNotEmpty() &&
                !mediaType.contains("html") &&
                !mediaType.contains("xml") &&
                mediaType != "text/plain"
            ) continue

            val chapterPath = resolveEpubPath(opfDir, href)
            val raw = entries.entryBytes(chapterPath) ?: continue
            if (raw.isEmpty()) continue

            val charset = detectCharset(raw, mediaType)
            val html = String(raw, charset)
            val chapterBase = chapterPath.substringBeforeLast('/', missingDelimiterValue = "").let {
                if (it.isEmpty()) "" else "$it/"
            }
            val fromToc = tocTitles[itemId]
                ?: tocTitles[href]
                ?: tocTitles[chapterPath]
                ?: tocTitles.entries.firstOrNull { (k, _) ->
                    k.equals(href, true) || k.endsWith("/$href") || chapterPath.endsWith(k)
                }?.value

            val sections = splitHtmlIntoChapterSections(html)
            for (section in sections) {
                if (chapters.size >= MAX_EPUB_CHAPTERS) break
                val content = htmlToChapterContent(section.html, chapterBase, entries, ::storeImageBytes)
                if (content.body.isBlank() && content.images.isEmpty()) continue

                val body = content.body.take(MAX_EPUB_CHAPTER_CHARS)
                totalText += body.length
                require(totalText <= MAX_EPUB_TOTAL_TEXT_CHARS) {
                    "O texto deste EPUB ultrapassa o limite suportado pelo app."
                }
                val chapterTitle = section.title
                    ?.takeIf { it.isNotBlank() }
                    ?: content.title
                    ?.takeIf { it.isNotBlank() }
                    ?: (if (sections.size == 1) fromToc?.takeIf { it.isNotBlank() } else null)
                    ?: "Capítulo ${chapters.size + 1}"
                val spans = content.spans.mapNotNull { span ->
                    val start = span.start.coerceIn(0, body.length)
                    val end = span.end.coerceIn(start, body.length)
                    if (start < end) span.copy(start = start, end = end) else null
                }

                chapters.add(
                    Chapter(
                        title = chapterTitle.trim().take(200),
                        body = body,
                        spans = spans,
                        paragraphs = emptyList(),
                        id = UUID.randomUUID().toString(),
                        images = content.images.map { it.copy(position = it.position.coerceIn(0, body.length)) }
                    )
                )
            }
        }

        require(chapters.isNotEmpty()) {
            "Não foi possível extrair capítulos deste EPUB. O arquivo pode usar um formato não suportado."
        }

        val title = opf.title.ifBlank {
            displayNameOf(context, uri).substringBeforeLast('.').ifBlank { "Livro importado" }
        }
        val author = opf.creator.ifBlank { "Autor desconhecido" }
        val description = opf.description.take(4_000)

        return Story(
            title = title.take(300),
            author = author.take(200),
            genres = emptyList(),
            description = description,
            rating = "Livre",
            chapters = chapters,
            coverImageUri = coverUri,
            tags = emptyList(),
            classifications = emptyList(),
            contentWarnings = defaultContentWarningFor("Livre"),
            status = STATUS_COMPLETE,
            editable = false,
            curiosities = "",
            id = UUID.randomUUID().toString()
        )
    } catch (error: Throwable) {
        importedFiles.forEach { runCatching { it.delete() } }
        throw error
    } finally {
        stagingDir.deleteRecursively()
    }
}

internal fun cleanupInterruptedEpubImports(context: Context) {
    context.cacheDir.listFiles()
        ?.filter { it.isDirectory && it.name.startsWith("epub_import_") }
        ?.forEach { it.deleteRecursively() }
}

internal fun epubFileName(title: String): String {
    val safe = title.trim()
        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        .replace(Regex("\\s+"), " ")
        .take(80)
        .ifBlank { "historia" }
    return "$safe.epub"
}

/**
 * Exporta uma Story para EPUB 2 compatível (texto + capa + imagens de capítulo).
 * Formatação rica vira HTML simples (negrito/itálico/títulos).
 */
internal fun exportStoryToEpub(context: Context, story: Story, output: OutputStream) {
    require(story.chapters.isNotEmpty()) { "A história precisa de ao menos um capítulo." }
    require(story.chapters.size <= MAX_EPUB_CHAPTERS) { "Muitos capítulos para exportar em EPUB." }

    val bookId = "urn:uuid:${UUID.randomUUID()}"
    val title = story.title.ifBlank { "História" }
    val author = story.author.ifBlank { "Autor" }
    val description = story.description

    data class PackedImage(val href: String, val mediaType: String, val bytes: ByteArray)

    val images = LinkedHashMap<String, PackedImage>() // key = original uri or synthetic

    fun packImage(uriString: String?, preferredName: String): String? {
        if (uriString.isNullOrBlank()) return null
        images[uriString]?.let { return it.href }
        val bytes = readUriBytes(context, uriString) ?: return null
        if (bytes.isEmpty() || bytes.size > MAX_EPUB_IMAGE_BYTES) return null
        val mediaType = guessImageMediaType(bytes, uriString)
        if (mediaType == null) return null
        val ext = when (mediaType) {
            "image/png" -> "png"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            else -> "jpg"
        }
        val href = "images/${preferredName}.$ext"
        images[uriString] = PackedImage(href, mediaType, bytes)
        return href
    }

    val coverHref = packImage(story.coverImageUri, "cover")

    val chapterHtml = ArrayList<Pair<String, String>>() // href to xhtml
    val chapterTitles = ArrayList<String>()
    story.chapters.forEachIndexed { index, chapter ->
        val href = "text/chap_${index + 1}.xhtml"
        val imgHrefs = ArrayList<Pair<Int, String>>() // position to href
        chapter.images.take(MAX_EPUB_CHAPTER_IMAGES).forEachIndexed { imgIndex, img ->
            val packed = packImage(img.uri, "ch${index + 1}_$imgIndex") ?: return@forEachIndexed
            imgHrefs.add(img.position.coerceIn(0, chapter.body.length) to packed)
        }
        val xhtml = chapterToXhtml(chapter, title, imgHrefs)
        chapterHtml.add(href to xhtml)
        chapterTitles.add(chapter.title.ifBlank { "Capítulo ${index + 1}" })
    }

    ZipOutputStream(output).use { zip ->
        // mimetype must be first, stored (no compression)
        val mimeBytes = "application/epub+zip".toByteArray(Charsets.US_ASCII)
        val mimeEntry = ZipEntry("mimetype").apply {
            method = ZipEntry.STORED
            size = mimeBytes.size.toLong()
            compressedSize = mimeBytes.size.toLong()
            crc = CRC32().also { it.update(mimeBytes) }.value
        }
        zip.putNextEntry(mimeEntry)
        zip.write(mimeBytes)
        zip.closeEntry()

        fun putText(path: String, content: String) {
            zip.putNextEntry(ZipEntry(path))
            zip.write(content.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }

        putText(
            "META-INF/container.xml",
            """<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles>
    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
  </rootfiles>
</container>
"""
        )

        // OPF
        val manifestItems = StringBuilder()
        val spineItems = StringBuilder()
        manifestItems.appendLine("""    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>""")
        if (coverHref != null) {
            val cover = images.values.first { it.href == coverHref }
            manifestItems.appendLine(
                """    <item id="cover-image" href="${escapeXml(coverHref)}" media-type="${cover.mediaType}" properties="cover-image"/>"""
            )
        }
        images.values.filter { it.href != coverHref }.forEachIndexed { i, img ->
            manifestItems.appendLine(
                """    <item id="img_$i" href="${escapeXml(img.href)}" media-type="${img.mediaType}"/>"""
            )
        }
        chapterHtml.forEachIndexed { i, (href, _) ->
            val id = "chap_${i + 1}"
            manifestItems.appendLine(
                """    <item id="$id" href="${escapeXml(href)}" media-type="application/xhtml+xml"/>"""
            )
            spineItems.appendLine("""    <itemref idref="$id"/>""")
        }

        val metaCover = if (coverHref != null) """    <meta name="cover" content="cover-image"/>""" else ""
        val descXml = if (description.isNotBlank()) {
            """    <dc:description>${escapeXml(description)}</dc:description>"""
        } else ""

        putText(
            "OEBPS/content.opf",
            """<?xml version="1.0" encoding="UTF-8"?>
<package xmlns="http://www.idpf.org/2007/opf" unique-identifier="BookId" version="2.0">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:opf="http://www.idpf.org/2007/opf">
    <dc:title>${escapeXml(title)}</dc:title>
    <dc:creator opf:role="aut">${escapeXml(author)}</dc:creator>
    <dc:language>pt</dc:language>
    <dc:identifier id="BookId">${escapeXml(bookId)}</dc:identifier>
$descXml
$metaCover
  </metadata>
  <manifest>
$manifestItems  </manifest>
  <spine toc="ncx">
$spineItems  </spine>
</package>
"""
        )

        // NCX
        val navPoints = chapterTitles.mapIndexed { i, t ->
            """    <navPoint id="nav_${i + 1}" playOrder="${i + 1}">
      <navLabel><text>${escapeXml(t)}</text></navLabel>
      <content src="${escapeXml(chapterHtml[i].first)}"/>
    </navPoint>"""
        }.joinToString("\n")

        putText(
            "OEBPS/toc.ncx",
            """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE ncx PUBLIC "-//NISO//DTD ncx 2005-1//EN" "http://www.daisy.org/z3986/2005/ncx-2005-1.dtd">
<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
  <head>
    <meta name="dtb:uid" content="${escapeXml(bookId)}"/>
    <meta name="dtb:depth" content="1"/>
    <meta name="dtb:totalPageCount" content="0"/>
    <meta name="dtb:maxPageNumber" content="0"/>
  </head>
  <docTitle><text>${escapeXml(title)}</text></docTitle>
  <navMap>
$navPoints
  </navMap>
</ncx>
"""
        )

        chapterHtml.forEach { (href, xhtml) ->
            putText("OEBPS/$href", xhtml)
        }

        images.values.forEach { img ->
            zip.putNextEntry(ZipEntry("OEBPS/${img.href}"))
            zip.write(img.bytes)
            zip.closeEntry()
        }
    }
}

// ---------------------------------------------------------------------------
// ZIP helpers
// ---------------------------------------------------------------------------

private class EpubZipEntries(private val map: Map<String, ByteArray>) {
    val size: Int get() = map.size
    fun entryBytes(path: String): ByteArray? {
        val normalized = normalizeZipPath(path)
        map[normalized]?.let { return it }
        val decoded = normalizeZipPath(Uri.decode(normalized))
        map[decoded]?.let { return it }
        map.entries.firstOrNull {
            it.key.equals(normalized, ignoreCase = true) || it.key.equals(decoded, ignoreCase = true)
        }?.let { return it.value }
        return null
    }
}

private fun readZipEntries(epubFile: File): EpubZipEntries {
    val map = LinkedHashMap<String, ByteArray>()
    var total = 0L
    ZipInputStream(FileInputStream(epubFile)).use { zip ->
        var count = 0
        while (true) {
            val entry = zip.nextEntry ?: break
            count++
            require(count <= MAX_EPUB_ENTRIES) { "O EPUB contém arquivos demais." }
            if (entry.isDirectory) {
                zip.closeEntry()
                continue
            }
            val name = normalizeZipPath(entry.name)
            if (name.isEmpty() || name.contains("..")) {
                zip.closeEntry()
                continue
            }
            val bytes = readStreamBounded(zip, MAX_EPUB_ENTRY_BYTES)
            total += bytes.size
            require(total <= MAX_EPUB_FILE_BYTES) { "O EPUB ultrapassa o limite de tamanho suportado." }
            if (!map.containsKey(name)) map[name] = bytes
            zip.closeEntry()
        }
    }
    return EpubZipEntries(map)
}

private fun normalizeZipPath(path: String): String =
    path.trim().removePrefix("/").replace('\\', '/')

private fun resolveEpubPath(baseDir: String, href: String): String {
    val clean = Uri.decode(decodeXmlEntities(href.substringBefore('#').substringBefore('?').trim()))
    if (clean.startsWith("/")) return normalizeZipPath(clean)
    val combined = if (baseDir.isEmpty()) clean else "$baseDir$clean"
    return normalizeZipPath(collapseDotSegments(combined))
}

/** Lê uma imagem local do ZIP ou uma imagem inline data URI, sem ultrapassar os limites do importador. */
private fun imageBytesForReference(
    source: String,
    chapterBase: String,
    entries: EpubZipEntries
): Pair<ByteArray, String>? {
    val clean = decodeXmlEntities(source.trim())
    if (clean.startsWith("data:", ignoreCase = true)) {
        val comma = clean.indexOf(',')
        if (comma < 0) return null
        val metadata = clean.substring(5, comma)
        if (!metadata.substringBefore(';').startsWith("image/", ignoreCase = true) ||
            metadata.startsWith("image/svg", ignoreCase = true)
        ) return null
        val payload = clean.substring(comma + 1)
        val bytes = if (metadata.contains(";base64", ignoreCase = true)) {
            runCatching { Base64.decode(payload, Base64.DEFAULT) }.getOrNull() ?: return null
        } else {
            decodeDataUriPayload(payload) ?: return null
        }
        if (bytes.isEmpty() || bytes.size > MAX_EPUB_IMAGE_BYTES) return null
        val extension = when (metadata.substringBefore(';').lowercase()) {
            "image/png" -> "png"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            "image/bmp" -> "bmp"
            else -> "jpg"
        }
        return bytes to "inline.$extension"
    }
    if (clean.startsWith("http://", true) || clean.startsWith("https://", true) || clean.startsWith("//")) return null
    val path = resolveEpubPath(chapterBase, clean)
    val bytes = entries.entryBytes(path) ?: return null
    if (bytes.size > MAX_EPUB_IMAGE_BYTES) return null
    return bytes to path
}

/** Decodifica escapes percentuais sem converter octetos binários em texto UTF-8. */
private fun decodeDataUriPayload(payload: String): ByteArray? {
    val output = java.io.ByteArrayOutputStream(payload.length)
    var index = 0
    while (index < payload.length) {
        if (payload[index] == '%') {
            if (index + 2 >= payload.length) return null
            val byte = payload.substring(index + 1, index + 3).toIntOrNull(16) ?: return null
            output.write(byte)
            index += 3
        } else {
            val codePoint = payload.codePointAt(index)
            output.write(String(Character.toChars(codePoint)).toByteArray(Charsets.UTF_8))
            index += Character.charCount(codePoint)
        }
    }
    return output.toByteArray()
}

private fun collapseDotSegments(path: String): String {
    val parts = path.split('/')
    val stack = ArrayList<String>()
    for (part in parts) {
        when (part) {
            "", "." -> Unit
            ".." -> if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
            else -> stack.add(part)
        }
    }
    return stack.joinToString("/")
}

private fun copyStreamBounded(input: InputStream, output: OutputStream, maxBytes: Long): Long {
    val buffer = ByteArray(16 * 1024)
    var total = 0L
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        total += n
        require(total <= maxBytes) { "O arquivo ultrapassa o limite suportado pelo app." }
        output.write(buffer, 0, n)
    }
    return total
}

private fun readStreamBounded(input: InputStream, maxBytes: Long): ByteArray {
    val buffer = ByteArray(16 * 1024)
    val out = java.io.ByteArrayOutputStream()
    var total = 0L
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        total += n
        require(total <= maxBytes) { "Um arquivo interno do EPUB ultrapassa o limite suportado." }
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}

private fun readUriBytes(context: Context, uriString: String): ByteArray? {
    return runCatching {
        val uri = Uri.parse(uriString)
        when (uri.scheme) {
            "file" -> {
                val path = uri.path ?: return null
                val file = File(path)
                if (!file.isFile || file.length() > MAX_EPUB_IMAGE_BYTES) return null
                file.readBytes()
            }
            "content" -> context.contentResolver.openInputStream(uri)?.use {
                readStreamBounded(it, MAX_EPUB_IMAGE_BYTES)
            }
            else -> null
        }
    }.getOrNull()
}

// ---------------------------------------------------------------------------
// OPF / container / TOC
// ---------------------------------------------------------------------------

private data class OpfData(
    val title: String,
    val creator: String,
    val description: String,
    val coverHref: String?,
    val manifest: Map<String, String>,
    val manifestTypes: Map<String, String>,
    val spine: List<String>,
    val tocHref: String?
)

private fun parseContainerRootfile(xml: ByteArray): String? {
    val parser = Xml.newPullParser()
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
    parser.setInput(ByteArrayInputStream(xml), null)
    var event = parser.eventType
    while (event != XmlPullParser.END_DOCUMENT) {
        if (event == XmlPullParser.START_TAG) {
            val local = parser.name?.lowercase().orEmpty()
            if (local == "rootfile") {
                val fullPath = parser.getAttributeValue(null, "full-path")
                    ?: attributeIgnoreNs(parser, "full-path")
                if (!fullPath.isNullOrBlank()) return normalizeZipPath(fullPath)
            }
        }
        event = parser.next()
    }
    return null
}

private fun parseOpf(xml: ByteArray): OpfData {
    val parser = Xml.newPullParser()
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
    parser.setInput(ByteArrayInputStream(xml), null)

    var title = ""
    var creator = ""
    var description = ""
    var coverId: String? = null
    val manifest = LinkedHashMap<String, String>()
    val manifestTypes = LinkedHashMap<String, String>()
    val spine = ArrayList<String>()
    var tocHref: String? = null
    var ncxId: String? = null

    var event = parser.eventType
    var inMetadata = false
    var inManifest = false
    var inSpine = false
    var textBuf = StringBuilder()

    while (event != XmlPullParser.END_DOCUMENT) {
        when (event) {
            XmlPullParser.START_TAG -> {
                val local = parser.name?.lowercase().orEmpty()
                textBuf = StringBuilder()
                when {
                    local == "metadata" -> inMetadata = true
                    local == "manifest" -> inManifest = true
                    local == "spine" -> {
                        inSpine = true
                        ncxId = parser.getAttributeValue(null, "toc")
                            ?: attributeIgnoreNs(parser, "toc")
                    }
                    inMetadata && local == "meta" -> {
                        val name = (parser.getAttributeValue(null, "name")
                            ?: attributeIgnoreNs(parser, "name")).orEmpty().lowercase()
                        val content = parser.getAttributeValue(null, "content")
                            ?: attributeIgnoreNs(parser, "content")
                        if (name == "cover" && !content.isNullOrBlank()) coverId = content
                    }
                    inManifest && local == "item" -> {
                        val id = parser.getAttributeValue(null, "id")
                            ?: attributeIgnoreNs(parser, "id")
                        val href = parser.getAttributeValue(null, "href")
                            ?: attributeIgnoreNs(parser, "href")
                        val mediaType = parser.getAttributeValue(null, "media-type")
                            ?: attributeIgnoreNs(parser, "media-type")
                        val properties = (parser.getAttributeValue(null, "properties")
                            ?: attributeIgnoreNs(parser, "properties")).orEmpty().lowercase()
                        if (!id.isNullOrBlank() && !href.isNullOrBlank()) {
                            manifest[id] = href
                            if (!mediaType.isNullOrBlank()) manifestTypes[id] = mediaType
                            if (properties.contains("cover-image")) coverId = id
                            if (properties.contains("nav") ||
                                mediaType.equals("application/x-dtbncx+xml", true)
                            ) {
                                tocHref = href
                            }
                        }
                    }
                    inSpine && local == "itemref" -> {
                        val idref = parser.getAttributeValue(null, "idref")
                            ?: attributeIgnoreNs(parser, "idref")
                        val linear = (parser.getAttributeValue(null, "linear")
                            ?: attributeIgnoreNs(parser, "linear"))?.lowercase()
                        if (!idref.isNullOrBlank() && linear != "no") spine.add(idref)
                    }
                }
            }
            XmlPullParser.TEXT, XmlPullParser.CDSECT -> textBuf.append(parser.text)
            XmlPullParser.END_TAG -> {
                val local = parser.name?.lowercase().orEmpty()
                val text = textBuf.toString().trim()
                when {
                    local == "metadata" -> inMetadata = false
                    local == "manifest" -> inManifest = false
                    local == "spine" -> inSpine = false
                    inMetadata && local == "title" && title.isEmpty() && text.isNotEmpty() -> title = text
                    inMetadata && local == "creator" && creator.isEmpty() && text.isNotEmpty() -> creator = text
                    inMetadata && local == "description" && description.isEmpty() && text.isNotEmpty() -> description = text
                }
            }
        }
        event = parser.next()
    }

    if (tocHref == null && !ncxId.isNullOrBlank()) {
        tocHref = manifest[ncxId]
    }
    if (tocHref == null) {
        tocHref = manifest.entries.firstOrNull { (id, href) ->
            val type = manifestTypes[id].orEmpty()
            type.contains("ncx", true) || href.lowercase().endsWith(".ncx") ||
                href.lowercase().contains("nav")
        }?.value
    }

    var coverHref: String? = coverId?.let { manifest[it] }
    if (coverHref.isNullOrBlank()) {
        coverHref = manifest.entries.firstOrNull { (id, href) ->
            val type = manifestTypes[id].orEmpty().lowercase()
            type.startsWith("image/") || href.lowercase().matches(Regex(".*\\.(jpe?g|png|gif|webp|bmp)$"))
        }?.value
    }

    return OpfData(
        title = decodeXmlEntities(title),
        creator = decodeXmlEntities(creator),
        description = decodeXmlEntities(description),
        coverHref = coverHref,
        manifest = manifest,
        manifestTypes = manifestTypes,
        spine = spine,
        tocHref = tocHref
    )
}

/** Mapa id/href do spine → título legível do índice. */
private fun parseTocTitles(entries: EpubZipEntries, opf: OpfData, opfDir: String): Map<String, String> {
    val tocHref = opf.tocHref ?: return emptyMap()
    val path = resolveEpubPath(opfDir, tocHref)
    val bytes = entries.entryBytes(path) ?: return emptyMap()
    val text = String(bytes, detectCharset(bytes, ""))
    val result = LinkedHashMap<String, String>()

    if (path.lowercase().endsWith(".ncx") || text.contains("<navPoint", ignoreCase = true)) {
        // NCX: navLabel/text + content src
        val pointRegex = Regex(
            "(?is)<navPoint\\b[^>]*>.*?<navLabel>\\s*<text[^>]*>(.*?)</text>\\s*</navLabel>.*?<content\\s+[^>]*src\\s*=\\s*[\"']([^\"']+)[\"'][^>]*/?>.*?</navPoint>"
        )
        for (m in pointRegex.findAll(text)) {
            val label = decodeXmlEntities(stripTags(m.groupValues[1])).trim()
            val src = m.groupValues[2].substringBefore('#').trim()
            if (label.isNotEmpty() && src.isNotEmpty()) {
                val resolved = resolveEpubPath(opfDir, src)
                result[src] = label
                result[resolved] = label
                // also key by filename
                result[src.substringAfterLast('/')] = label
            }
        }
    } else {
        // EPUB3 nav: <a href="...">label</a> inside nav[epub|type=toc] or any nav
        val linkRegex = Regex("(?is)<a\\b[^>]*href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</a>")
        for (m in linkRegex.findAll(text)) {
            val href = m.groupValues[1].substringBefore('#').trim()
            val label = decodeXmlEntities(stripTags(m.groupValues[2])).trim()
            if (label.isEmpty() || href.isEmpty() || href.startsWith("http")) continue
            val resolved = resolveEpubPath(opfDir, href)
            result[href] = label
            result[resolved] = label
            result[href.substringAfterLast('/')] = label
        }
    }

    // Match spine item ids when href matches
    for ((id, href) in opf.manifest) {
        val resolved = resolveEpubPath(opfDir, href)
        val title = result[href] ?: result[resolved] ?: result[href.substringAfterLast('/')]
        if (title != null) result[id] = title
    }
    return result
}

private fun attributeIgnoreNs(parser: XmlPullParser, name: String): String? {
    for (i in 0 until parser.attributeCount) {
        if (parser.getAttributeName(i).equals(name, ignoreCase = true)) {
            return parser.getAttributeValue(i)
        }
    }
    return null
}

// ---------------------------------------------------------------------------
// HTML → texto + spans + imagens
// ---------------------------------------------------------------------------

/**
 * Alguns EPUBs colocam vários capítulos no mesmo documento do spine. Separa esses
 * capítulos por títulos estruturais repetidos; um único título (ou subtítulos
 * abaixo de um nível superior repetido) continua fazendo parte do mesmo capítulo.
 */
private data class HtmlChapterSection(val html: String, val title: String? = null)

private fun splitHtmlIntoChapterSections(html: String): List<HtmlChapterSection> {
    data class Heading(val start: Int, val level: Int, val title: String)

    val regex = Regex("(?is)<h([1-6])\\b[^>]*>(.*?)</h\\1\\s*>")
    val headings = regex.findAll(html).mapNotNull { match ->
        match.groupValues[1].toIntOrNull()?.let {
            Heading(match.range.first, it, stripTags(match.groupValues[2]).trim())
        }
    }.toList()
    if (headings.size < 2) return listOf(HtmlChapterSection(html))

    val counts = headings.groupingBy { it.level }.eachCount()
    val levelTwoHeadings = headings.filter { it.level == 2 }
    val levelThreeHeadings = headings.filter { it.level == 3 }
    val splitLevel = when {
        (counts[1] ?: 0) >= 2 -> 1
        (counts[1] ?: 0) == 1 && levelTwoHeadings.size >= 2 && levelTwoHeadings.all { isLikelyChapterHeading(it.title) } -> 2
        (counts[1] ?: 0) == 0 && levelTwoHeadings.size >= 2 &&
            (levelTwoHeadings.size >= 5 || levelTwoHeadings.all { isLikelyChapterHeading(it.title) }) -> 2
        (counts[1] ?: 0) == 0 && (counts[2] ?: 0) == 0 && levelThreeHeadings.size >= 3 &&
            levelThreeHeadings.all { isLikelyChapterHeading(it.title) } -> 3
        else -> return listOf(HtmlChapterSection(html))
    }
    val boundaries = headings.filter { it.level == splitLevel }.distinctBy { it.start }
    if (boundaries.size < 2) return listOf(HtmlChapterSection(html))

    return boundaries.mapIndexed { index, heading ->
        // Mantém eventual prefácio/título que antecede o primeiro capítulo em vez de descartá-lo.
        val start = if (index == 0) 0 else heading.start
        val end = boundaries.getOrNull(index + 1)?.start ?: html.length
        HtmlChapterSection(html.substring(start, end), heading.title)
    }.filter { it.html.isNotBlank() }
}

private fun isLikelyChapterHeading(title: String): Boolean = Regex(
    "(?iu)^(?:(?:cap[ií]tulo|chapter|chapitre|kapitel|parte|part|livro|book|pr[oó]logo|prologue|ep[ií]logo|epilogue|pref[aá]cio|introdu[cç][aã]o)\\b.*|\\d{1,3}(?:[.\\-:]\\s*.*)?|[ivxlcdm]{1,8}(?:[.\\-:]\\s*.*)?)$"
).matches(title.trim())

private data class ChapterContent(
    val title: String?,
    val body: String,
    val spans: List<RichSpan>,
    val images: List<ChapterImage>
)

private fun htmlToChapterContent(
    html: String,
    chapterBase: String,
    entries: EpubZipEntries,
    storeImage: (ByteArray, String) -> String?
): ChapterContent {
    var s = html
        .replace(Regex("(?is)<script[^>]*>.*?</script>"), "")
        .replace(Regex("(?is)<style[^>]*>.*?</style>"), "")
        .replace(Regex("(?is)<head[^>]*>.*?</head>"), "")
        .replace(Regex("(?is)<!--.*?-->"), "")

    val titleFromTag = Regex("(?is)<title[^>]*>(.*?)</title>")
        .find(s)?.groupValues?.getOrNull(1)?.let { stripTags(it).trim() }?.takeIf { it.isNotBlank() }

    val bodyBuilder = StringBuilder()
    val spans = ArrayList<RichSpan>()
    val images = ArrayList<ChapterImage>()
    val tagRegex = Regex("(?is)<(/?)([a-z0-9]+)([^>]*)>|([^<]+)")
    var pendingHeading = 0
    var boldDepth = 0
    var italicDepth = 0
    var inBody = !s.contains(Regex("(?is)<body\\b"))
    var lastWasSpace = true

    fun appendText(raw: String) {
        // XHTML costuma vir indentado para humanos. Quebras e recuos entre tags são
        // whitespace HTML, não linhas vazias do livro; só <br/> cria uma quebra real.
        val decoded = decodeXmlEntities(raw).replace('\u00a0', ' ')
        if (decoded.isEmpty()) return
        val cleaned = buildString {
            for (ch in decoded) {
                if (ch.isWhitespace()) {
                    if (!lastWasSpace) {
                        append(' ')
                        lastWasSpace = true
                    }
                } else {
                    append(ch)
                    lastWasSpace = false
                }
            }
        }
        if (cleaned.isEmpty()) return
        val start = bodyBuilder.length
        bodyBuilder.append(cleaned)
        val end = bodyBuilder.length
        if (pendingHeading > 0 && start < end) {
            spans.add(RichSpan(start, end, bold = true, heading = pendingHeading.coerceIn(1, 2)))
        } else if (start < end) {
            if (boldDepth > 0 && italicDepth > 0) spans.add(RichSpan(start, end, bold = true, italic = true))
            else if (boldDepth > 0) spans.add(RichSpan(start, end, bold = true))
            else if (italicDepth > 0) spans.add(RichSpan(start, end, italic = true))
        }
    }

    fun breakBlock(extraBlank: Boolean = false) {
        if (bodyBuilder.isEmpty()) return
        if (!bodyBuilder.endsWith("\n")) bodyBuilder.append('\n')
        if (extraBlank && !bodyBuilder.endsWith("\n\n")) bodyBuilder.append('\n')
        lastWasSpace = true
    }

    fun attrValue(attrs: String, name: String): String? {
        val m = Regex("(?is)\\b${Regex.escape(name)}\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))")
            .find(attrs) ?: return null
        return m.groupValues[1].ifEmpty { m.groupValues[2].ifEmpty { m.groupValues[3] } }
    }

    for (match in tagRegex.findAll(s)) {
        val textPart = match.groupValues[4]
        if (textPart.isNotEmpty()) {
            if (inBody) appendText(textPart)
            continue
        }
        val closing = match.groupValues[1] == "/"
        val tag = match.groupValues[2].lowercase()
        val attrs = match.groupValues[3]

        when (tag) {
            "body" -> inBody = !closing
            "br" -> if (inBody && !closing) {
                bodyBuilder.append('\n')
                lastWasSpace = true
            }
            "p", "div", "section", "article", "li", "tr", "blockquote" -> if (inBody) {
                if (closing) breakBlock(extraBlank = tag == "blockquote")
                else breakBlock()
            }
            "h1", "h2", "h3", "h4", "h5", "h6" -> if (inBody) {
                if (!closing) {
                    breakBlock(extraBlank = true)
                    pendingHeading = if (tag == "h1") 1 else 2
                } else {
                    pendingHeading = 0
                    breakBlock(extraBlank = true)
                }
            }
            "b", "strong" -> if (inBody) {
                if (closing) boldDepth = (boldDepth - 1).coerceAtLeast(0) else boldDepth++
            }
            "i", "em" -> if (inBody) {
                if (closing) italicDepth = (italicDepth - 1).coerceAtLeast(0) else italicDepth++
            }
            "hr" -> if (inBody && !closing) {
                breakBlock(extraBlank = true)
                bodyBuilder.append("———\n")
                lastWasSpace = true
            }
            "img", "image" -> if (inBody && !closing && images.size < MAX_EPUB_CHAPTER_IMAGES) {
                val candidates = linkedSetOf<String>()
                listOf("src", "xlink:href", "href").forEach { name ->
                    attrValue(attrs, name)?.trim()?.takeIf { it.isNotBlank() }?.let(candidates::add)
                }
                attrValue(attrs, "srcset")?.trim()?.takeIf { it.isNotBlank() }?.let { srcset ->
                    if (srcset.startsWith("data:", ignoreCase = true)) {
                        srcset.takeWhile { !it.isWhitespace() }.takeIf { it.isNotBlank() }?.let(candidates::add)
                    } else {
                        srcset.split(',').forEach { candidate ->
                            candidate.trim().split(Regex("\\s+"), limit = 2).firstOrNull()?.trim()
                                ?.takeIf { it.isNotBlank() }?.let(candidates::add)
                        }
                    }
                }
                // Um src antigo ou quebrado não deve impedir o carregamento do srcset/href válido.
                for (src in candidates) {
                    val image = imageBytesForReference(src, chapterBase, entries) ?: continue
                    val (bytes, hintPath) = image
                    val stored = storeImage(bytes, hintPath) ?: continue
                    val pos = bodyBuilder.length
                    val alt = attrValue(attrs, "alt")?.let { decodeXmlEntities(it).trim() }.orEmpty()
                    images.add(
                        ChapterImage(
                            uri = stored,
                            position = pos,
                            caption = alt.take(200),
                            id = UUID.randomUUID().toString()
                        )
                    )
                    break
                }
            }
        }
    }

    val rawBody = bodyBuilder.toString()
    val leadingTrim = rawBody.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
    var body = rawBody.trim()

    if (body.isBlank()) {
        body = stripTags(s).replace(Regex("[ \\t\\x0B\\f\\r]+"), " ")
            .trim()
    }

    val titleFromHeading = Regex("(?is)<h[1-6]\\b[^>]*>(.*?)</h[1-6]\\s*>")
        .find(s)?.groupValues?.getOrNull(1)?.let { stripTags(it).trim() }
        ?.takeIf { it.isNotBlank() && it.length <= 120 }

    val adjustedImages = images.map { img ->
        img.copy(position = (img.position - leadingTrim).coerceIn(0, body.length))
    }
    val adjustedSpans = spans.mapNotNull { span ->
        val start = (span.start - leadingTrim).coerceIn(0, body.length)
        val end = (span.end - leadingTrim).coerceIn(start, body.length)
        if (start < end) span.copy(start = start, end = end) else null
    }

    return ChapterContent(
        title = titleFromHeading ?: titleFromTag,
        body = body,
        spans = mergeAdjacentSpans(adjustedSpans),
        images = adjustedImages
    )
}

private fun mergeAdjacentSpans(spans: List<RichSpan>): List<RichSpan> {
    if (spans.isEmpty()) return spans
    val sorted = spans.sortedWith(compareBy({ it.start }, { it.end }))
    val out = ArrayList<RichSpan>()
    var cur = sorted[0]
    for (i in 1 until sorted.size) {
        val next = sorted[i]
        if (cur.end == next.start &&
            cur.bold == next.bold &&
            cur.italic == next.italic &&
            cur.underline == next.underline &&
            cur.strikethrough == next.strikethrough &&
            cur.heading == next.heading
        ) {
            cur = cur.copy(end = next.end)
        } else {
            out.add(cur)
            cur = next
        }
    }
    out.add(cur)
    return out
}

private fun stripTags(html: String): String =
    decodeXmlEntities(html.replace(Regex("(?is)<[^>]+>"), " "))

private fun decodeXmlEntities(text: String): String {
    if (text.indexOf('&') < 0) return text
    return text
        .replace("&nbsp;", " ", ignoreCase = true)
        .replace("&amp;", "&", ignoreCase = true)
        .replace("&lt;", "<", ignoreCase = true)
        .replace("&gt;", ">", ignoreCase = true)
        .replace("&quot;", "\"", ignoreCase = true)
        .replace("&apos;", "'", ignoreCase = true)
        .replace(Regex("&#x([0-9a-fA-F]+);")) { m ->
            m.groupValues[1].toIntOrNull(16)?.takeIf { it in 1..0x10FFFF }
                ?.let { String(Character.toChars(it)) } ?: m.value
        }
        .replace(Regex("&#([0-9]+);")) { m ->
            m.groupValues[1].toIntOrNull()?.takeIf { it in 1..0x10FFFF }
                ?.let { String(Character.toChars(it)) } ?: m.value
        }
}

private fun escapeXml(text: String): String = buildString(text.length + 8) {
    for (ch in text) {
        when (ch) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&apos;")
            else -> append(ch)
        }
    }
}

private fun detectCharset(bytes: ByteArray, mediaType: String): Charset {
    if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) return Charsets.UTF_16LE
    if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) return Charsets.UTF_16BE
    val head = String(bytes, 0, minOf(bytes.size, 512), Charsets.ISO_8859_1)
    val fromMeta = Regex("(?is)charset\\s*=\\s*[\"']?([a-z0-9_\\-]+)")
        .find(head)?.groupValues?.getOrNull(1)
        ?: Regex("(?is)encoding\\s*=\\s*[\"']([a-z0-9_\\-]+)[\"']")
            .find(head)?.groupValues?.getOrNull(1)
    if (!fromMeta.isNullOrBlank()) {
        runCatching { Charset.forName(fromMeta.trim()) }.getOrNull()?.let { return it }
    }
    if (mediaType.contains("utf-8") || mediaType.contains("utf8")) return Charsets.UTF_8
    if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
        return Charsets.UTF_8
    }
    return Charsets.UTF_8
}

private fun isLikelyImage(path: String, bytes: ByteArray): Boolean {
    val lower = path.lowercase()
    if (lower.endsWith(".svg") || lower.endsWith(".svgz")) return false
    if (bytes.size < 8) return false
    if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) return true
    if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte()) return true
    if (bytes[0] == 0x47.toByte() && bytes[1] == 0x49.toByte() && bytes[2] == 0x46.toByte()) return true
    if (bytes.size >= 12 && bytes[0] == 0x52.toByte() && bytes[8] == 0x57.toByte()) return true
    return lower.matches(Regex(".*\\.(jpe?g|png|gif|webp|bmp)$"))
}

private fun guessImageMediaType(bytes: ByteArray, hint: String): String? {
    if (bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) return "image/jpeg"
    if (bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte()) return "image/png"
    if (bytes.size >= 4 && bytes[0] == 0x47.toByte() && bytes[1] == 0x49.toByte()) return "image/gif"
    if (bytes.size >= 12 && bytes[0] == 0x52.toByte() && bytes[8] == 0x57.toByte()) return "image/webp"
    val lower = hint.lowercase()
    return when {
        lower.endsWith(".png") -> "image/png"
        lower.endsWith(".gif") -> "image/gif"
        lower.endsWith(".webp") -> "image/webp"
        lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
        else -> null
    }
}

// ---------------------------------------------------------------------------
// Story chapter → XHTML (export)
// ---------------------------------------------------------------------------

private fun chapterToXhtml(
    chapter: Chapter,
    bookTitle: String,
    imagesAt: List<Pair<Int, String>>
): String {
    val body = chapter.body
    val marks = ArrayList<Triple<Int, Boolean, String>>() // pos, isStart, tag

    fun addSpan(start: Int, end: Int, open: String, close: String) {
        if (start >= end) return
        val s = start.coerceIn(0, body.length)
        val e = end.coerceIn(0, body.length)
        if (s >= e) return
        marks.add(Triple(s, true, open))
        marks.add(Triple(e, false, close))
    }

    for (span in chapter.spans) {
        when {
            span.heading == 1 -> addSpan(span.start, span.end, "<h1>", "</h1>")
            span.heading >= 2 -> addSpan(span.start, span.end, "<h2>", "</h2>")
            span.bold && span.italic -> addSpan(span.start, span.end, "<strong><em>", "</em></strong>")
            span.bold -> addSpan(span.start, span.end, "<strong>", "</strong>")
            span.italic -> addSpan(span.start, span.end, "<em>", "</em>")
        }
    }

    val imgByPos = imagesAt.groupBy { it.first }
    val sortedMarks = marks.sortedWith(
        compareBy<Triple<Int, Boolean, String>>({ it.first })
            .thenBy { if (it.second) 1 else 0 } // closes before opens at same pos
    )

    val html = StringBuilder()
    var cursor = 0
    var markIdx = 0
    fun flushText(until: Int) {
        if (until <= cursor) return
        html.append(escapeXml(body.substring(cursor, until.coerceAtMost(body.length))))
        cursor = until
    }

    val positions = (sortedMarks.map { it.first } + imgByPos.keys + body.length).distinct().sorted()
    for (pos in positions) {
        while (markIdx < sortedMarks.size && sortedMarks[markIdx].first < pos) {
            val m = sortedMarks[markIdx]
            flushText(m.first)
            html.append(m.third)
            markIdx++
        }
        flushText(pos)
        while (markIdx < sortedMarks.size && sortedMarks[markIdx].first == pos) {
            html.append(sortedMarks[markIdx].third)
            markIdx++
        }
        imgByPos[pos]?.forEach { (_, href) ->
            html.append("""<p class="img"><img src="../${escapeXml(href)}" alt=""/></p>""")
        }
    }
    flushText(body.length)

    // Parágrafos: quebras de linha → <p>
    val withParas = html.toString()
        .split(Regex("\n{2,}"))
        .joinToString("\n") { block ->
            val lines = block.trim().split('\n').joinToString("<br/>\n") { it.trimEnd() }
            if (lines.startsWith("<h1") || lines.startsWith("<h2") || lines.startsWith("<p class=\"img\"")) {
                lines
            } else if (lines.isBlank()) {
                ""
            } else {
                "<p>$lines</p>"
            }
        }

    val chapterTitle = chapter.title.ifBlank { "Capítulo" }
    return """<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE html PUBLIC "-//W3C//DTD XHTML 1.1//EN" "http://www.w3.org/TR/xhtml11/DTD/xhtml11.dtd">
<html xmlns="http://www.w3.org/1999/xhtml" xml:lang="pt">
<head>
  <title>${escapeXml(chapterTitle)} — ${escapeXml(bookTitle)}</title>
  <meta http-equiv="Content-Type" content="application/xhtml+xml; charset=utf-8"/>
</head>
<body>
<h1>${escapeXml(chapterTitle)}</h1>
$withParas
</body>
</html>
"""
}
