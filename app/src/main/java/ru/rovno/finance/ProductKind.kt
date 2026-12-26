package ru.rovno.finance

import android.content.Context

internal enum class ProductType { OTHER, DRINK, FOOD }

internal enum class ProductKind(val icon: String, val type: ProductType, pattern: String) {
    ADULT("🔞", ProductType.OTHER, "презерватив|кондом|(?:секс|интим)[ ‐‑–-]*игруш|интимн[а-я]* игруш|игрушк[а-я]* для взрослых|вибратор|фаллоимитатор|дилдо|мастурбатор|анальн[а-я]* (?:пробк|шарик)|эрекционн[а-я]* кольц|condoms?(?![a-z])|sex[ -]*toy"),
    HEALTH("💊", ProductType.OTHER, "таблет|капсул|витамин|лекарств|мг\\b|тест на |бинт|пластыр"),
    COFFEE("☕", ProductType.DRINK, "кофе|капуч|раф\\b|латте|эспрессо|какао|чай\\b|американо|матча|пунш"),
    BEER("🍺", ProductType.DRINK, "пиво(?![а-яa-z])|пивной напит"),
    DRINK("🥤", ProductType.DRINK, "вода|сок\\b|напит|лимонад|нектар|кола|спрайт|фанта|газировк|вино|квас|морс|смузи|коктейл|энергетик|компот|сидр|айс микс"),
    MILK("🥛", ProductType.DRINK, "молоко|кефир|ряженк|йогурт питьев|питьевой йогурт|айран"),
    YOGURT("🥛", ProductType.FOOD, "йогурт|творож(?:ок|к)|дониссимо"),
    DAIRY("🧀", ProductType.FOOD, "творог|сыр|сметан|масло слив|сливки|творож"),
    FRUIT("🍎", ProductType.FOOD, "яблок|апельсин|мандарин|груш|банан|ананас|виноград|огур|томат|морков|капуст|помидор|фрукт|овощ|авокадо|ягод|лимон|арбуз|персик|киви"),
    CHOCOLATE("🍫", ProductType.FOOD, "шоколад(?![а-яa-z])|шоколадк|шоколадн[а-я]* (?:плитк|батончик)"),
    BREAD("🍞", ProductType.FOOD, "хлеб|батон|булоч|круассан|лаваш|багет|булка"),
    CAKE("🍰", ProductType.FOOD, "торт|пирожн|шоколадн|десерт|печень[ея]|конфет|морожен|вафл|мармелад|пряник"),
    MEAL("🍔", ProductType.FOOD, "продукт|греч|рис\\b|макарон|лапш|спагетти|яйц|мяс|рыб|колбас|кури|бургер|ростмастер|суп|борщ|карто|салат|пицц|суши|ролл|хинкал|самс|олад|каша|крупа|орех|чипс|пельмен|сосиск|свинин|говядин|кальмар|филе|котлет|шашлык|мука|сахар|соль|соус|масло|блин|сэндвич|гарнир|наггетс|фри\\b|твистер|шаурм|пирог|пирожок|крыл|фастфуд"),
    OTHER("📦", ProductType.OTHER, "(?!)");

    private val words = Regex("(?<![а-яa-z])(?:$pattern)")
    companion object {
        fun identify(title: String): ProductKind {
            val text = title.subKey()
            return entries.firstOrNull { it.words.containsMatchIn(text) } ?: OTHER
        }
    }
}

internal fun Context.productIcon(kind: ProductKind) =
    label(kind.icon, 21, ink, false, android.view.Gravity.CENTER)
