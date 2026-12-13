package app.carmanager

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

const val MAX_CARS = 100

/** 記録の種類。defaultMonths / defaultKm は「次回の目安」を自動入力するときの標準値（0 は使わない）。 */
enum class Category(val label: String, val defaultMonths: Int, val defaultKm: Int) {
    OIL("エンジンオイル", 6, 5000),
    CVT("CVT・ATフルード", 0, 40000),
    AIR_FILTER("エアクリーナー", 24, 30000),
    AC_FILTER("エアコンフィルター", 12, 15000),
    WIPER("ワイパー", 12, 0),
    INSPECTION("車検・点検", 0, 0),
    INSURANCE("自動車保険", 12, 0),
    ETC("ETC車載器", 0, 0),
    ETC_CARD("ETCカード", 0, 0),
    MOD("改造・オプション", 0, 0),
    RESERVATION("修理予約", 0, 0),
    REPAIR("修理", 0, 0),
    BREAKDOWN("故障", 0, 0),
    ACCIDENT("事故", 0, 0),
    FUEL("給油・燃費", 0, 0),
    /** 走行距離だけのメモ（保険の距離チェック用）。 */
    ODO("走行距離メモ", 0, 0);

    companion object {
        fun of(name: String): Category = entries.firstOrNull { it.name == name } ?: REPAIR
    }
}

enum class MediaType { PHOTO, VIDEO, AUDIO }

/** 添付ファイル。path はアプリ内 files/media/ からの相対パス。 */
data class Attachment(val path: String, val type: MediaType) {
    fun toJson() = JSONObject().put("path", path).put("type", type.name)

    companion object {
        fun from(o: JSONObject) = Attachment(
            o.optString("path"),
            MediaType.entries.firstOrNull { it.name == o.optString("type") } ?: MediaType.PHOTO
        )
    }
}

data class Car(
    val id: String = newId(),
    val name: String = "",
    val maker: String = "",
    val model: String = "",
    val year: String = "",
    val plate: String = "",
    val color: String = "",
    /** カラーナンバー（カラーコード）。タッチペン・板金・パーツ注文で使う。 */
    val colorCode: String = "",
    val purchaseDate: Long? = null,
    val releaseDate: Long? = null,
    val isCurrent: Boolean = true,
    val startOdometer: Int? = null,
    val memo: String = "",
    val photo: String? = null,
    /** 思い出用の写真（表紙 photo 以外）。files/media/ からの相対パス。 */
    val photos: List<String> = emptyList(),
    val comments: List<Comment> = emptyList(),
    /** 手放したときの走行距離。 */
    val endOdometer: Int? = null,
    /** 車検証の記載事項（QR読み取り・手入力）。 */
    val shaken: Map<String, String> = emptyMap(),
    /** 車検証（券面）の写真。 */
    val shakenPhotos: List<String> = emptyList(),
    /** 車両情報（スペックメモ）：決まった項目。 */
    val specs: Map<String, String> = emptyMap(),
    /** 車両情報：自分で追加した項目（名前と内容）。 */
    val customSpecs: List<Pair<String, String>> = emptyList(),
    /** 最後に変更した時刻（PCとの統合で新しい方を残すため）。 */
    val updatedAt: Long = 0,
) {
    /** 表紙を含むすべての写真。 */
    fun allPhotos(): List<String> = (listOfNotNull(photo) + photos).distinct()

    /** 削除時に消すファイル（思い出の写真＋車検証の写真）。 */
    fun allFiles(): List<String> = (allPhotos() + shakenPhotos).distinct()

    fun displayName() = name.ifBlank { listOf(maker, model).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "名前のない車" } }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("maker", maker).put("model", model)
        .put("year", year).put("plate", plate).put("color", color).put("colorCode", colorCode)
        .putOpt("purchaseDate", purchaseDate).putOpt("releaseDate", releaseDate)
        .put("isCurrent", isCurrent).putOpt("startOdometer", startOdometer)
        .put("memo", memo).putOpt("photo", photo)
        .put("photos", JSONArray(photos))
        .put("comments", JSONArray().also { a -> comments.forEach { a.put(it.toJson()) } })
        .putOpt("endOdometer", endOdometer)
        .put("shaken", JSONObject().also { o -> shaken.forEach { (k, v) -> o.put(k, v) } })
        .put("shakenPhotos", JSONArray(shakenPhotos))
        .put("updatedAt", updatedAt)
        .put("specs", JSONObject().also { o -> specs.forEach { (k, v) -> o.put(k, v) } })
        .put("customSpecs", JSONArray().also { a -> customSpecs.forEach { (l, v) -> a.put(JSONObject().put("label", l).put("value", v)) } })

    companion object {
        fun from(o: JSONObject) = Car(
            id = o.optString("id", newId()),
            name = o.optString("name"),
            maker = o.optString("maker"),
            model = o.optString("model"),
            year = o.optString("year"),
            plate = o.optString("plate"),
            color = o.optString("color"),
            colorCode = o.optString("colorCode"),
            purchaseDate = o.optLongOrNull("purchaseDate"),
            releaseDate = o.optLongOrNull("releaseDate"),
            isCurrent = o.optBoolean("isCurrent", true),
            startOdometer = o.optIntOrNull("startOdometer"),
            memo = o.optString("memo"),
            photo = o.optStringOrNull("photo"),
            photos = o.optJSONArray("photos")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } } ?: emptyList(),
            comments = o.optJSONArray("comments")?.let { a -> (0 until a.length()).map { Comment.from(a.getJSONObject(it)) } } ?: emptyList(),
            endOdometer = o.optIntOrNull("endOdometer"),
            shaken = o.optJSONObject("shaken")?.let { j -> j.keys().asSequence().associateWith { j.optString(it) } } ?: emptyMap(),
            updatedAt = o.optLong("updatedAt", 0),
            specs = o.optJSONObject("specs")?.let { j -> j.keys().asSequence().associateWith { j.optString(it) } } ?: emptyMap(),
            customSpecs = o.optJSONArray("customSpecs")?.let { a ->
                (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { it.optString("label") to it.optString("value") } }
            } ?: emptyList(),
            shakenPhotos = o.optJSONArray("shakenPhotos")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() } } ?: emptyList(),
        )
    }
}

