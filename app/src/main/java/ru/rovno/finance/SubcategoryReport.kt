package ru.rovno.finance

import java.math.BigDecimal

internal data class SubcategoryTotal(val title: String, val categoryId: Long,
                                    val amount: BigDecimal, val count: Int) {
    val label get() = title.ifBlank { "Без подкатегории" }
}

internal class SubcategoryReport {
    private val groups = mutableMapOf<Pair<Kind, Long?>, MutableMap<String, SubcategoryTotal>>()

    fun add(kind: Kind, categoryId: Long, name: String, amount: BigDecimal) {
        val key = name.subKey()
        fun accumulate(parent: Long?) {
            val rows = groups.getOrPut(kind to parent) { linkedMapOf() }
            val old = rows[key]
            rows[key] = if (old == null) SubcategoryTotal(name.trim(), categoryId, amount, 1)
                else old.copy(amount = old.amount + amount, count = old.count + 1)
        }
        accumulate(categoryId)
        accumulate(null)
    }

    fun ranked(kind: Kind, categoryId: Long? = null): List<SubcategoryTotal> =
        groups[kind to categoryId]?.values.orEmpty()
            .sortedWith(compareByDescending<SubcategoryTotal> { it.amount }.thenBy { it.label.subKey() })
}

// Historical labels belong to the purchase, even after a subcategory has been removed.
internal fun Ledger.subcategoryReport(period: Period): SubcategoryReport {
    val report = SubcategoryReport()
    readableDatabase.rawQuery("""SELECT c.kind, m.category_id, m.sub, m.amount
        FROM accounted_movement m JOIN category c ON c.id=m.category_id
        WHERE m.occurred>=? AND m.occurred<? ORDER BY m.occurred DESC,m.id DESC""",
        period.bounds()).use { rows ->
        while (rows.moveToNext()) report.add(Kind.valueOf(rows.getString(0)), rows.getLong(1),
            rows.getString(2), rows.getString(3).toBigDecimal())
    }
    return report
}
