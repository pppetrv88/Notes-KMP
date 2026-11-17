package com.google.notes.presentation.viewer

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.notes.domain.repository.AttachmentStore
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class TextPreviewData(
    val content: String,
    val charsetName: String,
    val truncated: Boolean
)

private const val TEXT_LIMIT_BYTES = 512 * 1024

suspend fun loadTextPreview(
    attachments: AttachmentStore,
    attachmentId: String
): TextPreviewData? = withContext(Dispatchers.IO) {
    runCatching {
        val bytes = attachments.open(attachmentId).use { input ->
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(16 * 1024)

            while (buffer.size() <= TEXT_LIMIT_BYTES) {
                val read = input.read(chunk)
                if (read <= 0) break
                buffer.write(chunk, 0, read)
            }

            buffer.toByteArray()
        }

        if (bytes.isEmpty()) {
            return@runCatching TextPreviewData(
                content = "",
                charsetName = "UTF-8",
                truncated = false
            )
        }

        val truncated = bytes.size > TEXT_LIMIT_BYTES
        val usable = if (truncated) bytes.copyOf(TEXT_LIMIT_BYTES) else bytes

        if (looksBinary(usable)) {
            return@runCatching null
        }

        val decoded = decodeText(usable)

        TextPreviewData(
            content = decoded.first
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .replace("\t", "    "),
            charsetName = decoded.second,
            truncated = truncated
        )
    }.getOrNull()
}

@Composable
fun TextPreviewView(
    data: TextPreviewData,
    modifier: Modifier = Modifier
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.systemBars)
            .padding(top = 60.dp, bottom = 40.dp, start = 16.dp, end = 16.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(scrollState)
        ) {
            if (data.truncated) {
                Text(
                    text = "Файл больше 512 КБ — показана только первая часть",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.55f)
                )
                Spacer(Modifier.height(12.dp))
            }

            if (data.content.isEmpty()) {
                Text(
                    text = "Файл пуст",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.6f)
                )
            } else {
                SelectionContainer {
                    Text(
                        text = data.content,
                        color = Color.White.copy(alpha = 0.92f),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        softWrap = true
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
        }

        Text(
            text = "Кодировка: ${data.charsetName}",
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.4f)
        )
    }
}

private fun looksBinary(bytes: ByteArray): Boolean {
    if (hasUtf16Bom(bytes)) return false

    val probe = minOf(bytes.size, 2048)
    var suspicious = 0

    for (i in 0 until probe) {
        val value = bytes[i].toInt() and 0xFF

        if (value == 0) return true

        if (value < 9 || (value in 14..31)) {
            suspicious++
        }
    }

    return suspicious > probe / 20
}

private fun hasUtf16Bom(bytes: ByteArray): Boolean {
    if (bytes.size < 2) return false

    val first = bytes[0].toInt() and 0xFF
    val second = bytes[1].toInt() and 0xFF

    return (first == 0xFF && second == 0xFE) || (first == 0xFE && second == 0xFF)
}

private fun decodeText(bytes: ByteArray): Pair<String, String> {
    if (bytes.size >= 3 &&
        (bytes[0].toInt() and 0xFF) == 0xEF &&
        (bytes[1].toInt() and 0xFF) == 0xBB &&
        (bytes[2].toInt() and 0xFF) == 0xBF
    ) {
        return String(bytes, 3, bytes.size - 3, Charsets.UTF_8) to "UTF-8 (BOM)"
    }

    if (bytes.size >= 2 &&
        (bytes[0].toInt() and 0xFF) == 0xFF &&
        (bytes[1].toInt() and 0xFF) == 0xFE
    ) {
        return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE) to "UTF-16LE"
    }

    if (bytes.size >= 2 &&
        (bytes[0].toInt() and 0xFF) == 0xFE &&
        (bytes[1].toInt() and 0xFF) == 0xFF
    ) {
        return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE) to "UTF-16BE"
    }

    val strictDecoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)

    try {
        return strictDecoder.decode(ByteBuffer.wrap(bytes)).toString() to "UTF-8"
    } catch (e: CharacterCodingException) {
        // не UTF-8 — пробуем кириллическую кодировку
    }

    runCatching {
        val windows = Charset.forName("windows-1251")
        return String(bytes, windows) to "CP1251"
    }

    return String(bytes, Charsets.ISO_8859_1) to "ISO-8859-1"
}