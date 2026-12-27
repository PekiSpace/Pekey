/*
 * Rozpoznávání psaní gesty pro Pekey.
 *
 * Algoritmus vychází ze StatisticalGlideTypingClassifier z projektu FlorisBoard
 * (Copyright The FlorisBoard Contributors, Apache License 2.0,
 * https://github.com/florisboard/florisboard), který dále vychází z rozboru
 * Étienna Desticourta pro AnySoftKeyboard. Upraveno pro Pekey: vlastní čtení
 * slovníků, převzorkování na pevný počet bodů, skóre v logaritmech a čeština
 * s diakritikou (č se kreslí přes klávesu c).
 *
 * Licensed under the Apache License, Version 2.0:
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package cz.pekey

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Převede tah prstem přes klávesy na nejpravděpodobnější slova.
 * Veškerá těžká práce běží na vlastním vlákně, výsledek se vrací na hlavní vlákno.
 */
class GestureEngine(private val ctx: Context) {

    /** Výsledek rozpoznání. [ready] = false, když se slovník teprve načítá nebo chybí. */
    class Result(
        val words: List<String>,
        val ready: Boolean,
        val error: String = "",
        /** Skóre ke slovům ve [words] (logaritmus pravděpodobnosti, vyšší = lepší). */
        val scores: List<Double> = emptyList()
    )

    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    // Následující stav používá jen vlákno [worker].
    private val lists = HashMap<String, DictReader.WordList>()
    private val failed = HashMap<String, String>()
    private var geometry: KeyGeometry? = null

    /** Indexy pro hlavní a druhý jazyk („cs:150000“, „en:60000“). */
    private val indices = HashMap<String, Index>()

    /** Naučená slova mají vlastní malý index, aby se kvůli nim nemusel přestavovat celý slovník. */
    private val userWords = UserWords.get(ctx)
    private var userIndex: Index? = null
    private var userLang = ""
    private var userVersion = -1
    private var usageVersion = -1

    fun setGeometry(g: KeyGeometry) {
        worker.execute {
            geometry = g
            indices.clear()
            userIndex = null
            userVersion = -1
            usageVersion = -1
        }
    }

    /** Dopředu načte slovník pro jazyk (např. "cs_CZ"), aby první gesto nečekalo. */
    fun prepare(language: String?, second: String? = null) {
        worker.execute {
            runCatching {
                val lang = langOf(language)
                indexFor(lang, MAX_WORDS)
                secondOf(lang, second)?.let { indexFor(it, SECOND_MAX_WORDS) }
                keepOnly(lang, secondOf(lang, second))
            }
        }
    }

    private fun secondOf(lang: String, second: String?): String? =
        second?.substringBefore('_')?.lowercase()?.takeIf { it.isNotEmpty() && it != lang }

    /** Uvolní indexy a slovníky jazyků, které se teď nepoužívají. */
    private fun keepOnly(lang: String, second: String?) {
        val keys = setOfNotNull("$lang:$MAX_WORDS", second?.let { "$it:$SECOND_MAX_WORDS" })
        indices.keys.retainAll(keys)
        lists.keys.retainAll(keys)
    }

    fun recognize(
        xs: FloatArray,
        ys: FloatArray,
        count: Int,
        language: String?,
        max: Int,
        second: String? = null,
        prefix: Boolean = false,
        callback: (Result) -> Unit
    ) {
        val px = xs.copyOf(count)
        val py = ys.copyOf(count)
        worker.execute {
            val result = try {
                val lang = langOf(language)
                val idx = indexFor(lang, MAX_WORDS)
                if (idx == null) {
                    Result(emptyList(), false, failed["$lang:$MAX_WORDS"] ?: "")
                } else {
                    // během tahu (prefix): dosavadní dráha je začátek slova, hledá se celé slovo;
                    // na konci tahu celá slova i začátky slov, aby se zapsalo to, co ukazoval náhled
                    fun classifyIn(i: Index) = if (prefix) {
                        i.classifyPrefix(px, py, max)
                    } else {
                        merge(i.classify(px, py, max), i.classifyPrefix(px, py, max), max)
                    }
                    val fromDict = classifyIn(idx)
                    val own = userIndexFor(lang)?.let { classifyIn(it) }.orEmpty()
                    // druhý jazyk s menším slovníkem a penalizací: vyhraje jen jasně lepší tah
                    val other = secondOf(lang, second)?.let { indexFor(it, SECOND_MAX_WORDS) }
                        ?.let { classifyIn(it) }?.map { it.first to it.second - SECOND_PENALTY }.orEmpty()
                    keepOnly(lang, secondOf(lang, second))
                    val merged = merge(fromDict + other, own, max)
                    Result(merged.map { it.first }, true, "", merged.map { it.second })
                }
            } catch (t: Throwable) {
                Result(emptyList(), true, "${t.javaClass.simpleName}: ${t.message}")
            }
            main.post { callback(result) }
        }
    }

