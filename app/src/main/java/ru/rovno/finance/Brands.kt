package ru.rovno.finance

import android.content.Context
import android.view.View
import android.widget.ImageView
import android.widget.TextView

private val bankNames = buildMap {
    fun names(id: Int, vararg values: String) = values.forEach { put(it, id) }
    names(R.drawable.bank_tbank, "тинькофф", "тинькоф", "тиньков", "тинькоффбанк", "тбанк", "tbank", "tбанк", "тbank", "tinkoff", "tinkoffbank", "tinkoffblack")
    names(R.drawable.bank_sber, "сбер", "сбербанк", "сбербанкроссии", "сбербанконлайн", "сберкарта", "sber", "sberbank")
    names(R.drawable.bank_alfa, "альфа", "альфабанк", "alfa", "alfabank", "alfabankru")
    names(R.drawable.bank_vtb, "втб", "втб24", "vtb", "vtb24")
    names(R.drawable.bank_gpb, "газпром", "газпромбанк", "гпб", "gazprombank", "gpb")
    names(R.drawable.bank_raiff, "райф", "райффайзен", "райффайзенбанк", "райфайзенбанк", "raiff", "raiffeisen", "raiffeisenbank")
    names(R.drawable.bank_psb, "псб", "промсвязьбанк", "psb")
    names(R.drawable.bank_yandex, "яндекс", "яндексбанк", "yandex", "yandexbank", "япэй")
    names(R.drawable.bank_mts, "мтс", "мтсбанк", "mts", "mtsbank")
    names(R.drawable.bank_otp, "отп", "отпбанк", "otp", "otpbank")
    names(R.drawable.bank_open, "открытие", "otkritie")
    names(R.drawable.bank_rosbank, "росбанк", "rosbank")
    names(R.drawable.bank_rshb, "рсхб", "россельхозбанк", "rshb")
    names(R.drawable.bank_uralsib, "уралсиб", "uralsib")
    names(R.drawable.bank_sovcom, "совком", "совкомбанк", "халва", "sovcombank")
    names(R.drawable.bank_ozon, "ozon", "озон", "озонбанк", "ozonbank")
    names(R.drawable.bank_wb, "вб", "вббанк", "wb", "wbbank", "wildberries", "вайлдберриз")
    names(R.drawable.bank_domrf, "домрф", "domrf")
}
private val words = Regex("[a-zа-я0-9]+")
private fun String.normalized() = lowercase(russian).replace('ё', 'е')
internal fun bankLogo(name: String): Int? {
    val tokens = words.findAll(name.normalized()).map { it.value }.toList()
    for (i in tokens.indices) {
        bankNames[tokens[i]]?.let { return it }
        if (i < tokens.lastIndex) bankNames[tokens[i] + tokens[i+1]]?.let { return it }
    }
    return null
}

