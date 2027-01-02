package ru.rovno.finance

import android.content.Intent
import android.net.Uri
import android.view.Gravity
import android.widget.LinearLayout
import java.security.SecureRandom
import java.text.DateFormat
import java.util.Date

private const val DIRECTORY = 6101
private const val EXPORT = 6102
private const val IMPORT = 6103
private fun stamp(ms: Long) = DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(ms))
internal fun MainActivity.backupSummary(): String {
    val last = copies.getLong("last", 0)
    return when {
        copies.getBoolean("error", false) -> "Не удалось сохранить копию"
        last == 0L -> "Копий пока нет"
        else -> stamp(last) + if (autoCopies()) " · ежедневно" else ""
    }
}

internal fun MainActivity.keyInput() = input("Ключ восстановления").apply {
    inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
    isSaveEnabled = false
    importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
}
private fun MainActivity.showRecovery(cancel: () -> Unit = {}, then: () -> Unit) {
    if(!copies.contains("seed")) copies.edit().putString("seed",keyText(ByteArray(32).also { SecureRandom().nextBytes(it) })).commit()
    val key = runCatching { keyText(copyKey()) }.getOrNull()
    if (key == null) {
        cancel()
        return message("Ключ устройства недоступен")
    }
    recoveryDialog(key, cancel) {
        copies.edit().putBoolean("ready",true).apply()
        then()
    }
}

internal fun MainActivity.recoveryDialog(key:String, cancel: () -> Unit = {}, then:()->Unit) {
    val sheet = Sheet(this,"Ключ восстановления")
    sheet.secure()
    sheet.onClosing = cancel
    settingsHint(sheet.body, "Сохраните ключ отдельно от телефона и файла. Он открывает копии этого устройства и позволяет сбросить PIN. Никому его не передавайте.")
    sheet.body.put(label(key,16,blue,true,Gravity.CENTER).apply {
        typeface = android.graphics.Typeface.MONOSPACE
        background = FinanceStyle.inputBox()
        pad(12)
        setTextIsSelectable(true)
    },top=16)
    sheet.body.put(button("Скопировать ключ") {
        val clip = android.content.ClipData.newPlainText("Ключ восстановления",key)
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            clip.description.extras = android.os.PersistableBundle().apply {
                putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE,true)
            }
        }
        getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(clip)
        message("Ключ скопирован")
    },top=10)
    sheet.caption("Последние 6 символов для подтверждения")
    sheet.body.put(label(key.takeLast(6),24,blue,true,Gravity.CENTER).apply {
        typeface = android.graphics.Typeface.MONOSPACE
        letterSpacing = .16f
    },top=8)
    sheet.text("Введите эти символы с учётом регистра.")
    val check = sheet.body.put(keyInput().apply { hint = "6 символов" },top=8)
    val confirm = sheet.financeAction("Я сохранил ключ") {
        if(check.text.toString().trim()!=key.takeLast(6)) return@financeAction message("Проверьте последние 6 символов")
        sheet.onClosing = null
        sheet.close()
        then()
    }
    fun update() {
        confirm.isEnabled = check.text.toString().trim()==key.takeLast(6)
        confirm.alpha = if(confirm.isEnabled) 1f else .4f
    }
    check.watch { update() }
    update()
    sheet.show()
}

private object AutoCopySwitch

internal fun MainActivity.cancelFolderSelection(code: Int) {
    if (code == DIRECTORY) {
        content.findViewWithTag<android.widget.Switch>(AutoCopySwitch)?.isChecked = autoCopies()
    }
}

