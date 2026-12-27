package ru.rovno.finance

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.view.Gravity
import android.widget.ProgressBar
import java.io.File
import java.io.IOException
import java.math.BigDecimal
import java.util.concurrent.Executors

internal class ReceiptFlow(private val host: MainActivity) {
    private val worker = Executors.newSingleThreadExecutor()
    private var trainingConsent: String? = null
    private var capture: File? = null
    private var pending: ((Receipt) -> Unit)? = null
    internal var readLayout: ((ReceiptRaster) -> String)? = { raster ->
        PaperReader { file -> host.assets.open("ocr/$file").use { it.readBytes() } }.use {
            it.read(raster.gray,raster.w,raster.h)
        }
    }
    internal var readText: (Bitmap) -> String = { ReceiptImage.recognize(host.applicationContext, it) }

    fun start(apply: (Receipt) -> Unit) {
        val sheet = Sheet(host, "Добавить чек")
        sheet.text("Один чек в кадре. Сначала проверим QR-код, затем прочитаем товары и сумму.")
        if (host.samples.enabled) sheet.text("Автоотправка для обучения включена. Снимок будет отправлен после съёмки или выбора файла. Отключить можно в настройках.")
        sheet.action("Сфотографировать") { sheet.close(); launch(true, apply) }
        sheet.body.put(host.button("Выбрать изображение") { sheet.close(); launch(false, apply) }, top = 10)
        sheet.show()
    }

