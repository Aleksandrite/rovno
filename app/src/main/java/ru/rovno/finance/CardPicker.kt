package ru.rovno.finance

import android.text.InputType
import android.view.Gravity

internal fun MainActivity.cardSymbol(card: Card) = column().apply {
    minimumWidth = 46.dp
    minimumHeight = 32.dp
    background = pickerTone(card.color).panel(9)
    pad(6, 4)
    put(android.view.View(context).apply { background = shape(0x99ffffff.toInt(), 2) }, 13.dp, 4.dp)
    put(label("••••", 10, ink, align = Gravity.END).financeFont(700), top = 3)
}

internal fun MainActivity.pickCard(selected: String, default: Boolean = false, done: (Card?) -> Unit) {
    val sheet = Sheet(this, if (default) "Карта по умолчанию" else "Карта", finance = true)
    val group = choiceGroup(sheet.body)
    fun choose(card: Card?) {
        sheet.close()
        done(card)
    }
    choice(group, "Без карты", selected.isEmpty(), icon(R.drawable.ic_card, muted, 20, 38)) { choose(null) }
    val cards = preferences.cards
    for (card in cards) {
        choice(group, card.label, selected == card.label, cardSymbol(card),
            if (preferences.defaultId == card.id) "По умолчанию" else null, edit = {
                cardEditor(card, onDeleted = {
                    sheet.close()
                    if (!default && selected == card.label) done(null)
                }) { saved ->
                    sheet.close()
                    if (!default && selected == card.label) done(saved)
                }
            }) { choose(card) }
    }
    if (!default && selected.isNotBlank() && cards.none { it.label == selected }) {
        choice(group, selected, true, icon(R.drawable.ic_card, muted, 20, 38)) { sheet.close() }
    }
    sheet.financeAction("Добавить карту") {
        cardEditor(default = default || cards.isEmpty()) { saved ->
            sheet.close()
            if (!default) done(saved)
        }
    }
    sheet.show()
}

fun MainActivity.cardEditor(card: Card? = null, default: Boolean = preferences.cards.isEmpty(),
                            onDeleted: (() -> Unit)? = null, onSaved: ((Card) -> Unit)? = null) {
    val sheet = Sheet(this, if (card == null) "Новая карта" else "Изменить карту", finance = true)
    var color = card?.color ?: 0
    val preview = sheet.body.put(BalancePanel(this, finance = true).apply {
        background = pickerTone(color).panel(19)
        waveColor = 0x26ffffff
        pad(18, 16)
    }, top = 12)
    val header = preview.put(row())
    val title = header.put(label("", 18).financeFont(730), 0, wrap, 1f)
    header.put(icon(R.drawable.ic_card, ink, 24), 24.dp, 24.dp)
    val number = preview.put(figure("", 19).financeFont(630), top = 24)
    palette(sheet.body, "Цвет карты", color) {
        color = it
        preview.background = pickerTone(color).panel(19)
    }
    fun field(title: String, hint: String, value: String, length: Int): android.widget.EditText {
        sheet.body.put(label(title, 14, FinanceStyle.secondary).financeFont(), top = 14)
        return sheet.body.put(input(hint, value, limit = length).financeFont().apply {
            background = FinanceStyle.inputBox()
        }, top = 7)
    }
    val bank = field("Банк", "Название банка", card?.bank.orEmpty(), 60)
    val digits = field("Последние 4 цифры · необязательно", "0000", card?.digits.orEmpty(), 4)
    digits.inputType = InputType.TYPE_CLASS_NUMBER
    fun update() {
        title.text = bank.value.ifEmpty { "Банк" }
        number.text = "••••    ••••    ••••    " + digits.value.ifEmpty { "••••" }
    }
    bank.watch { update() }
    digits.watch { update() }
    update()
    val isDefault = sheet.body.put(financeSwitch("По умолчанию",
        if (card == null) default else card.id == preferences.defaultId).apply {
        background = FinanceStyle.inputBox()
        pad(14, 6)
    }, top = 16)
    if (card != null) deleteOption(sheet.body, "Удалить карту") {
        confirm("Удалить карту?", "В истории останется название карты на момент операции.", "Удалить") {
            sheet.commit({ deleteCard(card.id) }) {
                onDeleted?.invoke()
                refresh(true)
            }
        }
    }
    sheet.financeAction(if (card == null) "Добавить карту" else "Сохранить") {
        when {
            bank.value.isBlank() -> bank.invalid("Введите название банка")
            !digits.value.matches(Regex("[0-9]{0,4}")) -> digits.invalid("Укажите до 4 цифр")
            else -> {
                val model = Card(card?.id ?: 0, bank.value, digits.value, color)
                val select = isDefault.isChecked
                sheet.commit({ model.copy(id = saveCard(model, select)) }) { saved ->
                    onSaved?.invoke(saved)
                    refresh(true)
                }
            }
        }
    }
    sheet.show()
}
