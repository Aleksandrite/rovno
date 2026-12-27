package ru.rovno.finance

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.StringWriter
import java.time.LocalDateTime
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[32])
class MapAndTripTest {
    private val now = LocalDateTime.of(2026,12,25,11,45)
    private val tag = Geotag(51.5,46.0,12f,100L)

    @Test fun snapConservativelyAndKeepPreciseManualOverride() {
        val branch=Shop("Магнит",MapPoint(51.5001,46.0))
        val wrong=Shop("Магнит-Косметик",MapPoint(51.5,46.00001))
        val stores=sequenceOf(wrong,branch,branch.copy(position=MapPoint(51.500101,46.0)))
        assertEquals(branch,tag.matchShop("  магНИТ ",stores))
        assertEquals(wrong,tag.matchShop("Магнит косметик",stores))
        assertNull(tag.matchShop("Магнит",sequenceOf(wrong)))
        assertNull(tag.matchShop("Магнит",stores+Shop("Магнит",MapPoint(51.49991,46.0))))
        assertNull(tag.matchShop("Магнит",sequenceOf(Shop("Магнит",MapPoint(51.503,46.0)))))
        assertNull(tag.copy(accuracyMeters=1000f).matchShop("Магнит",stores))
        assertNull(tag.copy(manual=wrong.position).matchShop("Магнит",stores))
        assertTrue(tag.copy(manual=wrong.position).searchArea("Магнит").isEmpty())
        assertEquals(shopKey("Пятёрочка"),shopKey("Пятерочка"))
        assertEquals(shopKey("К&Б"),shopKey("Красное и белое"))
        assertEquals(shopKey("КФС"),shopKey("Rostic’s"))
    }

    @Test fun mapGeometryWrapsAndMaintainsFocusDuringZoom() {
        val p=tag.pin.project()
        val cam=MapCamera(p,15.0,900,1410,3f)
        assertEquals(51.5,p.point().lat,1e-8)
        val q=cam.pan(190.0,320.0).center
        val zoom=cam.scale(1.0,cam.x(q),cam.y(q))
        assertEquals(cam.x(q),zoom.x(q),0.01f)
        assertEquals(cam.y(q),zoom.y(q),0.01f)
        val border=tag.copy(longitude=180.0).searchArea("Магнит")
        assertTrue(border.any { it.x==0 } && border.any { it.x==16383 })
        assertThrows(IllegalArgumentException::class.java) {
            VectorTile.read(TileKey(14,101,150),byteArrayOf(26,63,12))
        }
    }

    @Test fun updateFromV6AndPreserveFixDuringPriceEdits() {
        val ctx=RuntimeEnvironment.getApplication()
        val id=Ledger(ctx,"old.db").use { db ->
            val category=db.categories().first { it.name=="Кафе" }
            db.saveCategory(category.copy(customSubs=true,subcategories=listOf("Обед")))
            val id=db.saveEntry(Entry(0,category,123.toBigDecimal(),now,"Обед",geotag=tag))
            db.writableDatabase.execSQL("DROP TABLE expense_trip")
            db.writableDatabase.execSQL("ALTER TABLE expense_location RENAME TO temp_location")
            db.writableDatabase.createV6Location()
            db.writableDatabase.execSQL("DROP TABLE temp_location")
            db.writableDatabase.execSQL("DROP TABLE deposit")
            db.writableDatabase.execSQL("DROP TABLE goal")
            db.writableDatabase.version=6
            id
        }
        Ledger(ctx,"old.db").use { db ->
            val updated=db.mappedEntry(id)!!
            assertEquals(tag,updated.geotag)
            assertTrue(updated.category.subOptions("").containsAll(listOf("Обед","Яблонька")))
            val pin=MapPoint(51.50011,46.00012)
            db.setPin(id,pin)
            db.saveEntry(db.history().single().copy(amount="15.777".toBigDecimal()))
            assertEquals(pin,db.expensePoints(Period(YearMonth.from(now))).single().location.pin)
            assertEquals(tag.original,db.history().single().geotag!!.original)
            val backup=StringWriter()
            db.exportCsv(backup)
            assertFalse(backup.toString().contains("51.50011"))
            db.setPin(id,null)
            assertEquals(tag,db.history().single().geotag)
            db.deleteEntry(id)
            assertNull(db.mappedEntry(id))
        }
    }
    private fun android.database.sqlite.SQLiteDatabase.createV6Location() {
        execSQL("""CREATE TABLE expense_location(movement_id INTEGER PRIMARY KEY REFERENCES movement(id) ON DELETE CASCADE,
            latitude REAL, longitude REAL,accuracy_m REAL,captured_ms INTEGER)""")
        execSQL("INSERT INTO expense_location SELECT movement_id,latitude,longitude,accuracy_m,captured_ms FROM temp_location")
    }

    @Test fun aliasesAreScopedToDiningAndFollowIconSetting() {
        val dining=Category(17,Kind.EXPENSE,"Кофе и рестораны","☕")
        for (shop in restaurants) for (value in listOf(shop.title)+shop.aliases.toList()) {
            assertEquals(shop.logo,dining.storeLogo(value,true))
            assertNull(dining.storeLogo(value,false))
            assertNull(dining.copy(name="Дом").storeLogo(value,true))
        }
        assertEquals(R.drawable.store_rostics,dining.storeLogo("Rostic${96.toChar()}s",true))
        assertEquals(R.drawable.store_tochka,dining.storeLogo("Вкус очка",true))
        assertEquals(R.drawable.store_burger,dining.storeLogo("Бургер Кинг",true))
    }

    @Test fun renameAffectsOnlyOneCategoryAndTripsRoundTripThroughCsv() {
        Ledger(RuntimeEnvironment.getApplication(),"trip.db").use { db ->
            val bus=db.categories().first { it.name=="Транспорт" }
            val cafe=db.categories().first { it.name=="Кафе" }
            val trip=Trip("284Б","Энгельс","Саратов")
            val fare=Entry(0,bus,40.toBigDecimal(),now,"Автобусы", "На учёбу",trip=trip,geotag=tag)
            val id=db.saveEntry(fare)
            db.saveEntry(fare.copy(category=cafe,trip=null))
            db.saveEntry(fare.copy(time=now.minusMonths(4),subcategory="автобусы ",trip=Trip("60","Саратов","")))
            db.saveEntry(fare.copy(subcategory="Поезда",trip=Trip("20С","Энгельс","Москва")))
            assertEquals("284Б автобус",db.mappedEntry(id)!!.subLabel)
            assertEquals("Саратов",db.historyPage(query="60 Сара").entries.single().trip!!.direction)
            assertEquals(trip,db.historyPage(query="284б Энг Сар").entries.single().trip)
            db.saveCategory(bus.copy(subcategories=listOf("Рейсы")),renames=listOf("Автобусы" to "Рейс","Рейс" to "Рейсы"))
            assertEquals(2,db.historyPage(subcategory="Рейсы").entries.size)
            assertEquals(cafe.id,db.historyPage(subcategory="Автобусы").entries.single().category.id)
            assertEquals(fare.comment,db.mappedEntry(id)!!.comment)
            assertEquals(tag,db.mappedEntry(id)!!.geotag)
            val writer=StringWriter()
            db.exportCsv(writer)
            val rows=readCsv(writer.toString().reader())
            assertEquals(4,db.previewImport(rows).skipped)
            assertEquals(trip,rows.single { it.trip?.number=="284Б" }.trip)
            db.deleteEntry(id)
            assertTrue(db.historyPage(query="284Б").entries.isEmpty())
        }
    }
}
