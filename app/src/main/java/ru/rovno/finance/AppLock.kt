package ru.rovno.finance

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

// A copied preferences file cannot be used to check guesses without the device key.
internal fun deviceKey(create: Boolean): SecretKey {
    val alias = "rovno.entry.v1"
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (store.getKey(alias, null) as? SecretKey)?.let { return it }
    check(create)
    return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").run {
        init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setDigests(KeyProperties.DIGEST_SHA256).build())
        generateKey()
    }
}

internal class PinStore(private val prefs: SharedPreferences,
                        private val key: (Boolean) -> SecretKey = ::deviceKey,
                        private val now: () -> Long = System::currentTimeMillis) {
    val enabled get() = prefs.contains("pinTag")
    val remaining get() = ((prefs.getLong("blockedUntil", 0) - now() + 999) / 1000).coerceIn(0, 300)

    private fun tag(digits: ByteArray, salt: ByteArray, create: Boolean): ByteArray {
        require(digits.size == 6 && digits.all { it.toInt() in 0..9 })
        return Mac.getInstance("HmacSHA256").run {
            init(key(create))
            update(salt)
            doFinal(digits)
        }
    }

    private fun reset() = prefs.edit().remove("failures").remove("blockedUntil")

    fun set(digits: ByteArray?) {
        val edit = reset()
        if (digits == null) edit.remove("pinTag")
        else {
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val record = salt + tag(digits, salt, !enabled)
            edit.putString("pinTag", Base64.encodeToString(record, Base64.NO_WRAP))
        }
        check(edit.commit())
    }

    fun verify(digits: ByteArray): Boolean {
        if (!enabled || remaining > 0) return false
        val bytes = Base64.decode(prefs.getString("pinTag", ""), Base64.NO_WRAP)
        check(bytes.size == 48)
        val actual = tag(digits, bytes.copyOf(16), false)
        val valid = MessageDigest.isEqual(bytes.copyOfRange(16, 48), actual)
        val failures = prefs.getInt("failures", 0).coerceAtMost(14) + 1
        val edit = reset()
        if (!valid) {
            edit.putInt("failures", failures)
            if (failures >= 5) edit.putLong("blockedUntil", now() + minOf(300_000L, 30_000L shl (failures - 5)))
        }
        check(edit.commit())
        return valid
    }
}

internal enum class PinAction { UNLOCK, ENABLE, CHANGE, DISABLE }

internal class AppLock(private val host: MainActivity, private val root: LinearLayout) {
    var store = PinStore(host.getSharedPreferences("access", Context.MODE_PRIVATE))
    private var gate: View? = null
    val blocking get() = gate != null
    private var clearPad: () -> Unit = {}
    val sheets = mutableSetOf<Sheet>()
    var picker: android.app.Dialog? = null
    private var leaveRecovery: (() -> Unit)? = null
    private var mode = PinAction.UNLOCK
    private var started = false
    private var pendingResult: (() -> Unit)? = null

    fun afterUnlock(action: () -> Unit) {
        if (blocking) pendingResult = action else action()
    }

    fun protect() {
        clearPad()
        if (store.enabled) show(PinAction.UNLOCK)
        else if (blocking) finish()
    }

    fun open() {
        if (store.enabled) protect() else finish()
    }

