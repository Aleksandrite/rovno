package ru.rovno.finance

import org.json.JSONArray
import java.io.PushbackReader
import java.io.Reader
import java.io.Writer
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

class CsvException(message: String) : Exception(message)

private val basicColumns = listOf("Дата", "Тип", "Категория", "Сумма", "Комментарий")
private val columns = basicColumns + listOf("Подкатегория", "Карта", "Товары", "Значок", "Покупки")
private const val FUNDED_COLUMN = "Получено на покупку"
private val routeColumns = listOf("Номер маршрута", "Откуда", "Куда")
private val timeFormat = DateTimeFormatter.ofPattern("dd.MM.uuuu HH:mm[:ss]", russian)
    .withResolverStyle(ResolverStyle.STRICT)

// Read records, including quoted commas, escaped quotes, CRLF and multi-line comments.
private class CsvReader(reader: Reader) {
    private val source = PushbackReader(reader.buffered(), 1)
    private var separator = ','
    private var number = 0

    init {
        val first = source.read()
        if (first >= 0 && first != 0xfeff) source.unread(first)
    }

    fun next(): List<String>? {
        number++
        val fields = mutableListOf<String>()
        val text = StringBuilder()
        var inQuotes = false
        var closed = false
        var started = false
        fun endField() {
            fields.add(text.toString())
            text.setLength(0)
            closed = false
            started = false
        }
        fun invalid(): Nothing = throw CsvException("Запись №$number. Проверьте кавычки в CSV.")
        while (true) {
            val code = source.read()
            if (code < 0) {
                if (inQuotes) invalid()
                if (fields.isEmpty() && !started) return null
                endField()
                return fields
            }
            if (text.length > 1_000_000 || fields.size > 1000)
                throw CsvException("Запись №$number слишком велика. Проверьте формат CSV.")
            val c = code.toChar()
            if (inQuotes) {
                if (c == '"') { inQuotes = false; closed = true } else text.append(c)
                continue
            }
            if (number == 1 && fields.isEmpty() && c == ';') separator = ';'
            when {
                c == '"' && closed -> { text.append('"'); inQuotes = true; closed = false }
                c == '"' && !started -> { inQuotes = true; started = true }
                c == separator -> endField()
                c == '\n' || c == '\r' -> {
                    if (c == '\r') {
                        val next = source.read()
                        if (next != 10 && next != -1) source.unread(next)
                    }
                    endField()
                    return fields
                }
                c == '"' || closed -> invalid()
                else -> { text.append(c); started = true }
            }
        }
    }
}

private fun csvCategory(name: String, kind: Kind, icon: String, shopping: Boolean): Category {
    val lower = name.lowercase(russian)
    return Category(0, kind, name, categoryIconId(icon,name,kind), shopping = shopping ||
        (kind == Kind.EXPENSE && lower in setOf("магазин", "покупки", "продукты", "маркетплейсы")))
}

private fun decodeProducts(raw: String): List<Product> {
    if (raw.isBlank()) return emptyList()
    val array = JSONArray(raw)
    return List(array.length()) { i ->
        val item = array.getJSONArray(i)
        val name = item.getString(0)
        require(name.isNotBlank())
        Product(name, requireNotNull(parseAmount(item.getString(1))), requireNotNull(parseAmount(item.getString(2))),
            if (!item.isNull(3)) requireNotNull(parseAmount(item.getString(3))) else null,
            item.optString(4).takeIf { it in financeArt })
    }
}

private fun encodeProducts(items: List<Product>): String {
    if (items.isEmpty()) return ""
    val array = JSONArray()
    items.forEach {
        val line = JSONArray().put(it.name).put(it.quantity.exact()).put(it.price.exact())
        it.receiptCost?.let { value -> line.put(value.exact()) }
        it.iconId?.let { id -> line.put(4, id) }
        array.put(line)
    }
    return array.toString()
}

// Spreadsheet programs can interpret a comment beginning with '=' as a formula.
// Escape such text reversibly in our extended format only.
private fun protect(value: String): String =
    if (value.startsWith("'") || value.trimStart().firstOrNull() in listOf('=', '+', '-', '@')) "'$value" else value

