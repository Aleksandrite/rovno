package ru.rovno.finance

import java.math.BigDecimal
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

// Remember the figures that produced a completed conversation. A reopened chat must not
// recompute yesterday's messages from today's ledger. Editing resumes with live values.
internal fun Forecast.roundSnapshot():JSONObject {
    val pending=JSONArray()
    for(debt in borrowed.filterNot { it.closed }) {
        pending.put(JSONObject().put("id",debt.first.id).put("name",debt.person)
            .put("due",debt.due?.toString()).put("amount",debt.remaining.exact()))
    }
    return JSONObject().put("today",today.toString()).put("spent",spent.exact())
        .put("historyReady",historyReady).put("simpleBudget",simpleBudget)
        .put("balanceKnown",balanceKnown).put("balance",balance.exact()).put("scheduled",scheduled.exact()).put("ahead",bookedAhead.exact())
        .put("history",JSONArray(history.map { it.exact() })).put("week",JSONArray(week.map { it.exact() }))
        .put("previous",previousWeek.exact()).put("debts",pending)
        .put("start",planStart?.toString()).put("rate",planRate?.exact())
        .put("daily",JSONObject().also { obj ->
            expensesByDay.filterKeys { it>=(planStart ?: today) }.forEach { (day,sum) ->
                obj.put(day.toString(),sum.exact())
            }
        })
}

internal fun Forecast.replaySnapshot(json:JSONObject):Forecast {
    val day=LocalDate.parse(json.getString("today"))
    fun list(key:String):List<BigDecimal> {
        val array=json.getJSONArray(key)
        return List(array.length()) { array.getString(it).toBigDecimal() }
    }
    val pending=json.getJSONArray("debts")
    val category=Category(0,Kind.INCOME,"Долг","fin:debt",debt=true)
    val loans=List(pending.length()) {
        val row=pending.getJSONObject(it)
        val entry=Entry(row.getLong("id"),category,row.getString("amount").toBigDecimal(),day.atStartOfDay())
        Debt(entry,row.getString("name"),row.optString("due").takeIf(String::isNotEmpty)?.let(LocalDate::parse),emptyList())
    }
    val daily=json.getJSONObject("daily")
    return copy(today=day,spent=json.getString("spent").toBigDecimal(),balance=json.getString("balance").toBigDecimal(),
        balanceKnown=json.optBoolean("balanceKnown",true),
        historyReady=json.optBoolean("historyReady",historyReady),simpleBudget=json.optBoolean("simpleBudget",false),
        scheduled=json.getString("scheduled").toBigDecimal(),bookedAhead=json.getString("ahead").toBigDecimal(),
        history=list("history"),week=list("week"),previousWeek=json.getString("previous").toBigDecimal(),
        planStart=json.optString("start").takeIf(String::isNotEmpty)?.let(LocalDate::parse),
        planRate=json.optString("rate").toBigDecimalOrNull(),debts=loans,
        expensesByDay=daily.keys().asSequence().associate { LocalDate.parse(it) to daily.getString(it).toBigDecimal() })
}

