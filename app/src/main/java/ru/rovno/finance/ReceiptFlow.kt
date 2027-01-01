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
        val sheet = Sheet(host, "Добавить чек", finance = true)
        val guide = sheet.body.put(BalancePanel(host, finance = true).apply { pad(16) }, top = 12)
        val line = guide.put(host.row())
        line.put(host.icon(R.drawable.ic_scan, FinanceStyle.accent, 36), 36.dp, 36.dp)
        val text = line.put(host.column(), 0, wrap, 1f, left = 14)
        text.put(host.label("Один чек в кадре", 17).financeFont(690))
        text.put(host.label("Снимите весь чек или билет. Включите в кадр название, время, сумму и QR-код.", 14, FinanceStyle.secondary).financeFont(540), top = 4)
        if (host.samples.enabled) sheet.text("Автоотправка для обучения включена. Снимок будет отправлен после съёмки или выбора файла. Отключить можно в настройках.")
        val group = host.choiceGroup(sheet.body)
        fun source(title: String, icon: Int, camera: Boolean) {
            if (group.childCount > 0) group.divider().setBackgroundColor(FinanceStyle.border)
            val row = group.put(host.row().apply {
                minimumHeight = 64.dp
                pad(15, 6)
                tap { sheet.close(); launch(camera, apply) }
            })
            row.put(host.icon(icon, FinanceStyle.accent, 24), 24.dp, 24.dp)
            row.put(host.label(title, 16).financeFont(630), 0, wrap, 1f, left = 14)
            row.put(host.icon(R.drawable.ic_next, FinanceStyle.secondary, 17), 17.dp, 17.dp)
        }
        source("Сфотографировать", R.drawable.ic_camera, true)
        source("Выбрать изображение", R.drawable.ic_gallery, false)
        sheet.body.put(host.label("Перед добавлением можно проверить и исправить данные.", 14,
            FinanceStyle.secondary).financeFont(550).apply { pad(2, 8) }, top = 8)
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
        val progress = Sheet(host, "Читаю чек", finance = true)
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
                    val error = Sheet(host, "Не удалось прочитать чек", finance = true)
                    error.text("Снимите один чек крупнее при хорошем освещении или выберите другое изображение.")
                    error.financeAction("Повторить") { error.close(); start(callback) }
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

    private fun correct(text: String, code: String?, apply: (Receipt) -> Unit) {
        val edit = Sheet(host, "Текст чека", finance = true)
        edit.text("Каждый товар с новой строки. Например, «Яблоки 0.75 × 120.00 = 90.00».")
        val field = edit.body.put(host.input("Товары и итог", text, lines = 14, limit = 60000).financeFont(550).apply { background = FinanceStyle.inputBox() }, top = 12)
        edit.financeAction("Проверить") {
            if (field.value.isBlank()) field.invalid("Введите текст чека")
            else {
                edit.close()
                val value = field.value
                review(ReceiptImage.Scan(value,code), apply, manual = true)
            }
        }
        edit.show()
    }

    private fun review(scan: ReceiptImage.Scan, apply: (Receipt) -> Unit,
                       manual: Boolean = false, oneConfirmed: Boolean = false) {
        val check = ReceiptCheck(scan.receipt, scan.text, oneConfirmed)
        val result = if (check.inferred != null) check.complete() else scan.receipt
        val sheet = Sheet(host, "Проверьте чек", finance = true)
        val total = result.total
        if (result.refund) {
            sheet.text("Это не чек покупки. Возврат нельзя записать как новый расход.")
            if (total!=null) sheet.body.put(host.figure(total.rubles(),27),top=10)
            sheet.financeAction("Сканировать заново") { sheet.close(); start(apply) }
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
            sheet.financeAction("Сканировать заново") { sheet.close(); start(apply) }
            sheet.show()
            return
        }
        val details = result.details
        val ticket = details.kind == ReceiptKind.TRANSIT
        sheet.text(details.kind.title)
        details.store?.let { sheet.text("Магазин · $it") }
        details.trip?.let {
            if (it.number.isNotBlank()) sheet.text("Маршрут · ${it.number}")
            if (it.direction.isNotBlank()) sheet.text("Направление · ${it.direction}")
            if (it.to.isBlank()) sheet.text("Проверьте номер и направление в форме расхода.")
        }
        val stamp = listOfNotNull(details.date?.format(dateFormat), details.time?.format(clockFormat))
        if (stamp.isNotEmpty()) sheet.text(stamp.joinToString(" · "))
        if (total != null) {
            sheet.text(when {
                result.fiscal -> "Итог из QR-кода"
                else -> "Итог в чеке"
            })
            sheet.body.put(host.figure(total.rubles(), 30, FinanceStyle.peach).financeFont(700), top = 5)
        }
        if (result.rounding!=null) {
            sheet.text("Округление или скидка ${result.rounding.rubles()} учтены в стоимости самой дорогой позиции. Цена за единицу сохранена.")
        }
        if (!ticket) {
            val count = check.expected?.let { " из $it" }.orEmpty()
            sheet.text("Позиций · ${scan.receipt.items.size}$count на ${scan.receipt.subtotal.rubles()}")
            if (check.inferred != null) {
                val source = if (result.fiscal) "из QR-кода" else "из чека"
                sheet.text("${check.inferred.name} · ${check.inferred.cost.rubles()}. Стоимость рассчитана по разнице с итогом $source. Проверьте перед сохранением.")
            } else if (check.canComplete) {
                val rest = requireNotNull(check.difference)
                sheet.text("Не распределено ${rest.rubles()}. Введите товары по одному или оставьте остаток общей строкой «Нераспознанные товары».")
                if (check.expected == null) {
                    sheet.body.put(host.button("Пропущен один товар") {
                        sheet.close()
                        review(scan, apply, manual, oneConfirmed = true)
                    }, top = 10)
                }
                sheet.body.put(host.button("Ввести товар и сумму") {
                    host.productEditor(null, rest) { product ->
                        sheet.close()
                        review(scan.copy(receipt = result.copy(items = result.items + product)), apply, manual = true)
                    }
                }, top = 10)
                sheet.body.put(host.button("Перенести с остатком · ${rest.rubles()}") {
                    sheet.close()
                    apply(check.complete())
                }, top = 10)
            } else if (result.mismatch) {
                sheet.text("Сумма позиций превышает итог на ${requireNotNull(check.difference).abs().rubles()}. Проверьте цены и скидки.")
            }
        }
        if (result.items.isNotEmpty()) {
            if (!manual && scan.balanced && (check.expected == null || check.expected == result.items.size))
                sheet.text("Суммы сходятся. Проверьте названия и количество товаров.")
            val items = host.entryGroup(sheet.body, top = 8)
            for (p in result.items) {
                if (items.childCount > 0) items.divider().setBackgroundColor(FinanceStyle.border)
                val row = items.put(host.row().apply { minimumHeight = 62.dp })
                row.put(host.productIcon(p), 36.dp, 36.dp)
                val info = row.put(host.column().apply { pad(0, 9) }, 0, wrap, 1f, left = 12)
                info.put(host.label(p.name, 15).financeFont(640))
                info.put(host.label(p.description(), 13, FinanceStyle.secondary).financeFont(540), top = 3)
            }
            if (total == null) sheet.body.put(host.label("Итог не найден. Список товаров может быть неполным.",15,coral),top=14)
            if (!result.mismatch) {
                sheet.financeAction("Перенести товары · ${result.subtotal.rubles()}") {
                    fun transfer() { sheet.close(); apply(result) }
                    if (total != null || manual) transfer()
                    else host.confirm("Все товары на месте?", "Итог чека не найден. В расход попадёт сумма строк ${result.subtotal.rubles()}.", "Перенести") { transfer() }
                }
            }
        } else if (ticket) {
            if (total == null) sheet.text("Стоимость проезда не найдена. Укажите сумму в форме расхода.")
            sheet.financeAction(if (total == null) "Перенести поездку" else "Перенести поездку · ${total.rubles()}") {
                sheet.close()
                apply(result)
            }
        } else {
            sheet.text(if (total == null) "Товары и сумма не найдены. Снимите QR-код крупнее или переснимите весь чек."
                else "Товары не найдены. Для получения списка сфотографируйте весь чек вместе с названиями и ценами.")
        }
        if (!ticket && total != null && (result.items.isEmpty() || result.mismatch)) {
            val title = if (details.store != null || details.time != null) "Без товаров" else "Только сумма"
            sheet.financeAction("$title · ${total.rubles()}") {
                sheet.close()
                apply(result.copy(items = emptyList(), rounding = null))
            }
        }
        sheet.body.put(host.entryTool("Исправить текст", R.drawable.ic_edit), top = 12).tap {
            sheet.close()
            correct(scan.text, scan.code, apply)
        }
        sheet.body.put(host.entryTool("Сканировать заново", R.drawable.ic_scan), top = 10).tap {
            sheet.close()
            start(apply)
        }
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
