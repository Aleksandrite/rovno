package ru.rovno.finance

import android.graphics.Canvas
import android.graphics.Paint
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private fun BigDecimal.decimals() = setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',')
private fun BigDecimal.money() = decimals() + " ₽"
private fun BigDecimal.percent() = when (signum()) {
    0 -> "без изменений"
    else -> (if (signum() > 0) "+" else "−") + abs().toPlainString().replace('.', ',') + "%"
}
private fun BigDecimal.tone() = when (signum()) { 1 -> coral; -1 -> green; else -> muted }
private fun PricePoint.store() = shop.ifBlank { "Без магазина" }
private val dayFormat = DateTimeFormatter.ofPattern("d MMM yyyy", russian)

internal fun EditText.watch(run: () -> Unit) {
    addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        override fun afterTextChanged(s: Editable?) = run()
    })
}

internal fun MainActivity.showEmptyPrices() {
    Sheet(this, "Товары").apply {
        text("Добавьте товары в расход вручную или отсканируйте чек. Здесь появятся цены по магазинам.")
        show()
    }
}

private fun MainActivity.results(box: LinearLayout, items: List<PriceItem>, search: String,
                                 empty: String, select: (PriceItem) -> Unit) {
    box.removeAllViews()
    val key = search.priceKey()
    val matches = items.filter { item -> item.keys.any { key in it } }
    if (matches.isEmpty()) box.put(label(if (key.isEmpty()) empty else "Ничего не найдено", 15, muted), top = 16)
    val today = LocalDate.now()
    var offset = 0
    fun more() {
        for (i in offset until minOf(offset + 30, matches.size)) {
            val item = matches[i]
            val cheap = item.fresh(today)
            val point = cheap.firstOrNull() ?: item.points.last()
            box.divider(10)
            val entry = box.put(row().apply { pad(0, 7); tap { select(item) } }, top = 4)
            entry.put(productIcon(item.kind, item.iconId).apply {
                if (context.sectionStyle) {
                    background = shape(0x18ffffff, 11, 0x26ffffff)
                    pad(5)
                }
            }, 36.dp, 36.dp)
            val line = entry.put(column(), 0, wrap, 1f, left = 9)
            val row = line.put(row())
            row.put(label(item.title, 16, ink, true), 0, wrap, 1f)
            row.put(figure(point.price.money(), 16, if (point.stale(today)) muted else ink, Gravity.END), wrap, left = 6)
            val info = line.put(row(), top = 5)
            val where = when {
                point.stale(today) -> "Давно не покупали"
                cheap.size > 1 && cheap[1].price > point.price -> "Дешевле · " + point.shop
                else -> point.store()
            }
            info.put(label(where, 13, muted), 0, wrap, 1f)
            item.trendShop()?.change()?.let { info.put(label(it.percent(), 13, it.tone()), wrap, left = 4) }
        }
        offset += 30
        if (offset < matches.size) {
            val next = box.put(button("Показать ещё") {}, top = 10)
            next.setOnClickListener { box.removeView(next); more() }
        }
    }
    more()
}

internal fun MainActivity.priceList(box: LinearLayout) {
    var all = emptyList<PriceItem>()
    var selected = emptyList<PriceItem>()
    var limited = false
    val current = period
    val rows = column()
    var filter = ProductFilter()
    val search = row().apply { pad(12, 12); background = FinanceStyle.inputBox() }
    search.put(icon(R.drawable.ic_search, muted, 20), 20.dp, 20.dp)
    val caption = search.put(label("Найти товар", 16, muted), 0, wrap, 1f, left = 10)

    fun items() = if (limited) selected else all
    fun render(open: PriceItem? = null) {
        caption.text = filter.description()
        val empty = when {
            filter != ProductFilter() -> "Нет товаров по выбранным фильтрам"
            limited -> "За этот период товаров нет"
            else -> "Добавьте товары в расход или отсканируйте чек."
        }
        fun show(item: PriceItem) {
            priceCard(item, all, if (limited) current else null) { updated ->
                all = updated
                selected = updated.mapNotNull { it.during(current) }
                render()
            }
        }
        results(rows, filter.applyTo(items()), filter.query, empty, ::show)
        if (open != null) show(open)
    }
    search.tap {
        productSearch(items(), filter) { next, chosen ->
            filter = next
            render(chosen)
        }
    }
    box.put(segment(listOf("Всё время", current.title), 0) { limited = it == 1; render() }, top = 14)
    box.put(search, top = 10)
    box.put(rows)
    rows.put(label("Загрузка цен…", 14, muted), top = 12)
    query({ val data = priceItems(); data to data.mapNotNull { it.during(current) } }) {
        if (search.parent != box) return@query
        all = it.first
        selected = it.second
        render()
    }
}

