package ru.rovno.finance

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.util.Locale

internal enum class MapApp(val label: String) {
    YANDEX("Яндекс Карты"), DGIS("2ГИС");
    fun intent(point: MapPoint): Intent {
        val ll=String.format(Locale.ROOT,"%.7f,%.7f",point.lon,point.lat)
        val latlon=String.format(Locale.ROOT,"%.7f,%.7f",point.lat,point.lon)
        return when(this) {
            YANDEX -> Intent(Intent.ACTION_VIEW,Uri.parse("yandexmaps://maps.yandex.ru/?ll=$ll&pt=$ll,pm2rdm&z=18"))
                .setPackage("ru.yandex.yandexmaps")
            DGIS -> Intent(Intent.ACTION_VIEW,Uri.parse("geo:$latlon?q=$latlon&z=18"))
                .setPackage("ru.dublgis.dgismobile")
        }
    }
}

internal var MainActivity.mapApp: MapApp
    get() = if (getPreferences(Context.MODE_PRIVATE).getBoolean("prefer_2gis",false)) MapApp.DGIS else MapApp.YANDEX
    set(value) { getPreferences(Context.MODE_PRIVATE).edit().putBoolean("prefer_2gis",value==MapApp.DGIS).apply() }

private fun MainActivity.launchPin(point: MapPoint) {
    val primary=mapApp
    val fallback=MapApp.entries.first { it!=primary }
    val link=MapApp.YANDEX.intent(point).data!!.toString().replace("yandexmaps://maps.yandex.ru/","https://yandex.ru/maps/")
    for (intent in listOf(primary.intent(point),fallback.intent(point),Intent(Intent.ACTION_VIEW,Uri.parse(link)))) {
        if (runCatching { startActivity(intent) }.isSuccess) return
    }
    message("Установите Яндекс Карты или 2ГИС")
}

internal fun MainActivity.openPin(tag: Geotag, sub: String) {
    val area=tag.searchArea(sub)
    if (area.isEmpty()) return launchPin(tag.pin)
    val wait=Sheet(this,"Уточняем место")
    val handler=Handler(Looper.getMainLooper())
    val tilesHere=mutableListOf<VectorTile>()
    var completed=false
    fun finish(shop: Shop?) {
        if (completed) return
        completed=true
        tiles.cancel(wait)
        handler.removeCallbacksAndMessages(null)
        if (!wait.showing || isFinishing || isDestroyed) return
        wait.close()
        if (!foregroundMaps) return
        if (shop == null) message("Показываем координаты телефона")
        launchPin(shop?.position ?: tag.pin)
    }
    wait.text("Ищем «$sub» рядом с геометкой.")
    wait.body.put(button("Открыть исходную точку") { finish(null) },top=12)
    wait.onDismiss {
        tiles.cancel(wait)
        handler.removeCallbacksAndMessages(null)
    }
    wait.show()
    handler.postDelayed({ finish(null) },5000)
    for (key in area) tiles.request(key,wait) { tile ->
        if (tile!=null) tilesHere.add(tile)
        if (tile==null || tilesHere.size==area.size)
            finish(if (tile==null) null else tag.matchShop(sub,tilesHere.asSequence().flatMap { it.shops.asSequence() }))
    }
}
