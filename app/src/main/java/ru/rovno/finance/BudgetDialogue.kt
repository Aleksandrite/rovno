package ru.rovno.finance

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode

internal enum class BudgetStep(val speaker:SpendingMode) {
    LIMIT(SpendingMode.BALANCED), SAVINGS(SpendingMode.SAVE),
    PURCHASE(SpendingMode.FREE), PURCHASE_AMOUNT(SpendingMode.FREE),
    CUSHION(SpendingMode.SAVE), OFFERS(SpendingMode.BALANCED)
}

internal enum class AmountPrompt { NONE, CUSTOM }
private fun readPrompt(name:String)=if(name=="LESS") AmountPrompt.CUSTOM else AmountPrompt.valueOf(name)
internal data class BudgetAnswer(
    val step:BudgetStep, val amount:BigDecimal, val detailed:Boolean,
    val prompt:AmountPrompt, val next:BudgetStep, val choice:String=""
)

internal fun BigDecimal.portion(percent:Int):BigDecimal =
    (max(BigDecimal.ZERO)*percent.toBigDecimal()).movePointLeft(2).setScale(2,RoundingMode.DOWN)

internal val Forecast.reserveBudget get()=if(canShowGuide) available else BigDecimal.ZERO
internal val Forecast.reserveRoom get()=(reserveBudget-savings-upcoming-cushion).max(BigDecimal.ZERO)

// Persist the path, not rendered messages. The same answers can be redrawn safely
// when privacy changes or the available funds change between sessions.
internal class BudgetDialogue(live:Forecast) {
    var quick=!live.historyReady
        private set
    val needsBalance get()=live.needsOpeningBalance ||
        (live.limit==null && !live.hasCash && step==BudgetStep.LIMIT && review==null && !planningNext &&
            (quick || (live.balanceKnown && live.balance.signum()==0)))
    fun updateBalance(data:Forecast) {
        live=data
        // Keep the user's answers, including the snapshot of a completed plan.
        if(snapshot!=null) return
        source=data
        loans=data.borrowed.filterNot { it.closed }.groupDebts(monthly=true)
    }
    var live=live
        private set
    var source=live
        private set
    var winner:SpendingMode?=null
        private set
    var reacted=false
    var greeter=SpendingMode.entries.random()
    var pickedAt=0L
    val previous=mutableListOf<JSONObject>()
    // A return keeps the user's message at the original question, even after reopening.
    val returned=mutableSetOf<String>()
    fun bookmark(at:BudgetStep,detail:Boolean)=at.name+if(detail) ".detail" else ""
    fun forgetFrom(at:BudgetStep) {
        returned.removeAll { key -> key.startsWith("plan") ||
            BudgetStep.entries.drop(at.ordinal).any { key.startsWith(it.name+".") || key==it.name } }
    }

    var review:LowReview?=null
    var lastWarning:String?=null
    private var snapshot:JSONObject?=null

    fun rememberQuickResult() {
        snapshot=forecast().roundSnapshot()
    }
    fun completeRound(mode:SpendingMode) {
        winner=mode
        pickedAt=System.currentTimeMillis()
        reacted=false
        snapshot=forecast().roundSnapshot()
    }
    fun resumeEditing() {
        if(winner!=null || (quick && snapshot!=null)) {
            source=live
            loans=source.borrowed.filterNot { it.closed }.groupDebts(monthly=true)
            loanAnswers.keys.retainAll(loans.flatMap { it.ids }.toSet())
        }
        winner=null
        snapshot=null
        reacted=false
        applied=false
        editingLimit=true
    }

    fun startOver(keepHistory:Boolean=false) {
        changingCurrent=false
        if(!keepHistory) previous.clear()
        restart()
        quick=!live.historyReady && (keepHistory || !live.hasCash)
        welcome=false
        opened=true
        started=true
        roles=false
        hintInHistory=false
        editingLimit=true
    }
    private var deleted=false
    fun delete(context:Context) {
        deleted=true
        val period=live.period.budgetKey
        val prefs=context.forecastPrefs
        // Keep other months, the annual budget and the ledger intact.
        val editor=prefs.edit().remove(key).remove("group."+period).remove(period)
        for(field in prefs.all.keys) {
            if(field.startsWith("$period.")) editor.remove(field)
        }
        editor.remove("chatEditHintShown").apply()
    }