    fun close() {
        worker.shutdownNow()
    }

    // ---- načítání ----

    private fun langOf(language: String?): String =
        language?.substringBefore('_')?.lowercase()?.ifEmpty { null } ?: "cs"

    private fun indexFor(lang: String, limit: Int): Index? {
        val g = geometry ?: return null
        val key = "$lang:$limit"
        indices[key]?.let { return it }
        val list = wordsFor(lang, limit) ?: return null
        return Index(lang, list, g).also { indices[key] = it }
    }

    /**
     * Osobní index: naučená slova a slova (i ze slovníku), která často píšeš.
     * Dostanou vyšší četnost než ve slovníku, takže je gesto najde, i když je slovník
     * má nízko (jako osobní jazykový model v Gboardu). Při shodě vyhraje lepší skóre.
     */
    private fun userIndexFor(lang: String): Index? {
        val g = geometry ?: return null
        val v = userWords.version
        val u = userWords.usageVersion
        if (userLang == lang && userVersion == v && usageVersion == u) return userIndex
        userLang = lang
        userVersion = v
        usageVersion = u
        val freqs = LinkedHashMap<String, Pair<String, Int>>()
        for ((w, n) in userWords.learned(lang)) {
            freqs[w.lowercase()] = w to (USER_FREQ_BASE + USER_FREQ_STEP * n).coerceAtMost(255)
        }
        for ((w, n) in userWords.frequentWords(lang, PERSONAL_MAX, PERSONAL_MIN_USES)) {
            val f = (PERSONAL_FREQ_BASE + PERSONAL_FREQ_LOG * ln(1.0 + n)).toInt().coerceAtMost(255)
            val old = freqs[w.lowercase()]
            if (old == null || old.second < f) freqs[w.lowercase()] = (old?.first ?: w) to f
        }
        userIndex = if (freqs.isEmpty()) {
            null
        } else {
            val items = freqs.values.toList()
            val list = DictReader.WordList(
                Array(items.size) { items[it].first },
                IntArray(items.size) { items[it].second }
            )
            Index(lang, list, g)
        }
        return userIndex
    }

    /** Spojí výsledky ze slovníku a z naučených slov podle skóre. */
    private fun merge(
        a: List<Pair<String, Double>>,
        b: List<Pair<String, Double>>,
        max: Int
    ): List<Pair<String, Double>> {
        val seen = HashSet<String>()
        return (a + b).sortedByDescending { it.second }
            .filter { seen.add(it.first.lowercase()) }
            .take(max)
    }

    private fun wordsFor(lang: String, limit: Int): DictReader.WordList? {
        val key = "$lang:$limit"
        lists[key]?.let { return it }
        if (failed.containsKey(key)) return null
        return try {
            val data = loadDict(lang) ?: throw IllegalStateException("Chybí slovník pro „$lang“")
            DictReader.read(data, limit).also { lists[key] = it }
        } catch (t: Throwable) {
            failed[key] = t.message ?: t.javaClass.simpleName
            null
        }
    }

