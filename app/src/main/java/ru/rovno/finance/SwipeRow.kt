package ru.rovno.finance

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.StateListDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.sign

/** A gesture belongs to one operation. Taps and long presses stay with the native child view. */
internal class SwipeRow(context: Context) : FrameLayout(context) {
    val card = context.row().apply { pad(12, 14) }
    private var markActive: (SwipeRow) -> Unit = {}
    private var editEntry: () -> Unit = {}
    private var deleteEntry: () -> Unit = {}
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val underlay = shape(0, 18)
    private val pencil = context.icon(R.drawable.ic_edit, android.graphics.Color.WHITE, 28, description = "Изменить операцию")
    private val bin = context.icon(R.drawable.ic_delete, android.graphics.Color.WHITE, 28, description = "Удалить операцию")
    private var startX = 0f
    private var startY = 0f
    var readOnly = false
    private var dragging = false
    private var tracker: VelocityTracker? = null
    private val spring = ValueAnimator().apply {
        duration = 210
        interpolator = DecelerateInterpolator(1.7f)
        addUpdateListener { translate(it.animatedValue as Float) }
    }

    init {
        background = underlay
        for (symbol in listOf(pencil, bin)) {
            symbol.alpha = 0f
            symbol.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(symbol, LayoutParams(28.dp, 28.dp, Gravity.CENTER_VERTICAL or Gravity.START))
        }
        addView(card, fill, wrap)
    }

    private var edges = -1
    fun groupEdges(first: Boolean, last: Boolean) {
        val next = (if (first) 1 else 0) + (if (last) 2 else 0)
        if (edges == next) return
        edges = next
        val top = if (first) 22.dp.toFloat() else 0f
        val bottom = if (last) 22.dp.toFloat() else 0f
        val corners = floatArrayOf(top,top,top,top,bottom,bottom,bottom,bottom)
        underlay.cornerRadii = corners
        fun surface(color: Int) = GradientDrawable().apply {
            setColor(color)
            cornerRadii = corners
        }
        card.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_activated), surface(0xff393b50.toInt()))
            addState(intArrayOf(), surface(0xff22232c.toInt()))
        }
    }

    fun actions(activate: (SwipeRow) -> Unit, open: () -> Unit, edit: () -> Unit, delete: () -> Unit) {
        markActive = activate
        editEntry = edit
        deleteEntry = delete
        card.tap { close(); open() }
        card.setOnLongClickListener {
            markActive(this)
            card.isActivated = !card.isActivated
            true
        }
    }

    override fun performClick(): Boolean = super.performClick() || card.performClick()

    private fun translate(offset: Float) {
        card.translationX = offset
        val visible = abs(offset)
        val opacity = ((visible - 9.dp) / 30.dp).coerceIn(0f, 1f)
        pencil.alpha = if (offset > 0) opacity else 0f
        bin.alpha = if (offset < 0) opacity else 0f
        val center = if (offset > 0) visible/2 else width-visible/2
        (if (offset > 0) pencil else bin).translationX = center - 14.dp
        val color = if (offset > 0) 0xff2856ad.toInt() else 0xffbe3745.toInt()
        underlay.setColor(tint(color, (abs(offset) / threshold * 255).toInt().coerceIn(0, 255)))
    }

    private val threshold get() = (width * .20f).coerceIn(48.dp.toFloat(), 76.dp.toFloat())

    private fun displacement(event: MotionEvent): Float {
        val dx = event.x - startX
        return sign(dx) * (abs(dx) - slop).coerceIn(0f, width.toFloat())
    }

    private fun releaseTracker() {
        tracker?.recycle()
        tracker = null
    }

    fun close(animate: Boolean = true) {
        card.isActivated = false
        dragging = false
        releaseTracker()
        spring.cancel()
        if (animate && card.translationX != 0f) {
            spring.setFloatValues(card.translationX, 0f)
            spring.start()
        } else translate(0f)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if(readOnly) return super.dispatchTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                markActive(this)
                spring.cancel()
                translate(0f)
                releaseTracker()
                tracker = VelocityTracker.obtain().also { it.addMovement(event) }
                startX = event.x
                startY = event.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (tracker == null) return super.dispatchTouchEvent(event)
                tracker?.addMovement(event)
                val dx = event.x - startX
                val dy = event.y - startY
                if (!dragging && abs(dx) > slop && abs(dx) > abs(dy) * 1.25f) {
                    dragging = true
                    parent.requestDisallowInterceptTouchEvent(true)
                    // Stop the pending click on the original card, including its long-press timer.
                    val cancel = MotionEvent.obtain(event)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                    card.isActivated = false
                }
                if (dragging) {
                    translate(displacement(event))
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                if (dragging) {
                    tracker?.addMovement(event)
                    tracker?.computeCurrentVelocity(1000)
                    val speed = tracker?.xVelocity ?: 0f
                    val shift = displacement(event)
                    val flick = abs(shift) >= 28.dp && speed * sign(shift) > 750.dp
                    val commit = event.actionMasked == MotionEvent.ACTION_UP && (abs(shift) >= threshold || flick)
                    parent.requestDisallowInterceptTouchEvent(false)
                    close()
                    if (commit) {
                        if (shift > 0) editEntry() else deleteEntry()
                    }
                    return true
                }
                releaseTracker()
            }
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onDetachedFromWindow() {
        close(animate = false)
        super.onDetachedFromWindow()
    }
}
