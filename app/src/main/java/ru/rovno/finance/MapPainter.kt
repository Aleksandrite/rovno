package ru.rovno.finance

import android.graphics.*
import kotlin.math.*

internal val ocean = 0xff10263e.toInt()
internal val land = 0xff202c3e.toInt()

internal data class MapCamera(val center: World, val zoom: Double, val width: Int, val height: Int, val dp: Float) {
    val size = 256.0 * dp * 2.0.pow(zoom)
    fun x(w: World) = (width/2.0 + w.dx(center)*size).toFloat()
    fun y(w: World) = (height/2.0 + (w.y-center.y)*size).toFloat()
    val keys get() = tileKeys((floor(zoom).toInt()-1).coerceIn(0,DETAIL), center, width/2/size,height/2/size)
    fun pan(dx: Double, dy: Double): MapCamera {
        val x = center.x - dx/size
        return copy(center = World(x-floor(x), (center.y-dy/size).coerceIn(0.0,1.0)))
    }
    fun scale(delta: Double, x: Float = width/2f, y: Float = height/2f): MapCamera {
        val next = copy(zoom = (zoom+delta).coerceIn(2.0,20.0))
        val factor = 1-next.size/size
        return next.pan((x-width/2)*factor,(y-height/2)*factor)
    }
    fun fit(points: List<World>): MapCamera {
        val origin = points.firstOrNull() ?: return this
        val left = points.minOf { it.dx(origin) }
        val right = points.maxOf { it.dx(origin) }
        val top = points.minOf { it.y }
        val bottom = points.maxOf { it.y }
        val cx = origin.x+(left+right)/2
        val scale = min(max(width-186*dp,64*dp) / max(right-left,1e-8),
            max(height-160*dp,64*dp) / max(bottom-top,1e-8))
        return copy(center = World(cx-floor(cx),(top+bottom)/2), zoom = log2(scale/(256*dp)).coerceIn(2.0,17.4))
    }
}

