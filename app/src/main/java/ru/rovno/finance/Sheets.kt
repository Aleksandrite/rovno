package ru.rovno.finance

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.InputFilter
import android.text.InputType
import android.text.method.DigitsKeyListener
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*

class Sheet(private val host: MainActivity, title: String) {
    private val dialog = Dialog(host, android.R.style.Theme_Material_Dialog_NoActionBar)
    val heading = host.label(title, 21, ink, true)
    val body = host.column().apply {
        setPadding(20.dp, 10.dp, 20.dp, 24.dp)
        isFocusableInTouchMode = true
    }
    private var busy = false
    private var dismissed: (() -> Unit)? = null
    private var hidden = false
    init {
        val chrome = host.column().apply {
            background = shape(surface, 24).apply {
                cornerRadii = floatArrayOf(24.dp.toFloat(),24.dp.toFloat(),24.dp.toFloat(),24.dp.toFloat(),0f,0f,0f,0f)
            }
        }
        chrome.put(View(host).apply { background = shape(0x557c8baa, 4) },
            38.dp, 4.dp, top = 10, align = Gravity.CENTER_HORIZONTAL)
        val head = chrome.put(host.row().apply { pad(18, 8) })
        head.put(heading, 0, wrap, 1f)
        head.put(host.roundButton(R.drawable.ic_close, "Закрыть", { close() }, muted), 40.dp, 40.dp, left = 8)
        chrome.put(ScrollView(host).apply {
            isVerticalScrollBarEnabled = false
            addView(body, fill, wrap)
        })
        dialog.setOnDismissListener {
            host.access.sheets.remove(this)
            dismissed?.invoke()
        }
        dialog.setContentView(chrome)
        dialog.setCanceledOnTouchOutside(true)
        dialog.window!!.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setDimAmount(0.60f)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }

    fun show() {
        host.access.sheets.add(this)
        hidden = host.access.blocking
        if (!hidden) reveal()
    }

    internal fun secure() { dialog.window!!.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }

    internal fun conceal() {
        hidden = true
        dialog.hide()
    }

    internal fun reveal() {
        hidden = false
        if (host.access.store.enabled) dialog.window!!.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
        dialog.window!!.setLayout(fill, wrap)
        body.requestFocus()
    }

    internal fun dispose() {
        host.access.sheets.remove(this)
        hidden = false
        dialog.dismiss()
    }
    fun close() { if (!busy) dispose() }
    internal fun onDismiss(action: () -> Unit) { dismissed = action }
    val showing get() = hidden || dialog.isShowing

    fun text(message: String) = body.put(host.label(message, 15, muted).apply {
        setLineSpacing(3.dp.toFloat(), 1f)
    }, top = 4)

    fun caption(value: String) = body.put(host.label(value, 14, muted, true), top = 16)

    fun action(title: String, danger: Boolean = false, onClick: () -> Unit) =
        body.put(host.button(title, true, danger, onClick), top = 20)

    fun option(title: String, icon: Int, danger: Boolean = false, onClick: () -> Unit) {
        val option = body.put(host.row().apply {
            pad(12, 14)
            tap { close(); onClick() }
        })
        option.put(host.icon(icon, if (danger) coral else blue, 22), 22.dp, 22.dp)
        option.put(host.label(title, 16, if (danger) coral else ink, true), 0, wrap, 1f, left = 14)
    }

    fun <T> commit(work: Ledger.() -> T, done: (T) -> Unit = { host.refresh(true) }) {
        if (busy) return
        busy = true
        dialog.setCancelable(false)
        host.query(work, failed = {
            busy = false
            dialog.setCancelable(true)
        }) {
            dispose()
            done(it)
        }
    }
}

fun MainActivity.confirm(title: String, description: String, yes: String, action: () -> Unit) {
    val alert = Sheet(this, title)
    alert.text(description)
    alert.action(yes, true) { alert.close(); action() }
    alert.body.put(button("Отмена") { alert.close() }, top = 10)
    alert.show()
}

fun MainActivity.choose(title: String, options: List<String>, current: Int,
                        leading: ((Int) -> View?)? = null,
                        onChoice: (Int) -> Unit) {
    val sheet = Sheet(this, title)
    options.forEachIndexed { index, text ->
        val active = current == index
        val row = sheet.body.put(row().apply {
            if (active) background = shape(tint(blue, 28), 14)
            pad(12, 14)
            tap { sheet.close(); onChoice(index) }
        })
        val mark = leading?.invoke(index)
        if (mark != null) row.put(mark, 28.dp, 28.dp)
        row.put(label(text, 16, if (active) blue else ink, true), 0, wrap, 1f, left = if (mark == null) 0 else 12)
        if (active) row.put(icon(R.drawable.ic_done, blue, 22), 22.dp, 22.dp)
    }
    sheet.show()
}

fun MainActivity.input(hintText: String, initial: String = "", decimal: Boolean = false,
                       lines: Int = 1, limit: Int? = null) = EditText(this).apply {
    background = shape(field, 14, stroke)
    hint = hintText
    textSize = 16f
    setHintTextColor(muted)
    setTextColor(ink)
    minimumHeight = 50.dp
    pad(14, 12)
    isSingleLine = lines == 1
    if (decimal) {
        keyListener = DigitsKeyListener.getInstance("0123456789., ")
        setRawInputType(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        addTextChangedListener(AmountWatcher(this))
    } else {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
            if (lines > 1) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
    }
    maxLines = lines
    if (limit != null) filters = arrayOf(InputFilter.LengthFilter(limit))
    setText(initial)
    setSelection(length())
}

val EditText.value get() = text.toString().trim()

fun EditText.invalid(message: String) {
    requestFocus()
    error = message
}

fun MainActivity.picker(title: String, res: Int, onClick: () -> Unit) =
    picker(title, icon(res, blue, 20), 20, onClick)

fun MainActivity.picker(title: String, mark: ImageView, size: Int, onClick: () -> Unit): Pair<LinearLayout, TextView> {
    val item = row().apply {
        background = shape(field, 14, stroke)
        minimumHeight = 50.dp
        pad(12, 12)
        tap(onClick)
    }
    item.put(mark, size.dp, size.dp)
    val text = item.put(label(title, 15), 0, wrap, 1f, left = 10)
    item.put(icon(R.drawable.ic_down, muted, 16), 16.dp, 16.dp, left = 4)
    return item to text
}

internal fun MainActivity.showPicker(dialog: Dialog) {
    if (access.blocking) return
    access.picker = dialog
    dialog.setOnDismissListener { if (access.picker === dialog) access.picker = null }
    if (access.store.enabled) dialog.window!!.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    dialog.show()
}
