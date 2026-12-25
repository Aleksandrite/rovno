package ru.rovno.finance

import org.junit.Assert.*
import org.junit.Test

class PrintedReceiptTest {
    private val qr = "t=20260105T1100&s=107.25&fn=8888&i=22&fp=333&n=1"

    @Test fun bonusBalancesAreNeverProductsOrTotals() {
        val scan=PrintedReceipt.read("""КАССОВЫЙ ЧЕК
            |1 Сыр копчёный
            |НДС не облагается 410.00*0.250 КГ -102.5
            |ТОВАР
            |1 Пакет бумажный
            |НАС не облагается 4.75*1 WT. =4.79
            |БОНУСНАЯ ПРОГРАММА
            |Бонусов начислено: 34.58
            |Текущий баланс: 1283.94
            |Позиций: 2
            |ИТОГ 107.2
            |ИТОГ =107.25
            |БЕЗНАЛИЧНЫМИ =6""".trimMargin(),null)
        assertEquals(listOf("Сыр копчёный","Пакет бумажный"),scan.items.map { it.name })
        assertEquals("107.25",scan.total?.exact())
        assertFalse(scan.mismatch)
        assertEquals("0.25",scan.items.first().quantity.exact())
        val damaged=PrintedReceipt.read("Текущий баланс: 200.00\nИТОГ =6\nСДАЧА 20.00",null)
        assertNull(damaged.total)
        assertTrue(damaged.items.isEmpty())
    }

    @Test fun distinguishDifferentReceiptsFromMistypedPrintedTotals() {
        val scan=PrintedReceipt.read("Молоко 44.80\nИТОГ =44.80\nБЕЗНАЛИЧНЫМИ =44.80",qr)
        assertTrue(scan.fiscal)
        assertEquals("107.25",scan.total?.exact())
        assertEquals("44.8",scan.printedConflict?.exact())
        assertTrue(scan.mismatch)
        assertNull(PrintedReceipt.read("ИТОГ 107.26",qr).printedConflict)
        assertNull(PrintedReceipt.read("ИТОГ 107.25","https://example.org/discount").printedConflict)
    }

    @Test fun returnsAreNotPurchases() {
        assertTrue(PrintedReceipt.read("",qr.replace("n=1","n=2")).refund)
        assertTrue(PrintedReceipt.read("Касса: 1 ВОЗВРАТ ПРИХОДА",null).refund)
        assertFalse(PrintedReceipt.read("",qr).refund)
    }

    @Test fun quantityPriceAndRoundingHaveToReconcile() {
        val body="1: 5599 Груши\n145.00 X 0.750 Кг =108.75 РУБ\nПОДИТОГ: 108.75\n"
        val printed=PrintedReceipt.read(body+"СКИДКА =-0.25\nИТОГО =108.50",null)
        assertEquals("0.25",printed.rounding?.exact())
        assertEquals("108.5",printed.subtotal.exact())
        assertEquals("145",printed.items.single().price.exact())
        assertTrue(PrintedReceipt.read(body+"ИТОГО =108.50",null).mismatch)
    }

    @Test fun terminalSlipAndQuantitiesInColumns() {
        val receipt=PrintedReceipt.read("""1.U5572 Кофе чёрный 75.00 * 2 150.00
            |2.U5154 Чай зеленый 50.00 * 1 50.00
            |БАНКОВСКИЕ ОПЛАТЫ
            |Сумма (Руб): 200.00
            |Комиссия за операцию 0.00
            |Ваша скидка 124.00""".trimMargin(),null)
        assertEquals("200",receipt.total?.exact())
        assertEquals(2,receipt.items.size)
        assertEquals("2",receipt.items.first().quantity.exact())
        assertFalse(receipt.mismatch)
    }
}
