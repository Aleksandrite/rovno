package ru.rovno.finance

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
    val funding = if (kind==Kind.EXPENSE) FundingEditor(this, sheet, amount, original?.received) else null
    lateinit var fillReceipt: (ReceiptDetails) -> Unit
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
                row.put(productIcon(item), 38.dp, 38.dp).apply {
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
                    fillReceipt(result.details)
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
    val tripBody = if (kind == Kind.EXPENSE) sheet.body.put(column()) else null
    var trip = if (tripBody != null && (category.isTravel() || original?.trip != null))
        TripEditor(this, tripBody, original?.trip, category.id) else null
    val details = entryGroup(sheet.body)
    var optionsCategory = category
    lateinit var subLabel: TextView
    fun selectSub(value: String) {
        sub = value
        subLabel.text = sub.ifBlank { "Без подкатегории" }
        sheet.entryInitial(optionsCategory.subIcon(sub, preferences.storeIcons))
    }
    subLabel = entryPicker(details, R.drawable.ic_grid, "Подкатегория", sub.ifEmpty { "Без подкатегории" }) {
        pickSub(optionsCategory,sub) { edited,value ->
            optionsCategory=edited
            selectSub(value)
        }
    }
    selectSub(sub)

    lateinit var cardLabel: TextView
    cardLabel = entryPicker(details, R.drawable.ic_card, "Карта", card.ifEmpty { "Без карты" }) {
        pickCard(card) {
            card = it?.label.orEmpty()
            cardLabel.text = card.ifEmpty { "Без карты" }
        }
    }

    val whenRow = entryLine(details, R.drawable.ic_date, "Дата и время")
    val dateLabel = whenRow.put(label(occurred.toLocalDate().label(), entryTextSize,
        align = Gravity.END or Gravity.CENTER_VERTICAL).financeFont(630), 0, wrap, 1f, left = 4)
    whenRow.put(label("·", 15, FinanceStyle.secondary), wrap, left = 5)
    val timeLabel = whenRow.put(label(occurred.format(clockFormat), entryTextSize,
        align = Gravity.CENTER).financeFont(630), wrap, 48.dp, left = 5)
    whenRow.put(icon(R.drawable.ic_next, FinanceStyle.secondary, 16), 16.dp, 16.dp, left = 6)
    whenRow.tap {
        operationTime(occurred) {
            occurred = it
            refreshProducts()
            dateLabel.text = it.toLocalDate().label()
            timeLabel.text = it.format(clockFormat)
        }
    }
    var scannedSub: String? = null
    var scannedTrip: Trip? = null
    fillReceipt = { fields ->
        if (fields.date != null || fields.time != null) {
            occurred = LocalDateTime.of(fields.date ?: occurred.toLocalDate(), fields.time ?: occurred.toLocalTime())
            dateLabel.text = occurred.toLocalDate().label()
            timeLabel.text = occurred.format(clockFormat)
        }
        if (sub.isBlank() || sub == scannedSub) {
            val store = fields.store.orEmpty()
            scannedSub = optionsCategory.subcategories.firstOrNull { it.key() == store.key() } ?: store
            selectSub(scannedSub.orEmpty())
        }
        if (fields.trip != null && tripBody != null) {
            if (trip == null) trip = TripEditor(this, tripBody, null, category.id)
            trip?.fill(fields.trip)
            scannedTrip = fields.trip
        } else if (scannedTrip != null && trip?.read() == scannedTrip) {
            trip?.fill(Trip("", "", ""))
            scannedTrip = null
            if (!category.isTravel()) {
                tripBody?.removeAllViews()
                trip = null
            }
        }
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
        val received = if (funding?.enabled==true) funding.read(parsed) ?: return@financeAction else null
        val model = Entry(original?.id ?: 0L, category, parsed, occurred, sub, note.value, card, products.toList(),
            trip = trip?.read(), received = received)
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

internal fun MainActivity.productEditor(item: Product?, maximum: java.math.BigDecimal? = null, onSave: (Product) -> Unit) {
    val sheet = Sheet(this, if (item == null) "Новый товар" else "Изменить товар", finance = true)
    var manual = item?.iconId
    val summary = sheet.body.put(BalancePanel(this, finance = true).apply {
        waveColor = tint(FinanceStyle.peach, 32)
        pad(15, 14)
    }, top = 12)
    val line = summary.put(row())
    val art = line.put(column().apply { gravity = Gravity.CENTER }, 62.dp, 62.dp)
    val info = line.put(column(), 0, wrap, 1f, left = 14)
    info.put(label("Стоимость", 14, FinanceStyle.secondary).financeFont(550))
    val total = info.put(figure("0 ₽", 29, FinanceStyle.peach).financeFont(720))
    val selector = summary.put(row().apply {
        minimumHeight = 46.dp
        background = FinanceStyle.inputBox()
        pad(12, 4)
        contentDescription = "Выбрать значок товара"
    }, top = 12)
    selector.put(icon(R.drawable.ic_grid, FinanceStyle.accent, 19), 19.dp, 19.dp)
    val mode = selector.put(label("", 14, FinanceStyle.accent).financeFont(640), 0, wrap, 1f, left = 9)
    selector.put(icon(R.drawable.ic_edit, FinanceStyle.accent, 18), 18.dp, 18.dp)

    fun caption(value: String) = sheet.body.put(label(value, 14, FinanceStyle.secondary).financeFont(), top = 14)
    caption("Название")
    val name = sheet.body.put(input("Например, Яблоки", item?.name.orEmpty()).financeFont().apply {
        background = FinanceStyle.inputBox()
    }, top = 6)
    fun updateIcon() {
        val automatic = ProductKind.identify(name.value)
        val id = manual ?: financeArt.entries.firstOrNull { it.value.drawable == automatic.icon }?.key
        art.removeAllViews()
        if (id != null) art.put(FinanceGlass(this, id), 60.dp, 60.dp)
        else art.put(productIcon(automatic), 56.dp, 56.dp)
        mode.text = if (manual == null) "Значок по названию" else "Значок · " + categoryArt(manual.orEmpty()).title
    }
    fun chooseIcon() {
        pickCategoryIcon(manual, automatic = { manual = null; updateIcon() }) {
            manual = it
            updateIcon()
        }
    }
    art.tap(::chooseIcon)
    selector.tap(::chooseIcon)
    name.watch { if (manual == null) updateIcon() }
    updateIcon()
    caption("Количество")
    val qty = sheet.body.put(input("1", item?.quantity?.exact() ?: "1", true).financeFont().apply {
        background = FinanceStyle.inputBox()
        setSelectAllOnFocus(true)
    }, top = 6)
    caption("Цена за единицу, ₽")
    val price = moneyInput(sheet.body, "Цена", item?.price?.exact().orEmpty(), finance = true).amount
    val printed = item?.receiptCost?.let {
        caption("Стоимость по чеку, ₽")
        val field = moneyInput(sheet.body, "По количеству и цене", it.exact(), finance = true).amount
        sheet.text("Очистите это поле, чтобы рассчитать стоимость по количеству и цене.")
        field
    }
    fun updateTotal() {
        val count = parseAmount(qty.value)
        val unit = parseAmount(price.value)
        val sum = if (printed != null && printed.value.isNotBlank()) parseAmount(printed.value)
            else if (count != null && unit != null) count * unit else null
        total.text = sum?.rubles() ?: "0 ₽"
    }
    listOfNotNull(qty, price, printed).forEach { it.watch(::updateTotal) }
    updateTotal()
    sheet.financeAction(if (item == null) "Добавить" else "Сохранить") {
        val quantity = parseAmount(qty.value)
        val unitPrice = parseAmount(price.value)
        when {
            name.value.isBlank() -> name.invalid("Введите название")
            quantity == null -> qty.invalid("Количество должно быть больше нуля")
            unitPrice == null -> price.invalid("Цена должна быть больше нуля")
            maximum != null && quantity * unitPrice > maximum -> price.invalid("Осталось распределить ${maximum.rubles()}")
            printed != null && printed.value.isNotBlank() && parseAmount(printed.value) == null ->
                printed.invalid("Укажите положительную стоимость")
            else -> {
                sheet.close()
                onSave(receiptProduct(name.value, quantity, unitPrice, printed?.value?.let(::parseAmount)).copy(iconId = manual))
            }
        }
    }
    sheet.show()
}