/** 思い出の車へのコメント（日付つきのひとこと）。 */
data class Comment(val id: String = newId(), val date: Long = System.currentTimeMillis(), val text: String = "") {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("date", date).put("text", text)

    companion object {
        fun from(o: JSONObject) = Comment(o.optString("id", newId()), o.optLong("date", System.currentTimeMillis()), o.optString("text"))
    }
}

data class Rec(
    val id: String = newId(),
    val carId: String,
    val category: Category,
    val date: Long = System.currentTimeMillis(),
    val odometer: Int? = null,
    val place: String = "",
    val cost: Int? = null,
    val memo: String = "",
    val extras: Map<String, String> = emptyMap(),
    val attachments: List<Attachment> = emptyList(),
    val nextDate: Long? = null,
    val nextOdometer: Int? = null,
    val updatedAt: Long = 0,
) {
    fun x(key: String) = extras[key].orEmpty()
    fun flag(key: String) = extras[key] == "true"

    fun toJson(): JSONObject {
        val ex = JSONObject()
        extras.forEach { (k, v) -> ex.put(k, v) }
        val att = JSONArray()
        attachments.forEach { att.put(it.toJson()) }
        return JSONObject()
            .put("id", id).put("carId", carId).put("category", category.name)
            .put("date", date).putOpt("odometer", odometer).put("place", place)
            .putOpt("cost", cost).put("memo", memo).put("extras", ex).put("attachments", att)
            .putOpt("nextDate", nextDate).putOpt("nextOdometer", nextOdometer)
            .put("updatedAt", updatedAt)
    }

    companion object {
        fun from(o: JSONObject): Rec {
            val ex = mutableMapOf<String, String>()
            o.optJSONObject("extras")?.let { e -> e.keys().forEach { k -> ex[k] = e.optString(k) } }
            val att = mutableListOf<Attachment>()
            o.optJSONArray("attachments")?.let { a -> for (i in 0 until a.length()) att.add(Attachment.from(a.getJSONObject(i))) }
            return Rec(
                id = o.optString("id", newId()),
                carId = o.optString("carId"),
                category = Category.of(o.optString("category")),
                date = o.optLong("date", System.currentTimeMillis()),
                odometer = o.optIntOrNull("odometer"),
                place = o.optString("place"),
                cost = o.optIntOrNull("cost"),
                memo = o.optString("memo"),
                extras = ex,
                attachments = att,
                nextDate = o.optLongOrNull("nextDate"),
                nextOdometer = o.optIntOrNull("nextOdometer"),
                updatedAt = o.optLong("updatedAt", 0),
            )
        }
    }
}

