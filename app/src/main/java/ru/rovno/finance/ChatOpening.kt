package ru.rovno.finance

import android.view.View

// The dashboard can build a saved conversation a few rows per frame. Never start
// delivery, advance the script, or commit timestamps before the actual tap.
internal class ChatOpening {
    private val work=ArrayDeque<()->Unit>()
    private var ready:(()->Unit)?=null
    private var recording=true

    fun row(action:()->Unit) {
        if(recording) work.addLast(action) else action()
    }
    fun onOpen(action:()->Unit) {
        if(recording) ready=action else action()
    }
    fun prepareFrame():Boolean {
        val deadline=System.nanoTime()+3_000_000L
        while(work.isNotEmpty() && System.nanoTime()<deadline) work.removeFirst()()
        return work.isNotEmpty()
    }
    fun onOpenSheet(show:()->Unit) {
        val finish=ready
        ready={ finish?.invoke(); show() }
    }
    fun open() {
        recording=false
        while(work.isNotEmpty()) work.removeFirst()()
        ready?.invoke()
        ready=null
    }
}

// One use, scoped to this particular panel and forecast. Discard if the user
// edited/deleted the chat, changed the mode or masked amounts since preparation.
internal class ChatLauncher(private val host:MainActivity,private val panel:View,
                            private val source:Forecast):View.OnAttachStateChangeListener,Runnable {
    private val period=source.period.budgetKey
    private val prefs=host.forecastPrefs
    private fun snapshot()=listOf("chat.$period","$period.times","group.$period","mode").map { prefs.getString(it,null) }
    private var saved:List<String?>?=null
    private var prepared:ChatOpening?=null
    init { panel.addOnAttachStateChangeListener(this) }

    override fun onViewAttachedToWindow(v:View)=schedule()
    override fun onViewDetachedFromWindow(v:View)=clear()

    private fun schedule() {
        if(panel.isAttachedToWindow && !host.privacy.hidden && prefs.contains("chat.$period")) {
            panel.removeCallbacks(this)
            panel.postDelayed(this,350L)
        }
    }
    private fun clear() {
        panel.removeCallbacks(this)
        prepared=null
        saved=null
    }
    override fun run() {
        if(!panel.isShown || host.privacy.hidden || host.access.blocking || host.isFinishing || host.isDestroyed) {
            clear()
            return
        }
        val chat=prepared
        if(chat==null) {
            if(host.access.sheets.isNotEmpty()) return
            saved=snapshot()
            val draft=BudgetDialogue(source).apply { restore(host) }
            if(!draft.opened) return
            prepared=host.prepareForecastChat(source,draft,::schedule)
        } else if(!chat.prepareFrame()) return
        panel.postOnAnimation(this)
    }
    fun open() {
        val chat=prepared?.takeIf { !host.privacy.hidden && saved==snapshot() }
        clear()
        if(chat!=null) chat.open() else host.forecastChat(source,::schedule)
    }
}