private val venues = listOf("Все", "Магазины", "Рестораны")
private val types = listOf("Все", "Напитки", "Еда")

private data class ProductFilter(val query: String = "", val venue: Int = 0, val type: Int = 0) {
    fun description() = listOf(query, venues[venue].takeIf { venue != 0 }, types[type].takeIf { type != 0 })
        .filterNotNull().filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Найти товар" }

    fun applyTo(items: List<PriceItem>): List<PriceItem> = items.mapNotNull { item ->
        if (type != 0 && item.kind.type.ordinal != type) return@mapNotNull null
        if (venue == 0) return@mapNotNull item
        val points = item.points.filter { it.restaurant == (venue == 2) }
        if (points.isEmpty()) null else item.copy(points = points)
    }
}

private fun MainActivity.productSearch(items: List<PriceItem>, initial: ProductFilter,
                                       done: (ProductFilter, PriceItem?) -> Unit) {
    val sheet = Sheet(this, "Поиск товаров")
    val body = sheet.body
    val input = body.put(input("Найти товар", initial.query))
    val rows = column()
    var filter = initial
    fun finish(item: PriceItem?) {
        sheet.close()
        done(filter, item)
    }
    fun render() {
        results(rows, filter.applyTo(items), filter.query, "Ничего не найдено") { finish(it) }
    }
    sheet.caption("Где покупали")
    body.put(segment(venues, filter.venue) { filter = filter.copy(venue = it); render() }, top = 6)
    sheet.caption("Тип товара")
    body.put(segment(types, filter.type) { filter = filter.copy(type = it); render() }, top = 6)
    val actions = body.put(row(), top = 12)
    actions.put(button("Сбросить") { filter = ProductFilter(); finish(null) }, 0, wrap, 1f)
    actions.put(button("Применить", true) { finish(null) }, 0, wrap, 1f, left = 8)
    body.put(rows)
    input.watch { filter = filter.copy(query = input.value); render() }
    input.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
    input.setOnEditorActionListener { _, action, _ ->
        if (action == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) { finish(null); true } else false
    }
    render()
    sheet.show()
    input.requestFocus()
    input.post { getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.showSoftInput(input, 0) }
}

internal fun MainActivity.openPrice(name: String, origin: Sheet? = null) {
    query({ priceItems() }) { items ->
        val item = items.find { name in it.names }
        if (item == null) message("Нет сохранённых цен")
        else priceCard(item, items, null, origin) {}
    }
}

