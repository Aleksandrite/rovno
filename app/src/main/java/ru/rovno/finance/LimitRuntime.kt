package ru.rovno.finance

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.concurrent.*

internal class LimitInput(
    val limit:Double, val spent:Double, val remainingLimit:Double,
    val periodDays:Int, val daysLeft:Int, val reserves:Double, val balance:Double,
    val averageSpend:Double, val hasLimit:Boolean, val standard:Double, val ceiling:Double
)

internal object LimitGuard {
    // Verified formulas have no loops, recursion, IO or allocations. Never grow the
    // worker queue on a slow device. A missed deadline returns the built-in result.
    private val worker=ThreadPoolExecutor(1,1,30,TimeUnit.SECONDS,ArrayBlockingQueue(2),
        ThreadFactory { r -> Thread(r,"limit-calc").apply { isDaemon=true } })
        .apply { allowCoreThreadTimeOut(true) }

    fun run(normal:BigDecimal,ceiling:BigDecimal,task:Callable<Double>):BigDecimal {
        val fallback=normal.min(ceiling).max(BigDecimal.ZERO)
        val future=try { worker.submit(task) } catch(_:RejectedExecutionException) { return fallback }
        return try {
            val result=future.get(30,TimeUnit.MILLISECONDS)
            if(!result.isFinite() || result<0 || kotlin.math.abs(result-fallback.toDouble())<1e-9) fallback
            else BigDecimal.valueOf(result).min(ceiling).setScale(2,RoundingMode.DOWN)
        } catch(_:InterruptedException) {
            Thread.currentThread().interrupt()
            fallback
        } catch(_:ExecutionException) { fallback }
        catch(_:TimeoutException) { fallback }
        finally { if(!future.isDone) future.cancel(true) }
    }
}

internal val Forecast.reserves get()=savings+upcoming+cushion+scheduled+debtReserve
internal val Forecast.averageSpend get()=if(!enough) BigDecimal.ZERO else
    history.sumOf { it }.divide(history.size.toBigDecimal(),2,RoundingMode.HALF_UP)

internal fun Forecast.customLimit(slot:Int,standard:BigDecimal,ceiling:BigDecimal):BigDecimal {
    if(days<=0 || ceiling.signum()<=0) return BigDecimal.ZERO
    val args=LimitInput(limit?.toDouble() ?: 0.0,actual.toDouble(),remainingLimit?.toDouble() ?: 0.0,
        periodDays,days,reserves.toDouble(),balance.toDouble(),averageSpend.toDouble(),limit!=null,
        standard.toDouble(),ceiling.toDouble())
    return LimitGuard.run(standard,ceiling,Callable { LimitBindings.evaluate(slot,args) })
}

internal fun BigDecimal.limitText():String {
    val raw=if(LimitBindings.digits<0) abs().exact() else
        abs().setScale(LimitBindings.digits,RoundingMode.DOWN).toPlainString()
    val formatted=if(LimitBindings.group) groupedDigits(raw) else raw
    return (if(signum()<0) "−" else "")+formatted.replace('.',LimitBindings.separator)+
        (if(LimitBindings.unit.isEmpty()) "" else " "+LimitBindings.unit)
}

private val marker=Regex("\\{([^{}]+)\\}")
internal fun Forecast.blockText(pattern:String,advice:BigDecimal?=null)=marker.replace(pattern) {
    when(it.groupValues[1]) {
        "норма" -> dailyGuide.limitText()
        "лимит" -> limit?.limitText() ?: "—"
        "траты" -> actual.limitText()
        "остаток" -> remainingLimit?.limitText() ?: "—"
        "период" -> periodDays.toString()
        "дни" -> days.daysText().replace(' ','\u00a0')
        "числоДней" -> days.toString()
        "резервы" -> reserves.limitText()
        "баланс" -> balance.limitText()
        "среднее" -> if(enough) averageSpend.limitText() else "—"
        "дата" -> end.paymentDate()
        "потолок" -> cashCeiling.limitText()
        "совет" -> advice?.limitText() ?: "—"
        "статус" -> when {
            exhausted && spentToday.signum()>0 && remainingBase!!<=cashCeiling -> "Остаток нормы на сегодня"
            exhausted && dailyGuide==baseRate -> "Базовая норма"
            exhausted && dailyGuide==cashCeiling -> "С учётом баланса"
            exhausted -> "Расчёт на день"
            limit==null -> "Лимит не задан"
            planOnly -> PLAN_NOTE
            planning -> "Плановая норма"
            else -> "В лимите"
        }
        else -> ""
    }
}
