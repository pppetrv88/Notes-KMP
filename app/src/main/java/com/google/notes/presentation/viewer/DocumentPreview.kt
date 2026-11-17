package com.google.notes.presentation.viewer

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBackIosNew
import androidx.compose.material.icons.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.notes.domain.model.NoteNode
import com.google.notes.domain.repository.AttachmentStore
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.Charset
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_DOCUMENT_BYTES = 8 * 1024 * 1024
private const val MAX_ZIP_ENTRY_BYTES = 2 * 1024 * 1024
private const val MAX_ZIP_TOTAL_BYTES = 8 * 1024 * 1024
private const val MAX_DOCUMENT_CHARS = 200_000
private const val PDF_CACHE_TTL_MILLIS = 60L * 60L * 1000L

class PdfPreviewHandle internal constructor(
    private val file: File,
    private val descriptor: ParcelFileDescriptor,
    private val renderer: PdfRenderer
) {
    private val lock = Any()
    private var closed = false

    val pageCount: Int
        get() = synchronized(lock) {
            if (closed) 0 else renderer.pageCount
        }

    fun renderPage(index: Int, maxDimension: Int = 2048): Bitmap? {
        synchronized(lock) {
            if (closed || index < 0 || index >= renderer.pageCount) return null

            val page = renderer.openPage(index)

            return try {
                val scale = (maxDimension.toFloat() / maxOf(page.width, page.height).toFloat())
                    .coerceIn(0.5f, 3f)

                val width = (page.width * scale).toInt().coerceAtLeast(1)
                val height = (page.height * scale).toInt().coerceAtLeast(1)

                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.WHITE)

                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            } finally {
                page.close()
            }
        }
    }

    fun close() {
        synchronized(lock) {
            if (closed) return

            closed = true
            runCatching { renderer.close() }
            runCatching { descriptor.close() }
            runCatching { file.delete() }
        }
    }
}

suspend fun openPdfPreview(
    attachments: AttachmentStore,
    attachmentId: String,
    cacheDir: File
): PdfPreviewHandle? = withContext(Dispatchers.IO) {
    runCatching {
        val dir = File(cacheDir, "vault-pdf")
        dir.mkdirs()

        val now = System.currentTimeMillis()
        dir.listFiles()?.forEach { old ->
            if (now - old.lastModified() > PDF_CACHE_TTL_MILLIS) {
                old.delete()
            }
        }

        val file = File(dir, UUID.randomUUID().toString() + ".pdf")
        var descriptor: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null

        try {
            attachments.open(attachmentId).use { input ->
                file.outputStream().use { output ->
                    input.copyTo(output)
                }
            }

            descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(descriptor)

            if (renderer.pageCount <= 0) {
                renderer.close()
                descriptor.close()
                file.delete()
                null
            } else {
                PdfPreviewHandle(file, descriptor, renderer)
            }
        } catch (e: Exception) {
            runCatching { renderer?.close() }
            runCatching { descriptor?.close() }
            runCatching { file.delete() }
            null
        }
    }.getOrNull()
}