private fun MainActivity.priceCard(item: PriceItem, all: List<PriceItem>, range: Period?, origin: Sheet? = null, changed: (List<PriceItem>) -> Unit) {
    val sheet = Sheet(this, item.title)
    sheet.heading.compoundDrawablePadding = 10.dp
    sheet.heading.setCompoundDrawablesRelativeWithIntrinsicBounds(financeArt[item.iconId]?.drawable ?: item.kind.icon, 0, 0, 0)
    val body = sheet.body
    val today = LocalDate.now()
    val fresh = item.fresh(today)
    val summary = when {
        fresh.size > 1 -> {
            val first = fresh[0]
            val other = fresh[1]
            val diff = other.price - first.price
            if (diff.signum() == 0) "Одинаковая цена · ${first.shop} и ${other.shop}"
            else "«${first.shop}» на ${diff.money()} дешевле, чем «${other.shop}»"
        }
        fresh.isEmpty() -> "Для сравнения нужны покупки с магазином за последние 60 дней."
        else -> "Свежая цена только в одном магазине"
    }
    if (sectionStyle) {
        val latest = item.points.last()
        val summaryBox = body.put(BalancePanel(this, finance=true).apply { pad(16) }, top=8)
        summaryBox.put(label(range?.title ?: "Всё время", 14, muted))
        summaryBox.put(figure(latest.price.money(), 28), top=4)
        summaryBox.put(label(latest.store() + " · " + latest.at.format(dayFormat), 14, muted), top=4)
    } else sheet.text(range?.title ?: "Всё время · последние цены по магазинам")
    if (item.points.size > 1) body.put(label(summary, 16, if (fresh.size > 1) green else muted).apply {
        background = shape(tint(if (fresh.size > 1) green else muted, 20), 14)
        pad(12)
    }, top = 12)
    val plot = column()
    fun chart(points: List<PricePoint>) {
        plot.removeAllViews()
        if (points.size < 2 || points.last().shop.isBlank()) return
        val change = points.change()
        val title = plot.put(row())
        title.put(label(points.last().shop + " · с " + points.first().at.format(dayFormat), 14, muted), 0, wrap, 1f)
        if (change != null) title.put(label(change.percent(), 14, change.tone()), wrap)
        plot.put(PriceChart(this, points), fill, 146.dp)
    }
    for (point in item.latest.sortedBy { it.stale(today) }) {
        val old = point.stale(today)
        val points = item.shops.getValue(point.shop.subKey())
        body.divider(12)
        val line = body.put(column().apply { pad(0, 5) }, top = 8)
        val head = line.put(row())
        val clickable = points.size > 1 && point.shop.isNotBlank()
        head.put(label(point.store(), 16, if (old) muted else if (clickable) blue else ink, true), 0, wrap, 1f)
        head.put(figure(point.price.money(), 17, if (old) muted else ink), wrap, left = 8)
        val unit = point.standard?.let { it.money() + "/" + point.pack?.unit }
        line.put(label(listOfNotNull(point.at.format(dayFormat), unit, if (old) "давно не покупали" else null)
            .joinToString(" · "), 14, muted), top = 4)
        if (clickable) line.tap { chart(points) }
    }
    item.trendShop()?.let {
        body.divider(12)
        if (item.shops.values.count { group -> group.size > 1 } > 1) sheet.text("Нажмите на магазин для смены графика")
        body.put(plot, top = 16)
        chart(it)
    }
    fun update(groups: List<PriceItem>, names: List<String>) {
        sheet.commit({ regroup(groups, names); priceItems() }) { data ->
            changed(data)
            val group = data.find { item.title in it.names } ?: return@commit
            priceCard(range?.let { group.during(it) } ?: group, data, range, origin, changed)
        }
    }
    fun ask(other: PriceItem) {
        confirm("Это один товар?", "«${item.title}» и «${other.title}». Проверьте марку, жирность и фасовку. Названия в чеках сохранятся.", "Объединить") {
            update(listOf(item, other), (listOf(item.title) + item.names + other.names).distinct())
        }
    }
    val others = all.filter { it.title != item.title }
    val similar = others.firstOrNull { other -> other.keys.any { it in item.keys } }
    if (similar != null) body.put(button("Похожий товар · ${similar.title}") { ask(similar) }, top = 12)
    if (others.isNotEmpty()) body.put(button("Объединить с другим товаром") {
        val chooser = Sheet(this, "Выберите товар")
        val field = chooser.body.put(input("Найти товар"))
        val options = chooser.body.put(column())
        fun filter() = results(options, others, field.value, "Других товаров нет") { chooser.close(); ask(it) }
        field.watch { filter() }
        filter()
        chooser.show()
    }, top = 18)
    body.put(button("Перейти к чеку") {
        val receipts = item.points.asReversed().distinctBy { it.movementId }
        fun open(point: PricePoint) {
            sheet.commit({
                historyCursor(null, null, null, null, 1, movementId = point.movementId).use { cursor ->
                    if (cursor.moveToFirst()) cursor.entry().copy(products = products(point.movementId)) else null
                }
            }) { entry ->
                if (entry == null) message("Запись больше не доступна")
                else {
                    origin?.close()
                    entryDetails(entry)
                }
            }
        }
        if (receipts.size == 1) open(receipts.first())
        else {
            val picker = Sheet(this, "Выберите чек")
            val stamp = DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm", russian)
            var offset = 0
            fun more() {
                for (point in receipts.subList(offset, minOf(offset + 30, receipts.size))) {
                    val line = picker.body.put(column().apply {
                        pad(8, 12)
                        tap { picker.close(); open(point) }
                    })
                    val head = line.put(row())
                    head.put(label(point.store(), 16, blue, true), 0, wrap, 1f)
                    head.put(figure(point.price.money(), 16, ink), wrap, left = 8)
                    line.put(label(point.at.format(stamp), 14, muted), top = 4)
                    picker.body.divider()
                    offset++
                }
                if (offset < receipts.size) picker.body.put(button("Показать ещё") {
                    picker.body.removeViewAt(picker.body.childCount - 1)
                    more()
                }, top = 8)
            }
            more()
            picker.show()
        }
    }, top = 10)
    if (item.names.size > 1) {
        sheet.caption("Объединённые названия")
        item.names.filter { it != item.title }.forEach { name ->
            body.put(button("Отделить · $name") {
                confirm("Отменить объединение?", "«$name» снова появится отдельно.", "Отделить") {
                    update(listOf(item), listOf(item.title) + item.names.filter { it != name && it != item.title })
                }
            }, top = 8)
        }
    }
    sheet.show()
}

