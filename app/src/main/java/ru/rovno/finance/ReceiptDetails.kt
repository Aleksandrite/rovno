package ru.rovno.finance

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

internal enum class ReceiptKind(val title: String) {
    STORE("Магазинный чек"), TRANSIT("Проездной билет"), UNKNOWN("Тип чека не определён")
}

internal data class ReceiptDetails(
    val kind: ReceiptKind = ReceiptKind.UNKNOWN,
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    val store: String? = null,
    val trip: Trip? = null
)

// The QR timestamp is local to the till. Never convert it through the phone's time zone.
internal object ReceiptReader {
    private val stamp = Regex("""(?:^|[?&])t=(\d{8})T(\d{4}(?:\d{2})?)(?=&|$)""", RegexOption.IGNORE_CASE)
    private val date = Regex("""(?<!\d)(\d\d)[./-](\d\d)[./-](\d{4}|\d\d)(?!\d)""")
    private val time = Regex("""(?<![\d:])([01]?\d|2[0-3]):([0-5]\d)(?::([0-5]\d))?(?![\d:])""")
    private val route = Regex("""^(?:маршрут(?:а)?|номер маршрута|автобус|троллейбус|трамвай)\s*[:№#-]*\s*([0-9]{1,6}(?:-?[а-яёa-z0-9]{1,4})?)(?=\s|$)""", RegexOption.IGNORE_CASE)
    private val fare = Regex("""^(?:оплата(?: картой| проезда)?|стоимость(?: проезда| билета)?|тариф|проезд|сумма)\s*[:=]?\s*(\d{1,7}(?:[.,]\d{2})?)\s*(?:₽|р\.?|руб\.?)?$""", RegexOption.IGNORE_CASE)
    private val ticket = Regex("""^(?:проездной билет|оплата проезда|билет на проезд|транспортный билет|билет №|стоимость проезда|маршрут\s*:)""", RegexOption.IGNORE_CASE)
    private val direction = Regex("""^(?:направление|маршрут|путь следования)\s*:?\s*""", RegexOption.IGNORE_CASE)
    private val separator = Regex("""\s*(?:→|->|—|–)\s*|\s+-\s+""")
    private val city = Regex("""[а-яёa-z][а-яёa-z .'-]{0,48}""", RegexOption.IGNORE_CASE)
    private val prefix = Regex("""^г\.\s*""", RegexOption.IGNORE_CASE)

    private fun trip(lines: List<String>): Trip? {
        val number = lines.firstNotNullOfOrNull { route.find(it)?.groupValues?.get(1) }.orEmpty()
        if (number.isEmpty() && lines.none { ticket.containsMatchIn(it) || it.startsWith("Направление:", true) }) return null
        fun place(raw: String) = prefix.replace(raw.trim(), "").takeIf { city.matches(it) }
        val pair = lines.firstNotNullOfOrNull { line ->
            val parts = separator.split(direction.replace(line, "").removePrefix(number).trim())
            if (parts.size == 2) place(parts[0])?.let { a -> place(parts[1])?.let { b -> a to b } } else null
        }
        fun field(label: String) = lines.firstOrNull { it.startsWith(label, true) }?.let { place(it.substringAfter(':')) }
        val from = pair?.first ?: field("Откуда:") ?: lines.firstOrNull()?.takeIf { prefix.containsMatchIn(it) }?.let(::place)
        return Trip(number, from.orEmpty(), pair?.second ?: field("Куда:").orEmpty())
    }

