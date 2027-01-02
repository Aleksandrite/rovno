package ru.rovno.finance

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.util.TypedValue

internal fun MainActivity.historyPanel(filter: HistoryFilter, data: HistoryChart, previous: HistoryFilter?,
                                       change: (HistoryFilter) -> Unit) = column().apply {
    val window = requireNotNull(filter.window)
    val card = put(column().apply {
        background = FinanceStyle.panel()
        clipToOutline = true
        setPadding(0,4.dp,0,12.dp)
    })
    val head = card.put(row().apply { pad(10,0) })
    val plot = HistoryPlot(this@historyPanel,filter,data,change)
    fun arrow(dir: Int, id: Int, title: String) {
        head.put(icon(id,FinanceStyle.accent,18,42,description=title).apply {
            tap { plot.shift(dir) }
            isEnabled=window.shifted(dir)!=null
            alpha=if(isEnabled) 1f else .25f
        },42.dp,42.dp)
    }
    arrow(-1,R.drawable.ic_back,"Предыдущий период")
    head.put(label(window.title,17,ink,true,Gravity.CENTER).financeFont(720),0,wrap,1f)
    arrow(1,R.drawable.ic_next,"Следующий период")
    card.put(plot)
    plot.enter(previous)
    val controls = card.put(row().apply { pad(10,0) },top=5)
    val units = controls.put(segment(HistoryUnit.entries.map { it.label },window.unit.ordinal) {
        change(filter.copy(window=window.copy(unit=HistoryUnit.entries[it]),bucket=-1))
    },0,wrap,1f)
    repeat(units.childCount) {
        (units.getChildAt(it) as TextView).apply {
            maxLines=1
            setAutoSizeTextTypeUniformWithConfiguration(9,13,1,TypedValue.COMPLEX_UNIT_SP)
        }
    }
    val modes = controls.put(segment(listOf("",""),if(filter.bars) 1 else 0) {
        change(filter.copy(bars=it==1,bucket=-1))
    },84.dp,left=7)
    listOf(R.drawable.ic_history_ring,R.drawable.ic_stats).forEachIndexed { index,id ->
        (modes.getChildAt(index) as TextView).apply {
            contentDescription=if(index==0) "Круговая диаграмма" else "Столбчатая диаграмма"
            val image=requireNotNull(getDrawable(id)).mutate()
            image.setTint(if(isSelected) FinanceStyle.accent else FinanceStyle.secondary)
            image.setBounds(0,0,20.dp,20.dp)
            setCompoundDrawables(image,null,null,null)
            pad(8,0)
        }
    }
    for (group in data.slices.indices.chunked(2)) {
        val line=put(row(),top=8)
        for(i in group) {
            val item=data.slices[i]
            val cat=item.category
            val color=historyColor(i)
            val chosen=cat.id==filter.slice?.id
            val chip=line.put(row().apply {
                minimumHeight=44.dp
                pad(8,6)
                background=shape(if(chosen) blendColor(FinanceStyle.bar,color,.13f) else 0xff22232c.toInt(),
                    15,if(chosen) color else FinanceStyle.border)
                isSelected=chosen
                contentDescription="${cat.name} · ${amountText(item.amount)}" + if(privacy.hidden) "" else " · ${item.percent}%"
                tap { change(filter.copy(slice=if(chosen) null else cat,bucket=-1)) }
            },0,wrap,1f,left=if(i%2==1) 7 else 0)
            chip.put(View(context).apply { background=shape(color,2) },3.dp,16.dp)
            chip.put(icon(categoryArt(cat.icon).drawable,0xffe6e2f5.toInt(),17).apply { clearColorFilter() },17.dp,17.dp,left=5)
            val price = amountText(item.amount)
            val name = label(cat.name,13).financeFont(620).single()
            val amount = figure(price,13).financeFont(720).single()
            val desired = name.paint.measureText(cat.name)+amount.paint.measureText(price)+6.dp
            chip.put(object : LinearLayout(this@historyPanel) {
                init {
                    gravity = Gravity.CENTER_VERTICAL
                    isBaselineAligned = false
                    put(name,0,wrap,1f)
                    put(amount,wrap)
                }
                override fun onMeasure(w: Int,h: Int) {
                    val stacked = MeasureSpec.getSize(w)<desired
                    val direction = if(stacked) VERTICAL else HORIZONTAL
                    if(orientation!=direction) {
                        orientation=direction
                        name.layoutParams=LayoutParams(if(stacked) fill else 0,wrap,if(stacked) 0f else 1f)
                        amount.layoutParams=LayoutParams(if(stacked) fill else wrap,wrap)
                    }
                    super.onMeasure(w,h)
                }
            },0,wrap,1f,left=5)
        }
        if(group.size==1) line.put(View(context),0,1,1f,left=7)
    }
    if(filter.slice!=null || filter.bucket>=0) {
        put(label("Сбросить выбор  ×",14,FinanceStyle.accent,align=Gravity.CENTER).apply {
            tap { change(filter.copy(slice=null,bucket=-1)) }
        },fill,40.dp,top=4)
    }
    if(data.slices.isEmpty()) put(label("Нет данных за период",15,muted,align=Gravity.CENTER),top=16)
}
