package ru.rovno.finance

import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

internal data class ChatRowKey(val speaker:String,val text:String,val gap:Int,val anchor:String?,val editable:Boolean=false,val offer:String?=null)
internal class ChatRow(val key:ChatRowKey,val root:LinearLayout) {
    val stamps=mutableListOf<Pair<View,ChatStamp>>()
}

// A new answer normally only changes the tail. Reuse the matching prefix in place,
// rebuilding controls and their listeners even if their visible labels are identical.
internal class ChatRows(private val body:LinearLayout) {
    private var cursor=0
    private var retained=0
    fun begin(reuse:Boolean) {
        cursor=0
        retained=body.childCount
        if(!reuse) trim()
    }
    fun trim() {
        if(cursor<retained) body.removeViews(cursor,retained-cursor)
        retained=cursor
    }
    fun take(key:ChatRowKey):ChatRow? {
        if(cursor>=retained) return null
        val row=body.getChildAt(cursor).tag as? ChatRow
        if(row==null || row.key!=key || row.stamps.any { it.first.parent==null }) {
            trim()
            return null
        }
        cursor++
        return row
    }
    fun system(text:String,create:()->TextView):TextView {
        if(cursor<retained) {
            val label=body.getChildAt(cursor) as? TextView
            if(label!=null && label.text.toString()==text) {
                cursor++
                return label
            }
            trim()
        }
        return create()
    }
}
