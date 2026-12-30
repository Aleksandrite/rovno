package ru.rovno.finance

import java.time.LocalDate
import java.time.format.DateTimeFormatter

// Only aggregate for display. Repayments, edits and reserves reference actual ledger IDs.
internal class DebtGroup(val records:List<Debt>) {
    val lead=records.first()
    val ids=records.map { it.first.id }
    val person=records.map { it.person.trim() }.firstOrNull { name ->
        name.firstOrNull()?.isUpperCase()==true && name.any { it.isLowerCase() }
    } ?: lead.person.trim().let { name ->
        if(name.matches(Regex("[А-Яа-яЁё]+"))) name.lowercase(russian).replaceFirstChar { it.titlecase(russian) }
        else name
    }
    val principal=records.sumOf { it.first.amount }
    val remaining=records.sumOf { it.remaining }
    val paid=records.sumOf { it.paid }
    val dues=records.groupBy { it.due }.mapValues { (_,items) -> items.sumOf { it.remaining } }
    val multipleDates get()=dues.size>1
}

private data class DebtKey(val name:String,val borrowed:Boolean,val closed:Boolean,val due:LocalDate?)
internal fun List<Debt>.groupDebts(monthly:Boolean=false):List<DebtGroup> =
    sortedBy { it.due ?: LocalDate.MAX }.groupBy {
        val key=it.person.trim().replace(Regex("\\s+")," ").lowercase(russian).replace('ё','е')
        DebtKey(key,it.borrowed,it.closed,if(monthly) it.due?.withDayOfMonth(1) else it.due)
    }.values.map(::DebtGroup)

// Decline simple first names only. Keep arbitrary contact labels and organisations intact.
private fun String.recipient():String {
    if(!matches(Regex("[А-ЯЁ][а-яё]+"))) return "«$this»"
    return when {
        endsWith("ия") -> dropLast(1)+"и"
        endsWith("а") || endsWith("я") -> dropLast(1)+"е"
        endsWith("й") || this in setOf("Игорь","Лазарь","Эмиль") -> dropLast(1)+"ю"
        endsWith("ь") -> dropLast(1)+"и"
        last() in "бвгджзклмнпрстфхцчшщ" -> this+"у"
        else -> this
    }
}

internal fun DebtGroup.scheduleText(mode:SpendingMode,hidden:Boolean,today:LocalDate):String {
    fun money(value:java.math.BigDecimal)=if(hidden) HIDDEN_AMOUNT else value.chatRubles()
    val dates=dues.keys.filterNotNull().sorted()
    val format=DateTimeFormatter.ofPattern(if(dates.last().year==today.year) "d MMMM" else "d MMMM yyyy",russian)
    fun date(due:LocalDate)=due.format(format)+if(due<today) " (просрочено)" else ""
    val first=date(dates.first())
    val amount=money(dues.getValue(dates.first()))
    val terms=dates.drop(1).map { due ->
        val payment=money(dues.getValue(due))
        when(mode) {
            SpendingMode.SAVE -> Chat.debtTermSave(date(due),payment)
            SpendingMode.BALANCED -> Chat.debtTermBalance(date(due),payment)
            SpendingMode.FREE -> Chat.debtTermFree(date(due),payment)
        }
    }
    val name=person.recipient()
    val total=money(remaining)
    return when(mode) {
        SpendingMode.SAVE -> Chat.debtDatesSave(first,name,amount,terms.joinToString("\n"),total)
        SpendingMode.BALANCED -> Chat.debtDatesBalance(first,name,amount,terms.joinToString(", "),total)
        SpendingMode.FREE -> Chat.debtDatesFree(name,first,amount,terms.joinToString("\n"))
    }
}
