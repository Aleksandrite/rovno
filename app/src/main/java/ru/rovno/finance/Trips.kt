package ru.rovno.finance

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.widget.LinearLayout

internal val transports = listOf("Автобусы","Маршрутки","Троллейбусы")
internal fun Category.isTravel() = kind == Kind.EXPENSE && name.key() in
    setOf("поездки","поездка","проезд","транспорт","общественныйтранспорт")

data class Trip(val number: String, val from: String, val to: String) {
    val direction get() = listOf(from,to).filter { it.isNotBlank() }.distinctBy { it.subKey() }.joinToString(" → ")
    val fields get() = listOf(number,from,to)
    fun description(sub: String): String {
        if (number.isEmpty()) return sub
        val transport = when (sub.subKey()) {
            "автобусы" -> "автобус"
            "маршрутки" -> "маршрутка"
            "троллейбусы" -> "троллейбус"
            "поезда" -> "поезд"
            "самолеты" -> "самолёт"
            "электрички" -> "электричка"
            "трамваи" -> "трамвай"
            else -> sub.lowercase(russian)
        }
        return "$number $transport".trim()
    }
    fun orNull() = takeIf { fields.any(String::isNotBlank) }
}

internal fun SQLiteDatabase.createTrips() {
    execSQL("""CREATE TABLE IF NOT EXISTS expense_trip(
        movement_id INTEGER PRIMARY KEY REFERENCES movement(id) ON DELETE CASCADE,
        route_number TEXT NOT NULL, route_from TEXT NOT NULL, route_to TEXT NOT NULL)""")
}

internal fun Cursor.trip(): Trip? {
    val i = getColumnIndex("route_number")
    if (i < 0 || isNull(i)) return null
    return Trip(getString(i),getString(i+1),getString(i+2))
}

internal fun Ledger.tripCities(): List<String> = readableDatabase.rawQuery(
    "SELECT route_from,route_to FROM expense_trip ORDER BY movement_id DESC LIMIT 200",null
).use { rows ->
    buildList {
        while (rows.moveToNext()) { add(rows.getString(0)); add(rows.getString(1)) }
        add("Энгельс")
        add("Саратов")
    }.filter(String::isNotBlank).distinctBy { it.subKey() }.take(16)
}

internal fun Ledger.recentRoutes(categoryId: Long): List<Trip> =
    readableDatabase.rawQuery("""SELECT route_number, route_from, route_to FROM expense_trip t
        JOIN movement m ON m.id=t.movement_id WHERE m.category_id=? AND route_number<>''
        GROUP BY route_number, route_from, route_to ORDER BY MAX(m.occurred) DESC LIMIT 20""",
        arrayOf(categoryId.toString())).use { rows ->
        buildList { while (rows.moveToNext()) add(Trip(rows.getString(0), rows.getString(1), rows.getString(2))) }
    }

internal class TripEditor(private val host: MainActivity, body: LinearLayout, old: Trip?, categoryId: Long) {
    private val number = host.input("Например, 284Б", old?.number.orEmpty(),limit=24)
    private var from = old?.from.orEmpty()
    private var to = old?.to.orEmpty()
    private var cities = listOf("Энгельс","Саратов")
    private fun cityButton(first: Boolean) =
        host.label("", 15, align = android.view.Gravity.CENTER).financeFont(630).apply {
            background = FinanceStyle.inputBox()
            minimumHeight = 48.dp
            pad(6, 8)
            tap { pick(first) }
        }

    private val start = cityButton(true)
    private val end = cityButton(false)

