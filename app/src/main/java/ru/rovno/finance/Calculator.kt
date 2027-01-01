package ru.rovno.finance

import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout

internal class MoneyField(val amount: EditText, val calculator: View)

internal fun MainActivity.moneyInput(parent: LinearLayout, hint: String, initial: String,
                                     top: Int = 6, size: Int = 16, showCurrency: Boolean = false,
                                     allowZero: Boolean = false, finance: Boolean = sectionStyle): MoneyField {
    val bar = parent.put(row().apply {
        background = if (finance) FinanceStyle.inputBox() else shape(field, 16, stroke)
        setPadding(0, 0, 4.dp, 0)
    }, top = top)
    val amount = bar.put(input(hint, initial, decimal = true).apply {
        background = null
        textSize = size.toFloat()
        if (showCurrency) minimumHeight = 62.dp
        if (finance) {
            financeFont(690)
            setHintTextColor(FinanceStyle.secondary)
        }
    }, 0, wrap, 1f)
    if (showCurrency) bar.put(label("₽", 21, muted, true).apply {
        pad(5, 0)
        if (finance) {
            financeFont(690)
            setTextColor(ink)
            followAmount(amount)
        }
    }, wrap)
    val calculator = bar.put(icon(R.drawable.ic_calculator, blue, 24, 48, description = "Калькулятор").apply {
        if (finance) setColorFilter(FinanceStyle.accent)
        tap { if (amount.isEnabled) openCalculator(amount, allowZero) }
    }, 48.dp, 48.dp)
    return MoneyField(amount, calculator)
}

internal fun android.widget.TextView.followAmount(amount: EditText) {
    // Keep the full field tappable. Move the suffix next to short amounts,
    // reserving its normal space at the end for long, scrolling numbers.
    fun updateSuffix() {
        val value = amount.value
        visibility = if (value.isBlank()) View.INVISIBLE else View.VISIBLE
        val end = amount.paddingLeft + amount.paint.measureText(value)
        translationX = (end - amount.width).coerceAtMost(0f)
    }
    amount.watch { updateSuffix() }
    amount.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateSuffix() }
    updateSuffix()
}

internal fun MainActivity.openCalculator(target: EditText, allowZero: Boolean) {
    getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(target.windowToken, 0)
    target.clearFocus()
    val calc = AmountCalculation(target.value)
    val sheet = Sheet(this, "Калькулятор")
    val display = sheet.body.put(row().apply {
        background = if (context.sectionStyle) FinanceStyle.panel() else shape(field, 16, stroke)
        setPadding(16.dp, 10.dp, 4.dp, 10.dp)
    }, top = 4)
    val lines = display.put(column(), 0, wrap, 1f)
    val detail = lines.put(figure("", 15, muted, Gravity.END))
    val number = lines.put(figure("0", 26, ink, Gravity.END).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }, top = 3)
    val error = sheet.body.put(label("", 14, coral).apply {
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }, top = 8)

    fun render() {
        val preview = if (calc.error == null) calc.preview() else null
        val symbol = if (calc.approximate) "≈" else "="
        detail.text = when {
            preview != null -> calc.expression
            calc.history.isNotEmpty() -> calc.history
            else -> ""
        }
        number.text = when {
            preview != null -> "$symbol ${preview.rubles()}"
            calc.history.isNotEmpty() -> "$symbol ${calc.expression} ₽"
            else -> calc.expression.ifEmpty { "0" }
        }
        error.text = calc.error
        error.visibility = if (calc.error == null) View.GONE else View.VISIBLE
    }

    display.put(icon(R.drawable.ic_erase, muted, 24, 48, description = "Стереть символ").apply {
        tap { calc.erase(); render() }
        setOnLongClickListener { calc.clear(); render(); true }
        tooltipText = "Удерживайте, чтобы очистить"
    }, 48.dp, 48.dp, left = 6)
    sheet.body.put(button("Готово", true) {
        val value = calc.amount(allowZero)
        if (value == null) render() else {
            target.setText(value.exact())
            target.setSelection(target.length())
            target.error = null
            sheet.close()
        }
    }, top = 14)

    listOf("123+", "456−", "789×", ".0=÷").forEachIndexed { index, keys ->
        val line = sheet.body.put(row(), top = if (index == 0) 16 else 7)
        keys.forEachIndexed { col, key ->
            val fillColor = when {
                key == '=' -> tint(sectionColor(blue), 52)
                col == 3 -> tint(sectionColor(blue), 26)
                sectionStyle -> FinanceStyle.chip
                else -> field
            }
            line.put(label(key.toString(), 25, if (col == 3) blue else ink, true, Gravity.CENTER).apply {
                contentDescription = "Клавиша $key"
                background = shape(fillColor, 13, stroke)
                tap { calc.press(key); render() }
            }, 0, 56.dp, 1f, left = if (col == 0) 0 else 7)
        }
    }
    render()
    sheet.show()
}