    /** Přednost má slovník přidaný v aplikaci, jinak ten přibalený v APK. */
    private fun loadDict(lang: String): ByteArray? {
        val added = File(ctx.filesDir, "dicts").listFiles { f ->
            f.isFile && f.name.endsWith(".dict") &&
                f.name.removeSuffix(".dict").removePrefix("main_")
                    .substringBefore('_').lowercase() == lang
        }?.minByOrNull { it.name }
        if (added != null) return added.readBytes()
        return try {
            ctx.assets.open("dicts/main_$lang.dict").use { it.readBytes() }
        } catch (_: Exception) {
            null
        }
    }

    // ---- klasifikace ----

    /** Slova připravená pro konkrétní rozložení kláves. */
    private class Index(val lang: String, private val list: DictReader.WordList, g: KeyGeometry) {

        private val centerX = HashMap<Int, Float>()
        private val centerY = HashMap<Int, Float>()
        /**
         * Jen písmenné klávesy (geometrie obsahuje i číslice, interpunkci a mezerník);
         * bez kláves s diakritikou (česká horní řada): slova se kreslí přes základní písmena.
         */
        private val keyCodes = g.codes.filter {
            Character.isLetter(it) && DictReader.baseOf(it).let { b -> b == it || b !in 'a'.code..'z'.code }
        }.toIntArray()
        private val keyW: Float
        private val keyH: Float
        private val radius: Float
        private val minStep: Float

        /** Písmena kláves pro každé slovo (bez apostrofů). */
        private val letters: Array<IntArray>

        /** Délka ideální dráhy každého slova. */
        private val idealLength: FloatArray

        /** Slova podle dvojice (první klávesa, poslední klávesa). */
        private val byEnds = HashMap<Int, IntArray>()

        init {
            for (i in g.codes.indices) {
                centerX[g.codes[i]] = g.xs[i] + g.widths[i] / 2f
                centerY[g.codes[i]] = g.ys[i] + g.heights[i] / 2f
            }
            keyW = g.keyWidth.toFloat()
            keyH = g.keyHeight.toFloat()
            radius = min(keyW, keyH)
            minStep = keyW / 4f

            val n = list.words.size
            letters = Array(n) { i ->
                val w = list.words[i]
                val out = ArrayList<Int>(w.length)
                var k = 0
                while (k < w.length) {
                    val cp = w.codePointAt(k)
                    val b = DictReader.baseOf(cp)
                    if (b > 0 && centerX.containsKey(b)) out.add(b)
                    k += Character.charCount(cp)
                }
                out.toIntArray()
            }
            idealLength = FloatArray(n) { i -> pathLength(letters[i]) }

            val groups = HashMap<Int, ArrayList<Int>>()
            for (i in 0 until n) {
                val l = letters[i]
                if (l.size < 2) continue
                groups.getOrPut(pair(l[0], l[l.size - 1])) { ArrayList() }.add(i)
            }
            for ((k, v) in groups) byEnds[k] = v.toIntArray()
        }

        private fun pair(a: Int, b: Int) = (a shl 16) or b

        /**
         * Předpony častých slov pro náhled během tahu: (první klávesa, klávesa na konci
         * předpony) → id slova * 32 + délka předpony. Staví se až při prvním náhledu.
         */
        private val byPrefix: HashMap<Int, IntArray> by lazy {
            val groups = HashMap<Int, IntList>()
            val n = min(letters.size, PREFIX_WORDS)
            for (i in 0 until n) {
                val l = letters[i]
                if (l.size < 2) continue
                for (k in 2..min(l.size, 31)) {
                    groups.getOrPut(pair(l[0], l[k - 1])) { IntList() }.add(i * 32 + k)
                }
            }
            HashMap<Int, IntArray>(groups.size * 2).also { m -> for ((key, v) in groups) m[key] = v.toArray() }
        }

        /** Body tahu bez šumu prstu (body blíž než čtvrt klávesy od předchozího se zahodí). */
        private fun userPath(rawX: FloatArray, rawY: FloatArray): Path {
            val user = Path()
            for (i in rawX.indices) {
                if (user.size == 0 ||
                    dist(user.lastX(), user.lastY(), rawX[i], rawY[i]) > minStep ||
                    i == rawX.size - 1
                ) {
                    user.add(rawX[i], rawY[i])
                }
            }
            return user
        }