data class Settings(
    val licenseExpiry: Long? = null,
    val licenseColor: String = "",
    val apiKey: String = "",
    val aiModel: String = AiApi.DEFAULT_MODEL,
    val notifyDays: List<Int> = listOf(30, 7, 1, 0),
    val selectedCarId: String? = null,
    val updatedAt: Long = 0,
) {
    fun toJson(): JSONObject = JSONObject()
        .putOpt("licenseExpiry", licenseExpiry).put("licenseColor", licenseColor)
        .put("apiKey", apiKey).put("aiModel", aiModel)
        .put("notifyDays", JSONArray(notifyDays))
        .putOpt("selectedCarId", selectedCarId)
        .put("updatedAt", updatedAt)

    companion object {
        fun from(o: JSONObject?): Settings {
            if (o == null) return Settings()
            val days = mutableListOf<Int>()
            o.optJSONArray("notifyDays")?.let { a -> for (i in 0 until a.length()) days.add(a.optInt(i)) }
            return Settings(
                licenseExpiry = o.optLongOrNull("licenseExpiry"),
                licenseColor = o.optString("licenseColor"),
                // 以前の Claude 用の設定は Gemini では使えないので、入れ直してもらう
                apiKey = if (o.optString("aiModel").startsWith("claude")) "" else o.optString("apiKey"),
                aiModel = o.optString("aiModel").takeIf { it.isNotBlank() && !it.startsWith("claude") } ?: AiApi.DEFAULT_MODEL,
                notifyDays = if (days.isEmpty()) listOf(30, 7, 1, 0) else days,
                selectedCarId = o.optStringOrNull("selectedCarId"),
                updatedAt = o.optLong("updatedAt", 0),
            )
        }
    }
}

data class AppData(
    val cars: List<Car> = emptyList(),
    val records: List<Rec> = emptyList(),
    val settings: Settings = Settings(),
    /** 注意ポイント（取締り・速度が変わる所など）。 */
    val points: List<WatchPoint> = emptyList(),
    /** 削除したもののID → 削除した時刻（PCとの統合で消したものが復活しないように）。 */
    val deleted: Map<String, Long> = emptyMap(),
) {
    fun car(id: String) = cars.firstOrNull { it.id == id }
    fun rec(id: String) = records.firstOrNull { it.id == id }
    fun recordsOf(carId: String, cat: Category) =
        records.filter { it.carId == carId && it.category == cat }.sortedByDescending { it.date }

    /** その車の最新の走行距離（全記録の中で最大のもの）。 */
    fun latestOdometer(carId: String): Int? {
        val car = car(carId)
        val fromRecs = records.filter { it.carId == carId }.mapNotNull { it.odometer }.maxOrNull()
        return listOfNotNull(fromRecs, car?.startOdometer, car?.endOdometer).maxOrNull()
    }

    fun toJson(): JSONObject {
        val c = JSONArray(); cars.forEach { c.put(it.toJson()) }
        val r = JSONArray(); records.forEach { r.put(it.toJson()) }
        val p = JSONArray(); points.forEach { p.put(it.toJson()) }
        val d = JSONObject(); deleted.forEach { (k, v) -> d.put(k, v) }
        return JSONObject().put("version", 2).put("cars", c).put("records", r).put("settings", settings.toJson())
            .put("points", p).put("deleted", d)
    }

    companion object {
        fun from(o: JSONObject): AppData {
            val cars = mutableListOf<Car>()
            o.optJSONArray("cars")?.let { a -> for (i in 0 until a.length()) cars.add(Car.from(a.getJSONObject(i))) }
            val recs = mutableListOf<Rec>()
            o.optJSONArray("records")?.let { a -> for (i in 0 until a.length()) recs.add(Rec.from(a.getJSONObject(i))) }
            val pts = mutableListOf<WatchPoint>()
            o.optJSONArray("points")?.let { a -> for (i in 0 until a.length()) pts.add(WatchPoint.from(a.getJSONObject(i))) }
            val del = o.optJSONObject("deleted")?.let { j -> j.keys().asSequence().associateWith { j.optLong(it) } } ?: emptyMap()
            return AppData(cars, recs, Settings.from(o.optJSONObject("settings")), pts, del)
        }
    }
}

