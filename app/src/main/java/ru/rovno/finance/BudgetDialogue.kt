package ru.rovno.finance

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode

internal enum class BudgetStep(val speaker:SpendingMode) {
    LIMIT(SpendingMode.BALANCED), SAVINGS(SpendingMode.SAVE),
    PURCHASE(SpendingMode.FREE), PURCHASE_AMOUNT(SpendingMode.SAVE),
    CUSHION(SpendingMode.SAVE), OFFERS(SpendingMode.BALANCED)
}

internal enum class AmountPrompt { NONE, CUSTOM, LESS }
internal data class BudgetAnswer(
    val step:BudgetStep, val amount:BigDecimal, val detailed:Boolean,
    val prompt:AmountPrompt, val next:BudgetStep
)

internal fun BigDecimal.portion(percent:Int):BigDecimal =
    (max(BigDecimal.ZERO)*percent.toBigDecimal()).movePointLeft(2).setScale(2,RoundingMode.DOWN)

// Persist the path, not rendered messages. The same answers can be redrawn safely
// when privacy changes or the available funds change between sessions.
internal class BudgetDialogue(val source:Forecast) {
    val answers=mutableListOf<BudgetAnswer>()
    val loans=source.borrowed.filterNot { it.closed }
    val loanAnswers=mutableMapOf<Long,Boolean>()
    val pendingLoan get()=if(step==BudgetStep.SAVINGS) loans.firstOrNull { it.first.id !in loanAnswers } else null
    fun loanSpeaker(loan:Debt)=SpendingMode.entries[(loan.first.id % SpendingMode.entries.size).toInt()]

    fun loanQuestion(loan:Debt,hidden:Boolean):String {
        val sum=if(hidden) HIDDEN_AMOUNT else loan.remaining.chatRubles()
        val date=loan.due?.let { if(it<source.today) "Срок возврата прошёл ${it.paymentDate()}" else "Срок возврата — ${it.paymentDate()}" }
        val name=loan.person
        return when(loanSpeaker(loan)) {
            SpendingMode.SAVE -> "По долгу «$name» вам осталось вернуть $sum. "+(date?.let { "$it. " } ?: "")+
                "Зарезервировать эту сумму в бюджете на $periodName?"
            SpendingMode.BALANCED -> "По записи «$name» осталось вернуть $sum. "+(date?.let { "$it. " } ?: "")+
                "Отложим деньги сейчас, чтобы не включать их в дневную норму?"
            SpendingMode.FREE -> "Ещё есть долг «$name» — $sum\n"+(date?.let { "$it\n" } ?: "")+
                "Отложим сейчас, чтобы потом без суеты? 🙂"
        }
    }

    fun reconsiderLoan(loan:Debt) {
        if(answers.size>1) answers.subList(1,answers.size).clear()
        loanAnswers.remove(loan.first.id)
        resetQuestion()
    }

    val step get()=answers.lastOrNull()?.next ?: BudgetStep.LIMIT
    val proposedLimit=source.spent+source.balance.max(BigDecimal.ZERO)
    val periodName=if(source.period.yearMode) "год" else "месяц"
    var detailed=false
    var prompt=AmountPrompt.NONE
    var input=""
    var applied=false
    private val key="chat."+source.period.budgetKey
    private val weekDelta=source.week.sumOf { it }-source.previousWeek

    fun forecast():Forecast {
        fun amount(step:BudgetStep)=answers.firstOrNull { it.step==step }?.amount
        return source.copy(limit=amount(BudgetStep.LIMIT),
            reservedDebtIds=loanAnswers.filterValues { it }.keys.toSet(),
            savings=amount(BudgetStep.SAVINGS) ?: BigDecimal.ZERO,
            upcoming=amount(BudgetStep.PURCHASE_AMOUNT) ?: BigDecimal.ZERO,
            cushion=amount(BudgetStep.CUSHION) ?: BigDecimal.ZERO)
    }

    private fun resetQuestion() {
        detailed=false
        prompt=AmountPrompt.NONE
        input=""
        applied=false
    }

    fun answer(amount:BigDecimal,planPurchase:Boolean=false) {
        val next=when(step) {
            BudgetStep.LIMIT -> BudgetStep.SAVINGS
            BudgetStep.SAVINGS -> BudgetStep.PURCHASE
            BudgetStep.PURCHASE, BudgetStep.PURCHASE_AMOUNT -> when {
                planPurchase -> BudgetStep.PURCHASE_AMOUNT
                !source.enough && forecast().left>amount -> BudgetStep.CUSHION
                else -> BudgetStep.OFFERS
            }
            BudgetStep.CUSHION -> BudgetStep.OFFERS
            BudgetStep.OFFERS -> return
        }
        answers.add(BudgetAnswer(step,amount,detailed,prompt,next))
        resetQuestion()
    }

