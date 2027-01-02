package ru.rovno.finance

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*

fun MainActivity.historyScreen(first: HistoryPage, firstRow: Int = 0, rowTop: Int = 0): View = column().apply {
    isFocusableInTouchMode = true
    val top = put(header())
    val heading = top.getChildAt(0) as LinearLayout
    lateinit var searchBar: LinearLayout
    lateinit var search: EditText
    heading.put(financeButton(R.drawable.ic_search, "Открыть поиск") {
        if (searchBar.visibility == View.VISIBLE) {
            search.text.clear()
            getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(search.windowToken,0)
            searchBar.visibility = View.GONE
        } else {
            searchBar.visibility = View.VISIBLE
            search.requestFocus()
            search.post { getSystemService(InputMethodManager::class.java)?.showSoftInput(search,0) }
        }
    },40.dp,40.dp,left=6)
    heading.put(financeButton(R.drawable.ic_filter, "Фильтр по категории") {
        query({ allCategories() }) { categories ->
            if (!top.isAttachedToWindow) return@query
            val options = categories.map { it.name + " · " + it.kind.singular + if (it.archived) " · архив" else "" }
            val cards = listOf("Все карты","Без карты") + preferences.cards.map { it.label }
            choose("Фильтры", listOf("Все категории") + options + cards,
                categories.indexOfFirst { it.id == (historyFilter.slice ?: historyFilter.category)?.id } + 1,
                leading = { i -> categories.getOrNull(i-1)?.let { FinanceGlass(this@historyScreen,it.icon) } }) { i ->
                if (i <= options.size) {
                    val category = categories.getOrNull(i-1)
                    if (historyFilter.window != null) {
                        val kind = category?.kind?.let { if (it.isTransfer) Kind.TRANSFER else it }
                        openHistory(historyFilter.copy(kind=kind, slice=category, bucket=-1))
                    } else {
                        openHistory(HistoryFilter(category=category, query=historyFilter.query, card=historyFilter.card))
                    }
                } else {
                    val index = i-options.size-1
                    openHistory(historyFilter.copy(card=when(index) { 0 -> null; 1 -> ""; else -> cards[index] },
                        slice=null,bucket=-1))
                }
            }
        }
    }, 40.dp, 40.dp, left=8)
    if (historyFilter.category==null && historyFilter.subcategory==null) {
        val chart = historyFilter.window != null
        heading.put(financeButton(if(chart) R.drawable.ic_history else R.drawable.ic_history_ring,
            if(chart) "За всё время" else "Показать диаграмму") {
            openHistory(historyFilter.copy(window=if(chart) null else defaultHistoryWindow(),slice=null,bucket=-1))
        },40.dp,40.dp,left=6)
    }
    historyFilter.card?.let { card ->
        top.put(button(card.ifBlank { "Без карты" }+"  ×") {
            openHistory(historyFilter.copy(card=null))
        },top=8)
    }
    val bar = top.put(row().apply {
        background = shape(0xff30313b.toInt(), 17, FinanceStyle.border)
        setPadding(14.dp, 8.dp, 5.dp, 6.dp)
    }, top = 12)
    val field = bar.put(column(), 0, wrap, 1f)
    field.put(label("Поиск по операциям", 13, muted))
    searchBar = bar
    bar.visibility = if(historyFilter.query.isBlank()) View.GONE else View.VISIBLE
    search = field.put(input("Название или комментарий", historyFilter.query).apply {
        background = null
        contentDescription = "Поиск в истории"
        minimumHeight = 36.dp
        pad(0, 2)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        setSelection(length())
    })
    val clear = bar.put(icon(R.drawable.ic_close, muted, 20, 44, description = "Очистить поиск").apply {
        tap { search.text.clear() }
        visibility = if (search.length() == 0) View.GONE else View.VISIBLE
    }, 44.dp, 44.dp)
    val results = put(column(), fill, 0, 1f)
    fun hideKeyboard() {
        if (search.hasFocus()) {
            getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(search.windowToken, 0)
            search.clearFocus()
        }
    }
    fun reload(filter: HistoryFilter, delay: Long = 0) {
        filterHistory(filter, delay) { data ->
            if (results.isAttachedToWindow) showResults(results, data, filter, 0, 0, ::hideKeyboard) { reload(it) }
        }
    }
    search.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        override fun afterTextChanged(s: Editable) {
            clear.visibility = if (s.isEmpty()) View.GONE else View.VISIBLE
            reload(historyFilter.copy(query = s.toString()), if (s.isEmpty()) 0L else 150L)
        }
    })
    search.setOnEditorActionListener { _, action, _ ->
        if (action == EditorInfo.IME_ACTION_SEARCH) {
            hideKeyboard()
            reload(historyFilter)
            true
        } else false
    }
    val category = historyFilter.category
    val sub = historyFilter.subcategory
    if (category != null || sub != null) {
        val scope = if (sub != null) listOfNotNull(sub.ifBlank { "Без подкатегории" },
            category?.name ?: historyFilter.kind?.title, historyFilter.period?.title).joinToString(" · ")
            else category!!.name
        top.put(button("$scope   ×") {
            hideKeyboard()
            openHistory(HistoryFilter(query = search.text.toString(),card=historyFilter.card))
        }.apply {
            textSize=14f
            contentDescription="Снять фильтр"
            if(sub==null && category!=null) {
                compoundDrawablePadding=6.dp
                setCompoundDrawablesRelative(requireNotNull(getDrawable(categoryArt(category.icon).drawable)).apply {
                    setBounds(0,0,20.dp,20.dp)
                },null,null,null)
            }
        }, top = 10)
    } else {
        top.put(segment(listOf("Все", "Расходы", "Доходы", "Переводы"), historyFilter.kind?.let { it.ordinal + 1 } ?: 0) {
            reload(historyFilter.copy(kind = Kind.entries.getOrNull(it - 1),slice=null,bucket=-1))
        }.apply {
            for(i in 0 until childCount) (getChildAt(i) as TextView).apply {
                minimumHeight=40.dp
                maxLines=1
                setAutoSizeTextTypeUniformWithConfiguration(9,14,1,android.util.TypedValue.COMPLEX_UNIT_SP)
            }
        }, top = 10)
    }
    showResults(results, first, historyFilter, firstRow, rowTop, ::hideKeyboard) { reload(it) }
}

