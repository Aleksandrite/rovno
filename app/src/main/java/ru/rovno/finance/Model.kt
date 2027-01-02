package ru.rovno.finance

import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

val russian = Locale("ru", "RU")
val months = listOf("Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
    "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь")
val dateFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy", russian)
val clockFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", russian)
fun LocalDate.label(today: LocalDate = LocalDate.now()): String = when (this) {
    today -> "Сегодня"
    today.minusDays(1) -> "Вчера"
    else -> format(dateFormat)
}

private val decimal = Regex("""(?:[0-9]+(?:[.,][0-9]*)?|[.,][0-9]+)""")

fun parseAmount(input: String): BigDecimal? {
    val value = input.trim().replace(" ", "").replace("\u00a0", "").replace("\u202f", "")
    if (!decimal.matches(value)) return null
    return value.replace(',', '.').toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
}

fun BigDecimal.exact(): String = stripTrailingZeros().toPlainString()

// Group only the integer part. While typing, the separator and every fractional digit matter.
internal fun groupedDigits(raw: String): String {
    val end = raw.indexOfFirst { it == '.' || it == ',' }.let { if (it < 0) raw.length else it }
    if (end <= 3) return raw
    return buildString(raw.length + (end - 1) / 3) {
        for (i in 0 until end) {
            if (i > 0 && (end - i) % 3 == 0) append(' ')
            append(raw[i])
        }
        append(raw, end, raw.length)
    }
}

fun BigDecimal.rubles(): String =
    (if (signum() < 0) "−" else "") + groupedDigits(abs().exact()) + " ₽"

enum class Kind(val title: String, val singular: String) {
    EXPENSE("Расходы", "Расход"), INCOME("Доходы", "Доход"),
    TRANSFER("Переводы", "Перевод на цель"), RETURN("Переводы", "Возврат из цели");

    val isTransfer get() = this == TRANSFER || this == RETURN
    val incoming get() = this == INCOME || this == RETURN
    companion object { val budget = listOf(EXPENSE, INCOME) }
}

data class Category(
    val id: Long, val kind: Kind, val name: String, val icon: String,
    val subcategories: List<String> = emptyList(),
    val shopping: Boolean = false, val archived: Boolean = false,
    val customSubs: Boolean = false, val debt: Boolean = false,
    val letterColors: Map<String, Int> = emptyMap()
)

data class Card(val id: Long, val bank: String, val digits: String, val color: Int = 0) {
    val label: String get() = if (digits.isBlank()) bank else "$bank  •• $digits"
}

data class Product(val name: String, val quantity: BigDecimal, val price: BigDecimal,
                   val receiptCost: BigDecimal? = null, val iconId: String? = null) {
    // A till can print a separate line total after discounts or weighing the item.
    val cost: BigDecimal get() = receiptCost ?: (quantity * price)
    fun description() = "${quantity.exact()} × ${price.rubles()}" +
        if (receiptCost != null) " · по чеку ${cost.rubles()}" else " = ${cost.rubles()}"
}

data class Entry(
    val id: Long, val category: Category, val amount: BigDecimal, val time: LocalDateTime,
    val subcategory: String = "", val comment: String = "", val card: String = "",
    val products: List<Product> = emptyList(), val debtId: Long? = null,
    val geotag: Geotag? = null, val trip: Trip? = null,
    val received: BigDecimal? = null, val purchaseId: Long? = null
)

internal val Entry.subLabel get() = trip?.description(subcategory) ?: subcategory

data class Totals(val income: BigDecimal = BigDecimal.ZERO, val expense: BigDecimal = BigDecimal.ZERO, val transfers: BigDecimal = BigDecimal.ZERO) {
    val balance: BigDecimal get() = income - expense + transfers
    fun add(kind: Kind, amount: BigDecimal): Totals = when (kind) {
        Kind.EXPENSE -> copy(expense = expense + amount)
        Kind.INCOME -> copy(income = income + amount)
        Kind.TRANSFER -> copy(transfers = transfers - amount)
        Kind.RETURN -> copy(transfers = transfers + amount)
    }
}

data class Period(val month: YearMonth = YearMonth.now(), val yearMode: Boolean = false) {
    val title: String get() = if (yearMode) month.year.toString() else
        "${months[month.monthValue - 1]} ${month.year}"
    fun shift(by: Long) = copy(month = if (yearMode) month.plusYears(by) else month.plusMonths(by))
}

data class Report(
    val categories: List<Category>,
    val amounts: Map<Long, BigDecimal>,
    val months: List<Totals>,
    val selected: Totals,
    val closing: Totals,
    val plans: Map<Long, BigDecimal>,
    val monthlyPlans: Map<Long, BigDecimal>
)

data class Preferences(val cards: List<Card>, val defaultId: Long, val requireWord: Boolean,
                       val storeIcons: Boolean = true, val expenseLocations: Boolean = true) {
    val defaultCard: Card? get() = cards.find { it.id == defaultId }
}

data class HistoryPage(val entries: List<Entry>, val days: Map<LocalDate, Totals>) {
    internal var chart: HistoryChart? = null
}

fun Period.withActivity(active: List<YearMonth>): Period {
    if (active.isEmpty() || month in active) return this
    val inYear = active.filter { it.year == month.year }
    val choices = inYear.ifEmpty { active }
    return copy(month = choices.lastOrNull { it <= month } ?: choices.first())
}

val Kind.planLabel get() = if (this == Kind.EXPENSE) "Плановые расходы" else "Плановые доходы"

fun BigDecimal.signedRubles() = (if (signum() > 0) "+" else "") + rubles()