fun readCsv(source: Reader): List<Entry> {
    val reader = CsvReader(source)
    val header = reader.next()?.map { it.trim() } ?: throw CsvException("Файл пуст")
    if (!header.containsAll(basicColumns) || header.distinct().size != header.size)
        throw CsvException("Ожидаются столбцы «Дата», «Тип», «Категория», «Сумма», «Комментарий».")
    val extended = header.containsAll(columns)
    val records = mutableListOf<Entry>()
    var number = 1
    while (true) {
        val row = reader.next() ?: break
        number++
        if (row.size == 1 && row.first().isBlank()) continue
        fun error(reason: String): Nothing = throw CsvException("Запись №$number. $reason")
        if (row.size != header.size) error("Количество полей отличается от заголовка.")
        fun field(name: String): String {
            val text = row.getOrNull(header.indexOf(name)).orEmpty()
            return if (extended) text.removePrefix("'") else text
        }
        val time = try { LocalDateTime.parse(field("Дата").trim(), timeFormat) }
            catch (_: java.time.DateTimeException) { error("Нужна дата в формате ДД.ММ.ГГГГ ЧЧ:ММ.") }
        if (time.year !in 1000..9999) error("Проверьте год.")
        val kind = Kind.entries.find { it.singular.equals(field("Тип").trim(), ignoreCase = true) }
            ?: error("Тип должен быть «Доход» или «Расход».")
        val name = field("Категория").trim()
        if (name.isBlank()) error("Не указана категория.")
        val amount = parseAmount(field("Сумма")) ?: error("Сумма должна быть больше нуля.")
        val items = try { decodeProducts(field("Товары")) }
            catch (_: Exception) { error("Проверьте список товаров.") }
        if (items.isNotEmpty() && items.sumOf { it.cost }.compareTo(amount) != 0)
            error("Стоимость товаров отличается от суммы операции.")
        val category = csvCategory(name, kind, field("Значок"), items.isNotEmpty() || field("Покупки") == "1")
        val trip = if (kind == Kind.EXPENSE && header.containsAll(routeColumns))
            Trip(field("Номер маршрута"),field("Откуда"),field("Куда")).orNull() else null
        val received=field(FUNDED_COLUMN).takeIf { it.isNotBlank() }?.let {
            val value=parseAmount(it) ?: error("Проверьте полученную сумму.")
            if(kind!=Kind.EXPENSE || value<amount) error("Полученная сумма должна покрывать расход.")
            value
        }
        records.add(Entry(0, category, amount, time, field("Подкатегория"), field("Комментарий"), field("Карта"), items,trip=trip,received=received))
    }
    return records
}

private fun Writer.writeRow(fields: List<String>) {
    write(fields.joinToString(",") { value ->
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' })
            "\"" + value.replace("\"", "\"\"") + "\""
        else value
    })
    write("\r\n")
}

fun Ledger.exportCsv(writer: Writer): Int {
    writer.write("\uFEFF")
    val trips = readableDatabase.rawQuery("SELECT 1 FROM expense_trip LIMIT 1",null).use { it.moveToFirst() }
    val funding=readableDatabase.rawQuery("SELECT 1 FROM purchase_funding LIMIT 1",null).use { it.moveToFirst() }
    writer.writeRow(columns + (if(trips) routeColumns else emptyList()) +
        (if(funding) listOf(FUNDED_COLUMN) else emptyList()))
    var last: Entry? = null
    var count = 0
    while (true) {
        val batch = history(before = last, limit = 250)
        if (batch.isEmpty()) break
        for (row in batch) {
            if(row.purchaseId!=null) continue // Rebuilt from the purchase on import.
            val cat = row.category
            val extra = if (trips) row.trip?.fields ?: listOf("","","") else emptyList()
            writer.writeRow((listOf(row.time.format(timeFormat), cat.kind.singular, cat.name, row.amount.exact(),
                row.comment, row.subcategory, row.card, encodeProducts(products(row.id)),
                cat.icon, if (cat.shopping) "1" else "0") + extra +
                (if(funding) listOf(row.received?.exact().orEmpty()) else emptyList())).map(::protect))
            count++
        }
        last = batch.last()
    }
    writer.flush()
    return count
}

private val Category.csvKey get() = kind to name.trim().lowercase(russian)

private fun Entry.matchKey() = listOf(category.kind.name, category.csvKey.second, amount.exact(),
    time.toString(), comment, subcategory, card, encodeProducts(products), received?.exact().orEmpty()) + trip?.fields.orEmpty()

class ImportPreview(val additions: List<Entry>, val skipped: Int, val newCategories: Int) {
    val totals = additions.fold(Totals()) { t, entry ->
        if(entry.received==null) t.add(entry.category.kind,entry.amount)
        else t.add(Kind.INCOME,requireNotNull(entry.changeAmount))
    }
}

fun Ledger.previewImport(rows: List<Entry>): ImportPreview {
    val known = allCategories().filterNot { it.archived }.map { it.csvKey }.toSet()
    val additions = mutableListOf<Entry>()
    // Compare multiplicities. Two identical cash purchases in the file are two records.
    for ((time, group) in rows.groupBy { it.time }) {
        val existing = entriesAt(time).filter { it.purchaseId==null }.groupingBy { it.matchKey() }.eachCount().toMutableMap()
        for (row in group) {
            val key = row.matchKey()
            val remaining = existing[key] ?: 0
            if (remaining > 0) existing[key] = remaining - 1 else additions += row
        }
    }
    val missing = additions.map { it.category.csvKey }.toSet() - known
    return ImportPreview(additions, rows.size - additions.size, missing.size)
}

fun Ledger.importCsv(rows: List<Entry>): ImportPreview = writableDatabase.atomic {
    val preview = previewImport(rows)
    val available = allCategories().filterNot { it.archived }.associateBy { it.csvKey }.toMutableMap()
    for (row in preview.additions) {
        val category = available.getOrPut(row.category.csvKey) {
            row.category.copy(id = saveCategory(row.category))
        }
        saveEntry(row.copy(category = category))
    }
    preview
}
