package cz.pekey

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.sqrt

/**
 * Hlasové zadávání: nahrávání z mikrofonu a přepis modelem Whisper (whisper.cpp) přímo v telefonu.
 * Model si uživatel nahraje v nastavení (soubor .bin); nic se nikam neposílá.
 *
 * Přepis běží po větách už během mluvení: po krátké pauze se hotový kus pošle modelu
 * a jeho text přijde hned (onPartial). Po ukončení se přepisuje jen poslední kus.
 */
object Voice {

    private val loaded: Boolean = try {
        System.loadLibrary("pekeyvoice")
        true
    } catch (_: Throwable) {
        // build bez nativní knihovny (např. z CoGo): hlas není k dispozici
        false
    }

    @JvmStatic private external fun nativeInit(path: String): Long
    @JvmStatic private external fun nativeTranscribe(
        ctx: Long, samples: FloatArray, lang: String, threads: Int, prompt: String
    ): String
    @JvmStatic private external fun nativeFree(ctx: Long)

    const val SAMPLE_RATE = 16000

    /** Nejdelší nahrávka najednou. */
    private const val MAX_SECONDS = 300

    /** Whisper zpracuje nejvýš 30 s; delší kus se rozdělí i bez pauzy. */
    private const val MAX_CHUNK = SAMPLE_RATE * 25

    /** Kus se odešle po pauze aspoň takhle dlouhé… */
    private const val PAUSE = SAMPLE_RATE * 6 / 10

    /** …a jen když má aspoň tolik zvuku. */
    private const val MIN_CHUNK = SAMPLE_RATE * 2

    /** Kus s méně řečí se zahodí (Whisper by z ticha vymýšlel text). */
    private const val MIN_SPEECH = SAMPLE_RATE * 3 / 10

    private const val MAGIC_GGML = 0x67676d6c

    fun available(): Boolean = loaded

    fun modelFile(ctx: Context): File = File(File(ctx.filesDir, "voice"), "whisper.bin")

    fun hasModel(ctx: Context): Boolean = modelFile(ctx).let { it.isFile && it.length() > 1_000_000 }

    /** Je to model Whisperu ve formátu ggml? (prvních 4 bajty) */
    fun isWhisperModel(head: ByteArray): Boolean {
        if (head.size < 4) return false
        val v = (head[0].toInt() and 0xFF) or ((head[1].toInt() and 0xFF) shl 8) or
            ((head[2].toInt() and 0xFF) shl 16) or ((head[3].toInt() and 0xFF) shl 24)
        return v == MAGIC_GGML
    }

    /** Je to oficiální model whisper.cpp? (SHA-256 souborů z huggingface.co/ggerganov/whisper.cpp) */
    fun isKnownModel(sha256: String): Boolean = sha256 in KNOWN_MODELS

