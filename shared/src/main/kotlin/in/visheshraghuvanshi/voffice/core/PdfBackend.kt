package `in`.visheshraghuvanshi.voffice.core

/** Receives scanned pages one at a time and writes the PDF. */
interface ScanSink {
    fun addJpegPage(jpeg: ByteArray, a4: Boolean, lines: List<OcrLine>)
    fun finish(output: String)
}

/** A picture to place on a page: straight RGBA pixels, centre and width as fractions of the page (0..1, origin top left). */
class RawStamp(val rgba: ByteArray, val width: Int, val height: Int, val cx: Float, val cy: Float, val w: Float)

/** An image embedded in a PDF. [recompressible] is false for masks, soft-masked, indexed or CMYK images, which are left alone. */
class PdfImage(val id: Int, val width: Int, val height: Int, val jpeg: Boolean, val comps: Int, val recompressible: Boolean)

/** [data] is the JPEG file when [jpeg], otherwise raw interleaved 8-bit samples (comps = 1 gray, 3 RGB). */
class PdfImagePixels(val width: Int, val height: Int, val comps: Int, val jpeg: Boolean, val data: ByteArray)

interface ImageEditor {
    fun images(): List<PdfImage>
    fun pixels(id: Int): PdfImagePixels
    fun replace(id: Int, jpeg: ByteArray)
    fun save(output: String)
}

/**
 * PDF operations of the Rust core (src/rust/.../RustPdf.kt); [PdfOps] is the only caller. Paths are plain files.
 */
interface PdfBackend {
    fun merge(inputs: List<String>, output: String)
    fun organize(input: String, edits: List<PageEdit>, output: String)
    fun rotateAll(input: String, degrees: Int, output: String)
    fun watermark(input: String, text: String, output: String)
    fun pageNumbers(input: String, output: String)
    fun annotate(input: String, strokes: Map<Int, List<Stroke>>, stamps: Map<Int, List<RawStamp>>, output: String)
    /** Replaces each listed page (zero-based) by the JPEG bytes of it. */
    fun redact(input: String, pages: Map<Int, ByteArray>, output: String)
    fun protect(input: String, password: String, output: String)
    fun unlock(input: String, password: String, output: String)
    /** Bookmarks in reading order; [OutlineItem.page] is zero-based. */
    fun outline(input: String): List<OutlineItem>
    /** Pages (zero-based) that contain [query] (case-insensitive) with the boxes of the matches, in the page as displayed. */
    fun search(input: String, query: String): Map<Int, List<NRect>>
    fun formFields(input: String): List<FormField>
    /** Returns the names of the fields that could not take their value. A value the standard font cannot draw uses its picture
     *  from [pictures] (by field name) as its appearance. */
    fun fillForm(input: String, values: Map<String, String>, flatten: Boolean, output: String, pictures: Map<String, FieldPicture> = emptyMap()): List<String>
    fun openImages(input: String): ImageEditor
    /** All text of the PDF; [password] may be empty. */
    fun text(input: String, password: String): String
    /** Each page's text; [password] may be empty. */
    fun pageTexts(input: String, password: String): List<String>
    /** Each page's lines split into cells at wide gaps, for tables. */
    fun pageRows(input: String, password: String): List<List<List<String>>>
    fun scanSink(): ScanSink
    /** Crops pages (zero-based; empty = all): the share of the page as displayed to cut from each edge. */
    fun crop(input: String, pages: List<Int>, l: Float, t: Float, r: Float, b: Float, output: String)
    /** Document properties that are set: Title, Author, Subject, Keywords, Creator, Producer, CreationDate. */
    fun metadata(input: String): List<Pair<String, String>>
    fun setMetadata(input: String, title: String, author: String, subject: String, keywords: String, output: String)
    /** Replaces the bookmarks ([OutlineItem.page] zero-based); empty removes them. */
    fun setOutline(input: String, marks: List<OutlineItem>, output: String)
    /** Comment annotations (sticky notes, highlights, shapes…) page by page. */
    fun comments(input: String): List<PdfComment>
    fun addNote(input: String, page: Int, x: Float, y: Float, text: String, author: String, output: String)
    /** Changes a comment's text, or deletes it when [text] is null. */
    fun editComment(input: String, page: Int, index: Int, text: String?, output: String)
}

/** A comment annotation in a PDF; [index] is its place in the page's annotation list, [x], [y] where it is on the page (0..1). */
data class PdfComment(val page: Int, val index: Int, val kind: String, val author: String, val text: String, val x: Float, val y: Float)
