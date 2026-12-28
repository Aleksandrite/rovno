package ru.rovno.finance

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.ScrollView
import kotlin.math.hypot
import kotlin.math.roundToInt

internal class TileAction(val text:String,val icon:Int,val danger:Boolean=false,val run:()->Unit)

// The strip and the expanded grid share one order but have separate instances of each view.
internal class TileGroup(private val host:MainActivity,private val section:TileSection?,initial:List<TileName>,
                         private val saveCards:((List<Long>)->Unit)?=null) {
    var items=initial
        private set
    private val layouts=mutableMapOf<Boolean,MutableMap<Long,View>>()
    private var saving=false

    fun bind(view:View,id:Long,grid:Boolean=false,handle:View=view,actions:()->List<TileAction>) {
        val members=layouts.getOrPut(grid) { mutableMapOf() }
        members[id]=view
        if(items.size>1 && handle===view) view.accessibilityDelegate=object:View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host:View,info:AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host,info)
                val position=items.indexOfFirst { it.id==id }
                if(position>0) info.addAction(AccessibilityNodeInfo.AccessibilityAction(R.id.tile_before,"На место раньше"))
                if(position<items.lastIndex) info.addAction(AccessibilityNodeInfo.AccessibilityAction(R.id.tile_after,"На место позже"))
            }
            override fun performAccessibilityAction(v:View,action:Int,args:android.os.Bundle?):Boolean {
                val offset=when(action) {
                    R.id.tile_before -> -1
                    R.id.tile_after -> 1
                    else -> return super.performAccessibilityAction(v,action,args)
                }
                val from=items.indexOfFirst { it.id==id }
                if(saving || host.access.blocking || from+offset !in items.indices) return false
                move(from,from+offset)
                return true
            }
        }
        var downX=0f
        var downY=0f
        var localX=0f
        var localY=0f
        var held=false
        val slop=ViewConfiguration.get(host).scaledTouchSlop
        handle.setOnLongClickListener {
            if(saving || host.tileFocus!=null || !view.isAttachedToWindow || host.access.blocking)
                return@setOnLongClickListener false
            val index=items.indexOfFirst { it.id==id }
            val views=items.map { members.getValue(it.id) }
            handle.parent.requestDisallowInterceptTouchEvent(true)
            host.tileFocus=TileFocus(host,views,index,localX,localY,actions(),saveCards!=null,::move)
            true
        }
        handle.setOnTouchListener { _,event ->
            val focus=host.tileFocus?.takeIf { it.source===view }
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    held=true
                    downX=event.rawX
                    downY=event.rawY
                    val location=IntArray(2)
                    view.getLocationOnScreen(location)
                    localX=event.rawX-location[0]
                    localY=event.rawY-location[1]
                }
                MotionEvent.ACTION_MOVE -> if(held) {
                    val dx=event.rawX-downX
                    val dy=event.rawY-downY
                    if(focus!=null) focus.moveFinger(dx,dy)
                    else if(hypot(dx,dy)>slop) handle.cancelLongPress()
                }
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> {
                    if(held && focus!=null) {
                        handle.parent?.requestDisallowInterceptTouchEvent(false)
                        if(event.actionMasked==MotionEvent.ACTION_UP)
                            focus.release(event.rawX-downX,event.rawY-downY)
                        else focus.cancelDrag()
                    }
                    held=false
                }
            }
            // Let Android recognise taps, long presses and scroll cancellation.
            false
        }
    }

    private fun move(from:Int,to:Int) {
        if(saving || from==to) return
        val newOrder=items.moving(from,to)
        saving=true
        fun applyOrder() {
            for(layout in layouts.values) {
                val views=items.map { layout.getValue(it.id) }
                if(!views.first().isAttachedToWindow) continue
                val slots=views.map {
                    val parent=it.parent as ViewGroup
                    Triple(parent,parent.indexOfChild(it),it.layoutParams)
                }
                // Keep margins, placeholder cells, expanded state and scroll offsets in place.
                views.forEach { (it.parent as ViewGroup).removeView(it) }
                newOrder.forEachIndexed { index,item ->
                    val (parent,position,params)=slots[index]
                    parent.addView(layout.getValue(item.id),position,params)
                }
            }
            items=newOrder
        }
        val focus=host.tileFocus
        if(focus==null) applyOrder() else focus.onDrop=::applyOrder
        if(saveCards!=null) {
            saveCards.invoke(newOrder.map { it.id })
            saving=false
            return
        }
        host.query({ saveTileOrder(requireNotNull(section),newOrder.map { it.id }) },{ saving=false; host.refresh(true) }) {
            saving=false
        }
    }
}

