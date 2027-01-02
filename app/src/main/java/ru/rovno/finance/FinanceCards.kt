package ru.rovno.finance

import android.content.Context
import android.view.View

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

    val hiddenCount get() = order.count(::hidden)

    fun settings() = with(host) {
        val sheet = Sheet(host, "Карточки «Финансов»")
        sheet.text("Удерживайте заголовок карточки в «Финансах», чтобы переместить, переименовать или скрыть её.")
        val shown = order.filterNot(::hidden)
        if (shown.isNotEmpty()) {
            sheet.caption("На экране")
            val list = settingPanel(sheet.body)
            for (card in shown) {
                val res = when (card) {
                    FinanceCard.GUIDE -> R.drawable.ic_stats
                    FinanceCard.EXPENSE -> R.drawable.ic_out
                    FinanceCard.INCOME -> R.drawable.ic_in
                    FinanceCard.SCHEDULE -> R.drawable.ic_date
                }
                settingRow(list, res, title(card))
            }
        }
        if (hiddenCount == 0) sheet.financeAction("Готово") { sheet.close() }
        else {
            sheet.caption("Скрытые")
            for (card in order.filter(::hidden)) {
                sheet.body.put(button("Восстановить «${title(card)}»") {
                    prefs.edit().remove("hidden."+card.name).apply()
                    sheet.close()
                    host.refresh(true)
                }, top = 8)
            }
        }
        sheet.show()
    }
}
