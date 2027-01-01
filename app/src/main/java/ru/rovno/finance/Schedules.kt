package ru.rovno.finance

import android.database.sqlite.SQLiteDatabase
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit

internal fun SQLiteDatabase.createSchedules() {
    execSQL("""CREATE TABLE IF NOT EXISTS schedule(
        id INTEGER PRIMARY KEY AUTOINCREMENT, category_id INTEGER NOT NULL REFERENCES category(id) ON DELETE CASCADE,
        title TEXT NOT NULL, amount TEXT NOT NULL, due TEXT NOT NULL, anchor INTEGER NOT NULL,
        cycle TEXT NOT NULL, lead INTEGER NOT NULL, automatic INTEGER NOT NULL, card TEXT NOT NULL, subscription INTEGER NOT NULL,
        sub TEXT NOT NULL DEFAULT '')""")
}

internal enum class Cycle(val title:String) {
    WEEK("Каждую неделю"), MONTH("Каждый месяц"), YEAR("Каждый год")
}

internal data class Schedule(
    val title:String, val category:Category, val amount:BigDecimal, val due:LocalDate,
    val cycle:Cycle=Cycle.MONTH, val lead:Int=3, val automatic:Boolean=false, val card:String="",
    val anchor:Int=due.dayOfMonth, val id:Long=0, val subscription:Boolean=false, val subcategory:String=""
) {
    val shortTitle get() = subcategory.ifBlank { title }
    val fullTitle get() = if (subcategory.isBlank() || title.subKey()==subcategory.subKey()) title
        else "$subcategory · $title"

    fun next():LocalDate {
        if(cycle==Cycle.WEEK) return due.plusWeeks(1)
        val month=YearMonth.from(due).plusMonths(if(cycle==Cycle.MONTH) 1 else 12)
        return month.atDay(minOf(anchor,month.lengthOfMonth()))
    }
    fun reminder(today:LocalDate):String {
        val n=ChronoUnit.DAYS.between(today,due)
        val days=when {
            n%100 in 11..14 -> "дней"
            n%10==1L -> "день"
            n%10 in 2..4 -> "дня"
            else -> "дней"
        }
        val text=when {
            category.kind==Kind.INCOME -> "Поступление"
            subscription -> "Подписка продлевается"
            else -> "Платёж"
        }
        return when {
            n<0 -> "Проверьте операцию за "+due.format(dateFormat)
            n==0L -> "$text сегодня"
            n==1L -> "$text завтра"
            else -> "$text через $n $days"
        }
    }
}

internal fun Ledger.schedules():List<Schedule> {
    val cats by lazy { categories().associateBy { it.id } }
    return readableDatabase.rawQuery("SELECT * FROM schedule ORDER BY due,id",null).use { c ->
        buildList {
            while(c.moveToNext()) add(Schedule(c.getString(2),cats.getValue(c.getLong(1)),c.getString(3).toBigDecimal(),
                LocalDate.parse(c.getString(4)),Cycle.valueOf(c.getString(6)),c.getInt(7),c.getInt(8)!=0,
                c.getString(9),c.getInt(5),c.getLong(0),c.getInt(10)!=0,c.getString(11)))
        }
    }
}

internal fun Ledger.saveSchedule(s:Schedule) = writableDatabase.atomic {
    if(s.title.isBlank() || s.amount.signum()<=0 || s.lead !in 0..30 || s.due.year !in 1000..9998)
        throw UserError("Проверьте название, сумму и дату")
    require(!s.category.debt && !s.category.archived && !s.category.kind.isTransfer)
    if(schedules().any { it.id!=s.id && it.title.subKey()==s.title.subKey() && it.category.id==s.category.id &&
                it.subcategory.subKey()==s.subcategory.subKey() && it.amount.compareTo(s.amount)==0 && it.due==s.due }) throw UserError("Такой шаблон уже есть")
    val fields=values("category_id" to s.category.id,"title" to s.title.trim(),"amount" to s.amount.exact(),
        "due" to s.due.toString(),"anchor" to s.anchor.toLong(),"cycle" to s.cycle.name,
        "lead" to s.lead.toLong(),"automatic" to s.automatic,"card" to s.card,"subscription" to s.subscription,
        "sub" to s.subcategory.trim())
    if(s.id==0L) insertOrThrow("schedule",null,fields)
    else {
        check(update("schedule",fields,"id=?",arrayOf(s.id.toString()))==1)
        s.id
    }
}

// Use the same identity for recording a payment and excluding a booked one from the forecast.
internal fun Schedule.matchesEntry(comment:String,subcategoryName:String):Boolean {
    val note=comment.subKey()
    val sub=subcategoryName.subKey()
    return if(subcategory.isBlank()) note==title.subKey() || sub==title.subKey()
        else sub==subcategory.subKey() && (note.isBlank() || note==title.subKey())
}

