package ru.rovno.finance

import android.content.Context

internal enum class ProductType { OTHER, DRINK, FOOD }

internal enum class ProductKind(val icon: String, val type: ProductType, pattern: String) {
    ASSORTED("🍽", ProductType.FOOD, "(?!)"),
    TOOTHPASTE("🪥", ProductType.OTHER, "зубн[а-я]* (?:паст|щетк)|паста (?:зубн|для зуб)"),
    ADULT("🔞", ProductType.OTHER, "презерватив|кондом|(?:секс|интим)[ ‐‑–-]*игруш|интимн[а-я]* игруш|игрушк[а-я]* для взрослых|вибратор|фаллоимитатор|дилдо|мастурбатор|анальн[а-я]* (?:пробк|шарик)|эрекционн[а-я]* кольц|condoms?(?![a-z])|sex[ -]*toy"),
    HEALTH("💊", ProductType.OTHER, "таблет|капсул|витамин|лекарств|мг\\b|тест на |бинт|пластыр"),
    CHAMPAGNE("🍾", ProductType.DRINK, "шампан|игрист|просекко|prosecco|champagne"),
    WINE("🍷", ProductType.DRINK, "вино(?![а-я])|вина(?![а-я])|кагор|мерло|каберне|wine"),
    WHISKY("🥃", ProductType.DRINK, "виски|коньяк|бурбон|бренди|ром(?![а-я])|whisk[e]?y"),
    JUICE("🧃", ProductType.DRINK, "сок(?:и|а|ов)?(?![а-я])|нектар|морс(?![а-я])|juice"),
    TEA("🍵", ProductType.DRINK, "чай(?![а-я])|матча"),
    WATER("💧", ProductType.DRINK, "вода(?![а-я])|минералк"),
    COCKTAIL("🍹", ProductType.DRINK, "коктейл|смузи"),
    COFFEE("☕", ProductType.DRINK, "кофе|капуч|раф\\b|латте|эспрессо|какао|чай\\b|американо|матча|пунш"),
    BEER("🍺", ProductType.DRINK, "пиво(?![а-яa-z])|пивной напит"),
    DRINK("🥤", ProductType.DRINK, "вода|сок\\b|напит|лимонад|нектар(?!ин)|кола|спрайт|фанта|газировк|квас|морс|смузи|коктейл|энергетик|компот|сидр|айс микс"),
    MILK("🥛", ProductType.DRINK, "молоко|кефир|ряженк|йогурт питьев|питьевой йогурт|айран"),
    YOGURT("🥛", ProductType.FOOD, "йогурт|творож(?:ок|к)|дониссимо"),
    DAIRY("🧀", ProductType.FOOD, "творог|сыр|сметан|масло слив|сливки|творож"),
    SALAD("🥗", ProductType.FOOD, "салат|винегрет|оливье|цезарь"),
    PIZZA("🍕", ProductType.FOOD, "пицц|pizza"),
    FRIES("🍟", ProductType.FOOD, "фри(?![а-я])|френч фрай"),
    BURGER("🍔", ProductType.FOOD, "бургер|гамбургер|чизбургер|биг мак"),
    HOTDOG("🌭", ProductType.FOOD, "хот[ -]?дог"),
    WRAP("🌯", ProductType.FOOD, "шаурм|шаверм|твистер|ролл с кур|буррито"),
    SUSHI("🍣", ProductType.FOOD, "суши|ролл|филадельфи"),
    NOODLE("🍜", ProductType.FOOD, "лапш|рамен|доширак"),
    PASTA("🍝", ProductType.FOOD, "макарон|спагетти|паста"),
    SOUP("🍲", ProductType.FOOD, "суп(?![а-я])|борщ|солянк"),
    DUMPLING("🥟", ProductType.FOOD, "пельмен|вареник|хинкал|мант[ыа]"),
    PANCAKE("🥞", ProductType.FOOD, "блин|олад|панкейк"),
    ICE("🍦", ProductType.FOOD, "морожен|пломбир|эскимо"),
    COOKIE("🍪", ProductType.FOOD, "печень[ея]|кукис"),
    CANDY("🍬", ProductType.FOOD, "конфет|карамел|мармелад"),
    DONUT("🍩", ProductType.FOOD, "пончик|донат(?![а-я])"),
    PIE("🥧", ProductType.FOOD, "пирог|пирожок|пирожки"),
    CROISSANT("🥐", ProductType.FOOD, "круассан"),
    BAGUETTE("🥖", ProductType.FOOD, "багет"),
    BUTTER("🧈", ProductType.FOOD, "масло слив|сливочн[а-я]* масло"),
    HONEY("🍯", ProductType.FOOD, "мед(?![а-я])"),
    EGG("🥚", ProductType.FOOD, "яйц"),
    RICE("🍚", ProductType.FOOD, "рис(?![а-я])"),
    POPCORN("🍿", ProductType.FOOD, "попкорн"),
    NUT("🥜", ProductType.FOOD, "орех|арахис|миндал|фисташ|фундук|кешью"),
    CHICKEN("🍗", ProductType.FOOD, "куриц|курин|курят|наггетс|окороч|крылыш|голень|индейк"),
    BACON("🥓", ProductType.FOOD, "бекон"),
    MEAT("🥩", ProductType.FOOD, "стейк|говядин|свинин|фарш|мяс|телят|баранин|колбас|сосиск"),
    SHRIMP("🍤", ProductType.FOOD, "кревет"),
    SQUID("🦑", ProductType.FOOD, "кальмар"),
    CRAB("🦀", ProductType.FOOD, "краб"),
    FISH("🐟", ProductType.FOOD, "рыб|лосос|семг|форел|сельд|скумбр|тунец|минтай"),
    GRAPE("🍇", ProductType.FOOD, "виноград"),
    MELON("🍈", ProductType.FOOD, "дын[яиь]"),
    WATERMELON("🍉", ProductType.FOOD, "арбуз"),
    ORANGE("🍊", ProductType.FOOD, "апельсин|мандарин|клементин|грейпфрут"),
    LEMON("🍋", ProductType.FOOD, "лимон|лайм"),
    BANANA("🍌", ProductType.FOOD, "банан"),
    PINEAPPLE("🍍", ProductType.FOOD, "ананас"),
    MANGO("🥭", ProductType.FOOD, "манго"),
    PEAR("🍐", ProductType.FOOD, "груш"),
    PEACH("🍑", ProductType.FOOD, "персик|нектарин|абрикос"),
    CHERRY("🍒", ProductType.FOOD, "вишн|черешн"),
    STRAWBERRY("🍓", ProductType.FOOD, "клубник|земляник|малин"),
    BLUEBERRY("🫐", ProductType.FOOD, "голубик|черник|ежевик|смородин"),
    KIWI("🥝", ProductType.FOOD, "киви"),
    COCONUT("🥥", ProductType.FOOD, "кокос"),
    TOMATO("🍅", ProductType.FOOD, "помидор|томат"),
    AVOCADO("🥑", ProductType.FOOD, "авокадо"),
    EGGPLANT("🍆", ProductType.FOOD, "баклажан"),
    POTATO("🥔", ProductType.FOOD, "картоф|картош"),
    CARROT("🥕", ProductType.FOOD, "морков"),
    CORN("🌽", ProductType.FOOD, "кукуруз"),
    CHILI("🌶️", ProductType.FOOD, "чили|перец остры"),
    PEPPER("🫑", ProductType.FOOD, "перец|перцы|паприк"),
    CUCUMBER("🥒", ProductType.FOOD, "огур|кабач|цукини"),
    GREENS("🥬", ProductType.FOOD, "капуст|шпинат|руккол|зелень|петрушк|укроп|кинз"),
    BROCCOLI("🥦", ProductType.FOOD, "брокколи"),
    GARLIC("🧄", ProductType.FOOD, "чеснок"),
    ONION("🧅", ProductType.FOOD, "лук(?![а-я])"),
    PEA("🫛", ProductType.FOOD, "горох|горошек"),
    BEAN("🫘", ProductType.FOOD, "фасол|чечевиц"),
    MUSHROOM("🍄", ProductType.FOOD, "гриб|шампиньон|вешенк"),
    OLIVE("🫒", ProductType.FOOD, "оливк|маслин"),
    BEET("🫜", ProductType.FOOD, "свекл|редис|репа(?![а-я])"),
    GINGER("🫚", ProductType.FOOD, "имбир"),
    FRUIT("🍎", ProductType.FOOD, "яблок|апельсин|мандарин|груш|банан|ананас|виноград|огур|томат|морков|капуст|помидор|фрукт|овощ|авокадо|ягод|лимон|арбуз|персик|киви"),
    CHOCOLATE("🍫", ProductType.FOOD, "шоколад(?![а-яa-z])|шоколадк|шоколадн[а-я]* (?:плитк|батончик)"),
    BREAD("🍞", ProductType.FOOD, "хлеб|батон|булоч|круассан|лаваш|багет|булка"),
    CAKE("🍰", ProductType.FOOD, "торт|пирожн|шоколадн|десерт|печень[ея]|конфет|морожен|вафл|мармелад|пряник"),
    MEAL("🍔", ProductType.FOOD, "продукт|греч|рис\\b|макарон|лапш|спагетти|яйц|мяс|рыб|колбас|кури|бургер|ростмастер|суп|борщ|карто|салат|пицц|суши|ролл|хинкал|самс|олад|каша|крупа|орех|чипс|пельмен|сосиск|свинин|говядин|кальмар|филе|котлет|шашлык|мука|сахар|соль|соус|масло|блин|сэндвич|гарнир|наггетс|фри\\b|твистер|шаурм|пирог|пирожок|крыл|фастфуд"),
    OTHER("📦", ProductType.OTHER, "(?!)");

    private val words = Regex("(?<![а-яa-z])(?:$pattern)")
    companion object {
        private val separator = Regex("""(?<=[\p{L}\d%)])\s*(?:[,;+/]|\sи\s)\s*(?=\p{L})""")
        private val pastry = Regex("(?<![а-яa-z])пироже?н+")
        fun identify(title: String): ProductKind {
            val text = title.subKey()
            val parts = text.split(separator)
            if (parts.size>1 && (parts.size>2 || text.any { it in ",;+/" } ||
                    parts.all { part -> entries.any { it.words.containsMatchIn(part) } })) return ASSORTED
            if (pastry.containsMatchIn(text)) return CAKE
            return entries.firstOrNull { it.words.containsMatchIn(text) } ?: OTHER
        }
    }
}

internal fun Context.productIcon(kind: ProductKind) =
    label(kind.icon, 21, ink, false, android.view.Gravity.CENTER)
