package com.google.notes.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Поиск координат на фото: сначала EXIF, затем OCR штампа.
 * Логика распознавания перенесена из проекта «Калькулятор».
 */
object CoordinateRecognizer {

    data class RecognizedCoords(
        val latitude: Double,
        val longitude: Double,
        val source: String
    )

    private const val BASE_MAX_DIM = 1200
    private const val UPSCALE = 3f
    private const val ENHANCED_MAX_DIM = 3072

    suspend fun recognize(context: Context, uri: Uri): RecognizedCoords? =
        withContext(Dispatchers.IO) {
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull() ?: return@withContext null

            recognizeBytes(bytes)
        }

    suspend fun recognizeBytes(bytes: ByteArray): RecognizedCoords? =
        withContext(Dispatchers.IO) {
            if (bytes.isEmpty()) return@withContext null

            fromExif(bytes)?.let {
                FileLogger.i("OCR", "✅ EXIF: lat=${it.first}, lon=${it.second}")
                return@withContext RecognizedCoords(it.first, it.second, "EXIF")
            }

            val text = ocrText(bytes) ?: return@withContext null

            FileLogger.i("OCR", "=== Распознанный текст (${text.length} символов) ===\n$text")

            fromText(text)?.let {
                FileLogger.i("OCR", "✅ OCR: lat=${it.first}, lon=${it.second}")
                RecognizedCoords(it.first, it.second, "OCR")
            }
        }

    // === EXIF ===

    private fun fromExif(bytes: ByteArray): Pair<Double, Double>? = runCatching {
        ByteArrayInputStream(bytes).use { stream ->
            ExifInterface(stream).latLong?.let { Pair(it[0], it[1]) }
        }
    }.getOrNull()

    // === OCR ===

    private suspend fun runRecognizer(
        image: InputImage,
        recognizer: TextRecognizer
    ): String? = runCatching {
        suspendCancellableCoroutine { cont ->
            recognizer.process(image)
                .addOnSuccessListener { if (cont.isActive) cont.resume(it.text) }
                .addOnFailureListener { if (cont.isActive) cont.resume(null) }
        }
    }.getOrNull()

    private suspend fun ocrText(bytes: ByteArray): String? {
        var base: Bitmap? = null
        var enhanced: Bitmap? = null

        return try {
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

            base = decodeBase(bytes) ?: return null

            val original = runRecognizer(InputImage.fromBitmap(base, 0), recognizer)
            val origNumbers = GPS_NUMBER.findAll(original.orEmpty()).map { it.value }.toList()

            FileLogger.d("OCR", "Оригинал: GPS-чисел ${origNumbers.size} — $origNumbers")

            if (!original.isNullOrBlank() && origNumbers.size >= 2) {
                return original
            }

            enhanced = enhance(base, UPSCALE, ENHANCED_MAX_DIM)
            base.recycle()
            base = null

            val processedText = runRecognizer(InputImage.fromBitmap(enhanced, 0), recognizer)
            val procNumbers = GPS_NUMBER.findAll(processedText.orEmpty()).map { it.value }.toList()

            FileLogger.d("OCR", "После обработки: GPS-чисел ${procNumbers.size} — $procNumbers")

            if (!processedText.isNullOrBlank()) processedText else original
        } catch (e: Exception) {
            FileLogger.e("OCR", "OCR failed", e)
            null
        } finally {
            runCatching { base?.recycle() }
            runCatching { enhanced?.recycle() }
        }
    }

    private fun exifRotation(bytes: ByteArray): Float = runCatching {
        ByteArrayInputStream(bytes).use { stream ->
            when (
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            ) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }
    }.getOrDefault(0f)

    private fun decodeBase(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / sample > BASE_MAX_DIM || bounds.outHeight / sample > BASE_MAX_DIM) {
            sample *= 2
        }

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val rotation = exifRotation(bytes)

        if (rotation == 0f) return decoded