private fun View.relativeTo(root:View):Rect {
    val xy=IntArray(2)
    val offset=IntArray(2)
    getLocationOnScreen(xy)
    root.getLocationOnScreen(offset)
    return Rect(0,0,width,height).apply { offsetTo(xy[0]-offset[0],xy[1]-offset[1]) }
}

// Capture once at low resolution, then filter in both directions. Works on Android 8
// as well as newer devices and avoids blurring the menu or the picked-up tile.
private fun backdrop(root:View):Bitmap {
    val w=(root.width/4.dp).coerceAtLeast(1)
    val h=(root.height/4.dp).coerceAtLeast(1)
    val small=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(small)
    canvas.drawColor(surface)
    canvas.scale(w.toFloat()/root.width,h.toFloat()/root.height)
    root.draw(canvas)
    val pixels=IntArray(w*h)
    val temp=IntArray(w*h)
    small.getPixels(pixels,0,w,0,0,w,h)
    fun blur(input:IntArray,output:IntArray,rows:Int,cols:Int,step:Int,stride:Int) {
        for(y in 0 until rows) for(x in 0 until cols) {
            var r=0; var g=0; var b=0
            for(i in -2..2) {
                val rgb=input[y*stride+(x+i).coerceIn(0,cols-1)*step]
                r+=(rgb shr 16) and 255
                g+=(rgb shr 8) and 255
                b+=rgb and 255
            }
            output[y*stride+x*step]=android.graphics.Color.rgb(r/5,g/5,b/5)
        }
    }
    blur(pixels,temp,h,w,1,w)
    blur(temp,pixels,w,h,w,1)
    small.setPixels(pixels,0,w,0,0,w,h)
    return small
}

