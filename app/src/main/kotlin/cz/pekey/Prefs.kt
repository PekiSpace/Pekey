package cz.pekey

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration

/** Uživatelská nastavení klávesnice. Sdílí je aplikace (MainActivity) i služba klávesnice. */
object Prefs {

    const val FILE = "pekey_prefs"

    const val THEME = "theme"
    const val HEIGHT = "height"
    const val WIDTH = "width"
    const val HINTS = "hints"
    const val LEARN = "learn_words"
    const val AUTOCORRECT = "autocorrect"

    /** Síla automatických oprav: vypnuto / mírná / silná (nahrazuje přepínač AUTOCORRECT). */
    const val AUTOCORRECT_LEVEL = "autocorrect_level"
    const val CORRECT_OFF = "off"
    const val CORRECT_MILD = "mild"
    const val CORRECT_STRONG = "strong"
    const val PREDICT = "predict"
    const val SENTENCE_MODEL = "sentence_model"
    const val GESTURE_LIB = "gesture_lib"
    const val SWEET_SPOTS = "sweet_spots"
    const val NUMBER_ROW = "number_row"
    const val ONE_HAND = "one_hand"
    const val BOTTOM_LEFT = "bottom_left"
    const val BOTTOM_RIGHT = "bottom_right"
    const val SHAPE = "key_shape"
    const val FONT = "font"
    const val PREVIEW = "key_preview"

    /** Jak dlouho drží schránka položky (minuty; 0 = do restartu klávesnice). */
    const val CLIP_KEEP = "clip_keep_min"
    const val APP_LANG = "app_language"

    /** Zvlášť, aby zápis jazyka aplikace nespouštěl přenačtení nastavení klávesnice. */
    const val APP_LANG_FILE = "pekey_app_languages"

    const val ONE_HAND_OFF = "off"
    const val ONE_HAND_LEFT = "left"
    const val ONE_HAND_RIGHT = "right"

    const val SHAPE_ROUNDED = "rounded"
    const val SHAPE_ROUND = "round"
    const val SHAPE_SQUARE = "square"
    const val SHAPE_FLAT = "flat"

    const val FONT_DEFAULT = "default"
    const val FONT_MEDIUM = "medium"
    const val FONT_CONDENSED = "condensed"

    /** Znaky, které jdou dát na klávesy vedle mezerníku. */
    val BOTTOM_CHOICES = listOf(",", ".", "?", "!", "-", "'", ":", "@", "/")

    const val THEME_SYSTEM = "system"
    const val THEME_DARK = "dark"
    const val THEME_LIGHT = "light"
    const val THEME_BLACK = "black"

    /** Výška kláves v procentech výchozí výšky. */
    const val HEIGHT_MIN = 70
    const val HEIGHT_MAX = 140

