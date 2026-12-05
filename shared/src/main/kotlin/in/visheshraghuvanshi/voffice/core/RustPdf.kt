package `in`.visheshraghuvanshi.voffice.core

import documents.core.OcrLineRec
import documents.core.PageEditRec
import documents.core.PdfImageEditor
import documents.core.PageMarksRec
import documents.core.RedactPageRec
import documents.core.ScanPdfBuilder
import documents.core.StampRec
import documents.core.StrokeRec
import documents.core.pdfAnnotate
import documents.core.pdfPageTexts
import documents.core.FieldPictureRec
import documents.core.pdfFillForm
import documents.core.pdfFormFields
import documents.core.pdfMerge
import documents.core.pdfOutline
import documents.core.pdfOrganize
import documents.core.pdfPageNumbers
import documents.core.pdfProtect
import documents.core.pdfRedact
import documents.core.pdfRotateAll
import documents.core.pdfSearch
import documents.core.pdfText
import documents.core.pdfUnlock
import documents.core.pdfWatermark
import documents.core.OutlineRec
import documents.core.pdfAddNote
import documents.core.pdfComments
import documents.core.pdfCrop
import documents.core.pdfEditComment
import documents.core.pdfMetadata
import documents.core.pdfSetMetadata
import documents.core.pdfSetOutline
import documents.core.pdfPageRows

/** PDF operations in the Rust core. Found by [PdfOps] through its class name, so keep the name and package. */
object RustPdf : PdfBackend {
    override fun merge(inputs: List<String>, output: String) = pdfMerge(inputs, output)

    override fun organize(input: String, edits: List<PageEdit>, output: String) =
        pdfOrganize(input, edits.map { PageEditRec(it.src, it.rotation) }, output)

    override fun rotateAll(input: String, degrees: Int, output: String) = pdfRotateAll(input, degrees, output)

    override fun watermark(input: String, text: String, output: String) = pdfWatermark(input, text, output)

    override fun crop(input: String, pages: List<Int>, l: Float, t: Float, r: Float, b: Float, output: String) =
        pdfCrop(input, pages.map { it.toUInt() }, l, t, r, b, output)
    override fun metadata(input: String) = pdfMetadata(input).map { it.key to it.value }
    override fun setMetadata(input: String, title: String, author: String, subject: String, keywords: String, output: String) =
        pdfSetMetadata(input, title, author, subject, keywords, output)
    override fun setOutline(input: String, marks: List<OutlineItem>, output: String) =
        pdfSetOutline(input, marks.map { OutlineRec(it.title, it.page, it.level.toUInt()) }, output)
    override fun comments(input: String) = pdfComments(input).map { PdfComment(it.page.toInt(), it.index.toInt(), it.kind, it.author, it.text, it.x, it.y) }
    override fun addNote(input: String, page: Int, x: Float, y: Float, text: String, author: String, output: String) =
        pdfAddNote(input, page.toUInt(), x, y, text, author, output)
    override fun editComment(input: String, page: Int, index: Int, text: String?, output: String) =
        pdfEditComment(input, page.toUInt(), index.toUInt(), text, output)

    override fun pageNumbers(input: String, output: String) = pdfPageNumbers(input, output)

    override fun annotate(input: String, strokes: Map<Int, List<Stroke>>, stamps: Map<Int, List<RawStamp>>, output: String) {
        val marks = (strokes.keys + stamps.keys).sorted().map { page ->
            PageMarksRec(
                page.toUInt(),
                strokes[page].orEmpty().map { s -> StrokeRec(s.pts.flatMap { listOf(it.x, it.y) }, s.argb.toUInt(), s.widthPt, s.alpha) },
                stamps[page].orEmpty().map { s -> StampRec(s.rgba, s.width.toUInt(), s.height.toUInt(), s.cx, s.cy, s.w) },
            )
        }
        pdfAnnotate(input, marks, output)
    }

    override fun redact(input: String, pages: Map<Int, ByteArray>, output: String) =
        pdfRedact(input, pages.toSortedMap().map { (page, jpeg) -> RedactPageRec(page.toUInt(), jpeg) }, output)

    override fun protect(input: String, password: String, output: String) = pdfProtect(input, password, output)

    override fun unlock(input: String, password: String, output: String) = pdfUnlock(input, password, output)

    override fun outline(input: String): List<OutlineItem> = pdfOutline(input).map { OutlineItem(it.title, it.page.coerceAtLeast(0), it.level.toInt()) }

    override fun search(input: String, query: String): Map<Int, List<NRect>> {
        val out = linkedMapOf<Int, List<NRect>>()
        for (hit in pdfSearch(input, query)) out[hit.page.toInt()] = hit.rects.chunked(4).map { NRect(it[0], it[1], it[2], it[3]) }
        return out
    }

    override fun formFields(input: String): List<FormField> = pdfFormFields(input).map {
        val type = when (it.kind) { "check" -> FType.CHECK; "radio" -> FType.RADIO; "choice" -> FType.CHOICE; else -> FType.TEXT }
        FormField(it.name, type, it.value, it.options, it.multiline, it.readOnly, it.page, it.width, it.height)
    }

    override fun fillForm(input: String, values: Map<String, String>, flatten: Boolean, output: String, pictures: Map<String, FieldPicture>): List<String> =
        pdfFillForm(input, values.keys.toList(), values.values.toList(), flatten, output,
            pictures.map { (name, p) -> FieldPictureRec(name, p.rgba, p.width.toUInt(), p.height.toUInt()) })

    override fun openImages(input: String): ImageEditor {
        val ed = PdfImageEditor.open(input)
        return object : ImageEditor {
            override fun images() = ed.images().map { PdfImage(it.id.toInt(), it.width.toInt(), it.height.toInt(), it.jpeg, it.comps.toInt(), it.recompressible) }

            override fun pixels(id: Int): PdfImagePixels = ed.pixels(id.toUInt()).let { PdfImagePixels(it.width.toInt(), it.height.toInt(), it.comps.toInt(), it.jpeg, it.data) }

            override fun replace(id: Int, jpeg: ByteArray) = ed.replace(id.toUInt(), jpeg)

            override fun save(output: String) = ed.save(output)
        }
    }

    override fun text(input: String, password: String): String = pdfText(input, password)
    override fun pageTexts(input: String, password: String): List<String> = pdfPageTexts(input, password)
    override fun pageRows(input: String, password: String) = pdfPageRows(input, password)

    override fun scanSink(): ScanSink {
        val builder = ScanPdfBuilder()
        return object : ScanSink {
            override fun addJpegPage(jpeg: ByteArray, a4: Boolean, lines: List<OcrLine>) =
                builder.addJpegPage(jpeg, a4, lines.map { OcrLineRec(it.text, it.l, it.t, it.r, it.b) })

            override fun finish(output: String) = builder.finish(output)
        }
    }
}