/** Streets are rasterised on a worker. While dragging, transform just the last frame. */
internal class MapPainter(private val camera: MapCamera, private val tiles: List<VectorTile>) {
    private val dp = camera.dp
    private val z = camera.zoom
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND }
    private val path = Path()
    private val labels = mutableListOf<Text>()
    private data class Text(val title: String, val x: Float, val y: Float, val angle: Float,
                            val size: Int, val color: Int, val weight: Int)
    private val roads = 2.0.pow((z-15)*0.63).toFloat().coerceIn(0.45f,9f)*dp

    fun frame(): Bitmap {
        val image = Bitmap.createBitmap(camera.width,camera.height,Bitmap.Config.RGB_565)
        val canvas = Canvas(image)
        canvas.drawColor(land)
        for (tile in tiles) draw(canvas,tile)
        paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        paint.textAlign = Paint.Align.CENTER
        val used = ArrayList<RectF>()
        for (item in labels.sortedBy { it.weight }) {
            paint.textSize = item.size*dp
            val half = paint.measureText(item.title)/2 + 5*dp
            val angle = Math.toRadians(item.angle.toDouble())
            val rx = half*abs(cos(angle).toFloat())+6*dp
            val ry = half*abs(sin(angle).toFloat())+10*dp
            val box = RectF(item.x-rx,item.y-ry,item.x+rx,item.y+ry)
            if (used.any { RectF.intersects(box,it) }) continue
            used.add(box)
            canvas.save()
            canvas.rotate(item.angle,item.x,item.y)
            val baseline = item.y-(paint.ascent()+paint.descent())/2
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3*dp
            paint.color = tint(land,205)
            canvas.drawText(item.title,item.x,baseline,paint)
            paint.style = Paint.Style.FILL
            paint.color = item.color
            canvas.drawText(item.title,item.x,baseline,paint)
            canvas.restore()
        }
        return image
    }

    private fun draw(canvas: Canvas, tile: VectorTile) {
        val key = tile.key
        val n = (1 shl key.z).toDouble()
        val origin = World((key.x+0.5)/n,(key.y+0.5)/n)
        val side = (camera.size/n).toFloat()
        val left = camera.x(origin) - side/2
        val top = camera.y(origin) - side/2
        canvas.save()
        canvas.clipRect(left.roundToInt(),top.roundToInt(),(left+side).roundToInt(),(top+side).roundToInt())
        for (form in tile.forms.sortedBy { order[it.layer] ?: 0 }) {
            val kind = form.kind
            paint.style = if (form.area) Paint.Style.FILL else Paint.Style.STROKE
            paint.strokeWidth = dp
            paint.color = when (form.layer) {
                "park","landcover" -> if (kind == "grass") 0xff233e40.toInt() else 0xff1e3e3d.toInt()
                "landuse" -> when (kind) {
                    "forest","grass","pitch","cemetery","meadow","playground" -> 0xff223f3f.toInt()
                    "residential" -> 0xff253246.toInt()
                    "hospital","commercial","retail" -> 0xff323344.toInt()
                    else -> 0xff283246.toInt()
                }
                "water" -> ocean
                "waterway" -> { paint.strokeWidth = roads; ocean }
                "boundary" -> if (z < 10) 0xff47566e.toInt() else continue
                "building" -> if (z >= 15) 0xff38465b.toInt() else continue
                "transportation" -> when (kind) {
                    "motorway","trunk","primary","secondary" -> {
                        paint.strokeWidth = 4.5f*roads
                        0xff736653.toInt()
                    }
                    "tertiary","minor","street","residential" -> {
                        paint.strokeWidth = (if (kind == "tertiary") 3.8f else 2.8f)*roads
                        0xff506079.toInt()
                    }
                    "rail","transit" -> { paint.strokeWidth = dp*1.6f; 0xff5b5265.toInt() }
                    "service","path","track","pedestrian" -> {
                        if (z < 14) continue
                        paint.strokeWidth = if (kind == "service") 1.15f*roads else dp
                        0xff3d4d62.toInt()
                    }
                    else -> continue
                }
                else -> continue
            }
            path.rewind()
            path.fillType = Path.FillType.EVEN_ODD
            for (ring in form.rings) {
                path.moveTo(left+side*ring[0],top+side*ring[1])
                for (i in 2 until ring.size step 2) path.lineTo(left+side*ring[i],top+side*ring[i+1])
                if (form.area) path.close()
            }
            canvas.drawPath(path,paint)
        }
        canvas.restore()
        for (label in tile.labels) {
            val x = left+side*label.x
            val y = top+side*label.y
            if (x !in 0f..camera.width.toFloat() || y !in 0f..camera.height.toFloat()) continue
            val kind = label.kind
            val name = label.name
            val item = when (label.layer) {
                "place" -> {
                    if (z > 15 || (z > 12 && kind == "city")) continue
                    val major = kind == "city" || kind == "country"
                    Text(name,x,y,0f,if (major) 15 else 12,0xffd0dbf0.toInt(),if (major) 0 else 2)
                }
                "road" -> {
                    if (z < 12.5 || kind == "path" || kind == "service") continue
                    val road = name.replace("улица","ул.").replace("проспект","пр-т")
                    Text(road,x,y,label.degrees,if (z<16) 10 else 12,0xffbfcee5.toInt(),1)
                }
                "housenumber" -> if (z >= 17.4)
                    Text(name,x,y,0f,10,0xff97a8c0.toInt(),5) else continue
                "poi" -> {
                    if (z < 16 || (z < 18 && kind !in localShops) || name.length > 33) continue
                    // Keep the text above a pin placed on the actual POI.
                    Text(name,x,y-17*dp,0f,11,0xff9fcec6.toInt(),if (kind in localShops) 2 else 4)
                }
                else -> continue
            }
            labels.add(item)
        }
    }

    private companion object {
        val order = listOf("landuse","landcover","park","water","waterway","boundary","building","transportation")
            .withIndex().associate { it.value to it.index }
        val localShops = setOf("grocery","alcohol_shop","pharmacy","cafe","fast_food","restaurant")
    }
}
