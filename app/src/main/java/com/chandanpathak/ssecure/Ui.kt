package com.chandanpathak.ssecure

import android.app.Activity
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

fun View.dp(value: Int) = (value * resources.displayMetrics.density).toInt()
fun Activity.dp(value: Int) = (value * resources.displayMetrics.density).toInt()

val Activity.isDark: Boolean
    get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

fun Activity.column() = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.CENTER_HORIZONTAL
    setPadding(dp(24), dp(24), dp(24), dp(24))
}

fun Activity.text(value: String, size: Float = 16f) = TextView(this).apply {
    text = value
    textSize = size
    gravity = Gravity.CENTER
    setPadding(0, dp(6), 0, dp(6))
}

fun Activity.button(label: String, onClick: () -> Unit) = Button(this).apply {
    text = label
    isAllCaps = false
    setOnClickListener { onClick() }
}

fun Activity.card() = column().apply {
    background = GradientDrawable().apply {
        setColor(if (isDark) 0xF01C1E24.toInt() else 0xF0FFFFFF.toInt())
        cornerRadius = dp(28).toFloat()
    }
}

/** PIN and password use the system keyboard; pattern uses the pad. */
fun Activity.secretInput(type: SecretType, onDone: (String) -> Unit): View {
    if (type == SecretType.PATTERN) {
        return PatternView(this, onDone).apply {
            layoutParams = LinearLayout.LayoutParams(dp(230), dp(230))
        }
    }
    val field = EditText(this).apply {
        hint = if (type == SecretType.PIN) "PIN" else "Password"
        gravity = Gravity.CENTER
        isSingleLine = true
        inputType = if (type == SecretType.PIN) {
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        } else {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        layoutParams = LinearLayout.LayoutParams(dp(230), LinearLayout.LayoutParams.WRAP_CONTENT)
    }
    field.setOnEditorActionListener { _, _, event ->
        if (event == null || event.action == android.view.KeyEvent.ACTION_DOWN) {
            val value = field.text.toString()
            field.text.clear()
            if (value.isNotEmpty()) onDone(value)
        }
        true
    }
    field.postDelayed({
        field.requestFocus()
        getSystemService(InputMethodManager::class.java).showSoftInput(field, 0)
    }, 200)
    return field
}
