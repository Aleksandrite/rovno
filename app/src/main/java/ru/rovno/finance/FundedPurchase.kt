package ru.rovno.finance

import android.database.sqlite.SQLiteDatabase
import java.math.BigDecimal

internal const val CHANGE_TITLE = "Остаток от покупки"

// A row means the whole purchase was paid for by someone else. The actual
// receipt stays in movement so product prices and quantities are never lost.
internal fun SQLiteDatabase.createFunding() {
    execSQL("""CREATE TABLE IF NOT EXISTS purchase_funding(
        purchase_id INTEGER PRIMARY KEY REFERENCES movement(id) ON DELETE CASCADE,
        received TEXT NOT NULL,
        income_id INTEGER UNIQUE REFERENCES movement(id) ON DELETE RESTRICT,
        CHECK(purchase_id<>income_id))""")
    execSQL("""CREATE VIEW IF NOT EXISTS accounted_movement AS SELECT m.* FROM movement m
        WHERE NOT EXISTS(SELECT 1 FROM purchase_funding f WHERE f.purchase_id=m.id)""")
}

internal val Entry.changeAmount: BigDecimal? get() = received?.subtract(amount)

internal fun SQLiteDatabase.changeCategory():Long {
    rawQuery("SELECT id FROM category WHERE kind='INCOME' AND title=? AND archived=0 AND debt=0 LIMIT 1",
        arrayOf(CHANGE_TITLE)).use { if(it.moveToFirst()) return it.getLong(0) }
    return insertOrThrow("category",null,values("kind" to Kind.INCOME.name,"title" to CHANGE_TITLE,
        "icon" to "fin:percent","subs" to "","shopping" to false))
}

internal fun SQLiteDatabase.verifyFunding() {
    rawQuery("""SELECT f.received,p.amount,c.kind,c.debt,i.amount,k.kind,i.occurred,p.occurred
        FROM purchase_funding f JOIN movement p ON p.id=f.purchase_id JOIN category c ON c.id=p.category_id
        LEFT JOIN movement i ON i.id=f.income_id LEFT JOIN category k ON k.id=i.category_id""",null).use {
        while(it.moveToNext()) {
            require(it.getString(2)=="EXPENSE" && it.getInt(3)==0)
            val change=it.getString(0).toBigDecimal()-it.getString(1).toBigDecimal()
            if(change.signum()==0) require(it.isNull(4))
            else require(change.signum()>0 && it.getString(5)=="INCOME" &&
                change.compareTo(it.getString(4).toBigDecimal())==0 && it.getString(6)==it.getString(7))
        }
    }
}
