package ru.rovno.finance

import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout

internal class PickerTone(val name: String, val letter: Int, val start: Int, val end: Int) {
    fun panel(radius: Int) = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(start, end)).apply {
        cornerRadius = radius.dp.toFloat()
        setStroke(1.dp, 0x28ffffff)
    }
}

// IDs are persisted independently of bank names and list positions.
private val tones = listOf(
    PickerTone("Серый", ink, 0xff616281.toInt(), 0xff36374e.toInt()),
    PickerTone("Чёрный", 0xff12131b.toInt(), 0xff393a45.toInt(), 0xff101117.toInt()),
    PickerTone("Синий", 0xff93b5ff.toInt(), 0xff5979d1.toInt(), 0xff283866.toInt()),
    PickerTone("Зелёный", FinanceStyle.mint, 0xff288f76.toInt(), 0xff255664.toInt()),
    PickerTone("Коричневый", 0xffefbf8d.toInt(), 0xff976c49.toInt(), 0xff543e36.toInt()),
    PickerTone("Красный", 0xffff929d.toInt(), 0xffa14653.toInt(), 0xff513348.toInt()),
    PickerTone("Фиолетовый", 0xffcd9aff.toInt(), 0xffa567ee.toInt(), 0xff6537ac.toInt())
)
internal fun pickerTone(id: Int) = tones.getOrElse(id) { tones.first() }

internal fun MainActivity.palette(body: LinearLayout, title: String, initial: Int, letters: Boolean = false, select: (Int) -> Unit) {
    body.put(label(title, 14, FinanceStyle.secondary).financeFont(), top = 14)
    val ids = tones.indices.filterNot { letters && it == 1 }
    val strip = row()
    val scroll = body.put(HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(strip, wrap, wrap)
    }, top = 4)
    var selected = initial
    fun highlight() {
        ids.forEachIndexed { index, id ->
            val button = strip.getChildAt(index) as android.widget.ImageView
            button.isSelected = id == selected
            button.setImageResource(if (button.isSelected) R.drawable.ic_done else 0)
            button.foreground = if (button.isSelected)
                InsetDrawable(shape(0, 30, FinanceStyle.accent), 1.dp) else null
        }
    }
    fun fadeEdges() {
        for (index in ids.indices) {
            val button = strip.getChildAt(index)
            val visible = minOf(button.right, scroll.scrollX + scroll.width) - maxOf(button.left, scroll.scrollX)
            button.alpha = if (visible < button.width * .8f) .6f else 1f
        }
    }
    ids.forEach { id ->
        val tone = tones[id]
        strip.put(icon(R.drawable.ic_done, ink, 18, 48, description = tone.name).apply {
            background = InsetDrawable(tone.panel(28), 6.dp)
            pad(15)
            setOnClickListener {
                selected = id
                highlight()
                select(id)
                scroll.smoothScrollTo((left + width / 2 - scroll.width / 2).coerceAtLeast(0), 0)
            }
        }, 48.dp, 48.dp)
    }
    highlight()
    scroll.setOnScrollChangeListener { _, _, _, _, _ -> fadeEdges() }
    scroll.addOnLayoutChangeListener { _, l, _, r, _, oldL, _, oldR, _ ->
        if (r-l != oldR-oldL && r>l) {
            // Show half of the last swatch to hint at horizontal scrolling.
            val slots = ids.size - .5f
            val size = minOf(48.dp, ((r-l)/slots).toInt())
            for (i in ids.indices) {
                val child = strip.getChildAt(i)
                val params = child.layoutParams as LinearLayout.LayoutParams
                params.width = size
                params.height = size
                params.leftMargin = if (i == 0) 0 else ((r-l-size*slots)/ids.lastIndex).toInt()
                child.layoutParams = params
                val inset = (size - 18.dp).coerceAtLeast(0) / 2
                child.setPadding(inset, inset, inset, inset)
            }
            scroll.post {
                if (selected == tones.lastIndex) scroll.scrollTo(strip.width, 0)
                fadeEdges()
            }
        }
    }
    strip.addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> fadeEdges() }
}

internal fun MainActivity.choice(parent: LinearLayout, title: String, selected: Boolean,
                                symbol: View, hint: String? = null, edit: (() -> Unit)? = null, pick: () -> Unit) {
    if (parent.childCount > 0) parent.divider().setBackgroundColor(FinanceStyle.border)
    val line = parent.put(row().apply {
        minimumHeight = 62.dp
        setPadding(12.dp, 4.dp, 5.dp, 4.dp)
        if (selected) setBackgroundColor(0x16b4bdff)
        tap(pick)
    })
    line.put(symbol, wrap, wrap)
    val texts = line.put(column(), 0, wrap, 1f, left = 10)
    texts.put(label(title, 15, if (selected) FinanceStyle.accent else ink).financeFont(630))
    if (hint != null) texts.put(label(hint, 12, FinanceStyle.secondary).financeFont(550))
    if (selected) line.put(icon(R.drawable.ic_done, FinanceStyle.accent, 20, 28), 28.dp, 28.dp)
    if (edit != null) line.put(icon(R.drawable.ic_edit, FinanceStyle.secondary, 18, 46,
        description = "Изменить $title"), 46.dp, 46.dp).tap(edit)
}

internal fun MainActivity.choiceGroup(body: LinearLayout) = body.put(column().apply {
    background = shape(0x09ffffff, 19, FinanceStyle.border)
    clipToOutline = true
}, top = 14)

internal fun MainActivity.deleteOption(body: LinearLayout, title: String, click: () -> Unit) {
    body.put(row().apply {
        gravity = Gravity.CENTER
        minimumHeight = 48.dp
        put(icon(R.drawable.ic_delete, FinanceStyle.peach, 19), 19.dp, 19.dp)
        put(label(title, 15, FinanceStyle.peach).financeFont(650), wrap, left = 8)
        tap(click)
    }, top = 12)
}
