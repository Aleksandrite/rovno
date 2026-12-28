package ru.rovno.finance

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import java.math.BigDecimal
import java.time.YearMonth

fun MainActivity.header(withPeriod: Boolean = false, active: List<YearMonth>? = null): LinearLayout = column().apply {
    setPadding(16.dp, 18.dp, 16.dp, 12.dp)
    val title = put(row())
    if (mapOpen && page == Page.STATS) {
        title.put(roundButton(R.drawable.ic_back,"К аналитике",{ go(Page.STATS) }),40.dp,40.dp)
        title.put(figure("Карта расходов",20),0,wrap,1f,left=8)
    } else title.put(label(page.title, 28, ink, true), 0, wrap, 1f)
    if (page == Page.HISTORY || page == Page.DEBTS || page == Page.GOALS || mapOpen)
        title.put(privacy.eye(), 40.dp, 40.dp, left = 6)
    if (withPeriod) {
        title.put(segment(listOf("Месяц", "Год"), if (period.yearMode) 1 else 0) {
            selectPeriod(period.copy(yearMode = it == 1))
        }, 142.dp)
        val picker = put(row(), top = 14)
        val choices = if (period.yearMode) active?.distinctBy { it.year } else active
        val index = choices?.indexOfFirst { if (period.yearMode) it.year == period.month.year else it == period.month }
        fun arrow(direction: Int, res: Int, title: String) {
            val next = if (index == null) period.shift(direction.toLong())
                else choices?.getOrNull(index + direction)?.let { period.copy(month = it) }
            val icon = roundButton(res, title, { if (next != null) selectPeriod(next) }, ink)
            if (next == null) { icon.isEnabled = false; icon.alpha = 0.3f }
            picker.put(icon, 40.dp, 40.dp)
        }
        arrow(-1, R.drawable.ic_back, "Назад")
        val middle = picker.put(row().apply {
            gravity = Gravity.CENTER
            tap {
                if (choices == null) periodSheet()
                else {
                    val options = choices.reversed().map { period.copy(month = it) }
                    choose("Выбор периода", options.map { it.title },
                        options.indexOfFirst { it.title == period.title }) { selectPeriod(options[it]) }
                }
            }
        }, 0, 44.dp, 1f)
        middle.put(label(period.title, 18, ink, true, Gravity.CENTER), wrap)
        middle.put(icon(R.drawable.ic_down, muted, 18), 18.dp, 18.dp, left = 5)
        arrow(1, R.drawable.ic_next, "Вперёд")
    }
}

private fun MainActivity.periodSheet() {
    val sheet = Sheet(this, "Выбор периода")
    var year = period.month.year
    val row = sheet.body.put(row(), top = 14)
    val title = label(year.toString(), 22, ink, true, Gravity.CENTER)
    fun shift(by: Int) {
        year = (year + by).coerceIn(1000, 9999)
        title.text = String.format(russian, "%d", year)
    }
    row.put(roundButton(R.drawable.ic_back, "Предыдущий год", { shift(-1) }), 40.dp, 40.dp)
    row.put(title, 0, wrap, 1f)
    row.put(roundButton(R.drawable.ic_next, "Следующий год", { shift(1) }), 40.dp, 40.dp)
    if (period.yearMode) {
        sheet.body.put(button("Выбрать год", true) {
            sheet.close()
            selectPeriod(period.copy(month = period.month.withYear(year)))
        }, top = 20)
    } else {
        for (i in 0..3) {
            val line = sheet.body.put(row(), top = 10)
            for (j in 1..3) {
                val m = i * 3 + j
                line.put(button(months[m - 1], m == period.month.monthValue) {
                    sheet.close()
                    selectPeriod(Period(YearMonth.of(year, m)))
                }.apply { textSize = 14f; pad(2, 8) }, 0, wrap, 1f, left = if (j == 1) 0 else 6)
            }
        }
    }
    sheet.body.put(button(if (period.yearMode) "Текущий год" else "Текущий месяц") {
        sheet.close()
        selectPeriod(Period(yearMode = period.yearMode))
    }, top = 12)
    sheet.show()
}