private class PriceChart(host: MainActivity, val points: List<PricePoint>) : View(host) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    init {
        contentDescription = points.joinToString { it.at.format(dayFormat) + " " + it.price.money() }
    }
    override fun onDraw(canvas: Canvas) {
        val low = points.minOf { it.price }
        val span = (points.maxOf { it.price } - low).toFloat()
        val start = points.first().at.toLocalDate().toEpochDay()
        val days = points.last().at.toLocalDate().toEpochDay() - start
        fun x(i: Int) = 10.dp + (width - 20.dp) * (if (days == 0L) i.toFloat() / points.lastIndex
            else (points[i].at.toLocalDate().toEpochDay() - start).toFloat() / days)
        fun y(i: Int) = 32.dp + (height - 66.dp) * (if (span == 0f) .5f else 1f - (points[i].price - low).toFloat() / span)
        pen.color = context.sectionColor(blue)
        pen.strokeWidth = 2.dp.toFloat()
        for (i in points.indices) {
            if (i > 0) {
                canvas.drawLine(x(i-1), y(i-1), x(i), y(i-1), pen)
                canvas.drawLine(x(i), y(i-1), x(i), y(i), pen)
            }
            canvas.drawCircle(x(i), y(i), 4.dp.toFloat(), pen)
        }
        pen.textSize = 13.dp.toFloat()
        pen.color = context.sectionColor(muted)
        for (i in listOf(0, points.lastIndex)) {
            pen.textAlign = if (i == 0) Paint.Align.LEFT else Paint.Align.RIGHT
            val edge = if (i == 0) 0f else width.toFloat()
            canvas.drawText(points[i].price.money(), edge, y(i) - 12.dp, pen)
            canvas.drawText(points[i].at.format(dayFormat), edge, height - 7.dp.toFloat(), pen)
        }
    }
}

internal fun MainActivity.priceHints(items: List<Product>, labels: List<android.widget.TextView>,
                                     exclude: Long, at: java.time.LocalDateTime) {
    if (items.isEmpty()) return
    query({
        val previous = items.map { it.name }.distinct().associateWith { previousPrice(it, exclude, at) }
        items.map { product -> previous[product.name]?.let { product.unitCost() - it } }
    }) { differences ->
        differences.forEachIndexed { index, diff ->
            if (diff != null && diff.setScale(2, RoundingMode.HALF_UP).signum() != 0) {
                labels[index].apply {
                    text = (if (diff.signum() > 0) "Дороже" else "Дешевле") + " прошлого раза на " + diff.abs().money()
                    setTextColor(diff.tone())
                    visibility = View.VISIBLE
                }
            }
        }
    }
}