    fun edit(index:Int) {
        if(index==0) loanAnswers.clear()
        val old=answers[index]
        answers.subList(index,answers.size).clear()
        resetQuestion()
        detailed=old.detailed
        prompt=old.prompt
        if(prompt!=AmountPrompt.NONE) input=old.amount.exact()
    }

    fun restart() {
        answers.clear()
        loanAnswers.clear()
        resetQuestion()
    }

    fun save(context:Context) {
        val turns=JSONArray()
        for(a in answers) turns.put(JSONObject().put("step",a.step.name).put("amount",a.amount.exact())
            .put("prompt",a.prompt.name).put("info",a.detailed).put("next",a.next.name))
        val json=JSONObject().put("turns",turns).put("info",detailed).put("prompt",prompt.name).put("input",input)
        val selected=JSONObject()
        loanAnswers.forEach { (id,yes) -> selected.put(id.toString(),yes) }
        json.put("loans",selected).put("applied",applied)
        context.forecastPrefs.edit().putString(key,json.toString()).apply()
    }

    fun restore(context:Context) {
        val raw=context.forecastPrefs.getString(key,null) ?: return
        runCatching {
            val json=JSONObject(raw)
            val turns=json.getJSONArray("turns")
            for(i in 0 until turns.length()) {
                val a=turns.getJSONObject(i)
                val next=BudgetStep.valueOf(a.getString("next"))
                require(step.name==a.getString("step") && next.ordinal>step.ordinal)
                answers.add(BudgetAnswer(step,a.getString("amount").toBigDecimal(),a.getBoolean("info"),
                    AmountPrompt.valueOf(a.getString("prompt")),next))
            }
            detailed=json.getBoolean("info")
            prompt=AmountPrompt.valueOf(json.getString("prompt"))
            input=json.getString("input")
            applied=json.optBoolean("applied",source.limit!=null && step==BudgetStep.OFFERS)
            val selected=json.optJSONObject("loans")
            for(loan in loans) {
                val id=loan.first.id
                if(selected?.has(id.toString())==true) loanAnswers[id]=selected.getBoolean(id.toString())
            }
            if(!applied && answers.size>1 && loans.any { it.first.id !in loanAnswers }) {
                answers.subList(1,answers.size).clear()
                resetQuestion()
            }
        }.onFailure { restart() }
    }

