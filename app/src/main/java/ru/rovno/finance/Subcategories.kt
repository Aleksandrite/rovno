package ru.rovno.finance

import android.view.Gravity


private fun MainActivity.subName(category: Category, names: List<String>, index: Int = -1,
        remove: (() -> Unit)? = null, done: (Sheet, String, Map<String, Int>) -> Unit) {
    val old = names.getOrNull(index).orEmpty()
    val edit = Sheet(this, if (index < 0) "Новая подкатегория" else "Изменить подкатегорию",
        finance = true, overline = label(category.name, 14, FinanceStyle.accent).financeFont())
    val visible = preferences.storeIcons && category.hasInitials()
    var tone = category.letterColors[old.subKey()] ?: 0
    edit.caption("Название")
    val box = edit.body.put(row().apply {
        background = FinanceStyle.inputBox()
        pad(10, 4)
    }, top = 7)
    val symbol = if (visible) box.put(android.widget.ImageView(this), 42.dp, 42.dp) else null
    val field = box.put(input("Название", old, limit = 60).financeFont().apply {
        background = null
        pad(10, 6)
    }, 0, wrap, 1f)
    fun preview() {
        symbol?.setImageDrawable(category.subIcon(field.value, true).copy(tone = tone).drawable(this))
    }
    preview()
    field.watch { preview() }
    if (visible) palette(edit.body, "Цвет буквы", tone, letters = true) {
        tone = it
        preview()
    }
    if (index >= 0) edit.text("Новое название появится и в прошлых операциях этой категории.")
    if (remove != null) deleteOption(edit.body, "Удалить подкатегорию") {
        confirm("Удалить подкатегорию?", "Операции останутся в истории.", "Удалить") {
            edit.close()
            remove()
        }
    }
    edit.financeAction(if (index < 0) "Добавить" else "Сохранить") {
        val value = field.value
        when {
            value.isBlank() || '\n' in value || '\r' in value -> field.invalid("Введите название в одну строку")
            value.subKey() == "без подкатегории" || names.indices.any {
                it != index && names[it].subKey() == value.subKey()
            } -> field.invalid("Такое название уже есть")
            else -> {
                val colors = category.letterColors.toMutableMap()
                colors.remove(old.subKey())
                if (tone > 1) colors[value.subKey()] = tone
                done(edit, value, colors)
            }
        }
    }
    edit.show()
    if (index < 0) field.requestFocus()
}

