package ru.rovno.finance

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import java.io.File
import java.net.URL
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection

internal val RECEIVER = BuildConfig.RECEIVER_URL
internal const val CONSENT = "training-auto-v1"
internal enum class Delivery(val label: String) {
    LOCAL("Только на телефоне · до включения автоотправки"),
    WAITING("В очереди на отправку"),
    RETRY("Нет подтверждения · повторим позже"),
    REJECTED("Снимок отклонён сервером"),
    SENT("Отправлено · получено сервером")
}

internal fun Context.queueUpload(file: File, fresh: Boolean = false) {
    val scheduler = getSystemService(JobScheduler::class.java) ?: return
    val id = file.name.hashCode() and Int.MAX_VALUE
    if (scheduler.getPendingJob(id) != null) return
    val job = JobInfo.Builder(id, ComponentName(this, ReceiptUploadJob::class.java))
        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
        .setBackoffCriteria(60_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
        .setExtras(PersistableBundle().apply { putString("file", file.name) })
    if (fresh && android.os.Build.VERSION.SDK_INT >= 31) {
        val fast = job.setExpedited(true).build()
        if (scheduler.schedule(fast) == JobScheduler.RESULT_SUCCESS) return
        job.setExpedited(false)
    }
    scheduler.schedule(job.build())
}

internal fun Context.cancelUpload(file: File) {
    getSystemService(JobScheduler::class.java)?.cancel(file.name.hashCode() and Int.MAX_VALUE)
}

internal class ReceiptTransfer(
    private val open: (URL) -> HttpsURLConnection = { it.openConnection() as HttpsURLConnection }
) {
    @Volatile private var stopped = false
    @Volatile private var active: HttpsURLConnection? = null

    fun stop() {
        stopped = true
        active?.disconnect()
    }

    fun send(samples: TrainingPhotos, file: File, session: String): Delivery {
        val size = file.length()
        if (size !in 1L..8_388_608L) return Delivery.REJECTED
        val request = open(URL("$RECEIVER/v1/receipts"))
        active = request
        try {
            request.instanceFollowRedirects = false
            request.useCaches = false
            request.connectTimeout = 12_000
            request.readTimeout = 45_000
            request.requestMethod = "POST"
            request.doOutput = true
            request.setFixedLengthStreamingMode(size)
            request.setRequestProperty("Content-Type", "image/jpeg")
            request.setRequestProperty("X-Rovno-Consent", CONSENT)
            fun allowed() = !stopped && samples.pending(file, session)
            check(allowed())
            file.inputStream().use { input ->
                request.outputStream.use { output ->
                    val buffer = ByteArray(32768)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        check(allowed())
                        output.write(buffer, 0, n)
                    }
                }
            }
            return when (request.responseCode) {
                200, 201 -> if (request.getHeaderField("X-Rovno-Result") == "stored") Delivery.SENT else Delivery.RETRY
                413, 422 -> Delivery.REJECTED
                else -> Delivery.RETRY
            }
        } finally {
            active = null
            request.disconnect()
        }
    }
}

class ReceiptUploadJob : JobService() {
    private val worker = Executors.newSingleThreadExecutor()
    private val tasks = mutableMapOf<Int, ReceiptTransfer>()
    override fun onStartJob(params: JobParameters): Boolean {
        if (RECEIVER.endsWith(".invalid")) return false
        val samples = TrainingPhotos(applicationContext)
        val session = samples.token ?: return false
        val file = samples.resolve(params.extras.getString("file") ?: return false) ?: return false
        if (!samples.pending(file, session)) return false
        val transfer = ReceiptTransfer()
        tasks[params.jobId] = transfer
        worker.execute {
            val result = runCatching { transfer.send(samples, file, session) }.getOrDefault(Delivery.RETRY)
            Handler(Looper.getMainLooper()).post {
                if (tasks[params.jobId] === transfer) {
                    tasks.remove(params.jobId)
                    val recorded = samples.record(file, session, result)
                    jobFinished(params, recorded && result == Delivery.RETRY)
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        tasks.remove(params.jobId)?.stop()
        return true
    }

    override fun onDestroy() {
        tasks.values.forEach { it.stop() }
        tasks.clear()
        worker.shutdownNow()
        super.onDestroy()
    }
}

// A public aggregate only. No photo, device ID or consent token is needed.
private val counterWorker = Executors.newSingleThreadExecutor()
private val counting = java.util.concurrent.atomic.AtomicBoolean()
internal fun MainActivity.communityCounter(): android.widget.TextView {
    val prefs = getSharedPreferences("community", Context.MODE_PRIVATE)
    fun caption(n: Int) = if (n < 0) "Вместе собрали — нет данных" else "Вместе собрали $n " + when {
        n % 100 in 11..14 -> "снимков"
        n % 10 == 1 -> "снимок"
        n % 10 in 2..4 -> "снимка"
        else -> "снимков"
    }
    val view = label(caption(prefs.getInt("count", -1)), 16, blue, true)
    val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { p, _ ->
        view.text = caption(p.getInt("count", -1))
    }
    view.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
        override fun onViewDetachedFromWindow(v: android.view.View) {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
        override fun onViewAttachedToWindow(v: android.view.View) {
            prefs.registerOnSharedPreferenceChangeListener(listener)
            view.text = caption(prefs.getInt("count", -1))
            if (RECEIVER.endsWith(".invalid") ||
                getSystemService(android.net.ConnectivityManager::class.java)?.activeNetwork == null ||
                !counting.compareAndSet(false, true)) return
            counterWorker.execute {
                try {
                    val request = URL("$RECEIVER/v1/count").openConnection() as HttpsURLConnection
                    try {
                        request.instanceFollowRedirects = false
                        request.connectTimeout = 5000
                        request.readTimeout = 5000
                        if (request.responseCode == 200) {
                            val n = request.getHeaderFieldInt("X-Rovno-Count", -1)
                            if (n >= 0) prefs.edit().putInt("count", n).apply()
                        }
                    } finally { request.disconnect() }
                } catch (_: java.io.IOException) {
                    // Keep the most recent confirmed total while offline.
                } finally { counting.set(false) }
            }
        }
    })
    return view
}