    private val KNOWN_MODELS = hashSetOf(
        "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898",
        "c577b9a86e7e048a0b7eada054f4dd79a56bbfa911fbdacf900ac5b567cbb7d9",
        "60ed5bc3dd14eea856493d334349b405782ddcaf0028d4b5df4088345fba2efe",
        "4baf70dd0d7c4247ba2b81fafd9c01005ac77c2f9ef064e00dcf195d0e2fdd2f",
        "a4d4a0768075e13cfd7e19df3ae2dbc4a68d37d36a7dad45e8410c9a34f8c87e",
        "a03779c86df3323075f5e796cb2ce5029f00ec8869eee3fdfb897afe36c6d002",
        "7d99f41a10525d0206bddadd86760181fa920438b6b33237e3118ff6c83bb53d",
        "3a214837221e4530dbc1fe8d734f302af393eb30bd0ed046042ebf4baf70f6f2",
        "fef54e6d898246a65c8285bfa83bd1807e27fadf54d5d4e81754c47634737e8c",
        "9a423fe4d40c82774b6af34115b8b935f34152246eb19e80e376071d3f999487",
        "d75795ecff3f83b5faa89d1900604ad8c780abd5739fae406de19f23ecd98ad1",
        "394221709cd5ad1f40c46e6031ca61bce88931e6e088c188294c6d5a55ffa7e2",
        "317eb69c11673c9de1e1f0d459b253999804ec71ac4c23c17ecf5fbe24e259a1",
        "1fc70f774d38eb169993ac391eea357ef47c88757ef72ee5943879b7e8e2bc69",
        "64d182b440b98d5203c4f9bd541544d84c605196c4f7b845dfa11fb23594d1e2",
        "19fea4b380c3a618ec4723c3eef2eb785ffba0d0538cf43f8f235e7b3b34220f",
        "42a1ffcbe4167d224232443396968db4d02d4e8e87e213d3ee2e03095dea6502",
        "6c14d5adee5f86394037b4e4e8b59f1673b6cee10e3cf0b11bbdbee79c156208",
        "76733e26ad8fe1c7a5bf7531a9d41917b2adc0f20f2e4f5531688a8c6cd88eb0",
        "43fa2cd084de5a04399a896a9a7a786064e221365c01700cea4666005218f11c",
        "cc37e93478338ec7700281a7ac30a10128929eb8f427dda2e865faa8f6da4356",
        "ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb",
        "49c8fb02b65e6049d5fa6c04f81f53b867b5ec9540406812c643f177317f779f",
        "1be3a9b2063867b937e64e2ec7483364a79917e157fa98c5d94b5c1fffea987b",
        "bfdff4894dcb76bbf647d56263ea2a96645423f1669176f4844a1bf8e478ad30",
        "67a179f608ea6114bd3fdb9060e762b588a3fb3bd00c4387971be4d177958067",
        "c6138d6d58ecc8322097e0f987c32f1be8bb0a18532a3f88f734d1bbf9c41e5d",
        "818710568da3ca15689e31a743197b520007872ff9576237bda97bd1b469c3d7",
        "c2085835d3f50733e2ff6e4b41ae8a2b8d8110461e18821b09a15c40c42d1cca",
        "be07e048e1e599ad46341c8d2a135645097a538221678b7acdd1b1919c6e1b21",
        "c77c5766f1cef09b6b7d47f21b546cbddd4157886b3b5d6d4f709e91e66c7c2b",
        "5bc2b3860aa151a4c6e7bb095e1fcce7cf12c7b020ca08dcec0c6d018bb7dd94",
        "921e4cf8686fdd993dcd081a5da5b6c365bfde1162e72b08d75ac75289920b1f",
    )

    // ---- model ----

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var handle = 0L
    private var handlePath: String? = null

    /** Uvolní model (např. po smazání v nastavení nebo při nedostatku paměti). */
    fun release() {
        worker.execute {
            if (handle != 0L) nativeFree(handle)
            handle = 0L
            handlePath = null
        }
    }

    private fun ensureModel(ctx: Context): Boolean {
        val f = modelFile(ctx)
        val key = "${f.path}:${f.length()}:${f.lastModified()}"
        if (handle != 0L && handlePath == key) return true
        if (handle != 0L) nativeFree(handle)
        handle = nativeInit(f.path)
        handlePath = if (handle != 0L) key else null
        return handle != 0L
    }

    // ---- nahrávání ----

    private var record: AudioRecord? = null
    private var recThread: Thread? = null
    @Volatile private var recording = false
    private var buffer = ShortArray(0)
    @Volatile private var length = 0

    // stav dělení na kusy (jen nahrávací vlákno)
    private var chunkStart = 0
    private var chunkSpeech = 0
    private var silenceRun = 0
    private var noiseFloor = 0.0

    // nastavení přepisu pro probíhající nahrávku
    private var appCtx: Context? = null
    private var language = "cs"
    private var basePrompt = ""
    private var lastText = ""
    @Volatile private var failed = false

    val isRecording get() = recording

    /** Číslo platnosti: výsledky přepisu z dřívějška (jiné pole nebo aplikace) se zahodí. */
    private var generation = 0

    /** Rozdělaný přepis už nikam nevkládat (psaní přešlo do jiného pole). Volat z hlavního vlákna. */
    fun dropPending() {
        generation++
    }

    /** Text hotového kusu během mluvení (hlavní vlákno). */
    var onPartial: ((String) -> Unit)? = null

    /** Po nejdelší povolené nahrávce (služba nahrávání ukončí). */
    var onLimit: (() -> Unit)? = null