// Advance and write the operation in the same transaction, including on repeated screen refreshes.
internal fun Ledger.advance(s:Schedule, skip:Boolean=false, time:LocalTime=LocalTime.now().withNano(0)) = writableDatabase.atomic {
    val changed=update("schedule",values("due" to s.next().toString()),"id=? AND due=?",
        arrayOf(s.id.toString(),s.due.toString()))
    if(changed==0 || skip) return@atomic
    val exists=rawQuery("""SELECT note,sub FROM accounted_movement WHERE category_id=? AND amount=?
        AND occurred>=? AND occurred<?""",arrayOf(s.category.id.toString(),s.amount.exact(),s.due.toString(),s.due.plusDays(1).toString())).use {
        var found=false
        while(it.moveToNext() && !found) {
            found=s.matchesEntry(it.getString(0),it.getString(1))
        }
        found
    }
    if(!exists) saveEntry(Entry(0,s.category,s.amount,s.due.atTime(time),subcategory=s.subcategory,comment=s.title,card=s.card))
}

internal fun Ledger.runSchedules(today:LocalDate=LocalDate.now()):List<Schedule> {
    val current=schedules()
    if(current.none { it.automatic && !it.category.archived && it.due<=today }) return current
    return writableDatabase.atomic {
        for(rule in current) {
            var s=rule
            while(s.automatic && !s.category.archived && s.due<=today) {
                advance(s,time=LocalTime.MIDNIGHT)
                s=s.copy(due=s.next())
            }
        }
        schedules()
    }
}

// Suggestions are local. Matching prices alone never create an operation.
internal fun Ledger.subscriptionIdeas(today:LocalDate=LocalDate.now()):List<Schedule> {
    val rules=schedules()
    val entries=history(kind=Kind.EXPENSE,limit=1500).filter {
        it.received==null && !it.category.debt && !it.category.archived && it.time.toLocalDate()<=today &&
            it.time.toLocalDate()>=today.minusMonths(5) && (it.comment.isNotBlank() || it.subcategory.isNotBlank())
    }
    fun Entry.payee()=comment.ifBlank { subcategory }.trim()
    return entries.groupBy { Triple(it.category.id,it.payee().subKey() to it.subcategory.subKey(),it.amount.exact()) }.values.mapNotNull { rows ->
        val recent=rows.distinctBy { it.time.toLocalDate() }.take(3)
        if(recent.size<3) return@mapNotNull null
        val last=recent.first()
        if(rules.any { it.category.id==last.category.id && it.subcategory.subKey()==last.subcategory.subKey() &&
                (it.title.subKey()==last.payee().subKey() || last.comment.isBlank()) }) return@mapNotNull null
        val gaps=recent.zipWithNext { a,b -> ChronoUnit.DAYS.between(b.time.toLocalDate(),a.time.toLocalDate()) }
        val cycle=when {
            gaps.all { it in 27..33 } -> Cycle.MONTH
            gaps.all { it in 6..8 } -> Cycle.WEEK
            else -> return@mapNotNull null
        }
        val s=Schedule(last.payee(),last.category,last.amount,last.time.toLocalDate(),cycle,card=last.card,
            anchor=recent.maxOf { it.time.dayOfMonth },subscription=true,subcategory=last.subcategory)
        s.copy(due=s.next()).takeIf { it.due>=today.minusDays(7) }
    }.take(10)
}

// The source is never edited. Keep its day of month even when February is shorter.
internal fun Entry.repeatDraft(today:LocalDate):Schedule {
    val source=time.toLocalDate()
    val month=YearMonth.from(today)
    val day=source.dayOfMonth
    val current=month.atDay(minOf(day,month.lengthOfMonth()))
    val due=if(current>source && current>=today) current else {
        val next=month.plusMonths(1)
        next.atDay(minOf(day,next.lengthOfMonth()))
    }
    return Schedule(comment.trim().ifEmpty { subcategory.trim().ifEmpty { category.name } },
        category,amount,due,card=card,anchor=day,subcategory=subcategory)
}

internal fun Ledger.repeatSources(text:String="",limit:Int=3,today:LocalDate=LocalDate.now()):List<Entry> {
    val match=HistoryMatch(text,null)
    return historyCursor(null,null,null,null,if(text.isBlank()) limit else -1,repeatThrough=today).use { c ->
        buildList {
            while(size<limit && c.moveToNext()) {
                if(match.accepts(c)) add(with(this@repeatSources) { c.entry() })
            }
        }
    }
}
