package it.andrea.polizzalinear

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

val dateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

fun formatDate(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(dateFormat)

object Palette {
    val ground = Color.parseColor("#EEF1F0")
    val surface = Color.WHITE
    val ink = Color.parseColor("#14211F")
    val muted = Color.parseColor("#566663")
    val brand = Color.parseColor("#0E4D45")
    val brandSoft = Color.parseColor("#DCEBE7")
    val onBrandMuted = Color.parseColor("#B9D6D0")
    val field = Color.parseColor("#F1F5F4")
    val outline = Color.parseColor("#C9D4D1")
    val amber = Color.parseColor("#F5C04E")
    val amberSoft = Color.parseColor("#FFF2D2")
    val danger = Color.parseColor("#B3261E")
    val dangerSoft = Color.parseColor("#FADFDC")
    val plateBlue = Color.parseColor("#003DA5")
}

private val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

private fun Context.rounded(color: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = dp(radius).toFloat()
    if (stroke != null) setStroke(dp(1), stroke)
}

private fun touchable(background: Drawable, ripple: Int) =
    RippleDrawable(ColorStateList.valueOf(ripple), background, null)

private fun Context.icon(id: Int, tint: Int): Drawable? = getDrawable(id)?.mutate()?.apply {
    setTint(tint)
    setBounds(0, 0, dp(22), dp(22))
}

/** Schermata a scorrimento con titolo; [footer] resta sempre visibile in basso. */
fun Activity.screen(title: String, back: Boolean = true, footer: (LinearLayout.() -> Unit)? = null): LinearLayout {
    val content = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(4), dp(16), dp(32))
    }
    val header = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(if (back) 4 else 16), dp(8), dp(16), dp(8))
        if (back) {
            addView(ImageButton(context).apply {
                setImageDrawable(context.icon(R.drawable.ic_indietro, Palette.ink))
                background = touchable(context.rounded(Palette.ground, 24), Palette.outline)
                contentDescription = "Indietro"
                setOnClickListener { finish() }
            }, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        addView(TextView(context).apply {
            text = title
            textSize = 24f
            typeface = medium
            setTextColor(Palette.ink)
            setPadding(dp(if (back) 4 else 0), dp(8), 0, dp(8))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    }
    setContentView(LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        fitsSystemWindows = true
        setBackgroundColor(Palette.ground)
        addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ScrollView(context).apply { addView(content) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        if (footer != null) {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Palette.surface)
                setPadding(dp(16), dp(10), dp(16), dp(10))
                footer()
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    })
    return content
}

fun <T : View> LinearLayout.add(view: T, bottomDp: Int = 12): T {
    addView(view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
        bottomMargin = context.dp(bottomDp)
    })
    return view
}

fun LinearLayout.column(bottomDp: Int = 0): LinearLayout =
    add(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }, bottomDp)

fun LinearLayout.label(
    value: CharSequence,
    size: Float = 16f,
    bold: Boolean = false,
    color: Int = Palette.ink,
    bottomDp: Int = 12,
): TextView = add(TextView(context).apply {
    text = value
    textSize = size
    setTextColor(color)
    setLineSpacing(0f, 1.12f)
    if (bold) typeface = medium
}, bottomDp)

fun LinearLayout.note(value: CharSequence, bottomDp: Int = 12): TextView =
    label(value, size = 14f, color = Palette.muted, bottomDp = bottomDp)

fun LinearLayout.sectionTitle(value: String) {
    label(value, size = 19f, bold = true, bottomDp = 8).setPadding(0, context.dp(12), 0, 0)
}

/** Riquadro che raccoglie informazioni collegate. */
fun LinearLayout.panel(
    title: String? = null,
    color: Int = Palette.surface,
    bottomDp: Int = 12,
    onClick: (() -> Unit)? = null,
    content: LinearLayout.() -> Unit,
): LinearLayout = add(LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(context.dp(16), context.dp(16), context.dp(16), context.dp(16))
    val shape = context.rounded(color, 16)
    background = if (onClick == null) shape else touchable(shape, Palette.outline)
    if (onClick != null) setOnClickListener { onClick() }
    if (title != null) label(title, size = 18f, bold = true)
    content()
}, bottomDp)

/** Due colonne di uguale larghezza. */
fun LinearLayout.pair(first: LinearLayout.() -> Unit, second: LinearLayout.() -> Unit) {
    add(LinearLayout(context).apply {
        for ((index, content) in listOf(first, second).withIndex()) {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                content()
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { if (index == 0) marginEnd = context.dp(12) })
        }
    }, bottomDp = 0)
}

