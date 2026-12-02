package `in`.visheshraghuvanshi.documents.office

import org.junit.Assume.assumeTrue
import org.junit.Test

/** Not a correctness test: run with -Dbench=true to compare the engines on the host (numbers are indicative only, not a device). */
class EngineBenchmark {
    @Test fun compare() {
        assumeTrue(System.getenv("BENCH") == "1")
        val s = Sheet("B")
        for (r in 0 until 1000) {
            s.set(r, 0, (r + 1).toString()); s.set(r, 1, "=A${r + 1}*2")
            s.set(r, 2, "=SUM(A1:A${r + 1})"); s.set(r, 3, if (r == 0) "=B1" else "=D$r+B${r + 1}")
        }
        val visible = (0 until 40).flatMap { r -> (0 until 4).map { c -> r + 500 to c } }   // one screen of cells mid-sheet
        fun time(label: String, n: Int, f: () -> Unit) {
            repeat(3) { f() }
            val t0 = System.nanoTime(); repeat(n) { f() }
            println("$label: ${"%.2f".format((System.nanoTime() - t0) / 1e6 / n)} ms per screen")
        }
        time("kotlin shown()", 20) { visible.forEach { (r, c) -> s.shown(r, c) } }
        RustCore.engineFor(s).use { e -> time("rust shown() via JNA", 20) { visible.forEach { (r, c) -> e.shown(r.toUInt(), c.toUInt()) } } }
        RustCore.engineFor(s).use { e -> time("rust JNA call overhead (raw())", 200) { visible.forEach { (r, c) -> e.raw(r.toUInt(), c.toUInt()) } } }
    }
}
