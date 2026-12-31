package ru.rovno.finance

import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.widget.ImageView
import android.widget.TextView

internal fun Context.bankIcon(size: Int = 28, default: Boolean = false) =
    icon(R.drawable.ic_card, if (default) green else blue, 22, size, if (size > 30) field else 0)

internal fun String.key() = lowercase(russian).replace('ё','е').filter { it.isLetterOrDigit() }
private val dining = setOf("кофеирестораны","кафеирестораны","рестораныикафе","кафе","кофе","рестораны","ресторан","кофейниирестораны","каферестораны","коферестораны")
internal fun String.isDiningName() = key() in dining
internal fun Category.isDining() = kind == Kind.EXPENSE && name.isDiningName()
private val shopCategories = setOf("магазин", "магазины", "продукты", "покупки", "покупка", "супермаркет", "продуктыпитания")
internal fun String.isMarketName() = key() in setOf("маркетплейсы","маркетплейс","marketplace","marketplaces")
internal fun Category.isStore() = kind == Kind.EXPENSE && (shopping || name.key() in shopCategories || name.isMarketName())
internal fun Category.isMobile() = kind == Kind.EXPENSE &&
    name.key() in setOf("связь", "мобильнаясвязь", "сотоваясвязь")

// Old editors sometimes materialized a whole built-in list when adding one item.
// Hide only intact ordered blocks. Preserve isolated names and the edited transaction.
private val oldShops = "Красное & Белое|Пятёрочка|Магнит|Перекрёсток|Лента|ВкусВилл|Ашан|Дикси|Чижик|Бристоль|Самокат|Яндекс Лавка|METRO".split('|')
private val oldDining = "Rostic’s|Burger King|Вкусно — и точка|Яблонька".split('|')
private val oldOperators = "МТС|Билайн|МегаФон|T2|Yota|Т-Мобайл|СберМобайл|Ростелеком|Газпромбанк Мобайл|ВТБ Мобайл|Мотив|Волна|Миранда".split('|')

internal fun Category.withoutLegacySuggestions():Category {
    val names=subcategories.toMutableList()
    fun omitBlock(block:List<String>) {
        val start=java.util.Collections.indexOfSubList(names,block)
        if(start>=0) names.subList(start,start+block.size).clear()
    }
    when {
        isMobile() -> omitBlock(oldOperators)
        isDining() -> {
            omitBlock(oldDining+listOf("Додо Пицца","Яндекс Еда"))
            omitBlock(oldDining)
        }
        hasInitials() -> {
            omitBlock(oldShops)
            if(name.isMarketName() || name.key() in listOf("покупки","покупка"))
                omitBlock(listOf("Ozon","Wildberries"))
        }
    }
    return if(names.size==subcategories.size) this else copy(subcategories=names)
}

internal fun Category.subOptions(current: String): List<String> {
    val options=(subcategories+current).filter(String::isNotBlank)
    return (if(!customSubs && isTravel()) transports+options else options).distinctBy { it.subKey() }
}

internal fun Category.hasInitials() = isStore() || isDining() || (kind==Kind.EXPENSE && name.key()=="магаз")

