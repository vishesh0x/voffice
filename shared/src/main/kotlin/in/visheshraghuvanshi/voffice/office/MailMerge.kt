package `in`.visheshraghuvanshi.voffice.office

/**
 * Mail merge: a document with «Field» placeholders filled from the rows of a data file (CSV, Excel, ODS). The data's first row
 * names the fields; each later row makes one copy of the document. In .docx the placeholders are saved as MERGEFIELD fields, so
 * Word and LibreOffice see them as merge fields too.
 */
object MailMerge {
    val FIELD = Regex("«([^«»\\n]{1,64})»")
    fun mark(name: String) = "«${name.trim()}»"

    /** The field names used in the document (body, tables, header and footer), in order of first use. */
    fun fields(m: DocModel): List<String> {
        val out = LinkedHashSet<String>()
        fun scan(t: String) = FIELD.findAll(t).forEach { out += it.groupValues[1].trim() }
        scan(m.header); scan(m.footer); if (m.firstPage) { scan(m.firstHeader); scan(m.firstFooter) }
        for (p in m.paras) { scan(p.text); p.table?.cells?.forEach { r -> r.forEach { scan(it) } } }
        return out.toList()
    }

    /** The data of [sheet]: its first row as the field names, and every later non-blank row as a record. */
    fun records(sheet: Sheet): Pair<List<String>, List<Map<String, String>>> {
        val cols = sheet.cols; val rows = sheet.rows
        if (rows == 0 || cols == 0) return emptyList<String>() to emptyList()
        // A name that repeats an earlier column's gets a number ("City (2)"), so neither column hides the other.
        val seen = HashMap<String, Int>()
        val names = (0 until cols).map { c -> sheet.shown(0, c).trim() }.map { n ->
            if (n.isEmpty()) n else { val k = n.lowercase(); val i = (seen[k] ?: 0) + 1; seen[k] = i; if (i == 1) n else "$n ($i)" }
        }
        val recs = (1 until rows).mapNotNull { r ->
            val vals = (0 until cols).map { c -> sheet.shown(r, c) }
            if (vals.all { it.isBlank() }) null else names.indices.filter { names[it].isNotEmpty() }.associate { names[it] to vals[it] }
        }
        return names.filter { it.isNotEmpty() } to recs
    }

    /** [text] with each «Field» replaced by the record's value (names match ignoring case and spaces at the ends); unknown fields stay. */
    fun fill(text: String, rec: Map<String, String>): String {
        if (!text.contains('«')) return text
        val low = rec.entries.associate { it.key.trim().lowercase() to it.value }
        return FIELD.replace(text) { mr -> low[mr.groupValues[1].trim().lowercase()] ?: mr.value }
    }

    private fun fillRuns(runs: List<Run>, rec: Map<String, String>): List<Run> {
        val t = Runs.plain(runs); val f = fill(t, rec)
        if (f == t) return runs
        // Field by field from the end, so each value takes the format of its placeholder's first character.
        var out = runs
        for (mr in FIELD.findAll(t).toList().asReversed()) {
            val v = rec.entries.firstOrNull { it.key.trim().equals(mr.groupValues[1].trim(), true) }?.value ?: continue
            val fmt = Runs.formatAt(out, mr.range.first + 1)
            out = Runs.slice(out, 0, mr.range.first) + listOf(fmt.copy(text = v)) + Runs.slice(out, mr.range.last + 1, Int.MAX_VALUE)
        }
        return Runs.norm(out)
    }

    /** One copy of [m] filled from [rec]. */
    fun fillDoc(m: DocModel, rec: Map<String, String>): DocModel = merge(m, listOf(rec))

    /** A new document with one filled copy of [m] per record, each starting on a new page. */
    fun merge(m: DocModel, records: List<Map<String, String>>): DocModel {
        val snap = m.snapshot()
        val paras = ArrayList<Para>()
        for ((i, rec) in records.withIndex()) {
            snap.forEachIndexed { k, s ->
                val n = m.footnotes.size
                val runs = if (n == 0 || i == 0) s.runs else s.runs.map { r -> r.copy(text = Notes.split(r.text, n).joinToString("") { (t, k) -> if (k == 0) t else Notes.sup(k + i * n) }) }
                val p = s.copy(runs = fillRuns(runs, rec), table = s.table?.let { t -> t.copy(rows = t.rows.map { r -> r.map { fill(it, rec) } }, rich = emptyMap()) }).toPara()
                if (k == 0 && i > 0) p.pageBreak = true
                paras += p
            }
        }
        val out = DocModel(paras, m.looks)
        val one = records.singleOrNull()
        out.header = one?.let { fill(m.header, it) } ?: m.header
        out.footer = one?.let { fill(m.footer, it) } ?: m.footer
        out.firstPage = m.firstPage; out.watermark = m.watermark
        out.firstHeader = one?.let { fill(m.firstHeader, it) } ?: m.firstHeader
        out.firstFooter = one?.let { fill(m.firstFooter, it) } ?: m.firstFooter
        // Footnotes are numbered across the whole document: copy i's notes follow copy i-1's.
        for (rec in records) out.footnotes.addAll(m.footnotes.map { fill(it, rec) })
        return out
    }
}
