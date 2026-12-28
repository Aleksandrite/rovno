package ru.rovno.finance

import java.math.BigDecimal
import java.util.concurrent.Callable
import org.junit.Assert.*
import org.junit.Test

class LimitRuntimeTest {
    @Test fun forecastGuardTimeoutAndFailures() {
        val normal="483.87".toBigDecimal()
        val cap="500.00".toBigDecimal()
        fun run(task:Callable<Double>)=LimitGuard.run(normal,cap,task)
        assertEquals(normal,run { throw ArithmeticException() })
        assertEquals(normal,run { Double.NaN })
        assertEquals(normal,run { Double.POSITIVE_INFINITY })
        assertEquals(normal,run { -1.0 })
        assertEquals(cap,run { 9000.0 })
        val start=System.nanoTime()
        assertEquals(normal,run { Thread.sleep(2000); 80.0 })
        assertTrue(System.nanoTime()-start<1000000000L)
        assertEquals(BigDecimal("80.12"),run { 80.129 })
    }
}
