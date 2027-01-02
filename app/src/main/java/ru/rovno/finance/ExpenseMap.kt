package ru.rovno.finance

import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import java.time.YearMonth

private fun MainActivity.mapPanel(map: ExpenseMapView): View = FrameLayout(this).apply {
    background = shape(land,20,stroke)
    clipToOutline = true
    addView(map,fill,fill)
    val controls = column()
    fun control(symbol:String,desc:String,action:()->Unit) {
        controls.put(label(symbol,23,ink,true,Gravity.CENTER).apply {
            contentDescription = desc
            background = shape(tint(if (context.sectionStyle) FinanceStyle.bar else surface,242),14,stroke)
            tap(action)
        },42.dp,42.dp,top=6)
    }
    control("+","Приблизить") { map.zoom(1.0) }
    control("−","Отдалить") { map.zoom(-1.0) }
    controls.put(roundButton(R.drawable.ic_location,"Показать все точки",map::fit,blue,surface),
        42.dp,42.dp,top=10)
    addView(controls,FrameLayout.LayoutParams(wrap,wrap,Gravity.END or Gravity.CENTER_VERTICAL).apply {
        rightMargin=8.dp
    })
    val status = label("Загрузка карты…",12,ink,true).apply {
        background = shape(tint(surface,235),12)
        pad(10,8)
        tap { map.retry() }
    }
    map.onStatus = { msg ->
        status.text = msg
        status.visibility = if (msg.isEmpty()) View.GONE else View.VISIBLE
    }
    addView(status,FrameLayout.LayoutParams(wrap,wrap,Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
        topMargin=8.dp
    })
    val legal=label("OpenFreeMap  ·  © OpenMapTiles  ·  © OpenStreetMap",10,ink,false,Gravity.CENTER).apply {
        background=shape(tint(surface,225),6)
        pad(6,5)
        tap {
            val sheet=Sheet(this@mapPanel,"Источники карты")
            sheet.text("Участки карты загружаются через OpenFreeMap. Названия магазинов сопоставляются на телефоне. Суммы и записи не отправляются.")
            for ((title,link) in listOf("OpenFreeMap" to "https://openfreemap.org/",
                "© OpenMapTiles" to "https://openmaptiles.org/",
                "© OpenStreetMap contributors · ODbL" to "https://www.openstreetmap.org/copyright")) {
                sheet.option(title,R.drawable.ic_next) {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(link))) }
                        .onFailure { message("Откройте $link в браузере") }
                }
            }
            sheet.show()
        }
    }
    addView(legal,FrameLayout.LayoutParams(wrap,wrap,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
        bottomMargin=6.dp
    })
}

internal fun MainActivity.mapScreen(report: Report, active: List<YearMonth>, points: List<ExpensePoint>): View =
    column().apply {
        put(header(active.isNotEmpty(),active))
        val cats=report.categories.associateBy { it.id }
        val parent=mapCategory?.let { cats[it] }
        val choices=points.map { cats.getValue(it.categoryId) }.distinctBy { it.id }.sortedBy { it.name }
        val matching=points.filter { parent == null || it.categoryId == parent.id }
        val sub=mapSub
        val visible=matching.filter { sub == null || it.sub.subKey()==sub.subKey() }
        val filters=put(row().apply { pad(16,0) })
        fun selectCategory() {
            choose("Категория",listOf("Все категории")+choices.map { it.name },
                choices.indexOf(parent)+1) {
                mapCategory=choices.getOrNull(it-1)?.id
                mapSub=null
                refresh()
            }
        }
        filters.put(picker(parent?.name ?: "Все категории", R.drawable.ic_grid,::selectCategory).first,
            0,wrap,1f)
        filters.put(picker(sub?.ifBlank { "Без подкатегории" } ?: "Все места",R.drawable.ic_filter) {
            val names=matching.map { it.sub.trim() }.distinctBy { it.subKey() }.sortedBy { it.subKey() }
            choose("Подкатегория",listOf("Все места")+names.map { it.ifBlank { "Без подкатегории" } },
                names.indexOfFirst { it.subKey()==sub?.subKey() }+1) {
                mapSub=names.getOrNull(it-1)
                refresh()
            }
        }.first,0,wrap,1f,left=8)
        if (visible.isEmpty()) {
            val empty=put(column().apply { pad(24,12); gravity=Gravity.CENTER },fill,0,1f)
            empty.put(icon(R.drawable.ic_location,blue,32,68,field),68.dp,68.dp)
            empty.put(label("Нет расходов с геометками",19,ink,true,Gravity.CENTER),top=16)
            if (parent!=null || sub!=null) {
                empty.put(button("Сбросить фильтры") { mapCategory=null; mapSub=null; refresh() },top=14)
            } else {
                empty.put(label("На карте видны покупки с сохранённым местом за выбранный период.",15,muted,false,Gravity.CENTER),top=8)
                empty.put(button("Настройки геометок") { openSettings(SettingsSection.LOCATION) },top=16)
            }
        } else {
            val map = ExpenseMapView(this@mapScreen,visible,cats,false) { picked -> purchases(picked,cats) }
            val frame=put(mapPanel(map),fill,0,1f,top=12)
            (frame.layoutParams as android.widget.LinearLayout.LayoutParams).apply {
                leftMargin=12.dp; rightMargin=12.dp
            }
            val amount=put(row().apply {
                background = FinanceStyle.panel()
                pad(16,12)
                tap { purchases(visible,cats) }
            }, top=10, left=12)
            (amount.layoutParams as android.widget.LinearLayout.LayoutParams).rightMargin=12.dp
            val summary=amount.put(column(),0,wrap,1f)
            summary.put(label("С геометками · ${visible.size}",13,muted,true))
            summary.put(figure(amountText(visible.sumOf { it.amount }),22),top=4)
            amount.put(label("Список",15,blue,true),wrap,left=8)
            amount.put(icon(R.drawable.ic_next,blue,18),18.dp,18.dp,left=6)
        }
    }

