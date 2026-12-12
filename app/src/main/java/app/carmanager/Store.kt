package app.carmanager

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.File

/** アプリ内の全データ。端末内の data.json 1ファイルに保存する。 */
object Store {
    var data by mutableStateOf(AppData())
        private set

    private var file: File? = null
    private var appContext: Context? = null

    fun init(context: Context) {
        if (file != null) return
        appContext = context.applicationContext
        val f = File(context.filesDir, "data.json")
        file = f
        data = load(f)
    }

    /** バックグラウンド（通知処理）から読むとき用。 */
    fun loadFresh(context: Context): AppData = load(File(context.filesDir, "data.json"))

    private fun load(f: File): AppData = try {
        if (f.exists()) AppData.from(JSONObject(f.readText())) else AppData()
    } catch (e: Exception) {
        // 壊れていた場合はバックアップから
        val bak = File(f.parentFile, "data.json.bak")
        try { if (bak.exists()) AppData.from(JSONObject(bak.readText())) else AppData() } catch (_: Exception) { AppData() }
    }

    @Synchronized
    private fun save(newData: AppData) {
        data = newData
        val f = file ?: return
        val tmp = File(f.parentFile, "data.json.tmp")
        tmp.writeText(newData.toJson().toString())
        if (f.exists()) f.copyTo(File(f.parentFile, "data.json.bak"), overwrite = true)
        if (!tmp.renameTo(f)) { f.writeText(tmp.readText()); tmp.delete() }
    }

    private fun now() = System.currentTimeMillis()

    /** 削除の記録（PCと統合したときに復活しないように）。 */
    private fun tomb(vararg ids: String): Map<String, Long> = data.deleted + ids.associateWith { now() }

    fun upsertCar(input: Car) {
        val car = input.copy(updatedAt = now())
        val list = data.cars.toMutableList()
        val i = list.indexOfFirst { it.id == car.id }
        if (i >= 0) list[i] = car else list.add(car)
        save(data.copy(cars = list))
    }

    fun deleteCar(id: String) {
        val ctx = appContext
        val removed = data.records.filter { it.carId == id }
        if (ctx != null) {
            removed.flatMap { it.attachments }.forEach { Media.delete(ctx, it) }
            data.car(id)?.allFiles()?.forEach { Media.deletePath(ctx, it) }
        }
        save(data.copy(
            cars = data.cars.filter { it.id != id }, records = data.records.filter { it.carId != id },
            deleted = tomb(id, *removed.map { it.id }.toTypedArray()),
        ))
    }

    fun upsertRec(input: Rec) {
        val rec = input.copy(updatedAt = now())
        val list = data.records.toMutableList()
        val i = list.indexOfFirst { it.id == rec.id }
        if (i >= 0) list[i] = rec else list.add(rec)
        save(data.copy(records = list))
    }

    fun deleteRec(id: String) {
        val ctx = appContext
        data.rec(id)?.attachments?.forEach { if (ctx != null) Media.delete(ctx, it) }
        save(data.copy(records = data.records.filter { it.id != id }, deleted = tomb(id)))
    }

    fun updateSettings(s: Settings) = save(data.copy(settings = s.copy(updatedAt = now())))

    // 選んでいる車はこのスマホだけの設定なので、変更時刻は更新しない
    fun selectCar(id: String) {
        if (data.settings.selectedCarId != id) save(data.copy(settings = data.settings.copy(selectedCarId = id)))
    }

    fun upsertPoint(input: WatchPoint) {
        val p = input.copy(updatedAt = now())
        val list = data.points.toMutableList()
        val i = list.indexOfFirst { it.id == p.id }
        if (i >= 0) list[i] = p else list.add(p)
        save(data.copy(points = list))
    }

    fun deletePoint(id: String) = save(data.copy(points = data.points.filter { it.id != id }, deleted = tomb(id)))

    /** PCで編集したデータを統合する。失敗したら null。 */
    fun mergeJson(text: String): MergeResult? = try {
        val other = AppData.from(JSONObject(text))
        val r = merge(data, other)
        val ctx = appContext
        if (ctx != null) {
            // 統合で消えた記録・車の写真などを片付ける
            r.removedRecs.flatMap { it.attachments }.forEach { Media.delete(ctx, it) }
            r.removedCars.flatMap { it.allFiles() }.forEach { Media.deletePath(ctx, it) }
        }
        save(r.data)
        r
    } catch (e: Exception) {
        null
    }

    // APIキーはバックアップに含めない
    fun exportJson(): String = data.copy(settings = data.settings.copy(apiKey = "")).toJson().toString(2)

    /** バックアップの読み込み。成功したら true。 */
    fun importJson(text: String): Boolean = try {
        val d = AppData.from(JSONObject(text))
        save(d.copy(settings = d.settings.copy(apiKey = d.settings.apiKey.ifBlank { data.settings.apiKey })))
        true
    } catch (e: Exception) {
        false
    }
}
