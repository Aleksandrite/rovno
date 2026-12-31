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

internal class TripEditor(private val host: MainActivity, body: LinearLayout, old: Trip?) {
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

    private fun pick(first: Boolean) {
        val sheet=Sheet(host,if (first) "Откуда" else "Куда")
        fun select(value: String) {
            if (first) from=value else to=value
            if (to.isNotBlank() && from.subKey()==to.subKey()) to=""
            cities=(listOf(value)+cities).filter(String::isNotBlank).distinctBy { it.subKey() }
            render()
            sheet.close()
        }
        val row=sheet.body.put(host.row())
        val city=row.put(host.input("Название города",limit=60),0,wrap,1f)
        row.put(host.button("Готово",true) {
            if (city.value.isBlank()) city.invalid("Введите город") else select(city.value)
        }, wrap,left=8)
        sheet.option(if(first) "Не указывать" else "В пределах города",R.drawable.ic_close) { select("") }
        for (name in cities) sheet.option(name,R.drawable.ic_location) { select(name) }
        sheet.show()
    }

    fun read() = Trip(number.value,from,to).orNull()
}
