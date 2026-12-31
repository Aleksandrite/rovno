package ru.rovno.finance

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.Context
import android.content.Intent
import android.location.Location
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.widget.LinearLayout
import java.util.Locale
import kotlin.math.ceil

internal val Geotag.coordinates get() = String.format(Locale.ROOT, "%.6f, %.6f", latitude, longitude)
internal fun accuracyText(meters: Float) = if (meters < 1000)
    "Точность ±${ceil(meters).toInt()} м" else String.format(russian, "Точность ±%.1f км", meters / 1000)

internal fun MainActivity.showGeotag(sheet: Sheet, point: Geotag, sub: () -> String) {
    val line = sheet.body.put(row().apply {
        background = shape(field, 15)
        pad(14, 12)
        contentDescription = "Открыть геометку"
        tap { openPin(point,sub()) }
    }, top = 14)
    line.put(icon(R.drawable.ic_location, blue, 22, description = "Геометка"), 22.dp, 22.dp)
    val info = line.put(column(), 0, wrap, 1f, left = 10)
    info.put(figure(point.pin.coordinates, 16))
    val status = if (point.manual!=null) "Уточнено вручную" else accuracyText(point.accuracyMeters)
    info.put(label(status, 13, muted), top = 4)
    info.put(label("Открыть на карте", 14, blue,true),top=5)
    line.put(icon(R.drawable.ic_next,blue,18),18.dp,18.dp)
}

/** A short foreground search owned by a single new expense, never by the history list. */
internal class ExpenseLocation(private val host: MainActivity, private val editor: Sheet, parent: LinearLayout) {
    companion object {
        const val REQUEST = 704
        private const val ASKED = "expense_location_asked"
    }

    private val probe = LocationProbe(host)
    private val timer = Handler(Looper.getMainLooper())
    private val permissions = host.getPreferences(Context.MODE_PRIVATE)
    init { parent.divider().setBackgroundColor(FinanceStyle.border) }
    private val line = parent.put(host.row().apply { minimumHeight = 63.dp })
    private val pin = line.put(host.icon(R.drawable.ic_location, FinanceStyle.accent, 21), 21.dp, 21.dp)
    private val info = line.put(host.column().apply { pad(0, 7) }, 0, wrap, 1f, left = 10)
    private val status = host.label("", 12, FinanceStyle.secondary).financeFont(540)
    private val toggle = line.put(host.financeSwitch("", true).apply {
        contentDescription = "Прикрепить геометку"
    }, wrap)
    private var foreground = false
    private var searching = false
    private var pending: Sheet? = null
    private var onSave: ((Geotag?) -> Unit)? = null

    init {
        info.put(host.label("Геометка", 15, 0xffd2d3e2.toInt()).financeFont(550))
        info.put(status, top = 3)
        toggle.setOnCheckedChangeListener { _, _ -> refresh() }
        editor.onDismiss {
            if (host.locationEditor === this) host.locationEditor = null
            onSave = null
            pending?.close()
            pending = null
            pause()
        }
    }

    fun resume() {
        if (!editor.showing || host.isFinishing || host.isDestroyed) return
        foreground = true
        refresh()
    }

    fun permissionChanged() {
        if (foreground) refresh()
    }

    fun pause() {
        foreground = false
        // Never keep a listener alive while the camera, file picker or another app is open.
        stop()
        if (pending?.showing == true) complete(null)
    }

    private fun stop() {
        timer.removeCallbacksAndMessages(null)
        searching = false
        probe.clear()
    }

    private fun explain(text: String, color: Int = muted, action: (() -> Unit)? = null) {
        status.text = text
        status.setTextColor(color)
        pin.setColorFilter(if (toggle.isChecked) FinanceStyle.accent else muted)
        if (action == null) {
            info.setOnClickListener(null)
            info.isClickable = false
            info.isFocusable = false
            info.foreground = null
        } else info.tap(action)
    }

    private fun settings(intent: Intent) {
        try { host.startActivity(intent) }
        catch (_: RuntimeException) { host.message("Откройте настройки местоположения телефона") }
    }

    private fun request() {
        permissions.edit().putBoolean(ASKED, true).apply()
        try {
            host.requestPermissions(arrayOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION), REQUEST)
        } catch (_: RuntimeException) { permissionHint() }
    }

    private fun permissionHint() {
        explain("Разрешить доступ к геопозиции", FinanceStyle.accent) {
            if (host.shouldShowRequestPermissionRationale(ACCESS_COARSE_LOCATION)) request()
            else settings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${host.packageName}")))
        }
    }

    private fun refresh() {
        stop()
        if (!foreground || !editor.showing) return
        when {
            !toggle.isChecked -> explain("Без геометки")
            !probe.enabled -> explain("Включить геолокацию на телефоне", FinanceStyle.accent) {
                settings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
            !probe.permitted -> {
                permissionHint()
                if (!permissions.getBoolean(ASKED, false)) request()
            }
            else -> {
                searching = probe.start(::update)
                if (searching) timer.postDelayed({
                    searching = false
                    probe.stop()
                    update()
                }, 25_000L)
                update()
            }
        }
    }

    private fun update() {
        if (!foreground || !editor.showing || !toggle.isChecked) return
        val point = probe.current()
        if (pending != null) {
            if (point != null || !probe.enabled || !probe.permitted) complete(point)
            return
        }
        when {
            !probe.enabled || !probe.permitted -> refresh()
            point != null -> {
                explain(accuracyText(point.accuracy), green)
                timer.removeCallbacks(expire)
                val age = (SystemClock.elapsedRealtimeNanos() - point.elapsedRealtimeNanos) / 1_000_000L
                timer.postDelayed(expire, (FIX_LIFETIME_MS - age + 1).coerceAtLeast(1L))
            }
            searching -> explain("Определяем место…")
            else -> explain("Место не определено · Повторить", blue, ::refresh)
        }
    }

    private val expire = Runnable { update() }

    // Recheck the device switch and the age at the actual save, including long receipt edits.
    fun save(ready: (Geotag?) -> Unit) {
        if (pending != null) return
        onSave = ready
        if (!toggle.isChecked || !foreground || !probe.enabled || !probe.permitted) {
            complete(null)
            return
        }
        val point = probe.current()
        if (point != null) {
            complete(point)
            return
        }
        if (!searching && !probe.start(::update)) {
            complete(null)
            return
        }
        val wait = Sheet(host, "Определяем место покупки")
        pending = wait
        wait.text("Если за 5 секунд не удастся получить координаты, расход сохранится без геометки.")
        wait.action("Сохранить без геометки") { complete(null) }
        wait.onDismiss {
            if (pending === wait) {
                pending = null
                onSave = null
                refresh()
            }
        }
        wait.show()
        timer.removeCallbacksAndMessages(null)
        timer.postDelayed({ complete(probe.current()) }, 5_000L)
    }

    private fun complete(point: Location?) {
        val save = onSave ?: return
        val dialog = pending
        val proceed = editor.showing && dialog?.showing != false
        pending = null
        onSave = null
        stop()
        dialog?.close()
        if (!proceed) return
        val tag = point?.takeIf { it.isFresh() }?.let {
            Geotag(it.latitude, it.longitude, it.accuracy, it.time)
        }
        save(tag)
    }
}
