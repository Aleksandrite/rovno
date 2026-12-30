package ru.rovno.finance

import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val shortDay = DateTimeFormatter.ofPattern("d MMM", russian)
private val fullDay = DateTimeFormatter.ofPattern("d MMMM", russian)
internal fun LocalDate.paymentDate() =
    if(year == LocalDate.now().year) format(fullDay) else format(dateFormat)

private val internetName=Regex("""(?<![а-яa-z0-9])(?:интернет|инет|wi[- ]?fi)(?![а-яa-z0-9])""")
internal val Schedule.paymentArt get()=if(internetName.containsMatchIn(fullTitle.subKey())) "fin:web" else category.icon

private fun MainActivity.paymentIcon(title:String, category:Category, size:Int):View {
    val key=title.subKey()
    val (res,color)=when {
        internetName.containsMatchIn(key) -> return FinanceGlass(this,"fin:web")
        "музык" in key || "spotify" in key -> R.drawable.ic_music to if(darkTheme) 0xffc7a6ff.toInt() else 0xff7143aa.toInt()
        category.isMobile() || "связь" in key || "телефон" in key || "мобильн" in key -> R.drawable.ic_mobile to green
        "аренд" in key || "квартир" in key -> R.drawable.ic_rent to if(darkTheme) 0xffc7a6ff.toInt() else 0xff7143aa.toInt()
        "фитнес" in key -> R.drawable.ic_goal to green
        else -> return FinanceGlass(this,category.icon)
    }
    return icon(res,color,size*3/5,size,tint(color,38))
}

private fun MainActivity.paymentTile(rule:Schedule) = column().apply {
    background=shape(0x0dffffff,16)
    pad(11,11)
    minimumHeight=94.dp
    tap { scheduleEditor(rule) }
    val date=put(row())
    val icon=rule.category.subIcon(rule.subcategory,preferences.storeIcons)
    date.put(if(icon.letter!=null) subImage(icon) else FinanceGlass(context,rule.paymentArt),28.dp,28.dp)
    val late=rule.due<LocalDate.now()
    date.put(figure(rule.due.format(shortDay).trimEnd('.'),13,if(late) coral else muted).single(),0,wrap,1f,left=5)
    // Keep one continuous line while its viewport grows. Re-ellipsizing on
    // every frame made the suffix jump between the rail and grid widths.
    put(label(rule.shortTitle,15).apply {
        setSingleLine(true)
        ellipsize=null
        isHorizontalFadingEdgeEnabled=true
        setFadingEdgeLength(12.dp)
    },top=9)
    put(figure(amountText(rule.amount),17,if(rule.category.kind==Kind.INCOME) green else ink),top=3)
}

internal fun MainActivity.schedulePanel(rules:List<Schedule>) = panel().apply {
    background=FinanceStyle.panel()
    val active=rules.filterNot { it.category.archived }
    val order=TileGroup(this@schedulePanel,TileSection.PAYMENTS,active.map { TileName(it.id,it.fullTitle) })
    val byId=active.associateBy { it.id }
    fun tile(index:Int,grid:Boolean=false):View {
        val rule=byId.getValue(order.items[index].id)
        return paymentTile(rule).also { view ->
            order.bind(view,rule.id,grid) {
                listOf(TileAction("Редактировать",R.drawable.ic_edit) { scheduleEditor(rule) },
                    TileAction("Удалить шаблон",R.drawable.ic_delete,true) {
                        confirm("Удалить шаблон?","Уже внесённые операции сохранятся.","Удалить") {
                            query({ writableDatabase.delete("schedule","id=?",arrayOf(rule.id.toString())) }) { refresh(true) }
                        }
                    })
            }
        }
    }
    val hint=scheduleHint && active.size==3
    scheduleHint=false
    setPadding(14.dp,10.dp,14.dp,if(active.size>2) 0 else 12.dp)
    val header=put(row())
    val title=header.put(row().apply {
        minimumHeight=42.dp
    },0,wrap,1f)
    title.put(figure(FinanceCards(this@schedulePanel).title(FinanceCard.SCHEDULE),17).financeFont(680).single(),0,wrap,1f)
    if(active.size!=1) header.put(financeButton(R.drawable.ic_add,"Добавить регулярную операцию",
        { addSchedule() }),40.dp,40.dp,left=8)
    when(active.size) {
        0 -> Unit
        1,2 -> {
            val tiles=put(row(),top=6)
            for(index in active.indices) {
                tiles.put(tile(index),0,fill,1f,left=if(index==0) 0 else 8)
            }
            if(active.size==1) {
                val add=tiles.put(column().apply {
                    gravity=Gravity.CENTER
                    background=shape(tint(blue,24),16).apply {
                        setStroke(1.dp,tint(blue,176),4.dp.toFloat(),3.dp.toFloat())
                    }
                    contentDescription="Добавить регулярную операцию"
                    tap { addSchedule() }
                },0,fill,.62f,left=8)
                add.put(icon(R.drawable.ic_add,blue,26),26.dp,26.dp,align=Gravity.CENTER_HORIZONTAL)
                add.put(figure("Добавить",14,blue,Gravity.CENTER).single(),top=6)
            }
        }
        else -> {
            val deck=put(ScheduleDeck(context,active.size,::tile),top=6)
            put(deck.handle,h=36.dp)
            if(hint) deck.hint()
        }
    }
}