        /**
         * Náhled během tahu (jako Gboard): dosavadní dráha se porovná se začátky slov,
         * takže se ukazuje celé slovo, ne jen písmena, přes která prst zatím jel.
         * Rozhoduje shoda tahu se začátkem slova a četnost celého slova; slovo, které
         * tahem právě končí, má malou výhodu před delšími.
         */
        fun classifyPrefix(rawX: FloatArray, rawY: FloatArray, max: Int): List<Pair<String, Double>> {
            val path = userPath(rawX, rawY)
            if (path.size < 2) return emptyList()
            val userLength = path.length()
            val userSampled = path.resample(SAMPLES)
            val userShape = userSampled.normalized()
            val starts = nearestKeys(path.xs[0], path.ys[0])
            val ends = nearestKeys(path.lastX(), path.lastY())
            val scores = HashMap<Int, Double>()
            for (s in starts) for (e in ends) {
                val codes = byPrefix[pair(s, e)] ?: continue
                for (code in codes) {
                    val id = code ushr 5
                    val k = code and 31
                    val full = letters[id]
                    val l = if (k == full.size) full else full.copyOf(k)
                    val len = if (k == full.size) idealLength[id] else pathLength(l)
                    if (abs(userLength - len) > LENGTH_THRESHOLD * radius + LENGTH_REL * len) continue
                    var score = Double.NEGATIVE_INFINITY
                    for (ideal in idealPaths(l)) {
                        val sampled = ideal.resample(SAMPLES)
                        val shape = shapeDistance(sampled.normalized(), userShape)
                        val location = locationDistance(sampled, userSampled)
                        val s1 = logGauss(shape, SHAPE_STD) +
                            LOCATION_WEIGHT * logGauss(location, LOCATION_STD * radius)
                        if (s1 > score) score = s1
                    }
                    score += FREQ_WEIGHT * ln((list.freqs[id] + 1) / 256.0)
                    val ds = dist(path.xs[0], path.ys[0], centerX[l[0]]!!, centerY[l[0]]!!) / (END_STD * keyW)
                    val de = dist(path.lastX(), path.lastY(), centerX[l[k - 1]]!!, centerY[l[k - 1]]!!) / (END_STD * keyW)
                    score -= 0.5 * (ds * ds + de * de) * END_WEIGHT
                    if (k < full.size) score -= COMPLETION_PENALTY
                    val old = scores[id]
                    if (old == null || score > old) scores[id] = score
                }
            }
            val best = ArrayList<Pair<String, Double>>()
            for ((id, score) in scores) insert(best, list.words[id] to score, max)
            return best
        }

        private fun pathLength(l: IntArray): Float {
            var len = 0f
            for (i in 1 until l.size) {
                len += dist(centerX[l[i - 1]]!!, centerY[l[i - 1]]!!, centerX[l[i]]!!, centerY[l[i]]!!)
            }
            return len
        }

