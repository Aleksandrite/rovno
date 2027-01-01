package ru.rovno.finance

import android.widget.EditText
import java.math.BigDecimal

internal class FundingEditor(host:MainActivity, sheet:Sheet, amount:EditText, initial:BigDecimal?) {
    private val group=host.entryGroup(sheet.body,top=12)
    private val header = group.put(host.row().apply { minimumHeight = 56.dp })
    private val toggle = with(host) {
        val size = if (compactEntry) 18 else 21
        header.put(icon(R.drawable.ic_finance, FinanceStyle.accent, size), size.dp, size.dp)
        header.put(financeSwitch("За чужой счёт", initial != null).apply {
            textSize = entryTextSize.toFloat()
            setTextColor(0xffd2d3e2.toInt())
            minimumHeight = 56.dp
            pad(0, 6)
        }, 0, wrap, 1f, left = if (compactEntry) 6 else 10)
    }
    private val fields = group.put(ExpandableColumn(host, initial != null).apply { setPadding(0, 0, 0, 14.dp) })
    private var received:EditText?=null
    val enabled get()=toggle.isChecked

    init {
        fun ensureFields() {
            if (received != null) return
            fields.divider().setBackgroundColor(FinanceStyle.border)
            fields.put(host.label("Сумма чека не войдёт в расходы. Товары и цены сохранятся.", 13,
                FinanceStyle.secondary).financeFont(540), top = 10)
            fields.put(host.label("Получено, ₽",14).financeFont(620),top=12)
            val input=host.moneyInput(fields,"По сумме чека",initial?.exact().orEmpty(),finance=true).amount
            received=input
            val preview=fields.put(host.label("",14).financeFont(610),top=8)
            fun update() {
                val spent=parseAmount(amount.value)
                val paid=if(input.value.isBlank()) spent else parseAmount(input.value)
                if (input.error != null && paid != null && spent != null && paid >= spent) input.error = null
                preview.setTextColor(when {
                    spent == null || paid == null -> FinanceStyle.secondary
                    paid < spent -> FinanceStyle.peach
                    paid > spent -> FinanceStyle.mint
                    else -> FinanceStyle.secondary
                })
                preview.text=when {
                    spent==null -> "Укажите стоимость покупки"
                    paid==null -> "Проверьте полученную сумму"
                    paid<spent -> "Не хватает ${(spent-paid).rubles()} до суммы покупки"
                    paid.compareTo(spent)==0 -> "Без остатка"
                    else -> "$CHANGE_TITLE · +${(paid-spent).rubles()}"
                }
            }
            input.watch { update() }
            amount.watch { update() }
            update()
        }
        if (enabled) ensureFields()
        toggle.setOnCheckedChangeListener { _, checked ->
            if (checked) ensureFields() else received?.clearFocus()
            received?.isEnabled = checked
            fields.setExpanded(checked)
        }
    }

    fun read(spent:BigDecimal):BigDecimal? {
        val field=requireNotNull(received)
        if(field.value.isBlank()) return spent
        val value=parseAmount(field.value)
        if(value!=null && value>=spent) return value
        field.invalid("Укажите сумму не меньше стоимости покупки")
        return null
    }
}
