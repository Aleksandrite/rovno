package ru.rovno.finance

import org.junit.Assert.*
import org.junit.Test

class ReceiptDetailsTest {
    private val qr = "t=20261224T1712&s=125.70&fn=101010&i=111&fp=222&n=1"
    private fun read(text: String, code: String? = null) =
        ReceiptReader.enrich(PrintedReceipt.read(text, code), text, code)

    @Test fun ticketFromCityAndExplicitDirection() {
        val single = read("Г.Энгельс\nМаршрут: 284-Б\n25.12.26 10:19:08 **** 1234\nОплата картой 40.00")
        assertEquals(Trip("284-Б","Энгельс",""), single.details.trip)
        assertEquals("40", single.total?.exact())
        assertEquals("10:19:08", single.details.time.toString())
        assertEquals("2026-12-25", single.details.date.toString())
        assertTrue(single.items.isEmpty())
        val pair = read("Маршрут №264\nНаправление: Саратов → Энгельс\nСтоимость проезда 40,00 ₽")
        assertEquals(Trip("264","Саратов","Энгельс"),pair.details.trip)
        assertEquals("40",pair.total?.exact())
    }

    @Test fun fiscalTimeAndBrand() {
        val result = read("5 Пятёрочка\n01.01.25 21:15\nХлеб 125.70",qr)
        assertEquals(ReceiptKind.STORE,result.details.kind)
        assertEquals("Пятёрочка",result.details.store)
        assertEquals("2026-12-24",result.details.date.toString())
        assertEquals("17:12",result.details.time.toString())
        assertEquals("Магнит Косметик",read("АО Тандер\nМесто расчетов Магнит Косметик Центральный").details.store)
        assertNull(read("АО Тандер\nПакет Лента 10.00\n31.02.26 25:72").details.store)
        assertNull(read("Часы работы 09:00 — 22:00").details.time)
    }

    @Test fun oneMissingComparedToQr() {
        val text = "Хлеб 100.25\nВсего позиций: 2"
        val check = ReceiptCheck(read(text,qr),text)
        assertEquals("25.45",check.inferred?.cost?.exact())
        assertEquals("Неизвестный товар",check.inferred?.name)
        assertFalse(check.complete().mismatch)
        assertEquals("125.7",check.complete().subtotal.exact())
        val named = "1. Хлеб 100.25\n2. Молоко"
        assertEquals("Молоко",ReceiptCheck(read(named,qr),named).inferred?.name)
    }

    @Test fun multipleAndUncertain() {
        for (text in listOf("Хлеб 100.25\nПозиций: 3","Хлеб 100.25","Хлеб 100.25\nКол-во 2 шт")) {
            val check = ReceiptCheck(read(text,qr),text)
            assertNull(check.inferred)
            assertEquals("Нераспознанные товары", check.complete().items.last().name)
            assertFalse(check.complete().mismatch)
        }
        val text = "Хлеб 130.00\nПозиций: 2"
        assertFalse(ReceiptCheck(read(text,qr),text).canComplete)
        assertFalse(ReceiptCheck(read("Хлеб 20.00",qr.replace("n=1","n=2")),text).canComplete)
    }
}
