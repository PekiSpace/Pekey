package cz.pekey

// Testovací stojan pro gesta: skutečný kód GestureEngine.Index (vytažený skriptem stojan.sh
// z app/src/main/kotlin/cz/pekey/GestureEngine.kt) na syntetických tazích.
// Tah = středy kláves slova + šum (NOISE v šířkách klávesy) + zaoblení rohů (CH kol Chaikina,
// 0 = ostré rohy, 1 = rychlý tah přes středy, 2 = víc zaoblený). Na konci: classify + náhled.
import java.io.File
import java.util.Random

// Rozložení QWERTZ jako na telefonu (bez číselné řady, ta gesto neovlivní): klávesa 100 × 120 (poměr ze screenshotu)
val KW = 100; val KH = 120
val rows = listOf("qwertzuiop" to 0.0, "asdfghjkl" to 0.5, "yxcvbnm" to 1.5)
fun geometry(): KeyGeometry {
    val c = ArrayList<Int>(); val x = ArrayList<Int>(); val y = ArrayList<Int>()
    rows.forEachIndexed { r, (s, off) -> s.forEachIndexed { i, ch -> c.add(ch.code); x.add(((i + off) * KW).toInt()); y.add(r * KH) } }
    val n = c.size
    return KeyGeometry(10 * KW, 3 * KH, KW, KH, c.toIntArray(), x.toIntArray(), y.toIntArray(), IntArray(n) { KW }, IntArray(n) { KH })
}
fun center(ch: Char): Pair<Float, Float> {
    rows.forEachIndexed { r, (s, off) -> val i = s.indexOf(ch); if (i >= 0) return Pair(((i + off) * KW + KW / 2).toFloat(), (r * KH + KH / 2).toFloat()) }
    error("klávesa $ch")
}
// tah prstu: středy kláves (bez opakování), šum, zaoblení rohů (Chaikin 2×), hustě vzorkováno
fun gesture(word: String, noise: Double, rnd: Random): Pair<FloatArray, FloatArray> {
    val ls = word.map { DictReader.baseOf(it.code).toChar() }.filter { it in 'a'..'z' }
    var pts = ArrayList<Pair<Double, Double>>()
    var prev = ' '
    for (ch in ls) { if (ch == prev) continue; prev = ch; val (cx, cy) = center(ch)
        pts.add(Pair(cx + rnd.nextGaussian() * noise * KW, cy + rnd.nextGaussian() * noise * KW)) }
    repeat((System.getenv("CH") ?: "2").toInt()) {
        val q = ArrayList<Pair<Double, Double>>(); q.add(pts[0])
        for (i in 0 until pts.size - 1) { val a = pts[i]; val b = pts[i + 1]
            q.add(Pair(0.75 * a.first + 0.25 * b.first, 0.75 * a.second + 0.25 * b.second))
            q.add(Pair(0.25 * a.first + 0.75 * b.first, 0.25 * a.second + 0.75 * b.second)) }
        q.add(pts.last()); pts = q
    }
    val xs = ArrayList<Float>(); val ys = ArrayList<Float>()
    for (i in 0 until pts.size - 1) { val a = pts[i]; val b = pts[i + 1]
        for (t in 0 until 8) { xs.add((a.first + (b.first - a.first) * t / 8).toFloat()); ys.add((a.second + (b.second - a.second) * t / 8).toFloat()) } }
    xs.add(pts.last().first.toFloat()); ys.add(pts.last().second.toFloat())
    return Pair(xs.toFloatArray(), ys.toFloatArray())
}
fun merge(a: List<Pair<String, Double>>, b: List<Pair<String, Double>>, max: Int): List<Pair<String, Double>> {
    val m = HashMap<String, Double>(); for ((w, s) in a + b) if (s > (m[w] ?: -1e18)) m[w] = s
    return m.entries.sortedByDescending { it.value }.take(max).map { it.key to it.value }
}
fun main(args: Array<String>) {
    val data = File(args[0]).readBytes()
    val maxWords = args[1].toInt()
    val noise = args[2].toDouble(); val trials = args[3].toInt()
    val words = if (args[4].startsWith("@")) File(args[4].drop(1)).readLines().filter { it.isNotBlank() } else args.drop(4)
    val quiet = args[4].startsWith("@")
    val byLen = java.util.TreeMap<Int, IntArray>()
    val t0 = System.currentTimeMillis()
    val idx = GE.Index("cs", DictReader.read(data, maxWords), geometry())
    println("index ${System.currentTimeMillis() - t0} ms")
    val rnd = Random(7)
    var nsPrefix = 0L; var nsClassify = 0L; var calls = 0
    for (w in words) {
        var okFinal = 0; var okPrev = 0; var example = ""
        for (t in 0 until trials) {
            val (x, y) = gesture(w, noise, rnd)
            val t1 = System.nanoTime()
            val prev = idx.classifyPrefix(x, y, 8)
            val t2 = System.nanoTime()
            val cls = idx.classify(x, y, 8)
            val t3 = System.nanoTime()
            nsPrefix += t2 - t1; nsClassify += t3 - t2; calls++
            val fin = merge(cls, prev, 8)
            if (fin.firstOrNull()?.first == w) okFinal++
            if (prev.firstOrNull()?.first == w) okPrev++
            if (t == 0) example = "náhled ${prev.take(3).map { it.first }} | konec ${fin.take(3).map { it.first }}"
        }
        val b = byLen.getOrPut(minOf(w.length, 12) / 3 * 3) { IntArray(3) }; b[0] += okFinal; b[1] += okPrev; b[2] += trials
        if (!quiet) println("$w: konec $okFinal/$trials, náhled $okPrev/$trials   $example")
    }
    var a = 0; var c = 0; var n = 0
    for ((k, b) in byLen) { println("délka ${k}–${k + 2}: konec ${100 * b[0] / b[2]} %, náhled ${100 * b[1] / b[2]} %  (${b[2]})"); a += b[0]; c += b[1]; n += b[2] }
    println("celkem: konec ${100.0 * a / n} %, náhled ${100.0 * c / n} %")
    println("čas na gesto: náhled %.1f ms, konec %.1f ms".format(nsPrefix / 1e6 / calls, nsClassify / 1e6 / calls))
}
