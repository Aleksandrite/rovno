package ru.rovno.finance

import java.math.BigDecimal

internal const val UNKNOWN_PRODUCT = "Неизвестный товар"
internal const val UNREAD_PRODUCTS = "Нераспознанные товары"
internal fun String.isReceiptPlaceholder() = this == UNKNOWN_PRODUCT || this == UNREAD_PRODUCTS

// A quantity (pieces, kilograms) is not a count of receipt rows.
private val positionCount = Regex(
    """^(?:(?:всего|кол-во|количество|число)\s+)?(?:позиций|позиции|наименований|товарных позиций)(?: в чеке)?\s*[:=]?\s*([1-9]\d{0,2})$""",
    RegexOption.IGNORE_CASE)
private val numberedTitle = Regex("""^(\d{1,3})[.)]\s+(.+)$""")
private val bareTitle = Regex("""[а-яёa-z][а-яёa-z -]{1,79}""", RegexOption.IGNORE_CASE)

internal class ReceiptCheck(val receipt: Receipt, text: String, oneConfirmed: Boolean = false) {
    private val lines = text.lines().map(String::trim)
    private val counts = lines.mapNotNull { positionCount.matchEntire(it)?.groupValues?.get(1)?.toInt() }
    private val numbered = lines.mapNotNull { numberedTitle.matchEntire(it)?.groupValues }
    private val sequential = numbered.size >= 2 && numbered.withIndex().all { (i, row) -> row[1].toInt() == i+1 }
    val expected = counts.singleOrNull() ?: numbered.size.takeIf { sequential && counts.isEmpty() }
    val difference = receipt.total?.minus(receipt.subtotal)
    val canComplete = difference != null && difference.signum() > 0 && !receipt.refund &&
        receipt.printedConflict == null && receipt.details.kind != ReceiptKind.TRANSIT &&
        (receipt.items.isNotEmpty() || expected != null || receipt.fiscal)
    private val missingName = numbered.map { it[2] }.filter { name ->
        bareTitle.matches(name) && receipt.items.none { it.name.equals(name, true) }
    }.singleOrNull()
    private val oneMissing = expected == receipt.items.size + 1 && (counts.size == 1 || missingName != null)
    val inferred = if (canComplete && (oneMissing || oneConfirmed))
        Product(missingName ?: UNKNOWN_PRODUCT, BigDecimal.ONE, requireNotNull(difference)) else null

    fun complete(): Receipt {
        require(canComplete)
        val rest = inferred ?: Product(UNREAD_PRODUCTS, BigDecimal.ONE, requireNotNull(difference))
        return receipt.copy(items = receipt.items + rest)
    }
}