    private val chains = listOf("Магнит Косметик", "Пятёрочка", "Магнит", "Лента", "Перекрёсток",
        "Бристоль", "Чижик", "ВкусВилл", "Ашан", "Дикси", "Самокат", "Яндекс Лавка", "Красное & Белое")
    private val heading = Regex("""^(?:магазин|супермаркет|ооо|000|5(?= *пятерочка))\s*[:№-]?\s*""")
    private val brandPatterns = chains.associateWith {
        Regex("""(?<![а-яёa-z])""" + Regex.escape(it.lowercase(russian).replace('ё','е')) + """(?![а-яёa-z])""")
    }
    private val printedPrice = Regex("""\d[.,]\d\d""")
    private fun store(lines: List<String>): String? {
        val candidates = mutableSetOf<String>()
        val custom = mutableSetOf<String>()
        for ((i, raw) in lines.withIndex()) {
            val line = raw.lowercase(russian).replace('ё','е').replace('a','а').replace('o','о')
                .replace('e','е').replace('k','к').replace('m','м').replace('t','т').replace('p','р').replace('c','с')
                .replace("ммагнит","магнит").replace("м магнит","магнит")
            val explicit = "место расчетов" in line || line.startsWith("магазин ") || line.startsWith("отдел:")
            if (!explicit && (i >= 5 || printedPrice.containsMatchIn(line))) continue
            val name = heading.replace(line, "").trim(' ', '«', '»', '"', ':')
            val brand = brandPatterns.entries.firstOrNull { (_, pattern) ->
                if (explicit) pattern.containsMatchIn(line)
                else pattern.find(name)?.let { it.range.first == 0 &&
                    name.drop(it.value.length).let { rest -> rest.isBlank() || rest.startsWith(" -") || rest.startsWith(" №") }
                } == true
            }?.key
            if (brand != null) candidates.add(brand)
            else if (line.startsWith("магазин ") && name.length in 2..40 && name.any(Char::isLetter) &&
                !name.contains(',') && name !in setOf("продукты","магазин","супермаркет"))
                custom.add(raw.substringAfter(' ').trim(' ', '«','»','"'))
        }
        if ("Магнит Косметик" in candidates) candidates.remove("Магнит")
        return candidates.ifEmpty { custom }.singleOrNull()
    }

    fun enrich(receipt: Receipt, text: String, code: String?): Receipt {
        if (receipt.refund || receipt.printedConflict != null) return receipt
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val qr = code?.takeIf { qrTotal(it) != null }?.let { stamp.find(it)?.groupValues }
        val qrDate = qr?.let { runCatching { LocalDate.parse(it[1], DateTimeFormatter.BASIC_ISO_DATE) }.getOrNull() }
        val qrTime = qr?.get(2)?.let { runCatching {
            LocalTime.of(it.take(2).toInt(), it.substring(2,4).toInt(), it.drop(4).toIntOrNull() ?: 0)
        }.getOrNull() }
        // OCR sometimes joins seconds to minutes on short thermal tickets.
        val trip = trip(lines)
        val printedLines = if (trip == null) lines else lines.map {
            it.replace(Regex("""(\d{2}:\d{2})[^\s:]\d{2}(?=\s|$)"""), "$1")
        }
        val dated = printedLines.filter { date.containsMatchIn(it) && time.containsMatchIn(it) }
        val timestamps = dated.ifEmpty { lines.filter { it.startsWith("Время",true) || time.matches(it) } }
        val clock = timestamps.flatMap { time.findAll(it).toList() }.map {
            val (h,m,s) = it.destructured
            LocalTime.of(h.toInt(),m.toInt(),s.toIntOrNull() ?: 0)
        }.distinct().singleOrNull()
        val day = dated.mapNotNull { line ->
            val (d,m,y) = date.find(line)!!.destructured
            runCatching { LocalDate.of(if (y.length == 2) 2000+y.toInt() else y.toInt(),m.toInt(),d.toInt()) }.getOrNull()
        }.distinct().singleOrNull()
        val store = if (trip == null) store(lines) else null
        val kind = when {
            trip != null -> ReceiptKind.TRANSIT
            store != null || receipt.items.isNotEmpty() -> ReceiptKind.STORE
            else -> ReceiptKind.UNKNOWN
        }
        val details = ReceiptDetails(kind, (qrDate ?: day)?.takeIf { it.year in 1000..9999 }, qrTime ?: clock, store, trip)
        if (trip == null) return receipt.copy(details = details)
        val paid = lines.mapNotNull { fare.matchEntire(it)?.groupValues?.get(1)?.let(::parseAmount) }.distinctBy { it.stripTrailingZeros() }.singleOrNull()
        val conflict = paid?.takeIf { receipt.fiscal && receipt.total != null && it.compareTo(receipt.total) != 0 }
        return receipt.copy(items = emptyList(), total = receipt.total ?: paid, printedConflict = conflict,
            rounding = null, details = details)
    }
}