private fun MainActivity.showResults(results: LinearLayout, first: HistoryPage, filter: HistoryFilter,
                                     firstRow: Int, rowTop: Int, onScroll: () -> Unit, change: (HistoryFilter) -> Unit) {
    val previous = results.tag as? HistoryFilter
    results.tag = filter
    results.removeAllViews()
    val entries = first.entries
    if (entries.isEmpty() && first.chart == null) {
        val empty = results.put(column().apply { gravity = Gravity.CENTER; pad(24, 8) }, fill, fill)
        val filtered = filter.query.isNotBlank() || filter.subcategory != null ||
            filter.category != null || filter.kind != null
        if (filtered) {
            empty.put(label("Ничего не найдено", 19, ink, true, Gravity.CENTER))
            empty.put(label("Измените запрос или фильтр", 14, muted, false, Gravity.CENTER), top = 6)
        } else {
            empty.put(icon(R.drawable.ic_empty, blue, 36, 76, field), 76.dp, 76.dp)
            empty.put(label("Пока нет операций", 20, ink, true, Gravity.CENTER), top = 20)
            empty.put(label("Выберите категорию на экране «Финансы», чтобы добавить запись.", 15, muted,
                false, Gravity.CENTER), top = 8)
            empty.put(button("К финансам", true) { go(Page.HOME) }, top = 20)
        }
    } else {
        val adapter = EntriesAdapter(this, first, filter)
        results.put(ListView(this).apply {
            id = android.R.id.list
            divider = null
            selector = ColorDrawable(Color.TRANSPARENT)
            setItemsCanFocus(true)
            isVerticalScrollBarEnabled = false
            pad(16, 0)
            first.chart?.let { chart ->
                addHeaderView(historyPanel(filter,chart,previous) {
                    if (filter==historyFilter) change(it)
                },null,false)
            }
            this.adapter = adapter
            if (firstRow > 0 || rowTop != 0) setSelectionFromTop(firstRow.coerceAtMost((count-1).coerceAtLeast(0)), rowTop)
            setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScroll(view: AbsListView, first: Int, visible: Int, total: Int) = Unit
                override fun onScrollStateChanged(view: AbsListView, state: Int) {
                    if (state != AbsListView.OnScrollListener.SCROLL_STATE_IDLE) {
                        adapter.activate(null)
                        onScroll.invoke()
                    }
                }
            })
        }, fill, fill)
    }
}