    init {
        val group = host.entryGroup(body, top = 12)
        val route = host.entryLine(group, R.drawable.ic_bus, "Номер маршрута")
        route.put(number.financeFont(630).apply {
            background = null
            setHorizontallyScrolling(false)
            maxLines = 3
            textSize = host.entryTextSize.toFloat()
            gravity = android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL
            pad(3, 6)
            setHintTextColor(FinanceStyle.secondary)
        }, 0, wrap, 1f, left = 8)
        val recent = route.put(host.icon(R.drawable.ic_down, FinanceStyle.accent, 20, 42,
            description = "Выбрать маршрут"), 42.dp, 46.dp)
        recent.visibility = android.view.View.GONE
        host.query({ recentRoutes(categoryId) }) { routes ->
            if (routes.isNotEmpty()) {
                recent.visibility = android.view.View.VISIBLE
                recent.tap { pickRoute(routes) }
                route.tap { pickRoute(routes) }
            }
        }
        host.entryLine(group, R.drawable.ic_location, "Направление").minimumHeight = 45.dp
        val citiesRow = group.put(host.row())
        citiesRow.put(start, 0, wrap, 1f)
        citiesRow.put(host.label("⇄", 23, FinanceStyle.accent, true, android.view.Gravity.CENTER).apply {
            contentDescription = "Поменять города местами"
            tap {
                if (to.isNotEmpty() && from.isNotEmpty()) {
                    val city = from
                    from = to
                    to = city
                    render()
                }
            }
        }, 48.dp, 48.dp)
        citiesRow.put(end, 0, wrap, 1f)
        group.put(host.label("Для поездки по городу укажите только первый город.", 13, FinanceStyle.secondary)
            .financeFont(520).apply { pad(0, 12) })
        host.query({ tripCities() }) { cities=it }
        render()
    }

    private fun render() {
        start.text=from.ifEmpty { "Город" }
        end.text=to.ifEmpty { "Куда" }
    }

    private fun pickRoute(routes: List<Trip>) {
        val sheet = Sheet(host, "Выбрать маршрут", finance = true)
        val field = sheet.body.put(host.input("Номер или город").financeFont().apply {
            background = FinanceStyle.inputBox()
        }, top = 10)
        val group = host.choiceGroup(sheet.body)
        fun choices() {
            group.removeAllViews()
            val current = read()
            for (route in routes) {
                if (route.fields.none { it.subKey().contains(field.value.subKey()) }) continue
                host.choice(group, route.number, route == current,
                    host.icon(R.drawable.ic_bus, FinanceStyle.accent, 22, 36),
                    hint = route.direction.takeIf { it.isNotBlank() }) {
                    number.setText(route.number)
                    number.setSelection(number.length())
                    from = route.from
                    to = route.to
                    render()
                    sheet.close()
                }
            }
            if (group.childCount == 0) group.put(host.label("Маршрут не найден", 15,
                FinanceStyle.secondary).financeFont().apply { pad(14) })
        }
        field.watch { choices() }
        choices()
        sheet.show()
    }

    private fun pick(first: Boolean) {
        val sheet = Sheet(host, if (first) "Откуда" else "Куда", finance = true,
            overline = host.label("Направление", 14, FinanceStyle.accent).financeFont())
        fun select(value: String) {
            if (first) from=value else to=value
            if (to.isNotBlank() && from.subKey()==to.subKey()) to=""
            cities=(listOf(value)+cities).filter(String::isNotBlank).distinctBy { it.subKey() }
            render()
            sheet.close()
        }
        val current = if (first) from else to
        val city = sheet.body.put(host.input("Название города", limit = 60).financeFont().apply {
            background = FinanceStyle.inputBox()
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0)
            compoundDrawablesRelative.first()?.setTint(FinanceStyle.secondary)
            compoundDrawablePadding = 10.dp
        }, top = 12)
        val group = host.choiceGroup(sheet.body)
        fun choices() {
            group.removeAllViews()
            if (city.value.isBlank()) {
                host.choice(group, if (first) "Не указывать" else "В пределах города", current.isBlank(),
                    host.icon(R.drawable.ic_close, FinanceStyle.secondary, 18, 32)) { select("") }
            }
            val names = (listOf(current) + cities).filter(String::isNotBlank).distinctBy { it.subKey() }
            for (name in names.filter { it.subKey().contains(city.value.subKey()) }) {
                host.choice(group, name, current.subKey() == name.subKey(),
                    host.icon(R.drawable.ic_location, FinanceStyle.accent, 21, 32)) { select(name) }
            }
            if (group.childCount == 0) group.put(host.label("Новый город · " + city.value, 15,
                FinanceStyle.secondary).financeFont().apply { pad(14) })
        }
        city.watch { choices() }
        choices()
        sheet.financeAction("Готово") { select(city.value.ifBlank { current }) }
        sheet.show()
    }

    fun fill(trip: Trip) {
        number.setText(trip.number)
        from = trip.from
        to = trip.to
        render()
    }

    fun read() = Trip(number.value,from,to).orNull()
}
