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

class Sheet(private val host: MainActivity, title: String, subtitle:String?=null, private val fullPage:Boolean=false) {
    private var closing=false
    internal var onClosing:(()->Unit)?=null
    private val dialog:Dialog = object:Dialog(host, android.R.style.Theme_Material_Dialog_NoActionBar) {
        private var startX=0f
        private var startY=0f
        private var eligible=false
        private var dragging=false

        override fun cancel() {
            if(fullPage) this@Sheet.close() else super.cancel()
        }

        override fun dispatchTouchEvent(event:MotionEvent):Boolean {
            if(!fullPage) return super.dispatchTouchEvent(event)
            if(closing) return true
            val dy=event.rawY-startY
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX=event.rawX
                    startY=event.rawY
                    dragging=false
                    val scroll=body.parent as? ScrollView
                    val pos=IntArray(2)
                    scroll?.getLocationOnScreen(pos)
                    eligible=startY<pos[1] || scroll?.canScrollVertically(-1)==false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx=kotlin.math.abs(event.rawX-startX)
                    if(!dragging && eligible) {
                        if(dy < -8.dp || dx>12.dp && dx>dy) eligible=false
                        else if(dy>12.dp && dy>dx) {
                            dragging=true
                            val cancelEvent=MotionEvent.obtain(event)
                            cancelEvent.action=MotionEvent.ACTION_CANCEL
                            super.dispatchTouchEvent(cancelEvent)
                            cancelEvent.recycle()
                            chrome.clearAnimation()
                            chrome.animate().cancel()
                        }
                    }
                    if(dragging) {
                        chrome.translationY=dy.coerceAtLeast(0f)
                        return true
                    }
                }
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> if(dragging) {
                    dragging=false
                    if(event.actionMasked==MotionEvent.ACTION_UP && dy>72.dp) this@Sheet.close()
                    else chrome.animate().translationY(0f).setDuration(160L).start()
                    return true
                }
            }
            return super.dispatchTouchEvent(event)
        }
    }
    val heading = host.label(title, 21, ink, true)
    val body = host.column().apply {
        setPadding(20.dp, 10.dp, 20.dp, 24.dp)
        isFocusableInTouchMode = true
    }
    internal var privacyChanged:(()->Unit)?=null
    private val chrome=host.column()
    private var followBottom=false
    private var smoothFollow=false
    internal fun scrollToLatest(smooth:Boolean=false) {
        followBottom=true
        smoothFollow=smooth
        body.requestLayout()
    }
    internal val leading=FrameLayout(host)
    private var busy = false
    private var dismissed: (() -> Unit)? = null
    private var hidden = false
    init {
        if(fullPage) chrome.setBackgroundColor(surface) else chrome.apply {
            background = shape(surface, 24).apply {
                cornerRadii = floatArrayOf(24.dp.toFloat(),24.dp.toFloat(),24.dp.toFloat(),24.dp.toFloat(),0f,0f,0f,0f)
            }
        }
        if(!fullPage) chrome.put(View(host).apply { background = shape(0x557c8baa, 4) },
            38.dp, 4.dp, top = 10, align = Gravity.CENTER_HORIZONTAL)
        val head = chrome.put(host.row().apply { pad(18, 8) })
        if(subtitle==null) head.put(heading, 0, wrap, 1f)
        else {
            if(fullPage) head.put(leading,40.dp,40.dp) else head.put(host.icon(R.drawable.ic_forecast_chat,blue,23,40,tint(blue,30)),40.dp,40.dp)
            val titles=head.put(host.column(),0,wrap,1f,left=8)
            heading.gravity=Gravity.CENTER
            titles.put(heading)
            titles.put(host.label(subtitle,14,muted,false,Gravity.CENTER),top=3)
        }
        head.put(host.roundButton(R.drawable.ic_close, "Закрыть", { close() }, muted), 40.dp, 40.dp, left = 8)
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
            chrome.put(scroll,fill,0,1f)
        } else chrome.put(scroll)
        dialog.setOnDismissListener {
            host.access.sheets.remove(this)
            dismissed?.invoke()
        }
        dialog.setContentView(chrome)
        dialog.setCanceledOnTouchOutside(!fullPage)
        dialog.window!!.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setDimAmount(0.60f)
            if(fullPage) {
                setWindowAnimations(0)
                setLayout(fill,fill)
            }
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }

    fun show() {
        host.access.sheets.add(this)
        hidden = host.access.blocking
        if (!hidden) reveal()
    }

    internal fun secure() { dialog.window!!.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }

    internal fun conceal() {
        hidden = true
        dialog.hide()
    }

    internal fun reveal() {
        hidden = false
        if (host.access.store.enabled) dialog.window!!.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val opening=fullPage && !dialog.isShowing
        dialog.show()
        dialog.window!!.setLayout(fill, if(fullPage) fill else wrap)
        if(opening && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            val relative=android.view.animation.Animation.RELATIVE_TO_SELF
            chrome.startAnimation(android.view.animation.TranslateAnimation(
                relative,0f,relative,0f,relative,1f,relative,0f).apply {
                duration=310L
                interpolator=android.view.animation.PathInterpolator(.22f,.72f,.16f,1f)
            })
        }
        body.requestFocus()
    }

    internal fun dispose() {
        host.access.sheets.remove(this)
        hidden = false
        dialog.dismiss()
    }
    fun close() {
        if(busy || closing) return
        if(!fullPage) { dispose(); return }
        closing=true
        onClosing?.invoke()
        if(hidden || chrome.height==0 || !android.animation.ValueAnimator.areAnimatorsEnabled()) {
            dispose()
            return
        }
        chrome.clearAnimation()
        chrome.animate().cancel()
        chrome.animate().translationY(chrome.height.toFloat()).setDuration(310L)
            .setInterpolator(android.view.animation.PathInterpolator(.22f,.72f,.16f,1f))
            .withEndAction { dispose() }.start()
    }
    internal fun onDismiss(action: () -> Unit) { dismissed = action }
    val showing get() = !closing && (hidden || dialog.isShowing)

    fun text(message: String) = body.put(host.label(message, 15, muted).apply {
        setLineSpacing(3.dp.toFloat(), 1f)
    }, top = 4)

    fun caption(value: String) = body.put(host.label(value, 14, muted, true), top = 16)

    fun action(title: String, danger: Boolean = false, onClick: () -> Unit) =
        body.put(host.button(title, true, danger, onClick), top = 20)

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
            dispose()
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
            if (active) background = shape(tint(blue, 28), 14)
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
    background = shape(field, 14, stroke)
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
        background = shape(field, 14, stroke)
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