internal data class LowReview(val amount:BigDecimal,val mode:SpendingMode,val next:Boolean) {
    fun question(source:Forecast,hidden:Boolean):String {
        val target=if(next) source.period.after(1) else source.period
        val period=if(target.yearMode) "год" else "месяц"
        val whenDue=if(next) "следующий $period" else period
        val days=if(target.yearMode) target.month.lengthOfYear() else target.month.lengthOfMonth()
        val rate=amount.divide(days.toBigDecimal(),2,java.math.RoundingMode.HALF_UP)
        val comparison=if(source.enough && rate*source.history.size.toBigDecimal()<source.history.sumOf { it })
            ", что ниже ваших обычных расходов" else ""
        val value=if(hidden) HIDDEN_AMOUNT else amount.chatRubles()
        if(!next && !source.hasCash) return when(mode) {
            SpendingMode.SAVE -> "Лимит на $period — $value. Сумма очень низкая. Подтвердите её перед сохранением."
            SpendingMode.BALANCED -> "$value на $period — очень низкий лимит. Оставим его или изменим сумму?"
            SpendingMode.FREE -> "Лимит на $period — $value. Сумма небольшая. Оставим так?"
        }
        val daily=if(hidden) HIDDEN_AMOUNT else rate.chatRubles()
        val note=if(source.enough) "" else when(mode) {
            SpendingMode.SAVE -> Chat.lowNoDataSave()
            SpendingMode.BALANCED -> Chat.lowNoDataBalance()
            SpendingMode.FREE -> Chat.lowNoDataFree()
        }
        val text=when(mode) {
            SpendingMode.SAVE -> Chat.lowSave(value,whenDue,daily,comparison)
            SpendingMode.BALANCED -> Chat.lowBalance(value,whenDue,daily)
            SpendingMode.FREE -> Chat.lowFree(value,whenDue,daily)
        }
        val basis=if(hidden) "" else {
            val rounding=if((rate*days.toBigDecimal()).compareTo(amount)!=0)
                " Среднее округлено до копеек." else ""
            val remaining=if(next) "" else " Быстрый расчёт делит доступный остаток на оставшиеся дни."
            "Для сравнения взят весь $period (${days.daysText()}).$rounding$remaining"
        }
        return listOf(text,basis,note).filter { it.isNotBlank() }.joinToString("\n")
    }
}

internal fun Forecast.cashMessage(mode:SpendingMode,hidden:Boolean):String {
    paymentWarning?.let { return if(hidden) "Проверьте обязательные платежи." else it.title+". "+it.details() }
    if(needsOpeningBalance) return "Расходы уже записаны, а поступлений нет. Укажите остаток на сегодня, чтобы рассчитать доступную сумму."
    if(!balanceKnown) return when(mode) {
        SpendingMode.SAVE -> "Поступления пока не учтены. Расчёт будет плановым."
        SpendingMode.BALANCED -> "Доход не записан. Пока ориентируемся на лимит."
        SpendingMode.FREE -> "Пока ориентируемся на план. После записи дохода я пересчитаю."
    }
    if(almostNoCash) return "Свободных денег почти нет. Проверьте, все ли доходы записаны."
    if(hidden) return "Свободных денег нет. Проверьте, все ли доходы учтены."
    if(balance.signum()==0) return when(mode) {
        SpendingMode.SAVE -> "Свободных средств нет. Рекомендую проверить, все ли поступления учтены."
        SpendingMode.BALANCED -> "Баланс сейчас нулевой. Давайте проверим, все ли доходы записаны."
        SpendingMode.FREE -> "Сейчас свободных денег нет. Если деньги уже пришли, запишите доход."
    }
    val deficit=balance.abs().chatRubles()
    return when(mode) {
        SpendingMode.SAVE -> "На текущую дату баланс отрицательный: −$deficit. Рекомендую ограничиться необходимыми расходами и проверить, все ли поступления учтены."
        SpendingMode.BALANCED -> "Сейчас расходы превышают доступные деньги на $deficit. Давайте проверим доходы и решим, какие траты можно перенести, а какие обязательны."
        SpendingMode.FREE -> "Не хватает $deficit.\nЕсли деньги уже пришли, запишите доход."
    }
}

internal fun SpendingMode.limitRemoved(period:String,hasCash:Boolean):String = when(this) {
    SpendingMode.SAVE -> "Принято. Лимит на $period снят. "+if(hasCash)
        "Дневной ориентир будет рассчитываться по доступному балансу." else "Свободных средств пока нет. Рекомендую проверить поступления."
    SpendingMode.BALANCED -> "Хорошо, лимит на $period убрал. "+if(hasCash)
        "Буду считать по балансу, а если захотите вернуть, подберём сумму вместе." else "Свободных денег пока нет. Давайте проверим доходы."
    SpendingMode.FREE -> if(hasCash)
        "Хорошо, лимит на $period убрал 👌🏻\nБуду считать по балансу, а если захотите вернуть, подберём сумму вместе"
        else "Лимит снят. Свободных денег пока нет."
}