/** Dato importante: etichetta piccola, valore in evidenza. */
fun LinearLayout.data(name: String, value: String, onBrand: Boolean = false, copy: Boolean = false) {
    val box = column(bottomDp = 12)
    box.label(name, size = 13f, color = if (onBrand) Palette.onBrandMuted else Palette.muted, bottomDp = 0)
    box.label(value.ifBlank { "—" }, size = 18f, bold = true, color = if (onBrand) Color.WHITE else Palette.ink, bottomDp = 0)
    if (copy) {
        box.setOnClickListener {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(name, value))
            Toast.makeText(context, "$name copiato", Toast.LENGTH_SHORT).show()
        }
    }
}

fun LinearLayout.chip(value: String, background: Int, textColor: Int, bottomDp: Int = 12) {
    addView(TextView(context).apply {
        text = value
        textSize = 14f
        typeface = medium
        setTextColor(textColor)
        setPadding(context.dp(12), context.dp(6), context.dp(12), context.dp(6))
        this.background = context.rounded(background, 16)
    }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { bottomMargin = context.dp(bottomDp) })
}

/** La targa come si vede sull'auto. */
fun LinearLayout.plate(value: String) {
    val spaced = if (Regex("[A-Z]{2}\\d{3}[A-Z]{2}").matches(value)) {
        "${value.take(2)} ${value.substring(2, 5)} ${value.takeLast(2)}"
    } else {
        value
    }
    addView(LinearLayout(context).apply {
        contentDescription = "Targa $value"
        background = context.rounded(Color.WHITE, 6, Palette.ink)
        clipToOutline = true
        fun band() = addView(View(context).apply { setBackgroundColor(Palette.plateBlue) },
            LinearLayout.LayoutParams(context.dp(14), MATCH_PARENT))
        band()
        addView(TextView(context).apply {
            text = spaced
            textSize = 24f
            letterSpacing = 0.04f
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
            setTextColor(Palette.ink)
            setPadding(context.dp(14), context.dp(4), context.dp(14), context.dp(4))
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        band()
    }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { bottomMargin = context.dp(14) })
}

enum class ButtonStyle { PRIMARY, SOFT, DANGER, PLAIN }

fun LinearLayout.button(
    value: String,
    style: ButtonStyle = ButtonStyle.SOFT,
    icon: Int? = null,
    bottomDp: Int = 12,
    onClick: () -> Unit,
): Button {
    val (fill, ink) = when (style) {
        ButtonStyle.PRIMARY -> Palette.brand to Color.WHITE
        ButtonStyle.SOFT -> Palette.brandSoft to Palette.brand
        ButtonStyle.DANGER -> Palette.danger to Color.WHITE
        ButtonStyle.PLAIN -> Color.TRANSPARENT to Palette.brand
    }
    return add(Button(context).apply {
        text = value
        textSize = 16f
        typeface = medium
        isAllCaps = false
        stateListAnimator = null
        setTextColor(ink)
        minHeight = context.dp(52)
        setPadding(context.dp(16), context.dp(10), context.dp(16), context.dp(10))
        background = touchable(context.rounded(fill, 14), Palette.outline)
        if (icon != null) {
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            compoundDrawablePadding = context.dp(12)
            setCompoundDrawablesRelative(context.icon(icon, ink), null, null, null)
        }
        setOnClickListener { onClick() }
    }, bottomDp)
}

fun LinearLayout.field(
    name: String,
    value: String,
    hintText: String = "",
    type: Int = InputType.TYPE_CLASS_TEXT,
): EditText {
    label(name, size = 14f, color = Palette.muted, bottomDp = 4)
    return add(EditText(context).apply {
        inputType = type
        hint = hintText
        textSize = 17f
        setTextColor(Palette.ink)
        setText(value)
        contentDescription = name
        minHeight = context.dp(50)
        setPadding(context.dp(14), context.dp(12), context.dp(14), context.dp(12))
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), context.rounded(Palette.surface, 10, Palette.brand))
            addState(intArrayOf(), context.rounded(Palette.field, 10, Palette.outline))
        }
    }, bottomDp = 14)
}

/** Date e importi in risalto. */
fun emphasized(text: String): CharSequence = SpannableString(text).apply {
    for (range in MailText.factRanges(text)) {
        setSpan(StyleSpan(Typeface.BOLD), range.first, range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(ForegroundColorSpan(Palette.brand), range.first, range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}

/** Documento salvato come "2026-01-10 polizza.pdf": mostra nome e data separati. */
fun LinearLayout.documentCard(policyId: String, file: File) {
    val date = runCatching { LocalDate.parse(file.name.take(10)).format(dateFormat) }.getOrNull()
    val name = if (date == null) file.name else file.name.drop(11)
    panel(bottomDp = 8, onClick = { LocalFiles.open(context, policyId, file) }) {
        label(name, bold = true, bottomDp = 2).apply {
            compoundDrawablePadding = context.dp(12)
            setCompoundDrawablesRelative(context.icon(R.drawable.ic_documento, Palette.brand), null, null, null)
        }
        note(date?.let { "Ricevuto il $it" } ?: "Tocca per aprire", bottomDp = 0).setPadding(context.dp(34), 0, 0, 0)
    }
}
