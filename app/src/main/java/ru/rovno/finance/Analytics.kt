package ru.rovno.finance

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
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
    fun render() {
        (content.parent as? ScrollView)?.let { scroll ->
            content.minimumHeight = scroll.height + scroll.scrollY
        }
        breakdown.removeAllViews()
        if (statsBySubcategory) populateSubcategories(breakdown, report, subs, ::render)
        else populateBreakdown(breakdown, report, statsKind)
    }
    val tabs = box.put(row())
    fun selectTab() {
        for (i in 0 until tabs.childCount) {
            val tab = tabs.getChildAt(i) as LinearLayout
            tab.isSelected = (i == 1) == statsBySubcategory
            (tab.getChildAt(0) as TextView).setTextColor(if (tab.isSelected) blue else muted)
            tab.getChildAt(1).background = shape(if (tab.isSelected) blue else stroke, 2)
        }
    }
    listOf("По категориям", "По подкатегориям").forEachIndexed { index, text ->
        val tab = tabs.put(column(), 0, wrap, 1f)
        tab.put(figure(text, 16, ink, Gravity.CENTER), fill, 36.dp)
        tab.put(View(this@analytics), fill, 3.dp, top = 4)
        tab.tap {
            statsBySubcategory = index == 1
            selectTab()
            render()
        }
    }
    selectTab()
    box.put(segment(Kind.entries.map { it.title }, statsKind.ordinal) {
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
    summary.put(figure(visible.sumOf { it.amount }.rubles(), 21, ink, Gravity.END), 0, wrap, 1f, left = 10)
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
        values.put(figure(item.amount.rubles(), 15, kind.color, Gravity.END), 0, wrap, 1f, left = 6)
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
        val chart = box.put(FrameLayout(this), 188.dp, 188.dp, top = 22, align = Gravity.CENTER_HORIZONTAL)
        val slices = items.mapIndexed { i, cat ->
            // Floating point is restricted to the geometry of the chart.
            val share = report.amounts.getValue(cat.id).divide(total, MathContext.DECIMAL64)
            palette[i % palette.size] to share.toFloat()
        }
        chart.addView(Ring(this, slices), fill, fill)
        val center = column().apply {
            gravity = Gravity.CENTER
            put(label(kind.title, 14, muted, false, Gravity.CENTER))
            put(figure(total.rubles(), 19, ink, Gravity.CENTER), top = 5)
        }
        chart.addView(center, FrameLayout.LayoutParams(134.dp, wrap, Gravity.CENTER))
        for ((i, cat) in items.withIndex()) {
            val value = report.amounts.getValue(cat.id)
            box.divider(if (i == 0) 20 else 0)
            val item = box.put(row().apply {
                pad(2, 14)
                tap { go(Page.HISTORY, cat) }
            })
            item.put(View(this).apply { background = shape(slices[i].first, 6) }, 10.dp, 10.dp)
            item.put(label(cat.icon, 20), wrap, left = 10)
            val suffix = if (cat.archived) " · архив" else ""
            item.put(label(cat.name + suffix, 15, ink, true), 0, wrap, 1.15f, left = 8)
            item.put(figure(value.rubles(), 15, kind.color, Gravity.END), 0, wrap, 1f, left = 5)
        }
    }
}

private class Ring @JvmOverloads constructor(context: Context, slices: List<Pair<Int, Float>> = emptyList()) : View(context) {
    private val bounds = RectF()
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 17.dp.toFloat()
        style = Paint.Style.STROKE
    }
    private val arcs = slices.map { (color, fraction) -> color to fraction * 360f }
    override fun onDraw(canvas: Canvas) {
        val r = brush.strokeWidth / 2f + 1
        bounds.set(r, r, width - r, height - r)
        var start = -90f
        for ((color, arc) in arcs) {
            brush.color = color
            val gap = if (arcs.size == 1) 0f else minOf(2.2f, arc / 3)
            canvas.drawArc(bounds, start + gap / 2, arc - gap, false, brush)
            start += arc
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
            listOf(months[index], totals.income.rubles(), totals.expense.rubles(), totals.balance.rubles())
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
            line.put(label(value, 13, color, true, if (col == 0) Gravity.START else Gravity.END)
                .apply { pad(7, 12) }, widths[col], wrap, 1f)
        }
        if (index in 1 until rows.lastIndex) content.divider()
    }
    scroll.addView(content, wrap, wrap)
    table.put(scroll)
    return table
}
