package ru.rovno.finance

import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

internal val MainActivity.compactEntry get() = with(resources.configuration) {
    screenWidthDp < 365 * fontScale
}
internal val MainActivity.entryTextSize get() = if (compactEntry) 13 else 15

internal val Kind.entryTint get() = if (incoming) FinanceStyle.mint else FinanceStyle.peach

internal fun MainActivity.entrySheet(category: Category, editing: Boolean): Sheet {
    val kind = category.kind
    val overline = row().apply {
        put(icon(if (kind.incoming) R.drawable.ic_in else R.drawable.ic_out, kind.entryTint, 16), 16.dp, 16.dp)
        put(label(if (editing) "Изменить операцию" else kind.singular, 14, kind.entryTint)
            .financeFont(650), wrap, left = 5)
    }
    return Sheet(this, category.name, finance = true, overline = overline).apply {
        heading.textSize = 23f
        heading.maxLines = 2
        heading.ellipsize = android.text.TextUtils.TruncateAt.END
        leading.setPadding(0, 0, 15.dp, 0)
        leading.clipToPadding = false
        leading.addView(FinanceGlass(this@entrySheet, category.icon), 58.dp, 58.dp)
    }
}

internal fun Sheet.entryInitial(symbol: SubIcon) = leading.categoryInitial(symbol, 23)

internal fun FrameLayout.categoryInitial(symbol: SubIcon, size: Int) {
    if (childCount > 1) removeViewAt(1)
    val letter = symbol.letter ?: return
    addView(ImageView(context).apply {
        background = shape(0xff38394d.toInt(), (size+1)/2, 0xff22232c.toInt())
        setImageResource(letter)
        if (symbol.tone > 1) setColorFilter(pickerTone(symbol.tone).letter)
        pad(1)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }, FrameLayout.LayoutParams(size.dp, size.dp, Gravity.END or Gravity.BOTTOM).apply {
        setMargins(0, 0, -2.dp, 0)
    })
}

internal fun MainActivity.entryAmountField(initial: String, color: Int) =
    input("0 ₽", initial, decimal = true).apply {
        id = View.generateViewId()
        background = null
        minimumHeight = 48.dp
        includeFontPadding = false
        textSize = 37f
        setTextColor(color)
        setHintTextColor(tint(color, 175))
        financeFont(680)
        letterSpacing = -.043f
        pad(0)
        // Fit large balances before resorting to horizontal editing.
        fun fit() {
            if (width <= 0) return
            val max = if (isEnabled) 37f else 32f
            val unit = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 1f, resources.displayMetrics)
            val full = paint.measureText(text.toString()) * unit / textSize
            val size = if (full > 0) ((width - 3.dp) / full).coerceIn(21f, max) else max
            if (kotlin.math.abs(size * unit - textSize) > 0.5f) textSize = size
        }
        watch { fit() }
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fit() }
    }

internal class EntryAmount(private val host: MainActivity, sheet: Sheet, category: Category, initial: String) {
    private val color = category.kind.entryTint
    private val panel = sheet.body.put(BalancePanel(host, finance = true).apply {
        waveColor = tint(color, 32)
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xff31323f.toInt(), 0xff292a35.toInt(),
                if (category.kind.incoming) 0xff2e3b40.toInt() else 0xff3d343d.toInt())).apply {
            cornerRadius = 21.dp.toFloat()
            setStroke(1.dp, FinanceStyle.border)
        }
        setPadding(16.dp, 13.dp, 14.dp, 13.dp)
    }, top = 12)
    private val line = panel.put(host.row())
    private val numbers = line.put(host.column(), 0, wrap, 1f)
    private val caption = numbers.put(host.label("Сумма", 14, 0xffd4d5e0.toInt()).financeFont(570))
    private val value = numbers.put(host.row())
    val amount = value.put(host.entryAmountField(initial, color), 0, wrap, 1f)
    private val currency = value.put(host.label("₽", 32, color).financeFont(650).apply {
        pad(6, 0)
        followAmount(amount)
    }, wrap)
    private fun control(res: Int, description: String?) = line.put(
        host.icon(res, FinanceStyle.accent, 30, 48, description = description),
        48.dp, 48.dp, left = 5)
    private val calculator = control(R.drawable.ic_calculator, "Калькулятор")
    val rescan = control(R.drawable.ic_scan, null)
    private val shortcuts = panel.put(host.amountShortcuts(category, amount), top = 10)
    val keypad = host.entryKeypad(sheet, amount) { focused ->
        (panel.background as GradientDrawable).setStroke(1.dp,
            if (focused) tint(FinanceStyle.accent, 135) else FinanceStyle.border)
    }

    init {
        caption.labelFor = amount.id
        rescan.visibility = View.GONE
        calculator.tap { host.openCalculator(amount, false) }
        amount.watch { if (amount.error != null) amount.error = null }
        numbers.setOnClickListener {
            if (amount.isEnabled) {
                amount.requestFocus()
                amount.performClick()
            }
        }
        numbers.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun showTotal(fromProducts: Boolean, expense: Boolean) {
        caption.text = if (fromProducts) "Итого по товарам" else "Сумма"
        shortcuts.visibility = if (fromProducts) View.GONE else View.VISIBLE
        calculator.visibility = shortcuts.visibility
        rescan.visibility = if (fromProducts && expense) View.VISIBLE else View.GONE
        rescan.contentDescription = if (fromProducts && expense) "Сканировать чек" else null
        amount.textSize = if (fromProducts) 32f else 37f
        currency.textSize = if (fromProducts) 28f else 32f
        if (fromProducts) amount.clearFocus()
        amount.isEnabled = !fromProducts
    }
}

