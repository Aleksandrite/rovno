package ru.rovno.finance

import android.database.Cursor
import java.time.LocalDate

internal data class HistoryFilter(
    val category: Category? = null,
    val kind: Kind? = null,
    val query: String = "",
    val period: Period? = null,
    val subcategory: String? = null,
    val window: HistoryWindow? = null,
    val slice: Category? = null,
    val bars: Boolean = false,
    val bucket: Int = -1,
    val card: String? = null
) {
    fun read(ledger: Ledger, before: Entry? = null, limit: Int = 60): HistoryPage {
        val page = ledger.readPage(slice?.id ?: category?.id, kind, before, limit, query, period, subcategory,
            window?.range(bucket), card)
        if (before == null && window != null) page.chart = chart(ledger, window)
        return page
    }
}

private val word = Regex("""[\p{L}\p{N}]+""")
private val spaces = Regex("""[\s\p{Z}]+""")
private fun String.searchKey() = lowercase(russian).replace('ё', 'е')
internal fun String.subKey() = spaces.replace(trim(), " ").searchKey()

// SQLite's default NOCASE only folds ASCII. Test Russian prefixes on the ledger worker.
// A single initial must start a word, so the С in "Макс С" cannot match the end of Макс.
internal class HistoryMatch(query: String, subcategory: String?) {
    private val sub = subcategory?.subKey()
    private val text = query.trim().searchKey()
    private val terms = word.findAll(text).map { it.value }.distinct().toList()

    fun accepts(row: Cursor): Boolean {
        if (sub != null && row.getString(3).subKey() != sub) return false
        if (text.isEmpty()) return true
        val route = row.trip()?.fields?.joinToString(" ").orEmpty()
        val tag=if(row.isNull(row.getColumnIndexOrThrow("received"))) "" else "За чужой счёт "
        val combined = (tag + row.getString(8) + " " + row.getString(3) + " " + row.getString(4) + " " + route).searchKey()
        if (terms.isEmpty()) return text in combined
        val words = word.findAll(combined).map { it.value }.toList()
        return terms.all { term -> words.any { it.startsWith(term) } }
    }
}

// ISO timestamps sort lexically. A prefix followed by Z includes the whole period,
// even December 9999, without converting every row through SQLite date functions.
internal fun Period.bounds(): Array<String> {
    val prefix = if (yearMode) month.year.toString() else month.toString()
    return arrayOf(prefix, prefix + "Z")
}

internal data class HistoryKey(val time: String, val id: Long)

internal fun Ledger.historyCursor(categoryId: Long?, kind: Kind?, period: Period?,
                                  before: HistoryKey?, limit: Int, movementId: Long? = null, repeatThrough: LocalDate? = null,
                                  range: HistoryRange? = null, card: String? = null): Cursor {
    val clauses = mutableListOf<String>()
    val args = mutableListOf<String>()
    if (repeatThrough != null) {
        clauses += "c.kind IN ('EXPENSE','INCOME') AND c.archived=0 AND c.debt=0 AND f.purchase_id IS NULL AND i.purchase_id IS NULL AND d.movement_id IS NULL AND m.occurred<?"
        args += repeatThrough.plusDays(1).toString()
    }
    if (movementId != null) {
        clauses += "m.id=?"
        args += movementId.toString()
    }
    if (categoryId != null) {
        clauses += "m.category_id=?"
        args += categoryId.toString()
    }
    if (kind==Kind.TRANSFER) {
        clauses += "c.kind IN ('TRANSFER','RETURN')"
    } else if (kind != null) {
        clauses += "c.kind=?"
        args += kind.name
    }
    if (card != null) {
        clauses += "m.card_label=?"
        args += card
    }
    if (range != null) {
        clauses += "m.occurred>=? AND m.occurred<?"
        args += range.bounds()
    }
    if (period != null) {
        clauses += "m.occurred>=? AND m.occurred<?"
        args += period.bounds()
    }
    if (before != null) {
        clauses += "m.occurred<=? AND (m.occurred<? OR m.id<?)"
        args += listOf(before.time, before.time, before.id.toString())
    }
    val where = if (clauses.isEmpty()) "" else "WHERE " + clauses.joinToString(" AND ")
    return readableDatabase.rawQuery("""SELECT m.id, m.amount, m.occurred, m.sub, m.note, m.card_label, c.*,
        COALESCE(d.parent_id,d.movement_id) AS debt_id, g.*, t.*, f.received, i.purchase_id AS source_purchase
        FROM movement m JOIN category c ON c.id=m.category_id LEFT JOIN debt_event d ON d.movement_id=m.id
        LEFT JOIN purchase_funding f ON f.purchase_id=m.id
        LEFT JOIN purchase_funding i ON i.income_id=m.id
        LEFT JOIN expense_trip t ON t.movement_id=m.id
        LEFT JOIN expense_location g ON g.movement_id=m.id $where
        ORDER BY m.occurred DESC, m.id DESC LIMIT $limit""", args.toTypedArray())
}

// Match before paginating. Finish counting the last visible day even when it spans pages.
// The day of the previous cursor already has its complete totals in the adapter.
internal fun Ledger.readPage(categoryId: Long?, kind: Kind?, before: Entry?, limit: Int,
                             query: String, period: Period?, subcategory: String?,
                             range: HistoryRange? = null, card: String? = null): HistoryPage {
    require(limit > 0)
    val match = HistoryMatch(query, subcategory)
    val entries = mutableListOf<Entry>()
    val days = mutableMapOf<LocalDate, Totals>()
    val previousDay = before?.time?.toLocalDate()
    var key = before?.let { HistoryKey(it.time.toString(), it.id) }
    val batch = if (query.isBlank() && subcategory == null) limit + 1 else maxOf(limit + 1, 200)
    do {
        var count = 0
        historyCursor(categoryId, kind, period, key, batch, range = range, card = card).use { row ->
            while (row.moveToNext()) {
                count++
                val time = row.getString(2)
                if (entries.size == limit && !time.startsWith(entries.last().time.toLocalDate().toString()))
                    return HistoryPage(entries, days)
                if (count == batch) key = HistoryKey(time, row.getLong(0))
                if (!match.accepts(row)) continue
                val day = LocalDate.parse(time.take(10))
                if (entries.size < limit) entries += row.entry()
                if (day != previousDay) {
                    val type = Kind.valueOf(row.getString(7))
                    val current=days[day] ?: Totals()
                    days[day] = if(row.isNull(row.getColumnIndexOrThrow("received")))
                        current.add(type,row.getString(1).toBigDecimal()) else current
                } else if (entries.size == limit) return HistoryPage(entries, days)
            }
        }
    } while (count == batch)
    return HistoryPage(entries, days)
}