private const val BANK_CARD_STYLES=false

fun MainActivity.balancePanel(totals: Totals, amount: BigDecimal, caption: String, card: Card? = null): View {
    val look = if(!BANK_CARD_STYLES) BalanceStyle.GRAPHITE else when (card?.bank?.let(::bankLogo)) {
        R.drawable.bank_tbank -> BalanceStyle.BLACK
        R.drawable.bank_sber -> BalanceStyle.SILVER
        else -> BalanceStyle.GRAPHITE
    }
    return BalancePanel(this, look).apply {
        val graphite=look==BalanceStyle.GRAPHITE
        if(graphite) pad(16,16) else pad(18,17)
        val top = put(row().apply { minimumHeight = 40.dp })
        val foreground = if(graphite) ink else android.graphics.Color.WHITE
        val rule = tint(foreground,if(graphite) 24 else 51)
        if (page == Page.HOME) top.put(roundButton(R.drawable.ic_history, "История", { go(Page.HISTORY) }, foreground, tint(foreground, 28)), 40.dp, 40.dp)
        top.put(figure(caption, 15, foreground, if(graphite && page==Page.HOME) Gravity.CENTER else Gravity.START).apply { maxLines = 1 },
            0, wrap, 1f, left = if (page == Page.HOME) 8 else 0)
        top.put(privacy.eye(foreground), 40.dp, 40.dp, left = 5)
        val value = put(row(), top = 8)
        value.minimumHeight = label("", 35, foreground, true).lineHeight
        value.put(figure(amountText(amount), if(graphite) 32 else 35,foreground).apply { maxLines = 1 }, 0, wrap, 1f)
        if (!privacy.hidden && !card?.digits.isNullOrEmpty()) {
            value.put(label((if(graphite) "•••• " else "•• ")+card!!.digits.takeLast(4), if(graphite) 14 else 15, foreground).apply {
                letterSpacing = 0.06f
            }, wrap, left = 8)
        }
        put(View(context).apply { setBackgroundColor(rule) },fill,1.dp,top=if(graphite) 16 else 18)
        val split = put(row(), top = 16)
        fun metric(kind: Kind, subtotal: BigDecimal) {
            val box = split.put(column(), 0, wrap, 1f)
            val heading = box.put(row())
            val incoming = kind == Kind.INCOME
            val color = if(graphite) kind.color else if(incoming) 0xff36e777.toInt() else foreground
            heading.put(icon(if (incoming) R.drawable.ic_in else R.drawable.ic_out,
                color, 16, 24, tint(color, 35)), 24.dp, 24.dp)
            heading.put(label(kind.title, 14, foreground), wrap, left = 7)
            box.put(figure(amountText(subtotal), if(graphite) 19 else 18,foreground).single(), top = 5)
        }
        metric(Kind.INCOME, totals.income)
        split.put(View(context).apply { setBackgroundColor(rule) }, 1.dp, 40.dp)
        split.put(View(context), 18.dp, 1.dp)
        metric(Kind.EXPENSE, totals.expense)
    }
}

