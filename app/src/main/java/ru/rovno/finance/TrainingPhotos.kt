package ru.rovno.finance

import android.content.SharedPreferences
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.ImageView
import java.io.File
import java.io.IOException
import java.util.UUID

/** An opt-in local collection. Rotating the consent token invalidates in-flight scans. */
internal class TrainingPhotos(private val context: Context) {
    private val prefs = context.getSharedPreferences("receipt_consent", Context.MODE_PRIVATE)
    private val dir = File(context.noBackupFilesDir, "samples")
    val token get() = prefs.getString(CONSENT, null)
    val legacy get() = prefs.contains("manual_share_v1")
    val enabled get() = token != null

    fun files(): List<File> = if (!enabled && !legacy) emptyList() else
        dir.listFiles()?.filter { it.isFile && pattern.matches(it.name) }
            ?.sortedByDescending { it.lastModified() }.orEmpty()

    fun allow() = synchronized(lock) {
        if (!enabled) {
            prefs.edit().remove("manual_share_v1").putString(CONSENT, UUID.randomUUID().toString())
                .putLong("since", System.currentTimeMillis()).apply()
        }
    }

    fun revoke() = synchronized(lock) {
        prefs.edit().clear().apply()
        clear()
    }

    private fun clear() {
        dir.listFiles()?.forEach { remove(it) }
    }

