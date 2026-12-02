package `in`.visheshraghuvanshi.documents.office

/** Rich Text Format reader/writer: paragraphs, bold/italic/underline, alignment, unicode escapes. */
object Rtf {
    private val skipDest = setOf("fonttbl", "colortbl", "stylesheet", "info", "pict", "header", "footer", "headerl", "headerr", "footerl", "footerr", "footnote",
        "generator", "listtable", "listoverridetable", "rsidtbl", "revtbl", "themedata", "colorschememapping", "datastore", "xmlnstbl", "latentstyles", "fldinst", "object")

    private data class St(var b: Boolean = false, var i: Boolean = false, var u: Boolean = false, var skip: Boolean = false, var uc: Int = 1, var fs: Int = 0,
                          var listText: Boolean = false)

    fun read(src: String): DocModel {
        if (!src.trimStart().startsWith("{\\rtf")) throw java.io.IOException("Not an RTF file")
        val paras = ArrayList<Para>(); var runs = ArrayList<Run>(); val sb = StringBuilder()
        val stack = ArrayList<St>(); var cur = St(); var align = 0; var maxFs = 0
        // A list label (\listtext / \pntext: "•", "1.") is not text: it only says the paragraph is a bulleted or numbered item.
        var listLabel = StringBuilder(); var listKind: PStyle? = null
        // Tables: paragraphs marked \intbl collect into cells (\cell) and rows (\row); the grid becomes one table block.
        var inTbl = false; val cell = StringBuilder(); var rowCells = ArrayList<String>(); val tableRows = ArrayList<List<String>>()
        fun flush() { if (sb.isNotEmpty()) { runs += Run(sb.toString(), cur.b, cur.i, cur.u); sb.clear() } }
        fun emitTable() {
            if (tableRows.isEmpty()) return
            val cols = tableRows.maxOf { it.size }
            paras += Para().also { it.table = TableData(tableRows.map { r -> r + List(cols - r.size) { "" } }) }
            tableRows.clear()
        }
        fun takeCellText() { flush(); if (cell.isNotEmpty()) cell.append('\n'); cell.append(Runs.plain(runs).trim()); runs = ArrayList(); maxFs = 0 }
        fun endPara() {
            if (inTbl) { takeCellText(); return }
            emitTable()
            flush()
            val n = Runs.norm(runs)
            val style = listKind ?: when { maxFs >= 44 -> PStyle.TITLE; maxFs >= 36 -> PStyle.H1; maxFs >= 30 -> PStyle.H2; else -> PStyle.BODY }
            paras += Para(style, n).also { it.align = align }
            runs = ArrayList(); maxFs = 0; listKind = null
        }
        fun put(s: String) {
            if (cur.listText) { listLabel.append(s); return }
            if (!cur.skip) { sb.append(s); if (s.isNotBlank()) maxFs = maxOf(maxFs, cur.fs) }
        }
        var k = 0; val n = src.length
        while (k < n) {
            val ch = src[k]
            when (ch) {
                '{' -> { stack += cur.copy(); k++ }
                '}' -> {
                    if (cur.listText && (stack.isEmpty() || !stack.last().listText)) {   // end of the label group
                        listKind = if (listLabel.any { it.isDigit() || it.isLetter() }) PStyle.NUMBER else PStyle.BULLET
                        listLabel = StringBuilder()
                    } else flush()
                    if (stack.isNotEmpty()) cur = stack.removeAt(stack.lastIndex); k++
                }
                '\r', '\n' -> k++
                '\\' -> {
                    k++; if (k >= n) break
                    val c = src[k]
                    when {
                        c == '\\' || c == '{' || c == '}' -> { put(c.toString()); k++ }
                        c == '\'' -> { val h = src.substring(k + 1, minOf(k + 3, n)).toIntOrNull(16); if (h != null) put(String(byteArrayOf(h.toByte()), charset("windows-1252"))); k += 3 }
                        c == '~' -> { put(" "); k++ }
                        c == '*' -> { cur.skip = true; k++ }
                        c == '-' || c == '_' || c == '|' || c == ':' -> k++
                        c.isLetter() -> {
                            var e = k; while (e < n && src[e].isLetter()) e++
                            val word = src.substring(k, e)
                            var neg = false; if (e < n && src[e] == '-') { neg = true; e++ }
                            val ds = e; while (e < n && src[e].isDigit()) e++
                            val num = if (e > ds) src.substring(ds, e).toInt() * (if (neg) -1 else 1) else null
                            if (e < n && src[e] == ' ') e++
                            k = e
                            when (word) {
                                "par", "sect" -> if (!cur.skip && !cur.listText) endPara()
                                "pard" -> { align = 0; if (!cur.listText) inTbl = false }
                                "listtext", "pntext" -> { cur.listText = true; listLabel = StringBuilder() }
                                "intbl" -> inTbl = true
                                "cell" -> if (!cur.skip) { takeCellText(); rowCells += cell.toString(); cell.clear() }
                                "row" -> if (!cur.skip) { if (rowCells.isNotEmpty()) tableRows += rowCells; rowCells = ArrayList(); inTbl = false }
                                "line" -> put(" "); "tab" -> put("\t")
                                "b" -> { flush(); cur.b = num != 0 }; "i" -> { flush(); cur.i = num != 0 }
                                "ul" -> { flush(); cur.u = num != 0 }; "ulnone" -> { flush(); cur.u = false }
                                "plain" -> { flush(); cur.b = false; cur.i = false; cur.u = false }
                                "qc" -> align = 1; "qr" -> align = 2; "qj" -> align = 3; "ql" -> align = 0
                                "fs" -> cur.fs = num ?: 0; "uc" -> cur.uc = num ?: 1
                                "emdash" -> put("—"); "endash" -> put("–"); "bullet" -> put("•"); "lquote" -> put("‘"); "rquote" -> put("’"); "ldblquote" -> put("“"); "rdblquote" -> put("”")
                                "u" -> {
                                    val code = (num ?: 63).let { if (it < 0) it + 65536 else it }
                                    put(code.toChar().toString())
                                    repeat(cur.uc) { if (k < n) { if (src.startsWith("\\'", k)) k += 4 else k++ } }
                                }
                                else -> if (word in skipDest) cur.skip = true
                            }
                        }
                        else -> k++
                    }
                }
                else -> { put(ch.toString()); k++ }
            }
        }
        inTbl = false
        if (runs.isNotEmpty() || sb.isNotEmpty()) endPara()
        emitTable()
        while (paras.size > 1 && paras.last().text.isEmpty()) paras.removeAt(paras.lastIndex)
        return DocModel(paras)
    }

