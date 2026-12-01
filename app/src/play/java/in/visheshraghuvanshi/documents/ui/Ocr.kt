package `in`.visheshraghuvanshi.documents.ui

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import `in`.visheshraghuvanshi.documents.core.OcrLine
import `in`.visheshraghuvanshi.documents.core.OcrScript
import kotlin.coroutines.resume

/** "play" flavour: bundled (offline) ML Kit text recognition for Latin, Devanagari, Chinese, Japanese and Korean. */
const val OCR_AVAILABLE = true

private val recognizers = HashMap<OcrScript, TextRecognizer>()

@Synchronized
private fun recognizer(script: OcrScript): TextRecognizer = recognizers.getOrPut(script) {
    when (script) {
        OcrScript.LATIN -> TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        OcrScript.DEVANAGARI -> TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
        OcrScript.CHINESE -> TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        OcrScript.JAPANESE -> TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
        OcrScript.KOREAN -> TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
    }
}

internal suspend fun ocr(bmp: Bitmap, script: OcrScript = OcrScript.LATIN): String = suspendCancellableCoroutine { c ->
    recognizer(script).process(InputImage.fromBitmap(bmp, 0))
        .addOnSuccessListener { c.resume(it.text) }.addOnFailureListener { c.resume("") }
}

internal suspend fun ocrLines(bmp: Bitmap, script: OcrScript = OcrScript.LATIN): List<OcrLine> = suspendCancellableCoroutine { c ->
    recognizer(script).process(InputImage.fromBitmap(bmp, 0))
        .addOnSuccessListener { t -> c.resume(t.textBlocks.flatMap { it.lines }.mapNotNull { l -> l.boundingBox?.let { OcrLine(l.text, it.left, it.top, it.right, it.bottom) } }) }
        .addOnFailureListener { c.resume(emptyList()) }
}
