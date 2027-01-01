package ru.rovno.finance

import android.database.sqlite.SQLiteDatabase
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

internal fun SQLiteDatabase.createItems() {
    execSQL("""CREATE TABLE IF NOT EXISTS item (
        id INTEGER PRIMARY KEY, title TEXT NOT NULL UNIQUE, unit TEXT NOT NULL)""")
    execSQL("""CREATE TABLE IF NOT EXISTS item_alias (
        title TEXT PRIMARY KEY NOT NULL, item_id INTEGER NOT NULL REFERENCES item(id) ON DELETE CASCADE)""")
}

private val packPattern = Regex("""(?<![\d.,])(\d+(?:[.,]\d+)?)\s*(мл|кг|гр|г|л)(?![а-яa-z])""")
internal data class Pack(val amount: BigDecimal, val unit: String)
private fun MatchResult.pack(): Pack {
    val n = groupValues[1].replace(',', '.').toBigDecimal()
    val u = groupValues[2]
    return Pack(if (u == "л" || u == "кг") n else n.movePointLeft(3),
        if (u.endsWith("л")) "л" else "кг")
}

internal fun String.packageSize(): Pack? = packPattern.findAll(subKey()).toList().singleOrNull()
    ?.pack()?.takeIf { it.amount.signum() > 0 }

// Only a suggestion/search key. Distinct receipt titles stay separate until confirmed.
internal fun String.priceKey() = packPattern.replace(subKey()) {
    val pack = it.pack()
    " " + pack.amount.stripTrailingZeros().toPlainString() + pack.unit
}.replace(Regex("""(?<=\d),(?=\d)"""), ".").replace(Regex("""\s+"""), " ").trim()

internal fun Product.unitCost(): BigDecimal =
    receiptCost?.divide(quantity, MathContext.DECIMAL128) ?: price

internal data class PricePoint(val title: String, val shop: String, val at: LocalDateTime, val price: BigDecimal, val restaurant: Boolean, val movementId: Long, val iconId: String? = null) {
    val pack = title.packageSize()
    val standard = pack?.let { price.divide(it.amount, MathContext.DECIMAL128) }
    fun stale(today: LocalDate) = at.toLocalDate().isBefore(today.minusDays(60))
}

internal data class PriceItem(val title: String, val names: List<String>, val points: List<PricePoint>) {
    val kind = ProductKind.identify(title)
    val iconId = points.lastOrNull()?.iconId
    val keys = names.map { it.priceKey() }.distinct()
    val shops = points.groupBy { it.shop.subKey() }
    val latest = shops.values.map { it.last() }.sortedBy { it.price }
    fun fresh(today: LocalDate) = latest.filter { it.shop.isNotBlank() && !it.stale(today) }
    fun trendShop() = shops.values.filter { it.size > 1 && it.last().shop.isNotBlank() }
        .maxByOrNull { it.last().at }
    fun during(period: Period): PriceItem? {
        val filtered = points.filter {
            if (period.yearMode) it.at.year == period.month.year else YearMonth.from(it.at) == period.month
        }
        return if (filtered.isEmpty()) null else copy(points = filtered)
    }
}

internal fun List<PricePoint>.change(): BigDecimal? {
    if (size < 2 || first().price.signum() == 0) return null
    return (last().price - first().price).movePointRight(2).divide(first().price, 1, RoundingMode.HALF_UP)
}

internal fun Ledger.priceItems(): List<PriceItem> {
    val aliases = mutableMapOf<String, MutableList<String>>()
    readableDatabase.rawQuery("SELECT i.title,a.title FROM item i JOIN item_alias a ON i.id=a.item_id", null).use {
        while (it.moveToNext()) aliases.getOrPut(it.getString(0)) { mutableListOf() }.add(it.getString(1))
    }
    val groups = linkedMapOf<String, MutableList<PricePoint>>()
    readableDatabase.rawQuery("""SELECT COALESCE(i.title,p.title),p.title,m.sub,m.occurred,p.quantity,p.price,p.receipt_cost,c.title,m.id,p.product_icon
        FROM product p JOIN movement m ON p.movement_id=m.id JOIN category c ON c.id=m.category_id
        LEFT JOIN item_alias a ON a.title=p.title LEFT JOIN item i ON i.id=a.item_id
        WHERE c.kind='EXPENSE' ORDER BY m.occurred,m.id,p.id""", null).use {
        while (it.moveToNext()) {
            val product = Product(it.getString(1), it.getString(4).toBigDecimal(), it.getString(5).toBigDecimal(),
                it.getString(6)?.toBigDecimal())
            if (product.name.isReceiptPlaceholder()) continue
            groups.getOrPut(it.getString(0)) { mutableListOf() }.add(PricePoint(product.name,
                it.getString(2).trim(), LocalDateTime.parse(it.getString(3)), product.unitCost(), it.getString(7).isDiningName(), it.getLong(8), it.getString(9)))
        }
    }
    return groups.map { (name, points) -> PriceItem(name, aliases[name] ?: listOf(name), points) }
        .sortedByDescending { it.points.last().at }
}

// Rebuild only the affected groups. Original product rows and receipt titles never change.
internal fun Ledger.regroup(items: List<PriceItem>, names: List<String>) = writableDatabase.atomic {
    for (item in items) delete("item", "title=?", arrayOf(item.title))
    if (names.size > 1) {
        val title = names.first()
        val id = insertOrThrow("item", null, values("title" to title, "unit" to (title.packageSize()?.unit ?: "шт")))
        for (name in names) insertOrThrow("item_alias", null, values("title" to name, "item_id" to id))
    }
}

// Restrict editor hints to the requested title and confirmed aliases, excluding the edited purchase.
internal fun Ledger.previousPrice(name: String, exclude: Long, at: LocalDateTime): BigDecimal? =
    if (name.isReceiptPlaceholder()) null else readableDatabase.rawQuery("""SELECT p.title,p.quantity,p.price,p.receipt_cost
        FROM product p JOIN movement m ON p.movement_id=m.id JOIN category c ON c.id=m.category_id
        WHERE c.kind='EXPENSE' AND m.id<>? AND m.occurred<=? AND p.title IN (
            SELECT ? UNION SELECT title FROM item_alias
            WHERE item_id=(SELECT item_id FROM item_alias WHERE title=?))
        ORDER BY m.occurred DESC,m.id DESC,p.id DESC LIMIT 1""",
        arrayOf(exclude.toString(), at.withNano(0).toString(), name, name)).use {
        if (!it.moveToFirst()) null else Product(it.getString(0), it.getString(1).toBigDecimal(),
            it.getString(2).toBigDecimal(), it.getString(3)?.toBigDecimal()).unitCost()
    }