    fun question(at:BudgetStep,detail:Boolean,hidden:Boolean):String {
        fun money(value:BigDecimal)=if(hidden) HIDDEN_AMOUNT else value.chatRubles()
        val data=forecast()
        val until=source.end.paymentDate()
        val endPeriod=if(source.period.yearMode) "года" else "месяца"
        val available=data.available.max(BigDecimal.ZERO)
        val forPurchase=available-data.savings
        val recommended=money(available.portion(20))
        val large=money(forPurchase.portion(20))
        val small=money(forPurchase.portion(10))
        return when(at) {
            BudgetStep.LIMIT -> if(detail) {
                "Лимит — это все траты за $periodName. Средний расход за день берём из прошлых месяцев.\nВычтем из лимита траты и резервы, а остаток разделим на дни до $until включительно."
            } else {
                val intro=if(source.enough) {
                    val average=source.history.sumOf { it }.divide(source.history.size.toBigDecimal(),2,RoundingMode.HALF_UP)
                    "В прошлые месяцы вы тратили в среднем ${money(average)} в день."
                } else "Истории трат пока мало. Начнём с баланса."
                val bills=if(source.scheduled.signum()>0)
                    "\nНа регулярные платежи до $until оставим ${money(source.scheduled)}." else ""
                if(proposedLimit.signum()==0) "$intro$bills Какой лимит установим на $periodName?"
                else "$intro$bills\nБаланс плюс уже потраченное — ${money(proposedLimit)}. Берём эту сумму за лимит на $periodName?"
            }
            BudgetStep.SAVINGS -> when {
                data.limit!=null && data.committed>=data.limit -> data.limitFeedback(hidden)
                available.signum()==0 && data.debtReserve.signum()>0 -> "После резерва на возврат долга свободных средств не останется. Предлагаю пока не откладывать."
                available.signum()==0 && data.scheduled.signum()>0 -> "На регулярные платежи до $until потребуется ${money(data.scheduled)}. После них свободных средств не останется. Предлагаю пока не откладывать."
                available.signum()==0 -> "Свободного остатка нет. Вы можете изменить лимит или продолжить без накоплений."
                detail -> "Резерв $recommended — это примерно пятая часть остатка лимита. Он страхует от перерасхода в конце $endPeriod. Если отложить меньше, дневная норма вырастет, но запас на конец $endPeriod станет тоньше."
                else -> "В пределах установленного лимита на текущую дату осталось ${money(available)}. Срок — до $until включительно. Рекомендую отложить $recommended: это сохранит резерв и не урежет текущие траты. Какую сумму фиксируем?"
            }
            BudgetStep.PURCHASE -> if(detail) {
                val intro=if(!hidden && weekDelta.signum()<0) "Часть экономии можно оставить на покупку" else "Например, на телефон или поездку"
                "$intro\nВыбирайте «$PLAN_PURCHASE», и мы заранее учтём покупку в бюджете\nНет планов — выбирайте «Не планирую»"
            } else {
                val intro=when {
                    hidden -> "Заглянем чуть вперёд 🙂"
                    weekDelta.signum()<0 -> "Ого, за неделю на ${money(-weekDelta)} меньше, чем за прошлую\nКрасиво сэкономили 👏"
                    source.previousWeek.signum()==0 && !source.enough -> "Сравнивать недели пока рано 🙂"
                    weekDelta.signum()>0 -> "За неделю улетело на ${money(weekDelta)} больше, чем за прошлую\nБывает 🙂"
                    else -> "Две недели подряд потратили поровну 🙂"
                }
                "$intro\nПланируете крупную покупку, которую ещё не учли?"
            }
            BudgetStep.PURCHASE_AMOUNT -> when {
                forPurchase.signum()<=0 -> "Остаток исчерпан. Вернитесь к предыдущим вопросам, чтобы изменить лимит или накопления."
                detail -> "Резерв вычитается из лимита до расчёта дневной нормы. $large — рекомендуемый вариант с запасом; $small — минимальный резерв. Свою сумму можно ввести вручную."
                else -> "Хорошо. Какую сумму зарезервировать под крупные покупки? Рекомендую $large — это сохранит запас на конец $endPeriod."
            }
            BudgetStep.CUSHION -> "Для оценки обычных расходов пока недостаточно данных. Какую сумму вы хотите дополнительно оставить на непредвиденные расходы до $until?"
            BudgetStep.OFFERS -> error("Offers are rendered separately")
        }
    }
}

internal fun BigDecimal.chatRubles()=rubles().replace(' ','\u00a0')

// Describe a goal for the next period without applying a new limit automatically.
internal fun Forecast.limitFeedback(hidden:Boolean,brief:Boolean=false):String {
    val target=requireNotNull(limit)
    val excess=committed-target
    val next=if(period.yearMode) "в следующем году" else "в следующем месяце"
    val periodPair=if(period.yearMode) "два года" else "два месяца"
    val periodName=if(period.yearMode) "год" else "месяц"
    if(hidden) return "Лимит уже исчерпан. Вы можете сохранить его как ориентир или изменить сумму."
    val costs=bookedAhead+scheduled+debtReserve
    val context=when {
        costs.signum()==0 -> "Вы уже потратили ${spent.chatRubles()}."
        brief -> "С учётом платежей выйдет ${committed.chatRubles()}."
        else -> "С учётом платежей и резервов на ${costs.chatRubles()} расходы за $periodName составят ${committed.chatRubles()}."
    }
    if(excess.signum()==0) return "$context Это ровно ваш лимит. Чтобы удержать средний расход, $next можно оставить ту же сумму."
    val difference=if(costs.signum()>0) "Это на ${excess.chatRubles()} больше лимита."
        else "Мы вышли за лимит на ${excess.chatRubles()}."
    val suggested=target-excess
    val advice=when {
        suggested.signum()<=0 -> "Лучше возвращаться к цели постепенно. Можно распределить перерасход на несколько периодов."
        brief -> "Ориентир $next — ${suggested.chatRubles()}."
        else -> "Чтобы за $periodPair в среднем выйти на ${target.chatRubles()} в $periodName, попробуйте $next уложиться в ${suggested.chatRubles()}."
    }
    return if(brief && costs.signum()==0) "$difference $advice" else "$context $difference $advice"
}