internal class TileFocus(private val host:MainActivity,private val views:List<View>,private val from:Int,
                         private val grabX:Float,private val grabY:Float,actions:List<TileAction>,private val vertical:Boolean,
                         private val save:(Int,Int)->Unit) {
    val source=views[from]
    var onDrop:(()->Unit)?=null
    private val root=host.findViewById<FrameLayout>(android.R.id.content)
    private val screen=root.getChildAt(0)
    private val parents=generateSequence(source.parent) { it.parent }.toList()
    private val deck=parents.filterIsInstance<ScheduleDeck>().firstOrNull()
    private val oldAccessibility=screen.importantForAccessibility
    private val viewport=host.content.relativeTo(root)
    private val slots=views.map { it.relativeTo(root) }
    private val start=slots[from]
    private val layer=FrameLayout(host)
    private val scroll=host.content.getChildAt(0) as ScrollView
    private val initialY=scroll.scrollY
    private val area=Rect().apply {
        slots.forEach { union(it) }
        parents.filterIsInstance<HorizontalScrollView>().firstOrNull()?.let { intersect(it.relativeTo(root)) }
    }
    private val shade=ImageView(host)
    private val fold=if(vertical && source is ViewGroup)
        (0 until source.childCount).firstNotNullOfOrNull { source.getChildAt(it) as? CardFold }
        else null
    private var folding:ValueAnimator?=null
    private var restore=false
    private val ghost=object:ImageView(host) {
        override fun onDraw(canvas:Canvas) {
            if(restore) source.draw(canvas) else super.onDraw(canvas)
        }
    }
    private val slide=FloatArray(views.size)
    private val slides=arrayOfNulls<ValueAnimator>(views.size)
    private val resized=View.OnLayoutChangeListener { _,_,_,_,_,_,_,_,_ ->
        ghost.layoutParams=ghost.layoutParams.apply { height=source.height.coerceAtLeast(1) }
        ghost.invalidate()
        views.indices.forEach { if(it!=from) positionNeighbour(it) }
        if(dragging) place()
    }
    private fun positionNeighbour(index:Int) {
        views[index].translationY=slide[index]*(source.height+14.dp)
    }

    private fun beginFold() {
        val content=scroll.getChildAt(0)
        val animator=fold?.foldForDrag() ?: return
        restore=true
        folding=animator
        // Preserve the viewport at the bottom of the list while content shrinks.
        content.minimumHeight=maxOf(content.minimumHeight,scroll.height+scroll.scrollY)
        source.addOnLayoutChangeListener(resized)
        ghost.setImageDrawable(null)
        ghost.setWillNotDraw(false)
        ghost.invalidate()
    }
    private val menu=host.column()
    private val slop=ViewConfiguration.get(host).scaledTouchSlop/2
    private var dragging=false
    private var pickupOffset=0f
    private var pickup:ValueAnimator?=null
    private val anchor get()=if(restore) grabY.coerceAtMost(34.dp.toFloat()) else grabY
    private fun followFinger() {
        ghost.translationY=fingerY-anchor+pickupOffset
    }
    private var lastX=0f
    private var lastY=0f
    private var target=from
    private var valid=true
    private val shift get()=scroll.scrollY-initialY
    private val fingerY get()=start.top+grabY+lastY

    init {
        deck?.pauseForPickup(true)
        // Long, expanded category lists can exceed both the screen and GPU texture limits.
        val previewHeight=if(vertical) minOf(source.height,(viewport.height()-156.dp).coerceAtLeast(60.dp)) else source.height
        val image=Bitmap.createBitmap(source.width.coerceAtLeast(1),previewHeight.coerceAtLeast(1),Bitmap.Config.ARGB_8888)
        source.isPressed=false
        source.draw(Canvas(image))
        source.alpha=0f
        shade.scaleType=ImageView.ScaleType.FIT_XY
        shade.setImageBitmap(backdrop(root))
        shade.foreground=android.graphics.drawable.ColorDrawable(0x73020710)
        layer.addView(shade,fill,fill)
        if(!vertical) ghost.background=shape(field,16,stroke)
        else ghost.pivotY=0f
        ghost.setImageBitmap(image)
        ghost.elevation=10.dp.toFloat()
        layer.addView(ghost,source.width,previewHeight)
        menu.background=shape(surface,20,stroke)
        menu.pad(6,6)
        menu.elevation=16.dp.toFloat()
        for(action in actions) {
            val tone=if(action.danger) coral else ink
            val line=menu.put(host.row().apply {
                minimumHeight=46.dp
                pad(12,9)
                tap { dismiss(); action.run() }
            })
            line.put(host.icon(action.icon,if(action.danger) coral else blue,21),21.dp,21.dp)
            line.put(host.label(action.text,16,tone,true),0,wrap,1f,left=12)
        }
        val width=minOf(236.dp,root.width-24.dp).coerceAtLeast(1)
        menu.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.UNSPECIFIED)
        val height=menu.measuredHeight
        val x=(start.centerX()-width/2).coerceIn(12.dp,(root.width-width-12.dp).coerceAtLeast(12.dp))
        val top=viewport.top+8.dp
        val bottom=viewport.bottom-8.dp
        val minTop=if(vertical) top+height+18.dp else top
        val tileTop=start.top.coerceIn(minTop,maxOf(minTop,bottom-previewHeight))
        val below=!vertical && (bottom-tileTop-start.height()>=height+10.dp || bottom-tileTop>tileTop-top)
        val room=if(below) bottom-tileTop-start.height() else tileTop-top
        val menuHeight=minOf(height,maxOf(64.dp,room-10.dp))
        val y=if(below) tileTop+start.height()+10.dp else tileTop-menuHeight-10.dp
        ghost.translationX=start.left.coerceIn(8.dp,maxOf(8.dp,root.width-source.width-8.dp)).toFloat()
        ghost.translationY=tileTop.toFloat()
        val popup=ScrollView(host).apply {
            isVerticalScrollBarEnabled=false
            elevation=14.dp.toFloat()
            addView(menu,fill,wrap)
        }
        layer.addView(popup,FrameLayout.LayoutParams(width,menuHeight).apply { leftMargin=x; topMargin=y })
        layer.setOnClickListener { dismiss() }
        screen.importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        root.addView(layer,fill,fill)
        ghost.animate().scaleX(1.035f).scaleY(1.035f).setDuration(125).start()
        popup.pivotY=if(below) 0f else menuHeight.toFloat()
        popup.scaleX=.96f
        popup.scaleY=.96f
        popup.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
        menu.getChildAt(0)?.requestFocus()
    }

    fun moveFinger(dx:Float,dy:Float) {
        if(views.size<2) return
        if(!dragging) {
            if(hypot(dx,dy)<=slop) return
            dragging=true
            beginFold()
            if(vertical) {
                // A tall card can be repositioned to fit the menu. Ease only
                // that displacement away, keeping touch deltas one-to-one.
                pickupOffset=ghost.translationY-(start.top+grabY-anchor)
                if(kotlin.math.abs(pickupOffset)>1f) {
                    pickup=pullAnimation(pickupOffset,0f) {
                        pickupOffset=it
                        followFinger()
                    }.apply { duration=150L; start() }
                }
            }
            (menu.parent as View).visibility=View.GONE
            shade.setImageDrawable(null)
            shade.visibility=View.GONE
            val zoom=if(vertical) 1.025f else 1.07f
            ghost.animate().scaleX(zoom).scaleY(zoom).translationZ(5.dp.toFloat()).setDuration(130).start()
        }
        lastX=dx
        lastY=dy
        ghost.translationX=start.left+if(vertical) 0f else dx
        followFinger()
        place()
        layer.removeCallbacks(edge)
        scheduleEdgeScroll()
    }

    private fun scheduleEdgeScroll() {
        if(!valid || slots.first().top==slots.last().top) return
        val direction=when {
            fingerY<viewport.top+46.dp && area.top-shift<viewport.top -> -1
            fingerY>viewport.bottom-46.dp && area.bottom-shift>viewport.bottom -> 1
            else -> return
        }
        if(scroll.canScrollVertically(direction)) layer.postOnAnimation(edge)
    }

    private val edge=object:Runnable {
        override fun run() {
            if(!dragging || host.tileFocus!==this@TileFocus) return
            val before=scroll.scrollY
            scroll.scrollBy(0,if(fingerY<viewport.top+46.dp) -6.dp else 6.dp)
            if(before!=scroll.scrollY) {
                place()
                scheduleEdgeScroll()
            }
        }
    }

    private fun place() {
        val x=(start.left+grabX+lastX).roundToInt()
        val y=fingerY.roundToInt()
        valid=viewport.contains(x,y) && area.contains(x,y+shift)
        val next=if(!valid) from else if(vertical) slots.indices.minBy { i ->
            val rect=slots[i]
            val top=rect.top+if(i>from) source.height-start.height() else 0
            val bottom=top+if(i==from) source.height else rect.height()
            maxOf(top-y-shift,y+shift-bottom,0)
        } else slots.indices.minBy { i ->
            hypot((slots[i].centerX()-x).toFloat(),(slots[i].centerY()-y-shift).toFloat())
        }
        ghost.alpha=if(valid) 1f else .62f
        if(next==target) return
        target=next
        for(i in views.indices) if(i!=from) {
            val dest=when {
                i in (from+1)..target -> i-1
                i in target until from -> i+1
                else -> i
            }
            // The moving gap is the height of the lifted card, not the height
            // of each differently sized neighbour.
            if(vertical) {
                slides[i]?.cancel()
                slides[i]=ValueAnimator.ofFloat(slide[i],(dest-i).toFloat()).apply {
                    duration=145
                    addUpdateListener {
                        slide[i]=it.animatedValue as Float
                        positionNeighbour(i)
                    }
                    start()
                }
            } else views[i].animate().translationX((slots[dest].left-slots[i].left).toFloat())
                .translationY((slots[dest].top-slots[i].top).toFloat()).setDuration(155).start()
        }
    }

    fun release(dx:Float,dy:Float) {
        if(!dragging && (!vertical || kotlin.math.abs(dy)<=slop)) return
        moveFinger(dx,dy)
        finishDrag(if(valid) target else from)
    }

    fun cancelDrag() {
        if(dragging && vertical) {
            valid=false
            lastX=-root.width*2f
            place()
            finishDrag(from)
        } else dismiss()
    }

    private fun finishDrag(destination:Int) {
        dragging=false
        layer.removeCallbacks(edge)
        if(destination!=from) save(from,destination)
        // A quick release still completes the fold before landing and reopening.
        val pending=folding
        if(pending!=null && pending.isRunning) {
            pending.addListener(object:AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation:Animator) {
                    if(host.tileFocus===this@TileFocus) land(destination)
                }
            })
        } else land(destination)
    }

    private fun land(destination:Int) {
        pickup?.cancel()
        ghost.animate().cancel()
        val landing=if(vertical && destination>from) slots[destination].bottom-start.height() else slots[destination].top
        ghost.animate().translationX(slots[destination].left.toFloat())
            .translationY((landing-shift).toFloat())
            .scaleX(1f).scaleY(1f).setDuration(145).withEndAction { dismiss() }.start()
    }

    fun dismiss() {
        if(host.tileFocus!==this) return
        host.tileFocus=null
        dragging=false
        layer.removeCallbacks(edge)
        source.parent?.requestDisallowInterceptTouchEvent(false)
        screen.importantForAccessibility=oldAccessibility
        ghost.animate().cancel()
        root.removeView(layer)
        pickup?.cancel()
        source.removeOnLayoutChangeListener(resized)
        slides.forEach { it?.cancel() }
        folding?.end()
        for(view in views) {
            view.animate().cancel()
            view.translationX=0f
            view.translationY=0f
            view.alpha=1f
        }
        onDrop?.invoke()
        if(restore) fold?.restoreAfterDrag()
        deck?.pauseForPickup(false)
    }
}
