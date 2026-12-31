package ru.rovno.finance

import android.content.res.Configuration
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText

/** Keep selection, paste and digit grouping in the real amount field. */
internal fun MainActivity.entryKeypad(sheet: Sheet, amount: EditText, focus: (Boolean) -> Unit): View? {
    val config = resources.configuration
    if (config.screenHeightDp < 600 || config.screenWidthDp < 320 ||
        config.keyboard != Configuration.KEYBOARD_NOKEYS ||
        getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true) return null

    val panel = column().apply {
        setBackgroundColor(0xff171820.toInt())
        setPadding(11.dp, 10.dp, 11.dp, 20.dp)
        visibility = View.GONE
    }
    fun close() {
        sheet.body.requestFocus()
    }
    fun type(key: String) {
        val text = amount.text
        val start = minOf(amount.selectionStart, amount.selectionEnd).coerceAtLeast(0)
        val end = maxOf(amount.selectionStart, amount.selectionEnd).coerceAtLeast(0)
        if (key == "erase") {
            text.delete(if (start == end) (start - 1).coerceAtLeast(0) else start, end)
        } else {
            if (key == "." || key == ",") {
                if (text.toString().removeRange(start, end).any { it == '.' || it == ',' }) return
            }
            text.replace(start, end, key)
        }
    }
    fun buildKeys() {
        val keys = listOf("1", "2", "3", "erase", "4", "5", "6", "00",
            "7", "8", "9", "hide", ",", "0", ".", "done")
        keys.chunked(4).forEachIndexed { index, group ->
            val line = panel.put(row(), top = if (index == 0) 0 else 6)
            group.forEachIndexed { col, key ->
                val action = col == 3
                val view = when (key) {
                    "erase" -> icon(R.drawable.ic_erase, FinanceStyle.accent, 24, 48, description = "Стереть цифру")
                    "hide" -> icon(R.drawable.ic_down, FinanceStyle.accent, 23, 48, description = "Скрыть клавиатуру")
                    "done" -> icon(R.drawable.ic_done, 0xff191c35.toInt(), 24, 48, description = "Готово")
                    else -> label(key, 22, if (action) FinanceStyle.accent else ink, align = Gravity.CENTER).financeFont(560)
                }
                val color = when {
                    key == "done" -> FinanceStyle.accent
                    action -> 0xff282936.toInt()
                    else -> 0xff31323e.toInt()
                }
                view.background = shape(color, 14)
                view.tap { if (key == "hide" || key == "done") close() else type(key) }
                if (key == "erase") view.setOnLongClickListener { amount.text.clear(); true }
                line.put(view, 0, 49.dp, if (action) .83f else 1f, left = if (col == 0) 0 else 6)
            }
        }
    }
    amount.showSoftInputOnFocus = false
    amount.setOnFocusChangeListener { _, focused ->
        if (focused && panel.childCount == 0) buildKeys()
        focus(focused)
        panel.visibility = if (focused) View.VISIBLE else View.GONE
        sheet.dismissAction = if (focused) ::close else null
        if (focused) {
            getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(amount.windowToken, 0)
            amount.post { if (amount.hasFocus()) amount.requestRectangleOnScreen(android.graphics.Rect(0, 0, amount.width, amount.height)) }
        }
    }
    return panel
}
