package ru.rovno.finance

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.view.Gravity
import android.view.View
import android.widget.TextView
import java.time.LocalDateTime
import java.time.YearMonth

fun MainActivity.entryEditor(category: Category, original: Entry? = null) {
    if (original?.debtId != null) {
        query({ debts(original.debtId).single() }) { debt ->
            debtEditor(category.kind, debt, original, original.id != debt.first.id)
        }
        return
    }
    if (original == null && category.debt) {
        debtEditor(category.kind, source = category)
        return
    }
    val kind = category.kind
    val sheet = Sheet(this, category.name)
    var occurred = original?.time ?: LocalDateTime.now().withNano(0)
    var card = original?.card ?: preferences.defaultCard?.label.orEmpty()
    var sub = original?.subcategory.orEmpty()
    val products = original?.products?.toMutableList() ?: mutableListOf()

    sheet.body.put(label(if (original == null) kind.singular else "Изменить операцию",
        15, kind.color, true))
    val money = moneyInput(sheet.body, "Сумма", original?.amount?.exact().orEmpty(),
        top = 10, size = 25, showCurrency = true)
    val amount = money.amount
    val shortcuts = sheet.body.put(amountShortcuts(category, amount), top = 8)

    var refreshProducts: () -> Unit = {}
    if (kind == Kind.EXPENSE || products.isNotEmpty()) {
        val tools = sheet.body.put(row(), top = 10)
        val add = button("＋  Добавить товар") {}.apply {
            textSize = 14f
            pad(6, 8)
        }
        val lines = sheet.body.put(column())
        val manualAmount = if (products.isEmpty()) amount.value else ""
        var lastManual = manualAmount
        fun renderProducts() {
            add.visibility = if (category.isStore() || products.isNotEmpty()) View.VISIBLE else View.GONE
            shortcuts.visibility = if (products.isEmpty()) View.VISIBLE else View.GONE
            money.calculator.visibility = shortcuts.visibility
            if (products.isNotEmpty()) {
                if (amount.isEnabled) lastManual = amount.value
                amount.isEnabled = false
                amount.setText(products.sumOf { it.cost }.exact())
                amount.setTextColor(ink)
                amount.error = null
            } else {
                if (!amount.isEnabled) amount.setText(lastManual)
                amount.isEnabled = true
            }
            lines.removeAllViews()
            if (products.isNotEmpty()) lines.put(label("Сумма рассчитана по товарам", 13, muted), top = 8)
            val hints = mutableListOf<TextView>()
            products.forEachIndexed { index, item ->
                val row = lines.put(row(), top = 8)
                row.put(productIcon(ProductKind.identify(item.name)), 32.dp, 32.dp).apply {
                    tap { openPrice(item.name) }
                    contentDescription = "История цен · ${item.name}"
                }
                val details = row.put(column().apply {
                    pad(2, 6)
                    tap {
                        productEditor(item) { updated ->
                            products[index] = updated
                            renderProducts()
                        }
                    }
                }, 0, wrap, 1f, left = 6)
                details.put(label(item.name, 15, ink, true))
                val info = "${item.quantity.exact()} × ${item.price.rubles()}" +
                    if (item.receiptCost != null) " · по чеку" else ""
                details.put(label(info, 13, muted), top = 4)
                hints.add(details.put(label("", 13).apply { visibility = View.GONE }, top = 4))
                row.put(figure(item.cost.rubles(), 15, ink, Gravity.END), 0, wrap, 0.7f, left = 5)
                row.put(roundButton(R.drawable.ic_close, "Убрать ${item.name}", {
                    products.removeAt(index)
                    renderProducts()
                }, muted), 40.dp, 40.dp, left = 6)
            }
            priceHints(products.toList(), hints, original?.id ?: 0L, occurred)
        }
        if (kind == Kind.EXPENSE) tools.put(button("Сканировать чек") {
            receipts.start { result ->
                if (!sheet.showing) return@start
                fun load() {
                    products.clear()
                    products.addAll(result.items)
                    renderProducts()
                    if (products.isEmpty() && result.total != null) {
                        amount.setText(result.total.exact())
                        amount.setSelection(amount.length())
                        amount.error = null
                    }
                }
                if (products.isEmpty()) load()
                else confirm("Заменить товары?", "Текущий список будет заменён данными чека.", "Заменить") { load() }
            }
        }.apply {
            textSize = 14f
            pad(6, 8)
            background = shape(tint(blue, 28), 15, tint(blue, 58))
        }, 0, wrap, 1f)
        tools.put(add, 0, wrap, 1f, left = if (kind == Kind.EXPENSE) 8 else 0)
        add.setOnClickListener {
            productEditor(null) {
                products.add(it)
                renderProducts()
            }
        }
        refreshProducts = ::renderProducts
        renderProducts()
    }
    sheet.caption("Подкатегория")
    lateinit var subLabel: TextView
    fun selectSub(value: String) {
        sub = value
        subLabel.text = sub.ifBlank { "Без подкатегории" }
        sheet.heading.showCategory(category, sub, preferences.storeIcons, true)
    }
    var optionsCategory = category
    val subPicker = picker(sub.ifEmpty { "Без подкатегории" }, R.drawable.ic_grid) {
        pickSub(optionsCategory,sub) { edited,value ->
            optionsCategory=edited
            selectSub(value)
        }
    }
    subLabel = subPicker.second
    selectSub(sub)
    sheet.body.put(subPicker.first, top = 6)
    val trip = if (category.isTravel() || original?.trip != null) TripEditor(this, sheet.body, original?.trip) else null

    sheet.caption("Карта")
    lateinit var cardLabel: TextView
    val cardOptions = preferences.cards.map { it.label }.toMutableList()
    val cardPicker = picker(card.ifEmpty { "Без карты" }, R.drawable.ic_card) {
        val labels = (cardOptions + card).filter(String::isNotBlank).distinct()
        val titles = listOf("Без карты") + labels + "Добавить карту"
        choose("Карта операции", titles, labels.indexOf(card) + 1, leading = { i ->
            labels.getOrNull(i - 1)?.let { bankIcon() }
        }) { index ->
            if (index == titles.lastIndex) {
                cardEditor {
                    card = it.label
                    cardLabel.text = card
                    cardOptions.add(card)
                }
            } else {
                card = labels.getOrNull(index - 1).orEmpty()
                cardLabel.text = titles[index]
            }
        }
    }
    cardLabel = cardPicker.second
    sheet.body.put(cardPicker.first, top = 6)

    sheet.caption("Дата и время")
    val whenRow = sheet.body.put(row(), top = 6)
    lateinit var dateLabel: TextView
    lateinit var timeLabel: TextView
    val date = picker(occurred.toLocalDate().label(), R.drawable.ic_date) {
        DatePickerDialog(this, { _, y, m, d ->
            occurred = LocalDateTime.of(java.time.LocalDate.of(y, m + 1, d), occurred.toLocalTime())
            refreshProducts()
            dateLabel.text = occurred.toLocalDate().label()
        }, occurred.year, occurred.monthValue - 1, occurred.dayOfMonth).also { showPicker(it) }
    }
    dateLabel = date.second
    whenRow.put(date.first, 0, wrap, 1.3f)
    val time = picker(occurred.format(clockFormat), R.drawable.ic_time) {
        TimePickerDialog(this, { _, hour, minute ->
            occurred = occurred.withHour(hour).withMinute(minute).withSecond(0)
            refreshProducts()
            timeLabel.text = occurred.format(clockFormat)
        }, occurred.hour, occurred.minute, true).also { showPicker(it) }
    }
    timeLabel = time.second
    whenRow.put(time.first, 0, wrap, 1f, left = 8)
    sheet.caption("Комментарий")
    val note = sheet.body.put(input("Необязательно", original?.comment.orEmpty(), lines = 4), top = 6)
    val location = if (original == null && kind == Kind.EXPENSE && preferences.expenseLocations)
        ExpenseLocation(this, sheet) else null
    val keepLocation = original?.geotag?.let {
        showGeotag(sheet, it) { sub }
        sheet.body.put(toggle("Сохранить геометку", true), top = 4)
    }
    sheet.action(if (original == null) "Добавить " + kind.singular.lowercase(russian) else "Сохранить") {
        val parsed = parseAmount(amount.value)
        if (parsed == null) {
            amount.invalid("Введите сумму больше нуля")
            return@action
        }
        val model = Entry(original?.id ?: 0L, category, parsed, occurred, sub, note.value, card, products.toList(),
            trip = trip?.read())
        fun save(point: Geotag?) {
            sheet.commit({ saveEntry(model.copy(geotag = point)) }) {
                val target = Period(YearMonth.from(occurred), period.yearMode)
                if (page == Page.HOME && original == null && period.budgetKey != target.budgetKey)
                    selectPeriod(target)
                else refresh(keepScroll = page == Page.HISTORY || page == Page.HOME)
            }
        }
        if (location != null) location.save(::save)
        else save(original?.geotag?.takeIf { keepLocation?.isChecked == true })
    }
    sheet.show()
    if (location != null) {
        locationEditor = location
        location.resume()
    }
}

