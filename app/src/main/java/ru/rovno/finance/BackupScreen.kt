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
internal fun MainActivity.keyInput() = input("Ключ восстановления").apply {
    inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
    isSaveEnabled = false
    importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
}
private fun MainActivity.showRecovery(then: () -> Unit) {
    if(!copies.contains("seed")) copies.edit().putString("seed",keyText(ByteArray(32).also { SecureRandom().nextBytes(it) })).commit()
    val key = runCatching { keyText(copyKey()) }.getOrNull() ?: return message("Ключ устройства недоступен")
    recoveryDialog(key) {
        copies.edit().putBoolean("ready",true).apply()
        then()
    }
}

internal fun MainActivity.recoveryDialog(key:String, then:()->Unit) {
    val sheet = Sheet(this,"Ключ восстановления")
    sheet.secure()
    sheet.text("Сохраните ключ отдельно от телефона и файла. Он открывает копии этого устройства и позволяет сбросить PIN. Никому его не передавайте.")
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
    val confirm = sheet.action("Я сохранил ключ") {
        if(check.text.toString().trim()!=key.takeLast(6)) return@action message("Проверьте последние 6 символов")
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

internal fun MainActivity.backupSettings(box: LinearLayout) {
    val last = copies.getLong("last",0)
    val auto = autoCopies()
    box.put(label(if(last==0L) "Копий пока нет" else "Последняя копия · "+stamp(last),14,muted),top=8)
    if(copies.getBoolean("error",false)) box.put(label("Не удалось сохранить копию. Проверьте доступ к папке.",14,coral),top=8)
    fun choose(code: Int) {
        val intent = when(code) {
            DIRECTORY -> Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            IMPORT -> Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
            else -> Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"Rovno-${System.currentTimeMillis()}.rovno")
        }
        runCatching { startActivityForResult(intent,code) }.onFailure { message("Выбор файла недоступен") }
    }
    fun begin(code: Int) {
        if(copies.getBoolean("ready",false)) choose(code) else showRecovery { choose(code) }
    }
    box.put(financeSwitch("Автоматическое резервное сохранение",auto).apply {
        setOnCheckedChangeListener { _, on ->
            if(on==auto) return@setOnCheckedChangeListener
            isChecked = auto
            if(on) begin(DIRECTORY) else {
                scheduleCopies(false)
                refresh(true)
            }
        }
    },top=8)
    box.put(label("Ежедневно · 7 последних копий в выбранной папке. Для защиты от потери телефона храните копию и на другом устройстве.",14,muted))
    box.put(button("Создать копию",true) { begin(EXPORT) },top=12)
    box.put(button("Восстановить из файла") { choose(IMPORT) },top=8)
    box.put(button("Ключ восстановления") { showRecovery {} },top=8)
    if(auto) box.put(button("Изменить папку") { choose(DIRECTORY) },top=8)
}

internal fun MainActivity.copyResult(code: Int, uri: Uri): Boolean {
    if(code !in DIRECTORY..IMPORT) return false
    if(code==IMPORT) {
        val prompt = Sheet(this,"Открыть копию")
        prompt.text("Введите ключ с устройства, на котором создан файл.")
        val input = prompt.body.put(keyInput(),top=10)
        prompt.action("Проверить копию") {
            val key = runCatching { parseKey(input.text.toString()) }.getOrNull()
                ?: return@action message("Проверьте ключ восстановления")
            prompt.commit({
                try {
                    val bytes = loadCopy(uri)
                    bytes to readCopy(bytes,key)
                } catch (_: Exception) { throw UserError("Неверный ключ или повреждённый файл") }
            }) { (bytes,info) ->
                val dialog = Sheet(this,"Заменить данные?")
                dialog.text("Копия от ${stamp(info.time)}\nОпераций — ${info.rows}\nБаланс — ${amountText(info.balance)}")
                dialog.text("Все текущие записи будут заменены, включая изменения после этой даты. Сначала сохраните их отдельно. PIN этого телефона сохранится.")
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
