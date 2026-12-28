package ru.rovno.finance

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import java.time.ZonedDateTime

internal const val DEBT_LINK="ru.rovno.finance.OPEN_DEBTS"
internal const val DEBT_PERMISSION=2816
private const val CHANNEL="debt-due"
private const val ALERT=402
private val Context.alerts get()=getSharedPreferences("debt-alerts",Context.MODE_PRIVATE)

internal fun Context.canRemind():Boolean {
    val manager=getSystemService(NotificationManager::class.java) ?: return false
    return manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE
}

internal fun MainActivity.allowDebtAlerts(explicit:Boolean=false) {
    if(canRemind()) return
    if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED &&
        (!alerts.getBoolean("asked",false) || (explicit && shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)))) {
        alerts.edit().putBoolean("asked",true).apply()
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),DEBT_PERMISSION)
    } else if(explicit) {
        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))
    }
}

// One inexact alarm for all debts. Re-read the ledger on delivery to ignore early repayments.
internal object DebtReminders {
    @Synchronized fun sync(context:Context,debts:List<Debt>,now:ZonedDateTime=ZonedDateTime.now()) {
        val today=now.toLocalDate()
        val manager=context.getSystemService(NotificationManager::class.java) ?: return
        val alarms=context.getSystemService(AlarmManager::class.java) ?: return
        val alarm=PendingIntent.getBroadcast(context,ALERT,Intent(context,DebtAlarm::class.java),PendingIntent.FLAG_IMMUTABLE)
        val due=debts.filter { it.borrowed && !it.closed && it.due?.isAfter(today)==true }
        val times=due.map { it.due!!.minusDays(1).atTime(9,0).atZone(now.zone) }
        val next=times.filter { it>now }.minOrNull()
        val tomorrow=due.filter { it.due==today.plusDays(1) }
        val ids=tomorrow.map { it.first.id.toString() }.sorted()
        val key=if(ids.isEmpty() || now.hour<9) "" else "$today/${ids.joinToString()}"
        val previous=context.alerts.getString("shown","")
        if(key.isEmpty() && !previous.isNullOrEmpty()) {
            manager.cancel(ALERT)
            context.alerts.edit().remove("shown").apply()
        }
        if(!context.canRemind()) {
            alarms.cancel(alarm)
            return
        }
        // Remove stale notifications at the next change of date.
        val wake=if(key.isEmpty()) next else today.plusDays(1).atStartOfDay(now.zone)
        if(wake==null) alarms.cancel(alarm)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,wake.toInstant().toEpochMilli(),alarm)
        if(key.isEmpty() || key==previous) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL,"Возврат долгов",NotificationManager.IMPORTANCE_DEFAULT))
        val intent=Intent(context,MainActivity::class.java).setAction(DEBT_LINK)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open=PendingIntent.getActivity(context,ALERT,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val alert=Notification.Builder(context,CHANNEL)
            .setSmallIcon(R.drawable.ic_bell)
            .setContentTitle(if(tomorrow.groupDebts().size==1) "Завтра нужно вернуть долг" else "Завтра нужно вернуть долги")
            .setContentText("Откройте «Долги», чтобы проверить срок и остаток.")
            .setContentIntent(open).setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setTimeoutAfter(java.time.Duration.between(now,wake!!).toMillis().coerceAtLeast(1))
            .build()
        if(Build.VERSION.SDK_INT<33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED) {
            manager.notify(ALERT,alert)
            context.alerts.edit().putString("shown",key).apply()
        }
    }
}

class DebtAlarm:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        val result=goAsync()
        Thread {
            try {
                Ledger(context).use { DebtReminders.sync(context,it.debts()) }
            } finally { result.finish() }
        }.start()
    }
}
