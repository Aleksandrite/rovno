package ru.rovno.finance

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.view.View
import android.widget.LinearLayout
import kotlin.math.roundToInt

/** A temporary fold must never update the user's open/closed choice. */
internal interface CardFold {
    fun foldForDrag():ValueAnimator?
    fun restoreAfterDrag()
}

internal open class ExpandableColumn(ctx: Context, expanded: Boolean, private val arrow: View? = null,
                                     private val onExpand: (Boolean) -> Unit = {}) : LinearLayout(ctx) {
    protected var open = expanded
        private set
    private var fraction=if(open) 1f else 0f
    private var animation:ValueAnimator?=null
    init {
        orientation=VERTICAL
        alpha=fraction
        visibility=if(open) VISIBLE else GONE
        arrow?.rotation=if(open) 0f else -90f
    }

    override fun onMeasure(w:Int,h:Int) {
        super.onMeasure(w,h)
        setMeasuredDimension(measuredWidth,(measuredHeight*fraction).roundToInt())
    }

    fun setExpanded(expanded:Boolean) {
        open=expanded
        animateContent(expanded)
    }

    protected fun animateContent(expand:Boolean):ValueAnimator {
        animation?.removeAllListeners()
        animation?.cancel()
        visibility=VISIBLE
        onExpand(expand)
        val next=pullAnimation(fraction,if(expand) 1f else 0f) {
            fraction=it
            arrow?.rotation=-90f*(1f-it)
            alpha=it
            requestLayout()
        }
        next.addListener(object:AnimatorListenerAdapter() {
            override fun onAnimationEnd(animator:Animator) {
                if(!expand) visibility=GONE
                animation=null
            }
        })
        animation=next
        next.start()
        return next
    }

    override fun onDetachedFromWindow() {
        animation?.end()
        super.onDetachedFromWindow()
    }
}

internal class CategoryGrid(ctx:Context, arrow:View, open:Boolean, onExpand:(Boolean)->Unit={}):
    ExpandableColumn(ctx, open, arrow, onExpand), CardFold {
    override fun foldForDrag()=if(open) animateContent(false) else null
    override fun restoreAfterDrag() { if(open) animateContent(true) }
}
