package ru.rovno.finance

import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import java.time.format.DateTimeFormatter

internal val debtDay = DateTimeFormatter.ofPattern("d MMM yyyy", russian)
private val originDate = DateTimeFormatter.ofPattern("d MMMM yyyy", russian)

internal fun MainActivity.debtContact(body: LinearLayout, debt: Debt?, borrowed: Boolean, repayment: Boolean): EditText? {
    val contact = body.put(row().apply {
        if (!repayment) {
            background = shape(0x0affffff, 20, FinanceStyle.border)
            pad(15, 11)
        }
    }, top = 10)
    val avatar = contact.put(label("", 16, FinanceStyle.accent, true, Gravity.CENTER).apply {
        background = shape(0xff404257.toInt(), 22, FinanceStyle.border)
    }, 44.dp, 44.dp)
    fun initials(name: String) {
        avatar.text = name.trim().split(Regex("\\s+")).take(2)
            .joinToString("") { it.take(1) }.uppercase(russian).ifEmpty { if (borrowed) "↙" else "↗" }
    }
    initials(debt?.person.orEmpty())
    val lines = contact.put(column(), 0, wrap, 1f, left = 12)
    if (repayment) {
        requireNotNull(debt)
        lines.put(label(debt.person, 17, ink, true))
        val date = debt.first.time.format(originDate)
        val principal = debt.first.amount.rubles().replace(' ', '\u00a0')
        lines.put(label("Долг от $date · $principal", 14, muted), top = 3)
        return null
    }
    val caption = lines.put(label(if (borrowed) "У кого взял" else "Кому дал", 13, muted))
    val name = lines.put(input("Имя человека", debt?.person.orEmpty(), limit = 80).financeFont(650).apply {
        id = View.generateViewId()
        background = null
        minimumHeight = 28.dp
        pad(0, 1)
        includeFontPadding = false
    })
    caption.labelFor = name.id
    name.watch {
        initials(name.value)
        name.error = null
    }
    contact.put(icon(R.drawable.ic_edit, FinanceStyle.accent, 20), 20.dp, 20.dp, left = 8)
    contact.setOnClickListener {
        name.requestFocus()
        getSystemService(InputMethodManager::class.java)?.showSoftInput(name, InputMethodManager.SHOW_IMPLICIT)
    }
    return name
}

internal fun MainActivity.debtAmount(body: LinearLayout, debt: Debt?, original: Entry?, borrowed: Boolean, repayment: Boolean): EditText {
    val panel = body.put(BalancePanel(this, finance = true).apply { pad(17, 15) }, top = 14)
    val color = if (borrowed) FinanceStyle.peach else FinanceStyle.mint
    panel.waveColor = tint(color, 28)
    val line = panel.put(row())
    val numbers = line.put(column(), 0, wrap, 1f)
    val caption = numbers.put(label(if (repayment) "Сумма возврата" else "Сумма долга", 14, muted))
    val value = numbers.put(row())
    val amount = value.put(entryAmountField(original?.amount?.exact().orEmpty(), color).apply {
        setSelectAllOnFocus(true)
    }, 0, wrap, 1f)
    caption.labelFor = amount.id
    value.put(label("₽", 32, color).financeFont(690).apply {
        pad(6, 0)
        followAmount(amount)
    }, wrap)
    line.put(icon(R.drawable.ic_calculator, FinanceStyle.accent, 35, 48, description = "Калькулятор").apply {
        tap { openCalculator(amount, false) }
    }, 48.dp, 48.dp)
    if (original == null) {
        amount.watch { amount.error = null }
        return amount
    }
    requireNotNull(debt)
    panel.divider(12).setBackgroundColor(FinanceStyle.border)
    val footer = panel.put(row(), top = 11)
    val size = if (compactEntry) 12 else 14
    if (!repayment) {
        footer.put(label(if (debt.borrowed) "Вернул" else "Получил", size, muted), wrap)
        footer.put(figure(debt.paid.rubles(), size), 0, wrap, 1f, left = 4)
    }
    val remaining = footer.put(label("", size, muted), wrap, left = if (repayment) 0 else 6)
    val balance = footer.put(figure("", size + 1, ink, Gravity.END), 0, wrap, 1f, left = 4)
    // Replace the edited payment rather than deducting it from the balance twice.
    val otherPayments = if (repayment) debt.paid - original.amount else debt.paid
    fun update() {
        val edited = parseAmount(amount.value)
        val rest = edited?.let { if (repayment) debt.first.amount - otherPayments - it else it - otherPayments }
        remaining.text = when {
            rest != null && rest.signum() < 0 -> "Сверх долга"
            !repayment -> "Осталось"
            debt.borrowed -> "Останется вернуть"
            else -> "Останется получить"
        }
        balance.text = rest?.abs()?.rubles() ?: "—"
    }
    amount.watch { amount.error = null; update() }
    update()
    return amount
}
