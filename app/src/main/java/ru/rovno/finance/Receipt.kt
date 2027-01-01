package ru.rovno.finance

import java.math.BigDecimal

internal data class Receipt(
    val items: List<Product>,
    val total: BigDecimal?,
    val fiscal: Boolean = false,
    val printedConflict: BigDecimal? = null,
    val refund: Boolean = false,
    val rounding: BigDecimal? = null,
    val details: ReceiptDetails = ReceiptDetails()
) {
    val subtotal = items.sumOf { it.cost }
    val mismatch = total != null && items.isNotEmpty() && total.compareTo(subtotal) != 0
}

private const val number = """[0-9]{1,12}(?:[.,][0-9]{1,12})?"""
private const val money = """(?:[0-9]{1,3}(?: [0-9]{3})+|[0-9]{1,12})(?:[.,][0-9]{1,12})?"""
private const val unit = """(?:шт\.?|кг\.?|л|уп\.?|ед\.?|kg|pcs)"""
private val arithmetic = Regex(
    """^(.*?)(?:^|[\s:])($number)\s*($unit)?\s*[xх×*✕]\s*($number)\s*($unit)?(?:\s*(?:=|:|-|\s)\s*($money))?$""",
    RegexOption.IGNORE_CASE
)
private val columns = Regex("""^(.*?)(?:^|\s)($number)\s*($unit)?\s+($number)\s*($unit)?\s*(?:=|\s)\s*($money)$""",
    RegexOption.IGNORE_CASE)
private val single = Regex("""^(.+?)(?:\s*=\s*|\s+)($money)$""")
private val standalone = Regex("""^=?\s*($money)$""")
private val newLineTotal = Regex("""^=\s*($money)$""")
private val indexPrefix = Regex("""^\s*(?:№\s*)?[0-9]{1,3}[.)]\s+""")
private val summary = Regex("""^(?:и\s*т\s*[о0]\s*г[о0]?|к\s*оплате|всего(?: к оплате)?|сумма чека|итого к оплате|итоговая сумма|total)(?=[\s:=0-9]|$)""", RegexOption.IGNORE_CASE)
private val endAmount = Regex("""($money)$""")
private val meta = Regex("""^(?:ндс|без ндс|сумма ндс|ставка|касс(?:ир|овый|а)|фн|фп|фд|офд|ккт|ооо|ао |пао |инн|рн |адрес|смена|оператор|телефон|налог|продажа|оплата|приход|возврат|позици|кол-во|наименование|цена |скидк|сумма скид|сумма по|бонус|округлен|предмет расч|способ расч|магазин |чек |www\.|https?://|дата |тел\.|реквизиты|[0-9]{2}[./-][0-9]{2}[./-][0-9]{2})""", RegexOption.IGNORE_CASE)
private val tender = Regex("""^(?:бе\s*зна[лионп]{2}чными|электронными|банковской картой|оплачено(?: картой)?|безналичная оплата)""", RegexOption.IGNORE_CASE)
private val payment = Regex("""^(?:наличными|сдача|спасибо за)""", RegexOption.IGNORE_CASE)
private val taxLine = Regex("""^(?:сумма\s+)?н[дао]с\b""", RegexOption.IGNORE_CASE)
private val decimalSpaces = Regex("""(?<=\d) *([.,]) *(?=\d)""")
private val numbered = Regex("""[#№](?=\d)""")
// Tills often place a narrow price × quantity line BELOW the title. In this context
// a missing/garbled multiplier and a unit abbreviation are common OCR artifacts.
private val pieceLine = Regex(
    """^(\d{1,8}[.,]\d\d)\s*(?:[xх×*✕%]+\s*)?(\d{1,5}|[\]}lі|])\s*ш[тг1]?\.?\s*[=:\-]?\s*($money)$""",
    RegexOption.IGNORE_CASE)
private val currency = Regex("""(?<=\d)\s*(?:₽|р\.?|руб\.?|рублей|rub|[а-дa-d])$""", RegexOption.IGNORE_CASE)
private val spaces = Regex("""[\s\u00a0\u202f]+""")
private val dottedPrice = Regex("""[.,]\d{2}$""")
private val tax = Regex("""\s+(?:ндс\s*)?\d{1,2}%$""", RegexOption.IGNORE_CASE)
private val fiscalSum = Regex("""(?:^|[?&])s=([0-9]{1,12}(?:[.,][0-9]{1,12})?)(?:&|$)""", RegexOption.IGNORE_CASE)
private val fiscalFields = Regex("""(?:^|[?&])(fn|fp|i)=[0-9]+(?=&|$)""", RegexOption.IGNORE_CASE)

internal fun qrTotal(payload: String): BigDecimal? {
    val data = payload.trim()
    if (fiscalFields.findAll(data).map { it.groupValues[1].lowercase() }.toSet().size != 3) return null
    return fiscalSum.find(data)?.groupValues?.get(1)?.let(::parseAmount)
}

internal fun refundQr(payload: String?) = payload != null &&
    Regex("""(?:^|[?&])n=[234](?:&|$)""", RegexOption.IGNORE_CASE).containsMatchIn(payload)