        fun classify(rawX: FloatArray, rawY: FloatArray, max: Int): List<Pair<String, Double>> {
            val user = userPath(rawX, rawY)
            if (user.size < 2) return emptyList()

            // prst na konci tahu často ještě kus dojede, než se zvedne: zkouší se
            // i dráha s ořezaným koncem (o půl a o celou klávesu), s malou penalizací
            val variants = ArrayList<Pair<Path, Double>>()
            variants.add(user to 0.0)
            for (k in TRIM_KEYS) {
                user.trimEnd(k * keyW)?.let { variants.add(it to TRIM_PENALTY) }
            }

            val scores = HashMap<Int, Double>()
            for ((path, penalty) in variants) {
                val userLength = path.length()
                val userSampled = path.resample(SAMPLES)
                val userShape = userSampled.normalized()
                val starts = nearestKeys(path.xs[0], path.ys[0])
                val ends = nearestKeys(path.lastX(), path.lastY())
                for (s in starts) for (e in ends) {
                    val ids = byEnds[pair(s, e)] ?: continue
                    for (id in ids) {
                        if (abs(userLength - idealLength[id]) > LENGTH_THRESHOLD * radius + LENGTH_REL * idealLength[id]) continue
                        var score = Double.NEGATIVE_INFINITY
                        for (ideal in idealPaths(letters[id])) {
                            val sampled = ideal.resample(SAMPLES)
                            val shape = shapeDistance(sampled.normalized(), userShape)
                            val location = locationDistance(sampled, userSampled)
                            val s1 = logGauss(shape, SHAPE_STD) +
                                LOCATION_WEIGHT * logGauss(location, LOCATION_STD * radius)
                            if (s1 > score) score = s1
                        }
                        // váha četnosti vyladěná simulací gest s šumem (tools/gesta/sim.py)
                        score += FREQ_WEIGHT * ln((list.freqs[id] + 1) / 256.0) - penalty
                        // začátek a konec tahu proti první a poslední klávese slova: u krátkých
                        // slov rozhodují (máš × má × na, mám × mém); vyladěno v tools/gesta/sim6.py
                        val first = letters[id][0]
                        val last = letters[id][letters[id].size - 1]
                        val ds = dist(path.xs[0], path.ys[0], centerX[first]!!, centerY[first]!!) / (END_STD * keyW)
                        val de = dist(path.lastX(), path.lastY(), centerX[last]!!, centerY[last]!!) / (END_STD * keyW)
                        score -= 0.5 * (ds * ds + de * de) * END_WEIGHT
                        val old = scores[id]
                        if (old == null || score > old) scores[id] = score
                    }
                }
            }

            val best = ArrayList<Pair<String, Double>>()
            for ((id, score) in scores) insert(best, list.words[id] to score, max)
            return best
        }

        private fun insert(best: ArrayList<Pair<String, Double>>, item: Pair<String, Double>, max: Int) {
            var i = 0
            while (i < best.size && best[i].second >= item.second) i++
            if (i >= max) return
            best.add(i, item)
            if (best.size > max) best.removeAt(best.size - 1)
        }

        /** Dvě klávesy nejblíž bodu. */
        private fun nearestKeys(x: Float, y: Float): List<Int> =
            keyCodes.sortedBy { dist(centerX[it]!!, centerY[it]!!, x, y) }.take(2)

        /**
         * Ideální dráha přes středy kláves; u zdvojených písmen i varianta se smyčkou.
         * Ke každé ještě zaoblená varianta: rychlý tah přes středy kláves zaobluje rohy a bod po
         * bodu se pak s ostrou dráhou rozjede (dlouhá slova). Bere se lepší shoda.
         */
        private fun idealPaths(l: IntArray): List<Path> {
            val plain = Path()
            val loops = Path()
            var hasLoops = false
            var prev = -1
            for (c in l) {
                val cx = centerX[c]!!
                val cy = centerY[c]!!
                if (c == prev) {
                    val dx = keyW / 4f
                    val dy = keyH / 4f
                    loops.add(cx + dx, cy + dy)
                    loops.add(cx + dx, cy - dy)
                    loops.add(cx - dx, cy - dy)
                    loops.add(cx - dx, cy + dy)
                    hasLoops = true
                } else {
                    plain.add(cx, cy)
                    loops.add(cx, cy)
                }
                prev = c
            }
            return if (hasLoops) listOf(plain, loops, rounded(plain), rounded(loops))
            else listOf(plain, rounded(plain))
        }

        /** Jedno kolo Chaikinova zaoblení: roh se nahradí dvěma body na sousedních úsecích. */
        private fun rounded(p: Path): Path {
            if (p.size < 3) return p
            val q = Path(p.size * 2)
            q.add(p.xs[0], p.ys[0])
            for (i in 0 until p.size - 1) {
                val ax = p.xs[i]
                val ay = p.ys[i]
                val bx = p.xs[i + 1]
                val by = p.ys[i + 1]
                q.add(ax + (bx - ax) * CORNER_CUT, ay + (by - ay) * CORNER_CUT)
                q.add(ax + (bx - ax) * (1 - CORNER_CUT), ay + (by - ay) * (1 - CORNER_CUT))
            }
            q.add(p.xs[p.size - 1], p.ys[p.size - 1])
            return q
        }

