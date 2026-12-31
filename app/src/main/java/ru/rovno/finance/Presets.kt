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
    val chips = mutableListOf<Pair<BigDecimal, android.widget.TextView>>()
    val color = category.kind.entryTint
    fun highlight() {
        val selected = parseAmount(amount.value)
        for ((value, chip) in chips) {
            val active = selected?.compareTo(value) == 0
            if (chip.background != null && chip.isSelected == active) continue
            chip.isSelected = active
            chip.setTextColor(if (active) color else 0xffebecf6.toInt())
            chip.background = if (active) shape(tint(color, 24), 14, tint(color, 92))
                else shape(0xff3a3b48.toInt(), 14, 0x0affffff)
        }
    }
    amount.watch { highlight() }
    fun render(items: List<BigDecimal>) {
        strip.removeAllViews()
        chips.clear()
        for (value in items) {
            val chip = label(value.rubles(), 14, align = Gravity.CENTER).financeFont(630).apply {
                minimumWidth = ((resources.configuration.screenWidthDp - 136) / 3).coerceIn(68, 96).dp
                pad(10, 4)
                tap { select(value) }
                setOnLongClickListener {
                    confirm("Убрать ${value.rubles()}?", "Сумма исчезнет из быстрых вариантов категории «${category.name}».", "Убрать") {
                        query({ removePreset(category.id, value); presets(category.id) }) { render(it) }
                    }
                    true
                }
            }
            chips += value to chip
            strip.put(chip, wrap, 44.dp, left = if (strip.childCount == 0) 0 else 7)
        }
        highlight()
        val add = if (items.isEmpty()) {
            label("Добавить быструю сумму", 14, FinanceStyle.accent, align = Gravity.CENTER)
                .financeFont(630).apply { pad(14, 0) }
        } else icon(R.drawable.ic_add, FinanceStyle.accent, 21, 44, description = "Добавить быструю сумму")
        strip.put(add.apply {
            background = shape(0x15c0c6ff, 14, 0x22c0c6ff)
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
        }, if (items.isEmpty()) wrap else 44.dp, 44.dp, left = if (items.isEmpty()) 0 else 7)
    }
    query({ presets(category.id) }) { render(it) }
    return scroll
}
