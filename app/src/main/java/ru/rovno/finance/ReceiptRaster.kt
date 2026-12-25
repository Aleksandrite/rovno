package ru.rovno.finance

import kotlin.math.*

/** Local luminance and line geometry for a thermal printout on a contrasting surface. */
internal class ReceiptRaster(val w: Int, val h: Int, pixels: IntArray) {
    val gray = ByteArray(w * h)
    private val histogram = IntArray(256)
    init {
        for (i in gray.indices) {
            val p = pixels[i]
            val l = (77 * (p shr 16 and 255) + 150 * (p shr 8 and 255) + 29 * (p and 255)) shr 8
            gray[i] = l.toByte()
            histogram[l]++
        }
    }
    private fun luma(i: Int) = gray[i].toInt() and 255

    data class Box(val x: Int, val y: Int, val width: Int, val height: Int)
    val full = Box(0, 0, w, h)
    val paper: Box by lazy { findPaper() }

    // Estimate both edges independently on many scanlines to ignore text, shadows and wood grain.
    private fun findPaper(): Box {
        if (min(w,h) < 120) return full
        var bright = 255
        var tail = 0
        while (bright > 0 && tail < w*h/6) tail += histogram[bright--]
        val minLuma = (bright - 49).coerceIn(80, 190)
        val left = ArrayList<Int>()
        val right = ArrayList<Int>()
        val rows = ArrayList<Int>()
        val span = max(6, w / 40)
        val allowedGap = max(2, w / 20)
        for (y in 0 until h step max(1,h/240)) {
            var count = 0
            var start = -1
            var last = -1
            var best = 0
            var from = 0
            for (x in 0 until w) {
                val k = y*w+x
                if (luma(k) >= minLuma) count++
                if (x >= span && luma(k-span) >= minLuma) count--
                if (count < span * 0.62) continue
                val at = x-span/2
                if (start < 0 || last + allowedGap < at) start = at
                last = at
                if (last-start > best) { best = last-start; from = start }
            }
            if (best > w * 0.28) {
                rows.add(y)
                left.add(from)
                right.add(from+best)
            }
        }
        if (rows.size < 18 || rows.last()-rows.first()<h/4) return full
        left.sort()
        right.sort()
        val x0 = left[left.size/2]
        val x1 = right[right.size/2]
        if (x1-x0 < w/4 || (x1-x0 > w*0.91 && rows.last()-rows.first()>h*0.9)) return full
        val top = rows.first()
        val bottom = rows.last()
        val margin = (x1-x0)/65
        return Box(if (x0 < span) 0 else x0+margin, top, 
            (if (x1 > w-span) w else x1-margin) - (if (x0 < span) 0 else x0+margin), bottom-top+1)
    }

    // Integral image of the paper region. Local thresholding compensates for uneven light.
    private fun normalize(b: Box, radius: Int, offset: Int, contrast: Int): ByteArray {
        val stride = b.width + 1
        val sums = IntArray(stride * (b.height + 1))
        for (y in 0 until b.height) {
            var acc = 0
            for (x in 0 until b.width) {
                acc += luma((y+b.y)*w+x+b.x)
                sums[(y+1)*stride+x+1] = acc + sums[y*stride+x+1]
            }
        }
        val out = ByteArray(b.width*b.height)
        for (y in 0 until b.height) {
            val up = max(0,y-radius)
            val down = min(b.height,y+radius+1)
            for (x in 0 until b.width) {
                val a = max(x-radius,0)
                val c = min(x+radius+1,b.width)
                val sum = sums[down*stride+c] - sums[down*stride+a] - sums[up*stride+c] + sums[up*stride+a]
                val average = sum / ((down-up)*(c-a))
                val diff = luma((b.y+y)*w+b.x+x)-average
                out[y*b.width+x] = (128+(diff+offset)*contrast).coerceIn(0,255).toByte()
            }
        }
        return out
    }

    // Find the baseline slope with the sharpest peaks in horizontal ink density.
    private fun slope(b: Box, data: ByteArray): Double {
        val step = max(1, max(b.width,b.height)/720)
        val xs = IntArray(45000)
        val ys = IntArray(xs.size)
        var n = 0
        outer@ for (y in b.height/12 until b.height*3/4 step step) {
            for (x in b.width/25 until b.width*24/25 step step) {
                if ((data[y*b.width+x].toInt() and 255) > 95) continue
                xs[n] = x-b.width/2
                ys[n++] = y
                if (n == xs.size) break@outer
            }
        }
        if (n < 400) return 0.0
        val density = IntArray(b.height/step+b.width/step+5)
        var best = 0L
        var angle = 0.0
        for (tilt in -32..32) {
            density.fill(0)
            for (i in 0 until n) density[(ys[i]+b.width/2-xs[i]*tilt/256)/step]++
            var score = 0L
            for (i in 1 until density.size) score += density[i].toLong() * (density[i] + density[i-1])
            if (score > best) { best = score; angle = tilt/256.0 }
        }
        return angle
    }

    data class Raster(val width: Int, val height: Int, val pixels: IntArray)

    fun forText(stretch: Double = 1.48, offset: Int = 33, contrast: Int = 5): Raster {
        val b = paper
        val data = normalize(b, (b.width/35).coerceIn(9,65), offset, contrast)
        val tilt = slope(b, data)
        val scale = minOf(2.2, 1536.0/(b.width*stretch), 4200.0/b.height,
            sqrt(3800000.0/(b.width*b.height*stretch)))
        val width = max(1, (b.width*scale*stretch).roundToInt())
        val height = max(1, (b.height*scale).roundToInt())
        val output = IntArray((width+32)*(height+32)) { -1 }
        for (x in 0 until width) {
            val fx = x*b.width.toDouble()/width
            val dx = fx.toInt()
            val nx = min(dx+1,b.width-1)
            val t = ((fx-dx)*256).toInt()
            val shift = tilt*(fx-b.width/2)
            for (y in 0 until height) {
                val fy = y*b.height.toDouble()/height+shift
                if (fy < 0 || fy >= b.height-1) continue
                val row = fy.toInt()*b.width
                val u = ((fy-fy.toInt())*256).toInt()
                val a = (data[row+dx].toInt() and 255)*(256-t)+(data[row+nx].toInt() and 255)*t
                val d = (data[row+b.width+dx].toInt() and 255)*(256-t)+(data[row+b.width+nx].toInt() and 255)*t
                val lum = (a*(256-u)+d*u) shr 16
                output[(y+16)*(width+32)+x+16] = -0x1000000 or (lum*0x10101)
            }
        }
        return Raster(width+32,height+32,output)
    }

    fun forCode(b: Box, radius: Int, offset: Int): ByteArray = normalize(b, radius, offset, 8)
}
