package ru.rovno.finance

/** The persisted ID is stable across builds. Android resource numbers are not. */
internal data class FinanceArt(val drawable: Int, val title: String, val tags: String) {
    val normalizedTitle = title.lowercase().replace('ё', 'е')
    val keywords = "$normalizedTitle $tags".iconWords().toSet()
}

private val separators = Regex("[^а-яa-z0-9]+")
private fun String.iconWords() = lowercase().replace('ё', 'е').split(separators).filter { it.isNotBlank() }

// Exact tags take priority over prefixes such as car/card. Preserve the catalogue order within each match group.
internal fun matchingIcons(query: String): List<String> {
    val terms = query.iconWords()
    if (terms.isEmpty()) return if (query.isBlank()) financeArt.keys.toList() else emptyList()
    return financeArt.entries.filter { (_, art) ->
        terms.all { term -> art.keywords.any { it.startsWith(term) } || term in art.normalizedTitle }
    }.sortedByDescending { (_, art) -> terms.count { it in art.keywords } }.map { it.key }
}

internal val financeArt = linkedMapOf(
    // Покупки
    "fin:cart" to FinanceArt(R.drawable.fin_cart, "Корзина", "cart покупки продукты магазин супермаркет тележка корзинка shopping groceries"),
    "fin:basket" to FinanceArt(R.drawable.fin_basket, "Тележка", "basket корзинка корзина покупки рынок продукты магазин shopping"),
    "fin:bag" to FinanceArt(R.drawable.fin_bag, "Пакет", "bag покупки шопинг сумка пакетик магазин shopping"),
    "fin:box" to FinanceArt(R.drawable.fin_box, "Посылка", "box коробка заказ маркетплейс почта озон ozon wb parcel package"),
    "fin:delivery" to FinanceArt(R.drawable.fin_delivery, "Доставка", "delivery курьер заказ еда доставка еды посылка служба courier"),
    // Продукты
    "fin:bread" to FinanceArt(R.drawable.fin_bread, "Хлеб", "bread батон булка выпечка пекарня хлебобулочные продукты bakery"),
    "fin:milk" to FinanceArt(R.drawable.fin_milk, "Молоко", "milk молочка молочные продукты кефир йогурт dairy"),
    "fin:cheese" to FinanceArt(R.drawable.fin_cheese, "Сыр", "cheese молочные продукты молочка сырок dairy"),
    "fin:egg" to FinanceArt(R.drawable.fin_egg, "Яйца", "egg яйцо омлет яйца завтрак продукты eggs"),
    "fin:beef" to FinanceArt(R.drawable.fin_beef, "Стейк", "beef мясо говядина свинина шашлык steak meat"),
    "fin:tin_can" to FinanceArt(R.drawable.fin_tin_can, "Консервная банка", "tin can консервы тушёнка банка продукты canned"),
    "fin:fruit" to FinanceArt(R.drawable.fin_fruit, "Фрукты", "fruit яблоко фрукты груша витамины продукты apple fruits"),
    "fin:banana" to FinanceArt(R.drawable.fin_banana, "Банан", "banana фрукты фрукт бананы продукты"),
    "fin:lemon" to FinanceArt(R.drawable.fin_lemon, "Лимон", "lemon фрукты цитрус лайм продукты lime"),
    "fin:strawberry" to FinanceArt(R.drawable.fin_strawberry, "Клубника", "strawberry ягоды фрукты земляника продукты berry"),
    "fin:cucumber" to FinanceArt(R.drawable.fin_cucumber, "Огурец", "cucumber овощи огурцы продукты vegetable"),
    "fin:salad" to FinanceArt(R.drawable.fin_salad, "Салат", "salad овощи зелень еда ланч обед"),
    // Кафе и еда
    "fin:food" to FinanceArt(R.drawable.fin_food, "Ресторан", "food еда кафе обед ужин столовая вилка нож restaurant"),
    "fin:soup" to FinanceArt(R.drawable.fin_soup, "Суп", "soup еда борщ бульон обед"),
    "fin:burger" to FinanceArt(R.drawable.fin_burger, "Бургер", "burger еда кафе фастфуд гамбургер чизбургер fastfood"),
    "fin:fries" to FinanceArt(R.drawable.fin_fries, "Картофель фри", "fries еда фастфуд картошка фри картофель fastfood"),
    "fin:pizza" to FinanceArt(R.drawable.fin_pizza, "Пицца", "pizza еда пиццерия фастфуд"),
    "fin:popcorn" to FinanceArt(R.drawable.fin_popcorn, "Попкорн", "popcorn кино закуска снеки перекус"),
    "fin:pancake" to FinanceArt(R.drawable.fin_pancake, "Панкейки", "pancake блины блинчики оладьи завтрак десерт pancakes"),
    "fin:cake" to FinanceArt(R.drawable.fin_cake, "Десерты", "cake сладости торт пирожное десерт выпечка birthday"),
    "fin:donut" to FinanceArt(R.drawable.fin_donut, "Пончик", "donut сладости пончики выпечка десерт doughnut"),
    "fin:chocolate" to FinanceArt(R.drawable.fin_chocolate, "Шоколад", "chocolate сладости конфеты шоколадка десерт candy"),
    "fin:ice" to FinanceArt(R.drawable.fin_ice, "Мороженое", "ice мороженка пломбир сладости десерт icecream"),
    // Напитки
    "fin:cafe" to FinanceArt(R.drawable.fin_cafe, "Чашка", "cafe чай кофе кружка кафе напитки кофейня tea coffee"),
    "fin:coffee" to FinanceArt(R.drawable.fin_coffee, "Кофе с собой", "coffee кофе кофейня напитки капучино латте стакан cafe"),
    "fin:juice" to FinanceArt(R.drawable.fin_juice, "Сок", "juice напитки фреш нектар газировка лимонад"),
    "fin:water" to FinanceArt(R.drawable.fin_water, "Вода", "water напитки питьё вода водоснабжение жкх"),
    "fin:bottle" to FinanceArt(R.drawable.fin_bottle, "Бутылка и бокал", "bottle вино алкоголь спиртное напитки винный wine"),
    "fin:champagne" to FinanceArt(R.drawable.fin_champagne, "Шампанское", "champagne игристое праздник алкоголь напитки"),
    "fin:cocktail" to FinanceArt(R.drawable.fin_cocktail, "Коктейль", "cocktail бар напитки алкоголь коктейли"),
    "fin:beer" to FinanceArt(R.drawable.fin_beer, "Пиво", "beer алкоголь бар напитки пивной паб pub"),
    "fin:cigarette" to FinanceArt(R.drawable.fin_cigarette, "Сигарета", "cigarette табак курение сигареты вейп smoke"),
    // Транспорт и поездки
    "fin:car" to FinanceArt(R.drawable.fin_car, "Авто", "car автомобиль машина тачка транспорт легковушка авто cars auto"),
    "fin:fuel" to FinanceArt(R.drawable.fin_fuel, "Бензин", "fuel заправка азс дизель бензин топливо авто petrol gas"),
    "fin:taxi" to FinanceArt(R.drawable.fin_taxi, "Такси", "taxi такси поездка транспорт яндекс водитель cab"),
    "fin:bus" to FinanceArt(R.drawable.fin_bus, "Автобус", "bus транспорт маршрутка проезд билет троллейбус общественный автобус"),
    "fin:rail" to FinanceArt(R.drawable.fin_rail, "Метро", "rail поезд электричка железная дорога транспорт проезд метро трамвай train subway"),
    "fin:bike" to FinanceArt(R.drawable.fin_bike, "Велосипед", "bike транспорт велик велоспорт прокат велосипед bicycle"),
    "fin:plane" to FinanceArt(R.drawable.fin_plane, "Поездки", "plane самолёт перелёт авиа путешествия отпуск билет рейс travel flight"),
    "fin:hotel" to FinanceArt(R.drawable.fin_hotel, "Отель", "hotel гостиница жильё отпуск поездка путешествие бронирование travel"),
    "fin:ticket" to FinanceArt(R.drawable.fin_ticket, "Билеты", "ticket билет проезд транспорт кино театр концерт tickets"),
    // Дом и связь
    "fin:house" to FinanceArt(R.drawable.fin_house, "Дом", "house квартира жильё недвижимость дача домик home"),
    "fin:rent" to FinanceArt(R.drawable.fin_rent, "Аренда", "rent съём квартира жильё ключ аренда ипотека"),
    "fin:lamp" to FinanceArt(R.drawable.fin_lamp, "Коммуналка", "lamp коммунальные услуги жкх квитанция лампа свет квартплата utilities"),
    "fin:power" to FinanceArt(R.drawable.fin_power, "Электричество", "power электричество энергия свет розетка жкх electricity"),
    "fin:tool" to FinanceArt(R.drawable.fin_tool, "Ремонт", "tool инструмент инструменты стройка мастер молоток сервис repair"),
    "fin:toilet_paper" to FinanceArt(R.drawable.fin_toilet_paper, "Туалетная бумага", "toilet paper гигиена санузел бытовые товары туалет бумага рулон tissue"),
    "fin:paper" to FinanceArt(R.drawable.fin_paper, "Бумага", "paper канцелярия документы лист офис печать канцтовары"),
    "fin:phone" to FinanceArt(R.drawable.fin_phone, "Телефон", "phone связь мобильный смартфон сотовый тариф звонки mobile"),
    "fin:web" to FinanceArt(R.drawable.fin_web, "Интернет", "web сеть вайфай связь провайдер онлайн wifi internet"),
    // Здоровье и уход
    "fin:med" to FinanceArt(R.drawable.fin_med, "Здоровье", "med медицина врач больница лечение клиника доктор аптека health"),
    "fin:pill" to FinanceArt(R.drawable.fin_pill, "Капсула", "pill лекарство лекарства таблетки аптека витамины здоровье medicine"),
    "fin:insurance" to FinanceArt(R.drawable.fin_insurance, "Страхование", "insurance страховка полис осаго каско защита"),
    "fin:gym" to FinanceArt(R.drawable.fin_gym, "Спорт", "gym фитнес тренировка зал спортзал гантели здоровье fitness"),
    "fin:heart" to FinanceArt(R.drawable.fin_heart, "Забота", "heart любовь помощь здоровье сердце благотворительность charity"),
    "fin:sex" to FinanceArt(R.drawable.fin_sex, "Половые символы", "sex отношения интим секс пол мужчина женщина"),
    "fin:condom" to FinanceArt(R.drawable.fin_condom, "Презерватив", "condom защита контрацепция аптека здоровье секс"),
    "fin:beauty" to FinanceArt(R.drawable.fin_beauty, "Уход", "beauty косметика салон уход парфюм макияж маникюр cosmetics"),
    "fin:flower" to FinanceArt(R.drawable.fin_flower, "Красота", "flower цветы букет подарок роза флористика flowers"),
    "fin:shirt" to FinanceArt(R.drawable.fin_shirt, "Одежда", "shirt одежда футболка рубашка вещи мода гардероб clothes"),
    "fin:shoe" to FinanceArt(R.drawable.fin_shoe, "Обувь", "shoe кроссовки туфли ботинки одежда кеды shoes"),
    // Семья и образование
    "fin:bear" to FinanceArt(R.drawable.fin_bear, "Дети", "bear ребёнок дети игрушки семья мишка детский kids"),
    "fin:paw" to FinanceArt(R.drawable.fin_paw, "Питомцы", "paw животные кошка кот собака корм лапа ветеринар pet"),
    "fin:leaf" to FinanceArt(R.drawable.fin_leaf, "Экология", "leaf природа растения сад зелень листья экология nature"),
    "fin:education" to FinanceArt(R.drawable.fin_education, "Образование", "education учёба школа университет курсы студент обучение study"),
    "fin:book" to FinanceArt(R.drawable.fin_book, "Книги", "book чтение книга литература учебники библиотека books"),
    // Досуг
    "fin:film" to FinanceArt(R.drawable.fin_film, "Кино", "film фильм кинотеатр подписка сериал досуг movie cinema"),
    "fin:game" to FinanceArt(R.drawable.fin_game, "Игры", "game игра приставка консоль геймпад досуг games gaming"),
    "fin:note" to FinanceArt(R.drawable.fin_note, "Музыка", "note нота музыка песни концерт подписка music"),
    "fin:headphones" to FinanceArt(R.drawable.fin_headphones, "Наушники", "headphones музыка звук гарнитура аудио наушник audio"),
    "fin:camera" to FinanceArt(R.drawable.fin_camera, "Фото", "camera фотоаппарат фотография съёмка техника photo"),
    "fin:art" to FinanceArt(R.drawable.fin_art, "Творчество", "art рисование краски хобби искусство палитра дизайн"),
    "fin:party" to FinanceArt(R.drawable.fin_party, "Праздник", "party вечеринка праздник день рождения развлечения birthday"),
    "fin:gift" to FinanceArt(R.drawable.fin_gift, "Подарок", "gift подарки сюрприз праздник день рождения present"),
    // Работа и финансы
    "fin:work" to FinanceArt(R.drawable.fin_work, "Портфель", "work работа зарплата заработок офис доход бизнес salary job"),
    "fin:laptop" to FinanceArt(R.drawable.fin_laptop, "Подработка", "laptop ноутбук компьютер фриланс техника работа подработка pc freelance"),
    "fin:bonus" to FinanceArt(R.drawable.fin_bonus, "Премия", "bonus бонус зарплата награда доход премия"),
    "fin:percent" to FinanceArt(R.drawable.fin_percent, "Кешбэк", "percent кэшбэк кешбек кэшбек проценты скидка акция cashback"),
    "fin:wallet" to FinanceArt(R.drawable.fin_wallet, "Кошелёк", "wallet кошелек деньги финансы баланс бюджет бумажник purse"),
    "fin:cash" to FinanceArt(R.drawable.fin_cash, "Наличные", "cash деньги купюры наличка рубли доход money"),
    "fin:card" to FinanceArt(R.drawable.fin_card, "Карта", "card банковская карта кредитка оплата банк пластик payment"),
    "fin:bank" to FinanceArt(R.drawable.fin_bank, "Банк", "bank финансы банк кредит вклад ипотека banking"),
    "fin:save" to FinanceArt(R.drawable.fin_save, "Накопления", "save сбережения копилка цель вклад депозит деньги savings"),
    "fin:rise" to FinanceArt(R.drawable.fin_rise, "Инвестиции", "rise акции биржа график рост ценные бумаги инвестиции stocks"),
    "fin:transfer" to FinanceArt(R.drawable.fin_transfer, "Перевод", "transfer деньги отправка перевод платеж сбп денег"),
    "fin:debt" to FinanceArt(R.drawable.fin_debt, "Долг", "debt долги займ заём кредит возврат долг loan"),
    "fin:refund" to FinanceArt(R.drawable.fin_refund, "Возврат", "refund возврат денег компенсация возмещение сдача return"),
    "fin:bill" to FinanceArt(R.drawable.fin_bill, "Счета", "bill счёт счётчик платёж квитанция чек оплата расходы receipt"),
    "fin:tax" to FinanceArt(R.drawable.fin_tax, "Налоги", "tax налог сбор пошлина государство штраф taxes"),
    // Прочее
    "fin:star" to FinanceArt(R.drawable.fin_star, "Избранное", "star звезда важное любимое избранные favorite"),
    "fin:other" to FinanceArt(R.drawable.fin_other, "Другое", "other разное прочее остальное прочие другое misc"),
)

internal fun categoryArt(key: String) = financeArt.getValue(if (key in financeArt) key else "fin:other")