    /**
     * Začne nahrávat; false = mikrofon nejde otevřít (chybí oprávnění).
     * [lang] a [prompt] platí pro přepis kusů během mluvení.
     */
    @SuppressLint("MissingPermission")
    fun start(ctx: Context, lang: String, prompt: String): Boolean {
        if (recording) return true
        val min = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)
        val r = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 2
            )
        } catch (_: Exception) {
            return false
        }
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            r.release()
            return false
        }
        appCtx = ctx.applicationContext
        language = lang
        basePrompt = prompt
        lastText = ""
        failed = false
        buffer = ShortArray(SAMPLE_RATE * MAX_SECONDS)
        length = 0
        chunkStart = 0
        chunkSpeech = 0
        silenceRun = 0
        noiseFloor = 0.0
        record = r
        recording = true
        r.startRecording()
        // model se načte hned, ať první kus nečeká
        worker.execute { runCatching { appCtx?.let { ensureModel(it) } } }
        recThread = Thread {
            val chunk = ShortArray(min / 2)
            while (recording) {
                val n = r.read(chunk, 0, chunk.size)
                if (n <= 0) continue
                val room = buffer.size - length
                if (room <= 0) {
                    main.post { onLimit?.invoke() }
                    break
                }
                val take = minOf(n, room)
                System.arraycopy(chunk, 0, buffer, length, take)
                length += take
                track(chunk, take)
            }
        }.also { it.start() }
        return true
    }

    /** Hlídá pauzy v řeči a po pauze pošle hotový kus k přepisu. */
    private fun track(chunk: ShortArray, n: Int) {
        var sum = 0.0
        for (i in 0 until n) sum += chunk[i] * chunk[i].toDouble()
        val rms = sqrt(sum / n)
        // hladina šumu: rychle dolů, pomalu nahoru
        noiseFloor = if (noiseFloor == 0.0 || rms < noiseFloor) rms else noiseFloor + (rms - noiseFloor) * 0.002
        val speech = rms > maxOf(noiseFloor * 3, 250.0)
        if (speech) {
            chunkSpeech += n
            silenceRun = 0
        } else {
            silenceRun += n
        }
        val size = length - chunkStart
        val pause = silenceRun >= PAUSE && size >= MIN_CHUNK
        if (pause || size >= MAX_CHUNK) {
            val end = length
            submit(chunkStart, end, chunkSpeech, final = false)
            chunkStart = end
            chunkSpeech = 0
            silenceRun = 0
        }
    }

    /** Pošle kus nahrávky k přepisu; výsledky chodí ve stejném pořadí. */
    private fun submit(from: Int, to: Int, speech: Int, final: Boolean, done: ((String?) -> Unit)? = null) {
        val pcm = if (speech >= MIN_SPEECH && to - from >= SAMPLE_RATE / 3) {
            FloatArray(to - from) { buffer[from + it] / 32768f }
        } else {
            null
        }
        val ctx = appCtx
        val gen = generation
        worker.execute {
            val text = if (pcm == null || ctx == null) {
                ""
            } else {
                try {
                    if (!ensureModel(ctx)) null
                    else {
                        // velká jádra: víc vláken přepis spíš zpomalí
                        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                        // konec předchozího kusu jako nápověda: navazující věta, interpunkce
                        val prompt = (basePrompt + " " + lastText.takeLast(200)).trim()
                        nativeTranscribe(handle, pcm, language, threads, prompt).trim()
                    }
                } catch (_: Throwable) {
                    null
                }
            }
            if (text == null) failed = true
            if (!text.isNullOrEmpty()) lastText = text
            main.post {
                if (gen != generation) return@post
                if (final) {
                    done?.invoke(if (failed && text.isNullOrEmpty()) null else text.orEmpty())
                } else if (!text.isNullOrEmpty()) {
                    onPartial?.invoke(text)
                }
            }
        }
    }

    private fun stopRecording() {
        recording = false
        recThread?.join(500)
        record?.run {
            try { stop() } catch (_: Exception) {}
            release()
        }
        record = null
    }

    /**
     * Konec nahrávání a přepis posledního kusu; výsledek (i prázdný, null = chyba)
     * přijde v hlavním vlákně až po všech kusech z průběhu.
     */
    fun stopAndTranscribe(done: (String?) -> Unit) {
        if (!recording) return
        stopRecording()
        val end = length
        // zbytek po poslední pauze; řeč se nepočítala jen pro nahrávky bez pauzy
        submit(chunkStart, end, maxOf(chunkSpeech, if (chunkStart == 0) end else 0), final = true) { text ->
            buffer = ShortArray(0)
            done(text)
        }
    }

    /** Zruší nahrávání bez přepisu. */
    fun cancel() {
        if (!recording) return
        stopRecording()
        generation++
        onPartial = null
        buffer = ShortArray(0)
    }
}