    fun of(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun theme(ctx: Context): String = of(ctx).getString(THEME, THEME_SYSTEM) ?: THEME_SYSTEM
    fun height(ctx: Context): Int = of(ctx).getInt(HEIGHT, 100).coerceIn(HEIGHT_MIN, HEIGHT_MAX)

    /** Šířka kláves v procentech šířky obrazovky (100 = celá), klávesy uprostřed. */
    const val WIDTH_MIN = 60
    const val WIDTH_MAX = 100
    fun width(ctx: Context): Int = of(ctx).getInt(WIDTH, 100).coerceIn(WIDTH_MIN, WIDTH_MAX)
    fun hints(ctx: Context): Boolean = of(ctx).getBoolean(HINTS, true)
    fun learn(ctx: Context): Boolean = of(ctx).getBoolean(LEARN, true)

    /** Ručně zapnutý anonymní režim (panel úprav): nic se neučí ani neukládá do historie. */
    const val INCOGNITO = "incognito"
    fun incognito(ctx: Context): Boolean = of(ctx).getBoolean(INCOGNITO, false)
    fun autocorrect(ctx: Context): Boolean = autocorrectLevel(ctx) != CORRECT_OFF

    /** Bez nové volby platí starý přepínač: zapnuto = mírná, vypnuto = vypnuto. */
    fun autocorrectLevel(ctx: Context): String {
        val p = of(ctx)
        return when (p.getString(AUTOCORRECT_LEVEL, null)) {
            CORRECT_OFF -> CORRECT_OFF
            CORRECT_STRONG -> CORRECT_STRONG
            CORRECT_MILD -> CORRECT_MILD
            else -> if (p.getBoolean(AUTOCORRECT, true)) CORRECT_MILD else CORRECT_OFF
        }
    }
    fun predict(ctx: Context): Boolean = of(ctx).getBoolean(PREDICT, true)

    /** Předpověď dalšího slova z celé věty malým jazykovým modelem (jen čeština). */
    fun sentenceModel(ctx: Context): Boolean = of(ctx).getBoolean(SENTENCE_MODEL, true)

    /** Emoji ke slovu v liště návrhů (pivo → 🍺). */
    const val EMOJI_SUGGEST = "emoji_suggest"
    fun emojiSuggest(ctx: Context): Boolean = of(ctx).getBoolean(EMOJI_SUGGEST, true)

    /** Vibrace při stisku v ms (0 = vypnuto) a zvuk při stisku. */
    const val VIBRATE = "vibrate_ms"
    const val SOUND = "key_sound"
    fun vibrate(ctx: Context): Int = of(ctx).getString(VIBRATE, "0")?.toIntOrNull()?.coerceIn(0, 60) ?: 0
    fun sound(ctx: Context): Boolean = of(ctx).getBoolean(SOUND, false)

    /** Návrhy a gesta i z druhého jazyka (čeština + angličtina) bez přepínání. */
    const val BILINGUAL = "bilingual"
    fun bilingual(ctx: Context): Boolean = of(ctx).getBoolean(BILINGUAL, true)

    /** Gesta rozpoznává knihovna .so (true), nebo vlastní engine (false, výchozí). */

    /**
     * Jak se knihovně předávají středy kláves (sweet spots): 0 = vůbec (výchozí),
     * 1 = jako AOSP (dosah 0,17 × úhlopříčka klávesy), 2 = široký dosah (0,6 × šířka).
     */
    fun sweetSpots(ctx: Context): Int = of(ctx).getInt(SWEET_SPOTS, 0).coerceIn(0, 2)
    fun numberRow(ctx: Context): Boolean = topRow(ctx) != TOP_OFF

    /** Horní řada: číslice, česká diakritika (ě š č ř ž ý á í é ů), nebo žádná. */
    const val TOP_ROW = "top_row"
    const val TOP_DIGITS = "digits"
    const val TOP_CZECH = "czech"
    const val TOP_OFF = "off"
    fun topRow(ctx: Context): String = of(ctx).getString(TOP_ROW, null)
        ?: if (of(ctx).getBoolean(NUMBER_ROW, true)) TOP_DIGITS else TOP_OFF
    fun oneHand(ctx: Context): String = of(ctx).getString(ONE_HAND, ONE_HAND_OFF) ?: ONE_HAND_OFF
    fun bottomLeft(ctx: Context): String =
        of(ctx).getString(BOTTOM_LEFT, ",")?.takeIf { it in BOTTOM_CHOICES } ?: ","
    fun bottomRight(ctx: Context): String =
        of(ctx).getString(BOTTOM_RIGHT, ".")?.takeIf { it in BOTTOM_CHOICES } ?: "."
    fun shape(ctx: Context): String = of(ctx).getString(SHAPE, SHAPE_ROUNDED) ?: SHAPE_ROUNDED
    fun font(ctx: Context): String = of(ctx).getString(FONT, FONT_DEFAULT) ?: FONT_DEFAULT
    fun preview(ctx: Context): Boolean = of(ctx).getBoolean(PREVIEW, true)

    fun clipKeep(ctx: Context): Int = of(ctx).getString(CLIP_KEEP, "60")?.toIntOrNull() ?: 60

    /** Jazyk podle aplikace: klávesnice si pro každou aplikaci pamatuje poslední jazyk. */
    fun appLang(ctx: Context): Boolean = of(ctx).getBoolean(APP_LANG, true)

    fun appLangs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(APP_LANG_FILE, Context.MODE_PRIVATE)

    /** Všechno, co ovlivňuje vzhled a rozložení klávesnice. */
    fun look(ctx: Context) = Look(
        palette = palette(ctx),
        height = height(ctx),
        width = width(ctx),
        hints = hints(ctx),
        numberRow = numberRow(ctx),
        czechRow = topRow(ctx) == TOP_CZECH,
        oneHand = oneHand(ctx),
        bottomLeft = bottomLeft(ctx),
        bottomRight = bottomRight(ctx),
        shape = shape(ctx),
        font = font(ctx),
        preview = preview(ctx),
        enQwerty = enQwerty(ctx),
        spaceName = spaceName(ctx),
        vibrate = vibrate(ctx),
        sound = sound(ctx),
        cursorSpeed = cursorSpeed(ctx)
    )

    /** Rychlost kurzoru při tahu po mezerníku; 85 = původní rychlost. */
    const val CURSOR_SPEED = "cursor_speed"
    const val CURSOR_SPEED_MIN = 50
    const val CURSOR_SPEED_MAX = 100
    const val CURSOR_SPEED_DEFAULT = 85
    fun cursorSpeed(ctx: Context): Int =
        of(ctx).getInt(CURSOR_SPEED, CURSOR_SPEED_DEFAULT).coerceIn(CURSOR_SPEED_MIN, CURSOR_SPEED_MAX)

    /** Jméno na mezerníku; prázdné = Pekey. */
    const val SPACE_NAME = "space_name"
    fun spaceName(ctx: Context): String = of(ctx).getString(SPACE_NAME, "")?.trim() ?: ""

    /** Barva klávesnice (pozadí a klávesy); „theme“ = podle motivu. */
    const val KB_COLOR = "kb_color"
    val KB_COLOR_CHOICES = listOf(
        "theme" to "Podle motivu", "navy" to "Noční modrá", "forest" to "Lesní zelená",
        "wine" to "Vínová", "plum" to "Švestková", "graphite" to "Grafit",
        "sand" to "Písková", "mint" to "Mátová", "sky" to "Nebeská"
    )
    fun kbColor(ctx: Context): String = of(ctx).getString(KB_COLOR, "theme") ?: "theme"

    /** Pozadí, klávesa, stisknutá klávesa; světlé barvy mají tmavé písmo. */
    private fun kbColors(id: String): Triple<Int, Int, Int>? = when (id) {
        "navy" -> Triple(0xFF0F1A2E.toInt(), 0xFF1C2B47.toInt(), 0xFF2B3F66.toInt())
        "forest" -> Triple(0xFF0F1F17.toInt(), 0xFF1C3328.toInt(), 0xFF2A4A3A.toInt())
        "wine" -> Triple(0xFF24101A.toInt(), 0xFF3A1C2B.toInt(), 0xFF552A3F.toInt())
        "plum" -> Triple(0xFF1C1428.toInt(), 0xFF2D2140.toInt(), 0xFF44325F.toInt())
        "graphite" -> Triple(0xFF202124.toInt(), 0xFF34363B.toInt(), 0xFF4A4D54.toInt())
        "sand" -> Triple(0xFFEDE6DA.toInt(), 0xFFFFFBF4.toInt(), 0xFFD9CFBF.toInt())
        "mint" -> Triple(0xFFDDEDE6.toInt(), 0xFFF6FFFB.toInt(), 0xFFC3DCD1.toInt())
        "sky" -> Triple(0xFFDCE8F7.toInt(), 0xFFF5F9FF.toInt(), 0xFFC2D4EC.toInt())
        else -> null
    }
    private val LIGHT_KB = setOf("sand", "mint", "sky")

    /** Angličtina na QWERTY (výchozí vypnuto: QWERTZ jako čeština). */
    const val EN_QWERTY = "en_qwerty"
    fun enQwerty(ctx: Context): Boolean = of(ctx).getBoolean(EN_QWERTY, false)

    /** Barva zvýraznění (Enter, Shift, stopa gesta, vybraný návrh). */
    const val ACCENT = "accent_color"
    val ACCENT_CHOICES = listOf(
        "2D7BFF" to "Modrá", "1FA971" to "Zelená", "E5484D" to "Červená", "F2994A" to "Oranžová",
        "8E5CF0" to "Fialová", "E85AAD" to "Růžová", "17A2B8" to "Tyrkysová", "8E9099" to "Šedá"
    )
    fun accent(ctx: Context): String = of(ctx).getString(ACCENT, "2D7BFF") ?: "2D7BFF"

    /** Průhlednost klávesnice v % (0 = neprůhledná). */
    const val TRANSPARENCY = "transparency"
    const val TRANSPARENCY_MAX = 80
    fun transparency(ctx: Context): Int = of(ctx).getInt(TRANSPARENCY, 0).coerceIn(0, TRANSPARENCY_MAX)

    /** Barvy motivu s vybranou barvou zvýraznění a průhledností. */
    fun palette(ctx: Context): Palette {
        val id = kbColor(ctx)
        val theme = basePalette(ctx)
        val base = kbColors(id)?.let { (bg, key, down) ->
            val light = id in LIGHT_KB
            Palette(
                background = bg,
                key = key,
                keyDown = down,
                accent = theme.accent,
                popup = if (light) key else bg,
                text = if (light) 0xFF1C1C22.toInt() else 0xFFEDEDF2.toInt(),
                hint = if (light) 0xFF6E6F7A.toInt() else 0xFF9AA0AE.toInt(),
                notice = if (light) 0xFF8A8B96.toInt() else 0xFF7A7F8C.toInt(),
                divider = down,
                trail = theme.trail
            )
        } ?: theme
        val accent = (0xFF000000 or (accent(ctx).toLongOrNull(16) ?: 0x2D7BFF)).toInt()
        val t = transparency(ctx)
        fun alpha(c: Int, keep: Float): Int {
            val a = ((255 * (1f - t / 100f * keep))).toInt().coerceIn(0, 255)
            return (c and 0x00FFFFFF) or (a shl 24)
        }
        return Palette(
            background = alpha(base.background, 1f),
            key = alpha(base.key, 0.7f),
            keyDown = base.keyDown,
            accent = accent,
            popup = base.popup,
            text = base.text,
            hint = base.hint,
            notice = base.notice,
            divider = base.divider,
            trail = accent
        )
    }

    /** Barvy podle zvoleného motivu; „podle systému“ se řídí tmavým režimem Androidu. */
    private fun basePalette(ctx: Context): Palette = when (theme(ctx)) {
        THEME_DARK -> Palette.DARK
        THEME_LIGHT -> Palette.LIGHT
        THEME_BLACK -> Palette.BLACK
        else -> {
            val night = ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            if (night == Configuration.UI_MODE_NIGHT_YES) Palette.DARK else Palette.LIGHT
        }
    }
}

/** Vzhled a rozložení klávesnice v jednom balíku (pro PekeyKeyboardView). */
data class Look(
    val palette: Palette,
    val height: Int,
    val width: Int,
    val hints: Boolean,
    val numberRow: Boolean,
    val oneHand: String,
    val bottomLeft: String,
    val bottomRight: String,
    val shape: String,
    val font: String,
    val preview: Boolean,
    val enQwerty: Boolean,
    val spaceName: String = "",
    val vibrate: Int = 0,
    val sound: Boolean = false,
    val czechRow: Boolean = false,
    val cursorSpeed: Int = Prefs.CURSOR_SPEED_DEFAULT
)

/** Barvy klávesnice. */
class Palette(
    val background: Int,
    val key: Int,
    val keyDown: Int,
    val accent: Int,
    val popup: Int,
    val text: Int,
    val hint: Int,
    val notice: Int,
    val divider: Int,
    val trail: Int
) {
    companion object {
        val DARK = Palette(
            background = 0xFF1B1B1F.toInt(),
            key = 0xFF2E2F36.toInt(),
            keyDown = 0xFF4A4C57.toInt(),
            accent = 0xFF2D7BFF.toInt(),
            popup = 0xFF14141A.toInt(),
            text = 0xFFEDEDF2.toInt(),
            hint = 0xFF9A9BA8.toInt(),
            notice = 0xFF6B6C78.toInt(),
            divider = 0xFF3A3B44.toInt(),
            trail = 0xFF2D7BFF.toInt()
        )

        val LIGHT = Palette(
            background = 0xFFE4E5EB.toInt(),
            key = 0xFFFFFFFF.toInt(),
            keyDown = 0xFFC6C8D1.toInt(),
            accent = 0xFF2D7BFF.toInt(),
            popup = 0xFFF4F4F8.toInt(),
            text = 0xFF1C1C22.toInt(),
            hint = 0xFF6E6F7A.toInt(),
            notice = 0xFF8A8B96.toInt(),
            divider = 0xFFC9CBD3.toInt(),
            trail = 0xFF2D7BFF.toInt()
        )

        val BLACK = Palette(
            background = 0xFF000000.toInt(),
            key = 0xFF1A1A1F.toInt(),
            keyDown = 0xFF3A3B44.toInt(),
            accent = 0xFF2D7BFF.toInt(),
            popup = 0xFF0C0C10.toInt(),
            text = 0xFFEDEDF2.toInt(),
            hint = 0xFF8A8B98.toInt(),
            notice = 0xFF5E5F6A.toInt(),
            divider = 0xFF2A2B32.toInt(),
            trail = 0xFF2D7BFF.toInt()
        )
    }
}
