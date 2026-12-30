package ru.rovno.finance

// Only used at the storage boundary for old databases, backups and CSV.
private val oldCategoryIcons = mapOf(
    "🛒" to "fin:cart",
    "☕" to "fin:cafe",
    "🍕" to "fin:pizza",
    "🍎" to "fin:fruit",
    "🍽" to "fin:food",
    "🚌" to "fin:bus",
    "🚗" to "fin:car",
    "⛽" to "fin:fuel",
    "🚲" to "fin:bike",
    "✈" to "fin:plane",
    "🏠" to "fin:house",
    "💡" to "fin:lamp",
    "📶" to "fin:web",
    "📱" to "fin:phone",
    "🔧" to "fin:tool",
    "🏥" to "fin:med",
    "💊" to "fin:pill",
    "🏋" to "fin:gym",
    "👕" to "fin:shirt",
    "🛍" to "fin:bag",
    "🎬" to "fin:film",
    "🎮" to "fin:game",
    "📚" to "fin:book",
    "🎵" to "fin:note",
    "🐾" to "fin:paw",
    "🎁" to "fin:gift",
    "❤" to "fin:heart",
    "💄" to "fin:beauty",
    "💼" to "fin:work",
    "💻" to "fin:laptop",
    "📈" to "fin:rise",
    "💵" to "fin:cash",
    "💰" to "fin:percent",
    "🏦" to "fin:bank",
    "🔒" to "fin:save",
    "⭐" to "fin:star",
    "🍔" to "fin:burger",
    "💸" to "fin:transfer",
    "🤝" to "fin:debt",
    "🧾" to "fin:bill",
    "🎟" to "fin:ticket",
    "🥗" to "fin:basket",
    "🚕" to "fin:taxi",
    "🚇" to "fin:rail",
    "🎧" to "fin:headphones",
    "🐶" to "fin:paw",
    "💐" to "fin:flower",
    "🎓" to "fin:education",
    "💳" to "fin:card",
    "📦" to "fin:box",
    "🍿" to "fin:film",
    "🍰" to "fin:cake",
    "🎨" to "fin:art",
    "🌿" to "fin:leaf",
    "👟" to "fin:shoe",
    "🎉" to "fin:party",
    "🧸" to "fin:bear",
    "📷" to "fin:camera",
    "🛫" to "fin:plane",
)

internal fun categoryIconId(raw: String, name: String, kind: Kind): String {
    if (raw in financeArt) return raw
    oldCategoryIcons[raw.replace("\ufe0f", "")]?.let { return it }
    return when (name.trim().lowercase(russian)) {
        "магазин", "магазины", "продукты" -> "fin:cart"
        "маркетплейсы", "покупки" -> "fin:bag"
        "аптека", "здоровье" -> "fin:pill"
        "кофе и рестораны", "кафе" -> "fin:burger"
        "проезд", "поездки", "транспорт" -> "fin:bus"
        "одежда" -> "fin:shirt"
        "связь" -> "fin:phone"
        "подарки" -> "fin:gift"
        "переводы" -> "fin:transfer"
        "долг" -> "fin:debt"
        else -> if (kind == Kind.INCOME) "fin:cash" else "fin:other"
    }
}
