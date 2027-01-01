package ru.rovno.finance

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import java.math.BigDecimal

internal class BalancePrivacy(private val host: MainActivity) : SensorEventListener {
    private val prefs = host.getSharedPreferences("balance", Context.MODE_PRIVATE)
    private val manager = host.getSystemService(SensorManager::class.java)
    private val sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    val available get() = sensor != null
    val enabled get() = available && prefs.getBoolean("faceDown", false)
    val hidden get() = prefs.getBoolean("hidden", false)
    private var latched = false
    private var active = false
    private var downSince: Long? = null

    fun configure(enabled: Boolean) {
        prefs.edit().putBoolean("faceDown", enabled).apply()
        listen()
    }

    fun setHidden(value: Boolean, fromSettings: Boolean = false) {
        if (hidden == value) return
        prefs.edit().putBoolean("hidden", value).apply()
        listen()
        host.access.sheets.toList().forEach { it.privacyChanged?.invoke() }
        if (!host.access.blocking && !fromSettings) host.refresh(true)
    }

    fun eye(color:Int=ink) = host.roundButton(if (hidden) R.drawable.ic_eye_off else R.drawable.ic_eye,
        if (hidden) "Показать суммы" else "Скрыть суммы", { setHidden(!hidden) }, color, tint(color,32))

    fun resume() { active = true; listen() }
    fun pause() { active = false; listen() }

    private fun listen() {
        manager?.unregisterListener(this)
        downSince = null
        if (active && enabled && !host.access.blocking)
            manager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!active || !enabled || host.access.blocking) return
        if (event.values[2] > -2f) latched = false
        if (!latched && faceDown(event.values, event.timestamp)) {
            latched = true
            setHidden(!hidden)
        }
    }

    // Reject brief movement and impacts. Android Z points out of the screen.
    internal fun faceDown(v: FloatArray, time: Long): Boolean {
        if (v[2] !in -11.5f..-8.3f || v[0]*v[0] + v[1]*v[1] > 16f) {
            downSince = null
            return false
        }
        val start = downSince ?: time.also { downSince = it }
        return time - start >= 450_000_000L
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

internal fun MainActivity.amountText(value: BigDecimal, signed: Boolean = false) =
    if (privacy.hidden) HIDDEN_AMOUNT else if (signed) value.signedRubles() else value.rubles()

internal const val HIDDEN_AMOUNT = "•••• ₽"

// The layout contains only a fixed placeholder. Neither particle count nor width encodes the value.
internal class AmountVeil {
    private val brush = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val seed = kotlin.random.Random.nextInt(0, 1000)
    private val points = FloatArray(110 * 5).also { values ->
        val rng = kotlin.random.Random(seed)
        for (i in values.indices) values[i] = rng.nextFloat()
    }
    fun draw(view: Figure, canvas: android.graphics.Canvas) {
        val size = view.textSize
        val w = minOf(view.width - view.paddingLeft - view.paddingRight.toFloat(), size * 3.6f)
        if (w <= 0f) return
        val left = when (view.gravity and android.view.Gravity.HORIZONTAL_GRAVITY_MASK) {
            android.view.Gravity.RIGHT -> view.width - view.paddingRight - w
            android.view.Gravity.CENTER_HORIZONTAL -> (view.width - w) / 2f
            else -> view.paddingLeft.toFloat()
        }
        val h = minOf(size * 0.77f, view.height * 0.85f)
        val top = (view.height - h + view.paddingTop - view.paddingBottom) / 2
        val t = (android.os.SystemClock.uptimeMillis() % 60000) * (2 * Math.PI / 60000)
        val density = view.resources.displayMetrics.density
        val count = (w / density * 0.93f).toInt().coerceIn(30, 110)
        brush.color = view.currentTextColor
        for (i in 0 until count) {
            val p = i * 5
            val phase = points[p+2] * 6.283 + t * (7 + i % 9)
            val x = left + w * (0.055f + points[p] * 0.89f + 0.034f * kotlin.math.cos(phase).toFloat())
            val y = top + h * (0.18f + points[p+1] * 0.64f + 0.14f * kotlin.math.sin(phase).toFloat())
            brush.alpha = (135 + 100 * kotlin.math.sin(phase + points[p+3] * 6)).toInt()
            val radius = minOf(1.7f * density, h * 0.13f) * (0.35f + points[p+4] * 0.7f)
            canvas.drawCircle(x, y, radius, brush)
        }
    }
}
