package ru.rovno.finance

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.ceil

private val shortDate=DateTimeFormatter.ofPattern("d MMMM",russian)
private val fullDate=DateTimeFormatter.ofPattern("d MMMM yyyy",russian)
internal fun LocalDate.chatDay(today:LocalDate=LocalDate.now())=
    format(if(year==today.year) shortDate else fullDate)

internal class ChatStamp(host:MainActivity,val own:Boolean):TextView(host) {
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color=0xffd4efff.toInt()
        strokeWidth=1.45f*resources.displayMetrics.density
        strokeCap=Paint.Cap.ROUND
    }
    var ticks=if(own) 2 else 0
        set(value) {
            field=value
            describe()
            invalidate()
        }
    fun display(time:String) {
        if(text.toString()==time) return
        text=time
        describe()
    }
    private fun describe() {
        contentDescription=when(ticks) {
            2 -> "$text · Прочитано"
            1 -> "$text · Отправлено"
            else -> text
        }
    }
    init {
        textSize=11f
        financeFont(570)
        includeFontPadding=false
        setTextColor(if(own) 0xffd7e4ff.toInt() else 0xffa5abbb.toInt())
        setPadding(0,0,if(own) 22.dp else 0,0)
    }
    override fun onDraw(canvas:Canvas) {
        super.onDraw(canvas)
        if(ticks==0) return
        val scale=resources.displayMetrics.density
        val x=width-17*scale
        val y=height*.55f
        fun line(a:Float,b:Float,c:Float,d:Float)=canvas.drawLine(x+a*scale,y+b*scale,x+c*scale,y+d*scale,pen)
        line(1f,0f,4f,3f)
        line(4f,3f,11f,-4f)
        if(ticks==2) {
            line(7.5f,1.8f,9f,3.2f)
            line(9f,3.2f,16f,-4f)
        }
    }
}

// Use the free space on the last line. If the time won't fit, reserve a line under it.
internal class TimedText(private val label:TextView,private val stamp:ChatStamp):FrameLayout(label.context) {
    init {
        addView(label,wrap,wrap)
        addView(stamp,FrameLayout.LayoutParams(wrap,wrap,Gravity.BOTTOM or Gravity.END))
    }
    override fun onMeasure(w:Int,h:Int) {
        super.onMeasure(w,h)
        val lines=label.layout ?: return
        val right=if(lines.lineCount==0) 0 else ceil(lines.getLineRight(lines.lineCount-1)).toInt()
        val needed=right+8.dp+stamp.measuredWidth
        val width=resolveSize(maxOf(measuredWidth,needed),w)
        val height=if(width>=needed) measuredHeight else label.measuredHeight+stamp.measuredHeight+1.dp
        setMeasuredDimension(width,resolveSize(height,h))
    }
}

/** Times belong to a turn and its lines, independent of formatting and hidden amounts.
 * Only commit messages actually reached by the delivery queue. */
