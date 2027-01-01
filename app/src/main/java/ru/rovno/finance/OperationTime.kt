package ru.rovno.finance

import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import android.widget.AbsListView.OnScrollListener
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

private val firstDay = LocalDate.of(1000, 1, 1)
private val dateText = DateTimeFormatter.ofPattern("d MMM yyyy", russian)
private val summaryText = DateTimeFormatter.ofPattern("d MMM yyyy 'в' HH:mm", russian)

internal class TimeWheel(host: MainActivity, initial: Int, private val totalRows: Int, size: Int,
                        val display: (Int) -> String) : ListView(host) {
    private val step = 52.dp
    var index = initial
        private set
    var changed: () -> Unit = {}

    init {
        divider = null
        dividerHeight = 0
        isVerticalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        // Two spacer rows at each end let the first and last values reach the centre.
        setPadding(0, 0, 0, 0)
        adapter = object : BaseAdapter() {
            override fun getCount() = totalRows + 4
            override fun getItem(position: Int) = if (position - 2 in 0 until totalRows) display(position - 2) else ""
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val label = convertView as? TextView ?: host.label("", size, align = Gravity.CENTER)
                    .financeFont(630).apply { layoutParams = AbsListView.LayoutParams(fill, step) }
                label.text = getItem(position)
                return label
            }
        }
        setSelectionFromTop(initial, 0)
        setOnItemClickListener { _, view, position, _ ->
            if (position - 2 in 0 until totalRows) smoothScrollBy(view.top - 2 * step, 180)
        }
        setOnScrollListener(object : OnScrollListener {
            override fun onScroll(view: AbsListView, first: Int, visible: Int, total: Int) {
                updateCenter()
            }
            override fun onScrollStateChanged(view: AbsListView, state: Int) {
                if (state == OnScrollListener.SCROLL_STATE_IDLE && childCount > 0) {
                    updateCenter()
                    if (getChildAt(0).top != 0) setSelectionFromTop(index, 0)
                }
            }
        })
    }

    override fun layoutChildren() {
        super.layoutChildren()
        updateCenter()
    }

    private fun updateCenter() {
        if (childCount == 0) return
        val next = (firstVisiblePosition - (getChildAt(0).top / step.toFloat()).roundToInt())
            .coerceIn(0, totalRows - 1)
        if (next != index) {
            index = next
            changed()
        }
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val distance = abs(child.top - 2 * step) / step.toFloat()
            child.alpha = (1f - .42f * distance).coerceIn(0f, 1f)
            child.scaleX = 1f - .06f * distance
            child.scaleY = 1f - .15f * distance
        }
    }

    override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
        if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) parent.requestDisallowInterceptTouchEvent(true)
        return super.onTouchEvent(event)
    }
}

internal fun MainActivity.operationTime(initial: LocalDateTime, done: (LocalDateTime) -> Unit) {
    val sheet = Sheet(this, "Дата и время", finance = true)
    sheet.pullByHeaderOnly = true
    val line = wheelRow(sheet)
    val day = line.put(TimeWheel(this, (initial.toLocalDate().toEpochDay() - firstDay.toEpochDay()).toInt(),
        (LocalDate.of(9999,12,31).toEpochDay() - firstDay.toEpochDay()).toInt()+1,
        if (compactEntry) 16 else 20) { firstDay.plusDays(it.toLong()).format(dateText) }, 0, fill, 2.3f)
    val hours = line.put(TimeWheel(this, initial.hour, 24, 23) { it.toString().padStart(2,'0') }, 0, fill, 1f)
    val minutes = line.put(TimeWheel(this, initial.minute, 60, 23) { it.toString().padStart(2,'0') }, 0, fill, 1f)
    fun value() = firstDay.plusDays(day.index.toLong()).atTime(hours.index, minutes.index)
    fun caption() = "Выбрать " + value().format(summaryText)
    val apply = sheet.financeAction(caption()) {
        val time = value()
        sheet.close()
        done(time)
    }
    for (wheel in listOf(day, hours, minutes)) wheel.changed = { apply.text = caption() }
    sheet.show()
}

internal fun MainActivity.wheelRow(sheet: Sheet) =
    sheet.body.put(object : LinearLayout(this) {
        private val paint = Paint().apply { color = tint(FinanceStyle.accent, 185); strokeWidth = 1.dp.toFloat() }
        init { setWillNotDraw(false) }
        override fun onDraw(canvas: Canvas) {
            for (y in listOf(104.dp, 156.dp)) canvas.drawLine(0f, y.toFloat(), width.toFloat(), y.toFloat(), paint)
        }
    }, fill, 260.dp, top = 14)