private class EntriesAdapter(
    private val host: MainActivity, first: HistoryPage,
    private val filter: HistoryFilter
) : BaseAdapter() {
    private val entries = first.entries.toMutableList()
    private val days = first.days.toMutableMap()
    private var loading = false
    private var end = entries.size < 60
    private var active: SwipeRow? = null
    fun activate(row: SwipeRow?) {
        if (row !== active) active?.close()
        active = row
    }

    override fun getCount() = entries.size
    override fun getItem(position: Int) = entries[position]
    override fun getItemId(position: Int) = getItem(position).id
    override fun hasStableIds() = true

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        if (!loading && !end && position >= count - 10) {
            loading = true
            val last = entries.last()
            host.query({ filter.read(this, last) }, { loading = false }) {
                loading = false
                if (!parent.isAttachedToWindow || host.historyFilter != filter) return@query
                end = it.entries.size < 60
                days.putAll(it.days)
                entries.addAll(it.entries)
                notifyDataSetChanged()
            }
        }
        val cell = convertView?.tag as? EntryCell ?: EntryCell(host, filter.window != null, ::activate)
        val entry = entries[position]
        val day = entry.time.toLocalDate()
        val newDay = position == 0 || entries[position - 1].time.toLocalDate() != day
        val lastOfDay = entries.getOrNull(position + 1)?.time?.toLocalDate() != day
        cell.bind(entry, if (newDay) days.getValue(day) else null, lastOfDay)
        return cell.root
    }
}

private class EntryCell(private val host: MainActivity, showTotal: Boolean, activate: (SwipeRow?) -> Unit) {
    val root = host.column().apply {
        tag = this@EntryCell
        layoutParams = AbsListView.LayoutParams(fill, wrap)
    }
    private val header = root.put(host.row().apply { pad(1, 2) })
    private val date = header.put(host.label("", 16, ink, true).single(), wrap)
    private val calendar = header.put(host.label("", 16, ink, true).single(), 0, wrap, 1f)
    private val dayAmount = if (showTotal) header.put(host.figure("",14,FinanceStyle.secondary,Gravity.END).apply {
        maxWidth = 116.dp
        single()
    },wrap) else null
    private val info = header.put(host.icon(R.drawable.ic_info, muted, 19, 42), 42.dp, 42.dp)
    private val divider = root.divider().apply { setBackgroundColor(0xff34353f.toInt()) }
    private var boundTotals: Totals? = null
    private lateinit var entry: Entry

    init {
        header.setOnClickListener { info.performClick() }
        header.isFocusable = false
        info.isFocusable = false
        info.setOnClickListener {
            activate(null)
            val totals = boundTotals ?: return@setOnClickListener
            host.daySummary(entry.time.toLocalDate(), totals)
        }
    }
    private val swipe = root.put(SwipeRow(host).apply {
        actions(activate,
            open = { withProducts { host.entryDetails(it) } },
            edit = { withProducts { if(it.category.kind.isTransfer) host.entryDetails(it) else host.entryEditor(it.category, it) } },
            delete = { host.confirmDeletion(entry) }
        )
    })
    private val item = swipe.card.apply {
        pad(14, 10)
        minimumHeight = 66.dp
    }

    private fun withProducts(show: (Entry) -> Unit) {
        val selected = entry
        host.query({ products(selected.id) }) {
            if (root.isAttachedToWindow && entry.id == selected.id) show(selected.copy(products = it))
        }
    }

    private val symbol = item.put(FrameLayout(host), 42.dp, 42.dp)
    private val middle = item.put(host.column(), 0, wrap, 1.4f, left = 10)
    private val title = middle.put(host.label("", 15, ink, true).single())
    private val direction = middle.put(host.label("", 13, ink).single().apply { maxLines = 2 }, top = 3)
    private val caption = middle.put(host.label("", 13, muted).single(), top = 4)
    private val note = middle.put(host.label("", 13, muted).single(), top = 4)
    private val amount = item.put(host.figure("", 16, ink, Gravity.END), 0, wrap, 1f, left = 6)
    fun bind(entry: Entry, totals: Totals?, lastOfDay: Boolean) {
        if (this::entry.isInitialized && this.entry.id != entry.id) swipe.close(animate = false)
        this.entry = entry
        val category = entry.category
        swipe.readOnly=category.kind.isTransfer || entry.purchaseId!=null
        boundTotals = totals
        header.visibility = if (totals != null) View.VISIBLE else View.GONE
        swipe.groupEdges(totals != null, lastOfDay)
        divider.visibility = if (totals == null) View.VISIBLE else View.GONE
        if (totals != null) {
            val day = entry.time.toLocalDate()
            val relative = day.label()
            val recent = relative == "Сегодня" || relative == "Вчера"
            date.text = if (recent) relative else day.historyDate()
            calendar.text = if (recent) " · " + day.historyDate() else ""
            dayAmount?.text = host.amountText(totals.balance,true)
            info.contentDescription = "Итоги за " + relative.lowercase(russian)
        }
        symbol.historyIcon(entry, host.preferences.storeIcons, 42)
        title.text = entry.subLabel.ifBlank { category.name }
        direction.text = entry.trip?.direction
        direction.visibility = if (direction.text.isBlank()) View.GONE else View.VISIBLE
        caption.text = entry.time.format(clockFormat) + " · " + entry.card.ifBlank { "Без карты" }
        note.text = if(entry.received!=null) "За чужой счёт" else entry.comment
        note.visibility = if (note.text.isNotBlank()) View.VISIBLE else View.GONE
        amount.text = if(entry.received!=null) host.amountText(entry.amount)
            else host.amountText(if (category.kind.incoming) entry.amount else -entry.amount, true)
        amount.setTextColor(if(entry.received!=null) muted else if(category.kind.isTransfer) FinanceStyle.accent else category.kind.entryTint)
    }
}

