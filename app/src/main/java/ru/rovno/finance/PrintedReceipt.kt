package ru.rovno.finance

import java.math.BigDecimal
import java.math.RoundingMode

/** Parsing photographed documents is deliberately stricter than parsing corrected text.
 * A bare number after the item section may be change, a tax or a loyalty balance. */
internal object PrintedReceipt {
    private val spaces = Regex("""\s+""")
    private val decimal = Regex("""(?<!\d)\d{1,9}[.,]\d{2}(?!\d)""")
    private val digitGap = Regex("""(?<=\d)[’'](?=\d{3}[.,])""")
    private val grouped = Regex("""(?<![\d.,])(\d{1,3}) (\d{3})(?=[.,]\d\d(?!\d))""")
    private val marks = Regex("""[≡≈≃~]""")
    private val cents = Regex("""(?<=\d)\s*[.,]\s*(?=\d\d(?:\D|$))""")
    private val points = Regex("""бал[аa]нс|баллов|[б6]о[нh]ус|бонус|начисл|накоплен|списано|сгорят|ваша скидка|теку[щш]ий|плюсов""")
    private val total = Regex("""(?<![а-я])(?:и\s*т\s*[о0]\s*г[о0]?(?:\s+к\s+оплате)?|к оплате|сумма по чеку|сумма чека|всего к оплате|total)(?![а-я])""")
    private val paid = Regex("""^(?:бе\s*зна[лионп]{2}чными|электронными|оплачено(?: картой)?|сумма\s*\(руб\))""")
    private val adjustment = Regex("""^(?:округ\s*лени[ея]|скидка)\s*[:= \-]*""")
    private val sectionEnd = Regex("""^(?:итог|к оплате|под[ыи]то|сумма по чеку|сумма чека|сдача|наличны|безналичны|электронными|получено|округ\s*лени|банковские оплат|скидка\s*:|позици[йя]|спасибо)""")
    private val skip = Regex("""^(?:онлайн|касс|карт[аы]\b|сно:|сум[мн]|ски[дв]ка|под[ыи]тог|сдача|оплата|приход|продажа|документ|ооо|000\s|инн|смена|чек|товар(?:\s|$)|наименование|цена |платеж|терминал|тел\.|адрес|место расч|сайт|комис|введен|код автор|одобр|номер ссыл|http|www|[0-9]{2}[./-][0-9]{2}[./-][0-9]{2})""")
    private val tax = Regex("""\s+[нh][дdаaоo][сc]\s*\d{1,3}[%0-9XхZ]?.*$""",RegexOption.IGNORE_CASE)
    private val exempt = Regex("""^[нh][дdаaоo][сc]\s+не\s+облага[а-яё]*\s*""",RegexOption.IGNORE_CASE)
    private val unpriced = Regex("""^(?:[нh][дdаaоo][сc]\s+|ТОВАР|TOBAP|НАЛОГ|[AА]\.\s*сумм)""",RegexOption.IGNORE_CASE)
    private val sku = Regex("""^\d{1,3}[.:]\s*[a-zа-яA-ZА-Я0-9]{3,10}\s+""")
    private val index = Regex("""^\d{1,3}[.)]\s+""")
    private val vatRow = Regex("""^(?:[нhm][aадdbоoеec][сc]|[нh][сc])\s*\d""",RegexOption.IGNORE_CASE)
    private val priceGap = Regex("""(?<![\d.,])(\d{1,4}) (\d{2})(?= |$)""")
    private val massGap = Regex("""\b0 (\d{3})(?=[KКkк])""")
    private val loneIndex = Regex("""^1 (?=[А-Яа-яЁё])""")
    private val erratic = Regex("""[а-яё][А-ЯЁ]""")
    private val mul = Regex("""(?<![\d.,])(\d{1,8}(?:[.,]\d{1,4})?)\s*(шт\.?|шt\.?|wt\.?|т|t|кг|kr|kg)?\s*[xх×*✕•]\s*(\d{1,8}(?:[.,]\d{1,4})?)(?!\d)\s*(шт\.?|шt\.?|wt\.?|т|t|кг|kr|kg)?""",RegexOption.IGNORE_CASE)
    private val qtyColumn = Regex("""(?<![.,\d])(\d{1,4}(?:[.,]\d{1,3})?)\s*(?:кг|шт|k[гgrтt1]|[шw][тt]|[aа][тt])""",RegexOption.IGNORE_CASE)
    private val count = Regex("""(?<![.,\d])\d{1,3}(?:[.,]\d{1,3})?(?![.,\d])""")
    private val units = Regex("""^\s*(?:шт|шt|wt|кг|kr|kg|т|t)?[. :*=\-]*\s*$""",RegexOption.IGNORE_CASE)
    private val justPrice = Regex("""^(.{2,130}?)\s+[=:]?\s*(\d{1,8}[.,]\d\d)\s*(?:₽|руб\.?)?$""",RegexOption.IGNORE_CASE)