    val answers=mutableListOf<BudgetAnswer>()
    var loans=source.borrowed.filterNot { it.closed }.groupDebts(monthly=true)
        private set
    private val loanAnswers=mutableMapOf<Long,Boolean>()
    fun loanAnswer(loan:DebtGroup)=loan.ids.map { loanAnswers[it] }.distinct().singleOrNull()
    fun answerLoan(loan:DebtGroup,yes:Boolean) { loan.ids.forEach { loanAnswers[it]=yes } }
    val pendingLoan get()=if(step==BudgetStep.SAVINGS) loans.firstOrNull { loanAnswer(it)==null } else null
    fun loanSpeaker(loan:DebtGroup)=SpendingMode.entries[(loan.ids.min()%SpendingMode.entries.size).toInt()]
    fun loanAnchor(loan:DebtGroup):String {
        val suffix=when(loanSpeaker(loan)) {
            SpendingMode.SAVE -> "Save"
            SpendingMode.BALANCED -> "Balance"
            SpendingMode.FREE -> "Free"
        }
        return (if(loan.multipleDates) "debtDates" else "debt")+suffix
    }

    fun loanQuestion(loan:DebtGroup,hidden:Boolean):String {
        if(loan.multipleDates) return loan.scheduleText(loanSpeaker(loan),hidden,source.today)
        val sum=if(hidden) HIDDEN_AMOUNT else loan.remaining.chatRubles()
        val date=loan.lead.due?.let { if(it<source.today) Chat.overdue(it.paymentDate()) else Chat.due(it.paymentDate()) }.orEmpty()
        return when(loanSpeaker(loan)) {
            SpendingMode.SAVE -> Chat.debtSave(loan.person,sum,if(date.isEmpty()) "" else "$date. ",periodName)
            SpendingMode.BALANCED -> Chat.debtBalance(loan.person,sum,if(date.isEmpty()) "" else "$date. ")
            SpendingMode.FREE -> Chat.debtFree(loan.person,sum,if(date.isEmpty()) "" else "$date\n")
        }
    }

    fun reconsiderLoan(loan:DebtGroup) {
        forgetFrom(BudgetStep.SAVINGS)
        if(answers.size>1) answers.subList(1,answers.size).clear()
        loans.dropWhile { it!=loan }.forEach { group -> group.ids.forEach(loanAnswers::remove) }
        resetQuestion()
    }

    val step get()=answers.lastOrNull()?.next ?: BudgetStep.LIMIT
    val proposedLimit:BigDecimal get() {
        if(!source.hasCash) return BigDecimal.ZERO
        val total=source.spent+source.balance
        if(!quick) return total
        val due=source.scheduled+source.debtReserve+source.unreservedDue
        // Only the suggestion leaves a 5% buffer. Never deduct it again from a chosen amount.
        return total-(source.balance-due).portion(5)
    }
    val periodName=if(source.period.yearMode) "год" else "месяц"
    var opened=false
    var welcome=source.limit==null
    var started=source.limit!=null
    var roles=false
    var hintInHistory=false
    var editingLimit=false
    var extendedReply=false
        private set
    var changingCurrent=false
        private set
    // "existing" is the equivalent path saved by earlier versions.
    val planningNext get()=when(answers.firstOrNull()?.choice) {
        "nextPlan", "existing" -> true
        else -> false
    }
    var detailed=false
    var prompt=AmountPrompt.NONE
    var input=""
    var applied=false
    var planPages=1
    var previewPlan=false
    var nextAmount=false
    private val key="chat."+source.period.budgetKey
    private val weekDelta get()=source.week.sumOf { it }-source.previousWeek

    fun forecast():Forecast {
        fun amount(step:BudgetStep)=answers.firstOrNull { it.step==step }?.amount
        val limit=amount(BudgetStep.LIMIT)
        val same=limit!=null && source.limit?.compareTo(limit)==0
        return source.copy(limit=limit,simpleBudget=quick && !planningNext,planStart=source.planStart.takeIf { same },planRate=source.planRate.takeIf { same },
            reservedDebtIds=loanAnswers.filterValues { it }.keys.toSet(),
            savings=amount(BudgetStep.SAVINGS) ?: BigDecimal.ZERO,
            upcoming=amount(BudgetStep.PURCHASE_AMOUNT) ?: BigDecimal.ZERO,
            cushion=amount(BudgetStep.CUSHION) ?: BigDecimal.ZERO)
    }

