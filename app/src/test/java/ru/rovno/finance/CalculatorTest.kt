package ru.rovno.finance

import org.junit.Assert.*
import org.junit.Test

class CalculatorTest {
    private fun AmountCalculation.enter(keys: String) = apply { keys.forEach(::press) }
    private fun calc(keys: String) = AmountCalculation("").enter(keys)

    @Test fun exactDecimalArithmeticAndPrecedence() {
        assertEquals("14", calc("2+3×4").amount()?.exact())
        assertEquals("1", calc("1/3*3=").amount()?.exact())
        assertEquals("0.3", calc(".1+,2").amount()?.exact())
        assertEquals("0.0000000000000000001", calc("1/10000000000000000000").amount()?.exact())
        assertEquals("15.75", calc("100÷4−5×2+.75").amount()?.exact())
    }

    @Test fun approximatesOnlyRepeatingDivisions() {
        val c = calc("1÷3")
        assertEquals("0.333333333333", c.preview()?.exact())
        assertTrue(c.approximate)
        c.enter("×3")
        assertEquals("1", c.preview()?.exact())
        assertFalse(c.approximate)
    }

    @Test fun groupedInitialValueCanBeUsedOrReplaced() {
        val c = AmountCalculation("1 234,50").enter("+65,5=")
        assertEquals("1 234.50 + 65.5", c.history)
        assertEquals("1 300", c.expression)
        assertEquals("650", c.enter("÷2=").expression)
        assertEquals("150", c.enter("150").expression)
        assertEquals("3.5", AmountCalculation("1 234,50").enter("3..5").expression)
    }

    @Test fun editingAndCorrection() {
        val c = calc("2+×30")
        c.erase()
        assertEquals("6", c.amount()?.exact())
        c.erase()
        assertNull(c.amount())
        c.erase()
        assertEquals("2", c.expression)
        c.clear()
        assertNull(c.amount())
        val d = AmountCalculation(",5")
        d.erase()
        assertEquals("0", d.result()?.exact())
        assertEquals("0.125", d.enter("125").expression)
    }

    @Test fun invalidAmountsStayInCalculator() {
        assertNull(calc("3÷0").amount())
        assertNull(calc("3+").amount())
        val zero = calc("2-2")
        assertNull(zero.amount())
        assertEquals("0", zero.amount(allowZero = true)?.exact())
        val negative = calc("2−1002=")
        assertEquals("−1 000", negative.expression)
        assertNull(negative.amount(allowZero = true))
        assertEquals("1", negative.enter("+1001").amount()?.exact())
    }
}