internal fun MainActivity.manageSubs(category: Category, selected: String = "",
                                     save: (Sheet, Category, String, List<Pair<String,String>>) -> Unit) {
    val editor = Sheet(this, "Подкатегории", finance = true,
        overline = label(category.name.ifBlank { "Новая категория" }, 14, FinanceStyle.accent).financeFont().apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
    var colors = category.letterColors
    val names = category.subOptions("").toMutableList()
    val renames = mutableListOf<Pair<String,String>>()
    var current = selected
    editor.financeAction("Готово") {
        save(editor, category.copy(letterColors = colors, subcategories = names.toList(), customSubs = true),
            current, renames.toList())
    }
    val add = editor.body.put(row().apply {
        gravity = Gravity.CENTER
        minimumHeight = 52.dp
        background = shape(tint(FinanceStyle.accent, 23), 16, tint(FinanceStyle.accent, 40))
        put(icon(R.drawable.ic_add, FinanceStyle.accent, 20), 20.dp, 20.dp)
        put(label("Добавить подкатегорию", 15, FinanceStyle.accent).financeFont(660), wrap, left = 8)
    }, top = 6)
    val list = entryGroup(editor.body, 12)
    val hint = editor.body.put(label("Переименование обновит и прошлые операции. При удалении записи останутся в истории.",
        14, FinanceStyle.secondary), top = 12)
    fun render() {
        list.removeAllViews()
        hint.visibility = if (names.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
        if (names.isEmpty()) {
            list.put(icon(R.drawable.ic_grid, FinanceStyle.accent, 26, 48, FinanceStyle.chip),
                48.dp, 48.dp, top = 20, align = Gravity.CENTER_HORIZONTAL)
            list.put(label("Пока нет подкатегорий", 16, ink, true, Gravity.CENTER), top = 10)
            list.put(label("Добавьте первую, чтобы разделить операции внутри категории.", 14,
                FinanceStyle.secondary, align = Gravity.CENTER).apply { setPadding(8.dp, 0, 8.dp, 20.dp) }, top = 4)
        }
        val updated = category.copy(letterColors = colors)
        for ((i,title) in names.withIndex()) {
            val line = list.put(row().apply { minimumHeight = 66.dp })
            if (preferences.storeIcons && category.hasInitials()) {
                line.put(subImage(updated.subIcon(title, true)), 38.dp, 38.dp)
            }
            line.put(label(title, 16, if (title == current) FinanceStyle.accent else ink).financeFont(610).apply {
                pad(0, 10)
            }, 0, wrap, 1f, left = if (line.childCount > 0) 10 else 0)
            fun rename() = subName(category.copy(letterColors=colors),names,i) { edit,value,changed ->
                colors = changed
                if (current.subKey()==title.subKey()) current=value
                if (title != value) renames.add(title to value)
                names[i]=value
                edit.close()
                render()
            }
            line.tap { rename() }
            line.put(financeButton(R.drawable.ic_edit, "Изменить $title", ::rename), 42.dp, 42.dp, left = 6)
            line.put(roundButton(R.drawable.ic_delete,"Удалить $title",{
                confirm("Удалить подкатегорию?","«$title» исчезнет из списка. Операции останутся в истории.","Удалить") {
                    if (current==title) current=""
                    names.removeAt(i)
                    render()
                }
            }, FinanceStyle.peach), 42.dp, 42.dp, left = 6)
            if (i < names.lastIndex) list.divider().setBackgroundColor(FinanceStyle.border)
        }
    }
    add.setOnClickListener {
        subName(category.copy(letterColors=colors),names) { edit,value,changed ->
            colors = changed
            names.add(0,value)
            edit.close()
            render()
        }
    }
    render()
    editor.show()
}

internal fun MainActivity.editSavedSubs(category: Category, selected: String = "",
                                        done: (Category,String) -> Unit = { _,_ -> }) {
    manageSubs(category,selected) { editor,updated,current,renames ->
        editor.commit({ saveCategory(updated, renames = renames) }) {
            updateSubFilters(category.id, renames)
            done(updated,current)
            refresh(true)
        }
    }
}

internal fun MainActivity.updateSubFilters(id: Long, changes: List<Pair<String,String>>) {
    if (statsCategoryId == id) for ((old, next) in changes)
        if (statsSubcategory?.subKey() == old.subKey()) statsSubcategory = next
    reviseHistorySub(id, changes)
}

internal fun MainActivity.pickSub(category: Category, selected: String, done: (Category,String) -> Unit) {
    val sheet = Sheet(this, "Подкатегория", finance = true,
        overline = label(category.name, 14, FinanceStyle.accent).financeFont())
    val subs = category.subOptions(selected)
    val search = sheet.body.put(input("Найти подкатегорию").financeFont().apply {
        background = FinanceStyle.inputBox()
        setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0)
        compoundDrawablePadding = 10.dp
        compoundDrawablesRelative.first()?.setTint(FinanceStyle.secondary)
    }, top = 12)
    val list = choiceGroup(sheet.body)
    fun change(index: Int) {
        val old = subs.getOrNull(index)
        val remove: (() -> Unit)? = old?.let { name -> {
            val updated = category.copy(subcategories = subs - name, customSubs = true)
            sheet.commit({ saveCategory(updated) }) {
                done(updated, if (selected == name) "" else selected)
                refresh(true)
            }
        } }
        subName(category, subs, index, remove) { edit, value, colors ->
            val names = subs.toMutableList()
            if (old == null) names.add(0, value) else names[index] = value
            val renames = if (old != null && old != value) listOf(old to value) else emptyList()
            val updated = category.copy(subcategories = names, customSubs = true, letterColors = colors)
            edit.commit({ saveCategory(updated, renames = renames) }) {
                sheet.close()
                updateSubFilters(category.id, renames)
                done(updated, if (old == null || old == selected) value else selected)
                refresh(true)
            }
        }
    }
    fun render() {
        list.removeAllViews()
        val query = search.value.subKey()
        for ((i, value) in (listOf("") + subs).withIndex()) {
            val title = value.ifEmpty { "Без подкатегории" }
            if (!title.subKey().contains(query)) continue
            val symbol = if (value.isNotEmpty() && preferences.storeIcons && category.hasInitials())
                subImage(category.subIcon(value, true)).apply { minimumWidth = 38.dp; minimumHeight = 38.dp }
            else icon(R.drawable.ic_grid, FinanceStyle.secondary, 19, 38)
            val edit: (() -> Unit)? = if (i == 0 || category.archived) null else ({ change(i-1) })
            choice(list, title, value == selected, symbol, edit = edit) {
                sheet.close()
                done(category, value)
            }
        }
        if (list.childCount == 0) list.put(label("Ничего не найдено", 15, muted).apply { pad(14) })
    }
    search.watch { render() }
    render()
    if (!category.archived) {
        sheet.body.put(label("Управлять", 14, FinanceStyle.accent, align = Gravity.CENTER).financeFont().apply {
            tap {
                sheet.close()
                editSavedSubs(category,selected) { updated, current ->
                    done(updated,current)
                    pickSub(updated,current,done)
                }
            }
        }, fill, 44.dp)
        sheet.financeAction("Добавить подкатегорию") { change(-1) }
    }
    sheet.show()
}
