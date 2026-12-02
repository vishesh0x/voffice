package `in`.visheshraghuvanshi.voffice.ui

import android.graphics.Bitmap
import `in`.visheshraghuvanshi.voffice.core.OcrLine
import `in`.visheshraghuvanshi.voffice.core.OcrScript

/** "foss" flavour (F-Droid): no proprietary dependencies, so no OCR. Scanning, filters and PDF export still work. */
const val OCR_AVAILABLE = false

@Suppress("UNUSED_PARAMETER")
internal suspend fun ocr(bmp: Bitmap, script: OcrScript = OcrScript.LATIN): String = ""

@Suppress("UNUSED_PARAMETER")
internal suspend fun ocrLines(bmp: Bitmap, script: OcrScript = OcrScript.LATIN): List<OcrLine> = emptyList()
