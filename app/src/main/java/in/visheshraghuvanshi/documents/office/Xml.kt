package `in`.visheshraghuvanshi.documents.office

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/** Tiny DOM over XmlPullParser, enough for OOXML (prefixes are kept: "w:p", "a:t"...). */
class Node(val name: String, val attrs: Map<String, String>) {
    val children = mutableListOf<Node>()
    var text = ""
    fun attr(n: String) = attrs[n]
    fun child(n: String) = children.firstOrNull { it.name == n }
    fun kids(n: String) = children.filter { it.name == n }
    fun all(n: String): Sequence<Node> = sequence {
        for (c in children) { if (c.name == n) yield(c); yieldAll(c.all(n)) }
    }
}

/** [mixed] = true also keeps text nodes as ordered "#text" children (needed for ODF paragraphs with inline spans). */
fun parseXml(bytes: ByteArray, mixed: Boolean = false): Node {
    val p = Xml.newPullParser()
    p.setInput(ByteArrayInputStream(bytes), null)
    val stack = ArrayDeque<Node>()
    var root: Node? = null
    var ev = p.eventType
    while (ev != XmlPullParser.END_DOCUMENT) {
        when (ev) {
            XmlPullParser.START_TAG -> {
                val a = HashMap<String, String>()
                for (i in 0 until p.attributeCount) a[p.getAttributeName(i)] = p.getAttributeValue(i)
                val n = Node(p.name, a)
                stack.lastOrNull()?.children?.add(n)
                if (root == null) root = n
                stack.addLast(n)
            }
            XmlPullParser.TEXT -> stack.lastOrNull()?.let { it.text += p.text; if (mixed) it.children.add(Node("#text", emptyMap()).also { t -> t.text = p.text }) }
            XmlPullParser.END_TAG -> stack.removeLastOrNull()
        }
        ev = p.next()
    }
    return root ?: Node("empty", emptyMap())
}

fun readZip(input: InputStream, maxEntry: Int = 30_000_000): Map<String, ByteArray> {
    val m = LinkedHashMap<String, ByteArray>()
    ZipInputStream(input).use { z ->
        var e = z.nextEntry
        while (e != null) {
            if (!e.isDirectory) {
                val bytes = z.readBytes()
                if (bytes.size <= maxEntry) m[e.name] = bytes
            }
            e = z.nextEntry
        }
    }
    return m
}

fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
