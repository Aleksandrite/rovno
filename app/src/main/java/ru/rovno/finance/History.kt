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
    val bar = top.put(row().apply {
        background = shape(field, 15, stroke)
        setPadding(13.dp, 0, 3.dp, 0)
    }, top = 12)
    bar.put(icon(R.drawable.ic_search, muted, 20), 20.dp, 20.dp)
    val search = bar.put(input("Поиск по операциям", historyFilter.query).apply {
        background = null
        contentDescription = "Поиск в истории"
        minimumHeight = 46.dp
        pad(10, 8)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        setSelection(length())
    }, 0, wrap, 1f)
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
            if (results.isAttachedToWindow) showResults(results, data, filter, 0, 0, ::hideKeyboard)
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
            openHistory(HistoryFilter(query = search.text.toString()))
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
            reload(historyFilter.copy(kind = Kind.entries.getOrNull(it - 1)))
        }.apply {
            for(i in 0 until childCount) (getChildAt(i) as TextView).apply {
                maxLines=1
                setAutoSizeTextTypeUniformWithConfiguration(9,14,1,android.util.TypedValue.COMPLEX_UNIT_SP)
            }
        }, top = 10)
    }
    showResults(results, first, historyFilter, firstRow, rowTop, ::hideKeyboard)
}

private fun MainActivity.showResults(results: LinearLayout, first: HistoryPage, filter: HistoryFilter,
                                     firstRow: Int, rowTop: Int, onScroll: () -> Unit) {
    results.removeAllViews()
    val entries = first.entries
    if (entries.isEmpty()) {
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
            this.adapter = adapter
            if (firstRow > 0 || rowTop != 0) setSelectionFromTop(firstRow.coerceAtMost(entries.lastIndex), rowTop)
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
        val cell = convertView?.tag as? EntryCell ?: EntryCell(host, ::activate)
        val entry = entries[position]
        val day = entry.time.toLocalDate()
        val newDay = position == 0 || entries[position - 1].time.toLocalDate() != day
        cell.bind(entry, if (newDay) days.getValue(day) else null)
        return cell.root
    }
}

private class EntryCell(private val host: MainActivity, activate: (SwipeRow?) -> Unit) {
    val root = host.column().apply {
        tag = this@EntryCell
        layoutParams = AbsListView.LayoutParams(fill, wrap)
        pad(0, 4)
    }
    private val header = root.put(host.row().apply { pad(2, 2) })
    private val date = header.put(host.label("", 16, blue, true), wrap)
    private val net = header.put(host.figure("", 16, blue, Gravity.END), 0, wrap, 1f, left = 8)
    private val info = header.put(host.icon(R.drawable.ic_info, blue, 21, 42), 42.dp, 42.dp)
    private var boundTotals: Totals? = null
    private lateinit var entry: Entry

