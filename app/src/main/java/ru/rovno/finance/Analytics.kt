package ru.rovno.finance

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.LinearLayout
import android.widget.TextView
import java.math.RoundingMode
import java.time.YearMonth
import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.ceil

internal fun MainActivity.analytics(report: Report, active: List<YearMonth>, subs: SubcategoryReport): View = header(active.isNotEmpty(), active).apply {
    val maps = row().apply {
        background = FinanceStyle.panel()
        pad(14,12)
        tap {
            mapOpen = true
            mapCategory = statsCategoryId.takeIf { statsBySubcategory && statsKind == Kind.EXPENSE }
            mapSub = statsSubcategory.takeIf { statsBySubcategory && statsKind == Kind.EXPENSE }
            refresh()
        }
    }
    maps.put(icon(R.drawable.ic_location,blue,22),22.dp,22.dp)
    maps.put(label("Карта расходов",16,ink,true),0,wrap,1f,left=10)
    maps.put(icon(R.drawable.ic_next,muted,18),18.dp,18.dp)
    if (active.isEmpty()) {
        put(maps, top=12)
        put(button("Товары") { showEmptyPrices() }, top = 12)
        put(panel().apply {
            pad(20, 32)
            put(label("Пока нет операций", 19, ink, true, Gravity.CENTER))
            put(label("Здесь появятся месяцы с доходами или расходами.", 15, muted, false, Gravity.CENTER), top = 8)
            put(button("К финансам", true) { go(Page.HOME) }, top = 20)
        }, top = 22)
        return@apply
    }
    if (period.yearMode) put(yearTable(report.months), top = 14)
    val caption = if (period.yearMode) "Баланс за год" else "Баланс за месяц"
    put(balancePanel(report.selected, report.selected.balance, caption), top = 14)
    val box = put(panel().apply { pad(16, 16) }, top = 14)
    val content = this
    val breakdown = column()
    lateinit var kinds: View
    fun render() {
        (content.parent as? ScrollView)?.let { scroll ->
            content.minimumHeight = scroll.height + scroll.scrollY
        }
        breakdown.removeAllViews()
        kinds.visibility = if (statsProducts) View.GONE else View.VISIBLE
        if (statsProducts) priceList(breakdown)
        else if (statsBySubcategory) populateSubcategories(breakdown, report, subs, ::render)
        else populateBreakdown(breakdown, report, statsKind)
    }
    val titles = listOf("Категории", "Подкатегории", "Товары")
    val tabFont = label("", 15, ink, true).paint
    val widest = titles.maxOf { tabFont.measureText(it) }
    val tabs = box.put(object : LinearLayout(this@analytics) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = View.MeasureSpec.getSize(widthMeasureSpec)
            // Keep leftover pixels outside the tabs so all three hit areas match exactly.
            val extra = width % titles.size
            setPadding(extra / 2, 0, extra - extra / 2, 0)
            val available = (width / titles.size - 6.dp).coerceAtLeast(1)
            val fit = (available / widest).coerceAtMost(1f)
            val scale = maxOf(fit, minOf(0.8f, 13.dp / tabFont.textSize))
            for (i in 0 until childCount) {
                val title = (getChildAt(i) as LinearLayout).getChildAt(0) as TextView
                title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, tabFont.textSize * scale)
                title.textScaleX = fit / scale
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    })
    tabs.background = shape(FinanceStyle.bar, 16)
    fun selectTab() {
        for (i in 0 until tabs.childCount) {
            val tab = tabs.getChildAt(i) as LinearLayout
            tab.isSelected = i == (if (statsProducts) 2 else if (statsBySubcategory) 1 else 0)
            (tab.getChildAt(0) as TextView).setTextColor(if (tab.isSelected) FinanceStyle.accent else FinanceStyle.secondary)
            tab.background = if (tab.isSelected) shape(0xff393b50.toInt(),14) else null
        }
    }
    titles.forEachIndexed { index, text ->
        val tab = tabs.put(column(), 0, 48.dp, 1f)
        tab.put(label(text, 15, ink, true, Gravity.CENTER).apply { maxLines = 1 }, fill, 0, 1f)
        tab.tap {
            statsProducts = index == 2
            statsBySubcategory = index == 1
            selectTab()
            render()
        }
    }
    selectTab()
    kinds = box.put(segment(Kind.budget.map { it.title }, statsKind.ordinal) {
        statsKind = Kind.budget[it]
        statsCategoryId = null
        statsSubcategory = null
        render()
    }, top = 14)
    box.put(breakdown)
    put(maps, top=12)
    render()
}