    private fun resetQuestion() {
        review=null
        if(winner!=null || (quick && snapshot!=null)) resumeEditing()
        detailed=false
        prompt=AmountPrompt.NONE
        input=""
        applied=false
        planPages=1
        previewPlan=false
        nextAmount=false
    }

    fun answer(amount:BigDecimal,planPurchase:Boolean=false,choice:String="") {
        val next=when(step) {
            BudgetStep.LIMIT -> BudgetStep.SAVINGS
            BudgetStep.SAVINGS -> BudgetStep.PURCHASE
            BudgetStep.PURCHASE, BudgetStep.PURCHASE_AMOUNT -> when {
                planPurchase -> BudgetStep.PURCHASE_AMOUNT
                !source.enough && forecast().reserveRoom>amount -> BudgetStep.CUSHION
                else -> BudgetStep.OFFERS
            }
            BudgetStep.CUSHION -> BudgetStep.OFFERS
            BudgetStep.OFFERS -> return
        }
        answers.add(BudgetAnswer(step,amount,detailed,prompt,next,choice))
        resetQuestion()
    }

    fun edit(index:Int) {
        if(index==0) loanAnswers.clear()
        val old=answers[index]
        forgetFrom(old.step)
        answers.subList(index,answers.size).clear()
        resetQuestion()
        detailed=old.detailed
        prompt=old.prompt
        if(prompt!=AmountPrompt.NONE) input=old.amount.exact()
    }

    fun rewindWelcome() {
        restart()
        started=false
        roles=false
        hintInHistory=false
    }

    fun restart() {
        answers.clear()
        returned.clear()
        loanAnswers.clear()
        resetQuestion()
    }

    fun save(context:Context) {
        // A pending text watcher or animation from a dismissed sheet must not restore the chat.
        if(deleted) return
        val json=conversation()
        context.forecastPrefs.edit().putString(key,json.toString()).apply()
    }

    // Keep a flat sequence of paths, never a copy of the displayed (possibly masked) text.
    fun changeLimit(extended:Boolean=false) {
        val old=record().put("existing",live.limit?.exact())
            .put("snapshot",snapshot ?: live.roundSnapshot())
        if(extended) old.put("extended",true)
        previous.add(old)
        changingCurrent=true
        restart()
        quick=!extended && !live.historyReady
        welcome=false
        started=true
        editingLimit=true
        greeter=SpendingMode.entries.random()
    }

    // Keep the completed round, including the final exchange, separate from the
    // next setup. Reopening before acknowledgement must not apply removal again.
    data class Removal(val speaker:SpendingMode,val balance:BigDecimal,val acknowledgement:String?)
    var removal:Removal?=null
        private set
    val needsAcknowledgement get()=previous.lastOrNull()?.let { it.has("removedBy") && !it.has("ack") }==true

    fun removeLimit(context:Context,speaker:SpendingMode,next:Boolean) {
        changeLimit()
        previous.last().put("removedBy",speaker.name).put("cashAtRemoval",live.balance.exact())
        val key=(if(next) live.period.after(1) else live.period).budgetKey
        val prefs=context.forecastPrefs
        val editor=prefs.edit().remove(key).remove("$key.low").remove("$key.start").remove("$key.rate").remove("$key.simple")
        for(suffix in listOf("savings","upcoming","cushion","debts")) editor.remove("$key.$suffix")
        editingLimit=!next
        changingCurrent=false
        live=if(next) live.copy(plannedNext=null) else live.copy(limit=null,lowConfirmed=null,simpleBudget=false,
            savings=BigDecimal.ZERO,upcoming=BigDecimal.ZERO,cushion=BigDecimal.ZERO,
            reservedDebtIds=emptySet(),planStart=null,planRate=null)
        source=live
        editor.putString(this.key,conversation().toString()).apply()
    }