internal fun MainActivity.entryTool(title: String, res: Int) = row().apply {
    background = shape(0x0ec0c6ff, 16, 0x21c0c6ff)
    minimumHeight = 49.dp
    gravity = Gravity.CENTER
    pad(4, 6)
    val size = if (compactEntry) 16 else 19
    put(icon(res, FinanceStyle.accent, size), size.dp, size.dp)
    put(label(title, if (compactEntry) 12 else 14, FinanceStyle.accent, align = Gravity.CENTER)
        .financeFont(670), wrap, left = if (compactEntry) 4 else 6)
}

internal fun MainActivity.entryGroup(parent: LinearLayout, top: Int = 16) =
    parent.put(column().apply {
        background = shape(0x09ffffff, 19, FinanceStyle.border)
        pad(if (compactEntry) 11 else 15, 0)
    }, top = top)

internal fun MainActivity.entryLine(parent: LinearLayout, res: Int, title: String): LinearLayout {
    if (parent.childCount > 0) parent.divider().setBackgroundColor(FinanceStyle.border)
    val line = parent.put(row().apply { minimumHeight = 56.dp })
    val size = if (compactEntry) 18 else 21
    line.put(icon(res, FinanceStyle.accent, size), size.dp, size.dp)
    line.put(label(title, entryTextSize, 0xffd2d3e2.toInt()).financeFont(550),
        wrap, left = if (compactEntry) 6 else 10)
    return line
}

internal fun MainActivity.entryPicker(parent: LinearLayout, res: Int, title: String,
                                      value: String, click: () -> Unit): TextView {
    val line = entryLine(parent, res, title)
    val selected = line.put(label(value, entryTextSize, align = Gravity.END or Gravity.CENTER_VERTICAL)
        .financeFont(630).apply { pad(0, 10) }, 0, wrap, 1f, left = 8)
    line.put(icon(R.drawable.ic_next, FinanceStyle.secondary, 16), 16.dp, 16.dp, left = 6)
    line.tap(click)
    return selected
}

internal fun MainActivity.entryComment(parent: LinearLayout, initial: String): EditText {
    val box = parent.put(row().apply {
        background = shape(0x0bffffff, 16, 0x0dffffff)
        setPadding(15.dp, 6.dp, 15.dp, 6.dp)
        minimumHeight = 54.dp
    }, top = 12)
    box.put(icon(R.drawable.ic_forecast_chat, FinanceStyle.accent, 21), 21.dp, 21.dp)
    val fields = box.put(column(), 0, wrap, 1f, left = 11)
    val caption = fields.put(label("Комментарий", 12, FinanceStyle.secondary).financeFont(550))
    val note = fields.put(input("Добавить комментарий", initial, lines = 4).financeFont(560).apply {
        id = View.generateViewId()
        background = null
        setMinLines(1)
        minimumHeight = 0
        textSize = 15f
        includeFontPadding = false
        pad(0, 2)
        setHintTextColor(FinanceStyle.secondary)
    })
    caption.labelFor = note.id
    fun update() {
        caption.visibility = if (note.hasFocus() || note.length() > 0) View.VISIBLE else View.GONE
        note.maxLines = if (note.hasFocus()) 4 else 2
    }
    note.setOnFocusChangeListener { _, _ -> update() }
    note.watch { update() }
    update()
    box.setOnClickListener {
        note.requestFocus()
        getSystemService(InputMethodManager::class.java)?.showSoftInput(note, InputMethodManager.SHOW_IMPLICIT)
    }
    box.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    return note
}
