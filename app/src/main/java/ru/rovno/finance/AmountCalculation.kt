package ru.rovno.finance

import java.math.BigDecimal
import java.math.RoundingMode

/** Editable infix expression for the four keys on the amount keypad. */
internal class AmountCalculation(initial: String) {
    private val operators = "+−×÷"
    private val parts = mutableListOf<String>()
    private var replaceNumber = false
    private var previous = ""
    var error: String? = null
        private set
    var approximate = false
        private set
    val expression get() = parts.joinToString(" ") {
        if (it.startsWith("-")) "−" + groupedDigits(it.drop(1)) else groupedDigits(it)
    }
    val history get() = previous

    init {
        val raw = initial.replace(" ", "").replace(',', '.')
        if (raw.isNotEmpty() && raw.toBigDecimalOrNull() != null) {
            parts.add(if (raw.startsWith('.')) "0$raw" else raw)
            replaceNumber = true
        }
    }

    private fun isOperator() = parts.lastOrNull()?.singleOrNull()?.let { it in operators } == true
    private fun fail(message: String): BigDecimal? {
        error = message
        return null
    }

    fun clear() {
        parts.clear()
        previous = ""
        approximate = false
        replaceNumber = false
        error = null
    }

    fun erase() {
        previous = ""
        error = null
        replaceNumber = false
        approximate = false
        if (parts.isEmpty()) return
        val short = parts.removeAt(parts.lastIndex).dropLast(1)
        if (short.isNotEmpty() && short != "-") parts.add(short)
    }

    fun press(key: Char) {
        error = null
        if (key == '=') {
            val value = result() ?: return
            if (parts.size>1) previous = expression
            parts.clear()
            parts.add(value.exact())
            replaceNumber = true
            return
        }

        val symbol = when(key) {
            '-' -> '−'
            '*' -> '×'
            '/' -> '÷'
            ',' -> '.'
            else -> key
        }
        if (symbol in operators) {
            if (parts.isEmpty()) {
                if (symbol!='−') return
                parts.add("0")
            }
            if (isOperator()) parts.removeAt(parts.lastIndex)
            parts.add(symbol.toString())
            replaceNumber = false
            previous = ""
            return
        }
        if (symbol !in '0'..'9' && symbol!='.') return
        if (replaceNumber) clear()
        if (parts.sumOf { it.length } >= 256) {
            error = "Слишком длинное выражение"
            return
        }
        if (parts.isEmpty() || isOperator()) parts.add("")
        val digits = parts.last()
        if (symbol == '.' && '.' in digits) return
        parts[parts.lastIndex] = when {
            symbol=='.' && digits.isEmpty() -> "0."
            digits=="0" && symbol!='.' -> symbol.toString()
            else -> digits + symbol
        }
    }

    // Keep an exact fraction for each term. A chain like 1 ÷ 3 × 3 gives exactly 1.
    fun result(): BigDecimal? {
        if (parts.isEmpty()) return fail("Введите сумму")
        if (isOperator()) return fail("Завершите выражение")
        if (parts.size > 1) approximate = false
        var sum = BigDecimal.ZERO
        var divisor = BigDecimal.ONE
        var term = parts.first().toBigDecimal()
        var denominator = BigDecimal.ONE
        for (i in 1 until parts.size step 2) {
            val n = parts[i+1].toBigDecimal()
            when (parts[i]) {
                "×" -> term *= n
                "÷" -> {
                    if (n.signum()==0) return fail("На ноль делить нельзя")
                    denominator *= n
                }
                else -> {
                    sum = sum * denominator + term * divisor
                    divisor *= denominator
                    term = if (parts[i]=="−") -n else n
                    denominator = BigDecimal.ONE
                }
            }
        }
        val numerator = sum * denominator + term * divisor
        val bottom = divisor * denominator
        return try {
            numerator.divide(bottom)
        } catch (_: ArithmeticException) {
            approximate = true
            numerator.divide(bottom,12,RoundingMode.HALF_UP)
        }
    }

    fun amount(allowZero:Boolean=false): BigDecimal? {
        val value = result() ?: return null
        if (value.signum()<0 || (!allowZero && value.signum()==0))
            return fail(if (allowZero) "Сумма не может быть отрицательной" else "Сумма должна быть больше нуля")
        return value
    }

    fun preview(): BigDecimal? {
        if (parts.size<3 || isOperator()) return null
        return result()
    }
}
