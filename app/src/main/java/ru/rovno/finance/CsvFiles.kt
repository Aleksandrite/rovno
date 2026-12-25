package ru.rovno.finance

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.view.View
import java.io.IOException
import java.io.InputStreamReader
import java.time.LocalDate
import java.time.YearMonth

private const val OPEN_CSV = 101
private const val CREATE_CSV = 102

fun MainActivity.csvPanel(): View = panel().apply {
    pad(16, 16)
    put(label("Операции в CSV", 19, ink, true))
    put(label("Импорт из «Экономистера» и «Ровно». Экспорт всех операций с комментариями и товарами.", 14, muted), top = 7)
    val actions = put(row(), top = 14)
    actions.put(button("Импорт", true) { selectCsv(false) }, 0, wrap, 1f)
    actions.put(button("Экспорт") { selectCsv(true) }, 0, wrap, 1f, left = 10)
}

private fun MainActivity.selectCsv(export: Boolean) {
    val intent = Intent(if (export) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        // File managers on EMUI may report CSV as text/plain or application/vnd.ms-excel.
        type = if (export) "text/csv" else "*/*"
        if (export) putExtra(Intent.EXTRA_TITLE, "Rovno-${LocalDate.now()}.csv")
    }
    try {
        startActivityForResult(intent, if (export) CREATE_CSV else OPEN_CSV)
    } catch (_: ActivityNotFoundException) {
        message("На устройстве нет приложения для выбора файлов")
    }
}

fun MainActivity.handleCsvFile(request: Int, uri: Uri) {
    if (uri.scheme != "content") { message("Выберите файл в системном проводнике"); return }
    val resolver = contentResolver
    when (request) {
        OPEN_CSV -> query({
            val stream = resolver.openInputStream(uri) ?: throw IOException()
            val rows = stream.use { readCsv(InputStreamReader(it, Charsets.UTF_8.newDecoder())) }
            rows to previewImport(rows)
        }) { (rows, preview) -> showImport(rows, preview) }
        CREATE_CSV -> query({
            val stream = resolver.openOutputStream(uri, "wt") ?: throw IOException()
            stream.bufferedWriter(Charsets.UTF_8).use { exportCsv(it) }
        }) { count -> message("CSV сохранён. Операций в файле — $count") }
    }
}

private fun MainActivity.showImport(rows: List<Entry>, preview: ImportPreview) {
    val sheet = Sheet(this, "Импорт CSV")
    val body = sheet.body
    if (preview.additions.isEmpty()) {
        sheet.text(if (rows.isEmpty()) "В файле нет операций." else "Все операции из файла уже есть в истории.")
        sheet.action("Закрыть") { sheet.close() }
        sheet.show()
        return
    }
    val start = preview.additions.minOf { it.time }.toLocalDate()
    val end = preview.additions.maxOf { it.time }.toLocalDate()
    sheet.text(if (start == end) start.format(dateFormat) else "${start.format(dateFormat)} — ${end.format(dateFormat)}")
    fun line(title: String, data: String, color: Int = ink) {
        val row = body.put(row().apply { pad(0, 9) })
        row.put(label(title, 15, muted), wrap)
        row.put(figure(data, 16, color, Gravity.END), 0, wrap, 1f, left = 12)
    }
    line("Новые операции", preview.additions.size.toString())
    line("Новые категории", preview.newCategories.toString())
    line("Уже в истории", preview.skipped.toString())
    body.divider(6)
    line("Доходы", preview.totals.income.rubles(), green)
    line("Расходы", preview.totals.expense.rubles(), coral)
    line("Изменение баланса", preview.totals.balance.signedRubles(), blue)
    sheet.text("Совпадения будут пропущены. Существующие записи останутся без изменений.")
    sheet.action("Импортировать") {
        sheet.commit({ importCsv(rows) }) { result ->
            message("Добавлено операций — ${result.additions.size}")
            go(Page.HOME, at = Period(YearMonth.from(end)))
        }
    }
    body.put(button("Отмена") { sheet.close() }, top = 10)
    sheet.show()
}
