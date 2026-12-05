package app.carmanager

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.Calendar
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class Backdrop(val label: String) { NONE("そのまま"), STUDIO("白スタジオ"), SKY("青空"), SUNSET("夕焼け"), NIGHT("夜"), PHOTO("写真から") }

/** 撮影モードの画像処理（すべて端末内で処理）。 */
object PhotoFx {
    const val WORK = 2048

    // ---------- 読み込み ----------

    fun loadUri(context: Context, uri: Uri, maxPx: Int = WORK): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var s = 1
        while (bounds.outWidth / (s * 2) >= maxPx || bounds.outHeight / (s * 2) >= maxPx) s *= 2
        val raw = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s })
        }
        val deg = context.contentResolver.openInputStream(uri)?.use { exifRotation(ExifInterface(it)) } ?: 0
        raw?.let { fit(rotate(it, deg), maxPx) }
    } catch (e: Exception) {
        null
    }

    fun loadFile(f: File, maxPx: Int = WORK): Bitmap? = try {
        val raw = Media.decodeSampled(f, maxPx)
        val deg = exifRotation(ExifInterface(f.absolutePath))
        raw?.let { fit(rotate(it, deg), maxPx) }
    } catch (e: Exception) {
        null
    }

    private fun exifRotation(e: ExifInterface): Int = when (e.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90
        ExifInterface.ORIENTATION_ROTATE_180 -> 180
        ExifInterface.ORIENTATION_ROTATE_270 -> 270
        else -> 0
    }

    private fun rotate(b: Bitmap, deg: Int): Bitmap =
        if (deg == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg.toFloat()) }, true)

    private fun fit(b: Bitmap, maxPx: Int): Bitmap {
        val sc = min(1f, maxPx.toFloat() / max(b.width, b.height))
        val out = if (sc < 1f) Bitmap.createScaledBitmap(b, (b.width * sc).roundToInt(), (b.height * sc).roundToInt(), true) else b
        return if (out.config == Bitmap.Config.ARGB_8888 && out.isMutable) out else out.copy(Bitmap.Config.ARGB_8888, true)
    }

    // ---------- きれい補正 ----------

    /** 明るさ・色かぶり・コントラスト・彩度・シャープさを整えて「洗車後っぽく」する。 */
    fun enhance(src: Bitmap, strength: Float): Bitmap {
        if (strength <= 0f) return src
        val w = src.width; val h = src.height; val n = w * h
        val px = IntArray(n); src.getPixels(px, 0, w, 0, 0, w, h)
        // チャンネルごとのヒストグラムから、暗い側・明るい側の0.5%を切って伸ばす（くすみ・色かぶり取り）
        val hr = IntArray(256); val hg = IntArray(256); val hb = IntArray(256)
        for (c in px) { hr[(c shr 16) and 255]++; hg[(c shr 8) and 255]++; hb[c and 255]++ }
        fun range(hist: IntArray): Pair<Int, Int> {
            val cut = (n * 0.005).toInt()
            var acc = 0; var lo = 0
            while (lo < 255 && acc + hist[lo] <= cut) { acc += hist[lo]; lo++ }
            acc = 0; var hi = 255
            while (hi > 0 && acc + hist[hi] <= cut) { acc += hist[hi]; hi-- }
            return if (hi - lo < 32) 0 to 255 else lo to hi
        }
        fun lut(r: Pair<Int, Int>) = IntArray(256) { v ->
            val st = ((v - r.first) * 255f / (r.second - r.first)).coerceIn(0f, 255f)
            (v + (st - v) * strength).roundToInt().coerceIn(0, 255)
        }
        val lr = lut(range(hr)); val lg = lut(range(hg)); val lb = lut(range(hb))
        val sat = 1f + 0.35f * strength
        val con = 1f + 0.12f * strength
        for (i in 0 until n) {
            val c = px[i]
            var r = lr[(c shr 16) and 255].toFloat(); var g = lg[(c shr 8) and 255].toFloat(); var b = lb[c and 255].toFloat()
            val l = 0.299f * r + 0.587f * g + 0.114f * b
            r = l + (r - l) * sat; g = l + (g - l) * sat; b = l + (b - l) * sat
            r = 128 + (r - 128) * con; g = 128 + (g - 128) * con; b = 128 + (b - 128) * con
            px[i] = (c and 0xFF000000.toInt()) or (clamp(r) shl 16) or (clamp(g) shl 8) or clamp(b)
        }
        // アンシャープマスク（ツヤ・輪郭を少し立たせる）
        val tmp = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        val small = Bitmap.createScaledBitmap(tmp, max(1, w / 3), max(1, h / 3), true)
        val blur = Bitmap.createScaledBitmap(small, w, h, true)
        val bp = IntArray(n); blur.getPixels(bp, 0, w, 0, 0, w, h)
        val amt = 0.55f * strength
        for (i in 0 until n) {
            val c = px[i]; val d = bp[i]
            val r = ((c shr 16) and 255) + amt * (((c shr 16) and 255) - ((d shr 16) and 255))
            val g = ((c shr 8) and 255) + amt * (((c shr 8) and 255) - ((d shr 8) and 255))
            val b = (c and 255) + amt * ((c and 255) - (d and 255))
            px[i] = (c and 0xFF000000.toInt()) or (clamp(r) shl 16) or (clamp(g) shl 8) or clamp(b)
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888, true)
    }

    private fun clamp(v: Float): Int = when { v < 0f -> 0; v > 255f -> 255; else -> v.toInt() }

    // ---------- 背景 ----------

    fun backdrop(kind: Backdrop, w: Int, h: Int, photo: Bitmap?): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val horizon = h * 0.62f
        fun grad(y0: Float, y1: Float, a: Int, b: Int) {
            p.shader = LinearGradient(0f, y0, 0f, y1, a, b, Shader.TileMode.CLAMP)
            c.drawRect(0f, y0, w.toFloat(), y1, p); p.shader = null
        }
        when (kind) {
            Backdrop.STUDIO, Backdrop.NONE -> {
                grad(0f, horizon, 0xFFFFFFFF.toInt(), 0xFFE7EAEE.toInt())
                grad(horizon, h.toFloat(), 0xFFD9DDE2.toInt(), 0xFFBFC5CC.toInt())
                p.shader = RadialGradient(w / 2f, horizon, w * 0.6f, 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p); p.shader = null
            }
            Backdrop.SKY -> {
                grad(0f, horizon, 0xFF3D8BE0.toInt(), 0xFFCDEBFF.toInt())
                grad(horizon, h.toFloat(), 0xFF7B8187.toInt(), 0xFF4C5156.toInt())
                p.color = 0x66FFFFFF; c.drawRect(0f, horizon, w.toFloat(), horizon + h * 0.006f, p)
                // 雲
                p.color = 0xCCFFFFFF.toInt()
                val r = java.util.Random(7)
                repeat(5) {
                    val cx = r.nextFloat() * w; val cy = r.nextFloat() * horizon * 0.5f + h * 0.05f; val s = w * (0.05f + r.nextFloat() * 0.05f)
                    c.drawCircle(cx, cy, s, p); c.drawCircle(cx + s, cy + s * 0.2f, s * 0.8f, p); c.drawCircle(cx - s, cy + s * 0.25f, s * 0.7f, p)
                }
            }
            Backdrop.SUNSET -> {
                p.shader = LinearGradient(0f, 0f, 0f, horizon, intArrayOf(0xFF2B1B4F.toInt(), 0xFFB8457A.toInt(), 0xFFF28C5A.toInt(), 0xFFFFD08A.toInt()), null, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w.toFloat(), horizon, p); p.shader = null
                p.shader = RadialGradient(w * 0.5f, horizon, w * 0.25f, 0xAAFFE7B0.toInt(), 0x00FFE7B0, Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w.toFloat(), horizon, p); p.shader = null
                grad(horizon, h.toFloat(), 0xFF3A2D3F.toInt(), 0xFF1E1A24.toInt())
            }
            Backdrop.NIGHT -> {
                grad(0f, horizon, 0xFF070B1F.toInt(), 0xFF1F2B4D.toInt())
                p.color = 0xFFFFFFFF.toInt()
                val r = java.util.Random(3)
                repeat(160) { c.drawCircle(r.nextFloat() * w, r.nextFloat() * horizon * 0.9f, r.nextFloat() * w * 0.0016f + 0.6f, p) }
                grad(horizon, h.toFloat(), 0xFF22252C.toInt(), 0xFF0E0F12.toInt())
                p.shader = RadialGradient(w / 2f, horizon + h * 0.12f, w * 0.45f, 0x40FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
                c.drawRect(0f, horizon, w.toFloat(), h.toFloat(), p); p.shader = null
            }
            Backdrop.PHOTO -> {
                if (photo != null) {
                    val sc = max(w.toFloat() / photo.width, h.toFloat() / photo.height)
                    val sw = (w / sc).toInt(); val sh = (h / sc).toInt()
                    val sx = (photo.width - sw) / 2; val sy = (photo.height - sh) / 2
                    c.drawBitmap(photo, Rect(sx, sy, sx + sw, sy + sh), Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
                } else grad(0f, h.toFloat(), 0xFFEEEEEE.toInt(), 0xFFCCCCCC.toInt())
            }
        }
        return bmp
    }

    /** 切り抜いた車（mask: 0〜1）を背景の上に重ねる。足元に影も付ける。 */
    fun composite(fg: Bitmap, mask: FloatArray, bg: Bitmap): Bitmap {
        val w = fg.width; val h = fg.height; val n = w * h
        if (mask.size != n) return fg
        val out = bg.copy(Bitmap.Config.ARGB_8888, true)
        // 影：車の範囲の下端に、ぼかした楕円
        var minX = w; var maxX = -1; var maxY = -1; var minY = h
        var i = 0
        for (y in 0 until h) for (x in 0 until w) {
            if (mask[i++] > 0.5f) { if (x < minX) minX = x; if (x > maxX) maxX = x; if (y > maxY) maxY = y; if (y < minY) minY = y }
        }
        if (maxX > minX && maxY > minY) {
            val c = Canvas(out)
            val bw = (maxX - minX).toFloat(); val bh = (maxY - minY).toFloat()
            val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000; maskFilter = BlurMaskFilter(max(4f, bh * 0.06f), BlurMaskFilter.Blur.NORMAL) }
            c.drawOval(RectF(minX - bw * 0.03f, maxY - bh * 0.05f, maxX + bw * 0.03f, maxY + bh * 0.05f), sp)
        }
        val fp = IntArray(n); fg.getPixels(fp, 0, w, 0, 0, w, h)
        val bp = IntArray(n); out.getPixels(bp, 0, w, 0, 0, w, h)
        for (k in 0 until n) {
            // 境界を少しくっきりさせる
            val a = ((mask[k] - 0.25f) / 0.5f).coerceIn(0f, 1f)
            if (a <= 0f) continue
            val f = fp[k]; val b = bp[k]
            if (a >= 1f) { bp[k] = f; continue }
            val r = (((f shr 16) and 255) * a + ((b shr 16) and 255) * (1 - a)).toInt()
            val g = (((f shr 8) and 255) * a + ((b shr 8) and 255) * (1 - a)).toInt()
            val bl = ((f and 255) * a + (b and 255) * (1 - a)).toInt()
            bp[k] = (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
        }
        out.setPixels(bp, 0, w, 0, 0, w, h)
        return out
    }

    // ---------- ナンバーのモザイク ----------

    /** rects は 0〜1 の割合で表した範囲。 */
    fun mosaic(src: Bitmap, rects: List<RectF>): Bitmap {
        if (rects.isEmpty()) return src
        val out = if (src.isMutable) src else src.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(out)
        val paint = Paint() // フィルタなしで拡大してブロック状にする
        for (r in rects) {
            val rr = Rect(
                (r.left * out.width).toInt().coerceIn(0, out.width - 1), (r.top * out.height).toInt().coerceIn(0, out.height - 1),
                (r.right * out.width).toInt().coerceIn(1, out.width), (r.bottom * out.height).toInt().coerceIn(1, out.height),
            )
            if (rr.width() < 2 || rr.height() < 2) continue
            val part = Bitmap.createBitmap(out, rr.left, rr.top, rr.width(), rr.height())
            val cells = max(1, rr.width() / max(6, rr.width() / 8))
            val small = Bitmap.createScaledBitmap(part, cells, max(1, cells * rr.height() / rr.width()), true)
            c.drawBitmap(small, null, rr, paint)
        }
        return out
    }

    // ---------- 日付の焼き付け ----------

    enum class StampColor(val label: String, val color: Int, val glow: Int) {
        ORANGE("オレンジ", 0xFFFF9B2F.toInt(), 0xFFFF5A00.toInt()),
        RED("赤", 0xFFFF5A3C.toInt(), 0xFFD01800.toInt()),
        YELLOW("黄", 0xFFFFD84A.toInt(), 0xFFFF9800.toInt()),
    }

    /** フィルムカメラ風の日付（例： '98  8 15）を右下に入れる。 */
    fun stamp(src: Bitmap, date: Long, seg: Typeface?, color: StampColor): Bitmap {
        val out = if (src.isMutable) src else src.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(out)
        val cal = Calendar.getInstance().apply { timeInMillis = date }
        val yy = "%02d".format(cal.get(Calendar.YEAR) % 100)
        val mm = cal.get(Calendar.MONTH) + 1
        val dd = cal.get(Calendar.DAY_OF_MONTH)
        // DSEG では "!" が全部消灯の1桁分の空白
        val pad = { v: Int -> if (v < 10) "!$v" else "$v" }
        val size = min(out.width, out.height) * 0.055f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.color; textSize = size; typeface = seg ?: Typeface.MONOSPACE
            setShadowLayer(size * 0.18f, 0f, 0f, color.glow)
        }
        val tokens = listOf(yy, pad(mm), pad(dd))
        val gap = size * 0.55f
        val widths = tokens.map { p.measureText(it) }
        val apos = Paint(p).apply { typeface = Typeface.DEFAULT_BOLD }
        val aposW = apos.measureText("'") + size * 0.08f
        val total = aposW + widths.sum() + gap * (tokens.size - 1)
        var x = out.width - out.width * 0.05f - total
        val y = out.height - out.height * 0.05f
        c.drawText("'", x, y - size * 0.45f, apos); x += aposW
        tokens.forEachIndexed { i, t -> c.drawText(t, x, y, p); x += widths[i] + gap }
        return out
    }

    // ---------- 保存 ----------

    /** 端末のギャラリー（Pictures/クルマ手帳）に保存。Android 10 以上。 */
    fun saveToGallery(context: Context, bmp: Bitmap): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        return try {
            val v = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "kuruma_${System.currentTimeMillis()}.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/クルマ手帳")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return false
            context.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            true
        } catch (e: Exception) {
            false
        }
    }

    fun saveToApp(context: Context, bmp: Bitmap): String {
        val f = Media.newFile(context, "jpg")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        return f.name
    }
}

