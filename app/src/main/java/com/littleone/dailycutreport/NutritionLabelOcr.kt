package com.littleone.dailycutreport

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

interface TextRecognizerEngine {
    suspend fun recognize(variants: List<OcrVariantImage>, language: OcrLanguage): List<OcrTextDocument>
}

interface NutritionLabelOcr {
    suspend fun extract(images: List<Uri>, language: OcrLanguage,
        reused: Map<Uri, List<OcrTextDocument>> = emptyMap()): OcrResult
}

class MlKitTextRecognizerEngine(private val context: Context) : TextRecognizerEngine {
    override suspend fun recognize(
        variants: List<OcrVariantImage>, language: OcrLanguage
    ): List<OcrTextDocument> = withContext(Dispatchers.IO) {
        // Share a client across the crop's variants, but keep only one script loaded at a time.
        recognizer(language).use { client ->
            variants.mapNotNull { variant ->
                currentCoroutineContext().ensureActive()
                try {
                    read(client, InputImage.fromFilePath(context, variant.uri), language)
                        .copy(preprocessingVariant = variant.variant)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    Log.w("NutritionLabelOcr", "On-device OCR failed for $language")
                    null
                }
            }
        }
    }

    private suspend fun read(recognizer: TextRecognizer, image: InputImage, language: OcrLanguage): OcrTextDocument =
        suspendCancellableCoroutine { continuation ->
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    if (!continuation.isActive) return@addOnSuccessListener
                    val boxes = result.textBlocks.flatMap { block ->
                        block.lines.mapNotNull { line ->
                            line.boundingBox?.let { bounds ->
                                OcrTextBox(
                                    text = line.text,
                                    left = bounds.left,
                                    top = bounds.top,
                                    right = bounds.right,
                                    bottom = bounds.bottom
                                )
                            }
                        }
                    }
                    continuation.resume(
                        OcrTextDocument(
                            language = language,
                            text = result.text,
                            boxes = boxes,
                            imageWidth = image.width,
                            imageHeight = image.height
                        )
                    )
                }
                .addOnFailureListener { error ->
                    if (continuation.isActive) continuation.resumeWithException(error)
                }
        }

    private fun recognizer(language: OcrLanguage): TextRecognizer = when (language) {
        OcrLanguage.ENGLISH -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        OcrLanguage.CHINESE -> TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        OcrLanguage.JAPANESE -> TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
        OcrLanguage.AUTO -> error("Auto is expanded before recognition")
    }
}

class DefaultNutritionLabelOcr(
    private val engine: TextRecognizerEngine,
    private val preprocessor: NutritionImagePreprocessor,
    private val parser: NutritionLabelParser = NutritionLabelParser()
) : NutritionLabelOcr {
    override suspend fun extract(images: List<Uri>, language: OcrLanguage, reused: Map<Uri, List<OcrTextDocument>>): OcrResult {
        if (images.isEmpty()) return OcrResult.Failed("Add at least one nutrition-label image.")
        val languages = if (language == OcrLanguage.AUTO) {
            listOf(OcrLanguage.ENGLISH, OcrLanguage.CHINESE, OcrLanguage.JAPANESE)
        } else listOf(language)
        val documents = mutableListOf<OcrTextDocument>()
        images.take(3).forEachIndexed { imageIndex, image ->
            currentCoroutineContext().ensureActive()
            val cached = reused[image]
            if (!cached.isNullOrEmpty() && cached.all { it.language in languages }) {
                documents += cached.map { it.copy(sourceImage = imageIndex) }
                return@forEachIndexed
            }
            val variants = runCatching { preprocessor.variants(image) }
                .getOrElse {
                    Log.w(TAG, "Could not prepare OCR image variants", it)
                    listOf(OcrVariantImage(image, OcrImageVariant.ORIGINAL, temporary = false))
                }
            try {
                languages.forEach { script ->
                    currentCoroutineContext().ensureActive()
                    val recognized = try {
                        engine.recognize(variants, script)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        Log.w(TAG, "Recognizer unavailable for $script")
                        emptyList()
                    }
                    recognized.filter { it.text.isNotBlank() }.map { document ->
                        document.copy(sourceImage = imageIndex, coverageScore = parser.documentScore(document))
                    }.maxByOrNull { it.coverageScore }?.let(documents::add)
                }
            } finally {
                variants.filter { it.temporary }.forEach { preprocessor.delete(it.uri) }
            }
        }
        currentCoroutineContext().ensureActive()
        if (documents.isEmpty()) return OcrResult.Failed("No text could be recognized from these images.")
        val review = parser.parse(documents)
        return if (review.proposals.isEmpty()) {
            OcrResult.Failed(review.warnings.firstOrNull() ?: "No nutrition values were recognized.")
        } else OcrResult.Success(review)
    }

    companion object { private const val TAG = "NutritionLabelOcr" }
}