@Composable
fun PdfPreview(
    node: NoteNode,
    attachments: AttachmentStore,
    cacheDir: File,
    isActive: Boolean,
    onZoomChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var handle by remember { mutableStateOf<PdfPreviewHandle?>(null) }
    var loading by remember { mutableStateOf(true) }
    var pageIndex by remember(node.id) { mutableIntStateOf(0) }
    var pageBitmap by remember(node.id) { mutableStateOf<Bitmap?>(null) }
    var rendering by remember(node.id) { mutableStateOf(false) }

    LaunchedEffect(node.id) {
        loading = true
        handle?.close()
        handle = null
        pageIndex = 0
        pageBitmap = null

        val attachmentId = node.attachmentId
        handle = if (attachmentId != null) {
            openPdfPreview(attachments, attachmentId, cacheDir)
        } else {
            null
        }

        loading = false

        if (handle == null) {
            onZoomChanged(false)
        }
    }

    DisposableEffect(handle) {
        onDispose {
            handle?.close()
        }
    }

    LaunchedEffect(handle, pageIndex) {
        val current = handle

        if (current == null) {
            pageBitmap = null
            return@LaunchedEffect
        }

        rendering = true
        pageBitmap = withContext(Dispatchers.IO) {
            current.renderPage(pageIndex)
        }
        rendering = false
    }

    Box(modifier = modifier.fillMaxSize()) {
        when {
            loading -> {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = Color.White
                )
            }

            handle == null -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.PictureAsPdf,
                        contentDescription = null,
                        modifier = Modifier.size(56.dp),
                        tint = Color.White.copy(alpha = 0.85f)
                    )

                    Spacer(Modifier.height(16.dp))

                    Text(
                        text = node.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(8.dp))

                    Text(
                        text = "Не удалось открыть PDF. Попробуйте экспортировать файл.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.6f),
                        textAlign = TextAlign.Center
                    )
                }
            }

            else -> {
                val bitmap = pageBitmap

                if (bitmap != null) {
                    ZoomableImage(
                        bitmap = bitmap.asImageBitmap(),
                        isActive = isActive,
                        onZoomChanged = onZoomChanged,
                        contentKey = pageIndex,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center),
                        color = Color.White
                    )
                }

                val pageCount = handle?.pageCount ?: 0

                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 54.dp),
                    shape = RoundedCornerShape(22.dp),
                    color = Color.Black.copy(alpha = 0.45f),
                    contentColor = Color.White
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { pageIndex = (pageIndex - 1).coerceAtLeast(0) },
                            enabled = pageIndex > 0 && !rendering
                        ) {
                            Icon(
                                imageVector = Icons.Default.ArrowBackIosNew,
                                contentDescription = "Предыдущая страница",
                                modifier = Modifier.size(18.dp),
                                tint = Color.White
                            )
                        }

                        Text(
                            text = "${pageIndex + 1} / $pageCount",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White,
                            modifier = Modifier.width(64.dp),
                            textAlign = TextAlign.Center
                        )

                        IconButton(
                            onClick = { pageIndex = (pageIndex + 1).coerceAtMost(pageCount - 1) },
                            enabled = pageIndex < pageCount - 1 && !rendering
                        ) {
                            Icon(
                                imageVector = Icons.Default.ArrowForwardIos,
                                contentDescription = "Следующая страница",
                                modifier = Modifier.size(18.dp),
                                tint = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}

suspend fun loadDocumentPreview(
    attachments: AttachmentStore,
    attachmentId: String,
    fileName: String
): TextPreviewData? = withContext(Dispatchers.IO) {
    runCatching {
        val read = attachments.open(attachmentId).use { input ->
            readLimited(input, MAX_DOCUMENT_BYTES)
        }

        if (read.second) {
            return@runCatching null
        }

        val extracted = extractDocumentText(fileName, read.first)
        val normalized = normalizeDocumentText(extracted)

        if (normalized.isBlank()) {
            return@runCatching null
        }

        val truncated = normalized.length > MAX_DOCUMENT_CHARS

        TextPreviewData(
            content = if (truncated) normalized.take(MAX_DOCUMENT_CHARS) else normalized,
            charsetName = "UTF-8",
            truncated = truncated
        )
    }.getOrNull()
}

private fun extractDocumentText(fileName: String, bytes: ByteArray): String {
    val extension = fileName.substringAfterLast('.', "").lowercase()
    val entries = readZipEntries(bytes)

    return when (extension) {
        "docx", "dotx" -> extractDocx(entries)
        "pptx", "potx" -> extractPptx(entries)
        "xlsx", "xltx" -> extractXlsx(entries)
        "odt", "ott", "ods", "ots", "odp", "otp" -> extractOpenDocument(entries)
        "epub" -> extractEpub(entries)
        "rtf" -> extractRtf(bytes)
        else -> ""
    }
}

private fun extractDocx(entries: Map<String, ByteArray>): String {
    val names = buildList {
        add("word/document.xml")
        addAll(
            entries.keys
                .filter {
                    it.startsWith("word/header") ||
                        it.startsWith("word/footer") ||
                        it == "word/footnotes.xml" ||
                        it == "word/endnotes.xml"
                }
                .sorted()
        )
    }

    return names.mapNotNull { entries[it] }
        .joinToString("\n\n") { xml ->
            stripXmlTags(
                xml = String(xml, Charsets.UTF_8),
                paragraphBreaks = listOf("</w:p>", "</w:tr>", "</w:tc>", "<w:tab/>", "<w:br/>")
            )
        }
}

private fun extractPptx(entries: Map<String, ByteArray>): String {
    val slides = entries.keys
        .filter { it.matches(Regex("ppt/slides/slide\\d+\\.xml")) }
        .sortedBy { name ->
            Regex("slide(\\d+)").find(name)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        }

    return slides.mapIndexed { index, name ->
        val text = stripXmlTags(
            xml = String(entries.getValue(name), Charsets.UTF_8),
            paragraphBreaks = listOf("</a:p>", "</a:tr>", "</a:tc>")
        )

        "Слайд ${index + 1}\n$text"
    }.joinToString("\n\n")
}

private fun extractXlsx(entries: Map<String, ByteArray>): String {
    val sharedStrings = entries["xl/sharedStrings.xml"]?.let { bytes ->
        val xml = String(bytes, Charsets.UTF_8)

        Regex("<si[^>]*>(.*?)</si>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .findAll(xml)
            .map { si ->
                Regex("<t[^>]*>(.*?)</t>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                    .findAll(si.groupValues[1])
                    .joinToString("") { decodeXml(it.groupValues[1]) }
            }
            .toList()
    } ?: emptyList()

    val sheetNames = entries["xl/workbook.xml"]?.let { bytes ->
        val xml = String(bytes, Charsets.UTF_8)

        Regex("<sheet[^>]*name=\"([^\"]+)\"")
            .findAll(xml)
            .map { decodeXml(it.groupValues[1]) }
            .toList()
    } ?: emptyList()

    val sheets = entries.keys
        .filter { it.startsWith("xl/worksheets/") && it.endsWith(".xml") }
        .sorted()

    val cellPattern = Regex("<c\\b([^>]*)>(.*?)</c>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    val rowPattern = Regex("<row[^>]*>(.*?)</row>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    val valuePattern = Regex("<v[^>]*>(.*?)</v>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    val textPattern = Regex("<t[^>]*>(.*?)</t>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    val typePattern = Regex("t=\"([^\"]+)\"")

    return sheets.mapIndexed { index, name ->
        val xml = String(entries.getValue(name), Charsets.UTF_8)
        val sheetName = sheetNames.getOrNull(index) ?: "Лист ${index + 1}"
        val builder = StringBuilder("Лист: $sheetName\n")

        rowPattern.findAll(xml).take(5000).forEach { row ->
            val cells = cellPattern.findAll(row.groupValues[1]).map { cell ->
                val attrs = cell.groupValues[1]
                val inner = cell.groupValues[2]
                val type = typePattern.find(attrs)?.groupValues?.get(1)
                val rawValue = valuePattern.find(inner)?.groupValues?.get(1)?.let { decodeXml(it) }

                when (type) {
                    "s" -> sharedStrings.getOrNull(rawValue?.toIntOrNull() ?: -1) ?: ""
                    "inlineStr" -> textPattern.findAll(inner)
                        .joinToString("") { decodeXml(it.groupValues[1]) }
                    else -> rawValue ?: ""
                }
            }.toList()

            builder.append(cells.joinToString("\t")).append('\n')
        }

        builder.toString()
    }.joinToString("\n\n")
}

private fun extractOpenDocument(entries: Map<String, ByteArray>): String {
    val content = entries["content.xml"] ?: return ""

    return stripXmlTags(
        xml = String(content, Charsets.UTF_8),
        paragraphBreaks = listOf(
            "</text:p>",
            "</text:h>",
            "</table:table-row>",
            "</table:table-cell>",
            "</text:list-item>"
        )
    )
}

private fun extractEpub(entries: Map<String, ByteArray>): String {
    val chapters = entries.keys
        .filter {
            it.endsWith(".html", ignoreCase = true) ||
                it.endsWith(".xhtml", ignoreCase = true) ||
                it.endsWith(".htm", ignoreCase = true)
        }
        .sorted()

    return chapters.joinToString("\n\n") { name ->
        stripXmlTags(
            xml = String(entries.getValue(name), Charsets.UTF_8),
            paragraphBreaks = listOf("</p>", "</div>", "</h1>", "</h2>", "</h3>", "</li>", "<br/>")
        )
    }
}

private fun extractRtf(bytes: ByteArray): String {
    val charset = runCatching { Charset.forName("windows-1251") }.getOrDefault(Charsets.ISO_8859_1)
    var text = String(bytes, charset)

    text = Regex("""\\'([0-9a-fA-F]{2})""").replace(text) { match ->
        val byte = match.groupValues[1].toInt(16).toByte()
        String(byteArrayOf(byte), charset)
    }

    text = text
        .replace(Regex("""\par[d]?"""), "\n")
        .replace(Regex("""\tab"""), "\t")
        .replace(Regex("""\line"""), "\n")
        .replace(Regex("""\[a-zA-Z]+-?\d* ?"""), "")
        .replace("{", "")
        .replace("}", "")

    return text
}

private fun stripXmlTags(
    xml: String,
    paragraphBreaks: List<String>
): String {
    var text = xml

    paragraphBreaks.forEach { tag ->
        text = text.replace(tag, "\n")
    }

    text = text
        .replace(Regex("<[^>]+>"), " ")
        .replace(Regex("[ \t]+"), " ")
        .replace(Regex("""\n\s*\n"""), "\n\n")

    return decodeXml(text).trim()
}

private fun decodeXml(input: String): String {
    var text = input
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&amp;", "&")

    text = Regex("&#x([0-9a-fA-F]+);").replace(text) { match ->
        val code = match.groupValues[1].toIntOrNull(16) ?: return@replace match.value
        String(Character.toChars(code))
    }

    text = Regex("&#([0-9]+);").replace(text) { match ->
        val code = match.groupValues[1].toIntOrNull() ?: return@replace match.value
        String(Character.toChars(code))
    }

    return text
}

private fun normalizeDocumentText(text: String): String {
    return text
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .replace("\t", "    ")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
}

private fun readLimited(input: InputStream, limit: Int): Pair<ByteArray, Boolean> {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    var total = 0

    while (true) {
        val read = input.read(buffer)
        if (read <= 0) break

        if (total + read > limit) {
            output.write(buffer, 0, limit - total)
            return output.toByteArray() to true
        }

        output.write(buffer, 0, read)
        total += read
    }

    return output.toByteArray() to false
}

private fun readZipEntries(bytes: ByteArray): Map<String, ByteArray> {
    val entries = linkedMapOf<String, ByteArray>()
    var total = 0

    runCatching {
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry

            while (entry != null) {
                if (!entry.isDirectory && shouldReadZipEntry(entry.name)) {
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)

                    while (true) {
                        val read = zip.read(buffer)
                        if (read <= 0) break

                        val allowed = minOf(read, MAX_ZIP_ENTRY_BYTES - output.size())
                        if (allowed > 0) {
                            output.write(buffer, 0, allowed)
                        }

                        total += read

                        if (output.size() >= MAX_ZIP_ENTRY_BYTES || total >= MAX_ZIP_TOTAL_BYTES) {
                            break
                        }
                    }

                    entries[entry.name] = output.toByteArray()
                }

                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
    }

    return entries
}

private fun shouldReadZipEntry(name: String): Boolean {
    val lower = name.lowercase()

    return lower.endsWith(".xml") ||
        lower.endsWith(".html") ||
        lower.endsWith(".xhtml") ||
        lower.endsWith(".htm") ||
        lower.endsWith(".opf")
}