    // Fold visually identical OCR letters for labels only. Preserve product spelling.
    private fun key(value:String) = value.lowercase(russian).replace('a','а').replace('c','с')
        .replace('e','е').replace('p','р').replace('y','у').replace('o','о').replace('0','о')
        .replace('m','м').replace('h','н').replace('b','в').replace('t','т').replace('k','к')
    fun loyalty(line:String) = points.containsMatchIn(key(line))

    private fun title(value:String):String {
        val text=loneIndex.replace(index.replace(sku.replace(value,""),""),"").removePrefix("МЕСТО ").trim(' ','*','|',':','-')
        if(text.count { it.isLetter() }<2 || skip.containsMatchIn(key(text)) ||
            loyalty(text) || unpriced.containsMatchIn(text) || text.length>180) return ""
        return if(erratic.containsMatchIn(text)) text.lowercase(russian).replaceFirstChar { it.uppercase() } else text
    }

    private fun labelled(line:String, key:String, pattern:Regex):BigDecimal? {
        val at=pattern.find(key)?.range?.last ?: return null
        val tail=grouped.replace(line.drop(at+1),"$1$2")
        val found=decimal.find(tail) ?: return null
        // Do not jump from an empty total to the next column or a VAT amount.
        if(tail.take(found.range.first).any { it.isLetterOrDigit() }) return null
        return parseAmount(found.value)
    }

    private data class Item(val product:Product, val calculated:BigDecimal)

    private fun multiply(line:String, previous:String):Item? {
        val clean=if(line.contains('×')) grouped.replace(line,"$1$2") else line
        val m=mul.find(clean) ?: return null
        val (left,u,right,v)=m.destructured
        val rest=clean.substring(m.range.last+1)
        val amount=decimal.find(rest)
        if(amount!=null && !units.matches(rest.take(amount.range.first))) return null
        val a=parseAmount(left) ?: return null
        val b=parseAmount(right) ?: return null
        val priceFirst = v.isNotBlank() || (u.isBlank() && decimal.matches(left))
        val qty=if(priceFirst) b else a
        val price=if(priceFirst) a else b
        if(qty>BigDecimal(10000) || (decimal.matches(left) && decimal.matches(right) && amount==null))return null
        val name=title(clean.take(m.range.first)).ifBlank { previous }
        if(name.isBlank()) return null
        val cost=(qty*price).setScale(2,RoundingMode.HALF_UP)
        val printed=amount?.value?.let(::parseAmount)
        if(printed!=null && printed > cost*BigDecimal(2)) return null
        return Item(receiptProduct(name,qty,price,printed ?: cost),cost)
    }

    private fun columns(line:String, previous:String, numbered:Boolean):Item? {
        val prices=decimal.findAll(line).toList()
        if(prices.size<2) return null
        val head=line.take(prices.first().range.first)
        val vat=head.contains('%') || vatRow.containsMatchIn(head)
        val name=if (numbered) title(head) else if(vat || head.isBlank()) previous else title(head)
        if(name.isBlank() || !numbered && !vat && prices.size<3) return null
        val cost=parseAmount(prices.last().value) ?: return null
        val priceCell=prices[prices.size-2]
        var price=parseAmount(priceCell.value) ?: return null
        val between=line.substring(priceCell.range.last+1,prices.last().range.first)
        val explicit=qtyColumn.find(between)?.groupValues?.get(1) ?: if(numbered)
            count.find(between)?.value else null
        val qty=explicit?.let(::parseAmount) ?: if(cost>price && cost.remainder(price).signum()==0)
            cost.divideToIntegralValue(price) else BigDecimal.ONE
        if(qty>BigDecimal(10000))return null
        // A discount table may include both the regular and the discounted price.
        // Prefer a printed unit price that reproduces the printed line total.
        if(!numbered) prices.dropLast(1).asReversed().mapNotNull { parseAmount(it.value) }
            .firstOrNull { (it*qty).setScale(2,RoundingMode.HALF_UP).compareTo(cost)==0 }
            ?.let { price=it }
        val calculated=(price*qty).setScale(2,RoundingMode.HALF_UP)
        return Item(receiptProduct(name,qty,price,cost),calculated)
    }

