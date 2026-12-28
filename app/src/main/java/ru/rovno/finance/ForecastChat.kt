package ru.rovno.finance

import android.text.method.PasswordTransformationMethod
import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import java.math.BigDecimal
import android.text.Editable
import android.text.TextWatcher

private val SpendingMode.chatName get()=title
private val zero=BigDecimal.ZERO
internal val SpendingMode.symbol get()=when(this) {
    SpendingMode.SAVE -> R.drawable.ic_shield
    SpendingMode.BALANCED -> R.drawable.ic_scales
    SpendingMode.FREE -> R.drawable.ic_sun
}
internal val SpendingMode.color get()=when(this) {
    SpendingMode.SAVE -> green
    SpendingMode.BALANCED -> blue
    SpendingMode.FREE -> if(darkTheme) 0xffffc170.toInt() else 0xff975000.toInt()
}
private const val TURN_GAP=10
private fun MainActivity.typingLine(mode:SpendingMode)=row().apply {
    val name=mode.chatName
    contentDescription="$name печатает"
    accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
    minimumHeight=48.dp
    put(icon(mode.symbol,mode.color,19,32,tint(mode.color,30)),32.dp,32.dp)
    put(label("$name печатает",14,mode.color,true),wrap,left=10)
    val dots=List(3) {
        put(View(context).apply { background=shape(mode.color,3) },5.dp,5.dp,left=4)
    }
    if(ValueAnimator.areAnimatorsEnabled()) {
        val wave=ValueAnimator.ofFloat(0f,1f).apply {
            duration=Chat.typingMs
            interpolator=android.view.animation.LinearInterpolator()
            addUpdateListener { animation ->
                val t=animation.animatedFraction
                dots.forEachIndexed { index,dot ->
                    val phase=((t-index*.19f)/.46f).coerceIn(0f,1f)
                    val rise=kotlin.math.sin(Math.PI*phase).toFloat()
                    dot.translationY=-5.dp*rise
                    dot.alpha=.55f+.45f*rise
                }
            }
        }
        addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v:View) { wave.start() }
            override fun onViewDetachedFromWindow(v:View) { wave.cancel() }
        })
    }
}