// ---------- 注意ポイント ----------

/** 近づいたら知らせる場所。 */
data class WatchPoint(
    val id: String = newId(),
    val name: String = "",
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    /** 知らせる距離（m）。 */
    val radius: Int = 300,
    val kind: String = "取締り",
    val speedLimit: Int? = null,
    val memo: String = "",
    val enabled: Boolean = true,
    val updatedAt: Long = 0,
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("lat", lat).put("lon", lon)
        .put("radius", radius).put("kind", kind).putOpt("speedLimit", speedLimit).put("memo", memo)
        .put("enabled", enabled).put("updatedAt", updatedAt)

    companion object {
        val KINDS = listOf("取締り", "オービス", "速度が変わる", "一時停止", "危ない所", "その他")

        fun from(o: JSONObject) = WatchPoint(
            id = o.optString("id", newId()), name = o.optString("name"),
            lat = o.optDouble("lat", 0.0), lon = o.optDouble("lon", 0.0),
            radius = o.optInt("radius", 300).coerceIn(50, 3000), kind = o.optString("kind").ifBlank { "その他" },
            speedLimit = o.optIntOrNull("speedLimit"), memo = o.optString("memo"),
            enabled = o.optBoolean("enabled", true), updatedAt = o.optLong("updatedAt", 0),
        )
    }
}

/** 2点間の距離（m）。 */
fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6371000.0
    val dLat = Math.toRadians(lat2 - lat1); val dLon = Math.toRadians(lon2 - lon1)
    val a = Math.sin(dLat / 2).let { it * it } + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2).let { it * it }
    return 2 * r * Math.asin(Math.sqrt(a.coerceIn(0.0, 1.0)))
}

// ---------- PCとの統合 ----------

data class MergeResult(val data: AppData, val added: Int, val updated: Int, val removed: Int, val removedRecs: List<Rec>, val removedCars: List<Car>)

/**
 * 2つのデータを統合する。同じIDは「最後に変更した方」を残し、
 * どちらかで削除したもの（削除時刻が変更時刻より新しい）は消す。
 */
fun merge(local: AppData, other: AppData): MergeResult {
    val deleted = (local.deleted.keys + other.deleted.keys).associateWith { maxOf(local.deleted[it] ?: 0, other.deleted[it] ?: 0) }
    var added = 0; var updated = 0
    fun <T> mergeList(a: List<T>, b: List<T>, id: (T) -> String, time: (T) -> Long): List<T> {
        val map = LinkedHashMap<String, T>()
        a.forEach { map[id(it)] = it }
        b.forEach { x ->
            val cur = map[id(x)]
            val dead = deleted[id(x)]?.let { it >= time(x) } ?: false
            if (cur == null) { map[id(x)] = x; if (!dead) added++ }
            else if (time(x) > time(cur)) { map[id(x)] = x; if (!dead) updated++ }
        }
        return map.values.filter { x -> deleted[id(x)]?.let { it < time(x) } ?: true }
    }
    val cars = mergeList(local.cars, other.cars, { it.id }, { it.updatedAt })
    val recs = mergeList(local.records, other.records, { it.id }, { it.updatedAt }).filter { r -> cars.any { it.id == r.carId } }
    val pts = mergeList(local.points, other.points, { it.id }, { it.updatedAt })
    // 設定は新しい方。ただしAPIキー・選択中の車はこのスマホのもの
    val st = if (other.settings.updatedAt > local.settings.updatedAt)
        other.settings.copy(apiKey = local.settings.apiKey, aiModel = local.settings.aiModel, selectedCarId = local.settings.selectedCarId)
    else local.settings
    val removedRecs = local.records.filter { l -> recs.none { it.id == l.id } }
    val removedCars = local.cars.filter { l -> cars.none { it.id == l.id } }
    val removed = removedRecs.size + removedCars.size + local.points.count { l -> pts.none { it.id == l.id } }
    return MergeResult(AppData(cars, recs, st, pts, deleted), added, updated, removed, removedRecs, removedCars)
}