private val shortDay = java.time.format.DateTimeFormatter.ofPattern("d MMMM", russian)
private fun java.time.LocalDate.historyDate() =
    format(shortDay) + if (year == java.time.LocalDate.now().year) "" else " $year"

private fun FrameLayout.historyIcon(entry: Entry, initials: Boolean, size: Int) {
    val cat = entry.category
    if ((getChildAt(0) as? FinanceGlass)?.iconId != cat.icon) {
        removeAllViews()
        addView(FinanceGlass(context,cat.icon),size.dp,size.dp)
    }
    val badge = cat.subIcon(entry.subcategory,initials)
    categoryInitial(badge,size*2/5)
    getChildAt(0).importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    getChildAt(0).contentDescription = null
    contentDescription = if (badge.letter == null) "Значок «${categoryArt(cat.icon).title}»" else cat.name
}

private fun MainActivity.daySummary(day: java.time.LocalDate, totals: Totals) {
    val sheet = Sheet(this, day.historyDate())
    val summary = sheet.body.put(BalancePanel(this, finance=true).apply { pad(18) }, top=8)
    summary.put(label("Итог дня", 14, muted))
    val color = when {
        privacy.hidden || totals.balance.signum()==0 -> ink
        totals.balance.signum()>0 -> green
        else -> coral
    }
    summary.put(figure(amountText(totals.balance,true),32,color).financeFont(760),top=6)
    val metrics = sheet.body.put(panel().apply { pad(16,2) },top=12)
    fun metric(iconId:Int, title:String, value:String, tint:Int) {
        if (metrics.childCount>0) metrics.divider().setBackgroundColor(FinanceStyle.border)
        val line = metrics.put(row().apply { minimumHeight=54.dp })
        line.put(icon(iconId,blue,20),20.dp,20.dp)
        line.put(label(title,15),wrap,left=10)
        line.put(figure(value,16,tint,Gravity.END),0,wrap,1f,left=8)
    }
    metric(R.drawable.ic_in,"Доходы",amountText(totals.income),green)
    metric(R.drawable.ic_out,"Расходы",amountText(totals.expense),coral)
    metric(R.drawable.fin_transfer,"Переводы",amountText(totals.transfers,true),ink)
    sheet.show()
}