private fun MainActivity.populateSubcategories(box: LinearLayout, report: Report, subs: SubcategoryReport,
                                              render: () -> Unit) {
    val kind = statsKind
    val categories = report.categories.filter { it.kind == kind && (it.id in report.amounts || it.id == statsCategoryId) }
        .sortedByDescending { report.amounts[it.id] }
    val parent = categories.firstOrNull { it.id == statsCategoryId }
    val ranked = subs.ranked(kind, parent?.id)
    val names = ranked.map { it.title }.toMutableList()
    val selected = statsSubcategory
    if (selected != null && names.none { it.subKey() == selected.subKey() }) names.add(selected)
    val title = parent?.name ?: "Все категории"
    box.put(picker(title, R.drawable.ic_grid) {
        val labels = listOf("Все категории") + categories.map {
            it.name + if (it.archived) " · архив" else ""
        }
        choose("Категория", labels, categories.indexOfFirst { it.id == parent?.id } + 1,
            leading = { i -> categories.getOrNull(i-1)?.let { FinanceGlass(this,it.icon) } }) { index ->
            statsCategoryId = categories.getOrNull(index - 1)?.id
            statsSubcategory = null
            render()
        }
    }.first, top = 12)
    val subTitle = selected?.ifBlank { "Без подкатегории" } ?: "Все подкатегории"
    box.put(picker(subTitle, R.drawable.ic_filter) {
        val labels = listOf("Все подкатегории") + names.map { it.ifBlank { "Без подкатегории" } }
        choose("Подкатегория", labels, names.indexOfFirst { it.subKey() == selected?.subKey() } + 1) { index ->
            statsSubcategory = names.getOrNull(index - 1)
            render()
        }
    }.first, top = 8)

    val visible = ranked.filter { selected == null || it.title.subKey() == selected.subKey() }
    if (visible.isEmpty()) {
        box.put(label("За этот период нет операций", 15, muted, false, Gravity.CENTER).apply { pad(0, 30) })
        return
    }
    val total = ranked.sumOf { it.amount }
    val summary = box.put(row().apply { background = FinanceStyle.inputBox(); pad(12) }, top = 16)
    summary.put(label(if (selected == null) "Итого" else "По фильтру", 15, muted, true), wrap)
    summary.put(figure(amountText(visible.sumOf { it.amount }), 21, ink, Gravity.END), 0, wrap, 1f, left = 10)
    val byId = categories.associateBy { it.id }
    for ((index, item) in visible.withIndex()) {
        val share = item.amount.divide(total, MathContext.DECIMAL64)
        val percent = share.movePointRight(2).setScale(1, RoundingMode.HALF_UP)
        val percentText = if (percent.signum() == 0) "<0,1" else percent.exact().replace('.', ',')
        box.divider(if (index == 0) 12 else 0)
        val line = box.put(row().apply {
            pad(0, 13)
            tap { openHistory(HistoryFilter(parent, kind, period = period, subcategory = item.title)) }
        })
        val category = byId.getValue(item.categoryId)
        if (item.title.isBlank() && parent == null) {
            line.put(icon(R.drawable.ic_grid, muted, 20, 36, field), 36.dp, 36.dp)
        } else {
            line.put(label("", 18, ink, false, Gravity.CENTER).apply {
                showCategory(category, item.title, preferences.storeIcons, false)
            }, 36.dp, 36.dp)
        }
        val text = line.put(column(), 0, wrap, 1f, left = 10)
        val values = text.put(row())
        values.put(label(item.label, 15, ink, true), 0, wrap, 1.18f)
        values.put(figure(amountText(item.amount), 15, kind.color, Gravity.END), 0, wrap, 1f, left = 6)
        val details = text.put(row(), top = 7)
        val track = details.put(LinearLayout(this).apply {
            background = shape(stroke, 4)
            weightSum = 1f
        }, 0, 6.dp, 1f)
        track.put(View(this).apply { background = shape(FinanceStyle.accent, 4) }, 0, fill, share.toFloat())
        details.put(label("$percentText %", 13, muted, true, Gravity.END), 54.dp, left = 6)
        line.put(icon(R.drawable.ic_next, muted, 16), 16.dp, 16.dp, left = 6)
    }
}