    private fun secure(on: Boolean) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        if (on) host.window.addFlags(flag) else host.window.clearFlags(flag)
    }

    private fun finish() {
        clearPad()
        val wasLocked = gate != null
        gate?.let { root.removeView(it) }
        gate = null
        leaveRecovery = null
        clearPad = {}
        if (wasLocked && host.resumed && !host.isFinishing) {
            host.resumeContent()
            host.privacy.resume()
        }
        secure(store.enabled)
        for (i in 0 until root.childCount) root.getChildAt(i).visibility = View.VISIBLE
        host.syncNavigation()
        sheets.toList().forEach { it.reveal() }
        if (!started) {
            started = true
            host.refresh()
        } else if (mode != PinAction.UNLOCK) host.refresh(true)
        val result = pendingResult
        pendingResult = null
        result?.invoke()
    }

    fun back() {
        leaveRecovery?.let { it(); return }
        if (mode == PinAction.UNLOCK) host.moveTaskToBack(true) else finish()
    }

    fun show(action: PinAction) = with(host) {
        if (action == PinAction.ENABLE && store.enabled) return@with
        clearPad()
        leaveRecovery = null
        mode = action
        secure(true)
        host.privacy.pause()
        host.locationEditor?.pause()
        host.foregroundMaps = false
        picker?.dismiss()
        sheets.toList().forEach { it.conceal() }
        gate?.let { root.removeView(it) }
        for (i in 0 until root.childCount) root.getChildAt(i).visibility = View.GONE
        val code = ByteArray(6)
        var first: ByteArray? = null
        var checking = store.enabled
        var size = 0
        val panel = column().apply {
            gravity = Gravity.CENTER
            pad(26, 34)
            put(settingsShield(), 68.dp, 75.dp)
            if (action == PinAction.UNLOCK) put(label("Ровно", 24, ink, true, Gravity.CENTER).financeFont(760), top = 12)
        }
        val prompt = panel.put(label("", 22, ink, true, Gravity.CENTER).financeFont(745), top = 18)
        val dots = panel.put(label("", 23, FinanceStyle.accent, true, Gravity.CENTER).apply { letterSpacing=.07f }, top = 16)
        val status = panel.put(label("", 14, muted, false, Gravity.CENTER).apply { minLines = 2 }, top = 10)
        fun update() {
            prompt.text = when {
                action == PinAction.UNLOCK -> "Введите PIN-код"
                checking && action == PinAction.DISABLE -> "Отключить PIN-код"
                checking -> "Введите текущий PIN-код"
                first == null && action == PinAction.CHANGE -> "Введите новый PIN-код"
                first == null -> "Придумайте PIN-код"
                else -> "Повторите PIN-код"
            }
            dots.text = (1..6).joinToString("  ") { if (it <= size) "●" else "○" }
            dots.contentDescription = "Введено цифр — $size из 6"
        }
        fun reset() {
            code.fill(0)
            size = 0
            update()
        }
        clearPad = {
            first?.fill(0)
            first = null
            reset()
        }
        fun save(pin: ByteArray?) {
            store.set(pin)
            this@AppLock.finish()
            message(if (pin == null) "PIN-код отключён" else "PIN-код сохранён")
        }
        fun enter(digit: Int) {
            if (checking && store.remaining > 0) {
                status.text = "Повторите через ${store.remaining} с"
                return
            }
            status.text = ""
            code[size++] = digit.toByte()
            update()
            if (size < 6) return
            try {
                when {
                    checking && !store.verify(code) -> status.text =
                        if (store.remaining > 0) "Повторите через ${store.remaining} с" else "Неверный PIN-код"
                    action == PinAction.UNLOCK -> this@AppLock.finish()
                    action == PinAction.DISABLE -> save(null)
                    checking -> checking = false
                    first == null -> first = code.copyOf()
                    first!!.contentEquals(code) -> save(code)
                    else -> {
                        first!!.fill(0)
                        first = null
                        status.text = "Коды не совпали. Начните заново."
                    }
                }
            } catch (_: Exception) {
                status.text = "Не удалось проверить или сохранить код. Проверьте блокировку устройства."
            } finally { reset() }
        }
        update()
        if (action == PinAction.DISABLE) status.text = "Введите текущий PIN-код. Вход будет доступен без кода."
        if (action == PinAction.ENABLE) status.text = "Запомните 6 цифр. Для сброса PIN заранее сохраните ключ восстановления."
        val pad = panel.put(column(), minOf(294, resources.configuration.screenWidthDp - 48).dp, top = 8)
        for (i in 0..3) {
            val line = pad.put(row(), top = 8)
            for (j in 0..2) {
                val n = 3 * i + j + 1
                val key = when (n) {
                    10 -> View(host)
                    12 -> icon(R.drawable.ic_erase, FinanceStyle.accent, 24, 58, description = "Стереть цифру").apply {
                        tap { if (size > 0) code[--size] = 0; update() }
                    }
                    else -> label((n % 11).toString(), 24, ink, true, Gravity.CENTER).apply {
                        background = shape(FinanceStyle.bar, 18, FinanceStyle.border)
                        financeFont(660)
                        tap { enter(n % 11) }
                    }
                }
                line.put(key, 0, 58.dp, 1f, left = if (j == 0) 0 else 10)
            }
        }
        if (action != PinAction.UNLOCK) panel.put(button("Отмена") { back() }, 180.dp, top = 18)
        if (action == PinAction.UNLOCK && copies.getBoolean("ready",false)) {
            val form = panel.put(column().apply { visibility = View.GONE })
            val recovery = form.put(keyInput().apply {
                background = FinanceStyle.inputBox()
                setTextColor(ink)
            }, top = 12)
            val submit = form.put(button("Отключить PIN-код", true) {
                if (runCatching { MessageDigest.isEqual(parseKey(recovery.value), copyKey()) }.getOrDefault(false)) {
                    recovery.text.clear()
                    store.set(null)
                    this@AppLock.finish()
                    message("PIN отключён. Установите новый код в настройках.")
                } else recovery.invalid("Ключ не подходит")
            }, top = 16)
            submit.background = shape(FinanceStyle.accent, 16)
            submit.setTextColor(0xff191c32.toInt())
            form.put(button("Отмена") { this@AppLock.back() }, top = 10)
            lateinit var forgot: android.widget.TextView
            forgot = panel.put(button("Забыли PIN?") {
                reset()
                prompt.text = "Забыли PIN-код?"
                status.text = "Введите ключ восстановления этого телефона, чтобы отключить PIN и сохранить записи."
                dots.visibility = View.GONE
                pad.visibility = View.GONE
                forgot.visibility = View.GONE
                form.visibility = View.VISIBLE
                leaveRecovery = {
                    leaveRecovery = null
                    recovery.text.clear()
                    recovery.error = null
                    form.visibility = View.GONE
                    status.text = ""
                    pad.visibility = View.VISIBLE
                    dots.visibility = View.VISIBLE
                    forgot.visibility = View.VISIBLE
                    update()
                }
            }, top = 10)
        }
        gate = root.put(ScrollView(host).apply {
            setBackgroundColor(FinanceStyle.canvas)
            isFillViewport = true
            addView(panel, fill, wrap)
        }, fill, fill)
    }
}
