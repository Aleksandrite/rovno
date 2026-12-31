package ru.rovno.finance

import android.content.res.ColorStateList
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import java.math.BigDecimal
import java.time.format.DateTimeFormatter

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

private fun MainActivity.pickCategoryIcon(selected: String?, onChosen: (String) -> Unit) {
    val sheet = Sheet(this, "Выберите значок", finance = true)
    val search = sheet.body.put(input("Поиск по названию").financeFont(550).apply {
        background = FinanceStyle.inputBox()
        setHintTextColor(FinanceStyle.secondary)
    }, top = 6)
    val grid = sheet.body.put(column(), top = 10)
    val columns = ((resources.configuration.screenWidthDp - 40) / 52).coerceIn(4, 8)
    fun render() {
        grid.removeAllViews()
        val query = search.value
        val icons = financeArt.filterValues { it.title.contains(query, ignoreCase = true) }
        if (icons.isEmpty()) {
            grid.put(label("Значки не найдены", 15, FinanceStyle.secondary).financeFont(550), top = 12)
        }
        for (line in icons.keys.chunked(columns)) {
            val bar = grid.put(row(), top = 4)
            for (id in line) {
                val slot = bar.put(column().apply { gravity = Gravity.CENTER }, 0, 52.dp, 1f)
                if (id == selected) slot.background = shape(0x10c0c6ff, 16, FinanceStyle.accent)
                slot.put(FinanceGlass(this, id).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, 44.dp, 44.dp)
                slot.contentDescription = "Значок «${categoryArt(id).title}»"
                slot.isSelected = id == selected
                slot.tap { onChosen(id); sheet.closeAnimated() }
            }
            repeat(columns - line.size) { bar.put(View(this), 0, 1, 1f) }
        }
    }
    search.watch { render() }
    render()
    sheet.show()
}

private fun MainActivity.categoryIconSlot(): FrameLayout = FrameLayout(this).apply {
    clipChildren = false
    addView(icon(R.drawable.ic_edit, 0xff242640.toInt(), 14, 26).apply {
        background = shape(FinanceStyle.accent, 13, 0xff21222b.toInt()).apply {
            setStroke(2.dp, 0xff21222b.toInt())
        }
    }, FrameLayout.LayoutParams(26.dp, 26.dp, Gravity.BOTTOM or Gravity.END).apply {
        setMargins(0, 0, -4.dp, -4.dp)
    })
}

private fun MainActivity.categoryShopping(parent: LinearLayout, enabled: Boolean): Switch {
    parent.divider().setBackgroundColor(FinanceStyle.border)
    val bar = parent.put(row().apply { minimumHeight = 68.dp })
    bar.put(icon(R.drawable.ic_basket, FinanceStyle.accent, 22), 22.dp, 22.dp)
    val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
    val trackColors = ColorStateList(states, intArrayOf(FinanceStyle.accent, 0xff535563.toInt()))
    val toggle = bar.put(toggle("Покупки со списком товаров", enabled).financeFont(550).apply {
        trackDrawable = shape(0, 13).apply {
            setSize(43.dp, 25.dp)
            color = trackColors
        }
        thumbDrawable = shape(0, 13).apply {
            setSize(25.dp, 25.dp)
            color = ColorStateList(states, intArrayOf(0xff26273c.toInt(), 0xffeef0fa.toInt()))
            setStroke(3.dp, trackColors)
        }
        switchMinWidth = 43.dp
    }, 0, wrap, 1f, left = 12)
    bar.setOnClickListener { toggle.performClick() }
    bar.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    return toggle
}

