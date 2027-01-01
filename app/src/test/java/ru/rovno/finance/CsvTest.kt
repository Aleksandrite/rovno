package ru.rovno.finance

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.StringWriter
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32])
class CsvTest {
    private val header = "Дата,Тип,Категория,Сумма,Комментарий\r\n"

    @Test fun quotedCommentsAndLegitimateIdenticalRows() {
        val expense = "17.10.2026 10:45,Расход,Переводы,10.00001,\"Тест, \"\"строка\"\"\n2\"\r\n"
        val income = "17.10.2026 10:45,Доход,Переводы,1.3,\r\n"
        val rows = readCsv(("\uFEFF" + header + expense + income + expense).reader())
        assertEquals(3, rows.size)
        assertEquals("Тест, \"строка\"\n2", rows.first().comment)
        Ledger(RuntimeEnvironment.getApplication(), "duplicate.db").use { db ->
            db.importCsv(rows.take(1))
            val preview = db.previewImport(rows)
            assertEquals(2, preview.additions.size)
            assertEquals(1, preview.skipped)
            db.importCsv(rows)
            assertEquals(2, db.history().map { it.category.id }.distinct().size)
            assertEquals(3, db.previewImport(rows).skipped)
            assertEquals("-18.70002", db.historyPage().days.values.single().balance.exact())
        }
    }

    @Test fun extendedRoundtripIncludesProductsCardAndExactAmounts() {
        Ledger(RuntimeEnvironment.getApplication(), "products.db").use { db ->
            val category = db.categories().first { it.shopping }
            val item = Product("Сыр, \"А\"", "0.0012".toBigDecimal(), "12.123456789012345".toBigDecimal(), iconId = "fin:bread")
            val entry = Entry(0, category, item.cost, LocalDateTime.of(2026, 9, 15, 17, 15, 25), "Питание",
                "=текст\nновая строка", "'Банк •• 1234", listOf(item))
            db.saveEntry(entry)
            val output = StringWriter()
            assertEquals(1, db.exportCsv(output))
            val rows = readCsv(output.toString().reader())
            assertEquals("0.014548148146814814", rows.single().amount.toPlainString())
            assertEquals(entry.copy(amount = entry.amount.stripTrailingZeros()), rows.single().copy(category = category))
            assertEquals(1, db.importCsv(rows).skipped)
        }
    }

    @Test fun rejectInvalidFileAndRollbackFailedWrite() {
        val line = "11.10.2026 11:00,Доход,Бонус,12,\n"
        assertThrows(CsvException::class.java) {
            readCsv((header + line + line.replace("11.10", "31.02")).reader())
        }
        assertThrows(CsvException::class.java) { readCsv((header + line + "\"").reader()) }
        val record = readCsv((header + line).reader()).single()
        Ledger(RuntimeEnvironment.getApplication(), "rollback.db").use { db ->
            assertThrows(IllegalArgumentException::class.java) {
                db.importCsv(listOf(record, record.copy(amount = -record.amount)))
            }
            assertTrue(db.history().isEmpty())
            assertTrue(db.categories().none { it.name == "Бонус" })
        }
    }
}
