package ru.rovno.finance

import java.util.Locale
import kotlin.math.*

/** Geographical degrees and projected fractions of a world are deliberately separate. */
data class MapPoint(val lat: Double, val lon: Double) {
    init { require(lat in -90.0..90.0 && lon in -180.0..180.0) }
    val coordinates get() = String.format(Locale.ROOT, "%.6f, %.6f", lat, lon)
    fun project() = World((lon + 180) / 360, (1 - asinh(tan(Math.toRadians(lat.coerceIn(-85.05112878, 85.05112878)))) / PI) / 2)
    fun meters(other: MapPoint): Double {
        val a = sin(Math.toRadians((lat - other.lat) / 2)).pow(2) +
            cos(Math.toRadians(lat)) * cos(Math.toRadians(other.lat)) *
            sin(Math.toRadians((lon - other.lon) / 2)).pow(2)
        return 12_742_000 * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }
}
data class World(val x: Double, val y: Double) {
    fun point() = MapPoint(Math.toDegrees(atan(sinh(PI * (1 - 2 * y.coerceIn(0.0, 1.0))))),
        (x - floor(x)) * 360 - 180)
    fun dx(other: World): Double = (x - other.x).let { it - round(it) }
}

internal const val DETAIL = 14
internal data class TileKey(val z: Int, val x: Int, val y: Int) {
    init { require(z in 0..DETAIL && x in 0 until (1 shl z) && y in 0 until (1 shl z)) }
    val path get() = "$z/$x/$y.pbf"
    fun point(u: Float, v: Float): MapPoint {
        val n = (1 shl z).toDouble()
        return World((x.toDouble() + u) / n, (y.toDouble() + v) / n).point()
    }
}

internal fun tileKeys(z: Int, center: World, rx: Double, ry: Double): Set<TileKey> {
    val n = 1 shl z
    fun range(c: Double, r: Double) = floor((c-r)*n).toInt()..floor((c+r)*n).toInt()
    return buildSet {
        for (x in range(center.x,rx)) for (y in range(center.y,ry))
            if (y in 0 until n) add(TileKey(z, Math.floorMod(x,n), y))
    }
}

internal data class Shop(val name: String, val position: MapPoint, val kind: String = "") {
    val key = shopKey(name)
}

private fun String.compact() = subKey().filter(Char::isLetterOrDigit)
private val brands = buildMap {
    // Search aliases only. They are never offered as subcategories.
    fun aliases(title:String,vararg alternatives:String) {
        val name=title.compact()
        put(name,name)
        for(alias in alternatives) put(alias.compact(),name)
    }
    aliases("Красное & Белое", "красноеибелое", "кб", "киб", "краснобелое")
    aliases("Пятёрочка", "5ка", "пятерка", "пятерочка", "5", "5очка")
    aliases("Магнит", "магниткосметик", "магниту дома", "магнитэкстра")
    aliases("Перекрёсток")
    aliases("Лента", "гиперлента", "суперлента", "минилента")
    aliases("ВкусВилл", "vkusvill")
    aliases("Ашан", "auchan")
    aliases("Дикси", "dixy")
    aliases("Чижик")
    aliases("Бристоль", "bristol")
    aliases("Самокат")
    aliases("Яндекс Лавка", "лавка", "яндекславка")
    aliases("METRO", "метро", "метрокэсэндкерри")
    aliases("Ozon", "озон", "ozonru", "озонру")
    aliases("Rostic’s", "ростикс", "кфс", "kfc", "ростикc", "rostic")
    aliases("Burger King", "бк", "bk", "бургеркинг")
    aliases("Вкусно — и точка", "вкусочка", "вкусноточка", "вкусноиточка")
    aliases("Яблонька", "яблонка", "yablonka")
    aliases("Додо Пицца", "додо", "dodopizza", "dodo")
    aliases("Яндекс Еда", "яндекседа", "yandexeda", "yandexfood", "yandexeats", "яеда")
    for (alias in listOf("магнитсемейный", "магнитплюс", "магниту дома", "magnit"))
        put(alias.compact(), "магнит")
    // Distinguish a cosmetics shop from a supermarket at the same address.
    for (alias in listOf("магниткосметик", "магниткосметикс", "magnitcosmetic", "магниткосметика"))
        put(alias, "магниткосметик")
}
private val generic = setOf("магазин", "супермаркет", "продукты", "рынок", "аптека", "кафе",
    "маркетплейс", "прочее", "ресторан", "топливо", "проезд", "покупки", "доставка", "кофе",
    "автобусы","маршрутки","троллейбусы","поезда","самолеты","такси","трамваи")
internal fun shopKey(sub: String): String {
    val key = sub.compact()
    return brands[key] ?: key.takeIf { it.length >= 3 && it !in generic }.orEmpty()
}

/** Radius includes a small allowance for the distance from the entrance to the POI. */
internal fun Geotag.searchArea(sub: String): Set<TileKey> {
    if (manual != null || accuracyMeters > 50 || abs(latitude) > 85 || shopKey(sub).isEmpty()) return emptySet()
    val radius = 52.0 / (40_000_000 * cos(Math.toRadians(latitude)))
    return tileKeys(DETAIL, original.project(), radius, radius)
}

internal fun Geotag.matchShop(sub: String, shops: Sequence<Shop>): Shop? {
    val key = shopKey(sub)
    if (manual != null || accuracyMeters > 50 || key.isBlank()) return null
    val radius = (accuracyMeters + 10.0).coerceIn(20.0, 50.0)
    val choices = shops.filter { it.key == key &&
        !(key == "магнит" && it.kind in setOf("cosmetics","chemist","pharmacy")) }
        .map { it to original.meters(it.position) }.filter { it.second <= radius }
        .sortedBy { it.second }.toList()
    val first = choices.firstOrNull() ?: return null
    // Duplicate buffered tile features describe the same POI. Two plausible branches do not.
    if (choices.any { (place, distance) ->
            first.first.position.meters(place.position) > 4 && distance - first.second < max(8f, accuracyMeters)
        }) return null
    return first.first
}
