package ru.rovno.finance

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.YearMonth

internal fun values(vararg fields: Pair<String, Any>) = ContentValues().apply {
    for ((key, value) in fields) when (value) {
        is Long -> put(key, value)
        is Boolean -> put(key, value)
        is String -> put(key, value)
        else -> error("Unsupported column $key")
    }
}

internal inline fun <T> SQLiteDatabase.atomic(body: SQLiteDatabase.() -> T): T {
    beginTransactionNonExclusive()
    try {
        val result = body()
        setTransactionSuccessful()
        return result
    } finally {
        endTransaction()
    }
}

private inline fun <T> Cursor.readRows(read: Cursor.() -> T): List<T> = use {
    buildList { while (moveToNext()) add(read()) }
}

private const val CUSTOM_LIST = 2

class Ledger(context: Context, name: String = "rovno.db") : SQLiteOpenHelper(context, name, null, 19) {
    init { setWriteAheadLoggingEnabled(true) }

    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true) }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE category (
            id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, title TEXT NOT NULL,
            icon TEXT NOT NULL, subs TEXT NOT NULL, shopping INTEGER NOT NULL,
            archived INTEGER NOT NULL DEFAULT 0, custom_subs INTEGER NOT NULL DEFAULT 0,
            debt INTEGER NOT NULL DEFAULT 0, letter_colors TEXT NOT NULL DEFAULT '{}')""")
        db.execSQL("""CREATE TABLE card (
            id INTEGER PRIMARY KEY AUTOINCREMENT, bank TEXT NOT NULL, digits TEXT NOT NULL,
            card_color INTEGER NOT NULL DEFAULT 0, UNIQUE(bank, digits))""")
        db.execSQL("CREATE TABLE preferences (default_id INTEGER NOT NULL, require_word INTEGER NOT NULL)")
        db.execSQL("INSERT INTO preferences VALUES (0, 1)")
        // Card and subcategory labels are snapshots, independent of changes to the pickers.
        db.execSQL("""CREATE TABLE movement (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            category_id INTEGER NOT NULL REFERENCES category(id) ON DELETE CASCADE,
            amount TEXT NOT NULL, occurred TEXT NOT NULL, sub TEXT NOT NULL,
            note TEXT NOT NULL, card_label TEXT NOT NULL)""")
        db.execSQL("CREATE INDEX history ON movement(occurred DESC, id DESC)")
        db.execSQL("CREATE INDEX by_category ON movement(category_id, occurred DESC, id DESC)")
        db.execSQL("""CREATE TABLE product (
            id INTEGER PRIMARY KEY, movement_id INTEGER NOT NULL REFERENCES movement(id) ON DELETE CASCADE,
            title TEXT NOT NULL, quantity TEXT NOT NULL, price TEXT NOT NULL, product_icon TEXT)""")
        db.execSQL("CREATE INDEX by_movement ON product(movement_id)")
        // SQLite SUM would coerce decimals to floating point. Maintain exact subtotals on writes.
        db.execSQL("""CREATE TABLE subtotal (
            category_id INTEGER NOT NULL REFERENCES category(id) ON DELETE CASCADE,
            period TEXT NOT NULL, amount TEXT NOT NULL, PRIMARY KEY(category_id, period))""")

        createPlanTable(db)

        fun seed(title: String, icon: String, subs: String, income: Boolean = false, shopping: Boolean = false) {
            val kind = if (income) Kind.INCOME else Kind.EXPENSE
            db.insertOrThrow("category", null, Category(0, kind, title, icon, subs.split('|'), shopping).fields())
        }
        seed("Покупки", "fin:bag", "Магазин|Маркетплейс|Для дома", shopping = true)
        seed("Продукты", "fin:cart", "Супермаркет|Рынок", shopping = true)
        seed("Кафе", "fin:burger", "Кофе|Ресторан|Доставка")
        seed("Транспорт", "fin:taxi", "Такси|Проезд|Топливо")
        seed("Дом", "fin:house", "Аренда|ЖКХ|Ремонт")
        seed("Здоровье", "fin:pill", "Аптека|Врач")
        seed("Досуг", "fin:film", "Кино|Спорт|Подписки")
        seed("Прочее", "fin:box", "Услуги")
        seed("Зарплата", "fin:work", "Аванс|Оклад|Премия", true)
        seed("Подработка", "fin:laptop", "Проект|Консультация", true)
        seed("Подарки", "fin:gift", "Семья|Друзья", true)
        seed("Прочее", "fin:percent", "Проценты|Кешбэк|Возврат", true)
        seed("Связь", "fin:phone", "")
        createShortcuts(db)
        createReceipts(db)
        createDebts(db)
        db.createExpenseLocations()
        db.addManualPins()
        db.createTrips()
        db.createItems()
        createAnnualPlans(db)
        db.createGoals()
        db.createSchedules()
        db.createTileOrder()
        db.createFunding()
    }

    private fun createAnnualPlans(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS annual_plan (
            category_id INTEGER NOT NULL REFERENCES category(id) ON DELETE CASCADE,
            year INTEGER NOT NULL, amount TEXT NOT NULL, PRIMARY KEY(category_id, year))""")
    }

    private fun createPlanTable(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE category_plan (
            category_id INTEGER NOT NULL REFERENCES category(id) ON DELETE CASCADE,
            since TEXT NOT NULL, amount TEXT NOT NULL, PRIMARY KEY(category_id, since))""")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 19) db.createFunding()
        if (oldVersion < 10) db.createGoals()
        else if (oldVersion == 10) db.execSQL("ALTER TABLE goal ADD COLUMN design TEXT NOT NULL DEFAULT 'PIG'")
        if (oldVersion in 10..11) db.execSQL("ALTER TABLE goal ADD COLUMN slot INTEGER NOT NULL DEFAULT -1")
        if (oldVersion in 10..12) {
            db.linkDeposits()
            db.execSQL("ALTER TABLE goal ADD COLUMN comment TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 14) {
            db.createSchedules()
            if(oldVersion==13) migrateTransfers(db)
        }
        if (oldVersion == 14) db.execSQL("ALTER TABLE schedule ADD COLUMN sub TEXT NOT NULL DEFAULT ''")
        if (oldVersion < 9) createAnnualPlans(db)
        if (oldVersion < 8) db.createItems()
        if (oldVersion < 5) {
            val names = db.rawQuery("PRAGMA table_info(category)", null).readRows { getString(1) }
            for (name in listOf("custom_subs","debt")) if (name !in names)
                db.execSQL("ALTER TABLE category ADD COLUMN $name INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 2) createPlanTable(db)
        if (oldVersion < 3) createShortcuts(db)
        if (oldVersion < 4) createReceipts(db)
        if (oldVersion < 5) createDebts(db)
        if (oldVersion < 6) db.createExpenseLocations()
        if (oldVersion < 7) {
            db.addManualPins()
            db.createTrips()
            // Existing custom lists should also receive the new choices, once.
            db.rawQuery("SELECT * FROM category WHERE custom_subs=1",null).readRows { category() }
                .filter { it.isTravel() }.forEach { cat ->
                    val options = cat.copy(customSubs=false).subOptions("")
                    db.update("category",values("subs" to options.joinToString("\n")),"id=?",arrayOf(cat.id.toString()))
                }
        }
        if (oldVersion < 15) ensureMobileCategory(db)
        if (oldVersion < 16) db.createTileOrder()
        if (oldVersion < 18) {
            val columns = db.rawQuery("PRAGMA table_info(product)", null).readRows { getString(1) }
            if (columns.isNotEmpty() && "product_icon" !in columns)
                db.execSQL("ALTER TABLE product ADD COLUMN product_icon TEXT")
        }
        if (oldVersion < 17) {
            fun missing(table: String, column: String) = db.rawQuery("SELECT * FROM $table LIMIT 0", null)
                .use { it.getColumnIndex(column) < 0 }
            if (missing("category", "letter_colors"))
                db.execSQL("ALTER TABLE category ADD COLUMN letter_colors TEXT NOT NULL DEFAULT '{}'")
            if (missing("card", "card_color"))
                db.execSQL("ALTER TABLE card ADD COLUMN card_color INTEGER NOT NULL DEFAULT 0")
        }
    }

    // Keep the mobile category for old ledgers without adding any carriers.
    internal fun ensureMobileCategory(db: SQLiteDatabase) {
        val expenses = db.rawQuery("SELECT * FROM category WHERE kind='EXPENSE'",null).readRows { category() }
        val mobile = expenses.filter { it.isMobile() }
        // Older default ledgers offered Связь only under Прочее. Leave those transactions in place.
        if (mobile.isEmpty() && expenses.any {
                !it.archived && !it.customSubs && it.name=="Прочее" && "Связь" in it.subcategories
            }) {
            db.insertOrThrow("category",null,Category(0,Kind.EXPENSE,"Связь","fin:phone").fields())
        }
    }

    private fun createDebts(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS debt_event (
            movement_id INTEGER PRIMARY KEY REFERENCES movement(id) ON DELETE CASCADE,
            parent_id INTEGER REFERENCES debt_event(movement_id) ON DELETE RESTRICT,
            person TEXT, due TEXT)""")
        db.execSQL("CREATE INDEX IF NOT EXISTS by_debt ON debt_event(parent_id)")
        for (kind in Kind.budget) {
            val category = db.rawQuery("SELECT * FROM category WHERE kind=? AND archived=0",
                arrayOf(kind.name)).readRows { category() }.firstOrNull { it.debt || it.name.isDebtName() }
            if (category != null) {
                db.update("category",values("debt" to true),"id=?",arrayOf(category.id.toString()))
            } else db.insertOrThrow("category",null,Category(0,kind,"Долг","fin:debt",debt = true).fields())
        }
    }

    private fun createReceipts(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE product ADD COLUMN receipt_cost TEXT")
        val hasMarket = db.rawQuery("SELECT title FROM category WHERE kind='EXPENSE'", null)
            .readRows { getString(0) }.any { it.isMarketName() }
        if (!hasMarket) {
            val market = Category(0, Kind.EXPENSE, "Маркетплейсы", "fin:bag", shopping = true)
            db.insertOrThrow("category", null, market.fields())
        }
    }

    private fun createShortcuts(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE preferences ADD COLUMN store_icons INTEGER NOT NULL DEFAULT 1")
        db.execSQL("""CREATE TABLE preset (
            id INTEGER PRIMARY KEY, category_id INTEGER NOT NULL REFERENCES category(id) ON DELETE CASCADE,
            amount TEXT NOT NULL, UNIQUE(category_id, amount))""")
        db.rawQuery("SELECT id, title FROM category WHERE kind='EXPENSE'", null).use {
            while (it.moveToNext()) db.seedFares(it.getLong(0), it.getString(1))
        }
    }

    private fun SQLiteDatabase.seedFares(id: Long, name: String) {
        if (name.trim().lowercase(russian) in setOf("проезд", "поездки", "поездка", "транспорт", "общественный транспорт")) {
            for (fare in listOf("40", "50", "55")) {
                insertOrThrow("preset", null, values("category_id" to id, "amount" to fare))
            }
        }
    }

    fun presets(categoryId: Long): List<BigDecimal> = readableDatabase.rawQuery(
        "SELECT amount FROM preset WHERE category_id=? ORDER BY id", arrayOf(categoryId.toString())
    ).readRows { getString(0).toBigDecimal() }

    fun addPreset(categoryId: Long, amount: BigDecimal) {
        require(amount.signum() > 0)
        writableDatabase.insertWithOnConflict("preset", null,
            values("category_id" to categoryId, "amount" to amount.exact()), SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun removePreset(categoryId: Long, amount: BigDecimal) {
        writableDatabase.delete("preset", "category_id=? AND amount=?", arrayOf(categoryId.toString(), amount.exact()))
    }

    // Monthly plans roll forward. Annual limits belong only to the selected calendar year.
    private fun plans(period: Period): Pair<Map<Long, BigDecimal>, Map<Long, BigDecimal>> {
        val monthly = mutableMapOf<Long, BigDecimal>()
        readableDatabase.rawQuery("SELECT category_id, amount FROM category_plan WHERE since<=? ORDER BY since",
            arrayOf(period.month.toString())).use {
            while (it.moveToNext()) monthly[it.getLong(0)] = it.getString(1).toBigDecimal()
        }
        if (!period.yearMode) return monthly to monthly
        val annual = mutableMapOf<Long, BigDecimal>()
        readableDatabase.rawQuery("SELECT category_id, amount FROM annual_plan WHERE year=?",
            arrayOf(period.month.year.toString())).use {
            while (it.moveToNext()) annual[it.getLong(0)] = it.getString(1).toBigDecimal()
        }
        return annual to monthly
    }

    private fun Category.fields() = values("kind" to kind.name, "title" to name, "icon" to categoryIconId(icon,name,kind),
        "subs" to subcategories.joinToString("\n"), "shopping" to shopping,
        "custom_subs" to (if(customSubs) CUSTOM_LIST.toLong() else 0L), "debt" to (debt || name.isDebtName()))

    // 0 = built-in, 1 = legacy editor (copied suggestions), 2 = explicit names only.
    // Older readers already treat any non-zero value as custom.
    internal fun Cursor.category(start: Int = 0) = Category(getLong(start), Kind.valueOf(getString(start + 1)),
        getString(start + 2), categoryIconId(getString(start + 3),getString(start + 2),Kind.valueOf(getString(start + 1))),
        getString(start + 4).split('\n').filter(String::isNotBlank),
        getInt(start + 5) != 0, getInt(start + 6) != 0, getInt(start + 7) != 0, getInt(start + 8) != 0, getColumnIndex("letter_colors").takeIf { it >= 0 }
            ?.let { getString(it) }?.takeUnless { it == "{}" }?.let { raw ->
                val json = org.json.JSONObject(raw)
                json.keys().asSequence().associateWith { json.optInt(it) }
            }.orEmpty())
        .let { if(getInt(start + 7)==1) it.withoutLegacySuggestions() else it }

    fun saveCategory(
        category: Category, since: YearMonth = YearMonth.now(), plan: BigDecimal? = null,
        renames: List<Pair<String,String>> = emptyList(), annual: Boolean = false
    ) = writableDatabase.atomic {
        require(category.name.isNotBlank() && category.icon.isNotBlank())
        val fields = category.fields().apply {
            put("letter_colors", org.json.JSONObject(category.letterColors).toString())
        }
        val id = if (category.id == 0L) insertOrThrow("category", null, fields)
        else {
            check(update("category", fields, "id=? AND kind=? AND archived=0",
                arrayOf(category.id.toString(), category.kind.name)) == 1)
            category.id
        }
        if (category.id == 0L && category.kind == Kind.EXPENSE) seedFares(id, category.name)
        if (category.id != 0L && !category.debt && renames.isNotEmpty()) {
            for ((before, after) in renames) {
                require(before.isNotBlank() && after.isNotBlank())
                // SQLite NOCASE does not handle Cyrillic. Include historical case/ё variants.
                for (table in listOf("movement","schedule")) {
                    val old = rawQuery("SELECT DISTINCT sub FROM $table WHERE category_id=?",
                        arrayOf(id.toString())).readRows { getString(0) }
                    for (value in old.filter { it.subKey() == before.subKey() })
                        update(table,values("sub" to after),"category_id=? AND sub=?",arrayOf(id.toString(),value))
                }
            }
        }
        if (plan != null) {
            require(plan.signum() >= 0)
            if (annual) {
                if (plan.signum() == 0) delete("annual_plan", "category_id=? AND year=?",
                    arrayOf(id.toString(), since.year.toString()))
                else replaceOrThrow("annual_plan", null, values("category_id" to id, "year" to since.year.toLong(),
                    "amount" to plan.exact()))
            } else replaceOrThrow("category_plan", null, values("category_id" to id, "since" to since.toString(),
                "amount" to plan.exact()))
        }
        id
    }

    fun deleteCategory(id: Long, eraseHistory: Boolean) = writableDatabase.atomic {
        val key = arrayOf(id.toString())
        if (eraseHistory && rawQuery("""SELECT 1 FROM movement m JOIN debt_event d
            ON d.movement_id=m.id WHERE m.category_id=? LIMIT 1""", key).use { it.moveToFirst() }) {
            throw UserError("В категории есть долги или возвраты. Оставьте записи либо удалите их во вкладке «Долги».")
        }
        if (eraseHistory) {
            if (rawQuery("""SELECT 1 FROM purchase_funding f JOIN movement i ON i.id=f.income_id
                WHERE i.category_id=? LIMIT 1""", key).use { it.moveToFirst() })
                throw UserError("В категории есть остатки от покупок. Сохраните историю или измените исходные покупки.")
            val funded=rawQuery("""SELECT f.purchase_id FROM purchase_funding f
                JOIN movement m ON m.id=f.purchase_id WHERE m.category_id=?""",key).readRows { getLong(0) }
            funded.forEach { removeContribution(it) }
            delete("category", "id=?", key)
        }
        else update("category", values("archived" to true), "id=?", key)
    }

    fun preferences(): Preferences {
        val cards = readableDatabase.rawQuery("SELECT id, bank, digits, card_color FROM card ORDER BY id", null)
            .readRows { Card(getLong(0), getString(1), getString(2), getInt(3)) }
        return readableDatabase.rawQuery("SELECT default_id, require_word, store_icons, expense_locations FROM preferences", null).use {
            it.moveToFirst()
            Preferences(cards, it.getLong(0), it.getInt(1) != 0, it.getInt(2) != 0, it.getInt(3) != 0)
        }
    }

    fun saveCard(card: Card, makeDefault: Boolean) = writableDatabase.atomic {
        require(card.bank.isNotBlank() && card.digits.matches(Regex("[0-9]{0,4}")))
        val data = values("bank" to card.bank, "digits" to card.digits, "card_color" to card.color.toLong())
        val id = if (card.id == 0L) insertOrThrow("card", null, data) else {
            check(update("card", data, "id=?", arrayOf(card.id.toString())) == 1)
            card.id
        }
        if (makeDefault) setDefault(id)
        else update("preferences", values("default_id" to 0L), "default_id=?", arrayOf(id.toString()))
        id
    }

    fun deleteCard(id: Long) = writableDatabase.atomic {
        delete("card", "id=?", arrayOf(id.toString()))
        update("preferences", values("default_id" to 0L), "default_id=?", arrayOf(id.toString()))
    }

    fun setDefault(id: Long) {
        writableDatabase.update("preferences", values("default_id" to id), null, null)
    }

    fun setRequireWord(enabled: Boolean) {
        writableDatabase.update("preferences", values("require_word" to enabled), null, null)
    }

    fun setStoreIcons(enabled: Boolean) {
        writableDatabase.update("preferences", values("store_icons" to enabled), null, null)
    }

    fun setExpenseLocations(enabled: Boolean) {
        writableDatabase.update("preferences", values("expense_locations" to enabled), null, null)
    }

    private fun SQLiteDatabase.adjust(category: Long, period: String, delta: BigDecimal) {
        val args = arrayOf(category.toString(), period)
        val key = "category_id=? AND period=?"
        val previous = rawQuery("SELECT amount FROM subtotal WHERE $key", args).use {
            if (it.moveToFirst()) it.getString(0).toBigDecimal() else BigDecimal.ZERO
        }
        val sum = previous + delta
        check(sum.signum() >= 0)
        if (sum.signum() == 0) delete("subtotal", key, args)
        else replaceOrThrow("subtotal", null, values("category_id" to category,
            "period" to period, "amount" to sum.exact()))
    }

    internal fun migrateTransfers(db: SQLiteDatabase) = with(db) {
        // Only linked 2.0.5 deposits are known to be transfers.
        val rows=rawQuery("""SELECT m.id,m.occurred,m.amount FROM movement m
            JOIN deposit d ON d.movement_id=m.id JOIN category c ON c.id=m.category_id
            WHERE c.kind='EXPENSE'""",null).readRows { Triple(getLong(0),getString(1).take(7),getString(2).toBigDecimal()) }
        if(rows.isNotEmpty()) {
            val target=transferCategory(Kind.TRANSFER).id
            for((id,month,amount) in rows) {
                removeContribution(id)
                update("movement",values("category_id" to target),"id=?",arrayOf(id.toString()))
                adjust(target,month,amount)
            }
        }
    }

    private fun SQLiteDatabase.removeContribution(id: Long) {
        val key=arrayOf(id.toString())
        if (rawQuery("SELECT 1 FROM purchase_funding WHERE income_id=?",key).use { it.moveToFirst() })
            throw UserError("Измените исходную покупку. Остаток пересчитается автоматически.")
        // Both changes are inside the caller's transaction, including category erasure.
        rawQuery("SELECT income_id FROM purchase_funding WHERE purchase_id=?",key).use { row ->
            if (row.moveToFirst()) {
                val income=if(row.isNull(0)) null else row.getLong(0)
                delete("purchase_funding","purchase_id=?",key)
                if (income!=null) {
                    removeContribution(income)
                    delete("movement","id=?",arrayOf(income.toString()))
                }
                return
            }
        }
        rawQuery("SELECT category_id, occurred, amount FROM movement WHERE id=?", arrayOf(id.toString())).use {
            check(it.moveToFirst())
            adjust(it.getLong(0), it.getString(1).take(7), -it.getString(2).toBigDecimal())
        }
    }

    fun saveEntry(entry: Entry): Long = writableDatabase.atomic {
        require(entry.purchaseId==null)
        if (entry.received!=null) {
            require(entry.category.kind==Kind.EXPENSE && !entry.category.debt && entry.debtId==null)
            if(entry.received<entry.amount) throw UserError("Получено меньше стоимости покупки")
        }
        require(entry.amount.signum() > 0 && entry.time.year in 1000..9999)
        require(entry.geotag == null || (entry.category.kind == Kind.EXPENSE &&
            !entry.category.debt && entry.debtId == null))
        if (entry.products.isNotEmpty()) {
            require(entry.products.all { it.name.isNotBlank() && it.quantity.signum() > 0 &&
                it.price.signum() > 0 && it.cost.signum() > 0 })
            require(entry.products.sumOf { it.cost }.compareTo(entry.amount) == 0)
        }
        val data = values("category_id" to entry.category.id, "amount" to entry.amount.exact(),
            "occurred" to entry.time.withNano(0).toString(), "note" to entry.comment,
            "sub" to entry.subcategory, "card_label" to entry.card)
        val id = if (entry.id == 0L) insertOrThrow("movement", null, data) else {
            removeContribution(entry.id)
            val args = arrayOf(entry.id.toString())
            update("movement", data, "id=?", args)
            val signed=if(entry.category.kind==Kind.RETURN) -entry.amount else entry.amount
            if(update("deposit",values("amount" to signed.exact(),"created" to entry.time.withNano(0).toString()),"movement_id=?",args)>0)
                checkSavings()
            delete("product", "movement_id=?", args)
            entry.id
        }
        if (entry.geotag != null) putGeotag(id, entry.geotag)
        else if (entry.id != 0L) delete("expense_location", "movement_id=?", arrayOf(id.toString()))
        if (entry.trip != null) {
            require(entry.category.kind == Kind.EXPENSE && !entry.category.debt)
            replaceOrThrow("expense_trip",null,values("movement_id" to id,
                "route_number" to entry.trip.number, "route_from" to entry.trip.from, "route_to" to entry.trip.to))
        } else if (entry.id != 0L) delete("expense_trip","movement_id=?",arrayOf(id.toString()))
        for (product in entry.products) {
            insertOrThrow("product", null, values("movement_id" to id, "title" to product.name,
                "quantity" to product.quantity.exact(), "price" to product.price.exact()).apply {
                    product.receiptCost?.let { put("receipt_cost", it.exact()) }
                    product.iconId?.let { put("product_icon", it) }
                })
        }
        val period=YearMonth.from(entry.time).toString()
        if (entry.received==null) adjust(entry.category.id,period,entry.amount)
        else {
            val funding=values("purchase_id" to id,"received" to entry.received.exact())
            val change=requireNotNull(entry.changeAmount)
            if(change.signum()>0) {
                val category=changeCategory()
                val income=insertOrThrow("movement",null,values("category_id" to category,
                    "amount" to change.exact(),"occurred" to entry.time.withNano(0).toString(),
                    "sub" to CHANGE_TITLE,"note" to "","card_label" to entry.card))
                adjust(category,period,change)
                funding.put("income_id",income)
            }
            insertOrThrow("purchase_funding",null,funding)
        }
        id
    }

    fun deleteEntry(id: Long) = writableDatabase.atomic {
        if (rawQuery("SELECT 1 FROM debt_event WHERE parent_id=? LIMIT 1", arrayOf(id.toString())).use { it.moveToFirst() })
            throw UserError("Сначала удалите возвраты во вкладке «Долги».")
        removeContribution(id)
        val linked=rawQuery("SELECT 1 FROM deposit WHERE movement_id=?",arrayOf(id.toString())).use { it.moveToFirst() }
        delete("movement", "id=?", arrayOf(id.toString()))
        if(linked) checkSavings()
    }

    fun products(id: Long): List<Product> = readableDatabase.rawQuery(
        "SELECT title, quantity, price, receipt_cost, product_icon FROM product WHERE movement_id=? ORDER BY id",
        arrayOf(id.toString())).readRows {
        Product(getString(0), getString(1).toBigDecimal(), getString(2).toBigDecimal(),
            if (isNull(3)) null else getString(3).toBigDecimal(), getString(4))
    }

    fun activeMonths(): List<YearMonth> = readableDatabase
        .rawQuery("SELECT DISTINCT period FROM subtotal JOIN category ON category.id=subtotal.category_id WHERE kind IN ('EXPENSE','INCOME') ORDER BY period", null)
        .readRows { YearMonth.parse(getString(0)) }

    fun categories() = allCategories().filterNot { it.kind.isTransfer }

    internal fun allCategories() = readableDatabase.rawQuery("SELECT * FROM category ORDER BY id", null)
        .readRows { category() }

    fun report(period: Period, tileOrder:Boolean=false): Report {
        val all = if(tileOrder) orderedCategories() else allCategories()
        val categories = all.filterNot { it.kind.isTransfer }
        val kinds = all.associate { it.id to it.kind }
        val amounts = mutableMapOf<Long, BigDecimal>()
        val months = MutableList(12) { Totals() }
        var selected = Totals()
        var closing = Totals()
        val year = period.month.year.toString()
        val selectedMonth = period.month.toString()
        val end = if (period.yearMode) "$year-12" else selectedMonth
        readableDatabase.rawQuery("SELECT category_id, period, amount FROM subtotal WHERE period<=?",
            arrayOf(end)).use {
            while (it.moveToNext()) {
                val id = it.getLong(0)
                val kind = kinds.getValue(id)
                val amount = it.getString(2).toBigDecimal()
                closing = closing.add(kind, amount)
                if(kind.isTransfer) continue
                val key = it.getString(1)
                if (!key.startsWith(year)) continue
                val month = key.takeLast(2).toInt() - 1
                months[month] = months[month].add(kind, amount)
                if (!period.yearMode && key != selectedMonth) continue
                selected = selected.add(kind, amount)
                amounts[id] = (amounts[id] ?: BigDecimal.ZERO) + amount
            }
        }
        val (plans, monthly) = plans(period)
        return Report(categories, amounts, months, selected, closing, plans, monthly)
    }

    fun historyPage(categoryId: Long? = null, kind: Kind? = null, before: Entry? = null,
                    limit: Int = 60, query: String = "", period: Period? = null,
                    subcategory: String? = null): HistoryPage =
        readPage(categoryId, kind, before, limit, query, period, subcategory)

    internal fun Cursor.entry() = Entry(getLong(0), category(6), getString(1).toBigDecimal(),
        LocalDateTime.parse(getString(2)), getString(3), getString(4), getString(5),
        debtId = getColumnIndex("debt_id").takeIf { it >= 0 && !isNull(it) }?.let { getLong(it) },
        geotag = geotag(), trip = trip(),
        received = getColumnIndex("received").takeIf { it>=0 && !isNull(it) }?.let { getString(it).toBigDecimal() },
        purchaseId = getColumnIndex("source_purchase").takeIf { it>=0 && !isNull(it) }?.let { getLong(it) })

    internal fun entriesAt(time: LocalDateTime): List<Entry> = readableDatabase.rawQuery(
        """SELECT m.id, m.amount, m.occurred, m.sub, m.note, m.card_label, c.*, g.*, t.*, f.received, i.purchase_id AS source_purchase
            FROM movement m JOIN category c ON c.id=m.category_id
            LEFT JOIN purchase_funding f ON f.purchase_id=m.id
            LEFT JOIN purchase_funding i ON i.income_id=m.id
            LEFT JOIN expense_trip t ON t.movement_id=m.id
            LEFT JOIN expense_location g ON g.movement_id=m.id WHERE m.occurred=?""",
        arrayOf(time.toString())).readRows { entry() }.map { it.copy(products = products(it.id)) }

    fun history(categoryId: Long? = null, kind: Kind? = null, before: Entry? = null,
                limit: Int = 60): List<Entry> =
        historyCursor(categoryId, kind, null, before?.let { HistoryKey(it.time.toString(), it.id) }, limit)
            .readRows { entry() }
}