private fun MainActivity.sourceRow(entry:Entry, selected:Boolean, check:Boolean, action:()->Unit) = row().apply {
    pad(10,11)
    if(selected) background=shape(tint(blue,30),16,tint(blue,175))
    val draft=entry.repeatDraft(LocalDate.now())
    val size=40.dp
    val icon=entry.category.subIcon(entry.subcategory,preferences.storeIcons)
    put(if(icon.letter!=null) subImage(icon) else paymentIcon(draft.fullTitle,entry.category,40),size,size)
    val text=put(column(),0,wrap,1f,left=10)
    text.put(label(draft.fullTitle,16,ink,true).single())
    text.put(label(entry.time.toLocalDate().paymentDate(),13,muted),top=3)
    put(figure(amountText(entry.amount),16,if(entry.category.kind==Kind.INCOME) green else ink,Gravity.END),0,wrap,.77f,left=5)
    if(check) {
        val mark=if(selected) icon(R.drawable.ic_done,ink,16,20,accent)
            else View(context).apply { background=shape(0,10,tint(muted,144)) }
        put(mark,20.dp,20.dp,left=9)
    }
    isSelected=selected
    tap(action)
}

private fun MainActivity.searchSources(select:(Entry)->Unit) {
    val picker=Sheet(this,"Выберите операцию")
    val search=picker.body.put(input("Поиск по истории"),top=8)
    val rows=picker.body.put(column(),top=8)
    var revision=0
    fun load(text:String) {
        val request=++revision
        query({ repeatSources(text,40) }) { matches ->
            if(request!=revision) return@query
            rows.removeAllViews()
            if(matches.isEmpty()) rows.put(label("Ничего не найдено",15,muted),top=12)
            for(entry in matches) rows.put(sourceRow(entry,false,false) {
                picker.close()
                select(entry)
            })
        }
    }
    val run=Runnable { load(search.value) }
    search.addTextChangedListener(object:TextWatcher {
        override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
        override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) {}
        override fun afterTextChanged(s:Editable?) {
            revision++
            search.removeCallbacks(run)
            search.postDelayed(run,180)
        }
    })
    picker.onDismiss { revision++; search.removeCallbacks(run) }
    load("")
    picker.show()
}

