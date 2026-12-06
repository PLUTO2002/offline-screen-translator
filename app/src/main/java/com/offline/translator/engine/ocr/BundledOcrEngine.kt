package com.offline.translator.engine.ocr

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.offline.translator.domain.model.SourceLanguage
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OcrDetectedItem(
    val text: String,
    val boundingBox: Rect,
    val detectedLanguage: SourceLanguage
)

class BundledOcrEngine {

    private val latinRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }
    private val japaneseRecognizer by lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }
    private val chineseRecognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }
    private val koreanRecognizer by lazy {
        TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    }

    suspend fun recognizeText(
        bitmap: Bitmap,
        preferredLang: SourceLanguage,
        offsetX: Int = 0,
        offsetY: Int = 0
    ): List<OcrDetectedItem> {
        val image = InputImage.fromBitmap(bitmap, 0)
        return when (preferredLang) {
            SourceLanguage.ENGLISH -> processWithRecognizer(latinRecognizer, image, SourceLanguage.ENGLISH, offsetX, offsetY)
            SourceLanguage.JAPANESE -> processWithRecognizer(japaneseRecognizer, image, SourceLanguage.JAPANESE, offsetX, offsetY)
            SourceLanguage.CHINESE -> processWithRecognizer(chineseRecognizer, image, SourceLanguage.CHINESE, offsetX, offsetY)
            SourceLanguage.KOREAN -> processWithRecognizer(koreanRecognizer, image, SourceLanguage.KOREAN, offsetX, offsetY)
            SourceLanguage.AUTO -> recognizeAutoMultiScript(image, offsetX, offsetY)
        }
    }

    private suspend fun recognizeAutoMultiScript(
        image: InputImage,
        offsetX: Int,
        offsetY: Int
    ): List<OcrDetectedItem> {
        val latin = runCatching { processWithRecognizer(latinRecognizer, image, SourceLanguage.ENGLISH, offsetX, offsetY) }.getOrDefault(emptyList())
        val ja = runCatching { processWithRecognizer(japaneseRecognizer, image, SourceLanguage.JAPANESE, offsetX, offsetY) }.getOrDefault(emptyList())
        val zh = runCatching { processWithRecognizer(chineseRecognizer, image, SourceLanguage.CHINESE, offsetX, offsetY) }.getOrDefault(emptyList())
        val ko = runCatching { processWithRecognizer(koreanRecognizer, image, SourceLanguage.KOREAN, offsetX, offsetY) }.getOrDefault(emptyList())

        val combined = mutableListOf<OcrDetectedItem>()
        (ja + ko + zh + latin).forEach { candidate ->
            val classifiedLang = classifyScript(candidate.text, candidate.detectedLanguage)
            val normalized = candidate.copy(detectedLanguage = classifiedLang)
            val isDuplicate = combined.any { existing ->
                Rect.intersects(existing.boundingBox, normalized.boundingBox) &&
                    overlapRatio(existing.boundingBox, normalized.boundingBox) > 0.65f
            }
            if (!isDuplicate && normalized.text.isNotBlank()) {
                combined.add(normalized)
            }
        }
        return combined.sortedWith(compareBy({ it.boundingBox.top }, { it.boundingBox.left }))
    }

    private fun classifyScript(text: String, fallback: SourceLanguage): SourceLanguage {
        var hasHiraganaKatakana = false
        var hasHangul = false
        var hasCjk = false
        var hasLatin = false

        for (ch in text) {
            val code = ch.code
            when {
                code in 0x3040..0x30FF || code in 0x31F0..0x31FF -> hasHiraganaKatakana = true
                code in 0xAC00..0xD7AF || code in 0x1100..0x11FF -> hasHangul = true
                code in 0x4E00..0x9FFF -> hasCjk = true
                ch in 'A'..'Z' || ch in 'a'..'z' -> hasLatin = true
            }
        }
        return when {
            hasHiraganaKatakana -> SourceLanguage.JAPANESE
            hasHangul -> SourceLanguage.KOREAN
            hasCjk -> SourceLanguage.CHINESE
            hasLatin -> SourceLanguage.ENGLISH
            else -> fallback
        }
    }

    private fun overlapRatio(a: Rect, b: Rect): Float {
        val interLeft = maxOf(a.left, b.left)
        val interTop = maxOf(a.top, b.top)
        val interRight = minOf(a.right, b.right)
        val interBottom = minOf(a.bottom, b.bottom)
        if (interRight <= interLeft || interBottom <= interTop) return 0f
        val interArea = (interRight - interLeft) * (interBottom - interTop).toFloat()
        val minArea = minOf(a.width() * a.height(), b.width() * b.height()).coerceAtLeast(1)
        return interArea / minArea
    }

    private suspend fun processWithRecognizer(
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        image: InputImage,
        lang: SourceLanguage,
        offsetX: Int,
        offsetY: Int
    ): List<OcrDetectedItem> = suspendCancellableCoroutine { cont ->
        recognizer.process(image)
            .addOnSuccessListener { visionText: Text ->
                val items = visionText.textBlocks.mapNotNull { block ->
                    val rect = block.boundingBox ?: return@mapNotNull null
                    val cleaned = block.lines.joinToString(" ") { it.text.trim() }.trim()
                    if (cleaned.length < 1) return@mapNotNull null
                    OcrDetectedItem(
                        text = cleaned,
                        boundingBox = Rect(
                            rect.left + offsetX,
                            rect.top + offsetY,
                            rect.right + offsetX,
                            rect.bottom + offsetY
                        ),
                        detectedLanguage = lang
                    )
                }
                cont.resume(items)
            }
            .addOnFailureListener { e ->
                cont.resumeWithException(e)
            }
    }

    fun close() {
        runCatching { latinRecognizer.close() }
        runCatching { japaneseRecognizer.close() }
        runCatching { chineseRecognizer.close() }
        runCatching { koreanRecognizer.close() }
    }
}