private fun MainActivity.purchases(items: List<ExpensePoint>, categories: Map<Long,Category>) {
    fun open(point: ExpensePoint) {
        query({ mappedEntry(point.entryId) }) { entry ->
            if (entry!=null && mapOpen) entryDetails(entry)
        }
    }
    if (items.size==1) return open(items.first())
    val sheet=Sheet(this,"Расходы · ${items.size}")
    sheet.body.put(figure(items.sumOf { it.amount }.rubles(),25))
    // Inflate only the first page for large yearly clusters.
    var shown=0
    fun page() {
        for (i in shown until minOf(shown+40,items.size)) {
            val item=items[i]
            val cat=categories.getValue(item.categoryId)
            val row=sheet.body.put(row().apply {
                pad(2,12)
                tap { sheet.close(); open(item) }
            })
            row.put(label("",18,ink,false,Gravity.CENTER).apply {
                showCategory(cat,item.sub,preferences.storeIcons,false)
            },36.dp,36.dp)
            val middle=row.put(column(),0,wrap,1.25f,left=10)
            middle.put(label(item.sub.ifBlank { cat.name },15,ink,true))
            middle.put(label(item.time.toLocalDate().label()+" · "+item.time.format(clockFormat),12,muted),top=4)
            row.put(figure(item.amount.rubles(),15,coral,Gravity.END),0,wrap,1f,left=6)
            sheet.body.divider()
        }
        shown+=40
        if (shown<items.size) {
            val more=sheet.body.put(button("Показать ещё") {},top=10)
            more.tap { sheet.body.removeView(more); page() }
        }
    }
    page()
    sheet.show()
}

internal fun MainActivity.adjustPin(details: Sheet, entry: Entry) {
    val tag=entry.geotag ?: return
    val point=ExpensePoint(entry.id,entry.category.id,entry.time,entry.amount,tag,entry.subcategory)
    val sheet=Sheet(this,"Уточнить место")
    val map=ExpenseMapView(this,listOf(point),mapOf(entry.category.id to entry.category),true) {}
    sheet.text("Переместите карту или коснитесь нужного места. Зелёная точка отмечает покупку.")
    sheet.body.put(mapPanel(map),fill,315.dp,top=12)
    val coords=sheet.body.put(figure(tag.pin.coordinates,15),top=10)
    map.onMove={ coords.text=it.coordinates }
    fun save(pin:MapPoint?) {
        sheet.commit({ setPin(entry.id,pin) }) {
            details.close()
            refresh(true)
            entryDetails(entry.copy(geotag=tag.copy(manual=pin)))
        }
    }
    sheet.action("Сохранить точку") { save(map.center) }
    if (tag.manual!=null) sheet.body.put(button("Вернуть автоопределение") { save(null) },top=10)
    sheet.show()
}
