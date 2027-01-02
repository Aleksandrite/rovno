package ru.rovno.finance

import android.view.Gravity
import android.view.View
import android.widget.*

internal enum class SettingsSection(val title: String, val icon: Int) {
    SECURITY("Вход и безопасность", R.drawable.ic_shield),
    APPEARANCE("Внешний вид", R.drawable.settings_brush),
    CARDS("Мои карты", R.drawable.ic_card),
    LOCATION("Местоположение", R.drawable.ic_location),
    BACKUP("Резервные копии", R.drawable.settings_folder),
    TRAINING("Распознавание чеков", R.drawable.ic_scan),
    CSV("Операции в CSV", R.drawable.ic_debts)
}

fun MainActivity.toggle(title: String, enabled: Boolean) = Switch(this).apply {
    text = title
    textSize = 15f
    setTextColor(ink)
    minimumHeight = 48.dp
    switchPadding = 12.dp
    isChecked = enabled
}

internal fun MainActivity.settingsShield() = ImageView(this).apply {
    setImageResource(R.drawable.settings_shield)
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

internal fun MainActivity.settingPanel(parent: LinearLayout) =
    parent.put(panel().apply { pad(15, 1) }, top = 12)

internal fun MainActivity.settingRow(parent: LinearLayout, res: Int, title: String, detail: String? = null,
                                     tile: Boolean = false, action: (() -> Unit)? = null): LinearLayout {
    if (parent.childCount > 0) parent.divider().setBackgroundColor(FinanceStyle.border)
    val line = parent.put(row().apply {
        minimumHeight = if (tile) 67.dp else 55.dp
        pad(0, 11)
        if (action != null) tap(action)
    })
    val size = if (tile) 38 else 21
    line.put(icon(res, FinanceStyle.accent, 21, size).apply {
        if (tile) background = shape(0x15c0c6ff, 13)
    }, size.dp, size.dp)
    val text = line.put(column(), 0, wrap, 1f, left = 11)
    text.put(label(title, 15).financeFont(630))
    if (detail != null) text.put(label(detail, 13, muted), top = 3)
    if (action != null) line.put(icon(R.drawable.ic_next, muted, 16), 16.dp, 16.dp, left = 6)
    return line
}

internal fun MainActivity.settingSwitch(parent: LinearLayout, res: Int, title: String, state: Boolean,
                                        detail: String, change: (Boolean) -> Unit): Switch {
    if (parent.childCount > 0) parent.divider().setBackgroundColor(FinanceStyle.border)
    val line = parent.put(row().apply { pad(0, 9) })
    line.put(icon(res, FinanceStyle.accent, 21), 21.dp, 21.dp)
    val group = line.put(column(), 0, wrap, 1f, left = 11)
    val control = group.put(financeSwitch(title, state).apply {
        minimumHeight = 36.dp
        setOnCheckedChangeListener { _, checked -> change(checked) }
    })
    group.put(label(detail, 13, muted), top = 2)
    line.setOnClickListener { if (control.isEnabled) control.performClick() }
    line.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    return control
}

internal fun MainActivity.settingsHint(parent: LinearLayout, text: String, warning: Boolean = false) {
    val line = parent.put(row().apply {
        background = shape(if (warning) 0x16ff9981 else 0x0db6bdff, 16, FinanceStyle.border)
        pad(14)
    }, top = 14)
    line.put(icon(if (warning) R.drawable.ic_info else R.drawable.ic_shield,
        if (warning) coral else blue, 20), 20.dp, 20.dp, align = Gravity.TOP)
    line.put(label(text, 13, if (warning) 0xffffc1af.toInt() else 0xffced1e7.toInt()), 0, wrap, 1f, left = 10)
}

internal fun MainActivity.settingsHero(parent: LinearLayout, caption: String, title: String,
                                       subtitle: String, art: String? = null): LinearLayout {
    val panel = parent.put(BalancePanel(this, finance = true).apply { pad(17) }, top = 12)
    val line = panel.put(row())
    val content = line.put(column(), 0, wrap, 1f)
    content.put(label(caption, 14, muted))
    content.put(label(title, 22, ink, true).financeFont(760), top = 4)
    if (subtitle.isNotBlank()) content.put(label(subtitle, 13, muted), top = 4)
    line.put(if (art == null) settingsShield() else FinanceGlass(this, art), 58.dp, 58.dp, left = 10)
    return content
}

private fun MainActivity.sectionTitle(parent: LinearLayout, title: String) =
    parent.put(label(title, 17, ink, true), top = 18, left = 2)

private fun MainActivity.settingsHome(): View = header().apply {
    val shield = put(BalancePanel(context, finance = true).apply {
        pad(16)
        tap { openSettings(SettingsSection.SECURITY) }
    }, top = 15)
    val line = shield.put(row())
    line.put(settingsShield(), 55.dp, 60.dp)
    val heading = line.put(column(), 0, wrap, 1f, left = 12)
    heading.put(label(SettingsSection.SECURITY.title, 19, ink, true))
    val pin = access.store.enabled
    val state = heading.put(row(), top = 5)
    state.put(View(context).apply { background = shape(if (pin) FinanceStyle.mint else muted, 4) }, 7.dp, 7.dp)
    state.put(label(if (pin) "PIN-код включён" else "Без PIN-кода", 13, muted), left = 7)
    line.put(icon(R.drawable.ic_next, muted, 16), 16.dp, 16.dp)
    fun item(group: LinearLayout, section: SettingsSection, detail: String) {
        settingRow(group, section.icon, section.title, detail, tile = true) { openSettings(section) }
    }
    sectionTitle(this, "Приложение")
    val app = settingPanel(this)
    item(app, SettingsSection.APPEARANCE, "Баланс, значки и карточки")
    item(app, SettingsSection.CARDS, preferences.defaultCard?.let { "Основная · " + it.label } ?: "Без карты по умолчанию")
    item(app, SettingsSection.LOCATION, (if (preferences.expenseLocations) "Геометки включены" else "Геометки выключены") + " · " + mapApp.label)
    sectionTitle(this, "Данные")
    val data = settingPanel(this)
    item(data, SettingsSection.BACKUP, backupSummary())
    item(data, SettingsSection.TRAINING, if (samples.enabled) "Автоотправка включена" else "Отправка снимков выключена")
    item(data, SettingsSection.CSV, "Импорт и экспорт")
    put(label("Ровно · Версия ${BuildConfig.VERSION_NAME}", 13, muted, align = Gravity.CENTER), top = 16)
}

fun MainActivity.settings(): View {
    val section = settingsSection ?: return settingsHome()
    val body = column().apply { setPadding(16.dp, 16.dp, 16.dp, 30.dp) }
    val top = body.put(row())
    top.put(financeButton(R.drawable.ic_back, "Назад") { openSettings() }, 42.dp, 42.dp)
    top.put(label(section.title, if (compactEntry) 19 else 22, ink, true), 0, wrap, 1f, left = 12)
    when (section) {
        SettingsSection.SECURITY -> securitySettings(body)
        SettingsSection.APPEARANCE -> appearanceSettings(body)
        SettingsSection.CARDS -> {
            top.put(financeButton(R.drawable.ic_add, "Добавить карту") { cardEditor() }, 42.dp, 42.dp)
            cardSettings(body)
        }
        SettingsSection.LOCATION -> locationSettings(body)
        SettingsSection.BACKUP -> backupSettings(body)
        SettingsSection.TRAINING -> trainingSettings(body)
        SettingsSection.CSV -> csvSettings(body)
    }
    return body
}

private fun MainActivity.securitySettings(body: LinearLayout) {
    val pin = access.store.enabled
    settingsHero(body, "Защита входа", if (pin) "PIN-код включён" else "Без PIN-кода",
        if (pin) "При запуске и возврате в приложение" else "Установите код из 6 цифр")
    if (pin) {
        val actions = settingPanel(body)
        settingRow(actions, R.drawable.settings_lock, "Изменить PIN-код") { access.show(PinAction.CHANGE) }
        settingRow(actions, R.drawable.settings_unlock, "Отключить PIN-код") { access.show(PinAction.DISABLE) }
    } else body.put(button("Установить PIN-код", true) { access.show(PinAction.ENABLE) }, top = 12)
    sectionTitle(body, "Видимость сумм")
    val privacyPanel = settingPanel(body)
    settingSwitch(privacyPanel, R.drawable.ic_eye, "Скрывать суммы", privacy.hidden,
        "В деталях и при изменении записи суммы остаются видны.") { privacy.setHidden(it, fromSettings = true) }
    settingSwitch(privacyPanel, R.drawable.settings_flip, "Переворот телефона", privacy.enabled,
        if (privacy.available) "Поверните телефон экраном вниз на полсекунды. Повторите жест, чтобы вернуть суммы."
        else "Нет акселерометра. Используйте кнопку с глазом.", privacy::configure).isEnabled = privacy.available
    sectionTitle(body, "Удаление категорий")
    settingSwitch(settingPanel(body), R.drawable.ic_delete, "Письменное подтверждение", preferences.requireWord,
        "Запрашивать слово «удалить». Выбор, что делать с записями, останется в любом случае.", ::changeRequireWord)
}

private fun MainActivity.appearanceSettings(body: LinearLayout) {
    val preview = body.put(BalancePanel(this, finance = true).apply { pad(16) }, top = 14)
    val top = preview.put(row())
    val totals = top.put(column(), 0, wrap, 1f)
    totals.put(label("Пример баланса", 14, muted))
    totals.put(figure(amountText("60770.19".toBigDecimal()), 28), top = 4)
    val decor = top.put(FinanceGlass(this, "fin:save"), 48.dp, 48.dp)
    decor.alpha = if (showDecor && !privacy.hidden) 1f else 0f
    preview.divider(12).setBackgroundColor(FinanceStyle.border)
    val icons = preview.put(row(), top = 12)
    val badges = listOf("cart" to "П", "bag" to "О", "burger" to "К").map { (art, letter) ->
        val holder = icons.put(FrameLayout(this), 52.dp, 52.dp, left = if (icons.childCount == 0) 0 else 17)
        holder.addView(FinanceGlass(this, "fin:$art"), 48.dp, 48.dp)
        val badge = label(letter, 14, FinanceStyle.accent, true, Gravity.CENTER).apply {
            background = shape(0xff393954.toInt(), 12, FinanceStyle.bar)
            alpha = if (preferences.storeIcons) 1f else 0f
        }
        holder.addView(badge, FrameLayout.LayoutParams(23.dp, 23.dp, Gravity.END or Gravity.BOTTOM))
        badge
    }
    val options = settingPanel(body)
    settingSwitch(options, R.drawable.settings_star, "Визуализация накоплений", showDecor,
        "Украшения меняются вместе с балансом и исчезают, когда сумма скрыта.") {
        getSharedPreferences("balance", 0).edit().putBoolean("hideDecor", !it).apply()
        decor.animate().alpha(if (it && !privacy.hidden) 1f else 0f).setDuration(200).start()
    }
    settingSwitch(options, R.drawable.ic_grid, "Буквы подкатегорий", preferences.storeIcons,
        "На значках магазинов, маркетплейсов и кафе.") { enabled ->
        changeStoreIcons(enabled)
        badges.forEach { it.animate().alpha(if (enabled) 1f else 0f).setDuration(200).start() }
    }
    if (styledEmoji("🛍️",29f,true) is android.text.Spanned) {
        sectionTitle(body, "Стиль эмодзи")
        val choices = body.put(object : SegmentRow(this) {
            override fun titleAt(index: Int) = (getChildAt(index) as LinearLayout).getChildAt(1) as TextView
        }.apply {
            background = shape(0xff22232c.toInt(), 16, FinanceStyle.border)
            pad(4)
        }, top = 8)
        listOf("Система", "Apple").forEachIndexed { index, name ->
            val apple = index == 1
            choices.put(column().apply {
                pad(6, 10)
                put(label("", 29, ink, align = android.view.Gravity.CENTER).apply {
                    text = styledEmoji("🛍️", textSize, apple)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }, h = 42.dp)
                put(label(name, 14, ink, true, android.view.Gravity.CENTER), top = 4)
                tap {
                    Appearance.apple = apple
                    getPreferences(android.content.Context.MODE_PRIVATE).edit().putBoolean("appleEmoji", apple).apply()
                    choices.select(index)
                }
            }, 0, wrap, 1f)
        }
        choices.select(if (Appearance.apple) 1 else 0)
    }

    val cards = FinanceCards(this)
    settingRow(settingPanel(body), R.drawable.ic_finance, "Карточки «Финансов»", "Скрыто · ${cards.hiddenCount}") {
        cards.settings()
    }
}

private fun MainActivity.cardSettings(body: LinearLayout) {
    val current = preferences.defaultCard
    settingRow(settingPanel(body), R.drawable.ic_card, "Карта по умолчанию", current?.label ?: "Без карты") {
        pickCard(current?.label.orEmpty(), true) { selected ->
            query({ setDefault(selected?.id ?: 0L) }) { refresh(true) }
        }
    }
    if (preferences.cards.isNotEmpty()) {
        sectionTitle(body,"Сохранённые карты")
        val list = settingPanel(body)
        for (card in preferences.cards) {
            if (list.childCount > 0) list.divider().setBackgroundColor(FinanceStyle.border)
            val item = list.put(row().apply { pad(0,12); minimumHeight = 60.dp; tap { cardEditor(card) } })
            item.put(cardSymbol(card), 46.dp, 32.dp)
            val text = item.put(column(), 0, wrap, 1f, left = 12)
            text.put(label(card.label, 16, ink, true))
            if (current?.id == card.id) text.put(label("По умолчанию", 13, muted), top = 3)
            item.put(icon(R.drawable.ic_edit, muted, 19, description = "Изменить карту"), 20.dp, 20.dp)
        }
    }
    body.put(button("Добавить карту", true) { cardEditor() }, top = 14)
    settingsHint(body,"Для новых операций подставляется выбранная карта. При записи её можно изменить.")
}

private fun MainActivity.locationSettings(body: LinearLayout) {
    body.put(ImageView(this).apply {
        setImageResource(R.drawable.settings_map)
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = shape(FinanceStyle.chip, 20)
        clipToOutline = true
    }, fill, 152.dp, top = 15)
    settingSwitch(settingPanel(body), R.drawable.ic_location, "Геометки расходов", preferences.expenseLocations,
        "Добавлять место покупки к новым расходам.", ::changeExpenseLocations)
    body.put(label("Координаты хранятся на телефоне. Отключение сохранит прежние геометки.", 14, muted), top=12)
    sectionTitle(body,"Открывать геометки в")
    body.put(segment(MapApp.entries.map { it.label }, mapApp.ordinal) { mapApp = MapApp.entries[it] }, top=10)
    settingsHint(body,"Для показа карты и уточнения магазина загружаются участки OpenFreeMap. При открытии метки выбранное приложение карт получит координаты.")
}