    fun acknowledge(context:Context,text:String,discuss:Boolean) {
        if(!needsAcknowledgement) return
        previous.last().put("ack",text)
        if(discuss) startOver(keepHistory=true)
        save(context)
    }

    fun replay(context:Context,record:JSONObject):BudgetDialogue {
        val past=BudgetDialogue(live)
        past.source=live.copy(limit=record.optString("existing").toBigDecimalOrNull())
        past.read(context,record,true)
        SpendingMode.entries.find { it.name==record.optString("removedBy") }?.let {
            past.removal=Removal(it,record.getString("cashAtRemoval").toBigDecimal(),
                record.optString("ack").takeIf(String::isNotEmpty))
        }
        return past
    }

    private fun conversation()=record().put("previous",JSONArray(previous))

    private fun record():JSONObject {
        val turns=JSONArray()
        for(a in answers) turns.put(JSONObject().put("step",a.step.name).put("amount",a.amount.exact())
            .put("prompt",a.prompt.name).put("info",a.detailed).put("next",a.next.name).put("choice",a.choice))
        val json=JSONObject().put("turns",turns).put("info",detailed).put("prompt",prompt.name).put("input",input)
        json.put("welcome",welcome).put("started",started).put("roles",roles)
            .put("hintInHistory",hintInHistory).put("editingLimit",editingLimit)
            .put("changingCurrent",changingCurrent).put("quick",quick)
        val selected=JSONObject()
        loanAnswers.forEach { (id,yes) -> selected.put(id.toString(),yes) }
        json.put("planPages",planPages).put("previewPlan",previewPlan).put("nextAmount",nextAmount)
        json.put("loans",selected).put("applied",applied)
        json.put("winner",winner?.name).put("reacted",reacted).put("snapshot",snapshot)
        json.put("lastWarning",lastWarning)
        review?.let {
            json.put("review",JSONObject().put("amount",it.amount.exact()).put("mode",it.mode.name).put("next",it.next))
        }
        return json.put("returned",JSONArray(returned)).put("greeter",greeter.name).put("pickedAt",pickedAt)
    }

    fun restore(context:Context) {
        val raw=context.forecastPrefs.getString(key,null) ?: return
        runCatching {
            val json=JSONObject(raw)
            read(context,json,false)
            json.optJSONArray("previous")?.let { rounds ->
                for(i in 0 until rounds.length()) previous.add(rounds.getJSONObject(i))
            }
        }.onFailure { restart() }
    }

    private fun read(context:Context,json:JSONObject,archived:Boolean) {
        greeter=SpendingMode.entries.find { it.name==json.optString("greeter") } ?: greeter
        pickedAt=json.optLong("pickedAt")
        json.optJSONArray("returned")?.let { marks ->
            for(i in 0 until marks.length()) returned.add(marks.getString(i))
        }
        val turns=json.getJSONArray("turns")
        for(i in 0 until turns.length()) {
            val a=turns.getJSONObject(i)
            val next=BudgetStep.valueOf(a.getString("next"))
            require(step.name==a.getString("step") && next.ordinal>step.ordinal)
            answers.add(BudgetAnswer(step,a.getString("amount").toBigDecimal(),a.getBoolean("info"),
                readPrompt(a.getString("prompt")),next,a.optString("choice")))
        }
        detailed=json.getBoolean("info")
        prompt=readPrompt(json.getString("prompt"))
        input=json.getString("input")
        applied=json.optBoolean("applied",source.limit!=null && step==BudgetStep.OFFERS)
        planPages=json.optInt("planPages",1).coerceIn(1,256)
        previewPlan=json.optBoolean("previewPlan",false)
        nextAmount=json.optBoolean("nextAmount",false)
        lastWarning=json.optString("lastWarning").takeIf { it.isNotEmpty() }
        review=json.optJSONObject("review")?.let {
            LowReview(it.getString("amount").toBigDecimal(),SpendingMode.valueOf(it.getString("mode")),it.getBoolean("next"))
        }
        if(applied && step==BudgetStep.OFFERS && (archived || live.limit?.compareTo(answers.first().amount)==0)) {
            winner=SpendingMode.entries.find { it.name==json.optString("winner",context.forecastPrefs.getString("mode",null).orEmpty()) }
            reacted=json.optBoolean("reacted",false)
        }
        quick=json.optBoolean("quick",!live.historyReady && answers.size<=1 && !planningNext && !applied)
        if(archived || winner!=null || (quick && applied)) {
            snapshot=json.optJSONObject("snapshot")
            snapshot?.let {
                source=source.replaySnapshot(it)
                loans=source.borrowed.filterNot { debt -> debt.closed }.groupDebts(monthly=true)
            }
        }
        val selected=json.optJSONObject("loans")
        for(loan in loans) for(id in loan.ids) {
            if(selected?.has(id.toString())==true) loanAnswers[id]=selected.getBoolean(id.toString())
        }
        if(!applied && answers.size>1 && loans.any { loanAnswer(it)==null }) {
            answers.subList(1,answers.size).clear()
            resetQuestion()
        }
        welcome=json.optBoolean("welcome",false)
        started=json.optBoolean("started",true)
        roles=json.optBoolean("roles",false)
        hintInHistory=json.optBoolean("hintInHistory",false)
        editingLimit=json.optBoolean("editingLimit",false)
        changingCurrent=json.optBoolean("changingCurrent",false)
        extendedReply=json.optBoolean("extended",false)
        opened=true
    }