    fun read(text:String, code:String?):Receipt {
        val qr=code?.let(::qrTotal)
        val items=mutableListOf<Item>()
        val claims=mutableListOf<BigDecimal>()
        val payments=mutableListOf<BigDecimal>()
        val discounts=mutableListOf<BigDecimal>()
        var previous=""
        var stop=false
        var returnLabel=false
        val lines=text.take(60000).lineSequence().take(1000).map {
            val t=spaces.replace(it.take(320)," ").trim(' ','|','—','_')
            marks.replace(cents.replace(digitGap.replace(t,""),"."),"=")
        }.toList()
        for((i,raw) in lines.withIndex()) {
            val k=key(raw)
            if("возврат прихода" in k) returnLabel=true
            if(loyalty(raw)) { previous=""; continue }
            val printed=labelled(raw,k,total)
            if(printed!=null)claims+=printed
            else if(total.matches(k.trim(' ',':','='))) {
                val next=lines.getOrNull(i+1)?.trim(' ','=') ?: ""
                if(decimal.matches(next)) parseAmount(next)?.let { claims+=it }
            }
            labelled(raw,k,paid)?.let { payments+=it }
            labelled(raw,k,adjustment)?.let { discounts+=it }
            if (sectionEnd.containsMatchIn(k) || printed!=null ||
                (items.isNotEmpty() && (k.contains("подытог") || k.contains("округление")))) stop=true
            if(k=="приход" || k.contains("документ продажи") || k.contains("товарный чек") || k.contains("кассовый чек")) {
                stop=false
                previous=""
                continue
            }
            if(stop || raw.isEmpty() || (skip.containsMatchIn(k) && !k.startsWith("сно:")) || paid.containsMatchIn(k)) {
                previous=""
                continue
            }
            val trimmed=tax.replace(exempt.replace(raw,""),"").trim()
            val vat=vatRow.containsMatchIn(trimmed)
            val line=if(vat) massGap.replace(priceGap.replace(trimmed,"$1.$2"),"0.$1") else trimmed
            if(line.isEmpty()) continue
            val many=decimal.findAll(line).take(2).count()>=2
            val numbered=sku.containsMatchIn(line) && !line.substringBefore(" ").matches(Regex("""\d+[.]\d{3}"""))
            val item=when {
                numbered && many -> columns(line,previous,true)
                vat -> columns(line,previous,false)
                many && (line.contains('%') || line.startsWith('*') && line.getOrNull(1)?.isDigit()==true) -> columns(line,previous,false)
                else -> multiply(line,previous) ?: columns(line,previous,false)
            }
            if (item!=null) {
                items+=item
                previous=""
                continue
            }
            if(vat || unpriced.containsMatchIn(line)) { previous="";continue }
            val simple=justPrice.matchEntire(line)
            if(simple!=null && !many && (!numbered || index.containsMatchIn(line)) && !raw.contains('%')) {
                val price=parseAmount(simple.groupValues[2])
                val name=title(simple.groupValues[1])
                if(price!=null && name.length>=3 && !name.any(Char::isDigit)) {
                    items+=Item(Product(name,BigDecimal.ONE,price),price)
                    previous=""
                    continue
                }
            }
            val label=title(line)
            if(label.isNotBlank()) {
                previous=if(previous.isNotBlank() && (line.startsWith('/') || previous.endsWith(',') ||
                    (previous.startsWith("1 ") || previous.contains('"') || previous.contains('«')) && line.length<=20 && !numbered ||
                    line.first().isDigit() && '/' in line && previous.count(Char::isLetter)>=4))
                    "$previous $label".take(180) else label
            }
        }
        val sum=items.sumOf{it.product.cost}
        val computed=items.sumOf{it.calculated}
        val candidates=claims.ifEmpty { payments }
        val printed=candidates.lastOrNull { it.compareTo(sum)==0 || it.compareTo(computed)==0 }
            ?: candidates.lastOrNull()
        val conflict=printed?.takeIf { qr!=null && it.compareTo(qr)!=0 &&
            (it.compareTo(sum)==0 || payments.any { p->p.compareTo(it)==0 }) }
        val total=qr ?: printed
        var products=items.map{it.product}
        if(total!=null && sum.compareTo(total)!=0 && computed.compareTo(total)==0)
            products=items.map { receiptProduct(it.product.name,it.product.quantity,it.product.price,it.calculated) }
        var rounding:BigDecimal?=null
        if(total!=null && products.isNotEmpty() && conflict==null) {
            val diff=products.sumOf { it.cost }-total
            if(diff.signum()>0 && diff<BigDecimal.ONE && discounts.any { it.compareTo(diff)==0 }) {
                val biggest=products.indices.maxBy { products[it].cost }
                if(products[biggest].cost>diff) {
                    products=products.mapIndexed { i,p-> if(i==biggest) p.copy(receiptCost=p.cost-diff) else p }
                    rounding=diff
                }
            }
        }
        return Receipt(products,total,qr!=null,conflict,refundQr(code)||returnLabel,rounding)
    }
}
