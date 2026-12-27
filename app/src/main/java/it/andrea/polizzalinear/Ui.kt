package it.andrea.polizzalinear

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

val dateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

fun formatDate(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(dateFormat)

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

fun Activity.scrollingColumn(): LinearLayout {
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(32))
    }
    setContentView(ScrollView(this).apply {
        fitsSystemWindows = true
        addView(column)
    })
    return column
}

fun <T : View> LinearLayout.add(view: T, bottomDp: Int = 12): T {
    addView(view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
        bottomMargin = context.dp(bottomDp)
    })
    return view
}

fun LinearLayout.label(value: String, size: Float = 16f, bold: Boolean = false, bottomDp: Int = 12): TextView =
    add(TextView(context).apply {
        text = value
        textSize = size
        setTextColor(Color.rgb(33, 33, 33))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }, bottomDp)

fun LinearLayout.button(value: String, onClick: () -> Unit): Button =
    add(Button(context).apply {
        text = value
        isAllCaps = false
        setOnClickListener { onClick() }
    })

/** Riquadro bianco con titolo e dettagli, apribile con un tocco. */
fun LinearLayout.card(title: String, details: String, onClick: () -> Unit) {
    val card = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(context.dp(16), context.dp(14), context.dp(16), context.dp(14))
        background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = context.dp(12).toFloat()
        }
        setOnClickListener { onClick() }
    }
    card.label(title, bold = true, bottomDp = 4)
    card.label(details, size = 14f, bottomDp = 0)
    add(card)
}

fun LinearLayout.field(
    name: String,
    value: String,
    hintText: String = "",
    type: Int = InputType.TYPE_CLASS_TEXT,
): EditText {
    label(name, size = 14f, bottomDp = 0)
    return add(EditText(context).apply {
        inputType = type
        hint = hintText
        setText(value)
        contentDescription = name
    })
}
