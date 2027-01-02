package ru.rovno.finance

import android.text.method.PasswordTransformationMethod
import android.animation.ValueAnimator
import android.graphics.Color
import android.view.Gravity
import android.view.View
import java.math.BigDecimal
import android.text.Editable
import android.text.TextWatcher

private val SpendingMode.chatName get()=title
private val zero=BigDecimal.ZERO
private data class CorrectionDraft(val values:List<BigDecimal>,val decline:Boolean,val low:Boolean)
internal val SpendingMode.symbol get()=when(this) {
    SpendingMode.SAVE -> R.drawable.ic_shield
    SpendingMode.BALANCED -> R.drawable.ic_scales
    SpendingMode.FREE -> R.drawable.ic_sun
}
private const val TURN_GAP=10
private fun MainActivity.typingLine(mode:SpendingMode)=row().apply {
    val name=mode.chatName
    contentDescription="$name печатает"
    accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
    minimumHeight=48.dp
    put(chatAvatar(mode),36.dp,36.dp)
    put(label("$name печатает",14,mode.chatColor).financeFont(640),wrap,left=9)
    val dots=List(3) {
        put(View(context).apply { background=shape(mode.chatColor,3) },5.dp,5.dp,left=4)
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

internal fun MainActivity.forecastChat(source:Forecast,closed:()->Unit={}) {
    val draft=BudgetDialogue(source).apply { restore(this@forecastChat) }
    prepareForecastChat(source,draft,closed).open()
}

internal fun MainActivity.prepareForecastChat(source:Forecast,draft:BudgetDialogue,closed:()->Unit):ChatOpening {
    val opening=ChatOpening()
    val nameKey="group."+source.period.budgetKey
    var groupName=forecastPrefs.getString(nameKey,null) ?: DEFAULT_GROUP
    val sheet=Sheet(this,groupName,"4 участника",fullPage=true,slideMs=Chat.slideMs)
    sheet.heading.single()
    if(resources.configuration.screenWidthDp<360) sheet.heading.textSize=17f
    var active=draft
    val body=sheet.body
    val rows=ChatRows(body)
    val timeline=ChatTimeline(this,sheet,source.period.budgetKey)
    var manageLimit=source.limit!=null && (!active.editingLimit || active.applied)
    fun money(value:BigDecimal)=if(privacy.hidden) HIDDEN_AMOUNT else value.chatRubles()
    val delivery=ChatDelivery(sheet,timeline) { typingLine(it) }
    val selection=ReplySelection(sheet,delivery)
    val motion=ReplyMotion(sheet)
    // Keep input immediately available in memory, but serialize history only after a pause.
    val inputHandler=android.os.Handler(android.os.Looper.getMainLooper())
    var pending:BudgetDialogue?=null
    val persistInput=Runnable { pending?.save(this@prepareForecastChat); pending=null }
    fun flushInput() {
        if(pending==null) return
        inputHandler.removeCallbacks(persistInput)
        persistInput.run()
    }
    fun stopChat() {
        flushInput()
        motion.reset()
        selection.finishRemoval()
        selection.clear()
        delivery.reset()
    }
    sheet.onClosing=::stopChat
    sheet.onDismiss { stopChat(); closed() }
    var preview=active.previewPlan
    var pages=active.planPages
    var customNext=active.nextAmount
    // A proposed correction belongs to this open sheet until the user taps Done.
    var decision:CorrectionDraft?=null
    var closingAfterReply=false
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
        requireNotNull(data.limit)
        if(active.step==BudgetStep.OFFERS) active.completeRound(mode)
        else if(data.simpleBudget && active.answers.isNotEmpty()) active.rememberQuickResult()
        active.applied=true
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
    fun reply(text:String,sent:Boolean,note:String?,sentAt:Long,opensForm:Boolean=false,act:(()->Unit)?):Unit = opening.row {
        if(text.isBlank()) {
            if(sent) reply("Мой ответ",true,note,sentAt,act=act)
            return@row
        }
        if(sent) delivery.sent()
        val gap=if(sent) TURN_GAP else if(firstOption) 16 else 4
        if(!sent) firstOption=false
        lastWasSent=sent
        val key=ChatRowKey("user",text,gap,note,act!=null)
        fun View.bindEdit(action:()->Unit) {
            tap { selection.show(this,action) }
            setOnLongClickListener { selection.show(this,action); true }
            contentDescription="Ваш ответ · $text. Нажмите, чтобы изменить"
        }
        if(!sent) rows.trim() else rows.take(key)?.let { cached ->
            if(act!=null) with(cached.root) {
                setOnClickListener { selection.show(this,act) }
                setOnLongClickListener { selection.show(this,act); true }
            }
            motion.register(cached.root,true)
            val (bubble,stamp)=cached.stamps.single()
            timeline.stamp(cached.root,bubble,"user",sentAt,stamp)
            return@row
        }
        val message=body.put(row().apply {
            gravity=Gravity.CENTER_VERTICAL
            if(!sent) minimumHeight=48.dp
            if(!sent) contentDescription="Отправить · "+text.replace('\u00a0',' ')+(note?.let { " · $it" } ?: "")
            if(act!=null && sent) {
                bindEdit(act)
            } else if(act!=null && opensForm) tap(act)
            else if(act!=null) tap { motion.select(this,submit=act) }
        },wrap,top=gap,align=Gravity.END)
        motion.register(message,sent)
        val bubble=message.put(column().apply {
            gravity=Gravity.END
            background=ChatStyle.outgoing(sent)
            if(sent) pad(14,10) else pad(16,11)
        },wrap)
        val caption=label(text,15,if(sent) Color.WHITE else 0xffdce7ff.toInt()).apply {
            chatText(text,if(sent) 590 else 630)
            maxWidth=(resources.configuration.screenWidthDp-108).coerceAtLeast(150).dp
        }
        if(sent) {
            val stamp=timeline.stamp(message,bubble,"user",sentAt)
            message.tag=ChatRow(key,message).apply { stamps.add(bubble to stamp) }
            bubble.put(TimedText(caption,stamp),wrap)
        } else bubble.put(caption,wrap)
        if(note!=null) bubble.put(label(note,13,0xffe2efff.toInt()).financeFont(630),wrap,top=2)
        if(!sent) message.put(icon(R.drawable.ic_chat_send,0xffabccff.toInt(),18,32).apply {
            background=ChatStyle.send()
        },32.dp,32.dp,left=9)
    }
    fun bubbles(mode:SpendingMode,text:String,offer:String?=null,accept:(()->Unit)?=null,anchor:String=mode.name) = opening.row {
        if(text.isBlank() && accept==null) return@row
        val gap=if(lastWasSent) TURN_GAP else 6
        lastWasSent=false
        val key=ChatRowKey(mode.name,text,gap,anchor,offer=offer)
        val reusable=accept==null
        if(!reusable) rows.trim() else rows.take(key)?.let { cached ->
            val group=cached.root
            delivery.register(mode,group,group.getChildAt(1) as android.widget.LinearLayout)
            for((bubble,stamp) in cached.stamps) timeline.stamp(group,bubble,anchor,existing=stamp)
            return@row
        }
        val group=body.put(row().apply { gravity=Gravity.TOP },top=gap)
        val cached=if(reusable) ChatRow(key,group).also { group.tag=it } else null
        group.put(chatAvatar(mode),36.dp,36.dp)
        val messages=group.put(column(),0,wrap,1f,left=9)
        delivery.register(mode,group,messages)
        // Explicit breaks keep decimal amounts intact and group adjacent bubbles under one name.
        val parts=text.lines().filter { it.isNotBlank() }.ifEmpty { listOf("") }
        parts.forEachIndexed { index,part ->
            val actionHere=index==parts.lastIndex && offer!=null
            val bubble=messages.put(column().apply {
                background=ChatStyle.incoming(mode.chatColor,index==0,index==parts.lastIndex)
                pad(13,9)
            },if(actionHere) fill else wrap,top=if(index==0) 0 else 4)
            if(index==0) bubble.put(label(mode.chatName,14,mode.chatColor).financeFont(750),wrap)
            val stamp=timeline.stamp(group,bubble,anchor)
            cached?.stamps?.add(bubble to stamp)
            val caption=label(part,15,ChatStyle.text).apply { chatText(part); setLineSpacing(1.dp.toFloat(),1f) }
            if(part.isNotBlank()) bubble.put(if(actionHere) caption else TimedText(caption,stamp),wrap,top=if(index==0) 3 else 0)
            if(actionHere) {
                bubble.put(TimedText(label(offer,16,mode.chatColor).financeFont(710),stamp),top=8)
                if(accept==null) return@forEachIndexed
                val action=bubble.put(row().apply {
                    background=shape(tint(mode.chatColor,28),12)
                    pad(12,9)
                },top=8)
                action.put(label(Chat.selectMode(),15,mode.chatColor).financeFont(660),0,wrap,1f)
                action.put(icon(R.drawable.ic_next,mode.chatColor,18),18.dp,18.dp,left=5)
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
    var discussion = emptyList<Insight>()
    var insightRequest = 0
    var comparing = false
    fun offers(data:Forecast,winner:SpendingMode?=null, expanded:Boolean=false) {
        if(!data.canShowGuide) {
            bubbles(SpendingMode.BALANCED,data.cashMessage(SpendingMode.BALANCED,privacy.hidden)+" Чей режим выберем на будущее?")
            for(mode in SpendingMode.entries) {
                val pitch=when(mode) {
                    SpendingMode.SAVE -> Chat.saveEmpty()
                    SpendingMode.BALANCED -> Chat.balanceEmpty()
                    SpendingMode.FREE -> Chat.freeEmpty()
                }
                bubbles(mode,pitch,"На будущее",if(winner==null) ({ choose(data,mode) }) else null)
            }
            return
        }
        val common = data.commonAdvice()
        if (common != null && !expanded) {
            val mode = winner ?: currentMode()
            val reason = when {
                data.days < 3 -> "До конца периода осталось совсем немного времени."
                !data.enough -> "Пока мало дней с расходами."
                else -> "С учётом ограничений расчёты совпали."
            }
            person("summary", SpendingMode.SAVE, data.reserveSummary(privacy.hidden, includeGuide=false))
            val caption = if (privacy.hidden) HIDDEN_AMOUNT else Chat.daily(money(common),data.end.paymentDate())
            bubbles(mode, "$reason Все трое советуют одну сумму.", caption,
                if (winner == null) ({ choose(data,mode) }) else null, "commonAdvice")
            return
        }
        if(data.planning && data.dailyGuide==data.baseRate && !privacy.hidden) {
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

    fun celebrate(winner:SpendingMode,hasCash:Boolean) {
        when(winner) {
            SpendingMode.SAVE -> {
                person("winSave",SpendingMode.SAVE,Chat.winSave())
                bubbles(SpendingMode.BALANCED,Chat.balanceToSave())
                bubbles(SpendingMode.FREE,Chat.freeToSave())
            }
            SpendingMode.BALANCED -> {
                person("winBalance",SpendingMode.BALANCED,if(hasCash) Chat.winBalance() else "Приятно, золотая середина победила. Начнём с проверки поступлений.")
                bubbles(SpendingMode.SAVE,Chat.saveToBalance())
                bubbles(SpendingMode.FREE,Chat.freeToBalance())
            }
            SpendingMode.FREE -> {
                person("winFree",SpendingMode.FREE,if(hasCash) Chat.winFree() else "Йес, мой вариант зашёл! 🙌\nПока берём только самое нужное.")
                bubbles(SpendingMode.SAVE,Chat.saveToFree())
                bubbles(SpendingMode.BALANCED,Chat.balanceToFree())
            }
        }
    }

    fun groupTip(winner:SpendingMode) {
        val intro=if(winner==SpendingMode.SAVE) Chat.bossSave() else Chat.boss()
        person("groupHint",SpendingMode.FREE,listOf(intro,Chat.groupHint()).joinToString("\n"))
    }

    fun render(animate:Boolean=true,afterReply:Boolean=false,draft:BudgetDialogue=active,archiveIndex:Int=-1):Unit {
        val archived=archiveIndex>=0
        if(!archived) {
            insightRequest++
            if (privacy.hidden || draft.welcome || (!manageLimit && !draft.applied)) discussion=emptyList()
            motion.reset()
            selection.clear()
            delivery.reset()
            timeline.reset()
            rows.begin(afterReply && animate)
            firstOption=true
            lastWasSent=false
            if(!afterReply || sheet.leading.childCount==0) {
                sheet.leading.removeAllViews()
                sheet.leading.addView(privacy.eye(ChatStyle.control).apply { background=ChatStyle.lens() },40.dp,40.dp)
            }
            draft.previous.forEachIndexed { index,record ->
                render(false,false,draft.replay(this,record),index)
            }
        }
        opening.row { timeline.section(if(archived) archiveIndex else draft.previous.size) }
        fun finish() {
            if(archived) return
            opening.onOpen {
                rows.trim()
                if(animate) delivery.deliver(afterReply) else timeline.finish()
                sheet.scrollToLatest()
            }
        }
        val removed=if(archived) draft.removal else null
        if(!archived && (draft.needsAcknowledgement || closingAfterReply)) {
            if(!closingAfterReply) {
                fun acknowledge(text:String,discuss:Boolean=false)=reply(text,false,null,0) {
                    draft.acknowledge(this,text,discuss)
                    if(discuss) {
                        manageLimit=false
                        render(afterReply=true)
                    } else {
                        closingAfterReply=true
                        render(animate=false)
                        // Let the outgoing bubble land before sliding the sheet away.
                        val delay=if(ValueAnimator.areAnimatorsEnabled()) Chat.replyMs else 0L
                        body.postDelayed({ if(sheet.showing && closingAfterReply) sheet.close() },delay)
                    }
                }
                acknowledge("Спасибо")
                acknowledge("Хорошо")
                acknowledge("Обсудим новый лимит",discuss=true)
            }
            finish()
            return
        }
        fun outgoing(text:String,sent:Boolean,note:String?=null,sentAt:Long=0,act:(()->Unit)?=null) {
            // Editing a past answer discards only the branch following it.
            if(archived && act!=null) reply(text,sent,note,sentAt) {
                flushInput()
                draft.previous.addAll(active.previous.take(archiveIndex))
                active=draft
                manageLimit=false
                draft.editingLimit=true
                act()
            } else reply(text,sent,note,sentAt,act=act)
        }
        val source=if(archived) draft.source else draft.live
        val greeter=draft.greeter
        val step=draft.step
        if (!archived && step != BudgetStep.OFFERS) comparing = false
        val detail=draft.detailed
        val data=draft.forecast()
        val left=data.reserveRoom
        val large=left.portion(20)
        val small=left.portion(10)
        val asking=draft.prompt!=AmountPrompt.NONE

        fun respond(animate:Boolean=true) {
            if(!draft.applied && draft.editingLimit) manageLimit=false
            if(!preview) pages=1
            draft.planPages=pages
            draft.previewPlan=preview
            draft.nextAmount=customNext
            inputHandler.removeCallbacks(persistInput)
            pending=null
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
            person(main,at.speaker,draft.question(at,false,privacy.hidden,data))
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
                person(more,at.speaker,draft.question(at,true,privacy.hidden,data))
                returned(true)
            }
        }
        fun saveLow(value:BigDecimal) {
            draft.review=null
            if(draft.quick && draft.loans.isNotEmpty()) {
                draft.answer(value,choice="low")
                respond()
                return
            }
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
        val nextPlan="План на следующий ${draft.periodName}"
        fun options() {
            when(step) {
                BudgetStep.LIMIT -> {
                    if(source.limit!=null && source.limit.compareTo(draft.proposedLimit)!=0)
                        amountOption(Chat.keep(money(source.limit)),source.limit,"keep",hidden=Chat.keepHidden())
                    amountOption(if(detail) Chat.acceptLimit(money(draft.proposedLimit)) else Chat.limit(money(draft.proposedLimit)),draft.proposedLimit)
                    custom()
                    if(!detail && !draft.quick) details()
                    if(draft.changingCurrent && source.limit!=null && source.steps.isNotEmpty()) outgoing(nextPlan,false) {
                        draft.answer(source.limit,choice="nextPlan")
                        respond()
                    }
                }
                BudgetStep.SAVINGS -> {
                    if(data.paymentWarning!=null || (data.limit!=null && data.committed>=data.limit)) {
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

        fun previewDecision(values:List<BigDecimal>,decline:Boolean=false,low:Boolean=false) {
            decision=CorrectionDraft(values,decline,low)
            customNext=false
            draft.input=""
            respond()
        }

        fun finishDecision(result:CorrectionDraft) {
            if(!sheet.showing) return
            if(source.today!=java.time.LocalDate.now()) {
                sheet.close()
                refresh(true)
                message("Начался новый день. Откройте прогноз ещё раз.")
                return
            }
            if(source.limit==null || (!result.decline && !draft.planningNext)) {
                val current=data.copy(savings=source.savings,upcoming=source.upcoming,cushion=source.cushion)
                saveForecast(current,currentMode())
            }
            if(!result.decline) forecastPrefs.edit().apply {
                result.values.forEachIndexed { index,value ->
                    val key=source.period.after(index+1).budgetKey
                    putString(key,value.exact())
                    if(result.low) putString(key+".low",value.exact()) else remove(key+".low")
                }
            }.apply()
            draft.applied=true
            draft.save(this)
            sheet.close()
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
                data.planOnly -> "Какую сумму запланируем в пределах ${money(available)}?"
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
        fun inputField() {
            rows.trim()
            val line=body.put(row(),top=20)
            motion.register(line,false)
            val box=line.put(column(),0,wrap,1f)
            val field=moneyInput(box,"Сумма, ₽",draft.input,top=0,size=18)
            val edit=field.amount.financeFont(670)
            val bar=edit.parent as android.widget.LinearLayout
            bar.background=shape(0xff212635.toInt(),17,0x8891aff4.toInt())
            (field.calculator as android.widget.ImageView).setColorFilter(0xffa7beff.toInt())
            val currency=label("₽",18,ChatStyle.secondary).financeFont(560)
            bar.addView(currency,1,android.widget.LinearLayout.LayoutParams(wrap,wrap))
            // The suffix follows the text without entering the editable value or moving its caret.
            fun placeCurrency() {
                currency.visibility=if(privacy.hidden || edit.text.isEmpty()) View.GONE else View.VISIBLE
                if(currency.visibility==View.VISIBLE) {
                    val end=edit.paddingLeft+edit.paint.measureText(edit.text,0,edit.length())+6.dp
                    currency.translationX=(end-edit.width).coerceAtMost(0f)
                }
            }
            edit.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> placeCurrency() }
            placeCurrency()
            // Grouping spaces are inserted by AmountWatcher. Validate the whole value on
            // submit, including calculator results, instead of truncating money on paste.
            if(privacy.hidden) {
                edit.transformationMethod=PasswordTransformationMethod.getInstance()
                field.calculator.visibility=View.GONE
            }
            edit.addTextChangedListener(object:TextWatcher {
                override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
                override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) {}
                override fun afterTextChanged(s:Editable?) {
                    placeCurrency()
                    if(draft.input==edit.value || line.parent!==body) return
                    draft.input=edit.value
                    pending=draft
                    inputHandler.removeCallbacks(persistInput)
                    inputHandler.postDelayed(persistInput,250L)
                }
            })
            fun submit() {
                val raw=edit.value.replace(" ","")
                if(raw.length>24) {
                    edit.invalid("Слишком длинная сумма. Максимум 24 знака без пробелов.")
                    return
                }
                val value=parseAmount(raw)
                when {
                    value==null || value.stripTrailingZeros().scale()>2 -> edit.invalid("Введите сумму в рублях и копейках")
                    customNext -> motion.select(line,typed=true) {
                        if(!reviewLow(value,true)) previewDecision(listOf(value),low=source.needsWarning(value))
                    }
                    step!=BudgetStep.LIMIT && value>left -> edit.invalid("Сумма больше доступного остатка")
                    else -> motion.select(line,typed=true) { accept(value) }
                }
            }
            line.put(roundButton(R.drawable.ic_chat_send,"Ответить",::submit,Color.WHITE).apply {
                background=ChatStyle.submit()
            },44.dp,44.dp,left=10)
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

        fun inputRow() {
            customPrompt(step,draft.answers.size,left)
            opening.row { inputField() }
        }
        fun removal(mode:SpendingMode,next:Boolean=false) {
            val label=if(next) Chat.lowRemove() else Chat.remove()
            if(removed!=null) {
                outgoing(label,true)
                val period=if(next) "следующий ${draft.periodName}" else draft.periodName
                bubbles(removed.speaker,removed.speaker.limitRemoved(period,removed.balance.signum()>0))
                removed.acknowledgement?.let { outgoing(it,true) }
                return
            }
            if(archived) return
            outgoing(label,false) {
                if(!sheet.showing) return@outgoing
                draft.removeLimit(this,mode,next)
                preview=false
                customNext=false
                decision=null
                pages=1
                manageLimit=false
                render(afterReply=true)
                refresh(true)
            }
        }

        val existing=source.limit
        fun management(existing:BigDecimal,showStatus:Boolean) {
            val balance=removed?.balance
            val funds=if(balance==null) source else source.copy(balance=balance)
            if(!funds.canShowGuide) {
                val speaker=removed?.speaker ?: draft.winner ?: currentMode()
                bubbles(speaker,funds.cashMessage(speaker,privacy.hidden),anchor="cash")
            } else if(funds.reserveGap.signum()>0 && !privacy.hidden) {
                bubbles(SpendingMode.BALANCED,funds.reserveGapText())
            } else if(showStatus && source.veryLow) {
                person("manageBalance",SpendingMode.BALANCED,Chat.lowSaved(draft.periodName,money(existing)))
            } else if(showStatus) {
                val current=money(existing)
                if(!privacy.hidden && source.committed<existing)
                    person("within",SpendingMode.BALANCED,source.limitFeedback(false))
                if(source.exhausted && !privacy.hidden) {
                    val status=if(source.actual>existing) Chat.exceeded(current,money(source.actual-existing)) else Chat.spent(current)
                    val action=Chat.reviewNow()
                    person("exceeded",SpendingMode.BALANCED,"$status\n${source.exhaustedAdvice()}\n$action")
                } else person("manageBalance",greeter,when(greeter) {
                    SpendingMode.SAVE -> Chat.manageSave(draft.periodName,current)
                    SpendingMode.BALANCED -> Chat.manageBalance(draft.periodName,current)
                    SpendingMode.FREE -> Chat.manageFree(current)
                })
            }
            if(!archived && !privacy.hidden && removed==null && draft.live.reserveGap.signum()==0) {
                draft.live.carryExplanation(currentMode())?.let { bubbles(SpendingMode.BALANCED,it) }
            }
            val change=Chat.change()
            if(archived && removed==null) {
                outgoing(if(draft.extendedReply) Chat.again() else change,true)
                return
            }
            if (!archived && !privacy.hidden && source.balanceKnown) {
                val path=discussion
                if (path.isNotEmpty()) {
                    path.forEachIndexed { index,item ->
                        outgoing(item.question,true)
                        bubbles(item.speaker,item.answer,anchor="insight$index")
                    }
                    for (item in path.last().followUps) {
                        outgoing(item.question,false) {
                            discussion=path+item
                            render(afterReply=true)
                        }
                    }
                    if (path.size>1) outgoing("Назад",false) {
                        discussion=path.dropLast(1)
                        render(animate=false)
                    }
                    outgoing("Вернуться к бюджету",false) {
                        discussion=emptyList()
                        render(animate=false)
                    }
                    return
                }
                fun explore(title:String, read:Ledger.()->Insight) {
                    reply(title,false,null,0,opensForm=true) {
                        val request=++insightRequest
                        query(read) { result ->
                            if (request==insightRequest && sheet.showing && !privacy.hidden && draft===active) {
                                discussion=listOf(result)
                                render(afterReply=true)
                            }
                        }
                    }
                }
                explore("Зарплата и цели") { salaryInsight(source) }
                explore("Разобрать покупки") { shoppingInsight(source.today) }
            }
            removal(draft.winner ?: currentMode())
            if(archived) return
            fun revise(extended:Boolean) {
                manageLimit=false
                draft.changeLimit(extended)
                preview=false
                pages=1
                customNext=false
                decision=null
                respond()
            }
            outgoing(change,false) { revise(false) }
            if(source.simpleBudget || (draft.quick && draft.applied)) outgoing(Chat.again(),false) { revise(true) }
        }
        fun askBalance() {
            val openingBalance=source.needsOpeningBalance || source.balance.signum()==0
            val action=if(openingBalance) "Указать остаток" else "Добавить доход"
            val message=if(source.balanceKnown && source.balance.signum()==0 && !source.needsOpeningBalance)
                "Сейчас на балансе ноль. Если у вас есть деньги, укажите текущий остаток."
                else if(openingBalance && !source.needsOpeningBalance)
                "Пока не знаю, сколько у вас денег. Укажите остаток, и я посчитаю, сколько можно тратить в день."
                else source.cashMessage(SpendingMode.BALANCED,privacy.hidden)
            bubbles(SpendingMode.BALANCED,message)
            // Opening a form is not a sent reply. Keep the action on screen if cancelled.
            reply(action,false,null,0,opensForm=true) {
                recordStartingFunds(source,openingBalance) { updated ->
                    if(sheet.showing) {
                        draft.updateBalance(updated)
                        respond()
                    }
                    refresh(true)
                }
            }
            reply("Позже",false,null,0,opensForm=true) { sheet.close() }
            finish()
        }
        if(!archived && source.needsOpeningBalance) return askBalance()
        val winner=draft.winner
        val quickHistory=draft.quick && draft.applied && draft.answers.isNotEmpty() && !draft.planningNext
        if((archived || manageLimit) && existing!=null && winner==null && draft.review==null && !quickHistory) {
            management(existing,true)
            finish()
            return
        }
        if(draft.welcome) {
            fun system(text:String)=rows.system(text) {
                body.put(label(text,13,ChatStyle.secondary,false,Gravity.CENTER).financeFont(550).also { it.chatSymbols(text) },top=6)
            }
            lateinit var counter:android.widget.TextView
            lateinit var joins:List<View>
            opening.row {
                system("Чат «$DEFAULT_GROUP» создан")
                counter=system("Участников: 4")
                joins=SpendingMode.entries.map { system("${it.chatName} вступил в чат") }
            }
            person("helloSave",SpendingMode.SAVE,Chat.helloSave())
            person("helloBalance",SpendingMode.BALANCED,Chat.helloBalance())
            person("helloFree",SpendingMode.FREE,Chat.helloFree())
            if(draft.quick) bubbles(SpendingMode.BALANCED,"Начнём с расчёта на день.")
            else person("intro",SpendingMode.BALANCED,Chat.intro(draft.periodName))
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
                if(!draft.opened) opening.onOpen {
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
        if(!archived && draft.needsBalance) return askBalance()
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
            if(answer.choice=="nextPlan") {
                question(answer.step,answer.detailed,index)
                outgoing(nextPlan,true) { rewind { draft.edit(index) } }
            } else if(answer.choice!="existing") {
                question(answer.step,answer.detailed,index)
                if(answer.prompt==AmountPrompt.CUSTOM) {
                    val available=when(answer.step) {
                        BudgetStep.SAVINGS -> data.reserveBudget
                        BudgetStep.PURCHASE_AMOUNT -> data.reserveBudget-data.savings
                        else -> data.reserveRoom+data.cushion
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
            var first=0
            opening.row { first=timeline.size }
            celebrate(winner,data.hasCash && data.paymentWarning==null)
            var tip=0
            opening.row { tip=timeline.size }
            groupTip(winner)
            management(existing,false)
            if(!archived && !draft.reacted) opening.onOpen {
                delivery.deliver(true,timeline.reactionTimes(first,tip,draft.pickedAt)) {
                    draft.reacted=true
                    draft.save(this)
                }
                sheet.scrollToLatest()
            } else finish()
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
            if(archived) {
                removal(review.mode,review.next)
                return
            }
            outgoing(Chat.lowAccept(money(review.amount)),false) {
                draft.review=null
                if(review.next) previewDecision(listOf(review.amount),low=true) else saveLow(review.amount)
            }
            fun replace(custom:Boolean) {
                draft.review=null
                draft.input=""
                if(review.next) customNext=custom
                else draft.prompt=if(custom) AmountPrompt.CUSTOM else AmountPrompt.NONE
                respond()
            }
            outgoing(Chat.lowChange(),false) { replace(false) }
            removal(review.mode,review.next)
            outgoing(Chat.custom(),false) { replace(true) }
        }
        val review=draft.review
        if(review!=null && !review.next) {
            lowPrompt(review)
            finish()
            return
        }
        val loan=draft.pendingLoan
        val correction=step==BudgetStep.SAVINGS && data.steps.isNotEmpty() &&
            (!draft.changingCurrent || draft.planningNext)
        if(quickHistory && existing!=null) {
            bubbles(SpendingMode.SAVE,data.quickResult(privacy.hidden))
            outgoing("Оставить ${money(existing)}",true)
            if(!archived && source.historyReady)
                bubbles(SpendingMode.BALANCED,"Теперь есть история трат. Можем обсудить накопления, крупные покупки и режим расходов.")
            management(existing,false)
        } else if(loan!=null) {
            person(draft.loanAnchor(loan),draft.loanSpeaker(loan),draft.loanQuestion(loan,privacy.hidden))
            loanReply(loan,true,false)
            loanReply(loan,false,false)
        } else if(draft.quick && !draft.planningNext && step==BudgetStep.SAVINGS) {
            val value=requireNotNull(data.limit)
            bubbles(SpendingMode.SAVE,data.quickResult(privacy.hidden))
            if(!archived) {
                outgoing("Оставить ${money(value)}",false) { choose(data,currentMode()) }
                fun replaceLimit(custom:Boolean) {
                    draft.restart()
                    if(custom) draft.prompt=AmountPrompt.CUSTOM
                    respond()
                }
                outgoing(Chat.lowChange(),false) { replaceLimit(false) }
                removal(SpendingMode.SAVE)
                outgoing(Chat.custom(),false) { replaceLimit(true) }
            } else removal(SpendingMode.SAVE)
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
            if(if(archived) draft.previewPlan else preview) {
                repeat((if(archived) draft.planPages else pages).coerceIn(1,pageCount)) { index ->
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
            val result=if(archived) null else decision
            when {
                result!=null -> {
                    val reply=when {
                        result.decline -> Chat.decline()
                        result.values.size==1 -> Chat.take(money(result.values.first()))
                        else -> Chat.acceptPlan()
                    }
                    outgoing(reply,true) {
                        decision=null
                        respond()
                    }
                    val confirmation=when {
                        result.decline -> Chat.declined(money(source.limit ?: requireNotNull(data.limit)))
                        else -> {
                            val end=if(result.values.size>1) " Последний период — ${source.period.after(result.values.size).title}." else ""
                            "На $next — ${money(result.values.first())}.$end Нажмите «Готово», чтобы сохранить."
                        }
                    }
                    person("confirmed",balanced,confirmation)
                    outgoing(Chat.again(),false) {
                        preview=false
                        decision=null
                        respond()
                    }
                    outgoing(Chat.done(),false) { finishDecision(result) }
                }
                review!=null -> lowPrompt(review)
                customNext -> inputRow()
                else -> {
                    if(preview) {
                        outgoing(Chat.acceptPlan(),false) {
                            previewDecision(if(pages==1) data.firstThree() else plan.take(pages*3))
                        }
                        if(pages<pageCount) outgoing(nextPage,false) { pages++; respond() }
                    } else {
                        outgoing(Chat.take(money(plan.first())),false) {
                            previewDecision(listOf(plan.first()))
                        }
                        outgoing(more,false) { pages=1; preview=true; respond() }
                    }
                    if(draft.planningNext) outgoing(Chat.change(),false) { rewind { draft.restart() } }
                    outgoing(Chat.decline(),false) { previewDecision(emptyList(),true) }
                    outgoing(Chat.custom(),false) { draft.returned.remove(planMark()); draft.input=""; customNext=true; respond() }
                }
            }
        } else if(step==BudgetStep.OFFERS) {
            offers(data,expanded=comparing)
            if (data.commonAdvice()!=null) {
                outgoing(if (comparing) "Свернуть сравнение" else "Сравнить режимы",false) {
                    comparing = !comparing
                    render(animate=false)
                }
            }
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
            // Keep the transcript, active delivery and reading position intact.
            sheet.heading.text=name
            sheet.heading.chatSymbols(name)
        },restart={
            closingAfterReply=false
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
    opening.onOpenSheet { sheet.show() }
    return opening
}

// Record real funds exactly once, in the same ledger as ordinary income. The
// preview and the dashboard both reload the balance after the transaction.
internal fun MainActivity.recordStartingFunds(source:Forecast,opening:Boolean,done:(Forecast)->Unit) {
    val name=if(opening) "Начальный остаток" else "Поступление"
    val form=Sheet(this,if(opening) "Указать остаток" else "Добавить доход")
    val reconcile=source.needsOpeningBalance
    if(reconcile) form.text("Введите остаток сейчас. Чтобы не вычесть расходы повторно, добавим их к сумме дохода «$name».")
    else form.text("Сумма появится в истории как доход «$name».")
    val field=moneyInput(form.body,if(reconcile) "Остаток сейчас, ₽" else "Сумма, ₽","").amount
    val offset=if(reconcile) (-source.postedBalance).max(zero) else zero
    if(reconcile && !privacy.hidden) {
        val preview=form.text("")
        field.watch {
            preview.text=parseAmount(field.value)?.let { "В историю запишем доход "+(it+offset).limitText() }.orEmpty()
        }
    }
    form.action("Записать доход") {
        val raw=field.value.replace(" ","")
        val value=if(raw.length<=24) parseAmount(raw) else null
        if(value==null || value.stripTrailingZeros().scale()>2) {
            field.invalid("Введите положительную сумму в рублях и копейках")
            return@action
        }
        val time=java.time.LocalDateTime.now().withNano(0)
        if(time.toLocalDate()!=source.today) {
            message("Начался новый день. Откройте прогноз ещё раз.")
            return@action
        }
        form.commit({
            fun current()=requireNotNull(forecast(source.period,report(source.period),source.limit,source.today))
            val updated=writableDatabase.atomic {
                if(reconcile) {
                    val latest=current()
                    if(latest.balanceKnown || latest.postedBalance.compareTo(source.postedBalance)!=0)
                        throw UserError("Баланс изменился. Откройте прогноз ещё раз.")
                }
                val category=categories().firstOrNull {
                    it.kind==Kind.INCOME && !it.archived && !it.debt && it.name.equals(name,true)
                } ?: Category(0,Kind.INCOME,name,"fin:wallet").let { it.copy(id=saveCategory(it)) }
                saveEntry(Entry(0,category,value+offset,time))
                current()
            }
            forecastSettings(updated)
        },done)
    }
    form.show()
}
