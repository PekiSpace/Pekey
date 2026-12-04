package cz.pekey

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView

/** Jen ladicí build: pole různých typů, do kterých testy v emulátoru píšou přes Pekey. */
class TestFieldsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = resources.displayMetrics.density
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * d).toInt(), (32 * d).toInt(), (16 * d).toInt(), (16 * d).toInt())
        }
        fun field(name: String, type: Int, lines: Int = 1) {
            col.addView(EditText(this).apply {
                hint = name
                contentDescription = name
                inputType = type
                if (lines > 1) minLines = lines else isSingleLine = true
            }, LinearLayout.LayoutParams(-1, -2))
        }
        field("text", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT)
        field("veta", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT)
        field("email", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        field("url", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        field("cislo", InputType.TYPE_CLASS_NUMBER)
        field("telefon", InputType.TYPE_CLASS_PHONE)
        field("heslo", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        field("zprava", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, 3)
        setContentView(ScrollView(this).apply { addView(col) })
    }
}
