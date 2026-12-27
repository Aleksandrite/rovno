package ru.rovno.finance

import android.database.sqlite.SQLiteDatabase

// Only tiles selected by the user get positions. New items follow in their usual order.
internal fun SQLiteDatabase.createTileOrder() = execSQL("""CREATE TABLE IF NOT EXISTS tile_order(
    category_id INTEGER UNIQUE REFERENCES category(id) ON DELETE CASCADE,
    schedule_id INTEGER UNIQUE REFERENCES schedule(id) ON DELETE CASCADE,
    slot INTEGER NOT NULL CHECK(slot >= 0),
    CHECK((category_id IS NULL) != (schedule_id IS NULL)))""")

internal enum class TileSection(val kind:Kind?) {
    EXPENSE(Kind.EXPENSE), INCOME(Kind.INCOME), PAYMENTS(null)
}

internal data class TileName(val id:Long,val label:String)

internal fun Ledger.orderedCategories() = readableDatabase.rawQuery(
    """SELECT c.* FROM category c LEFT JOIN tile_order t ON c.id=t.category_id
       ORDER BY t.slot IS NULL,t.slot,c.id""",null).use { cursor ->
    buildList { while(cursor.moveToNext()) add(cursor.category()) }
}

internal fun Ledger.orderedPayments(rules:List<Schedule> = schedules()):List<Schedule> {
    val slots=readableDatabase.rawQuery("SELECT schedule_id,slot FROM tile_order WHERE schedule_id IS NOT NULL",null).use {
        buildMap { while(it.moveToNext()) put(it.getLong(0),it.getInt(1)) }
    }
    return rules.sortedBy { slots[it.id] ?: Int.MAX_VALUE }
}

internal fun Ledger.tileNames(section:TileSection):List<TileName> =
    if(section==TileSection.PAYMENTS) orderedPayments().filterNot { it.category.archived }.map { TileName(it.id,it.fullTitle) }
    else orderedCategories().filter { it.kind==section.kind && !it.archived }.map { TileName(it.id,it.name) }

internal fun Ledger.saveTileOrder(section:TileSection,ids:List<Long>) = writableDatabase.atomic {
    val current=tileNames(section).map { it.id }
    if(current.size!=ids.size || current.toSet()!=ids.toSet()) throw UserError("Список изменился. Повторите перемещение.")
    val column=if(section==TileSection.PAYMENTS) "schedule_id" else "category_id"
    ids.forEachIndexed { index,id ->
        replaceOrThrow("tile_order",null,values(column to id,"slot" to index.toLong()))
    }
}

internal fun <T> List<T>.moving(from:Int,to:Int):List<T> = toMutableList().apply {
    add(to,removeAt(from))
}
