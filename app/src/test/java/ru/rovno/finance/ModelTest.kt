package ru.rovno.finance

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ModelTest {
    @Test fun brandAliasesAndUnknownLabels() {
        for (alias in listOf("Тинькофф", "Т-Банк", "Т банк", "ТБАНК", "Tinkoff Black", "АО «Т‑Банк»")) {
            assertEquals(R.drawable.bank_tbank, bankLogo(alias))
        }
        for (alias in listOf("Сбер", "СБЕРБАНК", "ПАО Сбербанк России", "Sberbank")) {
            assertEquals(R.drawable.bank_sber, bankLogo(alias))
        }
        assertNull(bankLogo("Новый банк"))
        val shop = Category(1, Kind.EXPENSE, "Магазины", "🛒", listOf("К&Б"))
        assertEquals(R.drawable.store_kb, shop.storeLogo("Красное Белое", true))
        assertEquals(R.drawable.store_kb, shop.storeLogo("Красное и белое", true))
        assertEquals(R.drawable.store_five, shop.storeLogo("Пятерочка", true))
        assertNull(shop.storeLogo("Пятерочка", false))
        assertNull(shop.copy(name="Транспорт").storeLogo("Метро", true))
        assertEquals(1, shop.subOptions("").count { shop.storeLogo(it, true) == R.drawable.store_kb })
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
