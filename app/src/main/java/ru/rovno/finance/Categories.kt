package ru.rovno.finance

import android.view.Gravity
import android.view.View
import java.math.BigDecimal

internal fun MainActivity.categoryActions(category:Category,currentPlan:BigDecimal) = buildList {
    add(TileAction("История",R.drawable.ic_history) { go(Page.HISTORY,category) })
    if(!category.debt) add(TileAction("Подкатегории",R.drawable.ic_grid) { editSavedSubs(category) })
    add(TileAction("Редактировать",R.drawable.ic_edit) { categoryEditor(category.kind,category,currentPlan) })
    add(TileAction("Удалить",R.drawable.ic_delete,true) {
        confirm("Удалить категорию?", "Вы уверены, что хотите удалить «${category.name}»?", "Да, продолжить") {
            if (preferences.requireWord) confirmWord(category) else confirmEntries(category)
        }
    })
}

private fun MainActivity.confirmWord(category: Category) {
    val sheet = Sheet(this, "Подтвердите удаление")
    sheet.text("Введите «удалить» или «Удалить» для подтверждения.")
    val word = sheet.body.put(input("Слово подтверждения"), top = 14)
    sheet.action("Продолжить", true) {
        if (word.value == "удалить" || word.value == "Удалить") {
            sheet.close()
            confirmEntries(category)
        } else word.invalid("Введите «удалить» или «Удалить»")
    }
    sheet.show()
}

private fun MainActivity.confirmEntries(category: Category) {
    val sheet = Sheet(this, "Удалить все записи этой категории?")
    sheet.text("Если оставить записи «${category.name}», они останутся в истории, балансе и аналитике. " +
        "Удалённые записи восстановить нельзя.")
    sheet.action("Удалить категорию и записи", true) {
        sheet.commit({ deleteCategory(category.id, true) })
    }
    sheet.body.put(button("Удалить категорию, оставить записи") {
        sheet.commit({ deleteCategory(category.id, false) })
    }, top = 10)
    sheet.body.put(button("Отмена") { sheet.close() }, top = 10)
    sheet.show()
}

private fun MainActivity.pickCategoryIcon(onChosen: (String) -> Unit) {
    val sheet = Sheet(this, "Выберите значок")
    val columns = ((resources.configuration.screenWidthDp-36)/48).coerceIn(5,8)
    for (line in financeArt.keys.chunked(columns)) {
        val bar = sheet.body.put(row(), top=4)
        line.forEach { id ->
            val slot=bar.put(column().apply { gravity=Gravity.CENTER },0,48.dp,1f)
            val item=slot.put(FinanceGlass(this,id),44.dp,44.dp)
            item.tap { onChosen(id); sheet.closeAnimated() }
            slot.setOnClickListener { item.performClick() }
        }
        repeat(columns-line.size) { bar.put(View(this),0,1,1f) }
    }
    sheet.show()
}

fun MainActivity.categoryEditor(kind: Kind, category: Category? = null, currentPlan: BigDecimal = BigDecimal.ZERO) {
    val sheet = Sheet(this, if (category == null) "Новая категория" else "Изменить категорию")
    val month = period.month
    val annual = period.yearMode
    var selection = category?.icon
    val iconSlot=sheet.body.put(column().apply { gravity=Gravity.CENTER },wrap,64.dp,align=Gravity.CENTER_HORIZONTAL)
    fun renderIcon() {
        iconSlot.removeAllViews()
        val current=selection
        val choice=if(current!=null) {
            iconSlot.put(FinanceGlass(this,current),64.dp,64.dp)
        } else iconSlot.put(label("Выбрать",16,blue,true,Gravity.CENTER).apply {
            contentDescription="Выбрать значок"
            background=shape(field,16,stroke)
            minimumWidth=72.dp
            minimumHeight=50.dp
            pad(24,8)
        },wrap,wrap)
        choice.tap { pickCategoryIcon { selection=it; renderIcon() } }
    }
    renderIcon()
    sheet.caption("Название")
    val name = sheet.body.put(input("Например, Спорт", category?.name.orEmpty(), limit = 48), top = 6)
    sheet.caption(if (!annual) kind.planLabel else if (kind == Kind.EXPENSE) "Годовой лимит" else "План доходов на год")
    val plan = moneyInput(sheet.body, "Сумма, ₽", if (currentPlan.signum() > 0) currentPlan.exact() else "",
        allowZero = true).amount
    sheet.body.put(label(if (annual) "Только на ${month.year} год. Месячные планы не изменятся."
        else "План на месяц с ${month.monthValue.toString().padStart(2, '0')}.${month.year} до следующего изменения.",
        13, muted), top = 7)
    var draft = category ?: Category(0,kind,"","")
    val renames = mutableListOf<Pair<String,String>>()
    val shopping = if (kind == Kind.EXPENSE && !draft.debt) sheet.body.put(
        toggle("Покупки со списком товаров", category?.shopping == true), top = 12) else null
    if (!draft.debt) {
        sheet.caption("Подкатегории")
        val options = sheet.body.put(row().apply { background=shape(field,14); pad(14,12) },top=7)
        val title = options.put(label("",15,blue,true),0,wrap,1f)
        options.put(icon(R.drawable.ic_edit,blue,21),21.dp,21.dp,left=10)
        fun update() {
            val names = draft.subOptions("")
            title.text = if (names.isEmpty()) "Добавить подкатегории" else
                names.take(3).joinToString(" · ") + if (names.size>3) "  +${names.size-3}" else ""
        }
        options.contentDescription = "Редактировать подкатегории"
        options.tap {
            val model = draft.copy(name=name.value,shopping=shopping?.isChecked==true)
            manageSubs(model) { editor,updated,_,changes ->
                renames.addAll(changes)
                draft=updated
                update()
                editor.close()
            }
        }
        update()
    }
    sheet.action("Сохранить") {
        val target = when {
            plan.value.isBlank() || plan.value.replace(" ", "").matches(Regex("0+([.,]0*)?")) -> BigDecimal.ZERO
            else -> parseAmount(plan.value)
        }
        val icon = selection
        when {
            name.value.isBlank() -> name.invalid("Введите название")
            icon == null -> pickCategoryIcon { selection = it; renderIcon() }
            target == null -> plan.invalid("Введите сумму или оставьте поле пустым")
            else -> {
                val updated = draft.copy(name=name.value,icon=icon,shopping=shopping?.isChecked == true)
                val change = target.takeIf { it.compareTo(currentPlan) != 0 }
                sheet.commit({ saveCategory(updated, month, change, renames, annual) }) {
                    updateSubFilters(updated.id, renames)
                    collapsed.remove(kind)
                    refresh(true)
                }
            }
        }
    }
    sheet.show()
}
