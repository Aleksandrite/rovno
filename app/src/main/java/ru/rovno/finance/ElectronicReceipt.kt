package ru.rovno.finance

import android.util.JsonReader
import android.util.JsonToken
import java.io.StringReader
import java.math.BigDecimal

/** Official fiscal JSON uses integer kopecks, including for the per-unit price. */
internal object ElectronicReceipt {
    fun read(text: String): Receipt {
        require(text.length <= 2_000_000)
        val hits = mutableListOf<Receipt>()
        JsonReader(StringReader(text.removePrefix("\uFEFF"))).use { reader ->
            reader.readDocument(hits, 0)
            require(reader.peek() == JsonToken.END_DOCUMENT)
        }
        // Never silently take just the first receipt from a history export.
        return hits.single()
    }

    private fun JsonReader.readDocument(hits: MutableList<Receipt>, depth: Int) {
        require(depth < 9 && hits.size < 2)
        if (peek() == JsonToken.BEGIN_ARRAY) {
            beginArray()
            while (hasNext()) readDocument(hits, depth+1)
            endArray()
            return
        }
        beginObject()
        var total: BigDecimal? = null
        var operation: String? = null
        var items: List<Product>? = null
        while (hasNext()) {
            when (nextName()) {
                "ticket", "document", "receipt", "data", "json" -> readDocument(hits, depth + 1)
                "operationType" -> operation = nextString()
                "totalSum" -> total = kopecks()
                "items" -> {
                    beginArray()
                    items = buildList {
                        while (hasNext()) {
                            require(size < 500)
                            add(readProduct())
                        }
                    }
                    endArray()
                }
                else -> skipValue()
            }
        }
        endObject()
        if (items == null) return
        require(operation == null || operation == "1")
        require(items.isNotEmpty())
        val result = Receipt(items, requireNotNull(total))
        require(!result.mismatch)
        hits += result
    }

    private fun JsonReader.kopecks(): BigDecimal {
        val raw = nextString()
        require(raw.length in 1..18 && raw.all { it in '0'..'9' })
        return requireNotNull(parseAmount(raw)).movePointLeft(2)
    }

    private fun JsonReader.readProduct(): Product {
        beginObject()
        var name = ""
        var quantity: BigDecimal? = null
        var price: BigDecimal? = null
        var cost: BigDecimal? = null
        while (hasNext()) {
            when (nextName()) {
                "name" -> name = nextString().trim()
                "quantity" -> quantity = nextString().takeIf { it.length <= 32 }?.let(::parseAmount)
                "price" -> price = kopecks()
                "sum" -> cost = kopecks()
                else -> skipValue()
            }
        }
        endObject()
        require(name.length in 1..500)
        return receiptProduct(name, requireNotNull(quantity), requireNotNull(price), requireNotNull(cost))
    }
}
