package cz.pekey

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.tanh

/**
 * Malý jazykový model (LSTM) pro předpověď dalšího slova. Vidí celou větu, ne jen
 * předchozí slovo. Běží jen v telefonu, nic se nikam neposílá a z psaní se neučí
 * (osobní dvojice a trojice se k němu přimíchávají v PekeyService).
 *
 * Soubor assets/lm/cs_lm.bin (tools/lm/export.py): „PKLM“, verze, V, E, H, slovník
 * (slova oddělená \n), 8bitové váhy s měřítkem po řádcích (vnoření V×E, LSTM vstup 4H×E,
 * LSTM stav 4H×H), pak float32: součet biasů LSTM (4H), projekce E×H + bias E, bias výstupu V.
 * Pořadí bran jako v PyTorchi: i, f, g, o. Výstup = (projekce h) · vnoření + bias.
 */
class NextWordModel private constructor(buf: ByteBuffer) {

    private val vocabSize: Int
    private val embDim: Int
    private val hidden: Int
    private val vocab: Array<String>
    private val index: HashMap<String, Int>

    private val embScale: FloatArray
    private val emb: ByteArray
    private val ihScale: FloatArray
    private val ih: ByteArray
    private val hhScale: FloatArray
    private val hh: ByteArray
    private val bias: FloatArray
    private val proj: FloatArray
    private val projBias: FloatArray
    private val outBias: FloatArray

    init {
        buf.order(ByteOrder.LITTLE_ENDIAN)
        val magic = ByteArray(4).also { buf.get(it) }
        require(String(magic, Charsets.US_ASCII) == "PKLM") { "není model Pekey" }
        require(buf.int == 1) { "neznámá verze modelu" }
        vocabSize = buf.int
        embDim = buf.int
        hidden = buf.int
        val vocabBytes = ByteArray(buf.int).also { buf.get(it) }
        vocab = String(vocabBytes, Charsets.UTF_8).split('\n').toTypedArray()
        require(vocab.size == vocabSize) { "slovník modelu nesedí" }
        index = HashMap(vocabSize * 2)
        vocab.forEachIndexed { i, w -> index[w] = i }
        embScale = floats(buf, vocabSize)
        emb = bytes(buf, vocabSize * embDim)
        ihScale = floats(buf, 4 * hidden)
        ih = bytes(buf, 4 * hidden * embDim)
        hhScale = floats(buf, 4 * hidden)
        hh = bytes(buf, 4 * hidden * hidden)
        bias = floats(buf, 4 * hidden)
        proj = floats(buf, embDim * hidden)
        projBias = floats(buf, embDim)
        outBias = floats(buf, vocabSize)
    }

    /** Výsledek pro jeden kontext: logaritmus pravděpodobnosti každého slova slovníku. */
    inner class Scores(private val logProbs: FloatArray) {
        /** Log pravděpodobnost slova (malými písmeny); null, když ho model nezná. */
        fun of(word: String): Float? {
            val i = index[word.lowercase()] ?: return null
            return if (i < FIRST_WORD) null else logProbs[i]
        }

        /** [k] nejpravděpodobnějších slov (malými písmeny) od nejlepšího. */
        fun top(k: Int): List<Pair<String, Float>> {
            val ids = IntArray(k) { -1 }
            val vals = FloatArray(k) { Float.NEGATIVE_INFINITY }
            for (i in FIRST_WORD until vocabSize) {
                val v = logProbs[i]
                if (v <= vals[k - 1]) continue
                var j = k - 1
                while (j > 0 && vals[j - 1] < v) {
                    vals[j] = vals[j - 1]
                    ids[j] = ids[j - 1]
                    j--
                }
                vals[j] = v
                ids[j] = i
            }
            return (0 until k).filter { ids[it] >= 0 }.map { vocab[ids[it]] to vals[it] }
        }
    }

    /** Model po slovech věty [words] (od začátku věty, malými písmeny). */
    @Synchronized
    fun score(words: List<String>): Scores {
        val h = FloatArray(hidden)
        val c = FloatArray(hidden)
        step(START, h, c)
        for (w in words.takeLast(MAX_CONTEXT)) step(index[w.lowercase()] ?: UNKNOWN, h, c)
        // projekce stavu do prostoru vnoření
        val p = FloatArray(embDim)
        for (e in 0 until embDim) {
            var s = projBias[e]
            val row = e * hidden
            for (j in 0 until hidden) s += proj[row + j] * h[j]
            p[e] = s
        }
        // skóre všech slov a log-softmax
        val logits = FloatArray(vocabSize)
        var max = Float.NEGATIVE_INFINITY
        for (v in 0 until vocabSize) {
            var s = 0f
            val row = v * embDim
            for (e in 0 until embDim) s += emb[row + e] * p[e]
            val x = s * embScale[v] + outBias[v]
            logits[v] = x
            if (x > max) max = x
        }
        var sum = 0.0
        for (v in 0 until vocabSize) sum += exp((logits[v] - max).toDouble())
        val logZ = max + ln(sum).toFloat()
        for (v in 0 until vocabSize) logits[v] -= logZ
        return Scores(logits)
    }

    private fun step(token: Int, h: FloatArray, c: FloatArray) {
        val g = FloatArray(4 * hidden)
        val xRow = token * embDim
        val xs = embScale[token]
        for (r in 0 until 4 * hidden) {
            var a = 0f
            val ir = r * embDim
            for (e in 0 until embDim) a += ih[ir + e] * emb[xRow + e]
            var b = 0f
            val hr = r * hidden
            for (j in 0 until hidden) b += hh[hr + j] * h[j]
            g[r] = a * ihScale[r] * xs + b * hhScale[r] + bias[r]
        }
        for (j in 0 until hidden) {
            val i = sigmoid(g[j])
            val f = sigmoid(g[hidden + j])
            val gg = tanh(g[2 * hidden + j])
            val o = sigmoid(g[3 * hidden + j])
            c[j] = f * c[j] + i * gg
            h[j] = o * tanh(c[j])
        }
    }

    companion object {
        const val ASSET = "lm/cs_lm.bin"
        private const val UNKNOWN = 0
        private const val START = 1
        private const val FIRST_WORD = 2

        /** Delší začátek věty už předpověď skoro nemění a jen zdržuje. */
        private const val MAX_CONTEXT = 24

        fun load(data: ByteArray): NextWordModel = NextWordModel(ByteBuffer.wrap(data))

        private fun sigmoid(x: Float) = 1f / (1f + exp(-x))

        private fun floats(b: ByteBuffer, n: Int): FloatArray =
            FloatArray(n).also { b.asFloatBuffer().get(it); b.position(b.position() + 4 * n) }

        private fun bytes(b: ByteBuffer, n: Int): ByteArray = ByteArray(n).also { b.get(it) }
    }
}
