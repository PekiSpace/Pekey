package cz.pekey

import android.content.Context
import com.android.inputmethod.keyboard.ProximityInfo
import com.android.inputmethod.latin.BinaryDictionary
import com.android.inputmethod.latin.DicTraverseSession
import com.android.inputmethod.latin.utils.BinaryDictionaryUtils
import java.io.File

/** Rozložení písmenných kláves v souřadnicích klávesnice (pro nativní knihovnu). */
class KeyGeometry(
    val width: Int,
    val height: Int,
    val keyWidth: Int,
    val keyHeight: Int,
    val codes: IntArray,
    val xs: IntArray,
    val ys: IntArray,
    val widths: IntArray,
    val heights: IntArray
)

class Suggester(private val ctx: Context) {

    private class Dict(val handle: Long, val session: Long)

    private var dicts: Map<String, Dict> = emptyMap()
    private var signature = ""
    private var libReady = false
    private var proximity = 0L
    private var geometry: KeyGeometry? = null

    var lastError: String = ""
        private set

    /** Načte knihovnu a otevře slovníky; opakovaně volat je levné. */
    /**
     * Slovníky přibalené v APK (assets/dicts). Knihovna potřebuje soubor,
     * proto se jednou zkopírují do vnitřního úložiště (znovu jen po změně velikosti).
     */
    private fun bundledDicts(): List<File> {
        val out = File(ctx.filesDir, "bundled").apply { mkdirs() }
        val names = ctx.assets.list("dicts").orEmpty().filter { it.endsWith(".dict") }.sorted()
        return names.mapNotNull { name ->
            val target = File(out, name)
            try {
                val size = ctx.assets.openFd("dicts/$name").use { it.length }
                if (!target.exists() || target.length() != size) {
                    val tmp = File(out, "$name.tmp")
                    ctx.assets.open("dicts/$name").use { input -> tmp.outputStream().use { input.copyTo(it) } }
                    tmp.renameTo(target)
                }
                target
            } catch (t: Throwable) {
                // komprimovaný asset nemá openFd: zkopírovat, jen když ještě chybí
                try {
                    if (!target.exists()) {
                        ctx.assets.open("dicts/$name").use { input -> target.outputStream().use { input.copyTo(it) } }
                    }
                    target
                } catch (t2: Throwable) {
                    null
                }
            }
        }
    }

    fun refresh() {
        try {
            if (!libReady) libReady = GestureLib.load(ctx).startsWith("Knihovna je načtená")
            if (!libReady) return

            // přednost mají slovníky přidané v aplikaci, pak přibalené v APK
            val dir = File(ctx.filesDir, "dicts")
            val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".dict") }
                ?.sortedBy { it.name }.orEmpty() + bundledDicts()
            val sig = files.joinToString("|") { "${it.name}:${it.length()}:${it.lastModified()}" }
            if (sig == signature) return