    fun question(at:BudgetStep,detail:Boolean,hidden:Boolean,data:Forecast=forecast()):String {
        fun money(value:BigDecimal)=if(hidden) HIDDEN_AMOUNT else value.chatRubles()
        val until=source.end.paymentDate()
        val endPeriod=if(source.period.yearMode) "года" else "месяца"
        val available=data.reserveBudget.max(BigDecimal.ZERO)
        val forPurchase=available-data.savings
        val recommended=money(available.portion(20))
        val large=money(forPurchase.portion(20))
        val small=money(forPurchase.portion(10))
        return when(at) {
            BudgetStep.LIMIT -> if(quick) {
                val start=if(source.scheduled.signum()>0)
                    "Трат пока мало, поэтому посчитаем просто: отложим на регулярные платежи, а остальное разделим по дням с небольшим запасом."
                    else "Трат пока мало, поэтому посчитаем просто: разделим доступные деньги на оставшиеся дни и оставим небольшой запас."
                val reserve=source.spent+source.balance-proposedLimit
                val buffer=if(reserve.signum()>0 && !hidden) " В предложенной сумме оставили ${money(reserve)} в запасе." else ""
                val warning=source.paymentWarning?.takeIf { it.byBalance }?.let {
                    if(hidden) " Проверьте обязательные платежи." else " "+it.details()
                }.orEmpty()
                "$start$buffer$warning Какой лимит поставить на $periodName?"
            } else if(detail) {
                if(!source.balanceKnown) "Пока доход не записан, делим лимит на число дней в периоде. После записи поступления учтём баланс."
                else if(!source.hasCash) "Лимит можно задать заранее. Когда появятся свободные деньги, пересчитаем ориентир по балансу."
                else if(!source.enough) Chat.fallback()
                else Chat.limitInfo(periodName,until).lines().filterNot { hidden && it.contains("₽") }.joinToString("\n")
            } else {
                val intro=if(!source.hasCash || source.paymentWarning?.byBalance==true) {
                    listOfNotNull(Chat.little().takeUnless { source.enough },source.cashMessage(at.speaker,hidden)).joinToString("\n")
                } else if(source.enough) {
                    val average=source.history.sumOf { it }.divide(source.history.size.toBigDecimal(),2,RoundingMode.HALF_UP)
                    Chat.average(money(average))
                } else Chat.little()
                val bills=if(source.hasCash && source.paymentWarning?.byBalance!=true && source.scheduled.signum()>0)
                    Chat.bills(until,money(source.scheduled)) else ""
                val question=if(proposedLimit.signum()==0) Chat.askLimit(periodName)
                    else Chat.proposeLimit(money(proposedLimit),periodName)
                listOf(intro,bills,question).filter { it.isNotBlank() }.joinToString("\n")
            }
            BudgetStep.SAVINGS -> when {
                data.paymentWarning!=null -> data.cashMessage(at.speaker,hidden)
                data.planOnly && available.signum()>0 -> if(detail)
                    "Сумма ${recommended} составляет 20% планового бюджета. Она будет учтена после поступления средств."
                    else data.cashMessage(at.speaker,hidden)+"\nМожно заранее указать, какую часть будущего дохода направить на накопления."
                !data.hasCash -> data.cashMessage(at.speaker,hidden)
                data.limit!=null && data.actual>data.limit && changingCurrent && !planningNext -> if(hidden) Chat.hiddenLimit()
                    else Chat.exceeded(money(data.limit),money(data.actual-data.limit))+" Сохранить эту сумму на текущий $periodName?"
                data.limit!=null && data.committed>=data.limit -> data.limitFeedback(hidden)
                available.signum()==0 && data.debtReserve.signum()>0 -> Chat.debtEmpty()
                available.signum()==0 && data.scheduled.signum()>0 -> Chat.billEmpty(until,money(data.scheduled))
                available.signum()==0 -> Chat.empty()
                detail -> Chat.savingInfo(recommended,endPeriod)
                data.planning -> Chat.savingPlan(money(available))
                else -> Chat.savings(money(available),until,recommended)
            }
            BudgetStep.PURCHASE -> if(detail) {
                val intro=if(source.enough && !hidden && weekDelta.signum()<0) Chat.saved() else Chat.example()
                listOf(intro,if(Chat.yes().isBlank()) "" else Chat.buyYesInfo(Chat.yes()),
                    if(Chat.no().isBlank()) "" else Chat.buyNoInfo(Chat.no())).joinToString("\n")
            } else {
                val intro=when {
                    !data.hasCash -> data.cashMessage(at.speaker,hidden)
                    !source.enough -> Chat.early()
                    hidden -> Chat.hidden()
                    weekDelta.signum()<0 -> Chat.less(money(-weekDelta))
                    weekDelta.signum()>0 -> Chat.moreSpent(money(weekDelta))
                    else -> Chat.equal()
                }
                "$intro\n${Chat.purchase()}"
            }
            BudgetStep.PURCHASE_AMOUNT -> when {
                data.planOnly && forPurchase.signum()>0 -> if(detail)
                    "Можно заложить $large или $small. Это 20% или 10% оставшегося бюджета."
                    else "Пока просто запланируем покупку. Сколько оставить на неё из будущих поступлений?"
                !source.hasCash -> "Когда деньги появятся, вернёмся к покупке. Пока продолжим без резерва."
                forPurchase.signum()<=0 -> Chat.buyEmpty()
                detail -> Chat.buyInfo(large,small)
                else -> Chat.buy(large,money(forPurchase))
            }
            BudgetStep.CUSHION -> Chat.cushion(until)
            BudgetStep.OFFERS -> error("Offers are rendered separately")
        }
    }
}