    private fun launch(camera: Boolean, apply: (Receipt) -> Unit) {
        try {
            trainingConsent = host.samples.token
            pending = apply
            val intent = if (camera) {
                val file = ReceiptProvider.capture(host)
                capture = file
                val output = ReceiptProvider.uri(host, file)
                Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                    putExtra(MediaStore.EXTRA_OUTPUT, output)
                    clipData = ClipData.newRawUri("Чек", output)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
            } else if (android.os.Build.VERSION.SDK_INT >= 33) {
                Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*")
            } else Intent(Intent.ACTION_PICK).setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*")
            try {
                host.startActivityForResult(intent, if (camera) CAMERA else IMAGE)
            } catch (missing: android.content.ActivityNotFoundException) {
                if (camera) throw missing
                host.startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), IMAGE)
            }
        } catch (_: Exception) {
            discard()
            host.message(if (camera) "Камера недоступна. Выберите готовый снимок." else "Не удалось открыть галерею")
        }
    }

    private fun discard() {
        capture?.delete()
        capture = null
        pending = null
    }

    fun onResult(request: Int, result: Int, data: Intent?): Boolean {
        if (request != CAMERA && request != IMAGE) return false
        val session = trainingConsent
        trainingConsent = null
        val callback = pending
        val photo = capture
        val uri = data?.data
        if (result != Activity.RESULT_OK || callback == null) {
            discard()
            return true
        }
        pending = null
        capture = null
        val progress = Sheet(host, "Читаю чек")
        progress.body.put(ProgressBar(host), 38.dp, 38.dp, align = Gravity.CENTER_HORIZONTAL)
        val status = progress.body.put(host.label("Ищу кассовый QR-код…",15,muted),top=12)
        progress.show()
        worker.execute {
            val scan = runCatching {
                val file = photo ?: copyPhoto(uri)
                val image = try { ReceiptImage.decode(file) } finally { file.delete() }
                try {
                    runCatching { host.samples.add(session, image) }.onFailure {
                        host.runOnUiThread { host.message("Копия для обучения не сохранена") }
                    }
                    ReceiptImage.scan(image, readText, layout=readLayout, onCode={ found ->
                        host.runOnUiThread {
                            if (progress.showing) status.text=if(found) "Сумма из QR-кода получена. Читаю товары…"
                                else "Читаю товары и сумму с чека…"
                        }
                    })
                } finally { image.recycle() }
            }
            host.runOnUiThread {
                if (host.isFinishing || host.isDestroyed || !progress.showing) return@runOnUiThread
                progress.close()
                scan.fold({ found ->
                    review(found,callback)
                }, {
                    val error = Sheet(host, "Не удалось прочитать чек")
                    error.text("Снимите один чек крупнее при хорошем освещении или выберите другое изображение.")
                    error.action("Повторить") { error.close(); start(callback) }
                    error.show()
                })
            }
        }
        return true
    }

    private fun copyPhoto(uri: Uri?): File {
        if (uri == null || uri.scheme != "content") throw IOException()
        val file = ReceiptProvider.capture(host)
        try {
            val source = host.contentResolver.openInputStream(uri) ?: throw IOException()
            source.use { input ->
                file.outputStream().use { out ->
                    val bytes = ByteArray(32768)
                    var size = 0L
                    while (true) {
                        val n = input.read(bytes)
                        if (n < 0) break
                        size += n
                        if (size > 40L * 1024 * 1024) throw IOException()
                        out.write(bytes, 0, n)
                    }
                }
            }
            return file
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    private fun correct(text: String, qr: BigDecimal?, apply: (Receipt) -> Unit) {
        val edit = Sheet(host, "Текст чека")
        edit.text("Каждый товар с новой строки. Например, «Яблоки 0.75 × 120.00 = 90.00».")
        val field = edit.body.put(host.input("Товары и итог", text, lines = 14, limit = 60000), top = 12)
        edit.action("Проверить") {
            if (field.value.isBlank()) field.invalid("Введите текст чека")
            else {
                edit.close()
                val value = field.value
                review(ReceiptImage.Scan(value,null,parseReceipt(value,qr)), apply, manual = true)
            }
        }
        edit.show()
    }

    private fun review(scan: ReceiptImage.Scan, apply: (Receipt) -> Unit,
                       manual: Boolean = false) {
        val result = scan.receipt
        val sheet = Sheet(host, "Проверьте чек")
        val total = result.total
        if (result.refund) {
            sheet.text("Это не чек покупки. Возврат нельзя записать как новый расход.")
            if (total!=null) sheet.body.put(host.figure(total.rubles(),27),top=10)
            sheet.action("Сканировать заново") { sheet.close(); start(apply) }
            sheet.show()
            return
        }
        val printed=result.printedConflict
        if (printed!=null && total!=null) {
            sheet.text("Возможно, в кадре два чека. QR-код и напечатанный итог различаются. Выберите нужную сумму или переснимите один чек для переноса товаров.")
            sheet.body.put(host.button("По QR-коду · ${total.rubles()}") {
                sheet.close()
                apply(Receipt(emptyList(),total,true))
            },top=14)
            sheet.body.put(host.button("По тексту · ${printed.rubles()}") {
                sheet.close()
                apply(Receipt(emptyList(),printed))
            },top=10)
            sheet.action("Сканировать заново") { sheet.close(); start(apply) }
            sheet.show()
            return
        }
        if (total != null) {
            sheet.text(when {
                result.fiscal -> "Итог из QR-кода"
                else -> "Итог в чеке"
            })
            sheet.body.put(host.figure(total.rubles(), 27), top = 5)
        }
        if (result.rounding!=null) {
            sheet.text("Округление или скидка ${result.rounding.rubles()} учтены в стоимости самой дорогой позиции. Цена за единицу сохранена.")
        }
        if (result.items.isNotEmpty()) {
            if (!manual && scan.balanced)
                sheet.text("Суммы сходятся. Проверьте названия и количество товаров.")
            if (result.mismatch) {
                sheet.body.put(host.label("Сумма товаров не совпала с итогом. Можно перенести только итог или исправить текст.", 15, coral), top = 14)
            }
            if (!result.mismatch) sheet.caption("Товары · ${result.items.size}")
            if (!result.mismatch) for (p in result.items) {
                sheet.body.divider(10)
                sheet.body.put(host.label(p.name, 16, ink, true), top = 9)
                sheet.text(p.description())
            }
            if (total == null) sheet.body.put(host.label("Итог не найден. Список товаров может быть неполным.",15,coral),top=14)
            if (!result.mismatch) {
                sheet.action("Перенести товары · ${result.subtotal.rubles()}") {
                    fun transfer() { sheet.close(); apply(result) }
                    if (total != null || manual) transfer()
                    else host.confirm("Все товары на месте?", "Итог чека не найден. В расход попадёт сумма строк ${result.subtotal.rubles()}.", "Перенести") { transfer() }
                }
            }
        } else {
            sheet.text(if (total == null) "Товары и сумма не найдены. Снимите QR-код крупнее или переснимите весь чек."
                else "Товары не найдены. Для получения списка сфотографируйте весь чек вместе с названиями и ценами.")
        }
        if (total != null && (result.items.isEmpty() || result.mismatch)) {
            sheet.body.put(host.button("Только сумма · ${total.rubles()}", true) {
                sheet.close()
                apply(Receipt(emptyList(), total, result.fiscal))
            }, top = 12)
        }
        sheet.body.put(host.button("Исправить текст") {
            sheet.close()
            correct(scan.text, result.total.takeIf { result.fiscal }, apply)
        }, top = 10)
        sheet.body.put(host.button("Сканировать заново") { sheet.close(); start(apply) }, top = 10)
        sheet.show()
    }

    fun destroy() {
        discard()
        worker.shutdown()
    }

    private companion object {
        const val CAMERA = 151
        const val IMAGE = 152
    }
}