fun MainActivity.categoryEditor(kind: Kind, category: Category? = null, currentPlan: BigDecimal = BigDecimal.ZERO) {
    val income = kind == Kind.INCOME
    val overline = row().apply {
        put(icon(if (income) R.drawable.ic_in else R.drawable.ic_out,
            if (income) FinanceStyle.mint else FinanceStyle.peach, 16), 16.dp, 16.dp)
        put(label(kind.title, 14, 0xffdedee8.toInt()).financeFont(550), wrap, left = 6)
    }
    val sheet = Sheet(this, if (category == null) "Новая категория" else "Изменить категорию",
        finance = true, overline = overline)
    val month = period.month
    val annual = period.yearMode
    val identity = sheet.body.put(row().apply { clipChildren = false }, top = 19)
    val iconSlot = identity.put(categoryIconSlot(), 65.dp, 65.dp)
    var selection = category?.icon
    fun renderIcon() {
        val id = selection
        if (iconSlot.childCount > 1) iconSlot.removeViewAt(0)
        val tile = if (id == null) icon(R.drawable.ic_add, FinanceStyle.accent, 28, 64).apply {
            background = FinanceStyle.inputBox()
        } else FinanceGlass(this, id).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        iconSlot.addView(tile, 0, FrameLayout.LayoutParams(fill, fill))
        iconSlot.contentDescription = if (id == null) "Выбрать значок" else "Значок «${categoryArt(id).title}»"
    }
    fun chooseIcon() = pickCategoryIcon(selection) { selection = it; renderIcon() }
    iconSlot.tap { chooseIcon() }
    renderIcon()

    val nameBox = identity.put(column().apply {
        background = FinanceStyle.inputBox()
        minimumHeight = 68.dp
        gravity = Gravity.CENTER_VERTICAL
        pad(15, 8)
    }, 0, wrap, 1f, left = 17)
    val nameLabel = nameBox.put(label("Название", 12, FinanceStyle.secondary).financeFont(550))
    val example = if (income) "Например, Премия" else "Например, Спорт"
    val name = nameBox.put(input(example, category?.name.orEmpty(), limit = 48).apply {
        id = View.generateViewId()
        background = null
        minimumHeight = 0
        textSize = 18f
        includeFontPadding = false
        setHintTextColor(FinanceStyle.secondary)
        financeFont(650)
        pad(0, 2)
    }, top = 2)
    name.watch { if (name.error != null && name.value.isNotBlank()) name.error = null }
    nameLabel.labelFor = name.id
    nameBox.setOnClickListener {
        name.requestFocus()
        getSystemService(InputMethodManager::class.java)?.showSoftInput(name, InputMethodManager.SHOW_IMPLICIT)
    }
    nameBox.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO

    val planTitle = when {
        annual -> if (income) "План доходов на год" else "Годовой лимит"
        income -> "План доходов на месяц"
        else -> "План расходов на месяц"
    }
    val caption = sheet.body.put(label(planTitle, 14, 0xffc9cbd9.toInt()).financeFont(600), top = 29)
    val initialPlan = if (currentPlan.signum() > 0) currentPlan.exact() else ""
    val plan = moneyInput(sheet.body, "Без плана", initialPlan, top = 8, size = 22,
        showCurrency = true, allowZero = true, finance = true).amount
    plan.id = View.generateViewId()
    plan.watch { if (plan.error != null) plan.error = null }
    caption.labelFor = plan.id
    val note = if (annual) "Только на ${month.year} год. Месячные планы не изменятся."
        else "С ${month.format(DateTimeFormatter.ofPattern("MMMM yyyy", russian))} до следующего изменения"
    val hint = sheet.body.put(row(), top = 12)
    hint.put(icon(R.drawable.ic_date, FinanceStyle.secondary, 15), 15.dp, 15.dp)
    hint.put(label(note, 13, FinanceStyle.secondary).financeFont(550), 0, wrap, 1f, left = 6)

    val original = category ?: Category(0, kind, "", "")
    var draft = original
    val renames = mutableListOf<Pair<String, String>>()
    var shopping: Switch? = null
    if (!draft.debt) {
        val options = sheet.body.put(column().apply {
            background = shape(0x09ffffff, 18, FinanceStyle.border)
            pad(14, 0)
        }, top = 28)
        val subs = options.put(row().apply { minimumHeight = 68.dp })
        subs.put(icon(R.drawable.ic_grid, FinanceStyle.accent, 21), 21.dp, 21.dp)
        val lines = subs.put(column().apply { pad(0, 8) }, 0, wrap, 1f, left = 12)
        lines.put(label("Подкатегории").financeFont(550))
        val summary = lines.put(label("", 13, FinanceStyle.secondary).financeFont(550).single(), top = 4)
        val add = subs.put(label("Добавить", 15, FinanceStyle.accent).financeFont(600), wrap, left = 6)
        val next = subs.put(icon(R.drawable.ic_next, FinanceStyle.secondary, 18), 18.dp, 18.dp, left = 6)
        if (!income) shopping = categoryShopping(options, original.shopping)
        fun update() {
            val names = draft.subOptions("")
            val suffix = if (names.size > 3) "  +${names.size - 3}" else ""
            summary.text = names.take(3).joinToString(" · ", postfix = suffix)
            summary.visibility = if (names.isEmpty()) View.GONE else View.VISIBLE
            next.visibility = summary.visibility
            add.visibility = if (names.isEmpty()) View.VISIBLE else View.GONE
        }
        subs.contentDescription = "Редактировать подкатегории"
        subs.tap {
            val model = draft.copy(name = name.value, icon = selection.orEmpty(), shopping = shopping?.isChecked == true)
            manageSubs(model) { editor, updated, _, changes ->
                renames.addAll(changes)
                draft = updated
                update()
                editor.close()
            }
        }
        update()
    }
    sheet.hasUnsavedChanges = {
        name.value != original.name || selection != category?.icon ||
            plan.value.replace(" ", "") != initialPlan || (shopping?.isChecked == true) != original.shopping ||
            draft.subcategories != original.subcategories || renames.isNotEmpty()
    }
    sheet.financeAction(if (category == null) "Создать категорию" else "Сохранить") {
        val target = when {
            plan.value.isBlank() || plan.value.replace(" ", "").matches(Regex("0+([.,]0*)?")) -> BigDecimal.ZERO
            else -> parseAmount(plan.value)
        }
        val icon = selection
        when {
            name.value.isBlank() -> name.invalid("Введите название")
            icon == null -> chooseIcon()
            target == null -> plan.invalid("Введите сумму или оставьте поле пустым")
            else -> {
                val updated = draft.copy(name = name.value, icon = icon, shopping = shopping?.isChecked == true)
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
