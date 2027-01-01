package ru.rovno.finance

import android.view.View
import android.widget.EditText
import java.math.BigDecimal

internal class FundingEditor(host:MainActivity, sheet:Sheet, amount:EditText, initial:BigDecimal?) {
    private val group=host.entryGroup(sheet.body,top=12)
    private val toggle=group.put(host.financeSwitch("За чужой счёт",initial!=null))
    private val hint=group.put(host.label("",13,FinanceStyle.secondary).financeFont(540),top=4)
    private val fields=group.put(host.column())
    private var received:EditText?=null
    val enabled get()=toggle.isChecked

    init {
        fun render() {
            hint.text=if(enabled) "Не учитывать в статистике и прогнозах. Товары и цены сохранятся."
                else "Свои деньги · расход входит в бюджет"
            fields.visibility=if(enabled) View.VISIBLE else View.GONE
            if(!enabled) received?.clearFocus()
            if(!enabled || received!=null) return
            fields.put(host.label("Получено, ₽",14).financeFont(620),top=12)
            val input=host.moneyInput(fields,"Если пусто — ровно по чеку",initial?.exact().orEmpty(),finance=true).amount
            received=input
            val preview=fields.put(host.label("",14).financeFont(610),top=8)
            fun update() {
                val spent=parseAmount(amount.value)
                val paid=if(input.value.isBlank()) spent else parseAmount(input.value)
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
        toggle.setOnCheckedChangeListener { _,_-> render() }
        render()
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
