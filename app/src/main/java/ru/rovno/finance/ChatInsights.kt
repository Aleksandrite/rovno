package ru.rovno.finance

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth

// Transient discussion. None of these scenarios writes to the ledger or changes today's allowance.
internal data class Insight(val question:String, val answer:String, val followUps:List<Insight> = emptyList(),
                            val speaker:SpendingMode = SpendingMode.BALANCED)

private fun BigDecimal.moneyText()=setScale(2,RoundingMode.HALF_UP).chatRubles()

private class MonthFlow {
    var salary = BigDecimal.ZERO
    var costs = BigDecimal.ZERO
}

internal fun Ledger.salaryInsight(data:Forecast):Insight {
    val end=YearMonth.from(data.today)
    val start=end.minusMonths(3)
    val flows=(0L..2L).associate { start.plusMonths(it) to MonthFlow() }
    readableDatabase.rawQuery("""SELECT m.occurred,m.amount,c.kind,c.title,m.sub,c.debt
        FROM accounted_movement m JOIN category c ON c.id=m.category_id
        WHERE m.occurred>=? AND m.occurred<? AND c.kind IN ('INCOME','EXPENSE')""",
        arrayOf(start.atDay(1).toString(),end.atDay(1).toString())).use { rows ->
        while(rows.moveToNext()) {
            val month=YearMonth.parse(rows.getString(0).take(7))
            val flow=flows.getValue(month)
            val amount=rows.getString(1).toBigDecimal()
            if(rows.getString(2)=="EXPENSE") flow.costs+=amount
            else if(rows.getInt(5)==0 && rows.getString(3).key()=="зарплата" &&
                rows.getString(4).key() in setOf("","оклад","аванс","зарплата"))
                flow.salary+=amount
        }
    }
    val salary=flows.values.minOf { it.salary }
    val costs=flows.values.maxOf { it.costs }
    val gap=salary-costs
    val usable=salary.signum()>0 && flows.values.all { it.costs.signum()>0 }
    val overview=when {
        salary.signum()==0 -> "Для прогноза нужны три полных месяца с зарплатой. Записывайте оклад и аванс в «Зарплату», премии отмечайте отдельно."
        !usable -> "В одном из трёх последних месяцев нет расходов. Пока не могу оценить, сколько останется от зарплаты."
        else -> {
            val result=when(gap.signum()) {
                1 -> "При таком сценарии на все цели вместе остаётся до ${gap.moneyText()} в месяц."
                0 -> "В таком месяце вся зарплата уйдёт на расходы."
                else -> "В таком месяце не хватит ${gap.abs().moneyText()}. Сначала стоит проверить крупные траты."
            }
            "За три полных месяца самая маленькая зарплата составила ${salary.moneyText()}, а самые большие расходы за месяц — ${costs.moneyText()}. Премии не учитываю.\n$result"
        }
    }
    val goals=goals().mapNotNull { goal ->
        val paid=goal.deposits.filter { it.time.toLocalDate()<=data.today }.sumOf { it.value }
        val left=goal.target-paid
        if(left.signum()<=0) return@mapNotNull null
        val pace=if(usable && gap.signum()>0) {
            val months=left.divide(gap,0,RoundingMode.CEILING)
            " Если направлять на эту цель весь расчётный остаток, понадобится ${months.exact()} мес."
        } else ""
        val terms=listOf(6,12,24).map { term ->
            val part=left.divide(term.toBigDecimal(),2,RoundingMode.CEILING)
            val check=when {
                !usable -> "Проверьте, помещается ли взнос в ваш бюджет."
                part>gap -> "По этому сценарию недостаёт ${(part-gap).moneyText()} в месяц. Попробуйте увеличить срок."
                else -> "На остальные цели останется до ${(gap-part).moneyText()} в месяц."
            }
            Insight("За $term мес.", "Для цели «${goal.title}» нужно откладывать ${part.moneyText()} в месяц. $check",
                speaker=SpendingMode.SAVE)
        }
        Insight(goal.title,"Уже отложено ${paid.moneyText()}. До цели осталось ${left.moneyText()}.$pace\nЗа какой срок хотите накопить?",terms,SpendingMode.SAVE)
    }
    val caution=if(data.paymentWarning!=null || data.reserveGap.signum()>0 || data.exhausted)
        "Сейчас бюджет ограничен. Сначала проверьте остаток и обязательные платежи."
        else "Это оценка на будущие месяцы. Новые платежи и резервы могут изменить срок."
    val prompt=if(goals.isEmpty()) "Добавьте цель в разделе накоплений, чтобы рассчитать срок." else "Какую цель посчитаем?"
    return Insight("Зарплата и цели","$overview\n$caution\n$prompt",goals)
}

private data class Purchase(val item:Product, val shop:String, val day:LocalDate, val receipt:Long, val funded:Boolean) {
    val pack=item.name.packageSize()
    val standard=pack?.let { item.unitCost().divide(it.amount,6,RoundingMode.HALF_UP) }
    val family=pack?.let { productFamily(item.name,it.unit) }
}