    init {
        header.setOnClickListener { info.performClick() }
        header.isFocusable = false
        info.isFocusable = false
        info.setOnClickListener {
            activate(null)
            val totals = boundTotals ?: return@setOnClickListener
            val details = Sheet(host, date.text.toString())
            fun metric(title: String, value: String, color: Int) {
                val line = details.body.put(host.row().apply { pad(0, 10) })
                line.put(host.label(title, 16, ink, true), wrap)
                line.put(host.figure(value, 18, color, Gravity.END), 0, wrap, 1f, left = 8)
            }
            metric("Доходы", host.amountText(totals.income), green)
            metric("Расходы", host.amountText(totals.expense), coral)
            details.body.divider(4)
            if(totals.transfers.signum()!=0) metric("Переводы",host.amountText(totals.transfers,true),blue)
            metric("Итог дня", host.amountText(totals.balance, true), blue)
            details.show()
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
        // Reserve four text lines at the current font scale, independent of optional fields.
        pad(12, 8)
        layoutParams.height = maxOf(96.dp, host.label("", 15, ink, true).lineHeight +
            3 * host.label("", 13).lineHeight + 30.dp)
    }

    private fun withProducts(show: (Entry) -> Unit) {
        val selected = entry
        host.query({ products(selected.id) }) {
            if (root.isAttachedToWindow && entry.id == selected.id) show(selected.copy(products = it))
        }
    }

    private val symbol = item.put(host.label("", 21, ink, false, Gravity.CENTER), 42.dp, 42.dp)
    private val middle = item.put(host.column(), 0, wrap, 1.4f, left = 10)
    private val title = middle.put(host.label("", 15, ink, true).single())
    private val sub = middle.put(host.label("", 13, blue).single(), top = 3)
    private val direction = middle.put(host.label("", 13, ink).single(), top = 3)
    private val caption = middle.put(host.label("", 13, muted).single(), top = 4)
    private val note = middle.put(host.label("", 13, muted).single(), top = 4)
    private val amount = item.put(host.figure("", 16, ink, Gravity.END), 0, wrap, 1f, left = 6)
    fun bind(entry: Entry, totals: Totals?) {
        if (this::entry.isInitialized && this.entry.id != entry.id) swipe.close(animate = false)
        this.entry = entry
        val category = entry.category
        swipe.readOnly=category.kind.isTransfer
        boundTotals = totals
        header.visibility = if (totals != null) View.VISIBLE else View.GONE
        if (totals != null) {
            date.text = entry.time.toLocalDate().label()
            net.text = host.amountText(totals.balance, true)
            info.contentDescription = "Итоги за " + entry.time.toLocalDate().label().lowercase(russian)
        }
        symbol.showCategory(category, entry.subcategory, host.preferences.storeIcons, false)
        title.text = category.name
        sub.visibility = if (entry.subLabel.isEmpty()) View.GONE else View.VISIBLE
        sub.text = entry.subLabel
        direction.text = entry.trip?.direction
        direction.visibility = if (direction.text.isBlank()) View.GONE else View.VISIBLE
        val fullRoute = direction.visibility == View.VISIBLE && sub.visibility == View.VISIBLE
        caption.text = listOf(entry.time.format(clockFormat), if (fullRoute) entry.comment else "", entry.card)
            .filter { it.isNotEmpty() }.joinToString(" · ")
        note.visibility = if (!fullRoute && entry.comment.isNotBlank()) View.VISIBLE else View.GONE
        note.text = entry.comment
        amount.text = host.amountText(if (category.kind.incoming) entry.amount else -entry.amount, true)
        amount.setTextColor(if(category.kind.isTransfer) blue else category.kind.color)
    }
}

internal fun MainActivity.entryDetails(entry: Entry) {
    val cat = entry.category
    val sheet = Sheet(this, cat.name)
    sheet.heading.showCategory(cat, entry.subcategory, preferences.storeIcons, true)
    val body = sheet.body
    sheet.text(cat.kind.singular + if (cat.archived) " · категория в архиве" else "")
    body.put(figure(entry.amount.rubles(), 32, cat.kind.color), top = 8)
    sheet.text(listOf(entry.card, entry.time.toLocalDate().label(), entry.time.format(clockFormat))
        .filter { it.isNotBlank() }.joinToString(" · "))
    entry.geotag?.let {
        showGeotag(sheet, it) { entry.subcategory }
        body.put(label("Уточнить место",14,blue,true,Gravity.CENTER).apply {
            minimumHeight=42.dp
            tap { adjustPin(sheet,entry) }
        })
    }
    if (entry.subLabel.isNotEmpty()) {
        sheet.caption(if (entry.trip == null) "Подкатегория" else "Транспорт")
        body.put(label(entry.subLabel, 17), top = 4)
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
        sheet.caption("Товары")
        entry.products.forEach {
            body.divider(10)
            val product = it
            val productRow = body.put(row().apply {
                pad(0, 10)
                tap { openPrice(product.name, sheet) }
            })
            productRow.put(productIcon(ProductKind.identify(product.name)), 36.dp, 36.dp)
            val line = productRow.put(column(), 0, wrap, 1f, left = 10)
            line.put(label(product.name, 16, blue, true))
            line.put(label(product.description(), 14, muted), top = 4)
        }
    }
    if (entry.debtId != null) {
        body.put(button("Открыть долг") {
            sheet.close()
            query({ debts(entry.debtId).single() }) { debtDetails(it) }
        }, top = 14)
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
    if(entry.category.kind.isTransfer) return entryDetails(entry)
    val sheet = Sheet(this, "Удалить запись?")
    sheet.text("${entry.category.name} · ${entry.amount.rubles()}")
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
