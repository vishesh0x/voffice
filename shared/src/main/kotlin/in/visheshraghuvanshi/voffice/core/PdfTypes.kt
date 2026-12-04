package `in`.visheshraghuvanshi.voffice.core

// Plain data passed between the PDF screens and the Rust core.

/** One page of an edited document: source page index (-1 = blank) + extra rotation. */
data class PageEdit(val src: Int, val rotation: Int = 0)

enum class FType { TEXT, CHECK, CHOICE, RADIO }

/** One fillable AcroForm field. [value] is the text, "true"/"false" for check boxes, or the selected option. */
data class FormField(val name: String, val type: FType, val value: String, val options: List<String> = emptyList(),
                     val multiline: Boolean = false, val readOnly: Boolean = false, val page: Int = -1,
                     /** Size of the field on the page, in points (0 when unknown). */
                     val width: Float = 0f, val height: Float = 0f)

/** A picture of a field's value (straight RGBA, `width * height * 4` bytes), for text the standard PDF font cannot draw. */
class FieldPicture(val rgba: ByteArray, val width: Int, val height: Int)

/** A recognised line of text with its box in bitmap pixels. */
data class OcrLine(val text: String, val l: Int, val t: Int, val r: Int, val b: Int)

/** A freehand stroke in page space (0..1, origin top-left). */
data class Stroke(val pts: List<Pt>, val argb: Int, val widthPt: Float, val alpha: Float = 1f)

data class OutlineItem(val title: String, val page: Int, val level: Int)

/** A match rectangle in page space, 0..1, origin top-left. */
data class NRect(val l: Float, val t: Float, val r: Float, val b: Float)


/** Normalised corner points (0..1) in TL, TR, BR, BL order. */
data class Pt(val x: Float, val y: Float)
