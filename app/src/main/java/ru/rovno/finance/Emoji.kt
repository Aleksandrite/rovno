package ru.rovno.finance

import android.content.Context
import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ImageSpan
import android.util.LruCache

private val pictures = LruCache<String, Bitmap>(96)
private fun Context.applePicture(symbol: String): Bitmap? {
    if (symbol.isEmpty() || symbol.length > 32 || (symbol[0].code < 0x2000 && !symbol.endsWith('\u20e3'))) return null
    pictures.get(symbol)?.let { return it }
    val key = symbol.codePoints().toArray().filter { it != 0xfe0f }
        .joinToString("-") { it.toString(16).padStart(4,'0') }
    if (!key.matches(Regex("[a-f0-9-]+"))) return null
    return try {
        assets.open("apple/$key.png").use { BitmapFactory.decodeStream(it) }?.also { pictures.put(symbol,it) }
    } catch (_: java.io.IOException) { null }
}

internal fun Context.styledEmoji(value: CharSequence, size: Float, apple: Boolean = Appearance.apple): CharSequence {
    if (!apple || value.isEmpty() || (value[0].code < 0x2000 && !value.contains('\u20e3'))) return value
    val symbol = value.toString().substringBefore(' ')
    val image = applePicture(symbol) ?: return value
    val drawable = BitmapDrawable(resources,image).apply { setBounds(0,0,size.toInt(),size.toInt()) }
    return SpannableString(value).apply {
        setSpan(ImageSpan(drawable, ImageSpan.ALIGN_BOTTOM),0,symbol.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}

internal fun Context.drawEmoji(canvas: Canvas, symbol: String, x: Float, y: Float, paint: Paint) {
    val image = if (Appearance.apple) applePicture(symbol) else null
    if (image == null) {
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(symbol,x,y-(paint.ascent()+paint.descent())/2,paint)
    } else {
        val d = paint.textSize / 2
        canvas.drawBitmap(image,null,RectF(x-d,y-d,x+d,y+d),Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha=paint.alpha })
    }
}

// An assistant can use newer emoji inside a sentence on a phone with an older font.
internal fun android.widget.TextView.chatSymbols(message:String) {
    if(message.none { it.isHighSurrogate() || it.code>=0x2600 }) return
    val clusters=android.icu.text.BreakIterator.getCharacterInstance(russian)
    clusters.setText(message)
    var result:SpannableString?=null
    var start=clusters.first()
    var end=clusters.next()
    while(end!=android.icu.text.BreakIterator.DONE) {
        if(message[start].code>=0x2600) {
            val symbol=message.substring(start,end)
            if(Appearance.apple || !paint.hasGlyph(symbol)) {
                val bitmap=context.applePicture(symbol)
                if(bitmap!=null) {
                    val drawable=BitmapDrawable(resources,bitmap).apply {
                        setBounds(0,0,textSize.toInt(),textSize.toInt())
                    }
                    val spans=result ?: SpannableString(message).also { result=it }
                    spans.setSpan(ImageSpan(drawable,ImageSpan.ALIGN_BOTTOM),start,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
        }
        start=end
        end=clusters.next()
    }
    result?.let { text=it }
}
