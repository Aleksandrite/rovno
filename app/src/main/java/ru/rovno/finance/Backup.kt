package ru.rovno.finance

import android.app.job.*
import android.content.*
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.DocumentsContract as Docs
import java.io.*
import java.math.BigDecimal
import java.security.*
import java.util.Base64
import java.util.concurrent.Executors
import javax.crypto.*
import javax.crypto.spec.*

private val tables = listOf("category","card","preferences","movement","product","subtotal",
    "category_plan","annual_plan","debt_event","preset","expense_location","expense_trip","item","item_alias","goal","deposit","schedule","tile_order","purchase_funding")
private const val LIMIT = 32 * 1024 * 1024
internal const val DAY_MS = 86400000L
internal val Context.copies get() = getSharedPreferences("backups",Context.MODE_PRIVATE)
internal fun Context.autoCopies() = copies.getBoolean("auto",false)
internal fun Context.copyKey(): ByteArray {
    val seed = copies.getString("seed",null) ?: throw UserError("Сначала настройте ключ")
    return Mac.getInstance("HmacSHA256").run {
        init(deviceKey(!copies.getBoolean("ready",false)))
        doFinal("rovno.backup.v1.$seed".toByteArray())
    }
}
internal fun keyText(key: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(key)
internal fun parseKey(text: String): ByteArray = runCatching {
    Base64.getUrlDecoder().decode(text.trim()).also { require(it.size == 32 && keyText(it)==text.trim()) }
}.getOrElse { throw UserError("Проверьте ключ восстановления") }

internal data class CopyInfo(val time: Long, val rows: Int, val balance: BigDecimal, val flags: Int)
private fun SQLiteDatabase.verifyTotals(): Pair<Int, BigDecimal> {
    val sums = mutableMapOf<Pair<Long,String>,BigDecimal>()
    verifyFunding()
    var count = rawQuery("SELECT count(*) FROM purchase_funding",null).use { it.moveToFirst(); it.getInt(0) }
    var balance = BigDecimal.ZERO
    rawQuery("SELECT category_id,occurred,amount,kind FROM accounted_movement m JOIN category ON category.id=m.category_id",null).use {
        while(it.moveToNext()) {
            val key = it.getLong(0) to it.getString(1).take(7)
            val amount = it.getString(2).toBigDecimal()
            require(amount.signum()>0)
            sums[key] = (sums[key] ?: BigDecimal.ZERO) + amount
            balance += if(Kind.valueOf(it.getString(3)).incoming) amount else -amount
            count++
        }
    }
    rawQuery("SELECT category_id,period,amount FROM subtotal",null).use {
        while(it.moveToNext()) {
            val computed = sums.remove(it.getLong(0) to it.getString(1))
            require(computed?.compareTo(it.getString(2).toBigDecimal()) == 0)
        }
    }
    require(sums.isEmpty())
    rawQuery("PRAGMA foreign_key_check",null).use { require(!it.moveToFirst()) }
    return count to balance
}

// Logical snapshot. Only local table and column names are ever used in SQL.
internal fun Ledger.makeCopy(key: ByteArray, flags: Int): ByteArray {
    val buffer = ByteArrayOutputStream()
    val out = DataOutputStream(buffer)
    writableDatabase.atomic {
        val totals = verifyTotals()
        out.writeInt(version)
        out.writeLong(System.currentTimeMillis())
        out.writeInt(totals.first)
        out.writeUTF(totals.second.toPlainString())
        out.writeInt(flags)
        for (table in tables) {
            if(version<19 && table=="purchase_funding") continue
            if(version<16 && table=="tile_order") continue
            if(version<14 && table=="schedule") continue
            val order = if(table=="debt_event") " ORDER BY parent_id IS NOT NULL" else ""
            rawQuery("SELECT * FROM $table$order",null).use { c ->
                val columns = c.columnNames.sorted()
                    .filterNot { version < 18 && it == "product_icon" }
                    .filterNot { version < 17 && it in listOf("letter_colors", "card_color") }
                out.writeUTF(columns.joinToString())
                val indexes = columns.map { c.getColumnIndexOrThrow(it) }
                while(c.moveToNext()) {
                    out.writeBoolean(true)
                    for (i in indexes) {
                        if (c.isNull(i)) out.writeInt(-1)
                        else {
                            val bytes = (if(c.getType(i)==2) c.getDouble(i).toString() else c.getString(i)).toByteArray()
                            out.writeInt(bytes.size)
                            out.write(bytes)
                        }
                    }
                    if(buffer.size()>LIMIT-128) throw UserError("Копия превышает 32 МиБ")
                }
                out.writeBoolean(false)
            }
        }
    }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key,"AES"))
    require(cipher.iv.size==12)
    return "ROV1".toByteArray()+cipher.iv+cipher.doFinal(buffer.toByteArray())
}