internal fun MainActivity.backupSettings(box: LinearLayout) {
    val last = copies.getLong("last",0)
    val auto = autoCopies()
    val failed = copies.getBoolean("error", false)
    settingsHero(box, "Последняя копия", if (last == 0L) "Копий пока нет" else stamp(last),
        when {
            failed -> "Ошибка сохранения"
            last == 0L -> "Создайте первую копию данных"
            else -> "Сохранена и проверена"
        }, "fin:box")
    if (failed) settingsHint(box, "Не удалось записать файл. Проверьте доступ к папке или выберите другую.", true)
    fun choose(code: Int) {
        val intent = when(code) {
            DIRECTORY -> Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            IMPORT -> Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
            else -> Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"Rovno-${System.currentTimeMillis()}.rovno")
        }
        runCatching { startActivityForResult(intent,code) }.onFailure { cancelFolderSelection(code); message("Выбор файла недоступен") }
    }
    fun begin(code: Int) {
        if(copies.getBoolean("ready",false)) choose(code) else showRecovery({ cancelFolderSelection(code) }) { choose(code) }
    }
    val options = settingPanel(box)
    val folder = column().apply { visibility = if (auto) android.view.View.VISIBLE else android.view.View.GONE }
    val control = settingSwitch(options, R.drawable.ic_time, "Автокопирование", auto,
        "Ежедневно · 7 последних копий в выбранной папке.") { on ->
        if (on != autoCopies()) {
            if (on) {
                begin(DIRECTORY)
            } else {
                scheduleCopies(false)
                folder.visibility = android.view.View.GONE
            }
        }
    }
    control.tag = AutoCopySwitch
    options.put(folder)
    if (auto) {
        settingRow(folder, R.drawable.settings_folder, "Изменить папку") { choose(DIRECTORY) }
    }
    box.put(button("Создать копию",true) { begin(EXPORT) },top=14)
    val actions = settingPanel(box)
    settingRow(actions, R.drawable.ic_history, "Восстановить из файла") { choose(IMPORT) }
    settingRow(actions, R.drawable.settings_key, "Ключ восстановления") { showRecovery {} }
    settingsHint(box, "Храните ещё одну копию на другом устройстве, а ключ — отдельно от телефона и файла.")

}

internal fun MainActivity.copyResult(code: Int, uri: Uri): Boolean {
    if(code !in DIRECTORY..IMPORT) return false
    if(code==IMPORT) {
        val prompt = Sheet(this,"Открыть копию")
        prompt.secure()
        prompt.text("Введите ключ с устройства, на котором создан файл.")
        val input = prompt.body.put(keyInput(),top=10)
        prompt.financeAction("Проверить копию") {
            val key = runCatching { parseKey(input.text.toString()) }.getOrNull()
                ?: return@financeAction message("Проверьте ключ восстановления")
            prompt.commit({
                try {
                    val bytes = loadCopy(uri)
                    bytes to readCopy(bytes,key)
                } catch (_: Exception) { throw UserError("Неверный ключ или повреждённый файл") }
            }) { (bytes,info) ->
                val dialog = Sheet(this,"Заменить данные?")
                settingsHero(dialog.body, "Копия от ${stamp(info.time)}", amountText(info.balance),
                    "Баланс · операций — ${info.rows}", "fin:wallet")
                settingsHint(dialog.body, "Все текущие записи будут заменены. Изменения после создания копии будут потеряны. Сохраните их отдельно. PIN этого телефона сохранится.", true)
                dialog.action("Заменить данные",true) {
                    dialog.commit({
                        try { readCopy(bytes,key,this) }
                        catch (_: Exception) { throw UserError("Проверка данных не пройдена. Замена отменена") }
                    }) {
                        restoreOptions(it.flags)
                        copies.edit().remove("last").putLong("since",System.currentTimeMillis()).apply()
                        message("Данные восстановлены")
                        recreate()
                    }
                }
                dialog.body.put(button("Отмена") { dialog.close() },top=8)
                dialog.show()
            }
        }
        prompt.show()
        return true
    }
    if(code==DIRECTORY) {
        try {
            contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            if(copies.getString("tree",null)!=uri.toString()) copies.edit().putString("tree",uri.toString()).remove("files").apply()
            scheduleCopies(true)
        } catch (_: Exception) {
            cancelFolderSelection(code)
            message("Выберите папку с постоянным доступом для записи")
            return true
        }
    }
    message("Создаём копию…")
    query({ saveCopy(this,uri.takeIf { code==EXPORT }) }, {
        if(code==DIRECTORY) copies.edit().putBoolean("error",true).apply()
        refresh(true)
    }) {
        message("Копия сохранена и проверена")
        refresh(true)
    }
    return true
}