private fun MainActivity.populateBreakdown(box: android.widget.LinearLayout, report: Report, kind: Kind) {
    val items = report.categories.filter { it.kind == kind && it.id in report.amounts }
        .sortedByDescending { report.amounts[it.id] }
    val total = if (kind == Kind.INCOME) report.selected.income else report.selected.expense
    if (items.isEmpty()) {
        box.put(label("За этот период нет операций", 15, muted, false, Gravity.CENTER).apply { pad(0, 30) })
    } else {
        val colors = intArrayOf(FinanceStyle.accent, FinanceStyle.peach, FinanceStyle.mint,
            0xffffc681.toInt(), 0xffc7a6fa.toInt(), 0xff86d5f3.toInt())
        val slices = items.mapIndexed { i, cat ->
            val share = report.amounts.getValue(cat.id).divide(total, MathContext.DECIMAL64)
            Slice(colors[i % colors.size], share.toFloat())
        }
        val summary = box.put(row().apply { pad(0, 8) }, top=10)
        val numbers = summary.put(column(), 0, wrap, 1f)
        numbers.put(label(kind.title, 14, muted))
        numbers.put(figure(amountText(total), 25), top=4)
        val diameter = if (compactEntry) 84.dp else 104.dp
        val chart = summary.put(FrameLayout(this), diameter, diameter, left=6)
        chart.addView(Ring(this, slices), fill, fill)
        chart.addView(figure("100%", 14, ink, Gravity.CENTER), fill, fill)
        for ((i, cat) in items.withIndex()) {
            val value = report.amounts.getValue(cat.id)
            box.divider()
            val item = box.put(row().apply {
                pad(0,11)
                tap { go(Page.HISTORY, cat) }
            })
            item.put(FinanceGlass(this, cat.icon), 39.dp, 39.dp)
            val suffix = if (cat.archived) " · архив" else ""
            val description = item.put(column(), 0, wrap, 1.15f, left=10)
            description.put(label(cat.name + suffix, 15, ink, true))
            val percent = value.divide(total, MathContext.DECIMAL64).movePointRight(2)
                .setScale(1, RoundingMode.HALF_UP)
            val share = if (percent.signum() == 0) "<0,1" else percent.exact().replace('.', ',')
            description.put(label("$share%", 13, slices[i].color), top=3)
            item.put(figure(amountText(value), 15, kind.color, Gravity.END), 0, wrap, 1f, left = 5)
        }
    }
}

private fun MainActivity.yearTable(data: List<Totals>): View {
    val table = panel()
    val scroll = HorizontalScrollView(this).apply {
        isFillViewport = true
        isHorizontalScrollBarEnabled = true
    }
    val content = column()
    val active = data.indices.filter { data[it].income.signum() != 0 || data[it].expense.signum() != 0 }
    val rows = listOf(listOf("Месяц", "Доход", "Расход", "Баланс")) +
        active.map { index ->
            val totals = data[index]
            listOf(months[index], amountText(totals.income), amountText(totals.expense), amountText(totals.balance))
        }
    val paint = label("", 13, ink, true).paint
    val widths = (0..3).map { col ->
        ceil(rows.maxOf { paint.measureText(it[col]) }.toDouble()).toInt() + 16.dp
    }
    rows.forEachIndexed { index, cells ->
        val line = content.put(row().apply {
            if (index == 0) background = shape(field, 16)
            else tap { selectPeriod(Period(period.month.withMonth(active[index - 1] + 1))) }
        })
        cells.forEachIndexed { col, value ->
            val color = when {
                index == 0 -> muted
                col == 1 -> green
                col == 2 -> coral
                else -> ink
            }
            val cell = if (value == HIDDEN_AMOUNT) figure(value, 13, color, Gravity.END)
                else label(value, 13, color, true, if (col == 0) Gravity.START else Gravity.END)
            line.put(cell.apply { pad(7, 12) }, widths[col], wrap, 1f)
        }
        if (index in 1 until rows.lastIndex) content.divider()
    }
    scroll.addView(content, wrap, wrap)
    table.put(scroll)
    return table
}
