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

private val zero=BigDecimal.ZERO
private val SpendingMode.symbol get()=when(this) {
    SpendingMode.SAVE -> R.drawable.ic_shield
    SpendingMode.BALANCED -> R.drawable.ic_scales
    SpendingMode.FREE -> R.drawable.ic_sun
}
private val SpendingMode.color get()=when(this) {
    SpendingMode.SAVE -> green
    SpendingMode.BALANCED -> blue
    SpendingMode.FREE -> 0xffffc170.toInt()
}
internal const val REPLY_MS=760L
private const val TURN_GAP=10
private const val DETAILS="Давай поподробнее"
private const val CUSTOM="Своя сумма"
internal const val PLAN_PURCHASE="Да, планирую"

private fun MainActivity.typingLine(mode:SpendingMode)=row().apply {
    val name=mode.title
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
            duration=REPLY_MS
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
    val sheet=Sheet(this,"Строим бюджет 🧱","4 участника",fullPage=true)
    if(resources.configuration.screenWidthDp<360) sheet.heading.textSize=17f
    val draft=BudgetDialogue(source).apply { restore(this@forecastChat) }
    val body=sheet.body
    val greeter=SpendingMode.entries.random()
    var manageLimit=source.limit!=null
    fun money(value:BigDecimal)=if(privacy.hidden) HIDDEN_AMOUNT else value.chatRubles()
    val delivery=ChatDelivery(sheet) { typingLine(it) }
    sheet.onClosing={ delivery.reset() }
    sheet.onDismiss { delivery.reset() }
    var preview=draft.previewPlan
    var pages=draft.planPages
    var customNext=draft.nextAmount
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
        if(data.limit==null) draft.restart() else draft.applied=true
        draft.save(this)
        saveForecast(data,mode)
        delivery.reset()
        sheet.close()
        refresh(true)
    }
    fun sentText(a:BudgetAnswer):String {
        val amount=money(a.amount)
        return when(a.step) {
            BudgetStep.LIMIT -> if(a.detailed && a.prompt==AmountPrompt.NONE) "Понятно, берём $amount" else "Лимит — $amount"
            BudgetStep.SAVINGS -> if(a.amount.signum()==0) {
                if(a.detailed) "Не откладывать" else "Не откладывать — $amount"
            } else "Отложу $amount"
            BudgetStep.PURCHASE -> if(a.next==BudgetStep.PURCHASE_AMOUNT) PLAN_PURCHASE else "Не планирую"
            BudgetStep.PURCHASE_AMOUNT -> "Оставлю $amount"
            BudgetStep.CUSHION -> if(a.amount.signum()==0) "Без запаса" else "В запас — $amount"
            BudgetStep.OFFERS -> error("Not an answer")
        }
    }
    var lastWasSent=false
    fun outgoing(text:String,sent:Boolean,note:String?=null,act:(()->Unit)?=null) {
        if(sent) delivery.sent()
        val gap=if(sent) TURN_GAP else if(firstOption) 16 else 2
        if(!sent) firstOption=false
        lastWasSent=sent
        val message=body.put(row().apply {
            gravity=Gravity.CENTER_VERTICAL
            if(!sent) minimumHeight=48.dp
            if(!sent) contentDescription="Отправить · "+text.replace('\u00a0',' ')+(note?.let { " · $it" } ?: "")
            if(act!=null) tap(act)
        },wrap,top=gap,align=Gravity.END)
        val bubble=message.put(column().apply {
            gravity=Gravity.END
            background=GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xff475ACE.toInt(),0xff2671C1.toInt())).apply {
                val r=18.dp.toFloat()
                cornerRadii=floatArrayOf(r,r,r,r,5.dp.toFloat(),5.dp.toFloat(),r,r)
            }
            pad(15,10)
        },wrap)
        bubble.put(label(text,15,Color.WHITE).apply {
            maxWidth=(resources.configuration.screenWidthDp-108).coerceAtLeast(150).dp
        },wrap)
        if(note!=null) bubble.put(label(note,13,0xffe2efff.toInt(),true),wrap,top=2)
        if(!sent) message.put(icon(R.drawable.ic_chat_send,0xff71c6ff.toInt(),17,27,tint(blue,34)),
            27.dp,27.dp,left=7)
    }
    fun person(mode:SpendingMode,text:String,offer:String?=null,accept:(()->Unit)?=null) {
        val group=body.put(row().apply { gravity=Gravity.TOP },top=if(lastWasSent) TURN_GAP else 6)
        lastWasSent=false
        group.put(icon(mode.symbol,mode.color,20,34,tint(mode.color,30)),34.dp,34.dp)
        val messages=group.put(column(),0,wrap,1f,left=8)
        delivery.register(mode,group,messages)
        // Explicit breaks keep decimal amounts intact and group adjacent bubbles under one name.
        val parts=if(mode==SpendingMode.SAVE) listOf(text) else text.lines()
        parts.forEachIndexed { index,part ->
            val actionHere=index==parts.lastIndex && offer!=null && accept!=null
            val bubble=messages.put(column().apply {
                background=shape(field,16).apply {
                    val radius=16.dp.toFloat()
                    cornerRadii=floatArrayOf(4.dp.toFloat(),4.dp.toFloat(),radius,radius,radius,radius,radius,radius)
                }
                pad(13,9)
            },if(actionHere) fill else wrap,top=if(index==0) 0 else 3)
            if(index==0) bubble.put(label(mode.title,14,mode.color,true),wrap)
            bubble.put(label(part,15).apply { setLineSpacing(1.dp.toFloat(),1f) },wrap,top=if(index==0) 4 else 0)
            if(actionHere) {
                val action=bubble.put(row(),top=8)
                action.put(figure(offer,18,mode.color).single(),0,wrap,1f)
                action.put(icon(R.drawable.ic_next,mode.color,18),18.dp,18.dp,left=5)
                bubble.contentDescription="Выбрать · "+mode.title+" · "+offer
                bubble.tap(accept)
            }
        }
    }
    fun question(step:BudgetStep,detail:Boolean) {
        person(step.speaker,draft.question(step,false,privacy.hidden))
        if(detail) {
            outgoing(DETAILS,true)
            person(step.speaker,draft.question(step,true,privacy.hidden))
        }
    }

    fun offers(data:Forecast) {
        val reserved=data.savings+data.upcoming+data.cushion+data.debtReserve+data.scheduled
        val summary=when {
            privacy.hidden -> "Суммы скрыты. Выберите подходящий режим."
            data.left.signum()<=0 -> "Свободного остатка нет. Можно изменить ответы или выбрать режим на будущее."
            else -> "Из лимита ${money(data.limit!!)} отложено ${money(reserved)}. До ${source.end.paymentDate()} доступно ${money(data.left)}."
        }
        for(mode in SpendingMode.entries) {
            val amount=data.allowance(mode)
            val caption=when {
                privacy.hidden -> HIDDEN_AMOUNT
                amount==null -> "Выбрать режим"
                else -> money(amount)+" на сегодня"
            }
            val pitch=when(mode) {
                SpendingMode.SAVE -> if(data.days<3) "До окончания периода осталось меньше трёх дней. Дополнительный резерв не применяется."
                    else "Предлагаю сохранить не менее 20% свободного остатка. Дневную норму рассчитаю с запасом."
                SpendingMode.BALANCED -> if(data.days<3) "Распределим остаток поровну, включая сегодняшний день."
                    else "Оставим в запасе от 5% и учтём обычные траты."
                SpendingMode.FREE -> "Давайте без дополнительного запаса 🙂"
            }
            person(mode,if(mode==SpendingMode.SAVE) "$summary $pitch" else pitch,caption) { choose(data,mode) }
        }
        person(SpendingMode.BALANCED,
            "В «Финансах» столбики покажут траты за семь дней. Пунктир — дневная норма. Режим можно сменить свайпом.")
    }

    fun render(animate:Boolean=true,afterReply:Boolean=false) {
        delivery.reset()
        firstOption=true
        fun finish() {
            if(animate) delivery.deliver(afterReply)
            sheet.scrollToLatest()
        }
        val step=draft.step
        val detail=draft.detailed
        val data=draft.forecast()
        val left=data.left.max(zero)
        val large=left.portion(20)
        val small=left.portion(10)
        val asking=draft.prompt!=AmountPrompt.NONE

        fun respond() {
            if(!preview) pages=1
            draft.planPages=pages
            draft.previewPlan=preview
            draft.nextAmount=customNext
            draft.save(this)
            render(afterReply=true)
        }
        fun accept(value:BigDecimal,plan:Boolean=false) {
            draft.answer(value,plan)
            respond()
        }
        fun openAmount() {
            draft.prompt=AmountPrompt.CUSTOM
            respond()
        }
        fun custom()=outgoing(CUSTOM,false) { openAmount() }
        fun details()=outgoing(DETAILS,false) {
            draft.detailed=true
            respond()
        }
        fun amountOption(prefix:String,value:BigDecimal,hidden:String) {
            if(value.signum()<=0) return
            outgoing(if(privacy.hidden) hidden else prefix+money(value),false) { accept(value) }
        }
        fun options() {
            when(step) {
                BudgetStep.LIMIT -> {
                    if(source.limit!=null && source.limit.compareTo(draft.proposedLimit)!=0)
                        amountOption("Сохранить лимит ",source.limit,"Сохранить текущий лимит")
                    amountOption(if(detail) "Понятно, берём " else "Лимит — ",draft.proposedLimit,"Лимит по балансу")
                    custom()
                    if(!detail) details()
                }
                BudgetStep.SAVINGS -> {
                    if(data.limit!=null && data.committed>=data.limit) {
                        outgoing("Оставить лимит",false) { choose(data,currentMode()) }
                        outgoing("Изменить сумму",false) {
                            draft.restart()
                            openAmount()
                        }
                        return
                    }
                    fun skip()=outgoing(if(detail || privacy.hidden || left.signum()==0) "Не откладывать" else "Не откладывать — 0\u00a0₽",false) { accept(zero) }
                    if(!detail) skip()
                    amountOption("Отложу ",large,"Отложить 20%")
                    if(left.signum()>0) custom()
                    if(detail) skip()
                    if(!detail && large.signum()>0) details()
                }
                BudgetStep.PURCHASE -> {
                    outgoing("Не планирую",false) { accept(zero) }
                    if(left.signum()>0) outgoing(PLAN_PURCHASE,false) { accept(zero,plan=true) }
                    if(!detail) details()
                }
                BudgetStep.PURCHASE_AMOUNT -> if(left.signum()<=0) {
                    outgoing("Продолжить без резерва",false) { accept(zero) }
                } else {
                    amountOption("Оставлю ",large,"Оставить 20%")
                    if(small<large) amountOption("Оставлю ",small,"Оставить 10%")
                    custom()
                    if(!detail && small.signum()>0) details()
                }
                BudgetStep.CUSHION -> {
                    outgoing("Без запаса",false) { accept(zero) }
                    amountOption("В запас — ",left.portion(5),"Оставить 5%")
                    amountOption("В запас — ",small,"Оставить 10%")
                    if(left.signum()>0) custom()
                }
                BudgetStep.OFFERS -> Unit
            }
        }

        fun saveDecision(values:List<BigDecimal>,decline:Boolean=false) {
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
                    putString(source.period.after(index+1).budgetKey,value.exact())
                }
            }.apply()
            savedPlan=values
            rejected=decline
            decision=when {
                decline -> "Оставить прежний лимит"
                values.size>1 -> "Принять план"
                else -> "Беру"
            }
            draft.applied=true
            customNext=false
            draft.input=""
            respond()
            refresh(true)
        }

        fun inputRow() {
            outgoing(CUSTOM,true)
            val hint=when {
                customNext -> "Какой лимит установим на следующий ${draft.periodName}?"
                step==BudgetStep.LIMIT -> "Введите лимит на весь ${draft.periodName}, включая уже потраченное."
                else -> "Укажите сумму в пределах остатка ${money(left)}."
            }
            person(if(customNext) SpendingMode.BALANCED else step.speaker,hint)
            val line=body.put(row(),top=6)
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
                    customNext -> saveDecision(listOf(value))
                    step!=BudgetStep.LIMIT && value>left -> edit.invalid("Сумма больше доступного остатка")
                    else -> accept(value)
                }
            }
            line.put(roundButton(R.drawable.ic_chat_send,"Ответить",::submit),40.dp,40.dp,left=8)
            edit.imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            edit.setOnEditorActionListener { _,_,_ -> submit(); true }
            outgoing("Выбрать готовый ответ",false) {
                customNext=false
                draft.prompt=AmountPrompt.NONE
                draft.input=""
                respond()
            }
        }

        body.removeAllViews()
        lastWasSent=false
        sheet.leading.removeAllViews()
        sheet.leading.addView(privacy.eye(),40.dp,40.dp)
        val existing=source.limit
        if(manageLimit && existing!=null) {
            val current=money(existing)
            person(greeter,when(greeter) {
                SpendingMode.SAVE -> "На текущий ${draft.periodName} установлен лимит $current. Вы хотите изменить лимит или убрать его?"
                SpendingMode.BALANCED -> "Сейчас лимит на ${draft.periodName} — $current. Хотите изменить лимит или убрать его?"
                SpendingMode.FREE -> "У нас лимит $current 🙂\nПоменяем его или уберём?"
            })
            outgoing("Убрать",false) {
                choose(source.copy(limit=null,savings=zero,upcoming=zero,cushion=zero),currentMode())
            }
            outgoing("Изменить",false) {
                manageLimit=false
                if(draft.applied) {
                    draft.restart()
                    preview=false
                    customNext=false
                }
                if(draft.step==BudgetStep.LIMIT && source.steps.isNotEmpty() &&
                    !draft.detailed && draft.prompt==AmountPrompt.NONE) {
                    draft.answer(existing)
                }
                respond()
            }
            finish()
            return
        }
        fun loanReply(loan:Debt,yes:Boolean,sent:Boolean) {
            outgoing(if(yes) "Да, отложим" else "Пока нет",sent) {
                if(sent) {
                    preview=false
                    customNext=false
                    decision=null
                    draft.reconsiderLoan(loan)
                } else draft.loanAnswers[loan.first.id]=yes
                respond()
            }
        }
        draft.answers.forEachIndexed { index,answer ->
            question(answer.step,answer.detailed)
            outgoing(sentText(answer),true) {
                delivery.reset()
                preview=false
                customNext=false
                decision=null
                draft.edit(index)
                draft.save(this)
                render()
            }
            if(answer.step==BudgetStep.LIMIT) {
                for(loan in draft.loans) {
                    val yes=draft.loanAnswers[loan.first.id] ?: continue
                    person(draft.loanSpeaker(loan),draft.loanQuestion(loan,privacy.hidden))
                    loanReply(loan,yes,true)
                }
            }
        }
        val loan=draft.pendingLoan
        val correction=step==BudgetStep.SAVINGS && data.steps.isNotEmpty()
        if(loan!=null) {
            person(draft.loanSpeaker(loan),draft.loanQuestion(loan,privacy.hidden))
            loanReply(loan,true,false)
            loanReply(loan,false,false)
        } else if(correction) {
            val balanced=SpendingMode.BALANCED
            val plan=data.steps
            val duration=if(source.period.yearMode) "3 года" else "3 месяца"
            val more="Давай план на $duration"
            val next="следующий ${draft.periodName}"
            person(balanced,data.limitFeedback(privacy.hidden))
            val nextPage="Показать следующие шаги"
            val pageCount=(plan.size+2)/3
            if(preview) {
                repeat(pages.coerceIn(1,pageCount)) { index ->
                    outgoing(if(index==0) more else nextPage,true) {
                        pages=maxOf(index,1)
                        preview=index>0
                        customNext=false
                        respond()
                    }
                    person(balanced,data.planPreview(privacy.hidden,index))
                }
            }
            val result=decision
            when {
                result!=null -> {
                    outgoing(if(savedPlan.size==1) "$result ${money(savedPlan.first())}" else result,true)
                    val confirmation=when {
                        rejected -> "Хорошо, оставляем лимит ${money(source.limit ?: requireNotNull(data.limit))}. Будущие лимиты не меняю."
                        savedPlan.size>1 -> "План сохранён. Лимит на $next — ${money(savedPlan.first())}. В начале каждого периода он сменится автоматически."
                        else -> "Готово. На $next установили ${money(savedPlan.first())}."
                    }
                    person(balanced,confirmation)
                    outgoing("Обсудить ещё раз",false) {
                        preview=false
                        decision=null
                        respond()
                    }
                    outgoing("Готово",false) { sheet.close() }
                }
                customNext -> inputRow()
                else -> {
                    if(preview) {
                        outgoing("Принять план",false) {
                            saveDecision(if(pages==1) data.firstThree() else plan.take(pages*3))
                        }
                        if(pages<pageCount) outgoing(nextPage,false) { pages++; respond() }
                    } else {
                        outgoing(if(privacy.hidden) "Беру предложенный лимит" else "Беру ${money(plan.first())}",false) {
                            saveDecision(listOf(plan.first()))
                        }
                        outgoing(more,false) { pages=1; preview=true; respond() }
                    }
                    outgoing("Оставить прежний лимит",false) { saveDecision(emptyList(),true) }
                    outgoing(CUSTOM,false) { draft.input=""; customNext=true; respond() }
                }
            }
        } else if(step==BudgetStep.OFFERS) {
            offers(data)
            outgoing("Начать заново",false) {
                draft.restart()
                respond()
            }
        } else {
            question(step,detail)
            if(asking) inputRow() else options()
        }
        finish()
    }
    sheet.privacyChanged={ render(animate=false) }
    val resumed=!manageLimit && (draft.answers.isNotEmpty() || draft.detailed || draft.prompt!=AmountPrompt.NONE)
    render(animate=!resumed)
    sheet.show()
}
