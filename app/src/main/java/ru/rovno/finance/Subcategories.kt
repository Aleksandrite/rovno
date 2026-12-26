package ru.rovno.finance

import android.view.Gravity


private fun MainActivity.subName(names: List<String>, index: Int = -1, done: (Sheet,String) -> Unit) {
    val edit = Sheet(this,if (index<0) "Новая подкатегория" else "Изменить подкатегорию")
    val field = edit.body.put(input("Название",names.getOrNull(index).orEmpty(),limit=60),top=4)
    edit.action(if (index<0) "Добавить" else "Сохранить") {
        val value = field.value
        when {
            value.isBlank() || '\n' in value || '\r' in value -> field.invalid("Введите название в одну строку")
            value.subKey() == "без подкатегории" || names.indices.any {
                it != index && names[it].subKey() == value.subKey()
            } -> field.invalid("Такое название уже есть")
            else -> done(edit,value)
        }
    }
    edit.show()
    field.requestFocus()
}

internal fun MainActivity.manageSubs(category: Category, selected: String = "",
                                     save: (Sheet, Category, String, List<Pair<String,String>>) -> Unit) {
    val editor = Sheet(this,"Подкатегории")
    val names = category.subOptions("").toMutableList()
    val renames = mutableListOf<Pair<String,String>>()
    var current = selected
    val top = editor.body.put(row())
    top.put(label(category.name.ifBlank { "Новая категория" },16,ink,true),0,wrap,1f)
    top.put(button("Готово",true) {
        save(editor,category.copy(subcategories=names.toList(),customSubs=true),current,renames.toList())
    }.apply { minimumHeight=42.dp; pad(14,8) },wrap,left=8)
    editor.text("Новое название появится и в прошлых операциях этой категории. Удаление уберёт только вариант из списка.")
    val add = editor.body.put(button("＋  Добавить подкатегорию") {},top=14)
    val list = editor.body.put(column(),top=8)
    fun render() {
        list.removeAllViews()
        if (names.isEmpty()) list.put(label("Список пуст",15,muted,false,Gravity.CENTER),top=16)
        for ((i,title) in names.withIndex()) {
            val line = list.put(row().apply { minimumHeight=58.dp },top=3)
            val logo = category.storeLogo(title,preferences.storeIcons)
            val hasIcon = line.addSubIcon(category, title, logo, preferences.storeIcons)
            val text = line.put(label(title,16,if (title==current) blue else ink),
                0,wrap,1f,left=if (hasIcon) 10 else 0)
            fun rename() = subName(names,i) { edit,value ->
                if (current.subKey()==title.subKey()) current=value
                if (title != value) renames.add(title to value)
                names[i]=value
                edit.close()
                render()
            }
            text.tap { rename() }
            line.put(roundButton(R.drawable.ic_edit,"Изменить $title",::rename),40.dp,40.dp,left=6)
            line.put(roundButton(R.drawable.ic_delete,"Удалить $title",{
                confirm("Удалить подкатегорию?","«$title» исчезнет из списка. Операции останутся в истории.","Удалить") {
                    if (current==title) current=""
                    names.removeAt(i)
                    render()
                }
            },coral),40.dp,40.dp,left=9)
            if (i<names.lastIndex) list.divider()
        }
    }
    add.setOnClickListener {
        subName(names) { edit,value ->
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
    val sheet = Sheet(this,"Подкатегория")
    val subs = category.subOptions(selected)
    if (!category.archived) {
        val top = sheet.body.put(row())
        top.put(button("＋  Добавить") {
            subName(subs) { edit,value ->
                val updated = category.copy(subcategories=listOf(value)+category.subOptions(""),customSubs=true)
                edit.commit({ saveCategory(updated) }) {
                    sheet.close()
                    done(updated,value)
                    refresh(true)
                }
            }
        },0,wrap,1f)
        top.put(button("Управлять") {
            sheet.close()
            editSavedSubs(category,selected) { updated, current ->
                done(updated,current)
                pickSub(updated,current,done)
            }
        },0,wrap,1f,left=10)
        sheet.body.divider(12)
    }
    val list = sheet.body.put(column(),top=6)
    fun option(value: String) {
        val active = value==selected
        val line = list.put(row().apply {
            if (active) background=shape(tint(blue,28),14)
            pad(12,12)
            minimumHeight=48.dp
            tap { sheet.close(); done(category,value) }
        })
        val logo = category.storeLogo(value,preferences.storeIcons)
        val hasIcon = line.addSubIcon(category, value, logo, preferences.storeIcons)
        line.put(label(value.ifBlank { "Без подкатегории" },16,if (active) blue else ink,true),
            0,wrap,1f,left=if(hasIcon) 12 else 0)
        if (active) line.put(icon(R.drawable.ic_done,blue,22),22.dp,22.dp)
    }
    option("")
    subs.forEach(::option)
    sheet.show()
}

private fun android.widget.LinearLayout.addSubIcon(category: Category, title: String, logo: Int?, enabled: Boolean): Boolean {
    val image = when {
        logo != null -> context.brandIcon(logo)
        enabled && title.isNotBlank() && category.isDining() -> {
            val kind = ProductKind.identify(title)
            context.productIcon(if (kind == ProductKind.OTHER) ProductKind.MEAL else kind).apply { textSize = 18f }
        }
        else -> return false
    }
    put(image, 28.dp, 28.dp)
    return true
}