    fun write(m: DocModel): String {
        val sb = StringBuilder("{\\rtf1\\ansi\\ansicpg1252\\deff0{\\fonttbl{\\f0\\fswiss Calibri;}}\\viewkind4\\uc1\n")
        fun esc(t: String): String { val o = StringBuilder(); for (ch in t) when { ch == '\\' -> o.append("\\\\"); ch == '{' -> o.append("\\{"); ch == '}' -> o.append("\\}"); ch == '\t' -> o.append("\\tab "); ch.code > 126 -> o.append("\\u").append(ch.code.toShort().toInt()).append('?'); else -> o.append(ch) }; return o.toString() }
        var num = 0
        for (p in m.flatText()) {
            num = if (p.style == PStyle.NUMBER) num + 1 else 0
            val fs = when (p.style) { PStyle.TITLE -> 52; PStyle.H1 -> 40; PStyle.H2 -> 32; PStyle.H3 -> 28; else -> 22 }
            val boldAll = p.style in setOf(PStyle.TITLE, PStyle.H1, PStyle.H2, PStyle.H3)
            sb.append("\\pard").append(when (p.align) { 1 -> "\\qc"; 2 -> "\\qr"; 3 -> "\\qj"; else -> "\\ql" }).append("\\sa120\\fs").append(fs).append(' ')
            if (p.style == PStyle.BULLET) sb.append("\\u8226? \\tab ") else if (p.style == PStyle.NUMBER) sb.append("$num.\\tab ")
            if (boldAll) sb.append("\\b ")
            if (p.style == PStyle.QUOTE) sb.append("\\i ")
            for (r in p.runs) {
                sb.append(if (r.b && !boldAll) "\\b " else "").append(if (r.i) "\\i " else "").append(if (r.u) "\\ul " else "")
                sb.append(esc(r.text))
                sb.append(if (r.u) "\\ulnone " else "").append(if (r.i && p.style != PStyle.QUOTE) "\\i0 " else "").append(if (r.b && !boldAll) "\\b0 " else "")
            }
            sb.append("\\b0\\i0\\par\n")
        }
        return sb.append("}").toString()
    }
}