private fun MainActivity.productEditor(item: Product?, onSave: (Product) -> Unit) {
    val sheet = Sheet(this, if (item == null) "Новый товар" else "Изменить товар")
    sheet.caption("Название")
    val name = sheet.body.put(input("Например, Яблоки", item?.name.orEmpty()), top = 6)
    sheet.caption("Количество")
    val qty = sheet.body.put(input("1", item?.quantity?.exact() ?: "1", true).apply {
        setSelectAllOnFocus(true)
    }, top = 6)
    sheet.caption("Цена за единицу, ₽")
    val price = moneyInput(sheet.body, "Цена", item?.price?.exact().orEmpty()).amount
    val printed = item?.receiptCost?.let {
        sheet.caption("Стоимость по чеку, ₽")
        val total = moneyInput(sheet.body, "По количеству и цене", it.exact()).amount
        sheet.text("Очистите это поле, чтобы рассчитать стоимость по количеству и цене.")
        total
    }
    sheet.action(if (item == null) "Добавить" else "Сохранить") {
        val quantity = parseAmount(qty.value)
        val unitPrice = parseAmount(price.value)
        when {
            name.value.isBlank() -> name.invalid("Введите название")
            quantity == null -> qty.invalid("Количество должно быть больше нуля")
            unitPrice == null -> price.invalid("Цена должна быть больше нуля")
            printed != null && printed.value.isNotBlank() && parseAmount(printed.value) == null ->
                printed.invalid("Укажите положительную стоимость")
            else -> {
                sheet.close()
                onSave(receiptProduct(name.value, quantity, unitPrice, printed?.value?.let(::parseAmount)))
            }
        }
    }
    sheet.show()
}