// Only compare a few well-defined types. A shared icon is not enough to suggest a replacement.
private val staple=Regex("""\b(молоко|кефир|гречка|сахар|рис|мука|овсяные хлопья)\b""")
private val fat=Regex("""(\d+(?:[.,]\d+)?)\s*%""")
private val specialty=Regex("""безлакт|растительн|кокос|соев|миндал|детск|сухое|сгущ|топлен|козье|каша|смесь|напиток|шоколад|ванил|сироп|пудра|заменитель""")

private fun productFamily(name:String,unit:String):String? {
    val text=name.subKey()
    val type=staple.findAll(text).singleOrNull()?.value ?: return null
    if(specialty.containsMatchIn(text)) return null
    if(type=="молоко" || type=="кефир") {
        if(unit!="л") return null
        val percent=fat.find(text)?.groupValues?.get(1)?.replace(',','.')?.toBigDecimalOrNull() ?: return null
        return "$type ${percent.exact()}%"
    }
    return type.takeIf { unit=="кг" }
}

internal fun Ledger.shoppingInsight(today:LocalDate):Insight {
    val purchases=mutableListOf<Purchase>()
    val since=today.minusDays(59)
    readableDatabase.rawQuery("""SELECT p.title,p.quantity,p.price,p.receipt_cost,m.sub,m.occurred,m.id,f.purchase_id
        FROM movement m JOIN product p ON p.movement_id=m.id JOIN category c ON c.id=m.category_id
        LEFT JOIN purchase_funding f ON f.purchase_id=m.id
        WHERE c.kind='EXPENSE' AND m.occurred>=? AND m.occurred<? ORDER BY m.occurred DESC,m.id DESC""",
        arrayOf(since.toString(),today.plusDays(1).toString())).use { rows ->
        while(rows.moveToNext()) {
            val name=rows.getString(0)
            if(name.isReceiptPlaceholder()) continue
            val product=Product(name,rows.getString(1).toBigDecimal(),rows.getString(2).toBigDecimal(),
                rows.getString(3)?.toBigDecimal())
            purchases.add(Purchase(product,rows.getString(4).trim(),LocalDate.parse(rows.getString(5).take(10)),rows.getLong(6),!rows.isNull(7)))
        }
    }
    val question="Разобрать покупки"
    if(purchases.isEmpty()) return Insight(question,"За 60 дней нет покупок с названиями товаров. Добавьте чек или внесите товары вручную.")
    val total=purchases.filterNot { it.funded }.sumOf { it.item.cost }
    val recent=purchases.filter { it.family!=null && it.shop.isNotBlank() }
        .distinctBy { it.shop.subKey() to it.item.name.subKey() }
    val cheapest=recent.groupBy { it.family }.mapValues { (_,items) -> items.minBy { requireNotNull(it.standard) } }
    val groups=purchases.groupBy { it.item.name.subKey() }.values.sortedByDescending { rows -> rows.filterNot { it.funded }.sumOf { it.item.cost } }
    val options=groups.take(5).map { rows ->
        val last=rows.first()
        val own=rows.filterNot { it.funded }
        val spent=own.sumOf { it.item.cost }
        val count=own.distinctBy { it.receipt }.size
        val locations=rows.groupBy { it.shop.ifBlank { "Без магазина" } + if(it.funded) " (за чужой счёт)" else "" }.entries.joinToString("\n") { (place,items) ->
            "$place · количество ${items.sumOf { it.item.quantity }.exact()} · ${items.sumOf { it.item.cost }.moneyText()}"
        }
        val other=cheapest[last.family]
        val comparison=if(other!=null && last.standard!=null && requireNotNull(other.standard)<last.standard) {
            val unit=requireNotNull(last.pack).unit
            val delta=(last.standard-requireNotNull(other.standard))*last.pack.amount
            "Последняя цена — ${last.standard.moneyText()} за $unit. В чеке от ${other.day.format(dateFormat)} в «${other.shop}» товар «${other.item.name}» стоил ${requireNotNull(other.standard).moneyText()} за $unit. На такой же объём разница около ${delta.moneyText()}. Сверьте состав и цену на полке."
        } else "Более дешёвого сопоставимого варианта в этих чеках пока не вижу."
        val actions=if(count<2) emptyList() else listOf(
            Insight("Это необходимая покупка","Оставим её в бюджете. Можно сравнить цены при следующей покупке."),
            Insight("Что даст одна покупка реже?", "Если за те же 60 дней пропустить одну такую покупку, можно сэкономить в среднем ${spent.divide(count.toBigDecimal(),2,RoundingMode.DOWN).moneyText()}.",
                speaker=SpendingMode.SAVE))
        Insight(last.item.name,"За 60 дней на этот товар ушло ${spent.moneyText()} своих денег. Личных чеков — $count.\n$locations\n$comparison",actions)
    }
    return Insight(question,"За 60 дней на товары с известными названиями ушло ${total.moneyText()}. Покажу до пяти самых затратных позиций. Какую разберём?",options)
}