// ---------- 端末内AI（ML Kit） ----------

private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { cont.resume(it) }
    addOnFailureListener { cont.resumeWithException(it) }
}

object CarAi {
    /** 車（被写体）の切り抜きマスク。0〜1 の配列（画像と同じ大きさ）。 */
    suspend fun segment(bmp: Bitmap): FloatArray {
        val seg = SubjectSegmentation.getClient(
            SubjectSegmenterOptions.Builder().enableForegroundConfidenceMask().build()
        )
        try {
            val res = seg.process(InputImage.fromBitmap(bmp, 0)).awaitTask()
            val buf = res.foregroundConfidenceMask ?: throw IllegalStateException("切り抜けませんでした")
            buf.rewind()
            val arr = FloatArray(buf.remaining())
            buf.get(arr)
            return arr
        } finally {
            seg.close()
        }
    }

    private val plateNumber = Regex("""[0-9・･.]{1,2}\s*[-ー－―‐]\s*[0-9]{2}""")
    private val plateDigits = Regex("""^[0-9・･.\s\-ー－―‐]{4,6}$""")

    /** ナンバープレートらしい範囲を探す（0〜1 の割合）。 */
    suspend fun findPlates(bmp: Bitmap): List<RectF> {
        val rec = TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
        try {
            val text = rec.process(InputImage.fromBitmap(bmp, 0)).awaitTask()
            val out = mutableListOf<RectF>()
            for (block in text.textBlocks) for (line in block.lines) {
                val t = line.text.trim()
                val box = line.boundingBox ?: continue
                if (!plateNumber.containsMatchIn(t) && !plateDigits.matches(t)) continue
                if (t.count { it.isDigit() } < 3) continue
                val w = box.width().toFloat(); val h = box.height().toFloat()
                // 大きい数字の行から、上の地名・分類番号と左のひらがなまで含めて広げる
                val r = RectF(
                    (box.left - w * 0.35f) / bmp.width, (box.top - h * 1.2f) / bmp.height,
                    (box.right + w * 0.12f) / bmp.width, (box.bottom + h * 0.3f) / bmp.height,
                )
                r.left = r.left.coerceIn(0f, 1f); r.top = r.top.coerceIn(0f, 1f); r.right = r.right.coerceIn(0f, 1f); r.bottom = r.bottom.coerceIn(0f, 1f)
                if (out.none { RectF.intersects(it, r) }) out.add(r)
            }
            return out
        } finally {
            rec.close()
        }
    }
}
