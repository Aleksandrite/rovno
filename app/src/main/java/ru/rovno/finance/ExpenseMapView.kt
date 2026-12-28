package ru.rovno.finance

import android.annotation.SuppressLint
import android.graphics.*
import android.view.*
import java.math.BigDecimal
import java.util.concurrent.Executors
import kotlin.math.*

// Constructed only from mapPanel with an explicit data set, never inflated from XML.
@SuppressLint("ViewConstructor")
internal class ExpenseMapView(
    private val host: MainActivity,
    private val points: List<ExpensePoint>,
    private val categories: Map<Long, Category>,
    private val editing: Boolean,
    private val onPick: (List<ExpensePoint>) -> Unit
) : View(host) {
    private val dp = resources.displayMetrics.density
    private val inkPen = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium",Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private var frame: Pair<MapCamera,Bitmap>? = null
    private val destination = RectF()
    private val badge = RectF()
    private var tapped: List<ExpensePoint>? = null
    private val render = Executors.newSingleThreadExecutor()
    private var revision = 0
    private val loaded = mutableMapOf<TileKey,VectorTile>()
    private val failed = mutableSetOf<TileKey>()
    private var camera = MapCamera(points.first().location.pin.project(),17.8,0,0,dp)
    private var pins = points.map { it.location.pin.project() }
    private val nearby = points.map { it.location.searchArea(it.sub) }
    private val icons = mutableMapOf<Int,android.graphics.drawable.Drawable>()
    private var changed = false
    val hasFrame get() = frame != null
    val center get() = camera.center.point()
    var onStatus: (String) -> Unit = {}
    var onMove: (MapPoint) -> Unit = {}
    private val refresh = Runnable { requestTiles() }
    private val paintFrame = Runnable { drawFrame() }

    private val scale = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val factor=detector.scaleFactor
            if (factor.isFinite() && factor > 0) setCamera(camera.scale(log2(factor.toDouble()),detector.focusX,detector.focusY))
            return true
        }
    })
    private val gestures = GestureDetector(context,object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onScroll(e1: MotionEvent?,e2: MotionEvent,distanceX: Float,distanceY: Float): Boolean {
            if (!scale.isInProgress && e2.pointerCount == 1) setCamera(camera.pan(-distanceX.toDouble(),-distanceY.toDouble()))
            return true
        }
        override fun onDoubleTap(e: MotionEvent): Boolean {
            setCamera(camera.scale(1.0,e.x,e.y))
            return true
        }
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (!isAttachedToWindow) return false
            if (editing) setCamera(camera.pan(width/2.0-e.x,height/2.0-e.y))
            else targets.lastOrNull { it.box.contains(e.x,e.y) }?.let {
                tapped = it.items
                performClick()
            }
            return true
        }
    })

    init {
        contentDescription = if (editing) "Положение метки" else "Расходы на карте"
        // Keyboard and TalkBack clicks have no touch coordinates. Offer the list of purchases.
        if (!editing) setOnClickListener {
            val selection = tapped ?: points
            tapped = null
            onPick(selection)
        }
        setBackgroundColor(land)
    }
    // GestureDetector calls performClick above after ruling out double-tap zoom.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(event.actionMasked != MotionEvent.ACTION_UP &&
            event.actionMasked != MotionEvent.ACTION_CANCEL)
        scale.onTouchEvent(event)
        gestures.onTouchEvent(event)
        return true
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        camera = camera.copy(width=w,height=h)
        fit()
    }
    override fun onDetachedFromWindow() {
        host.tiles.cancel(this)
        removeCallbacks(refresh)
        removeCallbacks(paintFrame)
        render.shutdownNow()
        super.onDetachedFromWindow()
    }

    private fun setCamera(to: MapCamera, manual: Boolean = true) {
        camera = to
        if (!editing) cluster()
        changed = manual
        onMove(center)
        invalidate()
        removeCallbacks(refresh)
        postDelayed(refresh,if (manual) 95L else 0L)
    }

    fun zoom(delta: Double) = setCamera(camera.scale(delta))
    fun fit() {
        if (editing) setCamera(camera.copy(center=pins.first(),zoom=18.0),false)
        else setCamera(camera.fit(pins).pan(-22.0*dp,0.0),false)
    }
    fun retry() { failed.clear(); requestTiles() }

    private fun requestTiles() {
        if (!isAttachedToWindow || width == 0 || height == 0) return
        val visible = camera.keys
        val keys = visible.toMutableSet()
        // Resolve detailed positions locally at street scale. A country view should
        // never download one neighbourhood per transaction.
        if (camera.zoom >= 14) {
            for ((i,pin) in pins.withIndex()) {
                if (camera.x(pin) in -80*dp..width+80*dp && camera.y(pin) in -80*dp..height+80*dp)
                    keys.addAll(nearby[i])
            }
        }
        host.tiles.cancel(this, keys)
        loaded.keys.retainAll(keys)
        failed.retainAll(keys)
        if (!loaded.keys.containsAll(visible)) onStatus("Загрузка карты…")
        for (key in keys) if (key !in loaded && key !in failed) {
            host.tiles.request(key,this) { tile ->
                if (tile != null) loaded[key]=tile else failed.add(key)
                schedule()
            }
        }
        schedule()
    }

    private fun schedule() {
        removeCallbacks(paintFrame)
        postDelayed(paintFrame,35)
    }

    private fun drawFrame() {
        if (!isAttachedToWindow || render.isShutdown) return
        val current = camera
        val visible = current.keys
        val background = visible.mapNotNull { loaded[it] }
        val snapshot = loaded.toMap()
        val previous = pins
        val token = ++revision
        val missing = visible.any { it in failed }
        val done = visible.all { it in loaded || it in failed }
        if (done && missing) onStatus("Карта загружена не полностью · Повторить")
        render.execute {
            val corrected = points.mapIndexed { i,p ->
                val area = nearby[i]
                if (area.isEmpty() || !snapshot.keys.containsAll(area)) previous[i]
                else (p.location.matchShop(p.sub,area.asSequence().flatMap { snapshot.getValue(it).shops.asSequence() })
                    ?.position ?: p.location.pin).project()
            }
            val bitmap = if (background.isEmpty()) null else MapPainter(current,background).frame()
            post {
                if (!isAttachedToWindow || revision != token || current != camera) return@post
                pins = corrected
                if (!editing) cluster()
                if (bitmap != null) frame = current to bitmap
                if (editing && !changed && corrected.first() != current.center) {
                    setCamera(current.copy(center=corrected.first()),false)
                }
                if (!missing && done) onStatus("")
                invalidate()
            }
        }
    }

    internal class Target(val x: Float,val y: Float,val box: RectF,val items: MutableList<ExpensePoint>) {
        var sum = BigDecimal.ZERO
    }
    internal val targets = mutableListOf<Target>()
    private fun cluster() {
        targets.clear()
        points.forEachIndexed { i, expense ->
            val x = camera.x(pins[i])
            val y = camera.y(pins[i])
            if (x !in 0f..width.toFloat() || y !in 0f..height.toFloat()) return@forEachIndexed
            val group = targets.firstOrNull { abs(it.x-x) < 109*dp && abs(it.y-y) < 49*dp }
                ?: Target(x,y,RectF(),mutableListOf()).also { targets.add(it) }
            group.items.add(expense)
            group.sum += expense.amount
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        frame?.let { (old,image) ->
            val w = (old.width * camera.size / old.size / 2).toFloat()
            val h = (old.height * camera.size / old.size / 2).toFloat()
            val x = camera.x(old.center)
            val y = camera.y(old.center)
            destination.set(x-w,y-h,x+w,y+h)
            canvas.drawBitmap(image,null,destination,inkPen)
        }
        if (editing) {
            val x = width/2f
            val y = height/2f
            val raw = points.first().location.original.project()
            inkPen.color = tint(blue,50)
            val radius = (points.first().location.accuracyMeters * camera.size /
                (40_000_000 * cos(Math.toRadians(center.lat)))).toFloat().coerceIn(3*dp,width.toFloat())
            canvas.drawCircle(camera.x(raw),camera.y(raw),radius,inkPen)
            inkPen.color = surface
            canvas.drawCircle(x,y,10*dp,inkPen)
            inkPen.color = green
            canvas.drawCircle(x,y,8*dp,inkPen)
            inkPen.color = surface
            canvas.drawCircle(x,y,3*dp,inkPen)
        } else {
            for (target in targets) drawMarker(canvas,target)
        }
    }

    private fun drawMarker(canvas: Canvas, target: Target) {
        val x=target.x
        val y=target.y
        val multi=target.items.size>1
        val expense=target.items.first()
        val category=categories.getValue(expense.categoryId)
        val amount=target.sum.rubles()
        inkPen.textSize=13*dp
        inkPen.color=if (multi) green else if(darkTheme) 0xffbdd6ff.toInt() else blue
        val w = min(136*dp,inkPen.measureText(amount)+42*dp)
        val left = (x-w/2).coerceIn(1f, max(1f,width-w-1))
        val top = if (y>48*dp) y-46*dp else y+10*dp
        badge.set(left,top,left+w,top+34*dp)
        target.box.set(left,min(y-8*dp,top),left+w,max(y+8*dp,badge.bottom))
        inkPen.strokeWidth=2*dp
        canvas.drawLine(x,y,badge.centerX(),badge.centerY(),inkPen)
        canvas.drawCircle(x,y,5*dp,inkPen)
        val color=inkPen.color
        inkPen.color=surface
        canvas.drawCircle(x,y,2*dp,inkPen)
        canvas.drawRoundRect(badge,17*dp,17*dp,inkPen)
        inkPen.style=Paint.Style.STROKE
        inkPen.color=color
        inkPen.strokeWidth=1.5f*dp
        canvas.drawRoundRect(badge,17*dp,17*dp,inkPen)
        inkPen.style=Paint.Style.FILL
        val cx=left+17*dp
        val cy=badge.centerY()
        val logo=category.storeLogo(expense.sub,host.preferences.storeIcons)
        if (multi) {
            canvas.drawCircle(cx,cy,11*dp,inkPen)
            inkPen.color=surface
            inkPen.textSize=if(target.items.size>99) 9*dp else 12*dp
            canvas.drawText(if(target.items.size>99) "99+" else target.items.size.toString(),cx,cy-(inkPen.ascent()+inkPen.descent())/2,inkPen)
        } else if (logo!=null) {
            val icon=icons.getOrPut(logo) { requireNotNull(context.getDrawable(logo)) }
            icon.setBounds((cx-11*dp).roundToInt(),(cy-11*dp).roundToInt(),(cx+11*dp).roundToInt(),(cy+11*dp).roundToInt())
            icon.draw(canvas)
        } else {
            inkPen.textSize=16*dp
            context.drawEmoji(canvas,category.icon,cx,cy,inkPen)
        }
        inkPen.textSize=13*dp
        if (inkPen.measureText(amount) > w-42*dp) inkPen.textSize *= (w-42*dp)/inkPen.measureText(amount)
        inkPen.color=ink
        canvas.drawText(amount,badge.centerX()+11*dp,cy-(inkPen.ascent()+inkPen.descent())/2,inkPen)
    }
}