        private fun shapeDistance(a: Path, b: Path): Float {
            var total = 0f
            for (i in 0 until SAMPLES) total += dist(a.xs[i], a.ys[i], b.xs[i], b.ys[i])
            return total
        }

        private fun locationDistance(a: Path, b: Path): Float {
            var total = 0f
            for (i in 0 until SAMPLES) total += abs(a.xs[i] - b.xs[i]) + abs(a.ys[i] - b.ys[i])
            return total / SAMPLES / 2
        }

        private fun logGauss(value: Float, std: Float): Double {
            val z = value / std.toDouble()
            return -0.5 * z * z - ln(std * sqrt(2 * PI))
        }
    }

    /** Rostoucí pole čísel (bez krabicování). */
    private class IntList {
        private var a = IntArray(8)
        private var n = 0
        fun add(v: Int) {
            if (n == a.size) a = a.copyOf(n * 2)
            a[n++] = v
        }
        fun toArray(): IntArray = a.copyOf(n)
    }

    /** Lomená čára. */
    private class Path(capacity: Int = 64) {
        var xs = FloatArray(capacity)
        var ys = FloatArray(capacity)
        var size = 0

        fun add(x: Float, y: Float) {
            if (size == xs.size) {
                xs = xs.copyOf(size * 2)
                ys = ys.copyOf(size * 2)
            }
            xs[size] = x
            ys[size] = y
            size++
        }

        fun lastX() = xs[size - 1]
        fun lastY() = ys[size - 1]

        fun length(): Float {
            var len = 0f
            for (i in 1 until size) len += dist(xs[i - 1], ys[i - 1], xs[i], ys[i])
            return len
        }

        /** Přesně [n] bodů rovnoměrně rozložených po délce dráhy. */
        fun resample(n: Int): Path {
            val out = Path(n)
            val total = length()
            if (size < 2 || total <= 0f) {
                repeat(n) { out.add(xs[0], ys[0]) }
                return out
            }
            val step = total / (n - 1)
            out.add(xs[0], ys[0])
            var seg = 1
            var segStart = 0f
            var segLen = dist(xs[0], ys[0], xs[1], ys[1])
            for (k in 1 until n - 1) {
                val target = k * step
                while (seg < size - 1 && segStart + segLen < target) {
                    segStart += segLen
                    seg++
                    segLen = dist(xs[seg - 1], ys[seg - 1], xs[seg], ys[seg])
                }
                val t = if (segLen > 0f) ((target - segStart) / segLen).coerceIn(0f, 1f) else 0f
                out.add(
                    xs[seg - 1] + (xs[seg] - xs[seg - 1]) * t,
                    ys[seg - 1] + (ys[seg] - ys[seg - 1]) * t
                )
            }
            out.add(lastX(), lastY())
            return out
        }

        /** Dráha bez posledního kusu délky [cut]; null, když je na to krátká. */
        fun trimEnd(cut: Float): Path? {
            val total = length()
            if (size < 2 || total <= cut * 1.5f) return null
            val target = total - cut
            val out = Path(size)
            var walked = 0f
            out.add(xs[0], ys[0])
            for (i in 1 until size) {
                val seg = dist(xs[i - 1], ys[i - 1], xs[i], ys[i])
                if (walked + seg >= target) {
                    val t = if (seg > 0f) (target - walked) / seg else 0f
                    out.add(xs[i - 1] + (xs[i] - xs[i - 1]) * t, ys[i - 1] + (ys[i] - ys[i - 1]) * t)
                    return out
                }
                walked += seg
                out.add(xs[i], ys[i])
            }
            return out
        }

        /** Posune do středu a zmenší tak, aby delší strana ohraničení měla délku 1. */
        fun normalized(): Path {
            var minX = Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE
            for (i in 0 until size) {
                minX = min(minX, xs[i]); maxX = max(maxX, xs[i])
                minY = min(minY, ys[i]); maxY = max(maxY, ys[i])
            }
            val side = max(max(maxX - minX, maxY - minY), 0.00001f)
            val cx = (minX + maxX) / 2f
            val cy = (minY + maxY) / 2f
            val out = Path(size)
            for (i in 0 until size) out.add((xs[i] - cx) / side, (ys[i] - cy) / side)
            return out
        }
    }