internal fun BigDecimal.chatRubles()=rubles().replace(' ','\u00a0')

internal fun Forecast.quickResult(hidden:Boolean):String {
    if(hidden) return "Дневная сумма рассчитана. Покажите суммы, чтобы проверить расчёт."
    if(!canShowGuide) return cashMessage(SpendingMode.SAVE,false)
    if(veryLow) return Chat.lowSaved(if(period.yearMode) "год" else "месяц",requireNotNull(limit).chatRubles())
    val target=requireNotNull(limit)
    if(exhausted) return if(actual>target) Chat.exceeded(target.chatRubles(),(actual-target).chatRubles())
        else Chat.spent(target.chatRubles())
    val bills=scheduled+debtReserve
    val note=if(bills.signum()>0) "На платежи и долги отложено ${bills.chatRubles()}. " else ""
    val cash=if(balance<target-spent) "Расчёт ограничен балансом. " else ""
    val result=if(dailyGuide.signum()==0) "Свободных денег почти нет." else
        "${left.chatRubles()} на ${days.daysText()} — это ${dailyGuide.chatRubles()} в день."
    val rounding=if(dailyGuide.signum()>0 && dailyGuide*days.toBigDecimal()<left)
        " Округлил вниз до копеек, чтобы не выйти за доступную сумму." else ""
    return "${cash}${note}Быстрый расчёт до конца периода, включая сегодня. $result$rounding"
}
