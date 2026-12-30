package ru.rovno.finance

import android.app.DatePickerDialog
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import java.time.LocalDate

/** Shared fields for new, copied, suggested and existing schedules. */
internal class ScheduleForm(
    private val host:MainActivity, parent:LinearLayout, cats:List<Category>,
    private val original:Schedule?
) {
    var changed:()->Unit={}
    var cycle=original?.cycle ?: Cycle.MONTH
        private set
    var due=original?.due ?: LocalDate.now()
        private set
    private var anchor=original?.anchor ?: due.dayOfMonth
    private var lead=original?.lead ?: 3
    private var category=original?.category ?: cats.firstOrNull {
        it.kind==Kind.EXPENSE && it.name=="Прочее"
    } ?: cats.first()
    private var sub=original?.subcategory.orEmpty()
    private var card=original?.card ?: host.preferences.defaultCard?.label.orEmpty()
    private val money=host.moneyInput(parent,"Сумма",original?.amount?.exact().orEmpty(),top=12,size=24,showCurrency=true).amount
    private val name=parent.put(host.input("Название платежа",original?.title.orEmpty()),top=10)
    private val options=host.column()
    private val subscription=host.toggle("Подписка",original?.subscription==true)
    val automatic=host.toggle("Записывать автоматически",original?.automatic==true)

    private fun fieldRow(parent:LinearLayout,title:String,icon:Int,value:String,action:(TextView)->Unit):TextView {
        val line=parent.put(host.row().apply { minimumHeight=48.dp })
        line.put(host.icon(icon,blue,19),19.dp,19.dp)
        line.put(host.label(title,14),0,wrap,1f,left=9)
        val current=line.put(host.label(value,14,blue,true,Gravity.END),0,wrap,1.3f,left=4)
        line.put(host.icon(R.drawable.ic_down,blue,17),17.dp,17.dp,left=3)
        line.tap { action(current) }
        return current
    }

    private fun leadText(days:Int)=when(days) {
        0 -> "В день платежа"
        1 -> "За день"
        2,3 -> "За $days дня"
        else -> "За $days дней"
    }
    fun leadLabel()="Напомнить "+leadText(lead).lowercase(russian)

    init {
        fieldRow(parent,"Следующая дата",R.drawable.ic_date,due.paymentDate()) { label ->
            DatePickerDialog(host,{ _,year,month,day ->
                due=LocalDate.of(year,month+1,day)
                anchor=day
                label.text=due.paymentDate()
                changed()
            },due.year,due.monthValue-1,due.dayOfMonth).show()
        }
        parent.divider()
        fieldRow(parent,"Повтор",R.drawable.ic_repeat,cycle.title) { label ->
            host.choose("Повтор",Cycle.entries.map { it.title },cycle.ordinal) {
                cycle=Cycle.entries[it]
                label.text=cycle.title
                changed()
            }
        }
        parent.divider()
        val days=listOf(0,1,2,3,5,7,14,30)
        fieldRow(parent,"Напомнить",R.drawable.ic_bell,leadText(lead)) { label ->
            host.choose("Напомнить",days.map(::leadText),days.indexOf(lead)) {
                lead=days[it]
                label.text=leadText(lead)
                changed()
            }
        }
        parent.divider()
        fun subLabel()=sub.ifBlank { "Без подкатегории" }
        val subField=fieldRow(options,"Подкатегория",R.drawable.ic_filter,subLabel()) { label ->
            val categoryId=category.id
            // The other tab may have added or renamed options since the sheet opened.
            host.query({ categories().firstOrNull { it.id==categoryId } }) { current ->
                if(current==null || category.id!=categoryId || !label.isAttachedToWindow) return@query
                host.pickSub(current,sub) { updated,selected ->
                    category=updated
                    sub=selected
                    label.text=subLabel()
                    changed()
                }
            }
        }
        options.divider()
        val choices=(cats+category).distinctBy { it.id }
        fieldRow(parent,"Категория",R.drawable.ic_grid,category.name) { label ->
            host.choose("Категория",choices.map { it.kind.singular+" · "+it.name },choices.indexOfFirst { it.id==category.id }) {
                if(category.id!=choices[it].id) {
                    sub=""
                    subField.text=subLabel()
                }
                category=choices[it]
                label.text=category.name
                subscription.visibility=if(category.kind==Kind.EXPENSE) View.VISIBLE else View.GONE
            }
        }
        val expand=parent.put(host.row().apply { minimumHeight=46.dp })
        expand.put(host.label("Дополнительно",15,blue,true),0,wrap,1f)
        val arrow=expand.put(host.icon(R.drawable.ic_down,blue,18),18.dp,18.dp)
        parent.put(options)
        fun expanded(show:Boolean) {
            options.visibility=if(show) View.VISIBLE else View.GONE
            arrow.rotation=if(show) 180f else 0f
        }
        expanded(false)
        expand.tap { expanded(options.visibility==View.GONE) }
        val cards=(listOf("")+host.preferences.cards.map { it.label }+card).distinct()
        val labels=cards.map { it.ifBlank { "Без карты" } }
        fieldRow(options,"Карта",R.drawable.ic_card,labels[cards.indexOf(card)]) { label ->
            host.choose("Карта",labels,cards.indexOf(card)) {
                card=cards[it]
                label.text=labels[it]
            }
        }
        options.put(subscription)
        if(category.kind!=Kind.EXPENSE) subscription.visibility=View.GONE
        options.put(automatic)
        automatic.setOnCheckedChangeListener { _,_ -> changed() }
        options.put(host.label("При открытии приложения будут внесены все наступившие операции. Деньги в банке не списываются.",13,muted))
    }

    fun read():Schedule? {
        val amount=parseAmount(money.value) ?: run { money.invalid("Введите сумму"); return null }
        if(name.value.isBlank() && sub.isBlank()) { name.invalid("Введите название"); return null }
        if(category.archived) { host.message("Выберите активную категорию"); return null }
        if(automatic.isChecked && due<LocalDate.now()) {
            host.message("Для автозаписи выберите сегодня или будущую дату")
            return null
        }
        return Schedule(name.value.ifBlank { category.name },category,amount,due,cycle,lead,automatic.isChecked,card,
            anchor,original?.id ?: 0L,subscription.isChecked && category.kind==Kind.EXPENSE,subcategory=sub)
    }
}