internal fun receiptProduct(name: String, qty: BigDecimal, price: BigDecimal, line: BigDecimal?): Product =
    Product(name, qty, price, line?.takeIf { it.compareTo(qty * price) != 0 })

private fun MatchResult.product(previous: String?, followingTotal: String?): Product? {
    val (prefix, left, leftUnit, right, rightUnit, printed) = destructured
    val name = prefix.trim().ifEmpty { previous ?: return null }
    if (name.none { it.isLetter() }) return null
    val a = parseAmount(left) ?: return null
    val b = parseAmount(right) ?: return null
    // Russian tills print both "2 шт × 54.90" and "54.90 × 2.000".
    val priceFirst = rightUnit.isNotEmpty() || (leftUnit.isEmpty() && dottedPrice.containsMatchIn(left)
        && !dottedPrice.containsMatchIn(right))
    val lineCost = parseAmount(printed) ?: followingTotal?.let(::parseAmount)
    return receiptProduct(name, if (priceFirst) b else a, if (priceFirst) a else b, lineCost)
}

private fun String.receiptLine(): String {
    val trimmed = trim(' ', '|', '—', '_')
    return decimalSpaces.replace(currency.replace(tax.replace(trimmed, ""), ""), "$1").trim()
}

private fun String.titleText() = numbered.replace(this, "№").trim(' ', '|', '_')

private fun MatchResult.pieces(title: String): Product? {
    val (price, units, printed) = destructured
    val qty = if (units.first().isDigit()) parseAmount(units) ?: return null else BigDecimal.ONE
    val line = parseAmount(printed) ?: return null
    return receiptProduct(title, qty, parseAmount(price) ?: return null, line)
}

internal fun parseReceipt(text: String, qr: BigDecimal? = null): Receipt {
    val items = mutableListOf<Product>()
    var previous: String? = null
    var total: BigDecimal? = null
    var paid: BigDecimal? = null
    var footer = false
    val lines = text.take(60000).lineSequence().map { spaces.replace(it, " ").trim() }
        .filter { it.isNotBlank() }.take(1000).toList()
    for ((i, raw) in lines.withIndex()) {
        val compact = decimalSpaces.replace(raw.take(300).trim(' ', '|'), "$1")
        val line = indexPrefix.replace(compact, "").trim()
        val clean = line.receiptLine()
        if (PrintedReceipt.loyalty(clean)) {
            previous = null
            continue
        }
        if (tender.containsMatchIn(clean)) {
            paid = endAmount.find(clean)?.value?.let(::parseAmount)
            break
        }
        if (summary.containsMatchIn(clean)) {
            // Only a bare number on the next line can complete a wrapped total.
            // Never scan forward into VAT, a cashier number, or fiscal identifiers.
            total = endAmount.find(clean)?.value?.let(::parseAmount)
                ?: lines.getOrNull(i+1)?.receiptLine()?.let { standalone.matchEntire(it) }
                    ?.groupValues?.get(1)?.let(::parseAmount)
            footer = true
            continue
        }
        if (payment.containsMatchIn(clean)) break
        if (footer || taxLine.containsMatchIn(clean) || meta.containsMatchIn(clean) || line.none { it.isLetterOrDigit() }) {
            previous = null
            continue
        }
        val next = lines.getOrNull(i + 1).orEmpty().take(300).receiptLine()
        val piece = pieceLine.matchEntire(clean)
        if (piece != null) {
            previous?.let { piece.pieces(it) }?.let { items += it }
            previous = null
            continue
        }
        val calculation = arithmetic.matchEntire(clean) ?: columns.matchEntire(clean)
        if (calculation != null) {
            val printedBelow = newLineTotal.matchEntire(next)?.groupValues?.get(1)
            calculation.product(previous, printedBelow)?.let { items += it }
            previous = null
            continue
        }
        val onlyPrice = standalone.matchEntire(clean)
        if (onlyPrice != null) {
            val value = parseAmount(onlyPrice.groupValues[1])
            val title = previous
            if (value != null && title != null && (dottedPrice.containsMatchIn(clean) || '=' in clean))
                items += Product(title, BigDecimal.ONE, value)
            previous = null
            continue
        }
        val match = single.matchEntire(clean)
        val nextIsQuantity = next.firstOrNull()?.isDigit() == true &&
            (pieceLine.matches(next) || (arithmetic.matchEntire(next) ?: columns.matchEntire(next))?.groupValues?.get(1) == "")
        if (match != null && (dottedPrice.containsMatchIn(clean) || '=' in clean || "₽" in line) &&
            !nextIsQuantity) {
            val name = match.groupValues[1].trim()
            val value = parseAmount(match.groupValues[2])
            val letters = name.filter(Char::isLetter)
            val strayPrice = name.any(Char::isDigit) && letters.lowercase() in setOf("ш", "шт", "шг", "кг")
            if (value != null && letters.isNotEmpty() && !strayPrice)
                items += Product(name, BigDecimal.ONE, value)
            previous = null
        } else if (line.any { it.isLetter() }) {
            previous = line.titleText()
        }
    }
    val paidMatchesItems = paid != null && items.isNotEmpty() && paid.compareTo(items.sumOf { it.cost }) == 0
    val selected = if (paidMatchesItems) paid else total ?: paid
    return Receipt(items, qr ?: selected, qr != null)
}
