package ru.rovno.finance

import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import java.math.BigDecimal

internal fun MainActivity.amountShortcuts(category: Category, amount: EditText): View {
    val strip = row().apply { minimumHeight = 44.dp }
    val scroll = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(strip, wrap, wrap)
    }
    fun select(value: BigDecimal) {
        amount.setText(value.exact())
        amount.setSelection(amount.length())
        amount.error = null
    }
    fun render(items: List<BigDecimal>) {
        strip.removeAllViews()
        for (value in items) {
            val chip = label(value.rubles(), 15, blue, true, Gravity.CENTER).apply {
                background = shape(field, 16, stroke)
                minimumWidth = 68.dp
                pad(15, 8)
                tap { select(value) }
                setOnLongClickListener {
                    confirm("Убрать ${value.rubles()}?", "Сумма исчезнет из быстрых вариантов категории «${category.name}».", "Убрать") {
                        query({ removePreset(category.id, value); presets(category.id) }) { render(it) }
                    }
                    true
                }
            }
            strip.put(chip, wrap, 44.dp, left = if (strip.childCount == 0) 0 else 8)
        }
        strip.put(icon(R.drawable.ic_add, blue, 22, 44, description = "Добавить быструю сумму").apply {
            background = shape(tint(blue, 28), 16, tint(blue, 68))
            tap {
                val sheet = Sheet(this@amountShortcuts, "Быстрая сумма")
                sheet.caption(category.name + ", ₽")
                val field = moneyInput(sheet.body, "Сумма", amount.value, top = 7).amount.apply {
                    setSelectAllOnFocus(true)
                }
                sheet.action("Добавить") {
                    val value = parseAmount(field.value)
                    when {
                        value == null -> field.invalid("Введите сумму больше нуля")
                        items.any { it.compareTo(value) == 0 } -> field.invalid("Такая сумма уже есть")
                        else -> sheet.commit({ addPreset(category.id, value); presets(category.id) }) {
                            render(it)
                            select(value)
                            scroll.post { scroll.fullScroll(View.FOCUS_RIGHT) }
                        }
                    }
                }
                sheet.show()
            }
        }, 44.dp, 44.dp, left = if (items.isEmpty()) 0 else 8)
    }
    query({ presets(category.id) }) { render(it) }
    return scroll
}
