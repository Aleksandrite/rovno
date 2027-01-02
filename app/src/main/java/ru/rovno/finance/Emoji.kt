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

// Chat artwork is optional in source builds. Missing images retain their Unicode text.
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
            context.applePicture(symbol)?.let { bitmap ->
                val drawable=BitmapDrawable(resources,bitmap).apply {
                    setBounds(0,0,textSize.toInt(),textSize.toInt())
                }
                val spans=result ?: SpannableString(message).also { result=it }
                spans.setSpan(ImageSpan(drawable,ImageSpan.ALIGN_BOTTOM),start,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        start=end
        end=clusters.next()
    }
    result?.let { text=it }
}