internal fun Context.brandIcon(res: Int) = ImageView(this).apply {
    setImageResource(res)
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

internal fun Context.bankIcon(name: String, size: Int = 28, default: Boolean = false): ImageView {
    val logo = bankLogo(name)
    return if (logo != null) brandIcon(logo)
        else icon(R.drawable.ic_card, if (default) green else blue, 22, size, if (size > 30) field else 0)
}

internal class Store(val title: String, val logo: Int, vararg val aliases: String)
internal val stores = listOf(
    Store("Красное & Белое", R.drawable.store_kb, "красноеибелое", "кб", "киб", "краснобелое"),
    Store("Пятёрочка", R.drawable.store_five, "5ка", "пятерка", "пятерочка", "5", "5очка"),
    Store("Магнит", R.drawable.store_magnit, "магниткосметик", "магниту дома", "магнитэкстра"),
    Store("Перекрёсток", R.drawable.store_cross),
    Store("Лента", R.drawable.store_lenta, "гиперлента", "суперлента", "минилента"),
    Store("ВкусВилл", R.drawable.store_vkus, "vkusvill"),
    Store("Ашан", R.drawable.store_auchan, "auchan"),
    Store("Дикси", R.drawable.store_dixy, "dixy"),
    Store("Чижик", R.drawable.store_chizhik),
    Store("Бристоль", R.drawable.store_bristol, "bristol"),
    Store("Самокат", R.drawable.store_samokat),
    Store("Яндекс Лавка", R.drawable.store_lavka, "лавка", "яндекславка"),
    Store("METRO", R.drawable.store_metro, "метро", "метрокэсэндкерри")
)
internal val marketplaces = listOf(
    Store("Ozon", R.drawable.store_ozon, "озон", "ozonru", "озонру"),
    Store("Wildberries", R.drawable.store_wb, "вайлдбериз", "вайлдберриз", "валберис",
        "вайлдберрис", "вайлдберис", "валдберис", "вб", "wb", "wildberriesru")
)
internal val restaurants = listOf(
    Store("Rostic’s", R.drawable.store_rostics, "ростикс", "кфс", "kfc", "ростикc", "rostic"),
    Store("Burger King", R.drawable.store_burger, "бк", "bk", "бургеркинг"),
    Store("Вкусно — и точка", R.drawable.store_tochka, "вкусочка", "вкусноточка", "вкусноиточка"),
    Store("Яблонька", R.drawable.store_apple, "яблонка", "yablonka")
)
internal fun String.key() = normalized().filter { it.isLetterOrDigit() }
private val dining = setOf("кофеирестораны","кафеирестораны","рестораныикафе","кафе","кофе","рестораны","ресторан","кофейниирестораны","каферестораны","коферестораны")
internal fun String.isDiningName() = key() in dining
internal fun Category.isDining() = kind == Kind.EXPENSE && name.isDiningName()
private val storeNames = buildMap {
    for (store in stores + marketplaces + restaurants) {
        put(store.title.key(), store.logo)
        for (alias in store.aliases) put(alias.key(), store.logo)
    }
}
private val shopCategories = setOf("магазин", "магазины", "продукты", "покупки", "покупка", "супермаркет", "продуктыпитания")
internal fun String.isMarketName() = key() in setOf("маркетплейсы","маркетплейс","marketplace","marketplaces")
internal fun Category.isStore() = kind == Kind.EXPENSE && (shopping || name.key() in shopCategories || name.isMarketName())
internal fun Category.storeLogo(sub: String, enabled: Boolean): Int? =
    if (enabled && sub.isNotBlank() && (isStore() || isDining())) storeNames[sub.key()] else null

private val operators = listOf("МТС", "Билайн", "МегаФон", "T2", "Yota", "Т-Мобайл",
    "СберМобайл", "Ростелеком", "Газпромбанк Мобайл", "ВТБ Мобайл", "Мотив", "Волна", "Миранда")

internal fun Category.isMobile() = kind == Kind.EXPENSE &&
    name.key() in setOf("связь", "мобильнаясвязь", "сотоваясвязь")

private fun String.operatorKey() = when (val key = key()) {
    "mts" -> "мтс"
    "beeline" -> "билайн"
    "megafon", "megaphone" -> "мегафон"
    "т2", "tele2", "теле2" -> "t2"
    "йота", "иота" -> "yota"
    "тинькоффмобайл", "tмобайл", "tmobile" -> "тмобайл"
    "sbermobile" -> "сбермобайл"
    "rostelecom" -> "ростелеком"
    "гпбмобайл" -> "газпромбанкмобайл"
    "vtbmobile" -> "втбмобайл"
    "волнамобайл" -> "волна"
    "мирандамедиа" -> "миранда"
    else -> key
}

internal fun Category.subOptions(current: String): List<String> {
    val options = (subcategories + current).filter(String::isNotBlank).distinctBy { it.subKey() }
    if (customSubs) return options
    if (isMobile()) {
        val known = options.map { it.operatorKey() }.toSet()
        return options + operators.filterNot { it.operatorKey() in known }
    }
    if (isTravel()) return (transports + options).distinctBy { it.subKey() }
    if (!isStore() && !isDining()) return options
    val known = options.mapNotNull { storeNames[it.key()] }.toSet()
    val choices = when {
        isDining() -> restaurants
        name.isMarketName() -> marketplaces
        name.key() in setOf("покупки", "покупка") -> marketplaces + stores
        else -> stores
    }
    return options + choices.filterNot { it.logo in known }.map { it.title }
}

internal fun TextView.showCategory(category: Category, sub: String, enabled: Boolean, asTitle: Boolean) {
    val logo = category.storeLogo(sub, enabled)
    if (asTitle) {
        text = if (logo == null) context.styledEmoji("${category.icon}  ${category.name}", textSize) else category.name
        compoundDrawablePadding = 10.dp
        val symbol = logo?.let { context.getDrawable(it)?.apply { setBounds(0, 0, 30.dp, 30.dp) } }
        setCompoundDrawablesRelative(symbol, null, null, null)
    } else {
        text = if (logo == null) context.styledEmoji(category.icon, textSize) else ""
        background = if (logo == null) null else context.getDrawable(logo)
    }
}
