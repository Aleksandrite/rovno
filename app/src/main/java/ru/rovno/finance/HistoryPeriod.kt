package ru.rovno.finance

import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

internal enum class HistoryUnit(val label: String, val comparison: String) {
    WEEK("Неделя", "к прошлой неделе"), MONTH("Месяц", "к прошлому месяцу"), YEAR("Год", "к прошлому году")
}

internal data class HistoryRange(val from: LocalDate, val until: LocalDate) {
    fun bounds() = listOf(from.toString(), if (until.year > 9999) "9999Z" else until.toString())
}

internal data class HistoryWindow(val anchor: LocalDate, val unit: HistoryUnit) {
    val start = when (unit) {
        HistoryUnit.WEEK -> anchor.minusDays(anchor.dayOfWeek.value - 1L)
        HistoryUnit.MONTH -> anchor.withDayOfMonth(1)
        HistoryUnit.YEAR -> anchor.withDayOfYear(1)
    }
    fun boundary(step: Long) = when (unit) {
        HistoryUnit.WEEK -> start.plusWeeks(step)
        HistoryUnit.MONTH -> start.plusMonths(step)
        HistoryUnit.YEAR -> start.plusYears(step)
    }
    val end = boundary(1)
    val title: String get() {
        if (unit != HistoryUnit.WEEK) return Period(YearMonth.from(start), unit == HistoryUnit.YEAR).title
        val last = end.minusDays(1)
        val fmt = DateTimeFormatter.ofPattern("d MMM", russian)
        val left = if (start.month == last.month) start.dayOfMonth.toString() else start.format(fmt)
        return "$left–${last.format(fmt)} ${last.year}"
    }
    val count = when (unit) {
        HistoryUnit.WEEK -> 7
        HistoryUnit.MONTH -> (start.lengthOfMonth()+6)/7
        HistoryUnit.YEAR -> 12
    }
    fun bucket(day: LocalDate) = when (unit) {
        HistoryUnit.WEEK -> day.dayOfWeek.value-1
        HistoryUnit.MONTH -> (day.dayOfMonth-1)/7
        HistoryUnit.YEAR -> day.monthValue-1
    }
    fun range(index: Int): HistoryRange {
        if (index !in 0 until count) return HistoryRange(start, end)
        val i = index.toLong()
        return when (unit) {
            HistoryUnit.WEEK -> HistoryRange(start.plusDays(i), start.plusDays(i+1))
            HistoryUnit.MONTH -> HistoryRange(start.plusWeeks(i), minOf(end,start.plusWeeks(i+1)))
            HistoryUnit.YEAR -> HistoryRange(start.plusMonths(i),start.plusMonths(i+1))
        }
    }
    fun tick(index: Int) = when (unit) {
        HistoryUnit.WEEK -> listOf("Пн","Вт","Ср","Чт","Пт","Сб","Вс")[index]
        HistoryUnit.MONTH -> "${index*7+1}–${minOf(start.lengthOfMonth(),index*7+7)}"
        HistoryUnit.YEAR -> months[index].take(3)
    }
    fun shifted(step: Int): HistoryWindow? {
        val today = LocalDate.now()
        val target = boundary(step.toLong())
        if (target.year !in 1000..9999 || (step > 0 && target > today)) return null
        return copy(anchor = minOf(boundary(step+1L).minusDays(1),today.takeIf { it >= target } ?: target))
    }
}

internal data class HistorySlice(val category: Category, val amount: BigDecimal, val percent: Int)
internal data class HistoryChart(val slices: List<HistorySlice>, val bars: List<BigDecimal>,
                                 val previous: BigDecimal) {
    val total = bars.fold(BigDecimal.ZERO, BigDecimal::add)
}

// Aggregate the entire interval, independently of the visible page and selected slice.
internal fun HistoryFilter.chart(ledger: Ledger, window: HistoryWindow): HistoryChart {
    val totals = linkedMapOf<Long, BigDecimal>()
    val categories = mutableMapOf<Long, Category>()
    val bars = MutableList(window.count) { BigDecimal.ZERO }
    var previous = BigDecimal.ZERO
    val match = HistoryMatch(query, subcategory)
    val range = HistoryRange(window.boundary(-1),window.end)
    ledger.historyCursor(null, kind, null, null, -1, range = range, card = card).use { row ->
        val received = row.getColumnIndexOrThrow("received")
        while (row.moveToNext()) {
            if (!row.isNull(received) || !match.accepts(row)) continue
            val date = LocalDate.parse(row.getString(2).take(10))
            val amount = row.getString(1).toBigDecimal()
            val id = row.getLong(6)
            val chosen = slice == null || slice.id == id
            if (date < window.start) {
                if (chosen) previous += amount
                continue
            }
            categories.getOrPut(id) { with(ledger) { row.category(6) } }
            totals[id] = (totals[id] ?: BigDecimal.ZERO) + amount
            if (chosen) bars[window.bucket(date)] += amount
        }
    }
    val sum = totals.values.fold(BigDecimal.ZERO, BigDecimal::add)
    if (sum.signum() == 0) return HistoryChart(emptyList(),bars,previous)
    val ordered = totals.entries.sortedByDescending { it.value }
    val parts = ordered.map { (it.value * 100.toBigDecimal()).divideAndRemainder(sum) }
    val leftover = 100 - parts.sumOf { it[0].toInt() }
    val extra = parts.indices.sortedByDescending { parts[it][1] }.take(leftover).toSet()
    return HistoryChart(ordered.mapIndexed { i, (id,value) ->
        HistorySlice(categories.getValue(id), value, parts[i][0].toInt() + if (i in extra) 1 else 0)
    }, bars, previous)
}

internal fun MainActivity.defaultHistoryWindow() = HistoryWindow(
    if (period.month == YearMonth.now()) LocalDate.now() else period.month.atEndOfMonth(),
    if (period.yearMode) HistoryUnit.YEAR else HistoryUnit.MONTH)
