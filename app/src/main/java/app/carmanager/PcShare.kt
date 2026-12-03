package app.carmanager

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.util.Base64
import android.widget.Toast
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/** PC の閲覧ページで開くためのファイルを作って共有する。 */
object PcShare {
    const val VIEWER_URL = "https://takashi999-creator.github.io/car-manager/"

    fun share(context: Context) {
        try {
            val f = buildFile(context)
            val uri = Media.uriOf(context, f)
            val i = Intent(Intent.ACTION_SEND)
                .setType("application/json")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, "クルマ手帳のデータ")
                .putExtra(Intent.EXTRA_TEXT, "PCでこのファイルを $VIEWER_URL で開いてください。")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            i.clipData = ClipData.newRawUri("", uri)
            context.startActivity(Intent.createChooser(i, "PCへ送る（Googleドライブ・メールなど）"))
        } catch (e: Exception) {
            Toast.makeText(context, "ファイルを作れませんでした", Toast.LENGTH_SHORT).show()
        }
    }

    private fun buildFile(context: Context): File {
        val data = Store.data
        val o: JSONObject = data.copy(settings = data.settings.copy(apiKey = "")).toJson()
        o.put("exportedAt", System.currentTimeMillis())
        o.put("app", "kuruma-techo")
        // 車の写真は小さくして入れる（一覧で見分けやすいように）
        val photos = JSONObject()
        data.cars.forEach { car ->
            val p = car.photo ?: return@forEach
            val f = Media.file(context, p)
            if (!f.exists()) return@forEach
            Media.decodeSampled(f, 240)?.let { bmp -> photos.put(car.id, toDataUrl(bmp)) }
        }
        o.put("carPhotos", photos)
        // 思い出の車はアルバムの写真も小さくして入れる（1台6枚まで）
        val album = JSONObject()
        data.cars.filter { !it.isCurrent }.forEach { car ->
            val arr = org.json.JSONArray()
            car.photos.take(6).forEach { p ->
                val f = Media.file(context, p)
                if (f.exists()) Media.decodeSampled(f, 200)?.let { bmp -> arr.put(toDataUrl(bmp, 240)) }
            }
            if (arr.length() > 0) album.put(car.id, arr)
        }
        o.put("memoryPhotos", album)
        val name = "kuruma-techo_${fmtDate(System.currentTimeMillis()).replace("/", "")}.json"
        val f = File(Media.shareDir(context), name)
        f.writeText(o.toString())
        return f
    }

    private fun toDataUrl(src: Bitmap, max: Int = 320): String {
        val scale = minOf(1f, max.toFloat() / maxOf(src.width, src.height))
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).toInt(), (src.height * scale).toInt(), true) else src
        val bos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 75, bos)
        return "data:image/jpeg;base64," + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
    }
}
