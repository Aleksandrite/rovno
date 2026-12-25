package ru.rovno.finance

import android.text.InputType
import android.view.View
import android.widget.Switch

fun MainActivity.toggle(title: String, enabled: Boolean) = Switch(this).apply {
    text = title
    textSize = 15f
    setTextColor(ink)
    minimumHeight = 48.dp
    switchPadding = 12.dp
    isChecked = enabled
}

fun MainActivity.settings(): View = header().apply {
    val cards = put(panel().apply { pad(16, 16) }, top = 22)
    val top = cards.put(row())
    top.put(label("Мои карты", 20, ink, true), 0, wrap, 1f)
    top.put(roundButton(R.drawable.ic_add, "Добавить карту", { cardEditor() }), 40.dp, 40.dp)
    cards.put(label("Карта по умолчанию", 14, muted), top = 14)
    val current = preferences.defaultCard
    cards.put(picker(current?.label ?: "Без карты", bankIcon(current?.bank.orEmpty()), 28) {
        val options = listOf("Без карты") + preferences.cards.map { it.label } + "Добавить карту"
        choose("Карта по умолчанию", options, preferences.cards.indexOf(current) + 1,
            leading = { preferences.cards.getOrNull(it - 1)?.let { card -> bankIcon(card.bank) } }) { index ->
            if (index == options.lastIndex) cardEditor(default = true)
            else {
                val id = preferences.cards.getOrNull(index - 1)?.id ?: 0L
                query({ setDefault(id) }) { refresh(true) }
            }
        }
    }.first, top = 7)
    if (preferences.cards.isEmpty()) {
        cards.put(label("Добавьте карту, чтобы автоматически подставлять её в новые операции.", 14, muted), top = 14)
        cards.put(button("Добавить карту") { cardEditor() }, top = 12)
    } else for (card in preferences.cards) {
        cards.divider(14)
        val item = cards.put(row().apply { tap { cardEditor(card) } }, top = 12)
        item.put(bankIcon(card.bank, 38, card == current), 38.dp, 38.dp)
        item.put(label(card.label, 16, ink, true), 0, wrap, 1f, left = 12)
        item.put(icon(R.drawable.ic_edit, muted, 20, 40, description = "Изменить карту"), 40.dp, 40.dp)
    }

    val location = put(panel().apply { pad(18, 12) }, top = 14)
    val locationHeading = location.put(row())
    locationHeading.put(icon(R.drawable.ic_location, blue, 22), 22.dp, 22.dp)
    locationHeading.put(toggle("Геометки расходов", preferences.expenseLocations).apply {
        setOnCheckedChangeListener { _, checked ->
            query({ setExpenseLocations(checked) }, { refresh(true) }) { refresh(true) }
        }
    }, 0, wrap, 1f, left = 10)
    location.put(label("Добавлять место покупки к новым расходам. Координаты хранятся на телефоне. При отключении прежние метки сохранятся.", 14, muted), top = 3)
    location.put(label("Открывать геометки в",14,ink,true),top=14)
    location.put(segment(MapApp.entries.map { it.label },mapApp.ordinal) { mapApp=MapApp.entries[it] },top=6)
    location.put(label("Для карты и уточнения магазина загружаются участки OpenFreeMap. При открытии метки приложение карт получает координаты точки.",13,muted),top=8)

    val appearance = put(panel().apply { pad(18, 12) }, top = 14)
    appearance.put(toggle("Значки магазинов", preferences.storeIcons).apply {
        setOnCheckedChangeListener { _, checked ->
            query({ setStoreIcons(checked) }, { refresh(true) }) { refresh(true) }
        }
    })
    appearance.put(label("Показывать логотипы магазинов, маркетплейсов и ресторанов при выборе подкатегории.", 14, muted), top = 3)
    put(csvPanel(), top = 14)

    val security = put(panel().apply { pad(18, 18) }, top = 14)
    security.put(label("Удаление категорий", 19, ink, true))
    security.put(toggle("Письменное подтверждение", preferences.requireWord).apply {
        setOnCheckedChangeListener { _, checked ->
            query({ setRequireWord(checked) }, { refresh(true) }) { refresh(true) }
        }
    }, top = 10)
    security.put(label("Запрашивать слово «удалить». Сохранить ли записи, приложение спросит в любом случае.",
        14, muted))
    val info = put(row().apply { pad(10, 8) }, top = 14)
    info.put(icon(R.drawable.ic_shield, muted, 21), 21.dp, 21.dp)
    info.put(label("Данные хранятся на устройстве. Все суммы в рублях.", 13, muted), 0, wrap, 1f, left = 10)
}

fun MainActivity.cardEditor(card: Card? = null, default: Boolean = preferences.cards.isEmpty(),
                            onSaved: ((Card) -> Unit)? = null) {
    val sheet = Sheet(this, if (card == null) "Новая карта" else "Изменить карту")
    sheet.caption("Банк")
    val bank = sheet.body.put(input("Название банка", card?.bank.orEmpty(), limit = 60), top = 6)
    sheet.caption("Последние 4 цифры • необязательно")
    val digits = sheet.body.put(input("0000", card?.digits.orEmpty(), limit = 4).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
    }, top = 6)
    val current = card != null && card.id == preferences.defaultId
    val isDefault = sheet.body.put(toggle("По умолчанию", if (card == null) default else current), top = 12)
    sheet.action("Сохранить") {
        when {
            bank.value.isBlank() -> bank.invalid("Введите название банка")
            !digits.value.matches(Regex("[0-9]{0,4}")) -> digits.invalid("Укажите до 4 цифр")
            else -> {
                val model = Card(card?.id ?: 0, bank.value, digits.value)
                val select = isDefault.isChecked
                sheet.commit({
                    val id = saveCard(model, select)
                    model.copy(id = id)
                }) { saved ->
                    onSaved?.invoke(saved)
                    refresh(true)
                }
            }
        }
    }
    if (card != null) sheet.body.put(button("Удалить карту", danger = true) {
        confirm("Удалить карту?", "В истории останется название карты на момент операции.", "Удалить") {
            sheet.commit({ deleteCard(card.id) })
        }
    }, top = 10)
    sheet.show()
}