internal fun MainActivity.scheduleEditor(original:Schedule) {
    query({ categories().filterNot { it.archived || it.debt } }) { cats ->
        if(cats.isEmpty()) return@query message("Добавьте категорию")
        val s=Sheet(this,if(original.id==0L) "Новый шаблон" else "Регулярная операция")
        val form=ScheduleForm(this,s.body,cats,original)
        if(original.id!=0L) {
            if(original.due<=LocalDate.now() && !original.category.archived) {
                s.body.put(button("Внести за "+original.due.format(dateFormat)) {
                    val time=java.time.LocalTime.now().withNano(0)
                    s.commit({ advance(original,time=time) }) { refresh(true) }
                },top=12)
            }
            s.body.put(button("Пропустить ближайшую дату") {
                s.commit({ advance(original,true) }) { refresh(true) }
            },top=10)
        }
        s.action("Сохранить шаблон") {
            val rule=form.read() ?: return@action
            s.commit({ saveSchedule(rule) }) {
                if(rule.id==0L) scheduleHint=true
                refresh(true)
            }
        }
        if(original.id!=0L) s.body.put(button("Удалить шаблон",danger=true) {
            confirm("Удалить шаблон?","Уже внесённые операции сохранятся.","Удалить") {
                s.commit({ writableDatabase.delete("schedule","id=?",arrayOf(original.id.toString())) }) { refresh(true) }
            }
        },top=10)
        s.show()
    }
}