internal fun Category.initial(sub:String,enabled:Boolean):Int? {
    if(!enabled || sub.isBlank() || !hasInitials()) return null
    // Do not use subKey() here, it collapses Ё to Е.
    return when(sub.firstOrNull(Char::isLetter)?.uppercaseChar()) {
        'А' -> R.drawable.az_01_a
        'Б' -> R.drawable.az_02_be
        'В' -> R.drawable.az_03_ve
        'Г' -> R.drawable.az_04_ge
        'Д' -> R.drawable.az_05_de
        'Е' -> R.drawable.az_06_ye
        'Ё' -> R.drawable.az_07_yo
        'Ж' -> R.drawable.az_08_zhe
        'З' -> R.drawable.az_09_ze
        'И' -> R.drawable.az_10_i
        'Й' -> R.drawable.az_11_short_i
        'К' -> R.drawable.az_12_ka
        'Л' -> R.drawable.az_13_el
        'М' -> R.drawable.az_14_em
        'Н' -> R.drawable.az_15_en
        'О' -> R.drawable.az_16_o
        'П' -> R.drawable.az_17_pe
        'Р' -> R.drawable.az_18_er
        'С' -> R.drawable.az_19_es
        'Т' -> R.drawable.az_20_te
        'У' -> R.drawable.az_21_u
        'Ф' -> R.drawable.az_22_ef
        'Х' -> R.drawable.az_23_kha
        'Ц' -> R.drawable.az_24_tse
        'Ч' -> R.drawable.az_25_che
        'Ш' -> R.drawable.az_26_sha
        'Щ' -> R.drawable.az_27_shcha
        'Ъ' -> R.drawable.az_28_hard_sign
        'Ы' -> R.drawable.az_29_yery
        'Ь' -> R.drawable.az_30_soft_sign
        'Э' -> R.drawable.az_31_eh
        'Ю' -> R.drawable.az_32_yu
        'Я' -> R.drawable.az_33_ya
        'A' -> R.drawable.az_en_01_a
        'B' -> R.drawable.az_en_02_b
        'C' -> R.drawable.az_en_03_c
        'D' -> R.drawable.az_en_04_d
        'E' -> R.drawable.az_en_05_e
        'F' -> R.drawable.az_en_06_f
        'G' -> R.drawable.az_en_07_g
        'H' -> R.drawable.az_en_08_h
        'I' -> R.drawable.az_en_09_i
        'J' -> R.drawable.az_en_10_j
        'K' -> R.drawable.az_en_11_k
        'L' -> R.drawable.az_en_12_l
        'M' -> R.drawable.az_en_13_m
        'N' -> R.drawable.az_en_14_n
        'O' -> R.drawable.az_en_15_o
        'P' -> R.drawable.az_en_16_p
        'Q' -> R.drawable.az_en_17_q
        'R' -> R.drawable.az_en_18_r
        'S' -> R.drawable.az_en_19_s
        'T' -> R.drawable.az_en_20_t
        'U' -> R.drawable.az_en_21_u
        'V' -> R.drawable.az_en_22_v
        'W' -> R.drawable.az_en_23_w
        'X' -> R.drawable.az_en_24_x
        'Y' -> R.drawable.az_en_25_y
        'Z' -> R.drawable.az_en_26_z
        else -> null
    }
}

internal data class SubIcon(val base:Int,val letter:Int?,val tone:Int=0) {
    fun drawable(context:Context):Drawable {
        val art=requireNotNull(context.getDrawable(base))
        if(letter==null) return art
        val badge=GradientDrawable().apply {
            shape=GradientDrawable.OVAL
            setColor(0xff303349.toInt())
            setStroke(1.dp,0xff12131b.toInt())
        }
        val glyph = requireNotNull(context.getDrawable(letter)).mutate()
        if (tone > 1) glyph.setTint(pickerTone(tone).letter)
        return CategoryBadge(art,badge,glyph)
    }
}

// LayerDrawable can reset child bounds on state changes (including a tinted
// vector). Give the category and its corner badge independent, fixed bounds.
private class CategoryBadge(
    private val art:Drawable, private val badge:Drawable, private val glyph:Drawable
):Drawable() {
    override fun getIntrinsicWidth()=art.intrinsicWidth
    override fun getIntrinsicHeight()=art.intrinsicHeight

    override fun onBoundsChange(bounds:Rect) {
        val size=minOf(bounds.width(),bounds.height())
        val x=bounds.left+(bounds.width()-size)/2
        val y=bounds.top+(bounds.height()-size)/2
        val main=size*90/100
        val inset=size*55/100
        art.setBounds(x,y,x+main,y+main)
        badge.setBounds(x+inset,y+inset,x+size,y+size)
        glyph.bounds=badge.bounds
    }

    override fun draw(canvas:Canvas) {
        art.draw(canvas)
        badge.draw(canvas)
        glyph.draw(canvas)
    }

    override fun setAlpha(alpha:Int) {
        art.alpha=alpha
        badge.alpha=alpha
        glyph.alpha=alpha
        invalidateSelf()
    }

    override fun setColorFilter(filter:ColorFilter?) {
        art.colorFilter=filter
        badge.colorFilter=filter
        glyph.colorFilter=filter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Android")
    override fun getOpacity()=PixelFormat.TRANSLUCENT
}

internal fun Category.subIcon(sub:String,enabled:Boolean) =
    SubIcon(categoryArt(icon).drawable,initial(sub,enabled),letterColors[sub.subKey()] ?: 0)

internal fun Context.subImage(icon:SubIcon) = ImageView(this).apply {
    setImageDrawable(icon.drawable(context))
    importantForAccessibility=ImageView.IMPORTANT_FOR_ACCESSIBILITY_NO
}

internal fun TextView.showCategory(category: Category, sub: String, enabled: Boolean, asTitle: Boolean) {
    val icon=category.subIcon(sub,enabled)
    val symbol=icon.drawable(context)
    if(asTitle) {
        text=category.name
        compoundDrawablePadding=10.dp
        symbol.setBounds(0,0,30.dp,30.dp)
        setCompoundDrawablesRelative(symbol,null,null,null)
    } else {
        text=""
        contentDescription=if(icon.letter==null) "Значок «${categoryArt(category.icon).title}»" else sub
        background=symbol
    }
}