        val matrix = Matrix().apply { postRotate(rotation) }
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) decoded.recycle()
        return rotated
    }

    private fun enhance(source: Bitmap, scale: Float, maxDim: Int): Bitmap {
        val width = (source.width * scale).toInt().coerceAtMost(maxDim).coerceAtLeast(1)
        val height = (source.height * scale).toInt().coerceAtMost(maxDim).coerceAtLeast(1)

        val scaled = Bitmap.createScaledBitmap(source, width, height, true)
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

        val canvas = Canvas(result)
        val paint = Paint().apply {
            colorFilter = ColorMatrixColorFilter(
                ColorMatrix(
                    floatArrayOf(
                        1.5f, 0f, 0f, 0f, -40f,
                        0f, 1.5f, 0f, 0f, -40f,
                        0f, 0f, 1.5f, 0f, -40f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
            isAntiAlias = true
        }

        canvas.drawBitmap(scaled, 0f, 0f, paint)
        if (scaled !== source) scaled.recycle()

        return result
    }

    // === Парсинг координат ===

    private val GPS_NUMBER = Regex("""\b(\d{1,3}\.\d{4,8})\b""")

    private val DMS_PATTERN = Regex(
        """(\d{1,2})\s*[°º]\s*(\d{1,2})\s*[′'`]\s*(\d{1,2}(?:\.\d+)?)\s*[″"]?\s*([NSns])\s*[,;]?\s*(\d{1,3})\s*[°º]\s*(\d{1,2})\s*[′'`]\s*(\d{1,2}(?:\.\d+)?)\s*[″"]?\s*([EWew])"""
    )

    private val HEMI_BEFORE = Regex(
        """([NSns])\s*(\d{1,2}\.\d+)\s*[,;]?\s*([EWew])\s*(\d{1,3}\.\d+)"""
    )

    private val HEMI_AFTER = Regex(
        """(\d{1,2}\.\d+)\s*°?\s*([NSns])\s*[,;]?\s*(\d{1,3}\.\d+)\s*°?\s*([EWew])"""
    )

    private val LABELED = Regex(
        """(?:широта|latitude|lat)\s*[:：]?\s*(-?\d{1,2}(?:\.\d+)?)[\s\S]{0,80}?(?:долгота|longitude|lon|lng)\s*[:：]?\s*(-?\d{1,3}(?:\.\d+)?)""",
        RegexOption.IGNORE_CASE
    )

    private val LABELED_REVERSE = Regex(
        """(?:долгота|longitude|lon|lng)\s*[:：]?\s*(-?\d{1,3}(?:\.\d+)?)[\s\S]{0,80}?(?:широта|latitude|lat)\s*[:：]?\s*(-?\d{1,2}(?:\.\d+)?)""",
        RegexOption.IGNORE_CASE
    )

    fun fromText(rawText: String): Pair<Double, Double>? {
        val t = rawText.replace(',', '.')

        DMS_PATTERN.find(t)?.let { m ->
            val g = m.groupValues
            val lat = dmsToDec(g[1].toDouble(), g[2].toDouble(), g[3].toDouble(), g[4])
            val lon = dmsToDec(g[5].toDouble(), g[6].toDouble(), g[7].toDouble(), g[8])
            if (isValid(lat, lon)) return Pair(lat, lon)
        }

        HEMI_BEFORE.find(t)?.let { m ->
            val g = m.groupValues
            val lat = g[2].toDoubleOrNull()
            val lon = g[4].toDoubleOrNull()
            if (lat != null && lon != null && isValid(lat, lon)) {
                return Pair(applyHemi(lat, g[1]), applyHemi(lon, g[3]))
            }
        }

        HEMI_AFTER.find(t)?.let { m ->
            val g = m.groupValues
            val lat = g[1].toDoubleOrNull()
            val lon = g[3].toDoubleOrNull()
            if (lat != null && lon != null && isValid(lat, lon)) {
                return Pair(applyHemi(lat, g[2]), applyHemi(lon, g[4]))
            }
        }

        LABELED.find(t)?.let { m ->
            val lat = m.groupValues[1].toDoubleOrNull()
            val lon = m.groupValues[2].toDoubleOrNull()
            if (lat != null && lon != null && isValid(lat, lon)) return Pair(lat, lon)
        }

        LABELED_REVERSE.find(t)?.let { m ->
            val lon = m.groupValues[1].toDoubleOrNull()
            val lat = m.groupValues[2].toDoubleOrNull()
            if (lat != null && lon != null && isValid(lat, lon)) return Pair(lat, lon)
        }

        val gpsNumbers = GPS_NUMBER.findAll(t)
            .mapNotNull { it.value.toDoubleOrNull() }
            .toList()

        FileLogger.d("OCR", "GPS-числа в порядке появления: $gpsNumbers")

        if (gpsNumbers.size >= 2) {
            val first = gpsNumbers[0]
            val second = gpsNumbers[1]

            return when {
                isValid(first, second) -> Pair(first, second)
                isValid(second, first) -> Pair(second, first)
                else -> null
            }
        }

        return null
    }

    private fun dmsToDec(deg: Double, min: Double, sec: Double, hemi: String): Double =
        applyHemi(deg + min / 60.0 + sec / 3600.0, hemi)

    private fun applyHemi(value: Double, hemi: String): Double =
        if (hemi.equals("S", true) || hemi.equals("W", true) ||
            hemi.equals("Ю", true) || hemi.equals("З", true)
        ) -value else value

    private fun isValid(lat: Double, lon: Double): Boolean =
        lat in -90.0..90.0 && lon in -180.0..180.0 && (abs(lat) > 0.0 || abs(lon) > 0.0)
}