// ---------- 走行距離型の自動車保険 ----------

data class InsuranceKm(
    val rec: Rec,
    val contractOdo: Int,
    val limitKm: Int,
    val maxOdo: Int,
    val current: Int?,
    val currentDate: Long?,
    /** 満期までのペースで走ったときの、契約期間中の予想走行距離。 */
    val projected: Int?,
) {
    val used get() = current?.let { (it - contractOdo).coerceAtLeast(0) }
    val left get() = current?.let { maxOdo - it }
    val paceOver get() = projected != null && projected > limitKm
}

/** いちばん新しい保険の記録に契約距離が入っていれば、距離の状況を返す。 */
fun insuranceKm(data: AppData, carId: String): InsuranceKm? {
    val r = data.recordsOf(carId, Category.INSURANCE).firstOrNull() ?: return null
    val start = parseIntLoose(r.x("contractOdo")) ?: return null
    val limit = parseIntLoose(r.x("limitKm"))?.takeIf { it > 0 } ?: return null
    val latest = data.records.filter { it.carId == carId && it.odometer != null }.maxByOrNull { it.odometer!! }
    val cur = data.latestOdometer(carId)
    val now = System.currentTimeMillis()
    val end = r.nextDate ?: addYears(r.date, 1)
    val total = (end - r.date).coerceAtLeast(DAY)
    val elapsed = (now - r.date).coerceIn(0, total)
    val projected = if (cur != null && elapsed >= 14 * DAY && cur > start) ((cur - start).toDouble() * total / elapsed).toInt() else null
    return InsuranceKm(r, start, limit, start + limit, cur, latest?.date, projected)
}

fun newId(): String = UUID.randomUUID().toString()

fun JSONObject.optLongOrNull(key: String): Long? = if (has(key) && !isNull(key)) optLong(key) else null
fun JSONObject.optIntOrNull(key: String): Int? = if (has(key) && !isNull(key)) optInt(key) else null
fun JSONObject.optStringOrNull(key: String): String? = if (has(key) && !isNull(key)) optString(key) else null

// ---------- 燃費 ----------

data class FuelPoint(val date: Long, val odometer: Int, val kmPerL: Double)

/**
 * 満タン法で燃費を計算する。満タン給油から次の満タン給油までの
 * 走行距離 ÷ その間に入れた量（2回目の満タン分を含む）。
 */
fun fuelEconomy(fuels: List<Rec>): List<FuelPoint> {
    val sorted = fuels.filter { it.odometer != null }.sortedBy { it.odometer }
    val out = mutableListOf<FuelPoint>()
    var lastFullOdo: Int? = null
    var liters = 0.0
    for (f in sorted) {
        val l = f.x("liters").toDoubleOrNull() ?: 0.0
        val full = f.extras["full"] != "false"
        val odo = f.odometer ?: continue
        if (lastFullOdo == null) {
            if (full) lastFullOdo = odo
            continue
        }
        liters += l
        if (full) {
            val dist = odo - lastFullOdo
            if (dist > 0 && liters > 0) out.add(FuelPoint(f.date, odo, dist / liters))
            lastFullOdo = odo
            liters = 0.0
        }
    }
    return out
}

fun averageEconomy(fuels: List<Rec>): Double? {
    val pts = fuelEconomy(fuels)
    if (pts.isEmpty()) return null
    // 区間ごとの単純平均ではなく、総距離 ÷ 総給油量で求める
    val sorted = fuels.filter { it.odometer != null }.sortedBy { it.odometer }
    val firstFull = sorted.firstOrNull { it.extras["full"] != "false" } ?: return null
    val lastFull = sorted.lastOrNull { it.extras["full"] != "false" } ?: return null
    val dist = (lastFull.odometer ?: 0) - (firstFull.odometer ?: 0)
    val liters = sorted.filter { (it.odometer ?: 0) > (firstFull.odometer ?: 0) && (it.odometer ?: 0) <= (lastFull.odometer ?: 0) }
        .sumOf { it.x("liters").toDoubleOrNull() ?: 0.0 }
    return if (dist > 0 && liters > 0) dist / liters else pts.map { it.kmPerL }.average()
}
