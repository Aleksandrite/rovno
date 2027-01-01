package ru.rovno.finance

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.InputFilter
import android.text.InputType
import android.text.method.DigitsKeyListener
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.*

class Sheet(private val host: MainActivity, title: String, subtitle:String?=null, private val fullPage:Boolean=false, private val slideMs:Long=310L,
            private val groupPanel:Boolean=false, private val finance:Boolean=host.sectionStyle && !fullPage && !groupPanel, overline:View?=null) {
    private var closing=false
    internal var onClosing:(()->Unit)?=null
    internal var dismissAction:(()->Unit)?=null
    internal var hasUnsavedChanges: (() -> Boolean)? = null
    internal val content:FrameLayout get()=requireNotNull(dialog.findViewById(android.R.id.content))
    private val dialog:Dialog = object:Dialog(host, when {
        fullPage && darkTheme -> android.R.style.Theme_Material_NoActionBar
        fullPage -> android.R.style.Theme_Material_Light_NoActionBar
        darkTheme -> android.R.style.Theme_Material_Dialog_NoActionBar
        else -> android.R.style.Theme_Material_Light_Dialog_NoActionBar
    }) {
        override fun cancel() {
            dismissAction?.let { it(); return }
            dismissDown()
        }

        override fun dispatchTouchEvent(event:MotionEvent):Boolean {
            if(closing) return true
            if(busy || dismissAction!=null) return super.dispatchTouchEvent(event)
            return pull.dispatch(event) { super.dispatchTouchEvent(it) }
        }
    }
    internal var pullByHeaderOnly = false
    private lateinit var pull:SheetPull
    private var slide:android.animation.ValueAnimator?=null
    val subtitleView=subtitle?.let { host.label(it,14,muted,false,Gravity.CENTER) }
    val heading = host.label(title, 21, ink, true)
    val body = host.column().apply {
        when {
            fullPage -> setPadding(15.dp,12.dp,15.dp,16.dp)
            groupPanel -> setPadding(14.dp,0,14.dp,24.dp)
            finance -> setPadding(20.dp, 0, 20.dp, 12.dp)
            else -> setPadding(20.dp,10.dp,20.dp,24.dp)
        }
        isFocusableInTouchMode = true
    }
    internal var onHistoryScroll:(()->Unit)?=null
    internal var privacyChanged:(()->Unit)?=null
    // A full-screen chat already owns the entire viewport. Dim it locally
    // instead of asking the window manager to relayout on every slide frame.
    private val shade=if(fullPage || finance) ColorDrawable(Color.BLACK) else null
    internal val shadeAlpha get()=shade?.alpha
    // A compact dialog covers only its panel. Paint on the window immediately
    // below it so a nested picker leaves the original backdrop untouched.
    private var shadeHost:View?=null
    private val resizeShade=View.OnLayoutChangeListener { v,_,_,_,_,_,_,_,_ ->
        shade?.setBounds(0,0,v.width,v.height)
    }
    private fun attachShade() {
        if(!finance || fullPage || shadeHost!=null) return
        val parent=host.access.sheets.takeWhile { it!==this }.lastOrNull { it.showing }
        val view=(parent?.dialog?.window ?: host.window).decorView
        shadeHost=view
        view.addOnLayoutChangeListener(resizeShade)
        shade!!.setBounds(0,0,view.width,view.height)
        view.overlay.add(shade)
    }
    private fun detachShade() {
        val view=shadeHost ?: return
        view.removeOnLayoutChangeListener(resizeShade)
        view.overlay.remove(shade!!)
        shadeHost=null
    }
    private val chrome=host.column()
    private var followBottom=false
    private var smoothFollow=false
    private var readingHistory=false
    internal fun scrollToLatest(smooth:Boolean=false) {
        if(smooth && readingHistory) return
        if(!smooth) readingHistory=false
        followBottom=true
        smoothFollow=smooth
        body.requestLayout()
    }
    internal val leading=FrameLayout(host)
    private var busy = false
    private var dismissed: (() -> Unit)? = null
    private var hidden = false
    init {
        val chat=fullPage || groupPanel
        if(chat) {
            heading.setTextColor(ChatStyle.text)
            heading.textSize=if(fullPage) 19f else 18f
            heading.financeFont(710).chatSymbols(title)
            subtitleView?.apply {
                textSize=13f
                setTextColor(ChatStyle.secondary)
                financeFont(550)
            }
        }
        if(fullPage) chrome.setBackgroundColor(ChatStyle.header) else {
            val r=(if(groupPanel) 29 else if(finance) 28 else 24).dp.toFloat()
            val panel=if(groupPanel) ChatStyle.panel(0xff262933.toInt(),0xff171920.toInt(),29,0x1affffff)
                else if(finance) FinanceStyle.panel().apply {
                    orientation = android.graphics.drawable.GradientDrawable.Orientation.TL_BR
                    colors = intArrayOf(0xff252632.toInt(), 0xff1b1c24.toInt(), 0xff191a21.toInt())
                } else shape(surface,24)
            panel.cornerRadii=floatArrayOf(r,r,r,r,0f,0f,0f,0f)
            chrome.background=panel
        }
        chrome.put(View(host).apply { background=shape(if(chat || finance) 0xff585b68.toInt() else 0x557c8baa,4) },
            (if(chat) 39 else 38).dp,4.dp,top=10,align=Gravity.CENTER_HORIZONTAL)
        val head=chrome.put(host.row().apply {
            when {
                fullPage -> setPadding(15.dp,8.dp,15.dp,14.dp)
                groupPanel -> setPadding(21.dp,4.dp,16.dp,0)
                finance -> setPadding(20.dp,12.dp,16.dp,10.dp)
                else -> pad(18,8)
            }
        })
        if(finance) {
            heading.textSize = 22f
            heading.financeFont(720)
        }
        if(overline != null) {
            head.put(leading, wrap, wrap)
            val titles = head.put(host.column(), 0, wrap, 1f)
            titles.put(overline)
            titles.put(heading, top = 4)
        } else if(subtitle==null) head.put(heading, 0, wrap, 1f)
        else {
            if(fullPage) head.put(leading,40.dp,40.dp) else head.put(host.icon(R.drawable.ic_forecast_chat,blue,23,40,tint(blue,30)),40.dp,40.dp)
            val titles=head.put(host.column(),0,wrap,1f,left=8)
            heading.gravity=Gravity.CENTER
            titles.put(heading)
            titles.put(requireNotNull(subtitleView),top=if(fullPage) 2 else 3)
        }
        if(finance) {
            head.put(host.roundButton(R.drawable.ic_close, "Закрыть", { dismissDown() },
                0xffd9dbea.toInt(), FinanceStyle.chip).apply {
                background = android.graphics.drawable.InsetDrawable(background, 4.dp)
                pad(13)
            }, 48.dp, 48.dp, left=8)
        } else head.put(host.roundButton(R.drawable.ic_close, "Закрыть", { dismissDown() }, if(chat) ChatStyle.control else muted).apply {
            if(chat) background=ChatStyle.lens()
        },40.dp,40.dp,left=8)
        if(fullPage) chrome.divider()
        val scroll=object:ScrollView(host) {
            override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
                super.onLayout(changed,l,t,r,b)
                if(followBottom) {
                    followBottom=false
                    if(smoothFollow && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                        smoothScrollTo(0,body.height)
                    } else scrollTo(0,body.height)
                }
            }
        }.apply {
            isVerticalScrollBarEnabled = false
            addView(body, fill, wrap)
        }
        if(fullPage) {
            val stack=FrameLayout(host).apply { background=ChatWallpaper() }
            chrome.put(stack,fill,0,1f)
            stack.addView(scroll,fill,fill)
            val down=host.roundButton(R.drawable.ic_down,"К последнему сообщению",{
                readingHistory=false
                scrollToLatest(smooth=true)
            },ChatStyle.control).apply {
                background=ChatStyle.send()
                elevation=5.dp.toFloat()
                alpha=0f
                visibility=View.GONE
            }
            stack.addView(down,FrameLayout.LayoutParams(46.dp,46.dp,Gravity.BOTTOM or Gravity.END).apply {
                setMargins(0,0,14.dp,16.dp)
            })
            fun updateArrow(up:Boolean) {
                if(!scroll.canScrollVertically(1)) readingHistory=false
                else if(up) { readingHistory=true; followBottom=false }
                if(readingHistory==down.isSelected) return
                down.isSelected=readingHistory
                down.animate().cancel()
                if(readingHistory) down.visibility=View.VISIBLE
                down.animate().alpha(if(readingHistory) 1f else 0f).setDuration(Chat.selectMs)
                    .withEndAction { if(!readingHistory) down.visibility=View.GONE }.start()
            }
            scroll.setOnScrollChangeListener { _,_,y,_,old ->
                // Relayout after a reply can clamp scrollY temporarily. It is not a swipe.
                if(!scroll.isInLayout && !followBottom) {
                    val reading=readingHistory || y<old
                    updateArrow(y<old)
                    if(reading) onHistoryScroll?.invoke()
                }
            }
            body.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> updateArrow(false) }
        } else if(finance) {
            // Reserve the action below the scroll area when the keyboard reduces the window.
            chrome.put(scroll, fill, wrap, 1f)
        } else chrome.put(scroll)
        pull=SheetPull(chrome,scroll,{
            stopSlide()
            chrome.translationY
        },::place, headerOnly = { pullByHeaderOnly }) { close,speed ->
            if(close) dismissDown(speed) else animateTo(0f)
        }
        dialog.setOnDismissListener {
            detachShade()
            host.access.sheets.remove(this)
            dismissed?.invoke()
        }
        dialog.setContentView(chrome)
        dialog.setCanceledOnTouchOutside(!fullPage)
        dialog.window!!.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setWindowAnimations(0)
            if(shade!=null) {
                clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                if(fullPage) content.background=shade
            } else {
                addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setDimAmount(0.60f)
            }
            if(fullPage) {
                addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
                statusBarColor=ChatStyle.header
                navigationBarColor=ChatStyle.canvas
                themeBars()
                if(android.os.Build.VERSION.SDK_INT>=30) {
                    setDecorFitsSystemWindows(false)
                    isStatusBarContrastEnforced=false
                    isNavigationBarContrastEnforced=false
                    chrome.setOnApplyWindowInsetsListener { view, insets ->
                        val bars=insets.getInsets(android.view.WindowInsets.Type.systemBars() or
                            android.view.WindowInsets.Type.displayCutout() or android.view.WindowInsets.Type.ime())
                        view.setPadding(bars.left,bars.top,bars.right,bars.bottom)
                        insets
                    }
                }
            }
            // Attach the dialog at its final size without a second window update.
            setLayout(fill, if(fullPage) fill else wrap)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }

    // Android uses the top dimming window. Never clear the shade of a sheet underneath.
    private var nested=false
    private val animateWindowDim get() = shade==null && !nested

    fun show() {
        nested=!fullPage && host.access.sheets.lastOrNull { it.showing }?.fullPage==false
        host.access.sheets.add(this)
        hidden = host.access.blocking
        if (!hidden) reveal()
    }

    internal fun secure() { dialog.window!!.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }

    internal fun conceal() {
        hidden = true
        detachShade()
        dialog.hide()
    }

    internal fun reveal() {
        hidden = false
        if (host.access.store.enabled) dialog.window!!.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        attachShade()
        val animate=!dialog.isShowing && android.animation.ValueAnimator.areAnimatorsEnabled() && slideMs>0
        if(!dialog.isShowing) shade?.alpha=if(animate) 0 else 153
        if(animate) {
            if(animateWindowDim) dialog.window!!.setDimAmount(0f)
            chrome.addOnLayoutChangeListener(object:View.OnLayoutChangeListener {
                override fun onLayoutChange(v:View,l:Int,t:Int,r:Int,b:Int,ol:Int,ot:Int,or:Int,ob:Int) {
                    if(v.height==0) return
                    v.removeOnLayoutChangeListener(this)
                    if(!closing) {
                        place(v.height.toFloat())
                        animateTo(0f)
                    }
                }
            })
        }
        dialog.show()
        body.requestFocus()
    }

    private fun stopSlide() {
        slide?.removeAllListeners()
        slide?.cancel()
        slide=null
    }

    private fun place(y:Float) {
        val height=chrome.height.coerceAtLeast(1).toFloat()
        chrome.translationY=y.coerceIn(0f,height)
        if(shade==null && !animateWindowDim) return
        val dim=.60f*(1f-chrome.translationY/height)
        if(shade!=null) shade.alpha=(255*dim).toInt() else dialog.window!!.setDimAmount(dim)
    }

    private fun animateTo(target:Float,speed:Float=0f) {
        stopSlide()
        val travel=kotlin.math.abs(chrome.translationY-target)/chrome.height.coerceAtLeast(1)
        if(hidden || travel==0f || slideMs==0L || !android.animation.ValueAnimator.areAnimatorsEnabled()) {
            place(target)
            if(closing) dispose()
            return
        }
        slide=android.animation.ValueAnimator.ofFloat(chrome.translationY,target).apply {
            duration=(slideMs*travel.coerceIn(.48f,1f)).toLong()
            if(closing) followRelease(target-chrome.translationY,speed)
                else interpolator=android.view.animation.PathInterpolator(.22f,.72f,.16f,1f)
            addUpdateListener { place(it.animatedValue as Float) }
            addListener(object:android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation:android.animation.Animator) {
                    slide=null
                    if(closing) dispose()
                }
            })
        }
        slide?.start()
    }

    internal fun dispose() {
        stopSlide()
        host.access.sheets.remove(this)
        hidden = false
        detachShade()
        dialog.dismiss()
    }

    fun close() {
        if(busy || closing) return
        if(finance) slideOut() else if(fullPage) dismissDown() else dispose()
    }

    internal fun closeAnimated() = dismissDown()

    private fun dismissDown(speed:Float=0f) {
        if(busy || closing) return
        if (hasUnsavedChanges?.invoke() == true) {
            animateTo(0f)
            host.confirm("Закрыть без сохранения?", "Введённые данные будут потеряны.", "Не сохранять") { close() }
            return
        }
        slideOut(speed)
    }

    private fun slideOut(speed:Float=0f) {
        closing=true
        onClosing?.invoke()
        animateTo(chrome.height.toFloat(),speed)
    }
    internal fun onDismiss(action: () -> Unit) { dismissed = action }
    val showing get() = !closing && (hidden || dialog.isShowing)

    fun text(message: String) = body.put(host.label(message, 15, muted).apply {
        setLineSpacing(3.dp.toFloat(), 1f)
    }, top = 4)

    fun caption(value: String) = body.put(host.label(value, 14, muted, true), top = 16)

    fun action(title: String, danger: Boolean = false, onClick: () -> Unit) =
        body.put(host.button(title, true, danger, onClick), top = 20)

    internal fun financeAction(title: String, keypad: View? = null, onClick: () -> Unit): TextView {
        val footer = chrome.put(host.column().apply { setPadding(20.dp, 10.dp, 20.dp, 26.dp) })
        val action = footer.put(host.button(title, true, action = onClick).apply {
            minimumHeight = 54.dp
            textSize = 17f
            financeFont(760)
            setTextColor(0xff1b1d34.toInt())
            background = shape(FinanceStyle.accent, 17)
        })
        if (keypad != null) {
            chrome.put(keypad)
        }
        return action
    }

    fun option(title: String, icon: Int, danger: Boolean = false, onClick: () -> Unit) {
        val option = body.put(host.row().apply {
            pad(12, 14)
            tap { close(); onClick() }
        })
        option.put(host.icon(icon, if (danger) coral else blue, 22), 22.dp, 22.dp)
        option.put(host.label(title, 16, if (danger) coral else ink, true), 0, wrap, 1f, left = 14)
    }

    fun <T> commit(work: Ledger.() -> T, done: (T) -> Unit = { host.refresh(true) }) {
        if (busy) return
        busy = true
        dialog.setCancelable(false)
        host.query(work, failed = {
            busy = false
            dialog.setCancelable(true)
        }) {
            if(finance) slideOut() else dispose()
            done(it)
        }
    }
}

