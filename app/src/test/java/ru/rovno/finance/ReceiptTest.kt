package ru.rovno.finance

import org.junit.Assert.*
import org.junit.Test

class ReceiptTest {
    @Test fun repeatedItemsWithNoisyPriceLinesAndDamagedTotal() {
        val scan = """Хлеб ржаной
            |57. 00%1 ШТ. =57.00
            |НАС 10% [М] 5156
            |Хлеб ржаной
            |57.00*1 Ш. =57.00
            |НДС 10% [М] 8557
            |ИТОГ ---
            |СУММА НДС 10% =10.36
            |БЕЗНАЛИЧНЫМИ =114.00""".trimMargin()
        val receipt = parseReceipt(scan)
        assertEquals(listOf("Хлеб ржаной","Хлеб ржаной"), receipt.items.map { it.name })
        assertEquals("114",receipt.total?.exact())
        assertFalse(receipt.mismatch)
        assertNull(parseReceipt(scan.substringBefore("БЕЗНАЛИЧНЫМИ")).total)
    }

    @Test fun printedReceiptWithWrappedLinesAndCyrillicTimes() {
        val scan = javaClass.getResourceAsStream("/scan.txt")!!.bufferedReader().use { it.readText() }
        val result = parseReceipt(scan)
        assertEquals(listOf("Молоко 3,2% 900 мл","Хлеб ржаной","Яблоки свежие"), result.items.map { it.name })
        assertEquals(listOf("2","1","0.75"), result.items.map { it.quantity.exact() })
        assertEquals("322.38", result.subtotal.exact())
        assertEquals("322.38", result.total?.exact())
        assertFalse(result.mismatch)
    }

    @Test fun distinctFormatsAndWeightedProducts() {
        val receipt = parseReceipt("""ЧЕК № 55
            |Огурцы 99.99 х 0.175 кг = 17.50
            |Мыло 2 шт 30.50 61.00
            |Чай 2 × 100 = 185.00
            |НДС 20% 5.20
            |Пакет 5,60 ₽
            |ИТОГО
            |269,10
            |Сдача 0,00""".trimMargin())
        assertEquals("269.1", receipt.total?.exact())
        assertEquals(listOf("Огурцы","Мыло","Чай","Пакет"), receipt.items.map { it.name })
        assertEquals("0.175", receipt.items.first().quantity.exact())
        assertEquals("17.5", receipt.items.first().receiptCost?.exact())
        assertEquals("185", receipt.items[2].cost.exact())
        assertFalse(receipt.mismatch)
    }

    @Test fun aSinglePriceBeforeAnotherItemAndTotalOnSeparateLine() {
        val receipt = parseReceipt("Кефир 80.10\nМандарины 0,325 кг x 125,90\n=40.92 ₽\nИТОГ 121.02")
        assertEquals(listOf("Кефир", "Мандарины"), receipt.items.map { it.name })
        assertEquals("40.92", receipt.items.last().receiptCost?.exact())
        assertFalse(receipt.mismatch)
        assertNull(qrTotal("s=22&fn=text&fp=demo&i=5"))
    }

    @Test fun fiscalTotalWinsAndUnrelatedCodesAreIgnored() {
        val total = qrTotal("t=20261224T1712&s=125.70&fn=101010&i=111&fp=222&n=1")
        assertNull(qrTotal("https://example.org/?s=47.99"))
        assertEquals("125.7", total?.exact())
        val result = parseReceipt("Сыр 1 х 125.10\nИТОГ 125.10",total)
        assertTrue(result.mismatch)
        assertEquals("125.1", result.subtotal.exact())
        assertEquals(total, result.total)
        assertTrue(parseReceipt("нечитаемый чек", total).items.isEmpty())
    }

    @Test fun marketplaceAliasesAndIcons() {
        val m = Category(18, Kind.EXPENSE, "Маркетплейсы", "📦")
        assertEquals(listOf("Ozon","Wildberries"), m.subOptions(""))
        assertEquals(R.drawable.store_ozon, m.storeLogo("Озон", true))
        for (alias in listOf("Вайлдбериз","Вайлдберриз","Wildberries","WB","ВБ"))
            assertEquals(R.drawable.store_wb, m.storeLogo(alias, true))
        assertNull(m.storeLogo("Озон", false))
        assertEquals(R.drawable.store_bristol, m.copy(name="Магазины").storeLogo("Бристоль", true))
    }
}