internal fun MainActivity.home(report: Report, rules: List<Schedule>, forecast:Forecast?): View = header(true).apply {
    val pageContent = this
    val caption = if (period.yearMode) "Баланс на конец года" else "Баланс на конец месяца"
    val balance=report.closing.balance
    val card=balancePanel(report.selected,balance,caption,preferences.defaultCard)
    clipToPadding=false
    val level=decoration(balance,showDecor,privacy.hidden)
    if(level>=Decoration.COINS) background=FinancePattern(this,level)
    val frame=put(BalanceFrame(context,card,level))
    (frame.layoutParams as LinearLayout.LayoutParams).setMargins(-14.dp,0,-14.dp,-12.dp)
    val cards=FinanceCards(this@home)
    val visible=cards.visible(forecast!=null)
    val arrangement=cards.group(visible)
    for (block in visible) {
        if(block==FinanceCard.GUIDE) {
            val guide=requireNotNull(forecast)
            cards.bind(arrangement,block,put(forecastPanel(guide),top=14),defaultTitle=guide.guideTitle(privacy.hidden))
            continue
        }
        if(block==FinanceCard.SCHEDULE) {
            cards.bind(arrangement,block,put(schedulePanel(rules),top=14))
            continue
        }
        val kind=requireNotNull(block.kind)
        val group = put(panel().apply { pad(9, 12) }, top = 14)
        val section = group.put(row().apply { pad(5, 0) })
        val fold = section.put(row().apply {
            minimumHeight = 42.dp
        }, 0, wrap, 1f)
        cards.bind(arrangement,block,group,fold)
        fold.put(label(cards.title(block),20,ink,true).apply {
            maxWidth=(resources.configuration.screenWidthDp-168).coerceAtLeast(100).dp
            single()
        },wrap,left=4)
        val arrow = fold.put(icon(R.drawable.ic_down, muted, 20),20.dp,20.dp,left=4)
        section.put(roundButton(R.drawable.ic_add, "Добавить категорию • ${kind.title}",
            { categoryEditor(kind) }), 40.dp, 40.dp)
        val grid=group.put(CategoryGrid(context,arrow,kind !in collapsed))
        fold.tap {
            // Keep the header under the finger when the last rows disappear.
            (pageContent.parent as? View)?.let { container ->
                val scroll = container.parent as? android.widget.ScrollView ?: return@let
                container.minimumHeight = scroll.height + scroll.scrollY
            }
            if (!collapsed.add(kind)) collapsed.remove(kind)
            grid.setExpanded(kind !in collapsed)
        }

        val categories = report.categories.filter { it.kind == kind && !it.archived }
        val count = if (resources.configuration.screenWidthDp < 350 || resources.configuration.fontScale > 1.18f) 3 else 4
        if (categories.isEmpty()) {
            grid.put(button("Новая категория") { categoryEditor(kind) }, top = 12)
        }
        val order=TileGroup(this@home,if(kind==Kind.EXPENSE) TileSection.EXPENSE else TileSection.INCOME,
            categories.map { TileName(it.id,it.name) })
        val hasPlans = categories.any { (report.plans[it.id]?.signum() ?: 0) > 0 }
        categories.chunked(count).forEach { line ->
            val cells = grid.put(row().apply { gravity = Gravity.TOP; clipChildren=false }, top = 8)
            for (index in 0 until count) {
                val cat = line.getOrNull(index)
                if (cat == null) {
                    cells.put(View(context), 0, 1, 1f)
                    continue
                }
                val value = report.amounts[cat.id] ?: BigDecimal.ZERO
                val plan = report.plans[cat.id] ?: BigDecimal.ZERO
                val planLabel = plan.takeIf { it.signum() > 0 }?.let { amountText(it) }
                val color = when {
                    value.signum() == 0 -> muted
                    plan.signum() == 0 -> kind.color
                    kind == Kind.EXPENSE -> if (value > plan) coral else green
                    else -> if (value >= plan) green else blue
                }
                val cell = cells.put(column().apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    pad(2, 6)
                    contentDescription = "${cat.name}, ${amountText(value)}" +
                        (planLabel?.let { ", ${kind.planLabel} — $it" } ?: "")
                    tap { entryEditor(cat) }
                }, 0, wrap, 1f, align = Gravity.TOP)
                order.bind(cell,cat.id) { categoryActions(cat,plan) }
                cell.put(label(cat.name, 13, ink, true, Gravity.CENTER).single().apply {
                    setLines(1)
                    minimumHeight = 20.dp
                })
                val diameter = if (resources.configuration.screenWidthDp >= 380) 60 else 54
                cell.put(emoji(cat, diameter).apply {
                    if (planLabel != null && !privacy.hidden) background = PlanRing(value, plan, color, kind == Kind.EXPENSE)
                }, diameter.dp, diameter.dp, top = 6)
                cell.put(figure(amountText(value), 13, color, Gravity.CENTER), top = 7)
                if (hasPlans) cell.put(figure(planLabel.orEmpty(), 12, muted, Gravity.CENTER).apply {
                    if (planLabel == null) visibility = View.INVISIBLE
                }, top = 3)
            }
        }
    }
}