    fun remove(file: File) = synchronized(lock) {
        require(file.parentFile == dir)
        prefs.edit().remove(file.name).apply()
        context.cancelUpload(file)
        context.revokeUriPermission(ReceiptProvider.uri(context, file), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        file.delete()
    }

    fun resolve(name: String): File? = if (enabled && pattern.matches(name))
        File(dir, name).takeIf { it.isFile } else null

    // Re-encode pixels, never the source EXIF, filename, location, OCR or ledger data.
    fun add(session: String?, image: Bitmap) {
        if (session == null || token != session) return
        val temp = File.createTempFile("training", ".part", context.cacheDir)
        try {
            temp.outputStream().use {
                if (!image.compress(Bitmap.CompressFormat.JPEG, 92, it)) throw IOException()
            }
            synchronized(lock) {
                if (session != token) return
                if (!dir.isDirectory && !dir.mkdirs()) throw IOException()
                val saved = File(dir, "sample-${UUID.randomUUID()}.jpg")
                if (!temp.renameTo(saved)) throw IOException()
                prefs.edit().putString(saved.name, Delivery.WAITING.name).apply()
                files().filterNot { it == saved }.drop(29).forEach { remove(it) }
                context.queueUpload(saved, fresh = true)
            }
        } finally { temp.delete() }
    }

    fun status(file: File) = when (prefs.getString(file.name, null)) {
        Delivery.SENT.name -> Delivery.SENT
        Delivery.RETRY.name -> Delivery.RETRY
        Delivery.WAITING.name -> Delivery.WAITING
        Delivery.REJECTED.name -> Delivery.REJECTED
        else -> Delivery.LOCAL
    }

    fun pending(file: File, session: String): Boolean {
        if (session != token || resolve(file.name) != file) return false
        return when (status(file)) {
            Delivery.WAITING, Delivery.RETRY -> true
            else -> false
        }
    }

    fun record(file: File, session: String, result: Delivery) = synchronized(lock) {
        if (!pending(file, session)) return@synchronized false
        prefs.edit().putString(file.name, result.name).apply()
        true
    }

    fun resumeUploads() = synchronized(lock) {
        val session = token ?: return@synchronized
        for (file in files()) if (pending(file, session)) context.queueUpload(file)
    }

    fun observe(sheet: Sheet, refresh: () -> Unit) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refresh() }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        sheet.onDismiss { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    private companion object {
        val lock = Any()
        val pattern = Regex("sample-[0-9a-f-]{36}[.]jpg")
    }
}

internal fun MainActivity.trainingSettings(body: android.widget.LinearLayout) {
    val hero = settingsHero(body, "Обучение модели", "Фото чеков", "", "fin:camera")
    hero.put(communityCounter(), top = 5)
    val options = settingPanel(body)
    val summary = column()
    fun update() {
        summary.removeAllViews()
        if (samples.enabled || samples.legacy) {
            if (samples.legacy) settingsHint(summary, "Прежние снимки остались на телефоне. Они не попадут в очередь отправки.")
            settingRow(settingPanel(summary), R.drawable.ic_gallery, "Посмотреть снимки",
                "На телефоне · ${samples.files().size} из 30") { reviewSamples() }
        }
        if (samples.legacy) summary.put(button("Удалить прежние копии", danger = true) {
            confirm("Удалить копии?", "Оригиналы и операции сохранятся.", "Удалить") {
                samples.revoke()
                update()
            }
        }, top = 10)
    }
    lateinit var control: android.widget.Switch
    control = settingSwitch(options, R.drawable.settings_upload, "Отправлять фото чеков", samples.enabled,
        "Для улучшения распознавания товаров и цен.") { checked ->
        if (checked && !samples.enabled) {
            consentDialog {
                control.isChecked = samples.enabled
                update()
            }
        } else if (!checked && samples.enabled) {
            samples.revoke()
            update()
            message("Согласие отозвано. Копии для обучения удалены")
        }
    }
    body.put(label("Сканер работает без отправки фото. Отключение удалит местные копии. Отправленные файлы останутся у получателя.", 14, muted), top = 12)
    body.put(summary)
    update()
}

private fun MainActivity.consentDialog(sync: () -> Unit) {
    val sheet = Sheet(this, "Фотографии чеков")
    sheet.onClosing = sync
    sheet.text("Помогите улучшить распознавание товаров и цен. Сканер работает и без этого разрешения.")
    val info = settingPanel(sheet.body)
    settingRow(info, R.drawable.settings_upload, "Кому отправляются фото",
        "На сервер разработчика «Ровно» автоматически после съёмки или выбора файла в сканере. Без связи отправка повторится позже.")
    settingRow(info, R.drawable.ic_gallery, "Что хранится на телефоне",
        "До 30 последних фото, включая нераспознанные. Старые заменяются. Из галереи читаются только выбранные снимки.")
    settingRow(info, R.drawable.ic_eye, "Что видно на снимке",
        "Метаданные удаляются. На фото могут остаться текст, лица и QR-коды.")
    sheet.text("При отключении удалятся местные копии. Уже отправленные файлы останутся у получателя.")
    sheet.action("Разрешить автоотправку") {
        samples.allow()
        sheet.close()
    }
    sheet.body.put(button("Отмена") { sheet.close() }, top = 10)
    sheet.show()
}

internal fun MainActivity.reviewSamples() {
    val sheet = Sheet(this, "Снимки для обучения")
    val list = samples.files().toMutableList()
    if (list.isEmpty()) {
        settingsHero(sheet.body, "Сканер", "Снимков пока нет", "Здесь появятся новые чеки после сканирования.", "fin:camera")
        sheet.financeAction("Готово") { sheet.close() }
        sheet.show()
        return
    }
    val count = sheet.body.put(label("", 15, muted))
    val image = sheet.body.put(ImageView(this).apply {
        background = shape(FinanceStyle.bar, 18, FinanceStyle.border)
        clipToOutline = true
        pad(10)
        scaleType = ImageView.ScaleType.FIT_CENTER
        contentDescription = "Предпросмотр чека"
    }, fill, 290.dp, top = 10)
    var index = 0
    val buttons = sheet.body.put(row(), top = 10)
    val status = sheet.body.put(label("", 15, blue, true), top = 14)
    fun updateStatus() {
        val delivery = samples.status(list.getOrNull(index) ?: return)
        status.text = delivery.label
        status.setTextColor(when (delivery) {
            Delivery.SENT -> green
            Delivery.REJECTED -> coral
            else -> blue
        })
    }
    samples.observe(sheet, ::updateStatus)
    fun display() {
        val file = list[index]
        count.text = "Снимок ${index + 1} из ${list.size}"
        image.setImageDrawable(null)
        updateStatus()
        query({ BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 2 }) }) { preview ->
            if (sheet.showing && list.getOrNull(index) == file) {
                image.setImageBitmap(preview)
                if (preview == null) message("Не удалось открыть снимок")
            }
        }
    }
    if (list.size > 1) {
        buttons.put(button("Назад") { index = (index + list.size - 1) % list.size; display() }, 0, wrap, 1f)
        buttons.put(button("Далее") { index = (index + 1) % list.size; display() }, 0, wrap, 1f, left = 10)
    }
    sheet.body.put(button("Удалить копию", danger = true) {
        val file = list[index]
        confirm("Удалить копию?", "Снимок удалится с телефона. Операция и уже отправленные файлы сохранятся.", "Удалить с телефона") {
            if (!samples.remove(file)) return@confirm message("Не удалось удалить копию")
            list.removeAt(index)
            if (list.isEmpty()) sheet.close()
            else { index = index.coerceAtMost(list.lastIndex); display() }
            refresh(true)
        }
    }, top = 10)
    sheet.show()
    display()
}
