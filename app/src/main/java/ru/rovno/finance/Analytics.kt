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
    val maps = put(row().apply {
        background = shape(field,16,stroke)
        pad(14,12)
        tap {
            mapOpen = true
            mapCategory = statsCategoryId.takeIf { statsBySubcategory && statsKind == Kind.EXPENSE }
            mapSub = statsSubcategory.takeIf { statsBySubcategory && statsKind == Kind.EXPENSE }
            refresh()
        }
    }, top=12)
    maps.put(icon(R.drawable.ic_location,blue,22),22.dp,22.dp)
    maps.put(label("Карта расходов",16,ink,true),0,wrap,1f,left=10)
    maps.put(icon(R.drawable.ic_next,muted,18),18.dp,18.dp)
    if (active.isEmpty()) {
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
    fun selectTab() {
        for (i in 0 until tabs.childCount) {
            val tab = tabs.getChildAt(i) as LinearLayout
            tab.isSelected = i == (if (statsProducts) 2 else if (statsBySubcategory) 1 else 0)
            (tab.getChildAt(0) as TextView).setTextColor(if (tab.isSelected) blue else muted)
            tab.getChildAt(1).background = shape(if (tab.isSelected) blue else stroke, 2)
        }
    }
    titles.forEachIndexed { index, text ->
        val tab = tabs.put(column(), 0, 48.dp, 1f)
        tab.put(label(text, 15, ink, true, Gravity.CENTER).apply { maxLines = 1 }, fill, 0, 1f)
        tab.put(View(this@analytics), fill, 3.dp, top = 4)
        tab.tap {
            statsProducts = index == 2
            statsBySubcategory = index == 1
            selectTab()
            render()
        }
    }
    selectTab()
    kinds = box.put(segment(Kind.entries.map { it.title }, statsKind.ordinal) {
        statsKind = Kind.entries[it]
        statsCategoryId = null
        statsSubcategory = null
        render()
    }, top = 14)
    box.put(breakdown)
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
            "${it.icon}  ${it.name}" + if (it.archived) " · архив" else ""
        }
        choose("Категория", labels, categories.indexOfFirst { it.id == parent?.id } + 1) { index ->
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
    val summary = box.put(row(), top = 20)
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
        track.put(View(this).apply { background = shape(blue, 4) }, 0, fill, share.toFloat())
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
        val chart = box.put(FrameLayout(this), fill, 246.dp, top = 12, align = Gravity.CENTER_HORIZONTAL)
        val slices = items.mapIndexed { i, cat ->
            // Floating point is restricted to the geometry of the chart.
            val share = report.amounts.getValue(cat.id).divide(total, MathContext.DECIMAL64)
            val color = if (bankTheme && kind == Kind.INCOME && i < 3)
                intArrayOf(0xff51c5dd.toInt(), 0xff57d6ba.toInt(), 0xff8be4d1.toInt())[i]
            else palette[i % palette.size]
            Slice(color, share.toFloat(), cat.icon)
        }
        chart.addView(Ring(this, slices), fill, fill)
        val center = column().apply {
            gravity = Gravity.CENTER
            put(label(kind.title, 14, muted, false, Gravity.CENTER))
            put(figure(amountText(total), 19, ink, Gravity.CENTER), top = 5)
        }
        chart.addView(center, FrameLayout.LayoutParams(110.dp, wrap, Gravity.CENTER))
        for ((i, cat) in items.withIndex()) {
            val value = report.amounts.getValue(cat.id)
            if (!bankTheme) box.divider(if (i == 0) 20 else 0)
            val item = box.put(row().apply {
                if (bankTheme) {
                    background = shape(tint(slices[i].color, 26), 24)
                    setPadding(6.dp, 6.dp, 14.dp, 6.dp)
                } else pad(2, 14)
                tap { go(Page.HISTORY, cat) }
            }, top = if (bankTheme) 8 else 0)
            if (bankTheme) item.put(categoryBadge(slices[i]), 32.dp, 32.dp)
            else {
                item.put(View(this).apply { background = shape(slices[i].color, 6) }, 10.dp, 10.dp)
                item.put(label(cat.icon, 20), wrap, left = 10)
            }
            val suffix = if (cat.archived) " · архив" else ""
            item.put(label(cat.name + suffix, 15, ink, true), 0, wrap, 1.15f, left = 8)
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
