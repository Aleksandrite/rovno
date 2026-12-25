package ru.rovno.finance

import android.graphics.Bitmap
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[32])
class ScanOrderTest {
    @Test fun fiscalCodeBeforeLayoutAndBeforeAnyFallback() {
        val events=mutableListOf<String>()
        val b=Bitmap.createBitmap(120,180,Bitmap.Config.ARGB_8888)
        try {
            val result=ReceiptImage.scan(b, { error("Unexpected fallback") }, layout={
                events.add("layout")
                "Какао 40.55"
            },onCode={ events.add("qr=$it") },decodeQr={
                events.add("decode")
                "t=20260105T1100&s=40.55&fn=8888&i=22&fp=333&n=1"
            })
            assertEquals(listOf("decode","qr=true","layout"),events)
            assertTrue(result.balanced)
            assertTrue(result.receipt.fiscal)
            assertEquals("Какао",result.receipt.items.single().name)
        } finally { b.recycle() }
    }

    @Test fun missingCodeAndDamagedTotalNeverUsePointsOrChange() {
        val b=Bitmap.createBitmap(120,180,Bitmap.Config.ARGB_8888)
        try {
            var tried=false
            val result=ReceiptImage.scan(b,{ error("Unexpected fallback") },layout={
                check(tried)
                "Чай 25.90\nБонусная программа\nТекущий Баланс: 1100.00\nИТОГ =6\nБЕЗНАЛИЧНЫМИ =25.90"
            },onCode={ assertFalse(it); tried=true },decodeQr={ null })
            assertTrue(result.balanced)
            assertFalse(result.receipt.fiscal)
            assertEquals("25.9",result.receipt.total?.exact())
            assertEquals("Чай",result.receipt.items.single().name)
        } finally { b.recycle() }
    }
}