internal fun MainActivity.entryDetails(entry: Entry) {
    val cat = entry.category
    val sheet = Sheet(this, cat.name, finance=true)
    val body = sheet.body
    val summary = body.put(BalancePanel(this, finance=true).apply { pad(18) },top=8)
    val line = summary.put(row())
    val values = line.put(column(),0,wrap,1f)
    val caption = entry.subLabel.ifBlank { cat.kind.singular }
    values.put(label(caption + " · " + entry.time.format(clockFormat),14,muted))
    values.put(figure(entry.amount.rubles(),32,if(cat.kind.isTransfer) blue else cat.kind.entryTint).financeFont(760),top=6)
    line.put(FrameLayout(this).apply { historyIcon(entry,preferences.storeIcons,62) },62.dp,62.dp,left=10)
    if (cat.archived) sheet.text("Категория в архиве")
    val details = body.put(panel().apply { pad(16,2) },top=12)
    fun detail(iconId:Int,title:String,value:String) {
        if (details.childCount>0) details.divider().setBackgroundColor(FinanceStyle.border)
        val item = details.put(row().apply { minimumHeight=52.dp; pad(0,8) })
        item.put(icon(iconId,blue,20),20.dp,20.dp)
        item.put(label(title,15),wrap,left=10)
        item.put(label(value,14,ink,true,Gravity.END),0,wrap,1f,left=10)
    }
    detail(R.drawable.ic_card,"Карта",entry.card.ifBlank { "Без карты" })
    detail(R.drawable.ic_history,"Дата",entry.time.toLocalDate().historyDate())
    entry.received?.let { received ->
        sheet.text("За чужой счёт · Не в статистике")
        detail(R.drawable.ic_in,"Получено",amountText(received))
        detail(R.drawable.ic_out,"Потрачено",amountText(entry.amount))
        detail(R.drawable.ic_in,"Остаток",amountText(received-entry.amount,true))
    }
    entry.geotag?.let {
        showGeotag(sheet, it) { entry.subcategory }
        body.put(label("Уточнить место",14,blue,true,Gravity.CENTER).apply {
            minimumHeight=42.dp
            tap { adjustPin(sheet,entry) }
        })
    }
    entry.trip?.direction?.takeIf { it.isNotBlank() }?.let {
        sheet.caption("Направление")
        body.put(label(it, 17), top = 4)
    }
    if (entry.comment.isNotEmpty()) {
        sheet.caption("Комментарий")
        body.put(label(entry.comment, 17), top = 4)
    }
    if (entry.products.isNotEmpty()) {
        body.put(label("Товары",17,ink,true),top=16)
        val products = body.put(panel().apply { pad(14,2) },top=10)
        entry.products.forEach {
            if (products.childCount>0) products.divider().setBackgroundColor(FinanceStyle.border)
            val product = it
            val productRow = products.put(row().apply {
                pad(0, 10)
                tap { openPrice(product.name, sheet) }
            })
            productRow.put(productIcon(product), 36.dp, 36.dp)
            val line = productRow.put(column(), 0, wrap, 1f, left = 10)
            line.put(label(product.name, 15, ink, true))
            val receipt = if (product.receiptCost != null) " · по чеку" else ""
            line.put(label("${product.quantity.exact()} × ${product.price.rubles()}$receipt", 13, muted), top = 4)
            productRow.put(figure(product.cost.rubles(),14,ink,Gravity.END),0,wrap,.65f,left=6)
        }
    }
    if (entry.debtId != null) {
        body.put(button("Открыть долг") {
            sheet.close()
            query({ debts(entry.debtId).single() }) { debtDetails(it) }
        }, top = 14)
    }
    if (entry.purchaseId!=null) {
        sheet.text("Остаток пересчитывается вместе с покупкой. Чтобы изменить сумму, откройте исходную запись.")
        sheet.action("Открыть покупку") {
            query({
                historyCursor(null,null,null,null,1,movementId=entry.purchaseId).use { row ->
                    if(row.moveToFirst()) row.entry().copy(products=products(entry.purchaseId)) else null
                }
            }) { purchase ->
                if(sheet.showing && purchase!=null) { sheet.close(); entryDetails(purchase) }
            }
        }
        sheet.show()
        return
    }
    if(cat.kind.isTransfer) {
        sheet.text("Перевод меняет доступный баланс и не входит в доходы и расходы. Отменить его можно в истории действующей цели.")
        sheet.action("К целям") { sheet.close(); go(Page.GOALS) }
        sheet.show()
        return
    }
    sheet.action("Редактировать") { sheet.close(); entryEditor(cat, entry) }
    body.put(button("Удалить запись", danger = true) { confirmDeletion(entry, sheet) }, top = 10)
    sheet.show()
}

internal fun MainActivity.confirmDeletion(entry: Entry, details: Sheet? = null) {
    if(entry.category.kind.isTransfer || entry.purchaseId!=null) return entryDetails(entry)
    val sheet = Sheet(this, "Удалить запись?")
    sheet.text("${entry.category.name} · ${entry.amount.rubles()}")
    if(entry.changeAmount?.signum()==1) sheet.text("Связанный доход «Остаток от покупки» тоже будет удалён.")
    val line = sheet.body.put(row(), top = 18)
    line.put(button("Нет") { sheet.close() }, 0, wrap, 1f)
    line.put(button("Да", primary = true, danger = true) {
        sheet.commit({ deleteEntry(entry.id) }) {
            details?.close()
            refresh(true)
        }
    }, 0, wrap, 1f, left = 10)
    sheet.show()
}