fun MainActivity.confirm(title: String, description: String, yes: String, action: () -> Unit) {
    val alert = Sheet(this, title)
    alert.text(description)
    alert.action(yes, true) { alert.close(); action() }
    alert.body.put(button("Отмена") { alert.close() }, top = 10)
    alert.show()
}

fun MainActivity.choose(title: String, options: List<String>, current: Int,
                        leading: ((Int) -> View?)? = null,
                        onChoice: (Int) -> Unit) {
    val sheet = Sheet(this, title)
    options.forEachIndexed { index, text ->
        val active = current == index
        val row = sheet.body.put(row().apply {
            if (active) background = shape(tint(context.sectionColor(blue), 28), 14)
            pad(12, 14)
            tap { sheet.close(); onChoice(index) }
        })
        val mark = leading?.invoke(index)
        if (mark != null) row.put(mark, 28.dp, 28.dp)
        row.put(label(text, 16, if (active) blue else ink, true), 0, wrap, 1f, left = if (mark == null) 0 else 12)
        if (active) row.put(icon(R.drawable.ic_done, blue, 22), 22.dp, 22.dp)
    }
    sheet.show()
}

fun MainActivity.input(hintText: String, initial: String = "", decimal: Boolean = false,
                       lines: Int = 1, limit: Int? = null) = EditText(this).apply {
    background = if (context.sectionStyle) FinanceStyle.inputBox() else shape(field, 14, stroke)
    hint = hintText
    textSize = 16f
    setHintTextColor(muted)
    setTextColor(ink)
    minimumHeight = 50.dp
    pad(14, 12)
    isSingleLine = lines == 1
    if (decimal) {
        keyListener = DigitsKeyListener.getInstance("0123456789., ")
        setRawInputType(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        addTextChangedListener(AmountWatcher(this))
    } else {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
            if (lines > 1) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
    }
    maxLines = lines
    if (limit != null) filters = arrayOf(InputFilter.LengthFilter(limit))
    if (context.sectionStyle) financeFont(570)
    setText(initial)
    setSelection(length())
}

val EditText.value get() = text.toString().trim()

fun EditText.invalid(message: String) {
    requestFocus()
    error = message
}

fun MainActivity.picker(title: String, res: Int, onClick: () -> Unit) =
    picker(title, icon(res, blue, 20), 20, onClick)

fun MainActivity.picker(title: String, mark: ImageView, size: Int, onClick: () -> Unit): Pair<LinearLayout, TextView> {
    val item = row().apply {
        background = if (context.sectionStyle) FinanceStyle.inputBox() else shape(field, 14, stroke)
        minimumHeight = 50.dp
        pad(12, 12)
        tap(onClick)
    }
    item.put(mark, size.dp, size.dp)
    val text = item.put(label(title, 15), 0, wrap, 1f, left = 10)
    item.put(icon(R.drawable.ic_down, muted, 16), 16.dp, 16.dp, left = 4)
    return item to text
}

internal fun MainActivity.showPicker(dialog: Dialog) {
    if (access.blocking) return
    access.picker = dialog
    dialog.setOnDismissListener { if (access.picker === dialog) access.picker = null }
    if (access.store.enabled) dialog.window!!.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    dialog.show()
}
