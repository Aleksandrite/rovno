package ru.rovno.finance

import android.content.Context
import android.view.View
import android.widget.LinearLayout

internal enum class FinanceCard(val id:Long,val title:String,val kind:Kind?=null) {
    GUIDE(1,"Ориентир на сегодня"),
    EXPENSE(3,"Расходы",Kind.EXPENSE), INCOME(4,"Доходы",Kind.INCOME),
    SCHEDULE(2,"Регулярные операции")
}

internal class FinanceCards(private val host:MainActivity) {
    private val prefs=host.getSharedPreferences("finance_cards",Context.MODE_PRIVATE)
    private val order=(prefs.getString("order",null).orEmpty().split(",").mapNotNull { name ->
        FinanceCard.entries.find { it.name==name }
    }+FinanceCard.entries).distinct()
    private fun hidden(card:FinanceCard)=prefs.getBoolean("hidden."+card.name,false)
    fun title(card:FinanceCard,default:String=card.title)=prefs.getString("title."+card.name,null) ?: default
    fun visible(hasGuide:Boolean)=order.filter { !hidden(it) && (hasGuide || it!=FinanceCard.GUIDE) }

    fun group(cards:List<FinanceCard>)=TileGroup(host,null,cards.map { TileName(it.id,title(it)) }) { ids ->
        // Hidden cards and the guide outside the current period keep their positions.
        val next=ids.map { id -> cards.first { it.id==id } }.iterator()
        val updated=order.map { if(it in cards) next.next() else it }
        prefs.edit().putString("order",updated.joinToString(",") { it.name }).apply()
    }

    fun bind(group:TileGroup,card:FinanceCard,view:View,handle:View=view,defaultTitle:String=card.title) {
        view.tag=card
        fun actions()=listOf(
            TileAction("Переименовать",R.drawable.ic_edit) { rename(card) },
            TileAction("Удалить",R.drawable.ic_delete,true) {
                val name=title(card,defaultTitle)
                host.confirm("Удалить карточку?",
                    "Вы уверены, что хотите удалить «${name}»? Данные сохранятся. Карточку можно вернуть в разделе «Внешний вид».",
                    "Да, продолжить") {
                    prefs.edit().putBoolean("hidden."+card.name,true).apply()
                    host.refresh(true)
                    host.message("Карточку можно вернуть в настройках внешнего вида")
                }
            }
        )
        group.bind(view,card.id,actions=::actions)
        if(handle!==view) group.bind(view,card.id,handle=handle,actions=::actions)
    }

    private fun rename(card:FinanceCard) {
        val sheet=Sheet(host,"Переименовать карточку")
        val name=sheet.body.put(host.input("Название",title(card),limit=36),top=16)
        name.selectAll()
        fun save(value:String?) {
            prefs.edit().putString("title."+card.name,value).apply()
            sheet.close()
            host.refresh(true)
        }
        sheet.action("Сохранить") {
            if(name.value.isBlank()) name.invalid("Введите название")
            else save(name.value.takeUnless { it==card.title })
        }
        if(title(card)!=card.title) sheet.body.put(host.button("Вернуть исходное название") { save(null) },top=8)
        sheet.show()
    }

    fun settings(panel:LinearLayout) {
        panel.divider(14)
        panel.put(host.label("Карточки на экране «Финансы»",16,ink,true),top=14)
        panel.put(host.label("Удерживайте заголовок карточки, чтобы переместить, переименовать или убрать её с экрана.",14,muted),top=6)
        for(card in order.filter(::hidden)) {
            panel.put(host.button("Восстановить «"+title(card)+"»") {
                prefs.edit().remove("hidden."+card.name).apply()
                host.refresh(true)
            },top=8)
        }
    }
}
