package ru.rovno.finance

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ModelTest {
    @Test fun automaticInitials() {
        val category=Category(1,Kind.EXPENSE,"Магаз","fin:cart")
        for (name in listOf("Магазин","Магазины","Магаз","Маркетплейсы","Маркетплейс","Кофе и рестораны")) {
            val cat=category.copy(name=name)
            assertEquals(R.drawable.az_17_pe,cat.initial("Продукты у дома",true))
            assertEquals(R.drawable.az_17_pe,cat.initial(" «пятёрочка»",true))
            assertEquals(R.drawable.az_07_yo,cat.initial("ёлка",true))
            assertEquals(R.drawable.az_en_18_r,cat.initial("Rostics",true))
            assertNull(cat.initial("123",true))
            assertNull(cat.initial("  ",true))
            assertNull(cat.initial("Rostics",false))
            assertTrue(cat.subOptions("").isEmpty())
        }
        assertNull(category.copy(kind=Kind.INCOME).initial("Продукты",true))
        assertNull(category.copy(name="Дом").initial("Продукты",true))
    }

    @Test fun noRoundingOrExponents() {
        assertEquals("7.6 ₽", parseAmount("7.6000")!!.rubles())
        assertEquals("0.001 ₽", parseAmount(",001")!!.rubles())
        assertEquals("1 000 ₽", parseAmount("1000.0000")!!.rubles())
        val precise = "0." + "0".repeat(75) + "3"
        assertEquals("$precise ₽", parseAmount(precise + "00")!!.rubles())
        assertEquals("−12 345 678.09876543210123456789 ₽", (-parseAmount("12 345 678,098765432101234567890")!!).rubles())
        listOf("", " ", "-9", "0", "0.00", ".", "1,2.3", "7e8", "++4", "Infinity").forEach {
            assertNull(parseAmount(it))
        }
    }

    @Test fun calendarBoundaries() {
        val today = LocalDate.of(2026, 1, 1)
        assertEquals("Сегодня", today.label(today))
        assertEquals("Вчера", today.minusDays(1).label(today))
        assertEquals("30.12.2025", today.minusDays(2).label(today))
    }
}