internal fun MainActivity.forecastChat(source:Forecast) {
    val nameKey="group."+source.period.budgetKey
    var groupName=forecastPrefs.getString(nameKey,null) ?: DEFAULT_GROUP
    val sheet=Sheet(this,groupName,"4 участника",fullPage=true,slideMs=Chat.slideMs)
    sheet.heading.single()
    if(resources.configuration.screenWidthDp<360) sheet.heading.textSize=17f
    val live=source
    var active=BudgetDialogue(source).apply { restore(this@forecastChat) }
    val body=sheet.body
    val timeline=ChatTimeline(this,sheet,source.period.budgetKey)
    var manageLimit=source.limit!=null && (!active.editingLimit || active.applied)
    fun money(value:BigDecimal)=if(privacy.hidden) HIDDEN_AMOUNT else value.chatRubles()
    val delivery=ChatDelivery(sheet,timeline) { typingLine(it) }
    val selection=ReplySelection(sheet,delivery)
    val motion=ReplyMotion(sheet)
    sheet.onClosing={ motion.reset(); selection.finishRemoval(); selection.clear(); delivery.reset() }
    sheet.onDismiss { motion.reset(); selection.finishRemoval(); selection.clear(); delivery.reset() }
    var preview=active.previewPlan
    var pages=active.planPages
    var customNext=active.nextAmount
    var decision:String?=null
    var savedPlan:List<BigDecimal> = emptyList()
    var rejected=false
    var firstOption=true
    fun currentMode()=SpendingMode.entries.find { it.name==forecastPrefs.getString("mode",null) }
        ?: SpendingMode.BALANCED
    fun choose(data:Forecast,mode:SpendingMode) {
        if(!sheet.showing) return
        if(data.today!=java.time.LocalDate.now()) {
            sheet.close()
            refresh(true)
            message("Начался новый день. Откройте прогноз ещё раз.")
            return
        }
        if(data.limit==null) active.restart() else {
            if(active.step==BudgetStep.OFFERS) active.completeRound(mode)
            active.applied=true
        }
        active.editingLimit=false
        active.save(this)
        saveForecast(data,mode)
        delivery.reset()
        sheet.close()
        refresh(true)
    }
    fun sentText(a:BudgetAnswer):String {
        val amount=money(a.amount)
        val reply=when(a.choice) {
            "keep" -> Chat.keep(amount)
            "small" -> Chat.buySmall(amount)
            "five" -> Chat.five(amount)
            "zero" -> Chat.skipZero(amount)
            "plain" -> Chat.skip()
            else -> when(a.step) {
                BudgetStep.LIMIT -> if(a.detailed && a.prompt==AmountPrompt.NONE) Chat.acceptLimit(amount) else Chat.limit(amount)
                BudgetStep.SAVINGS -> if(a.amount.signum()==0) {
                    if(a.detailed) Chat.skip() else Chat.skipZero(amount)
                } else Chat.save(amount)
                BudgetStep.PURCHASE -> if(a.next==BudgetStep.PURCHASE_AMOUNT) Chat.yes() else Chat.no()
                BudgetStep.PURCHASE_AMOUNT -> if(a.amount.signum()==0) Chat.noPurchase() else Chat.buyLarge(amount)
                BudgetStep.CUSHION -> if(a.amount.signum()==0) Chat.noCushion() else Chat.ten(amount)
                BudgetStep.OFFERS -> error("Not an answer")
            }
        }
        // Already recorded answers remain editable after a script update.
        return reply.ifBlank { if(a.amount.signum()==0) Chat.continueEmpty() else amount }
    }
    var lastWasSent=false
    fun reply(text:String,sent:Boolean,note:String?,sentAt:Long,act:(()->Unit)?) {
        if(text.isBlank()) {
            if(sent) reply("Мой ответ",true,note,sentAt,act)
            return
        }
        if(sent) delivery.sent()
        val gap=if(sent) TURN_GAP else if(firstOption) 16 else 2
        if(!sent) firstOption=false
        lastWasSent=sent
        val message=body.put(row().apply {
            gravity=Gravity.CENTER_VERTICAL
            if(!sent) minimumHeight=48.dp
            if(!sent) contentDescription="Отправить · "+text.replace('\u00a0',' ')+(note?.let { " · $it" } ?: "")
            if(act!=null && sent) {
                tap { selection.show(this,act) }
                setOnLongClickListener { selection.show(this,act); true }
                contentDescription="Ваш ответ · $text. Нажмите, чтобы изменить"
            } else if(act!=null) tap { motion.select(this,submit=act) }
        },wrap,top=gap,align=Gravity.END)
        motion.register(message,sent)
        val bubble=message.put(column().apply {
            gravity=Gravity.END
            background=GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xff475ACE.toInt(),0xff2671C1.toInt())).apply {
                val r=18.dp.toFloat()
                cornerRadii=floatArrayOf(r,r,r,r,5.dp.toFloat(),5.dp.toFloat(),r,r)
            }
            pad(15,10)
        },wrap)
        val caption=label(text,15,Color.WHITE).apply {
            maxWidth=(resources.configuration.screenWidthDp-108).coerceAtLeast(150).dp
        }
        if(sent) bubble.put(TimedText(caption,timeline.stamp(message,bubble,"user",sentAt)),wrap)
        else bubble.put(caption,wrap)
        if(note!=null) bubble.put(label(note,13,0xffe2efff.toInt(),true),wrap,top=2)
        if(!sent) message.put(icon(R.drawable.ic_chat_send,if(darkTheme) 0xff71c6ff.toInt() else blue,17,27,tint(blue,34)),
            27.dp,27.dp,left=7)
    }
    fun bubbles(mode:SpendingMode,text:String,offer:String?=null,accept:(()->Unit)?=null,anchor:String=mode.name) {
        if(text.isBlank() && accept==null) return
        val group=body.put(row().apply { gravity=Gravity.TOP },top=if(lastWasSent) TURN_GAP else 6)
        lastWasSent=false
        group.put(icon(mode.symbol,mode.color,20,34,tint(mode.color,30)),34.dp,34.dp)
        val messages=group.put(column(),0,wrap,1f,left=8)
        delivery.register(mode,group,messages)
        // Explicit breaks keep decimal amounts intact and group adjacent bubbles under one name.
        val parts=text.lines().filter { it.isNotBlank() }.ifEmpty { listOf("") }
        parts.forEachIndexed { index,part ->
            val actionHere=index==parts.lastIndex && offer!=null
            val bubble=messages.put(column().apply {
                background=shape(field,16).apply {
                    val radius=16.dp.toFloat()
                    cornerRadii=floatArrayOf(4.dp.toFloat(),4.dp.toFloat(),radius,radius,radius,radius,radius,radius)
                }
                pad(13,9)
            },if(actionHere) fill else wrap,top=if(index==0) 0 else 3)
            if(index==0) bubble.put(label(mode.chatName,14,mode.color,true),wrap)
            val stamp=timeline.stamp(group,bubble,anchor)
            val caption=label(part,15).apply { chatSymbols(part); setLineSpacing(1.dp.toFloat(),1f) }
            if(part.isNotBlank()) bubble.put(if(actionHere) caption else TimedText(caption,stamp),wrap,top=if(index==0) 4 else 0)
            if(actionHere) {
                bubble.put(TimedText(label(offer,16,mode.color,true),stamp),top=8)
                if(accept==null) return@forEachIndexed
                val action=bubble.put(row().apply {
                    background=shape(tint(mode.color,28),12)
                    pad(12,9)
                },top=8)
                action.put(label(Chat.selectMode(),15,mode.color,true),0,wrap,1f)
                action.put(icon(R.drawable.ic_next,mode.color,18),18.dp,18.dp,left=5)
                bubble.contentDescription="Выбрать · "+mode.title+" · "+offer
                bubble.tap(accept)
            }
        }
    }
    fun person(anchor:String,mode:SpendingMode,text:String,offer:String?=null,accept:(()->Unit)?=null) {
        for((speaker,line) in extraMessages("$anchor.before")) bubbles(speaker,line)
        bubbles(mode,text,offer,accept,anchor)
        for((speaker,line) in extraMessages("$anchor.after")) bubbles(speaker,line)
    }
    fun offers(data:Forecast,winner:SpendingMode?=null) {
        if(data.planning && !privacy.hidden) {
            person("simpleSummary",SpendingMode.BALANCED,Chat.simpleSummary(
                money(requireNotNull(data.limit)),data.periodDays.toString(),money(requireNotNull(data.baseRate))))
        }
        person("summary",SpendingMode.SAVE,data.reserveSummary(privacy.hidden))
        val base=data.left
        for(mode in SpendingMode.entries) {
            val target=data.allowance(mode)
            val caption=when {
                privacy.hidden -> HIDDEN_AMOUNT
                target==null -> Chat.noFunds()
                else -> Chat.daily(money(target),data.end.paymentDate())
            }
            val pitch=when {
                target==null -> when(mode) {
                    SpendingMode.SAVE -> Chat.saveEmpty()
                    SpendingMode.BALANCED -> Chat.balanceEmpty()
                    SpendingMode.FREE -> Chat.freeEmpty()
                }
                data.planning -> when(mode) {
                    SpendingMode.SAVE -> Chat.simpleSave()
                    SpendingMode.BALANCED -> Chat.simpleBalance()
                    SpendingMode.FREE -> Chat.simpleFree()
                }
                data.days<3 -> when(mode) {
                    SpendingMode.SAVE -> Chat.saveShort()
                    SpendingMode.BALANCED -> Chat.balanceShort()
                    SpendingMode.FREE -> Chat.freeShort()
                }
                mode==SpendingMode.SAVE -> {
                    Chat.saveMode(money(base))
                }
                mode==SpendingMode.BALANCED -> Chat.balanceMode()
                else -> Chat.freeMode()
            }
            val anchor=when(mode) {
                SpendingMode.SAVE -> "saveMode"
                SpendingMode.BALANCED -> "balanceMode"
                SpendingMode.FREE -> "freeMode"
            }
            person(anchor,mode,pitch,caption,if(winner==null) ({ choose(data,mode) }) else null)
        }
        person("choose",SpendingMode.BALANCED,Chat.choose())
    }

    fun celebrate(winner:SpendingMode) {
        when(winner) {
            SpendingMode.SAVE -> {
                person("winBalance",SpendingMode.SAVE,Chat.winSave())
                bubbles(SpendingMode.BALANCED,Chat.balanceToSave())
                bubbles(SpendingMode.FREE,Chat.freeToSave())
            }
            SpendingMode.BALANCED -> {
                person("winBalance",SpendingMode.BALANCED,Chat.winBalance())
                bubbles(SpendingMode.SAVE,Chat.saveToBalance())
                bubbles(SpendingMode.FREE,Chat.freeToBalance())
            }
            SpendingMode.FREE -> {
                person("winBalance",SpendingMode.FREE,Chat.winFree())
                bubbles(SpendingMode.SAVE,Chat.saveToFree())
                bubbles(SpendingMode.BALANCED,Chat.balanceToFree())
            }
        }
        val intro=if(winner==SpendingMode.SAVE) Chat.bossSave() else Chat.boss()
        person("groupHint",SpendingMode.FREE,listOf(intro,Chat.groupHint()).joinToString("\n"))
    }

    fun render(animate:Boolean=true,afterReply:Boolean=false,draft:BudgetDialogue=active,archiveIndex:Int=-1):Unit {
        val archived=archiveIndex>=0
        if(!archived) {
            motion.reset()
            selection.clear()
            delivery.reset()
            timeline.reset()
            body.removeAllViews()
            firstOption=true
            lastWasSent=false
            sheet.leading.removeAllViews()
            sheet.leading.addView(privacy.eye(),40.dp,40.dp)
            draft.previous.forEachIndexed { index,record ->
                render(false,false,draft.replay(this,record),index)
            }
        }
        timeline.section(if(archived) archiveIndex else draft.previous.size)
        fun finish() {
            if(archived) return
            if(animate) delivery.deliver(afterReply) else timeline.finish()
            sheet.scrollToLatest()
        }
        fun outgoing(text:String,sent:Boolean,note:String?=null,sentAt:Long=0,act:(()->Unit)?=null) {
            // Editing a past answer discards only the branch following it.
            if(archived && act!=null) reply(text,sent,note,sentAt) {
                draft.previous.addAll(active.previous.take(archiveIndex))
                active=draft
                manageLimit=false
                draft.editingLimit=true
                act()
            } else reply(text,sent,note,sentAt,act)
        }
        val source=if(archived) draft.source else live
        val greeter=draft.greeter
        val step=draft.step
        val detail=draft.detailed
        val data=draft.forecast()
        val left=data.left.max(zero)
        val large=left.portion(20)
        val small=left.portion(10)
        val asking=draft.prompt!=AmountPrompt.NONE

        fun respond(animate:Boolean=true) {
            if(!draft.applied && draft.editingLimit) manageLimit=false
            if(!preview) pages=1
            draft.planPages=pages
            draft.previewPlan=preview
            draft.nextAmount=customNext
            draft.save(this)
            render(animate,afterReply=true)
        }
        fun rewind(change:()->Unit) {
            preview=false
            pages=1
            customNext=false
            decision=null
            draft.resumeEditing()
            draft.review=null
            draft.input=""
            change()
            respond(animate=false)
        }
        fun question(at:BudgetStep,expanded:Boolean,index:Int) {
            val (main,more)=when(at) {
                BudgetStep.LIMIT -> "proposeLimit" to "limitInfo"
                BudgetStep.SAVINGS -> "savings" to "savingInfo"
                BudgetStep.PURCHASE -> "purchase" to "example"
                BudgetStep.PURCHASE_AMOUNT -> "buy" to "buyInfo"
                BudgetStep.CUSHION -> "cushion" to "cushion"
                BudgetStep.OFFERS -> error("Rendered separately")
            }
            person(main,at.speaker,draft.question(at,false,privacy.hidden))
            fun returned(detail:Boolean) {
                if(draft.bookmark(at,detail) in draft.returned) outgoing(Chat.custom(),true) {
                    rewind {
                        if(index<draft.answers.size) draft.edit(index)
                        draft.forgetFrom(at)
                        draft.detailed=detail
                        draft.prompt=AmountPrompt.NONE
                        draft.input=""
                    }
                }
            }
            returned(false)
            if(expanded) {
                outgoing(Chat.details(),true) {
                    rewind {
                        if(index<draft.answers.size) draft.edit(index)
                        draft.detailed=false
                        draft.prompt=AmountPrompt.NONE
                        draft.input=""
                    }
                }
                person(more,at.speaker,draft.question(at,true,privacy.hidden))
                returned(true)
            }
        }
        fun saveLow(value:BigDecimal) {
            draft.review=null
            val saved=source.copy(limit=value,lowConfirmed=value,savings=zero,upcoming=zero,cushion=zero,
                reservedDebtIds=emptySet(),planRate=null,planStart=null)
            choose(saved,currentMode())
        }
        fun reviewLow(value:BigDecimal,next:Boolean=false):Boolean {
            if(!source.needsWarning(value)) return false
            val period=if(next) source.period.after(1) else source.period
            val key=period.budgetKey
            val token=key+"="+value.exact()
            if(draft.lastWarning==token || forecastPrefs.getString(key+".low",null)==value.exact()) {
                if(next) return false
                saveLow(value)
            } else {
                draft.lastWarning=token
                draft.review=LowReview(value,SpendingMode.entries.random(),next)
                draft.input=""
                respond()
            }
            return true
        }
        fun accept(value:BigDecimal,plan:Boolean=false,choice:String="") {
            if(step==BudgetStep.LIMIT && reviewLow(value)) return
            draft.answer(value,plan,choice)
            respond()
        }
        fun openAmount() {
            draft.returned.remove(draft.bookmark(step,detail))
            draft.prompt=AmountPrompt.CUSTOM
            respond()
        }
        fun custom()=outgoing(Chat.custom(),false) { openAmount() }
        fun details()=outgoing(Chat.details(),false) {
            draft.detailed=true
            respond()
        }
        fun amountOption(label:String,value:BigDecimal,choice:String="",hidden:String=label) {
            if(value.signum()>0 && label.isNotBlank()) outgoing(if(privacy.hidden) hidden.ifBlank { label } else label,false) { accept(value,choice=choice) }
        }
        fun options() {
            when(step) {
                BudgetStep.LIMIT -> {
                    if(source.limit!=null && source.limit.compareTo(draft.proposedLimit)!=0)
                        amountOption(Chat.keep(money(source.limit)),source.limit,"keep",hidden=Chat.keepHidden())
                    amountOption(if(detail) Chat.acceptLimit(money(draft.proposedLimit)) else Chat.limit(money(draft.proposedLimit)),draft.proposedLimit)
                    custom()
                    if(!detail) details()
                }
                BudgetStep.SAVINGS -> {
                    if(data.limit!=null && data.committed>=data.limit) {
                        outgoing(Chat.leave(),false) { choose(data,currentMode()) }
                        outgoing(Chat.changeSum(),false) {
                            draft.restart()
                            openAmount()
                        }
                        return
                    }
                    fun skip() {
                        val plain=detail || privacy.hidden || left.signum()==0 || Chat.skipZero(money(zero)).isBlank()
                        outgoing(if(plain) Chat.skip().ifBlank { if(left.signum()==0) Chat.continueEmpty() else "" } else Chat.skipZero(money(zero)),false) {
                            accept(zero,choice=if(plain) "plain" else "zero")
                        }
                    }
                    if(!detail) skip()
                    amountOption(Chat.save(money(large)),large,hidden=Chat.saveHidden())
                    if(left.signum()>0) custom()
                    if(detail) skip()
                    if(!detail && large.signum()>0) details()
                }
                BudgetStep.PURCHASE -> {
                    outgoing(if(left.signum()==0 && Chat.no().isBlank()) Chat.continueEmpty() else Chat.no(),false) { accept(zero) }
                    outgoing(Chat.yes(),false) { accept(zero,plan=true) }
                    if(!detail) details()
                }
                BudgetStep.PURCHASE_AMOUNT -> if(left.signum()<=0) {
                    outgoing(Chat.noPurchase().ifBlank { Chat.continueEmpty() },false) { accept(zero) }
                } else {
                    amountOption(Chat.buyLarge(money(large)),large,hidden=Chat.buyLargeHidden())
                    if(small<large) amountOption(Chat.buySmall(money(small)),small,"small",hidden=Chat.buySmallHidden())
                    custom()
                    if(!detail && small.signum()>0) details()
                }
                BudgetStep.CUSHION -> {
                    outgoing(if(left.signum()==0 && Chat.noCushion().isBlank()) Chat.continueEmpty() else Chat.noCushion(),false) { accept(zero) }
                    amountOption(Chat.five(money(left.portion(5))),left.portion(5),"five",hidden=Chat.fiveHidden())
                    amountOption(Chat.ten(money(small)),small,hidden=Chat.tenHidden())
                    if(left.signum()>0) custom()
                }
                BudgetStep.OFFERS -> Unit
            }
        }

        fun saveDecision(values:List<BigDecimal>,decline:Boolean=false,low:Boolean=false) {
            if(!sheet.showing || source.today!=java.time.LocalDate.now()) {
                sheet.close()
                refresh(true)
                message("Начался новый день. Откройте прогноз ещё раз.")
                return
            }
            if(source.limit==null || !decline) {
                val current=data.copy(savings=source.savings,upcoming=source.upcoming,cushion=source.cushion)
                saveForecast(current,currentMode())
            }
            if(!decline) forecastPrefs.edit().apply {
                values.forEachIndexed { index,value ->
                    val key=source.period.after(index+1).budgetKey
                    putString(key,value.exact())
                    if(low) putString(key+".low",value.exact()) else remove(key+".low")
                }
            }.apply()
            savedPlan=values
            rejected=decline
            decision=when {
                decline -> Chat.decline()
                values.size>1 -> Chat.acceptPlan()
                else -> ""
            }
            draft.applied=true
            customNext=false
            draft.input=""
            respond()
            refresh(true)
        }

        fun customPrompt(at:BudgetStep,index:Int,available:BigDecimal) {
            outgoing(Chat.custom(),true) {
                if(customNext && index==draft.answers.size) {
                    customNext=false
                    draft.input=""
                    respond()
                } else rewind {
                    if(index<draft.answers.size) draft.edit(index)
                    draft.prompt=AmountPrompt.NONE
                    draft.input=""
                }
            }
            val hint=when {
                customNext && index==draft.answers.size -> Chat.inputNext(draft.periodName)
                at==BudgetStep.LIMIT -> Chat.inputLimit(draft.periodName)
                at==BudgetStep.PURCHASE_AMOUNT -> Chat.inputPurchase(money(available))
                else -> Chat.inputRest(money(available))
            }
            val anchor=when {
                customNext && index==draft.answers.size -> "inputNext"
                at==BudgetStep.LIMIT -> "inputLimit"
                at==BudgetStep.PURCHASE_AMOUNT -> "inputPurchase"
                else -> "inputRest"
            }
            person(anchor,if(customNext && index==draft.answers.size) SpendingMode.BALANCED else at.speaker,hint)
        }
        fun planMark(page:Int=if(preview) pages else 0)="plan.$page"
        fun inputRow() {
            customPrompt(step,draft.answers.size,left)
            val line=body.put(row(),top=20)
            motion.register(line,false)
            val box=line.put(column(),0,wrap,1f)
            val field=moneyInput(box,"Сумма, ₽",draft.input,top=0)
            val edit=field.amount
            edit.filters=arrayOf(android.text.InputFilter.LengthFilter(24))
            if(privacy.hidden) {
                edit.transformationMethod=PasswordTransformationMethod.getInstance()
                field.calculator.visibility=View.GONE
            }
            edit.addTextChangedListener(object:TextWatcher {
                override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
                override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) {}
                override fun afterTextChanged(s:Editable?) {
                    draft.input=edit.value
                    draft.save(this@forecastChat)
                }
            })
            fun submit() {
                val value=parseAmount(edit.value)
                when {
                    value==null || value.stripTrailingZeros().scale()>2 -> edit.invalid("Введите сумму в рублях и копейках")
                    customNext -> motion.select(line,typed=true) {
                        if(!reviewLow(value,true)) saveDecision(listOf(value),low=source.needsWarning(value))
                    }
                    step!=BudgetStep.LIMIT && value>left -> edit.invalid("Сумма больше доступного остатка")
                    else -> motion.select(line,typed=true) { accept(value) }
                }
            }
            line.put(roundButton(R.drawable.ic_chat_send,"Ответить",::submit),40.dp,40.dp,left=8)
            edit.imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            edit.setOnEditorActionListener { _,_,_ -> submit(); true }
            val hasLimitChoice=draft.proposedLimit.signum()>0 || source.limit!=null
            if(customNext || step!=BudgetStep.LIMIT || hasLimitChoice) outgoing(Chat.ready(),false) {
                draft.returned.add(if(customNext) planMark() else draft.bookmark(step,detail))
                customNext=false
                draft.prompt=AmountPrompt.NONE
                draft.input=""
                respond(animate=false)
            }
        }

        val existing=source.limit
        fun management(existing:BigDecimal,showStatus:Boolean) {
            if(showStatus && source.veryLow) {
                person("manageBalance",SpendingMode.BALANCED,Chat.lowSaved(draft.periodName,money(existing)))
            } else if(showStatus) {
                val current=money(existing)
                if(!privacy.hidden && source.committed<existing)
                    person("within",SpendingMode.BALANCED,source.limitFeedback(false))
                if(source.exhausted && !privacy.hidden) {
                    val status=if(source.actual>existing) Chat.exceeded(current,money(source.actual-existing)) else Chat.spent(current)
                    val action=if(source.steps.isNotEmpty()) Chat.review(draft.periodName) else Chat.reviewNow()
                    person("exceeded",SpendingMode.BALANCED,"$status\n${source.exhaustedAdvice()}\n$action")
                } else person("manageBalance",greeter,when(greeter) {
                    SpendingMode.SAVE -> Chat.manageSave(draft.periodName,current)
                    SpendingMode.BALANCED -> Chat.manageBalance(draft.periodName,current)
                    SpendingMode.FREE -> Chat.manageFree(current)
                })
            }
            val change=if(!privacy.hidden && source.steps.isNotEmpty()) Chat.changeNext() else Chat.change()
            if(archived) {
                outgoing(change,true)
                return
            }
            outgoing(Chat.remove(),false) {
                choose(source.copy(limit=null,savings=zero,upcoming=zero,cushion=zero),currentMode())
            }
            outgoing(change,false) {
                manageLimit=false
                draft.changeLimit()
                preview=false
                pages=1
                customNext=false
                decision=null
                // An existing limit is context for the next period, not another user reply.
                if(source.steps.isNotEmpty()) draft.answer(existing,choice="existing")
                respond()
            }
        }
        val winner=draft.winner
        if((archived || manageLimit) && existing!=null && winner==null) {
            management(existing,true)
            finish()
            return
        }
        if(draft.welcome) {
            fun system(text:String)=body.put(label(text,14,muted,false,Gravity.CENTER),top=6)
            system("Чат «$groupName» создан")
            val counter=system("Участников: 4")
            val joins=SpendingMode.entries.map { system("${it.chatName} вступил в чат") }
            person("helloSave",SpendingMode.SAVE,Chat.helloSave())
            person("helloBalance",SpendingMode.BALANCED,Chat.helloBalance())
            person("helloFree",SpendingMode.FREE,Chat.helloFree())
            person("intro",SpendingMode.BALANCED,Chat.intro(draft.periodName))
            fun hint() {
                if(draft.hintInHistory) person("editHint",SpendingMode.FREE,Chat.editHint())
            }
            if(draft.roles) {
                outgoing(Chat.roles(),true) { rewind { draft.rewindWelcome() } }
                person("roleSave",SpendingMode.SAVE,Chat.roleSave(if(source.period.yearMode) "года" else "месяца"))
                person("roleBalance",SpendingMode.BALANCED,Chat.roleBalance())
                person("roleFree",SpendingMode.FREE,Chat.roleFree())
            }
            if(!draft.started) {
                fun begin(roles:Boolean) {
                    if(!roles && !forecastPrefs.getBoolean("chatEditHintShown",false)) {
                        forecastPrefs.edit().putBoolean("chatEditHintShown",true).apply()
                        draft.hintInHistory=true
                    }
                    if(roles) draft.roles=true else draft.started=true
                    respond()
                }
                outgoing(Chat.start(),false) { begin(false) }
                if(!draft.roles) outgoing(Chat.roles(),false) { begin(true) }
                if(!draft.opened) {
                    draft.opened=true
                    draft.save(this)
                    delivery.welcome(joins) { count ->
                        counter.text="Участников: $count"
                        sheet.subtitleView?.text=if(count==1) "1 участник" else "$count участника"
                    }
                } else finish()
                return
            }
            outgoing(Chat.start(),true) {
                rewind {
                    draft.restart()
                    draft.started=false
                    draft.hintInHistory=false
                }
            }
            hint()
        }
        fun loanReply(loan:DebtGroup,yes:Boolean,sent:Boolean) {
            outgoing(if(yes) Chat.loanYes() else Chat.loanNo(),sent) {
                if(sent) {
                    preview=false
                    customNext=false
                    decision=null
                    draft.reconsiderLoan(loan)
                } else draft.answerLoan(loan,yes)
                respond(animate=!sent)
            }
        }
        draft.answers.forEachIndexed { index,answer ->
            if(answer.choice!="existing") {
                question(answer.step,answer.detailed,index)
                if(answer.prompt==AmountPrompt.CUSTOM) {
                    val available=when(answer.step) {
                        BudgetStep.SAVINGS -> data.available
                        BudgetStep.PURCHASE_AMOUNT -> data.available-data.savings
                        else -> data.left+data.cushion
                    }
                    customPrompt(answer.step,index,available.max(zero))
                }
                outgoing(sentText(answer),true) {
                    delivery.reset()
                    preview=false
                    customNext=false
                    decision=null
                    draft.edit(index)
                    manageLimit=false
                    draft.editingLimit=true
                    draft.save(this)
                    render(animate=false)
                }
            }
            if(answer.step==BudgetStep.LIMIT) {
                for(loan in draft.loans) {
                    val yes=draft.loanAnswer(loan) ?: continue
                    person(draft.loanAnchor(loan),draft.loanSpeaker(loan),draft.loanQuestion(loan,privacy.hidden))
                    loanReply(loan,yes,true)
                }
            }
        }
        if(winner!=null && existing!=null) {
            offers(data,winner)
            outgoing(Chat.picked(winner.title),true,sentAt=draft.pickedAt) {
                rewind { }
            }
            celebrate(winner)
            management(existing,false)
            if(!archived && !draft.reacted) {
                draft.reacted=true
                draft.save(this)
            }
            finish()
            return
        }
        fun lowPrompt(review:LowReview) {
            if(!review.next) question(step,detail,draft.answers.size)
            if(asking || review.next) customPrompt(step,draft.answers.size,left)
            outgoing(Chat.limit(money(review.amount)),true) {
                draft.review=null
                draft.input=review.amount.exact()
                if(!review.next) draft.prompt=AmountPrompt.CUSTOM
                respond(false)
            }
            person("lowBalance",review.mode,review.question(source,privacy.hidden))
            outgoing(Chat.lowAccept(money(review.amount)),false) {
                draft.review=null
                if(review.next) saveDecision(listOf(review.amount),low=true) else saveLow(review.amount)
            }
            fun replace(custom:Boolean) {
                draft.review=null
                draft.input=""
                if(review.next) customNext=custom
                else draft.prompt=if(custom) AmountPrompt.CUSTOM else AmountPrompt.NONE
                respond()
            }
            outgoing(Chat.lowChange(),false) { replace(false) }
            outgoing(Chat.lowRemove(),false) {
                if(review.next) {
                    val key=source.period.after(1).budgetKey
                    forecastPrefs.edit().remove(key).remove(key+".low").apply()
                    draft.review=null
                    customNext=false
                    respond()
                } else choose(source.copy(limit=null,savings=zero,upcoming=zero,cushion=zero),currentMode())
            }
            outgoing(Chat.custom(),false) { replace(true) }
        }
        val review=draft.review
        if(review!=null && !review.next) {
            lowPrompt(review)
            finish()
            return
        }
        val loan=draft.pendingLoan
        val correction=step==BudgetStep.SAVINGS && data.steps.isNotEmpty()
        if(loan!=null) {
            person(draft.loanAnchor(loan),draft.loanSpeaker(loan),draft.loanQuestion(loan,privacy.hidden))
            loanReply(loan,true,false)
            loanReply(loan,false,false)
        } else if(correction) {
            val balanced=SpendingMode.BALANCED
            val plan=data.steps
            val duration=if(source.period.yearMode) "3 года" else "3 месяца"
            val more=Chat.more(duration)
            val next="следующий ${draft.periodName}"
            val current=data.copy(savings=source.savings,upcoming=source.upcoming,cushion=source.cushion)
            person("over",balanced,current.limitFeedback(privacy.hidden))
            val nextPage=Chat.nextPage()
            val pageCount=(plan.size+2)/3
            if(planMark(0) in draft.returned) outgoing(Chat.custom(),true)
            if(preview) {
                repeat(pages.coerceIn(1,pageCount)) { index ->
                    outgoing(if(index==0) more else nextPage,true) {
                        rewind {
                            pages=maxOf(index,1)
                            preview=index>0
                        }
                    }
                    person("row",balanced,data.planPreview(privacy.hidden,index))
                    if(planMark(index+1) in draft.returned) outgoing(Chat.custom(),true)
                }
            }
            val result=decision
            when {
                result!=null -> {
                    outgoing(if(savedPlan.size==1) Chat.take(money(savedPlan.first())).ifBlank { money(savedPlan.first()) } else result,true) {
                        decision=null
                        respond()
                    }
                    val confirmation=when {
                        rejected -> Chat.declined(money(source.limit ?: requireNotNull(data.limit)))
                        savedPlan.size>1 -> Chat.confirmed(source.period.after(savedPlan.size).title,next,money(savedPlan.first()))
                        else -> Chat.taken(next,money(savedPlan.first()))
                    }
                    person("confirmed",balanced,confirmation)
                    outgoing(Chat.again(),false) {
                        preview=false
                        decision=null
                        respond()
                    }
                    outgoing(Chat.done(),false) { sheet.close() }
                }
                review!=null -> lowPrompt(review)
                customNext -> inputRow()
                else -> {
                    if(preview) {
                        outgoing(Chat.acceptPlan(),false) {
                            saveDecision(if(pages==1) data.firstThree() else plan.take(pages*3))
                        }
                        if(pages<pageCount) outgoing(nextPage,false) { pages++; respond() }
                    } else {
                        outgoing(Chat.take(money(plan.first())),false) {
                            saveDecision(listOf(plan.first()))
                        }
                        outgoing(more,false) { pages=1; preview=true; respond() }
                    }
                    outgoing(Chat.decline(),false) { saveDecision(emptyList(),true) }
                    outgoing(Chat.custom(),false) { draft.returned.remove(planMark()); draft.input=""; customNext=true; respond() }
                }
            }
        } else if(step==BudgetStep.OFFERS) {
            offers(data)
            outgoing(Chat.restart(),false) {
                draft.restart()
                respond()
            }
        } else {
            question(step,detail,draft.answers.size)
            if(asking) inputRow() else options()
        }
        finish()
    }
    (sheet.heading.parent as View).tap {
        selection.finishRemoval()
        selection.clear()
        groupInfo(sheet,groupName,rename={ name ->
            groupName=name
            forecastPrefs.edit().putString(nameKey,name).apply()
            render(animate=false)
        },restart={
            timeline.reset(clear=true)
            active.startOver()
            active.save(this)
            preview=false
            pages=1
            customNext=false
            decision=null
            manageLimit=false
            render()
        },delete={
            sheet.privacyChanged=null
            sheet.close()
            active.delete(this)
            refresh(true)
        })
    }
    sheet.privacyChanged={ selection.finishRemoval(); render(animate=false) }
    val replay=active.winner!=null
    val resumed=if(replay) active.reacted else !manageLimit && active.opened
    render(animate=!resumed,afterReply=replay)
    sheet.show()
}