internal fun readCopy(bytes: ByteArray, key: ByteArray, destination: Ledger? = null): CopyInfo {
    require(bytes.size in 32..LIMIT && String(bytes,0,4)=="ROV1")
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE,SecretKeySpec(key,"AES"),GCMParameterSpec(128,bytes,4,12))
    val data = DataInputStream(cipher.doFinal(bytes,16,bytes.size-16).inputStream())
    val schema = data.readInt()
    val info = CopyInfo(data.readLong(),data.readInt(),data.readUTF().toBigDecimal(),data.readInt())
    destination?.writableDatabase?.atomic {
        require(version==19 && schema in 9..19)
        delete("debt_event","parent_id IS NOT NULL",null)
        for(table in tables.asReversed()) delete(table,null,null)
        for(table in tables) {
            if(schema<19 && table=="purchase_funding") continue
            if(schema<16 && table=="tile_order") continue
            if(schema<14 && table=="schedule") continue
            if(schema==9 && table in listOf("goal","deposit")) continue
            val columns = rawQuery("SELECT * FROM $table LIMIT 0",null).use { it.columnNames.sorted() }
                .filterNot { schema < 18 && it == "product_icon" }
                .filterNot { schema < 17 && it in listOf("letter_colors", "card_color") }
                .filterNot { schema<15 && table=="schedule" && it=="sub" }
                .filterNot { schema==10 && table=="goal" && it=="design" }
                .filterNot { schema<12 && table=="goal" && it=="slot" }
                .filterNot { schema<13 && table=="goal" && it=="comment" }
                .filterNot { schema<13 && table=="deposit" && it=="movement_id" }
            require(columns.joinToString()==data.readUTF())
            while(data.readBoolean()) {
                val row = ContentValues()
                for(name in columns) {
                    val n = data.readInt()
                    if(n == -1) row.putNull(name)
                    else {
                        require(n in 0..data.available())
                        row.put(name,String(ByteArray(n).also { data.readFully(it) },Charsets.UTF_8))
                    }
                }
                insertOrThrow(table,null,row)
            }
        }
        require(data.available()==0)
        val totals = verifyTotals()
        require(totals.first==info.rows && totals.second.compareTo(info.balance)==0)
        if(schema<14) destination.migrateTransfers(this)
        if(schema<15) destination.ensureMobileCategory(this)
        destination.checkSavings()
        destination.schedules()
        destination.preferences()
        destination.debts()
        destination.goals()
    }
    return info
}

internal fun Context.loadCopy(uri: Uri): ByteArray =
    requireNotNull(contentResolver.openInputStream(uri)).use { input ->
        val out = ByteArrayOutputStream()
        val block = ByteArray(16384)
        while(true) {
            val n = input.read(block)
            if(n<0) break
            require(out.size()+n<=LIMIT)
            out.write(block,0,n)
        }
        out.toByteArray()
    }

// Bit 0 used to select a discontinued layout. Copies without a new theme flag open in dark mode.
private const val HAS_THEME = 1 shl 6
// Bits 1 and 5 belong to retired appearance options. Keep the remaining bit positions stable.
private val options = mapOf(0 to "darkTheme", 2 to "prefer_2gis", 3 to "hidden", 4 to "faceDown")
private fun Context.option(i: Int) = getSharedPreferences(if(i<3) "MainActivity" else "balance",0)
internal fun Context.restoreOptions(flags: Int) {
    val current=if(flags and HAS_THEME==0) flags or 1 else flags
    options.forEach { (i,name) -> option(i).edit().putBoolean(name,current and (1 shl i)!=0).apply() }
}
private fun Context.flags() = HAS_THEME or options.entries.sumOf { (i,name) -> if(option(i).getBoolean(name,i==0)) 1 shl i else 0 }
private val copyLock = Any()
internal fun Context.saveCopy(db: Ledger, manual: Uri? = null, scheduled: Boolean = false) = synchronized(copyLock) {
    if(scheduled && !autoCopies()) return@synchronized
    val key = copyKey()
    val bytes = db.makeCopy(key,flags())
    val now = System.currentTimeMillis()
    val tree = copies.getString("tree",null)?.let(Uri::parse)
    val uri = manual ?: run {
        requireNotNull(tree)
        val root = Docs.buildDocumentUriUsingTree(tree,Docs.getTreeDocumentId(tree))
        requireNotNull(Docs.createDocument(contentResolver,root,"application/octet-stream","Rovno-$now.rovno"))
    }
    requireNotNull(contentResolver.openOutputStream(uri,"wt")).use { it.write(bytes) }
    val check = loadCopy(uri)
    require(check.contentEquals(bytes))
    readCopy(check,key)
    val edit = copies.edit().putLong("last",now)
    if(manual==null) {
        edit.remove("error")
        val history = copies.getStringSet("files",emptySet()).orEmpty().toMutableSet()
        history.add("$now|$uri")
        for(old in history.sortedDescending().drop(7)) {
            if(runCatching { Docs.deleteDocument(contentResolver,Uri.parse(old.substringAfter('|'))) }.getOrDefault(false))
                history.remove(old)
        }
        edit.putStringSet("files",history)
    }
    edit.commit()
    Unit
}
internal fun Context.scheduleCopies(on: Boolean) {
    val jobs = getSystemService(JobScheduler::class.java)
    if(!on) jobs.cancel(-8211)
    else check(jobs.schedule(JobInfo.Builder(-8211,ComponentName(this,CopyJob::class.java))
        .setPersisted(true).setPeriodic(DAY_MS).build())==JobScheduler.RESULT_SUCCESS)
    copies.edit().putBoolean("auto",on).remove("error").apply()
}
class CopyJob : JobService() {
    private val worker = Executors.newSingleThreadExecutor()
    override fun onStartJob(params: JobParameters): Boolean {
        worker.execute {
            val failed = runCatching { Ledger(this).use { saveCopy(it,scheduled=true) } }.isFailure
            if(failed && autoCopies()) copies.edit().putBoolean("error",true).apply()
            jobFinished(params,failed)
        }
        return true
    }
    override fun onStopJob(params: JobParameters) = autoCopies()
    override fun onDestroy() { worker.shutdown(); super.onDestroy() }
}
