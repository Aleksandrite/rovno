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

// Persist the path, not rendered messages. The same answers can be redrawn safely
// when privacy changes or the available funds change between sessions.
internal class BudgetDialogue(private val live:Forecast) {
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

    fun completeRound(mode:SpendingMode) {
        winner=mode
        pickedAt=System.currentTimeMillis()
        reacted=false
        snapshot=forecast().roundSnapshot()
    }
    fun resumeEditing() {
        if(winner!=null) {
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

    fun startOver() {
        previous.clear()
        restart()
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
    val proposedLimit get()=source.spent+source.balance.max(BigDecimal.ZERO)
    val periodName=if(source.period.yearMode) "год" else "месяц"
    var opened=false
    var welcome=source.limit==null
    var started=source.limit!=null
    var roles=false
    var hintInHistory=false
    var editingLimit=false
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
        return source.copy(limit=limit,planStart=source.planStart.takeIf { same },planRate=source.planRate.takeIf { same },
            reservedDebtIds=loanAnswers.filterValues { it }.keys.toSet(),
            savings=amount(BudgetStep.SAVINGS) ?: BigDecimal.ZERO,
            upcoming=amount(BudgetStep.PURCHASE_AMOUNT) ?: BigDecimal.ZERO,
            cushion=amount(BudgetStep.CUSHION) ?: BigDecimal.ZERO)
    }

    private fun resetQuestion() {
        review=null
        if(winner!=null) resumeEditing()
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
                !source.enough && forecast().left>amount -> BudgetStep.CUSHION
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
        val json=record().put("previous",JSONArray(previous))
        context.forecastPrefs.edit().putString(key,json.toString()).apply()
    }

    // Keep a flat sequence of paths, never a copy of the displayed (possibly masked) text.
    fun changeLimit() {
        val old=record().put("existing",live.limit?.exact())
            .put("snapshot",snapshot ?: live.roundSnapshot())
        previous.add(old)
        restart()
        welcome=false
        started=true
        editingLimit=true
        greeter=SpendingMode.entries.random()
    }

    fun replay(context:Context,record:JSONObject):BudgetDialogue {
        val past=BudgetDialogue(live)
        past.source=live.copy(limit=record.getString("existing").toBigDecimal())
        past.read(context,record,true)
        return past
    }

    private fun record():JSONObject {
        val turns=JSONArray()
        for(a in answers) turns.put(JSONObject().put("step",a.step.name).put("amount",a.amount.exact())
            .put("prompt",a.prompt.name).put("info",a.detailed).put("next",a.next.name).put("choice",a.choice))
        val json=JSONObject().put("turns",turns).put("info",detailed).put("prompt",prompt.name).put("input",input)
        json.put("welcome",welcome).put("started",started).put("roles",roles)
            .put("hintInHistory",hintInHistory).put("editingLimit",editingLimit)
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
        if(archived || winner!=null) {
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
        opened=true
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
                if(!source.enough) Chat.fallback()
                else Chat.limitInfo(periodName,until).lines().filterNot { hidden && it.contains("₽") }.joinToString("\n")
            } else {
                val intro=if(source.enough) {
                    val average=source.history.sumOf { it }.divide(source.history.size.toBigDecimal(),2,RoundingMode.HALF_UP)
                    Chat.average(money(average))
                } else Chat.little()
                val bills=if(source.scheduled.signum()>0)
                    Chat.bills(until,money(source.scheduled)) else ""
                val question=if(proposedLimit.signum()==0) Chat.askLimit(periodName)
                    else Chat.proposeLimit(money(proposedLimit),periodName)
                listOf(intro,bills,question).filter { it.isNotBlank() }.joinToString("\n")
            }
            BudgetStep.SAVINGS -> when {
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
                    !source.enough -> Chat.early()
                    hidden -> Chat.hidden()
                    weekDelta.signum()<0 -> Chat.less(money(-weekDelta))
                    weekDelta.signum()>0 -> Chat.moreSpent(money(weekDelta))
                    else -> Chat.equal()
                }
                "$intro\n${Chat.purchase()}"
            }
            BudgetStep.PURCHASE_AMOUNT -> when {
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
