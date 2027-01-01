package ru.rovno.finance

import android.content.Context
import android.widget.ImageView

internal enum class ProductType { OTHER, DRINK, FOOD }

internal enum class ProductKind(val icon: Int, val type: ProductType, pattern: String) {
    ASSORTED(R.drawable.fin_food, ProductType.FOOD, "(?!)"),
    TOOTHPASTE(R.drawable.fin_bag, ProductType.OTHER, "зубн[а-я]* (?:паст|щетк)|паста (?:зубн|для зуб)"),
    CONDOM(R.drawable.fin_condom, ProductType.OTHER, "презерватив|кондом|condoms?(?![a-z])"),
    ADULT(R.drawable.fin_sex, ProductType.OTHER, "(?:секс|интим)[ ‐‑–-]*игруш|интимн[а-я]* игруш|игрушк[а-я]* для взрослых|вибратор|фаллоимитатор|дилдо|мастурбатор|анальн[а-я]* (?:пробк|шарик)|эрекционн[а-я]* кольц|sex[ -]*toy"),
    TOILET_PAPER(R.drawable.fin_toilet_paper, ProductType.OTHER, "туалетн[а-я]* бумага|бумаг[а-я]* туалетн"),
    PAPER(R.drawable.fin_paper, ProductType.OTHER, "бумаг[аиу]|салфетк|бумажн[а-я]* полотен"),
    TOBACCO(R.drawable.fin_cigarette, ProductType.OTHER, "сигарет|папирос|табак"),
    COSMETICS(R.drawable.fin_beauty, ProductType.OTHER, "блеск для губ|помад[аы]|бальзам для губ"),
    HEADPHONES(R.drawable.fin_headphones, ProductType.OTHER, "наушник|гарнитур"),
    CLOTHING(R.drawable.fin_shirt, ProductType.OTHER, "футболк|рубашк|майк[аи]"),
    SHOES(R.drawable.fin_shoe, ProductType.OTHER, "кроссовк|кед[ыа]|обувь"),
    BOOK(R.drawable.fin_book, ProductType.OTHER, "книг[аиу]|учебник"),
    FLOWERS(R.drawable.fin_flower, ProductType.OTHER, "букет|цветы"),
    TOY(R.drawable.fin_bear, ProductType.OTHER, "мягк[а-я]* игрушк|плюшев[а-я]* миш"),
    HEALTH(R.drawable.fin_bag, ProductType.OTHER, "таблет|капсул|витамин|лекарств|мг\\b|тест на |бинт|пластыр"),
    CHAMPAGNE(R.drawable.fin_champagne, ProductType.DRINK, "шампан|игрист|просекко|prosecco|champagne"),
    WINE(R.drawable.fin_bottle, ProductType.DRINK, "вино(?![а-я])|вина(?![а-я])|кагор|мерло|каберне|wine"),
    WHISKY(R.drawable.fin_bottle, ProductType.DRINK, "виски|коньяк|бурбон|бренди|ром(?![а-я])|whisk[e]?y"),
    JUICE(R.drawable.fin_juice, ProductType.DRINK, "сок(?:и|а|ов)?(?![а-я])|нектар|морс(?![а-я])|juice"),
    TEA(R.drawable.fin_food, ProductType.DRINK, "чай(?![а-я])|матча"),
    WATER(R.drawable.fin_water, ProductType.DRINK, "вода(?![а-я])|минералк"),
    COCKTAIL(R.drawable.fin_cocktail, ProductType.DRINK, "коктейл|смузи"),
    COFFEE(R.drawable.fin_food, ProductType.DRINK, "кофе|капуч|раф\\b|латте|эспрессо|какао|чай\\b|американо|матча|пунш"),
    BEER(R.drawable.fin_beer, ProductType.DRINK, "пиво(?![а-яa-z])|пивной напит"),
    DRINK(R.drawable.fin_juice, ProductType.DRINK, "вода|сок\\b|напит|лимонад|нектар(?!ин)|кола|спрайт|фанта|газировк|квас|морс|смузи|коктейл|энергетик|компот|сидр|айс микс"),
    MILK(R.drawable.fin_milk, ProductType.DRINK, "молоко|кефир|ряженк|йогурт питьев|питьевой йогурт|айран"),
    YOGURT(R.drawable.fin_milk, ProductType.FOOD, "йогурт|творож(?:ок|к)|дониссимо"),
    DAIRY(R.drawable.fin_cheese, ProductType.FOOD, "творог|сыр|сметан|масло слив|сливки|творож"),
    CANNED(R.drawable.fin_tin_can, ProductType.FOOD, "консерв|тушенк|шпрот|горох зеленый в банк"),
    SALAD(R.drawable.fin_salad, ProductType.FOOD, "салат|винегрет|оливье|цезарь"),
    PIZZA(R.drawable.fin_pizza, ProductType.FOOD, "пицц|pizza"),
    FRIES(R.drawable.fin_fries, ProductType.FOOD, "фри(?![а-я])|френч фрай"),
    BURGER(R.drawable.fin_food, ProductType.FOOD, "бургер|гамбургер|чизбургер|биг мак"),
    HOTDOG(R.drawable.fin_food, ProductType.FOOD, "хот[ -]?дог"),
    WRAP(R.drawable.fin_food, ProductType.FOOD, "шаурм|шаверм|твистер|ролл с кур|буррито"),
    SUSHI(R.drawable.fin_food, ProductType.FOOD, "суши|ролл|филадельфи"),
    NOODLE(R.drawable.fin_soup, ProductType.FOOD, "лапш|рамен|доширак"),
    PASTA(R.drawable.fin_food, ProductType.FOOD, "макарон|спагетти|паста"),
    SOUP(R.drawable.fin_soup, ProductType.FOOD, "суп(?![а-я])|борщ|солянк"),
    DUMPLING(R.drawable.fin_food, ProductType.FOOD, "пельмен|вареник|хинкал|мант[ыа]"),
    PANCAKE(R.drawable.fin_pancake, ProductType.FOOD, "блин|олад|панкейк"),
    ICE(R.drawable.fin_ice, ProductType.FOOD, "морожен|пломбир|эскимо"),
    COOKIE(R.drawable.fin_donut, ProductType.FOOD, "печень[ея]|кукис"),
    CANDY(R.drawable.fin_chocolate, ProductType.FOOD, "конфет|карамел|мармелад"),
    DONUT(R.drawable.fin_donut, ProductType.FOOD, "пончик|донат(?![а-я])"),
    PIE(R.drawable.fin_cake, ProductType.FOOD, "пирог|пирожок|пирожки"),
    CROISSANT(R.drawable.fin_bread, ProductType.FOOD, "круассан"),
    BAGUETTE(R.drawable.fin_bread, ProductType.FOOD, "багет"),
    BUTTER(R.drawable.fin_cheese, ProductType.FOOD, "масло слив|сливочн[а-я]* масло"),
    HONEY(R.drawable.fin_cake, ProductType.FOOD, "мед(?![а-я])"),
    EGG(R.drawable.fin_egg, ProductType.FOOD, "яйц"),
    RICE(R.drawable.fin_food, ProductType.FOOD, "рис(?![а-я])"),
    POPCORN(R.drawable.fin_popcorn, ProductType.FOOD, "попкорн"),
    NUT(R.drawable.fin_food, ProductType.FOOD, "орех|арахис|миндал|фисташ|фундук|кешью"),
    CHICKEN(R.drawable.fin_beef, ProductType.FOOD, "куриц|курин|курят|наггетс|окороч|крылыш|голень|индейк"),
    BACON(R.drawable.fin_beef, ProductType.FOOD, "бекон"),
    MEAT(R.drawable.fin_beef, ProductType.FOOD, "стейк|говядин|свинин|фарш|мяс|телят|баранин|колбас|сосиск"),
    SHRIMP(R.drawable.fin_food, ProductType.FOOD, "кревет"),
    SQUID(R.drawable.fin_food, ProductType.FOOD, "кальмар"),
    CRAB(R.drawable.fin_food, ProductType.FOOD, "краб"),
    FISH(R.drawable.fin_food, ProductType.FOOD, "рыб|лосос|семг|форел|сельд|скумбр|тунец|минтай"),
    GRAPE(R.drawable.fin_fruit, ProductType.FOOD, "виноград"),
    MELON(R.drawable.fin_fruit, ProductType.FOOD, "дын[яиь]"),
    WATERMELON(R.drawable.fin_fruit, ProductType.FOOD, "арбуз"),
    ORANGE(R.drawable.fin_lemon, ProductType.FOOD, "апельсин|мандарин|клементин|грейпфрут"),
    LEMON(R.drawable.fin_lemon, ProductType.FOOD, "лимон|лайм"),
    BANANA(R.drawable.fin_banana, ProductType.FOOD, "банан"),
    PINEAPPLE(R.drawable.fin_fruit, ProductType.FOOD, "ананас"),
    MANGO(R.drawable.fin_fruit, ProductType.FOOD, "манго"),
    PEAR(R.drawable.fin_fruit, ProductType.FOOD, "груш"),
    PEACH(R.drawable.fin_fruit, ProductType.FOOD, "персик|нектарин|абрикос"),
    CHERRY(R.drawable.fin_strawberry, ProductType.FOOD, "вишн|черешн"),
    STRAWBERRY(R.drawable.fin_strawberry, ProductType.FOOD, "клубник|земляник|малин"),
    BLUEBERRY(R.drawable.fin_strawberry, ProductType.FOOD, "голубик|черник|ежевик|смородин"),
    KIWI(R.drawable.fin_fruit, ProductType.FOOD, "киви"),
    COCONUT(R.drawable.fin_fruit, ProductType.FOOD, "кокос"),
    TOMATO(R.drawable.fin_salad, ProductType.FOOD, "помидор|томат"),
    AVOCADO(R.drawable.fin_salad, ProductType.FOOD, "авокадо"),
    EGGPLANT(R.drawable.fin_salad, ProductType.FOOD, "баклажан"),
    POTATO(R.drawable.fin_salad, ProductType.FOOD, "картоф|картош"),
    CARROT(R.drawable.fin_salad, ProductType.FOOD, "морков"),
    CORN(R.drawable.fin_salad, ProductType.FOOD, "кукуруз"),
    CHILI(R.drawable.fin_salad, ProductType.FOOD, "чили|перец остры"),
    PEPPER(R.drawable.fin_salad, ProductType.FOOD, "перец|перцы|паприк"),
    CUCUMBER(R.drawable.fin_cucumber, ProductType.FOOD, "огур|кабач|цукини"),
    GREENS(R.drawable.fin_salad, ProductType.FOOD, "капуст|шпинат|руккол|зелень|петрушк|укроп|кинз"),
    BROCCOLI(R.drawable.fin_salad, ProductType.FOOD, "брокколи"),
    GARLIC(R.drawable.fin_salad, ProductType.FOOD, "чеснок"),
    ONION(R.drawable.fin_salad, ProductType.FOOD, "лук(?![а-я])"),
    PEA(R.drawable.fin_salad, ProductType.FOOD, "горох|горошек"),
    BEAN(R.drawable.fin_salad, ProductType.FOOD, "фасол|чечевиц"),
    MUSHROOM(R.drawable.fin_salad, ProductType.FOOD, "гриб|шампиньон|вешенк"),
    OLIVE(R.drawable.fin_salad, ProductType.FOOD, "оливк|маслин"),
    BEET(R.drawable.fin_salad, ProductType.FOOD, "свекл|редис|репа(?![а-я])"),
    GINGER(R.drawable.fin_salad, ProductType.FOOD, "имбир"),
    FRUIT(R.drawable.fin_fruit, ProductType.FOOD, "яблок|апельсин|мандарин|груш|банан|ананас|виноград|огур|томат|морков|капуст|помидор|фрукт|овощ|авокадо|ягод|лимон|арбуз|персик|киви"),
    CHOCOLATE(R.drawable.fin_chocolate, ProductType.FOOD, "шоколад(?![а-яa-z])|шоколадк|шоколадн[а-я]* (?:плитк|батончик)"),
    BREAD(R.drawable.fin_bread, ProductType.FOOD, "хлеб|батон|булоч|круассан|лаваш|багет|булка"),
    CAKE(R.drawable.fin_cake, ProductType.FOOD, "торт|пирожн|шоколадн|десерт|печень[ея]|конфет|морожен|вафл|мармелад|пряник"),
    MEAL(R.drawable.fin_food, ProductType.FOOD, "продукт|греч|рис\\b|макарон|лапш|спагетти|яйц|мяс|рыб|колбас|кури|бургер|ростмастер|суп|борщ|карто|салат|пицц|суши|ролл|хинкал|самс|олад|каша|крупа|орех|чипс|пельмен|сосиск|свинин|говядин|кальмар|филе|котлет|шашлык|мука|сахар|соль|соус|масло|блин|сэндвич|гарнир|наггетс|фри\\b|твистер|шаурм|пирог|пирожок|крыл|фастфуд"),
    OTHER(R.drawable.fin_bag, ProductType.OTHER, "(?!)");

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

// Product art is independent of the keyboard and the selected emoji style.
internal class ProductIcon(context: Context, val kind: ProductKind, iconId: String? = null) : ImageView(context) {
    init {
        setImageResource(financeArt[iconId]?.drawable ?: kind.icon)
        scaleType = ScaleType.FIT_CENTER
        pad(3)
    }
}

internal fun Context.productIcon(kind: ProductKind, iconId: String? = null) = ProductIcon(this, kind, iconId)
internal fun Context.productIcon(item: Product) = productIcon(ProductKind.identify(item.name), item.iconId)
