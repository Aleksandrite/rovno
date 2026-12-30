package ru.rovno.finance

import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText

/** Reposition the caret by the number of characters typed, ignoring the display spaces. */
internal class AmountWatcher(private val input: EditText) : TextWatcher {
    private var formatting = false
    private var deleteAt = -1

    override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {
        if (formatting) return
        deleteAt = -1
        // Backspace and forward delete must step across a separator in a single keystroke.
        if (count == 1 && after == 0 && s[start] == ' ' && input.selectionStart == input.selectionEnd) {
            deleteAt = when (input.selectionStart) {
                start + 1 -> start - 1
                start -> start
                else -> -1
            }
        }
    }

    override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) = Unit

    override fun afterTextChanged(s: Editable) {
        if (formatting) return
        val text = s.toString()
        val skip = deleteAt.takeIf { text.getOrNull(it)?.isDigit() == true } ?: -1
        val raw = if (skip < 0) text else text.removeRange(skip, skip + 1)
        val grouped = groupedDigits(raw.replace(" ", ""))
        if (text == grouped) return
        fun caret(old: Int): Int {
            if (old < 0) return grouped.length
            var left = 0
            for (i in 0 until old.coerceAtMost(text.length)) if (i != skip && text[i] != ' ') left++
            var pos = 0
            while (left > 0 && pos < grouped.length) if (grouped[pos++] != ' ') left--
            if (text.getOrNull(old - 1) == ' ' && grouped.getOrNull(pos) == ' ') pos++
            return pos
        }
        val start = caret(input.selectionStart)
        val end = caret(input.selectionEnd)
        formatting = true
        try {
            s.replace(0, s.length, grouped)
            // Editable filters may shorten a replacement. Only the resulting text has valid offsets.
            input.setSelection(start.coerceAtMost(s.length), end.coerceAtMost(s.length))
        } finally {
            formatting = false
        }
    }
}