    private companion object {
        /**
         * Kolik nejčastějších slov ze slovníku se použije pro gesta. 1.49 brala celý slovník
         * (400 000) a gesta byla na telefonu znát pomalá; vzácná slova se pak píšou ťukáním.
         */
        const val MAX_WORDS = 150_000

        /** Slovník druhého jazyka pro gesta: jen nejčastější slova (rychlost a paměť). */
        const val SECOND_MAX_WORDS = 60_000

        /** Penalizace skóre slov z druhého jazyka. */
        const val SECOND_PENALTY = 1.5

        /** Četnost naučeného slova pro gesta: základ + krok za každé použití (max. 255). */
        const val USER_FREQ_BASE = 150
        const val USER_FREQ_STEP = 15

        /** Často psaná slova: od kolika použití, kolik nejvíc a jejich četnost pro gesta. */
        const val PERSONAL_MIN_USES = 2
        const val PERSONAL_MAX = 3000
        const val PERSONAL_FREQ_BASE = 150.0
        const val PERSONAL_FREQ_LOG = 28.0

        /** Počet bodů, na které se převzorkuje každá dráha. */
        const val SAMPLES = 100

        /** Váha polohy tahu proti tvaru (simulace: 2 lepší než 1 i 3). */
        const val LOCATION_WEIGHT = 2.0

        /** Ořezání konce tahu (v klávesách) a penalizace za ořezanou variantu. */
        val TRIM_KEYS = floatArrayOf(0.5f, 1.0f)
        const val TRIM_PENALTY = 0.5

        /** Začátek/konec tahu: odchylka (v šířkách klávesy) a váha proti první/poslední klávese slova. */
        const val END_STD = 0.5f
        const val END_WEIGHT = 1.0

        /**
         * Náhled během tahu: kolik nejčastějších slov se hledá podle začátku. Počítá se při
         * každém pohybu prstu, proto málo (1.49: 100 000 bylo pomalé).
         */
        const val PREFIX_WORDS = 40_000

        /** Náhled během tahu: penalizace slova, které tah ještě nedokončil (tools/gesta/sim8.py: s 1,0 celé tahy nic neztratí, s 0 je „já“ → „jako“). */
        const val COMPLETION_PENALTY = 1.0

        /**
         * Váha logaritmu četnosti slova proti shodě tvaru a polohy tahu. Testovací stojan
         * se skutečným kódem (tools/gesta/stojan): 1,2 lepší než 2,5 u přesných i nepřesných tahů.
         */
        const val FREQ_WEIGHT = 1.2

        /**
         * Povolený rozdíl délek dráhy: THRESHOLD velikostí klávesy + REL délky slova. Rychlý tah
         * zaobluje rohy, takže dráha dlouhého slova vyjde o hodně kratší než ideální; s pevnou
         * mezí se správné slovo vůbec neporovnalo. REL 0,1 (1.49: 0,25 – přesnější o pár procent,
         * ale víc kandidátů a pomalejší).
         */
        const val LENGTH_THRESHOLD = 8.42f
        const val LENGTH_REL = 0.1f

        /** Zaoblená varianta ideální dráhy (Chaikin): kolik se odřízne z každého úseku u rohu. */
        const val CORNER_CUT = 0.25f

        /** Rozptyl tvaru (pro normalizované dráhy). FlorisBoard: 22,08 při 200 bodech. */
        const val SHAPE_STD = 22.08f * SAMPLES / 200f

        /** Rozptyl polohy v násobcích velikosti klávesy. */
        const val LOCATION_STD = 0.5109f

        fun dist(x1: Float, y1: Float, x2: Float, y2: Float): Float {
            val dx = x1 - x2
            val dy = y1 - y2
            return sqrt(dx * dx + dy * dy)
        }
    }
}