            closeDicts()
            signature = sig
            val map = HashMap<String, Dict>()
            for (f in files) {
                val rest = f.name.removeSuffix(".dict").removePrefix("main_")
                val lang = rest.substringBefore('_').lowercase()
                if (map.containsKey(lang)) continue
                val handle = BinaryDictionary.openNative(f.absolutePath, 0L, f.length(), false)
                if (handle == 0L) {
                    lastError = "Slovník ${f.name} se nepodařilo otevřít"
                    continue
                }
                val session = DicTraverseSession.setDicTraverseSessionNative(localeOf(rest), f.length())
                if (session == 0L) {
                    BinaryDictionary.closeNative(handle)
                    continue
                }
                DicTraverseSession.initDicTraverseSessionNative(session, handle, IntArray(0), 0)
                map[lang] = Dict(handle, session)
            }
            dicts = map
        } catch (t: Throwable) {
            lastError = "${t.javaClass.simpleName}: ${t.message}"
        }
    }

    fun setGeometry(g: KeyGeometry) {
        geometry = g
        releaseProximity()
    }

    /** Návrhy pro rozepsané slovo a případná automatická oprava. */
    /**
     * [accentFix]: oprava jen doplňuje diakritiku slovu, které ve slovníku je, ale tvar
     * s háčky/čárkami je mnohem častější (dobry → dobrý); volající ji pustí i u známého slova.
     */
    class Analysis(val words: List<String>, val correction: String?, val accentFix: Boolean = false)

    /**
     * Co stojí před kurzorem: předchozí slovo, nebo začátek věty.
     * NONE = žádný použitelný kontext (třeba po čárce nebo uprostřed čísla).
     */
    /** [prev2] = slovo před předchozím (jen pro osobní trojice), null když není. */
    class WordContext(val prevWord: String?, val sentenceStart: Boolean, val prev2: String? = null) {
        companion object {
            val NONE = WordContext(null, false)
        }
    }

    private val none = Analysis(emptyList(), null)

    /**
     * Místa ťuknutí u jednotlivých písmen rozepsaného slova (souřadnice klávesnice),
     * -1 tam, kde ťuknutí chybí (písmeno z fyzické klávesnice, slovo otevřené kurzorem).
     */
    class Taps(val xs: IntArray, val ys: IntArray)

    /** Vrátí až 18 návrhů pro rozepsané slovo. Prázdný seznam, když nic není k dispozici. */
    fun suggest(word: String, language: String?): List<String> = analyze(word, language).words

    /**
     * Návrhy a automatická oprava: nejlepší návrh, pokud je dost jistý
     * (stejný práh jako „mírné“ opravy v AOSP klávesnici). Jestli je napsané slovo
     * samo platné, musí ověřit volající (isKnown). Kontext (předchozí slovo) zlepší pořadí.
     */
    fun analyze(
        word: String,
        language: String?,
        context: WordContext = WordContext.NONE,
        second: String? = null,
        taps: Taps? = null,
        strong: Boolean = false
    ): Analysis {
        if (!libReady || word.isEmpty()) return none
        return try {
            val dict = dictFor(language) ?: return none
            val cps = word.codePoints().toArray()
            if (cps.isEmpty() || cps.size >= MAX_WORD) return none

            val touch = tapsFor(cps, taps)
            val primary = query(dict, cps, context, touch = touch)
            var correction: String? = null
            var accentFix = false
            primary.firstOrNull()?.let { (s, score) ->
                if (cps.size >= MIN_CORRECT_LEN && !s.equals(word, ignoreCase = true)) {
                    val normalized = BinaryDictionaryUtils.calcNormalizedScoreNative(
                        cps, s.codePoints().toArray(), score
                    )
                    val threshold = if (strong) AUTOCORRECT_STRONG else AUTOCORRECT_THRESHOLD
                    if (normalized >= threshold) correction = matchCase(word, s)
                }
            }
            // slovo ve slovníku je, ale s diakritikou je mnohem častější: oprava platí i tak
            // (běžná oprava výš by se u známého slova zahodila)
            accentVariant(dict, word, primary)?.let {
                correction = matchCase(word, it)
                accentFix = true
            }

            // druhý jazyk (čeština + angličtina zároveň): oba seznamy se slijí podle
            // normalizovaného skóre, druhý jazyk s menší vahou; pořadí uvnitř jazyka zůstává
            val otherDict = second?.let { dicts[it.substringBefore('_').lowercase()] }?.takeIf { it !== dict }
            val words: List<String> = if (otherDict == null) {
                primary.map { it.first }
            } else {
                val other = query(otherDict, cps, context, touch = touch)
                fun norm(p: Pair<String, Int>) =
                    BinaryDictionaryUtils.calcNormalizedScoreNative(cps, p.first.codePoints().toArray(), p.second)
                val a = primary.map { it.first to norm(it) }
                val b = other.map { it.first to norm(it) * SECOND_WEIGHT }
                // slovo sedí líp v druhém jazyce: píšeš v něm, oprava by ho zkazila
                if ((b.firstOrNull()?.second ?: -1f) > (a.firstOrNull()?.second ?: -1f)) {
                    correction = null
                    accentFix = false
                }
                val out = ArrayList<String>()
                val seen = HashSet<String>()
                var i = 0
                var j = 0
                while (i < a.size || j < b.size) {
                    val takeA = j >= b.size || (i < a.size && a[i].second >= b[j].second)
                    val w = if (takeA) a[i++].first else b[j++].first
                    if (seen.add(w.lowercase())) out.add(w)
                }
                out
            }
            Analysis(words.take(MAX_RESULTS).map { matchCase(word, it) }, correction, accentFix)
        } catch (t: Throwable) {
            lastError = "${t.javaClass.simpleName}: ${t.message}"
            none
        }
    }

    /**
     * Ťuknutí pro knihovnu: všechna písmena musí mít polohu. Chybějící (-1) se doplní
     * středem klávesy (stejně jako AOSP u slova otevřeného kurzorem). Když písmeno
     * na klávesnici není nebo ťuknutí nesedí k délce slova, píše se bez poloh (null).
     */
    private fun tapsFor(cps: IntArray, taps: Taps?): Taps? {
        val g = geometry ?: return null
        if (taps == null || taps.xs.size != cps.size || taps.ys.size != cps.size) return null
        if (taps.xs.all { it < 0 }) return null
        val xs = IntArray(cps.size)
        val ys = IntArray(cps.size)
        for (i in cps.indices) {
            if (taps.xs[i] >= 0 && taps.ys[i] >= 0) {
                xs[i] = taps.xs[i]
                ys[i] = taps.ys[i]
            } else {
                val k = g.codes.indexOf(Character.toLowerCase(cps[i]))
                if (k < 0) return null
                xs[i] = g.xs[k] + g.widths[k] / 2
                ys[i] = g.ys[k] + g.heights[k] / 2
            }
        }
        return Taps(xs, ys)
    }

    /** Má knihovna otevřený slovník pro jazyk ("cs", "en_US")? */
    fun hasDict(language: String?): Boolean =
        language != null && dicts.containsKey(language.substringBefore('_').lowercase())

    /** Předpověď dalšího slova podle předchozího slova nebo začátku věty. */
    fun predict(language: String?, context: WordContext, max: Int): List<String> {
        if (!libReady || (context.prevWord == null && !context.sentenceStart)) return emptyList()
        return try {
            val dict = dictFor(language) ?: return emptyList()
            query(dict, IntArray(0), context)
                .map { it.first }
                .filter { Character.isLetter(it.codePointAt(0)) }
                .map { if (context.sentenceStart) it.replaceFirstChar { c -> c.uppercase() } else it }
                .distinct()
                .take(max)
        } catch (t: Throwable) {
            lastError = "${t.javaClass.simpleName}: ${t.message}"
            emptyList()
        }
    }

    /**
     * Rozpoznání gesta knihovnou (stejně jako v AOSP klávesnici): tah, časy bodů
     * a předchozí slovo. Prázdný seznam, když knihovna nebo slovník chybí.
     */
    fun gesture(
        xs: FloatArray,
        ys: FloatArray,
        times: IntArray,
        count: Int,
        language: String?,
        context: WordContext,
        max: Int
    ): List<String> {
        if (!libReady || count < 2) return emptyList()
        return try {
            val dict = dictFor(language) ?: return emptyList()
            // body jako AOSP/HeliBoard (GestureStrokeRecognitionPoints): další bod jen když je
            // dál než šestina klávesy, čas nesmí klesat; na konci se poslední bod zopakuje
            // s časem zvednutí prstu
            val minDist = (geometry ?: defaultGeometry()).keyWidth / 6
            val px = ArrayList<Int>()
            val py = ArrayList<Int>()
            val pt = ArrayList<Int>()
            for (i in 0 until count) {
                val x = xs[i].toInt()
                val y = ys[i].toInt()
                val t = times[i]
                if (px.isEmpty()) {
                    px.add(x); py.add(y); pt.add(t)
                    continue
                }
                if (t < pt.last()) continue
                val d = Math.hypot((x - px.last()).toDouble(), (y - py.last()).toDouble()).toInt()
                if (d > minDist && px.size < MAX_GESTURE_POINTS) {
                    px.add(x); py.add(y); pt.add(t)
                }
            }
            px.add(px.last()); py.add(py.last()); pt.add(maxOf(times[count - 1], pt.last()))
            val points = Points(px.toIntArray(), py.toIntArray(), pt.toIntArray())
            query(dict, IntArray(0), context, points)
                .map { it.first }
                .filter { Character.isLetter(it.codePointAt(0)) }
                .distinct()
                .take(max)
        } catch (t: Throwable) {
            lastError = "${t.javaClass.simpleName}: ${t.message}"
            emptyList()
        }
    }

    /** Body gesta v souřadnicích klávesnice. */
    private class Points(val xs: IntArray, val ys: IntArray, val times: IntArray)

    /**
     * Pravděpodobnost dvojice „předchozí slovo → slovo“ ze slovníku (0–255),
     * -1 když dvojici slovník nezná. Pro přeřazení výsledků gest.
     */
    fun ngram(word: String, language: String?, context: WordContext): Int {
        if (!libReady || word.isEmpty() || (context.prevWord == null && !context.sentenceStart)) return -1
        return try {
            val dict = dictFor(language) ?: return -1
            val (prev, bos) = contextArrays(dict, context)
            val variants = linkedSetOf(word, word.lowercase())
            variants.maxOf {
                BinaryDictionary.getNgramProbabilityNative(dict.handle, prev, bos, it.codePoints().toArray())
            }
        } catch (t: Throwable) {
            lastError = "${t.javaClass.simpleName}: ${t.message}"
            -1
        }
    }

    /**
     * O kolik dvojice „předchozí slovo → slovo“ zvedá pravděpodobnost slova proti jeho
     * samotné četnosti (body stupnice 0–255). 0, když slovník dvojici nezná.
     * Pro slabé přeřazení výsledků gest.
     */
    fun pairBoost(word: String, language: String?, context: WordContext): Int {
        if (!libReady || word.isEmpty() || (context.prevWord == null && !context.sentenceStart)) return 0
        return try {
            val dict = dictFor(language) ?: return 0
            val (prev, bos) = contextArrays(dict, context)
            linkedSetOf(word, word.lowercase()).maxOf {
                val cps = it.codePoints().toArray()
                val uni = BinaryDictionary.getProbabilityNative(dict.handle, cps)
                if (uni < 0) 0
                else maxOf(0, BinaryDictionary.getNgramProbabilityNative(dict.handle, prev, bos, cps) - uni)
            }
        } catch (t: Throwable) {
            lastError = "${t.javaClass.simpleName}: ${t.message}"
            0
        }
    }

    /**
     * Předchozí slovo v podobě, pod kterou má slovník dvojice: „Jsem“ na začátku věty
     * se hledá jako „jsem“ (slovník ho s velkým písmenem nezná). Vlastní jména,
     * která slovník zná jen s velkým (Praze), zůstávají.
     */
    private fun prevForm(dict: Dict, word: String): String {
        val lower = word.lowercase()
        if (lower == word) return word
        return try {
            val known = BinaryDictionary.getProbabilityNative(dict.handle, lower.codePoints().toArray()) >= 0
            if (known) lower else word
        } catch (t: Throwable) {
            word
        }
    }

    private fun dictFor(language: String?): Dict? {
        val lang = language?.substringBefore('_')?.lowercase()
        return dicts[lang] ?: dicts.values.firstOrNull()
    }

    /** Předchozí slovo pro nativní knihovnu: pole kódů znaků a příznak začátku věty. */
    private fun contextArrays(dict: Dict, context: WordContext): Pair<Array<IntArray>, BooleanArray> {
        val prev = Array(MAX_PREV) { IntArray(0) }
        val bos = BooleanArray(MAX_PREV)
        if (context.prevWord != null) {
            prev[0] = prevForm(dict, context.prevWord).codePoints().toArray()
        } else if (context.sentenceStart) {
            bos[0] = true
        }
        return prev to bos
    }

    /**
     * Dotaz do slovníku; prázdný vstup = předpověď dalšího slova, [points] = gesto,
     * [touch] = místa ťuknutí u psaní.
     * Vrací (slovo, skóre).
     */
    private fun query(
        dict: Dict,
        cps: IntArray,
        context: WordContext,
        points: Points? = null,
        touch: Taps? = null
    ): List<Pair<String, Int>> {
        val size = maxOf(MAX_WORD, points?.xs?.size ?: 0)
        val input = IntArray(size) { -1 }
        cps.copyInto(input)
        val xs = IntArray(size) { -1 }
        val ys = IntArray(size) { -1 }
        val times = IntArray(size)
        val pointers = IntArray(size)
        if (points != null) {
            points.xs.copyInto(xs)
            points.ys.copyInto(ys)
            points.times.copyInto(times)
        } else if (touch != null) {
            // psaní ťukáním: knihovna ví, kam přesně prst dopadl (okraj klávesy = možná soused)
            touch.xs.copyInto(xs)
            touch.ys.copyInto(ys)
        }
        val inputSize = points?.xs?.size ?: cps.size
        val options = IntArray(8)
        if (points != null) options[0] = 1  // gesto
        options[2] = 1      // blokovat urážlivá slova
        options[4] = 1000   // váha jazyka
        val (prev, bos) = contextArrays(dict, context)
        val prevCount = if (context.prevWord != null || context.sentenceStart) 1 else 0
        val outCount = IntArray(1)
        val outCps = IntArray(MAX_WORD * MAX_RESULTS)
        val scores = IntArray(MAX_RESULTS)
        val indices = IntArray(MAX_RESULTS)
        val types = IntArray(MAX_RESULTS)
        val confidence = IntArray(1)
        val weight = floatArrayOf(-1f)

        BinaryDictionary.getSuggestionsNative(
            dict.handle, ensureProximity(), dict.session,
            xs, ys, times, pointers,
            input, inputSize, options,
            prev, bos, prevCount,
            outCount, outCps, scores, indices, types, confidence, weight
        )

        val result = ArrayList<Pair<String, Int>>()
        val count = outCount[0].coerceIn(0, MAX_RESULTS)
        for (i in 0 until count) {
            if ((types[i] and 0xFF) == KIND_BLACKLIST) continue
            val start = i * MAX_WORD
            var len = 0
            while (len < MAX_WORD && outCps[start + len] != 0) len++
            if (len == 0) continue
            val s = String(outCps, start, len)
            if (s.contains(' ')) continue
            result.add(s to scores[i])
        }
        // knihovna vrací výsledky od nejslabšího (fronta s nejmenším skóre nahoře,
        // AOSP je řadí až v Javě): seřadit od nejlepšího
        result.sortByDescending { it.second }
        return result
    }

    /**
     * Slovo napsané bez diakritiky, které ve slovníku je, ale mezi návrhy je tvar s diakritikou
     * o hodně častější: dobry (87) → dobrý (165), mel → měl. Platné dvojice s podobnou
     * četností zůstanou (byt/být, ze/že, rad/rád). Prahy podle tools/gesta/dict_tsv.py.
     */
    private fun accentVariant(dict: Dict, word: String, primary: List<Pair<String, Int>>): String? {
        if (word.length < MIN_CORRECT_LEN || word.any { it.code > 0x7F || !it.isLetter() }) return null
        val lower = word.lowercase()
        val typed = BinaryDictionary.getProbabilityNative(dict.handle, lower.codePoints().toArray())
        if (BuildConfig.DEBUG) android.util.Log.d("PekeyAccent", "$lower typed=$typed top=${primary.take(6).joinToString { it.first }}")
        if (typed < 0 || typed > ACCENT_MAX_TYPED) return null
        var best: String? = null
        var bestP = typed + ACCENT_MARGIN - 1
        val dbg = if (BuildConfig.DEBUG) StringBuilder("$lower=$typed") else null
        for ((s, _) in primary) {
            val sl = s.lowercase()
            if (sl == lower || stripAccents(sl) != lower) continue
            val p = BinaryDictionary.getProbabilityNative(dict.handle, sl.codePoints().toArray())
            dbg?.append(" $sl=$p")
            if (p > bestP) {
                best = s
                bestP = p
            }
        }
        dbg?.let { android.util.Log.d("PekeyAccent", "$it -> $best") }
        return best
    }

    private fun stripAccents(s: String): String =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).filter {
            Character.getType(it) != Character.NON_SPACING_MARK.toInt()
        }

    /**
     * Je slovo ve slovníku? Zkouší i malá písmena (slovo na začátku věty).
     * Null, když slovník nebo knihovna nejsou k dispozici.
     */
    fun isKnown(word: String, language: String?, strict: Boolean = false): Boolean? {
        if (!libReady || word.isEmpty()) return null
        return try {
            val lang = language?.substringBefore('_')?.lowercase()
            val dict = dicts[lang] ?: (if (strict) null else dicts.values.firstOrNull()) ?: return null
            val variants = linkedSetOf(word, word.lowercase())
            variants.any { BinaryDictionary.getProbabilityNative(dict.handle, it.codePoints().toArray()) >= 0 }
        } catch (t: Throwable) {
            lastError = "${t.javaClass.simpleName}: ${t.message}"
            null
        }
    }

    fun selfTest(): String {
        refresh()
        if (!libReady) return "Knihovna není načtená. Přidej .so a zkus znovu."
        if (dicts.isEmpty()) {
            return "Žádný slovník se nepodařilo otevřít." +
                if (lastError.isNotEmpty()) "\n$lastError" else ""
        }
        val sb = StringBuilder()
        for (lang in dicts.keys.sorted()) {
            val sample = if (lang == "cs") "klavesn" else "keybo"
            val found = suggest(sample, lang).take(5).joinToString(", ").ifEmpty { "(nic)" }
            sb.append("$lang: $sample → $found\n")
            // umělé gesto přes středy kláves ve třech variantách předání středů kláves
            for (mode in 0..2) {
                spotsOverride = mode
                releaseProximity()
                val label = "ABC"[mode]
                for (word in if (lang == "cs") listOf("trochu", "dobry", "ahoj") else listOf("hello")) {
                    val g = gestureTest(word, lang).take(3).joinToString(", ").ifEmpty { "(nic)" }
                    sb.append("$label $lang: $word → $g\n")
                }
            }
            spotsOverride = null
            releaseProximity()
        }
        if (lastError.isNotEmpty()) sb.append(lastError)
        return sb.toString().trim()
    }

    /** Gesto složené ze středů kláves daného slova (8 bodů mezi klávesami, 12 ms na bod). */
    private fun gestureTest(word: String, lang: String): List<String> {
        val g = geometry ?: defaultGeometry()
        val centers = word.mapNotNull { ch ->
            val i = g.codes.indexOf(ch.code)
            if (i < 0) null else (g.xs[i] + g.widths[i] / 2f) to (g.ys[i] + g.heights[i] / 2f)
        }
        if (centers.size < 2) return emptyList()
        // u kláves prst zpomalí (delší rozestupy v čase), mezi nimi zrychlí
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
        val ts = ArrayList<Int>()
        var t = 0
        for (k in 0 until centers.size - 1) {
            val (x0, y0) = centers[k]
            val (x1, y1) = centers[k + 1]
            for (s in 0 until 10) {
                xs.add(x0 + (x1 - x0) * s / 10f)
                ys.add(y0 + (y1 - y0) * s / 10f)
                ts.add(t)
                t += (6 + 18 * Math.abs(Math.cos(Math.PI * s / 10))).toInt()
            }
        }
        xs.add(centers.last().first)
        ys.add(centers.last().second)
        ts.add(t)
        val times = ts.toIntArray()
        return gesture(xs.toFloatArray(), ys.toFloatArray(), times, xs.size, lang, WordContext.NONE, 3)
    }

    fun close() {
        releaseProximity()
        closeDicts()
    }

    // ---- interní ----

    private fun closeDicts() {
        if (libReady) {
            for (d in dicts.values) {
                try {
                    DicTraverseSession.releaseDicTraverseSessionNative(d.session)
                    BinaryDictionary.closeNative(d.handle)
                } catch (_: Throwable) {
                }
            }
        }
        dicts = emptyMap()
        signature = ""
    }

    private fun releaseProximity() {
        if (proximity != 0L && libReady) {
            try {
                ProximityInfo.releaseProximityInfoNative(proximity)
            } catch (_: Throwable) {
            }
        }
        proximity = 0L
    }

    /** Pro test: dočasně jiná varianta středů kláves než v nastavení. */
    private var spotsOverride: Int? = null

    /** Varianta středů kláves, se kterou je postavená současná ProximityInfo. */
    private var builtSpots = -1

    private fun ensureProximity(): Long {
        // změna varianty v nastavení se projeví hned, bez restartu klávesnice
        val mode = spotsOverride ?: Prefs.sweetSpots(ctx)
        if (proximity != 0L && mode != builtSpots) releaseProximity()
        if (proximity == 0L) {
            proximity = buildProximity(geometry ?: defaultGeometry())
            builtSpots = mode
        }
        return proximity
    }

    private fun buildProximity(g: KeyGeometry): Long {
        val n = g.codes.size
        val cellW = (g.width + GRID_W - 1) / GRID_W
        val cellH = (g.height + GRID_H - 1) / GRID_H
        val limit = (g.keyWidth * 1.2f).let { it * it }
        val chars = IntArray(GRID_W * GRID_H * MAX_PROX) { -1 }
        val dist = FloatArray(n)

        for (gy in 0 until GRID_H) {
            for (gx in 0 until GRID_W) {
                val cx = gx * cellW + cellW / 2f
                val cy = gy * cellH + cellH / 2f
                val near = ArrayList<Int>()
                for (i in 0 until n) {
                    val dx = maxOf(g.xs[i] - cx, 0f, cx - (g.xs[i] + g.widths[i]))
                    val dy = maxOf(g.ys[i] - cy, 0f, cy - (g.ys[i] + g.heights[i]))
                    val dd = dx * dx + dy * dy
                    if (dd < limit) {
                        dist[i] = dd
                        near.add(i)
                    }
                }
                near.sortBy { dist[it] }
                val base = (gy * GRID_W + gx) * MAX_PROX
                for (k in 0 until minOf(near.size, MAX_PROX)) {
                    chars[base + k] = g.codes[near[k]]
                }
            }
        }

        val mode = spotsOverride ?: Prefs.sweetSpots(ctx)
        val centerX = if (mode == 0) null else FloatArray(n) { g.xs[it] + g.widths[it] / 2f }
        val centerY = if (mode == 0) null else FloatArray(n) { g.ys[it] + g.heights[it] / 2f }
        val radius = when (mode) {
            0 -> null
            1 -> FloatArray(n) { 0.17f * Math.hypot(g.widths[it].toDouble(), g.heights[it].toDouble()).toFloat() }
            else -> FloatArray(n) { g.widths[it] * 0.6f }
        }

        return ProximityInfo.setProximityInfoNative(
            g.width, g.height, GRID_W, GRID_H, g.keyWidth, g.keyHeight,
            chars, n, g.xs, g.ys, g.widths, g.heights, g.codes,
            centerX, centerY, radius
        )
    }

    /**
     * Záložní rozložení pro test v aplikaci, kde klávesnice ještě není vykreslená:
     * číselná řada, tři řady písmen a spodní řada „, mezerník .“ jako v Pekey.
     */
    private fun defaultGeometry(): KeyGeometry {
        val rows = listOf("1234567890", "qwertzuiop", "asdfghjkl", "yxcvbnm")
        val w = 1080
        val kw = 104
        val kh = 113
        val top = 130
        val codes = ArrayList<Int>()
        val xs = ArrayList<Int>()
        val ys = ArrayList<Int>()
        val ws = ArrayList<Int>()
        rows.forEachIndexed { r, row ->
            val offset = (w - row.length * kw) / 2
            row.forEachIndexed { i, ch ->
                codes.add(ch.code); xs.add(offset + i * kw); ys.add(top + r * (kh + 8)); ws.add(kw)
            }
        }
        val by = top + 4 * (kh + 8)
        codes.add(','.code); xs.add(160); ys.add(by); ws.add(110)
        codes.add(' '.code); xs.add(280); ys.add(by); ws.add(440)
        codes.add('.'.code); xs.add(730); ys.add(by); ws.add(110)
        val n = codes.size
        return KeyGeometry(
            w, by + kh + 8, kw, kh,
            codes.toIntArray(), xs.toIntArray(), ys.toIntArray(),
            ws.toIntArray(), IntArray(n) { kh }
        )
    }

    private fun localeOf(rest: String): String {
        val p = rest.split('_')
        return if (p.size >= 2) p[0].lowercase() + "_" + p[1].uppercase() else p[0].lowercase()
    }

    private fun matchCase(typed: String, s: String): String {
        if (!Character.isUpperCase(typed.codePointAt(0))) return s
        val allUpper = typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() }
        return if (allUpper) s.uppercase() else s.replaceFirstChar { it.uppercase() }
    }

    private companion object {
        const val GRID_W = 32
        const val GRID_H = 16
        const val MAX_PROX = 16
        const val MAX_WORD = 48
        const val MAX_RESULTS = 18
        const val MAX_PREV = 3
        const val KIND_BLACKLIST = 4

        /** Práh jistoty pro automatickou opravu (AOSP: mírné 0,185, agresivní 0,067). */
        const val AUTOCORRECT_THRESHOLD = 0.185f
        const val AUTOCORRECT_STRONG = 0.067f

        /** Doplnění diakritiky: tvar s ní musí být o tolik častější (četnost 0–255)… */
        const val ACCENT_MARGIN = 60

        /** …a napsané slovo samo nesmí být moc časté (pak je nejspíš myšlené tak, jak je). */
        const val ACCENT_MAX_TYPED = 120

        /** Kratší slova se neopravují. */
        const val MIN_CORRECT_LEN = 2

        /** Nejvíc bodů gesta předaných knihovně. */
        const val MAX_GESTURE_POINTS = 400

        /** Váha návrhů z druhého jazyka proti hlavnímu. */
        const val SECOND_WEIGHT = 0.8f
    }
}