internal class ChatTimeline(private val host:MainActivity,private val sheet:Sheet,period:String,
                            private val now:()->Long=System::currentTimeMillis) {
    private val key="$period.times"
    private val times=runCatching { JSONObject(host.forecastPrefs.getString(key,"{}")!!) }.getOrDefault(JSONObject())
    private val body=sheet.body
    private val scroll=body.parent as ScrollView
    private val zone=ZoneId.systemDefault()
    private class Entry(val key:String,val row:View,val bubble:View,val stamp:ChatStamp,var sentAt:Long) {
        var day:LocalDate?=null
    }
    private val entries=mutableListOf<Entry>()
    private val separators=mutableListOf<View>()
    private val counters=mutableMapOf<String,Int>()
    private var round=0
    private var committed=0
    private val dateChip=pill("").apply { visibility=View.GONE }
    private val hide=Runnable {
        dateChip.animate().alpha(0f).setDuration(150).withEndAction { dateChip.visibility=View.GONE }.start()
    }
    init {
        (scroll.parent as FrameLayout).addView(dateChip,FrameLayout.LayoutParams(wrap,wrap,Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            .apply { topMargin=7.dp })
        sheet.onHistoryScroll=::showDay
    }
    private fun pill(value:String)=host.label(value,12,0xffc1c5d5.toInt(),false,Gravity.CENTER).financeFont(625).apply {
        background=shape(0xf521232e.toInt(),18,0x0bffffff)
        pad(12,4)
    }
    private val bounds=Rect()
    private fun showDay() {
        // Find the topmost visible bubble, including the second line of a grouped reply.
        var left=0
        var right=committed
        while(left<right) {
            val mid=(left+right)/2
            val bubble=entries[mid].bubble
            bounds.set(0,0,bubble.width,bubble.height)
            body.offsetDescendantRectToMyCoords(bubble,bounds)
            if(bounds.bottom<=scroll.scrollY) left=mid+1 else right=mid
        }
        val day=entries.getOrNull(left.coerceAtMost(committed-1))?.day ?: return
        dateChip.removeCallbacks(hide)
        dateChip.animate().cancel()
        dateChip.text=day.chatDay()
        dateChip.alpha=1f
        dateChip.visibility=View.VISIBLE
        dateChip.postDelayed(hide,950)
    }
    fun reset(clear:Boolean=false) {
        dateChip.removeCallbacks(hide)
        dateChip.animate().cancel()
        dateChip.visibility=View.GONE
        for(view in separators) (view.parent as? LinearLayout)?.removeView(view)
        separators.clear()
        entries.clear()
        committed=0
        if(clear) {
            times.keys().asSequence().toList().forEach(times::remove)
            host.forecastPrefs.edit().remove(key).apply()
        }
    }
    fun section(index:Int) {
        round=index
        counters.clear()
    }
    fun stamp(row:View,bubble:View,role:String,sentAt:Long=0L,existing:ChatStamp?=null):ChatStamp {
        val n=counters.getOrDefault(role,0)
        counters[role]=n+1
        val stamp=existing ?: ChatStamp(host,role=="user")
        val entry=Entry("$round.$role.$n",row,bubble,stamp,sentAt)
        // Format previously committed times alongside the prebuilt bubbles.
        val known=times.optLong(entry.key)
        if(known>0) entry.showTime(known)
        entries.add(entry)
        return stamp
    }

    val size get()=entries.size

    // Victory messages run on the clock of the saved choice, even across a
    // process restart. The group tip has no deadline until the chat is visible.
    fun reactionTimes(first:Int,tip:Int,pickedAt:Long):List<Long> {
        val start=pickedAt.coerceIn(0L,now())
        return (first until size).map { index ->
            val entry=entries[index]
            if(index<tip) {
                entry.sentAt=start+360L+Chat.typingMs+(index-first)*(Chat.typingMs+Chat.pauseMs)
            }
            times.optLong(entry.key,entry.sentAt)
        }
    }

    fun finish() {
        val keys=entries.mapTo(hashSetOf()) { it.key }
        // Privacy mode can hide whole helper messages without deleting the turn.
        val obsolete=times.keys().asSequence().filterNot(keys::contains)
            .filter { !host.privacy.hidden || it.contains(".user.") }.toList()
        obsolete.forEach(times::remove)
        reveal(obsolete.isNotEmpty())
    }

    private fun Entry.showTime(millis:Long):LocalDate {
        val local=Instant.ofEpochMilli(millis).atZone(zone)
        stamp.display(local.format(clockFormat))
        return local.toLocalDate().also { day=it }
    }

    fun reveal(force:Boolean=false) {
        var dirty=force
        while(committed<entries.size) {
            val entry=entries[committed]
            if(entry.row.parent!==body || entry.bubble.parent==null) break
            val day=entry.day ?: run {
                val millis=entry.sentAt.takeIf { it>0 } ?: now()
                times.put(entry.key,millis)
                dirty=true
                entry.showTime(millis)
            }
            val prev=entries.getOrNull(committed-1)
            if(prev!=null && prev.day!=day) {
                val nested=prev.row===entry.row
                val before=if(nested) entry.bubble else entry.row
                val parent=before.parent as LinearLayout
                parent.addView(pill(day.chatDay()).also { separators.add(it) },parent.indexOfChild(before),
                    LinearLayout.LayoutParams(wrap,wrap).apply {
                        gravity=Gravity.CENTER_HORIZONTAL
                        if(nested) leftMargin=-21.dp
                        topMargin=10.dp
                        bottomMargin=7.dp
                    })
            }
            committed++
        }
        if(dirty) host.forecastPrefs.edit().putString(key,times.toString()).apply()
    }
    fun lastReply()=entries.getOrNull(committed-1)?.stamp?.takeIf { it.own }
}