internal fun MainActivity.addSchedule() {
    query({ repeatSources() to categories().filterNot { it.archived || it.debt } }) { (sources,cats) ->
        if(cats.isEmpty()) return@query message("Добавьте категорию")
        val sheet=Sheet(this,"Повторять платёж")
        var manual=sources.isEmpty()
        val tabs=row()
        val past=column()
        val manualBox=column()
        val manualForm=ScheduleForm(this,manualBox,cats,null)
        val candidates=sources.toMutableList()
        var chosen=candidates.firstOrNull()
        val heading=past.put(row())
        val rows=past.put(column(),top=3)
        val summary=past.put(row().apply { background=shape(field,16); pad(14,13) },top=10)
        summary.put(icon(R.drawable.ic_repeat,blue,20),20.dp,20.dp)
        val lines=summary.put(column(),0,wrap,1f,left=10)
        val whenText=lines.put(label("",15,blue,true))
        val leadText=lines.put(label("",13,muted),top=3)
        summary.put(icon(R.drawable.ic_edit,blue,19),19.dp,19.dp,left=6)
        val details=past.put(column().apply { visibility=View.GONE })
        var pastForm:ScheduleForm?=null
        if(!manual) {
            sheet.body.put(tabs,top=10)
            heading.put(label("Выберите прошлую операцию",14,muted),0,wrap,1f)
        }
        sheet.body.put(past,top=8)
        sheet.body.put(manualBox)
        val save=sheet.action("Создать платёж") {
            val form=if(manual) manualForm else pastForm ?: return@action
            val rule=form.read() ?: return@action
            sheet.commit({ saveSchedule(rule) }) {
                scheduleHint=true
                refresh(true)
                message("Регулярная операция добавлена")
            }
        }
        val footer=sheet.body.put(label("Только напоминание, без списания денег",13,muted,false,Gravity.CENTER),top=10)
        fun update() {
            manualBox.visibility=if(manual) View.VISIBLE else View.GONE
            past.visibility=if(manual) View.GONE else View.VISIBLE
            val form=if(manual) manualForm else pastForm ?: return
            save.text=when {
                manual -> "Создать платёж"
                privacy.hidden || details.visibility==View.VISIBLE -> "Создать повтор"
                else -> "Повторять платёж · "+amountText(chosen!!.amount)
            }
            footer.text=if(form.automatic.isChecked) "Автозапись в журнал, без списания денег" else "Только напоминание, без списания денег"
            whenText.text=form.cycle.title+" с "+form.due.paymentDate()
            leadText.text=form.leadLabel()
        }
        manualForm.changed=::update
        summary.tap {
            details.visibility=if(details.visibility==View.VISIBLE) View.GONE else View.VISIBLE
            update()
        }
        if(!manual) {
            fun select(entry:Entry) {
                chosen=entry
                if(entry !in candidates) {
                    candidates.add(0,entry)
                    if(candidates.size>3) candidates.removeAt(3)
                }
                rows.removeAllViews()
                for(item in candidates) rows.put(sourceRow(item,item==entry,true) { if(item!=chosen) select(item) })
                details.removeAllViews()
                details.visibility=View.GONE
                pastForm=ScheduleForm(this,details,cats,entry.repeatDraft(LocalDate.now())).also { it.changed=::update }
                update()
            }
            heading.put(roundButton(R.drawable.ic_search,"Найти операцию",{ searchSources(::select) },blue,0),40.dp,40.dp)
            tabs.put(segment(listOf("Из истории","Вручную"),0) {
                manual=it==1
                update()
            })
            select(sources.first())
        } else {
            sheet.heading.text="Регулярная операция"
            update()
        }
        // Suggestions and inactive rules remain reachable without a second list of active templates.
        val extras=sheet.body.put(column())
        var closed=false
        sheet.onDismiss { closed=true }
        sheet.show()
        query({ subscriptionIdeas() to schedules().filter { it.category.archived } }) { (ideas,inactive) ->
            fun group(title:String,items:List<Schedule>) {
                if(items.isEmpty() || closed) return
                extras.put(label(title,14,muted,true),top=16)
                for(rule in items) {
                    val card=extras.put(row().apply {
                        background=shape(0x0dffffff,16)
                        pad(12,12)
                        tap { sheet.close(); scheduleEditor(rule) }
                    },top=8)
                    card.put(label(rule.fullTitle,15),0,wrap,1f)
                    card.put(figure(amountText(rule.amount),15,blue,Gravity.END),0,wrap,.65f,left=5)
                }
            }
            group("Возможные подписки",ideas)
            group("Категория в архиве",inactive)
        }
    }
}
