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
    val sheet = entrySheet(category, original != null)
    var occurred = original?.time ?: LocalDateTime.now().withNano(0)
    var card = original?.card ?: preferences.defaultCard?.label.orEmpty()
    var sub = original?.subcategory.orEmpty()
    val products = original?.products?.toMutableList() ?: mutableListOf()

    val money = EntryAmount(this, sheet, category, original?.amount?.exact().orEmpty())
    val amount = money.amount
    var refreshProducts: () -> Unit = {}
    if (kind == Kind.EXPENSE || products.isNotEmpty()) {
        val tools = sheet.body.put(row(), top = 12)
        val count = tools.put(label("", 16).financeFont(690), 0, wrap, 1f)
        val scan = tools.put(entryTool("Сканировать чек", R.drawable.ic_scan), 0, wrap, 1.08f)
        val add = tools.put(entryTool("Добавить товар", R.drawable.ic_add), 0, wrap, 1f, left = 8)
        val addBackground = add.background
        val lines = entryGroup(sheet.body, top = 6)
        var lastManual = if (products.isEmpty()) amount.value else ""
        fun renderProducts() {
            val hasItems = products.isNotEmpty()
            count.visibility = if (hasItems) View.VISIBLE else View.GONE
            count.text = "Товары  ·  ${products.size}"
            scan.visibility = if (!hasItems && kind == Kind.EXPENSE) View.VISIBLE else View.GONE
            add.visibility = if (category.isStore() || hasItems) View.VISIBLE else View.GONE
            add.background = if (hasItems) null else addBackground
            tools.visibility = if (kind == Kind.EXPENSE || hasItems) View.VISIBLE else View.GONE
            lines.visibility = count.visibility
            val wasManual = amount.isEnabled
            if (hasItems && wasManual) lastManual = amount.value
            money.showTotal(hasItems, kind == Kind.EXPENSE)
            if (hasItems) {
                amount.setText(products.sumOf { it.cost }.exact())
                amount.error = null
            } else if (!wasManual) {
                amount.setText(lastManual)
                amount.setSelection(amount.length())
            }
            lines.removeAllViews()
            val hints = mutableListOf<TextView>()
            products.forEachIndexed { index, item ->
                if (index > 0) lines.divider().setBackgroundColor(FinanceStyle.border)
                val row = lines.put(row().apply { minimumHeight = 60.dp })
                row.put(productIcon(ProductKind.identify(item.name)), 38.dp, 38.dp).apply {
                    background = shape(0x18ffffff, 10, 0x26ffffff)
                    pad(5)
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
                details.put(label(item.name, 15).financeFont(620))
                val info = "${item.quantity.exact()} × ${item.price.rubles()}" +
                    if (item.receiptCost != null) " · по чеку" else ""
                details.put(label(info, 13, FinanceStyle.secondary).financeFont(540), top = 3)
                hints.add(details.put(label("", 13).apply { visibility = View.GONE }, top = 4))
                row.put(figure(item.cost.rubles(), 15, ink, Gravity.END).financeFont(660),
                    0, wrap, 0.7f, left = 5)
                row.put(icon(R.drawable.ic_close, FinanceStyle.secondary, 17, 40,
                    description = "Убрать ${item.name}"), 40.dp, 44.dp).tap {
                    products.removeAt(index)
                    renderProducts()
                }
            }
            priceHints(products.toList(), hints, original?.id ?: 0L, occurred)
        }
        fun scanReceipt() {
            amount.clearFocus()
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
        }
        if (kind == Kind.EXPENSE) {
            scan.tap(::scanReceipt)
            money.rescan.tap(::scanReceipt)
        }
        add.tap {
            productEditor(null) {
                products.add(it)
                renderProducts()
            }
        }
        refreshProducts = ::renderProducts
        renderProducts()
    }
    val trip = if (category.isTravel() || original?.trip != null) TripEditor(this, sheet.body, original?.trip) else null
    val details = entryGroup(sheet.body)
    lateinit var subLabel: TextView
    fun selectSub(value: String) {
        sub = value
        subLabel.text = sub.ifBlank { "Без подкатегории" }
        sheet.entryInitial(category.initial(sub, preferences.storeIcons))
    }
    var optionsCategory = category
    subLabel = entryPicker(details, R.drawable.ic_grid, "Подкатегория", sub.ifEmpty { "Без подкатегории" }) {
        pickSub(optionsCategory,sub) { edited,value ->
            optionsCategory=edited
            selectSub(value)
        }
    }
    selectSub(sub)

    lateinit var cardLabel: TextView
    val cardOptions = preferences.cards.map { it.label }.toMutableList()
    cardLabel = entryPicker(details, R.drawable.ic_card, "Карта", card.ifEmpty { "Без карты" }) {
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

    val whenRow = entryLine(details, R.drawable.ic_date, "Дата и время")
    val dateLabel = whenRow.put(label(occurred.toLocalDate().label(), entryTextSize,
        align = Gravity.END or Gravity.CENTER_VERTICAL).financeFont(630), 0, wrap, 1f, left = 4)
    whenRow.tap {
        DatePickerDialog(this, { _, y, m, d ->
            occurred = LocalDateTime.of(java.time.LocalDate.of(y, m + 1, d), occurred.toLocalTime())
            refreshProducts()
            dateLabel.text = occurred.toLocalDate().label()
        }, occurred.year, occurred.monthValue - 1, occurred.dayOfMonth).also { showPicker(it) }
    }
    whenRow.put(label("·", 15, FinanceStyle.secondary), wrap, left = 5)
    val timeLabel = whenRow.put(label(occurred.format(clockFormat), entryTextSize,
        align = Gravity.CENTER).financeFont(630), wrap, 48.dp, left = 5)
    whenRow.put(icon(R.drawable.ic_next, FinanceStyle.secondary, 16), 16.dp, 16.dp, left = 6)
    timeLabel.tap {
        TimePickerDialog(this, { _, hour, minute ->
            occurred = occurred.withHour(hour).withMinute(minute).withSecond(0)
            refreshProducts()
            timeLabel.text = occurred.format(clockFormat)
        }, occurred.hour, occurred.minute, true).also { showPicker(it) }
    }
    val location = if (original == null && kind == Kind.EXPENSE && preferences.expenseLocations)
        ExpenseLocation(this, sheet, details) else null
    val keepLocation = original?.geotag?.let {
        showGeotag(sheet, it) { sub }
        sheet.body.put(financeSwitch("Сохранить геометку", true), top = 4)
    }
    val note = entryComment(sheet.body, original?.comment.orEmpty())
    val action = if (original == null) "Добавить " + kind.singular.lowercase(russian) else "Сохранить"
    sheet.financeAction(action, money.keypad) {
        val parsed = parseAmount(amount.value)
        if (parsed == null) {
            amount.invalid("Введите сумму больше нуля")
            return@financeAction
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
