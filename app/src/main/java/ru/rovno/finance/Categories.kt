package ru.rovno.finance

import android.icu.lang.UCharacter
import android.icu.lang.UProperty
import android.icu.text.BreakIterator
import android.view.Gravity
import android.os.Build
import java.math.BigDecimal

fun MainActivity.categoryMenu(category: Category, currentPlan: BigDecimal) {
    val sheet = Sheet(this, "${category.icon}  ${category.name}")
    sheet.option("История", R.drawable.ic_history) { go(Page.HISTORY, category) }
    if (!category.debt) sheet.option("Подкатегории", R.drawable.ic_grid) { editSavedSubs(category) }
    sheet.option("Редактировать", R.drawable.ic_edit) { categoryEditor(category.kind, category, currentPlan) }
    sheet.option("Удалить", R.drawable.ic_delete, true) {
        confirm("Удалить категорию?", "Вы уверены, что хотите удалить «${category.name}»?", "Да, продолжить") {
            if (preferences.requireWord) confirmWord(category) else confirmEntries(category)
        }
    }
    sheet.show()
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

private val icons = listOf("🛍️","🛒","🍔","☕","🍎","🍕","🍿","🥗",
    "🚕","🚇","⛽","✈️","🚲","🏠","💡","📱",
    "💊","🏋️","👕","💄","🐾","🎬","🎮","📚",
    "💼","💻","💰","💳","🎁","💵","📦","⭐",
    "🚌","🚗","🍽️","🍰","🎨","🌿","👟","💸",
    "💐","📈","🎓","🎉","🎧","🧸","🐶","🏦")

private fun oneEmoji(text: String): Boolean {
    if (text.isEmpty()) return false
    val clusters = BreakIterator.getCharacterInstance(russian)
    clusters.setText(text)
    val cp = text.codePointAt(0)
    if (clusters.next() != text.length) return false
    if (cp <= 127) return text.endsWith('\u20e3')
    return if (Build.VERSION.SDK_INT >= 28) UCharacter.hasBinaryProperty(cp, UProperty.EMOJI)
    else Character.getType(cp) == Character.OTHER_SYMBOL.toInt()
}

private fun MainActivity.pickEmoji(onChosen: (String) -> Unit) {
    val sheet = Sheet(this, "Выберите эмодзи")
    val columns = if (resources.configuration.screenWidthDp < 360) 6 else 8
    for (line in icons.chunked(columns)) {
        val bar = sheet.body.put(row(), top = 3)
        line.forEach { symbol ->
            bar.put(label(symbol, 22, ink, false, Gravity.CENTER).apply {
                tap { sheet.close(); onChosen(symbol) }
            }, 0, 44.dp, 1f)
        }
    }
    sheet.caption("Или введите свой эмодзи")
    val custom = sheet.body.put(input("Эмодзи").apply {
        gravity = Gravity.CENTER
        textSize = 23f
    }, top = 6)
    sheet.action("Выбрать") {
        if (!oneEmoji(custom.value)) custom.invalid("Введите один эмодзи")
        else { sheet.close(); onChosen(custom.value) }
    }
    sheet.show()
}

fun MainActivity.categoryEditor(kind: Kind, category: Category? = null, currentPlan: BigDecimal = BigDecimal.ZERO) {
    val sheet = Sheet(this, if (category == null) "Новая категория" else "Изменить категорию")
    val month = period.month
    val annual = period.yearMode
    var selection = category?.icon
    val emoji = sheet.body.put(label("", 16, blue, true, Gravity.CENTER), wrap, wrap, align = Gravity.CENTER_HORIZONTAL)
    fun renderEmoji() {
        emoji.text = selection ?: "Выбрать"
        emoji.contentDescription = if (selection == null) "Выбрать значок" else "Изменить значок"
        emoji.textSize = if (selection == null) 16f else 38f
        emoji.background = if (selection == null) shape(field, 16, stroke) else null
        emoji.text = styledEmoji(selection ?: "Выбрать", emoji.textSize)
        emoji.minimumWidth = 72.dp
        emoji.minimumHeight = if (selection == null) 50.dp else 72.dp
        emoji.pad(if (selection == null) 24 else 8, 8)
    }
    renderEmoji()
    emoji.tap { pickEmoji { selection = it; renderEmoji() } }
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
            icon == null -> pickEmoji { selection = it; renderEmoji() }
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
