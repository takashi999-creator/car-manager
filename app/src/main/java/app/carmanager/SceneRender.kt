package app.carmanager

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 撮影モードの「背景の差し替え」。Android の部品を使わない純粋な計算だけで作っている
 * （パソコン上でも同じ結果を試せるように）。画像は ARGB の IntArray でやりとりする。
 */
enum class Scene(val label: String, val reflect: Float, val defBlur: Float) {
    NONE("そのまま", 0f, 0f),
    SHOWROOM("ショールーム", 0.32f, 0.35f),
    STUDIO("白スタジオ", 0.12f, 0.2f),
    CITY_NIGHT("夜の街", 0.22f, 0.8f),
    SUNSET("夕焼けの道", 0.05f, 0.45f),
    COAST("海辺", 0.0f, 0.4f),
    MOUNTAIN("山道", 0.0f, 0.45f),
    PHOTO("自分の写真", 0.0f, 0.3f),
}

/** 背景合成の調整値。 */
data class SceneOpts(
    val blur: Float = -1f,      // 背景ぼかし 0〜1（-1 = シーンのおすすめ）
    val scale: Float = 1f,      // 車の大きさ
    val dx: Float = 0f,         // 車の位置（画像幅に対する割合）
    val dy: Float = 0f,
    val shadow: Float = 1f,     // 影の濃さ 0〜1.5
    val harmonize: Boolean = true, // 車の色味を背景に合わせる
)

/** 0〜1 の RGB を持つ作業用の画像。 */
class FImg(val w: Int, val h: Int) {
    val r = FloatArray(w * h); val g = FloatArray(w * h); val b = FloatArray(w * h)

    fun set(i: Int, cr: Float, cg: Float, cb: Float) { r[i] = cr; g[i] = cg; b[i] = cb }

    fun toArgb(): IntArray = IntArray(w * h) { i ->
        (0xFF shl 24) or (q(r[i]) shl 16) or (q(g[i]) shl 8) or q(b[i])
    }

    fun copy(): FImg = FImg(w, h).also { r.copyInto(it.r); g.copyInto(it.g); b.copyInto(it.b) }

    companion object {
        fun q(v: Float): Int = (v * 255f + 0.5f).toInt().coerceIn(0, 255)
        fun fromArgb(px: IntArray, w: Int, h: Int): FImg = FImg(w, h).also { f ->
            for (i in px.indices) { val c = px[i]; f.set(i, ((c shr 16) and 255) / 255f, ((c shr 8) and 255) / 255f, (c and 255) / 255f) }
        }
    }
}

object SceneRender {

    // ---------- 雑音（雲・路面・山の形） ----------

    private fun hash(x: Int, y: Int, seed: Int): Float {
        var h = x * 374761393 + y * 668265263 + seed * 982451653
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0xFFFFFF) / 16777215f
    }

    private fun sm(t: Float) = t * t * (3 - 2 * t)

    fun noise(x: Float, y: Float, seed: Int): Float {
        val xi = floor(x).toInt(); val yi = floor(y).toInt()
        val fx = sm(x - xi); val fy = sm(y - yi)
        val a = hash(xi, yi, seed); val b = hash(xi + 1, yi, seed)
        val c = hash(xi, yi + 1, seed); val d = hash(xi + 1, yi + 1, seed)
        return (a + (b - a) * fx) + ((c + (d - c) * fx) - (a + (b - a) * fx)) * fy
    }

    /** もくもくした雲の形（座標をゆがませた fbm）。 */
    fun cloudN(x: Float, y: Float, seed: Int): Float {
        val wx = fbm(x * 0.7f, y * 0.7f, 3, seed + 101) - 0.5f
        val wy = fbm(x * 0.7f + 5.2f, y * 0.7f + 1.3f, 3, seed + 202) - 0.5f
        return fbm(x + wx * 1.0f, y + wy * 1.0f, 6, seed)
    }

    fun fbm(x: Float, y: Float, oct: Int, seed: Int): Float {
        var s = 0f; var a = 0.5f; var f = 1f; var n = 0f
        for (o in 0 until oct) { s += a * noise(x * f, y * f, seed + o * 17); n += a; a *= 0.5f; f *= 2.03f }
        return s / n
    }

    private fun clamp01(v: Float) = if (v < 0f) 0f else if (v > 1f) 1f else v
    private fun smooth(e0: Float, e1: Float, v: Float) = sm(clamp01((v - e0) / (e1 - e0)))
    private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

    // ---------- ぼかし ----------

    /** 箱型ぼかしを3回（ほぼガウスぼかし）。 */
    fun blur(img: FImg, radius: Float) {
        val r = radius.roundToInt()
        if (r < 1) return
        for (ch in listOf(img.r, img.g, img.b)) blurChannel(ch, img.w, img.h, r)
    }

    fun blurChannel(a: FloatArray, w: Int, h: Int, r: Int) {
        val tmp = FloatArray(max(w, h))
        repeat(3) {
            for (y in 0 until h) boxLine(a, y * w, 1, w, r, tmp)
            for (x in 0 until w) boxLine(a, x, w, h, r, tmp)
        }
    }

    private fun boxLine(a: FloatArray, off: Int, step: Int, n: Int, r: Int, tmp: FloatArray) {
        for (i in 0 until n) tmp[i] = a[off + i * step]
        val d = 2f * r + 1f
        var s = 0f
        for (k in -r..r) s += tmp[k.coerceIn(0, n - 1)]
        for (i in 0 until n) {
            a[off + i * step] = s / d
            s += tmp[(i + r + 1).coerceAtMost(n - 1)] - tmp[(i - r).coerceAtLeast(0)]
        }
    }

    /** バイリニア拡大縮小。 */
    fun resize(src: FImg, w: Int, h: Int): FImg {
        val out = FImg(w, h)
        val sx = src.w.toFloat() / w; val sy = src.h.toFloat() / h
        for (y in 0 until h) {
            val fy = ((y + 0.5f) * sy - 0.5f).coerceIn(0f, src.h - 1f)
            val y0 = fy.toInt(); val y1 = min(y0 + 1, src.h - 1); val ty = fy - y0
            for (x in 0 until w) {
                val fx = ((x + 0.5f) * sx - 0.5f).coerceIn(0f, src.w - 1f)
                val x0 = fx.toInt(); val x1 = min(x0 + 1, src.w - 1); val tx = fx - x0
                val i00 = y0 * src.w + x0; val i01 = y0 * src.w + x1; val i10 = y1 * src.w + x0; val i11 = y1 * src.w + x1
                val o = y * w + x
                out.r[o] = mix(mix(src.r[i00], src.r[i01], tx), mix(src.r[i10], src.r[i11], tx), ty)
                out.g[o] = mix(mix(src.g[i00], src.g[i01], tx), mix(src.g[i10], src.g[i11], tx), ty)
                out.b[o] = mix(mix(src.b[i00], src.b[i01], tx), mix(src.b[i10], src.b[i11], tx), ty)
            }
        }
        return out
    }

    // ---------- 背景を描く ----------

    /**
     * 背景を描く。horizon＝地平線（目の高さ）、ground＝車が接地している行、vx＝消失点、carW＝車の幅（すべて px）。
     * 処理を軽くするため長辺 1024px 以下で描き、あとで拡大する。
     */
    fun drawScene(scene: Scene, w: Int, h: Int, horizon: Float, ground: Float, vx: Float, carW: Float): FImg {
        val k = min(1f, 1024f / max(w, h))
        val sw = max(8, (w * k).roundToInt()); val sh = max(8, (h * k).roundToInt())
        val img = FImg(sw, sh)
        val p = Persp(horizon * k, ground * k, vx * k, max(8f, carW * k), sw, sh)
        when (scene) {
            Scene.SHOWROOM -> showroom(img, p)
            Scene.STUDIO -> studio(img, p)
            Scene.CITY_NIGHT -> cityNight(img, p)
            Scene.SUNSET -> sunset(img, p)
            Scene.COAST -> coast(img, p)
            Scene.MOUNTAIN -> mountain(img, p)
            else -> {}
        }
        return if (sw == w && sh == h) img else resize(img, w, h)
    }

    /** 地面の遠近。 */
    private class Persp(val hz: Float, val gr: Float, val vx: Float, val carW: Float, val w: Int, val h: Int) {
        /** 画面の点 → 地面の座標（メートル。x=左右, z=奥行き）。地平線より上は null 扱いで z=∞。 */
        fun groundZ(y: Float): Float = if (y <= hz + 0.5f) 1e6f else 7f * (gr - hz) / (y - hz)   // 車まで約7m
        fun groundX(x: Float, z: Float): Float = (x - vx) / carW * 1.8f * z / 7f            // 車幅 約1.8m
    }

    private fun showroom(img: FImg, p: Persp) {
        val w = img.w; val h = img.h
        val lights = floatArrayOf(-0.32f, 0f, 0.32f)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val nx = (x - p.vx) / w
            if (y < p.hz) {
                // 奥の壁：上が暗く、スポットライトのたまり
                val t = y / p.hz
                var v = mix(0.055f, 0.13f, t.pow(1.6f))
                for (lx in lights) {
                    val dx = (nx - lx) / 0.11f
                    val cone = exp(-dx * dx) * smooth(0.0f, 0.9f, t) * 0.16f
                    v += cone
                }
                // 柔らかい縦のパネル
                val panel = 0.012f * (0.5f + 0.5f * kotlin.math.sin(nx * 38f))
                v += panel * t
                img.set(i, v * 0.96f, v * 0.98f, v * 1.05f)
            } else {
                // 床：つやのある濃いグレー。壁の映り込み＋手前が少し明るい
                val d = (y - p.hz) / max(1f, h - p.hz)
                val my = (2 * p.hz - y).coerceIn(0f, p.hz - 1f)
                val t = my / p.hz
                var wall = mix(0.055f, 0.13f, t.pow(1.6f))
                for (lx in lights) { val dx = (nx - lx) / (0.11f + d * 0.08f); wall += exp(-dx * dx) * smooth(0f, 0.9f, t) * 0.16f }
                val fres = mix(0.55f, 0.18f, smooth(0f, 0.7f, d))
                val z = p.groundZ(y.toFloat()); val gx = p.groundX(x.toFloat(), z)
                val tex = (fbm(gx * 0.6f, z * 0.6f, 3, 5) - 0.5f) * 0.02f
                // 車の下まわりのライトの当たり
                val ex = (x - p.vx) / (p.carW * 1.1f); val ey = (y - p.gr) / max(1f, (h - p.hz) * 0.45f)
                val pool = exp(-(ex * ex + ey * ey) * 1.6f) * 0.09f
                val v = 0.045f + wall * fres + tex + pool
                img.set(i, v * 0.97f, v, v * 1.05f)
            }
        }
    }

    private fun studio(img: FImg, p: Persp) {
        val w = img.w; val h = img.h
        // ホリゾント（壁から床へ角のない白い背景）
        val band = (p.gr - p.hz) * 0.9f + 1f
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            val nx = (x - p.vx) / w
            val top = mix(0.86f, 0.965f, smooth(0f, p.hz, y.toFloat()))
            val floorV = mix(0.955f, 0.80f, smooth(p.hz, h.toFloat(), y.toFloat()))
            val t = smooth(p.hz - band * 0.4f, p.hz + band * 0.6f, y.toFloat())
            var v = mix(top, floorV, t)
            v += exp(-(nx * nx) / 0.08f) * 0.035f * (1 - t * 0.5f)          // 車の後ろの明るさ
            v -= (nx * nx) * 0.10f                                          // 左右が少し落ちる
            img.set(i, v * 0.995f, v, v * 1.01f)
        }
    }

    private fun cityNight(img: FImg, p: Persp) {
        val w = img.w; val h = img.h
        // 空
        for (y in 0 until h) for (x in 0 until w) {
            val t = clamp01(y / p.hz)
            img.set(y * w + x, mix(0.015f, 0.09f, t), mix(0.02f, 0.075f, t), mix(0.06f, 0.15f, t))
        }
        // ビル（窓の明かり付き）を地平線の上に
        val rnd = java.util.Random(11)
        var x0 = -w * 0.05f
        while (x0 < w) {
            val bw = w * (0.04f + rnd.nextFloat() * 0.09f)
            val far = rnd.nextFloat()
            val bh = p.hz * (0.18f + rnd.nextFloat() * 0.55f) * (0.6f + far * 0.6f)
            val top = p.hz - bh
            val base = floatArrayOf(0.03f, 0.035f, 0.06f)
            val warm = rnd.nextBoolean()
            val cw = max(2f, bw / (5 + rnd.nextInt(5))); val ch = cw * 1.25f
            for (y in max(0, top.toInt()) until min(h, p.hz.toInt() + 1)) for (x in max(0, x0.toInt()) until min(w, (x0 + bw).toInt())) {
                val i = y * w + x
                var cr = base[0]; var cg = base[1]; var cb = base[2]
                val gx = ((x - x0) / cw).toInt(); val gy = ((y - top) / ch).toInt()
                val inWin = ((x - x0) % cw) > cw * 0.3f && ((y - top) % ch) > ch * 0.35f
                if (inWin && hash(gx + x0.toInt(), gy, 3) < 0.42f) {
                    val lv = 0.5f + hash(gx, gy + x0.toInt(), 9) * 0.6f
                    if (warm) { cr = 1.0f * lv; cg = 0.72f * lv; cb = 0.42f * lv } else { cr = 0.75f * lv; cg = 0.85f * lv; cb = 1.0f * lv }
                }
                img.set(i, cr, cg, cb)
            }
            x0 += bw * (0.75f + rnd.nextFloat() * 0.4f)
        }
        // 濡れた路面：上の景色が映る（縦に伸びる）
        for (y in p.hz.toInt().coerceAtLeast(0) until h) for (x in 0 until w) {
            val i = y * w + x
            val d = (y - p.hz) / max(1f, h - p.hz)
            val my = (2 * p.hz - y).toInt().coerceIn(0, h - 1)
            val j = my * w + x
            val refl = mix(0.5f, 0.0f, smooth(0f, 0.45f, d))
            val z = p.groundZ(y.toFloat()); val gx = p.groundX(x.toFloat(), z)
            val tex = fbm(gx * 1.5f, z * 0.8f, 3, 21)
            val wet = 0.6f + 0.6f * tex
            img.set(i, 0.025f + img.r[j] * refl * wet, 0.025f + img.g[j] * refl * wet, 0.03f + img.b[j] * refl * wet)
        }
        blurAniso(img, w * 0.004f, h * 0.002f)
    }

    /** 夜の街の玉ボケ（背景をぼかした後に、くっきりした丸で描く）。 */
    private fun bokeh(img: FImg, horizon: Float) {
        val w = img.w; val h = img.h
        val lr = java.util.Random(5)
        val cols = arrayOf(floatArrayOf(1f, 0.62f, 0.25f), floatArrayOf(1f, 0.9f, 0.75f), floatArrayOf(1f, 0.25f, 0.2f), floatArrayOf(0.5f, 0.8f, 1f), floatArrayOf(1f, 0.78f, 0.4f))
        repeat(46) {
            val bx = lr.nextFloat() * w
            val by = horizon - (lr.nextFloat().pow(1.6f)) * horizon * 0.5f + horizon * 0.03f
            val rad = max(w, h) * (0.008f + lr.nextFloat().pow(2f) * 0.028f)
            val c = cols[lr.nextInt(cols.size)]
            val a = 0.12f + lr.nextFloat() * 0.3f
            disc(img, bx, by, rad, c, a)
            val ry = 2 * horizon - by
            if (ry < h) streak(img, bx, ry, rad * 0.7f, (h - horizon) * 0.22f, c, a * 0.35f)
        }
    }

    private fun sunset(img: FImg, p: Persp) {
        val w = img.w; val h = img.h
        val sunX = p.vx + w * 0.22f; val sunY = p.hz - h * 0.035f
        // 空と雲
        for (y in 0 until p.hz.toInt().coerceAtMost(h)) for (x in 0 until w) {
            val t = clamp01(y / p.hz)
            var cr = if (t < 0.55f) mix(0.16f, 0.62f, t / 0.55f) else mix(0.62f, 1.0f, (t - 0.55f) / 0.45f)
            var cg = if (t < 0.55f) mix(0.13f, 0.30f, t / 0.55f) else mix(0.30f, 0.62f, (t - 0.55f) / 0.45f)
            var cb = if (t < 0.55f) mix(0.33f, 0.42f, t / 0.55f) else mix(0.42f, 0.38f, (t - 0.55f) / 0.45f)
            val dx = (x - sunX) / w; val dy = (y - sunY) / w
            val dd = sqrt(dx * dx + dy * dy)
            val glow = exp(-dd * 7f) * 0.55f + exp(-dd * 40f) * 0.6f
            cr += glow; cg += glow * 0.75f; cb += glow * 0.4f
            val c = cloudN(x.toFloat() / w * 5f, y / p.hz * 5.5f, 31)
            val cloud = smooth(0.48f, 0.64f, c) * smooth(0.05f, 0.35f, t) * (1 - smooth(0.82f, 0.98f, t))
            val lit = clamp01(1.2f - dd * 2.2f)
            val ccr = mix(0.34f, 1.0f, lit); val ccg = mix(0.18f, 0.55f, lit); val ccb = mix(0.30f, 0.32f, lit)
            cr = mix(cr, ccr, cloud * 0.85f); cg = mix(cg, ccg, cloud * 0.85f); cb = mix(cb, ccb, cloud * 0.85f)
            img.set(y * w + x, cr, cg, cb)
        }
        // 丘（2層、遠い方がかすむ）
        hills(img, p, p.hz * 0.16f, 41, floatArrayOf(0.52f, 0.30f, 0.38f), 2.2f)
        hills(img, p, p.hz * 0.08f, 43, floatArrayOf(0.20f, 0.12f, 0.18f), 4.5f)
        // 道路
        road(img, p, floatArrayOf(0.17f, 0.135f, 0.15f), floatArrayOf(0.30f, 0.20f, 0.12f), skyRefl = 0.22f, lines = true, seed = 51)
    }

    private fun coast(img: FImg, p: Persp) {
        val w = img.w; val h = img.h
        for (y in 0 until p.hz.toInt().coerceAtMost(h)) for (x in 0 until w) {
            val t = clamp01(y / p.hz)
            var cr = mix(0.20f, 0.72f, t.pow(1.5f)); var cg = mix(0.45f, 0.86f, t.pow(1.5f)); var cb = mix(0.86f, 0.97f, t.pow(1.3f))
            val c = cloudN(x.toFloat() / w * 5.5f, y / p.hz * 4f, 61)
            val cloud = smooth(0.47f, 0.60f, c) * (1 - smooth(0.6f, 0.97f, t))
            // 上が明るく下がやや灰色の雲（光は上から）
            val under = cloudN(x.toFloat() / w * 5.5f, (y - p.hz * 0.035f) / p.hz * 4f, 61)
            val cv = mix(1.0f, 0.70f, smooth(0.5f, 0.75f, under) * 0.9f)
            cr = mix(cr, cv, cloud); cg = mix(cg, cv, cloud); cb = mix(cb, cv * 1.03f, cloud)
            img.set(y * w + x, cr, cg, cb)
        }
        // 海（地平線から手前の岸まで）
        val shore = p.hz + (p.gr - p.hz) * 0.32f
        for (y in p.hz.toInt().coerceAtLeast(0) until min(h, shore.toInt() + 1)) for (x in 0 until w) {
            val d = (y - p.hz) / max(1f, shore - p.hz)
            val z = p.groundZ(y.toFloat()) * 4f; val gx = p.groundX(x.toFloat(), z)
            val wave = fbm(gx * 0.5f, z * 2.2f, 4, 71)
            val spark = smooth(0.66f, 0.8f, wave) * (1 - d) * 0.35f
            img.set(y * w + x, mix(0.16f, 0.08f, d) + spark, mix(0.36f, 0.28f, d) + spark, mix(0.55f, 0.42f, d) + spark)
        }
        // 防波堤のライン
        for (y in shore.toInt().coerceAtLeast(0) until min(h, (shore + (p.gr - p.hz) * 0.05f).toInt() + 1)) for (x in 0 until w) img.set(y * w + x, 0.62f, 0.61f, 0.58f)
        val roadTop = shore + (p.gr - p.hz) * 0.05f
        road(img, p, floatArrayOf(0.50f, 0.49f, 0.47f), floatArrayOf(0.50f, 0.49f, 0.47f), skyRefl = 0.08f, lines = false, seed = 81, fromY = roadTop)
    }

    private fun mountain(img: FImg, p: Persp) {
        val w = img.w; val h = img.h
        for (y in 0 until p.hz.toInt().coerceAtMost(h)) for (x in 0 until w) {
            val t = clamp01(y / p.hz)
            var cr = mix(0.30f, 0.78f, t); var cg = mix(0.52f, 0.86f, t); var cb = mix(0.82f, 0.94f, t)
            val c = cloudN(x.toFloat() / w * 4.5f, y / p.hz * 3.6f, 91)
            val cloud = smooth(0.52f, 0.64f, c) * (1 - smooth(0.5f, 0.88f, t))
            cr = mix(cr, 0.96f, cloud); cg = mix(cg, 0.96f, cloud); cb = mix(cb, 0.98f, cloud)
            img.set(y * w + x, cr, cg, cb)
        }
        hills(img, p, p.hz * 0.42f, 101, floatArrayOf(0.62f, 0.72f, 0.84f), 1.6f)
        hills(img, p, p.hz * 0.30f, 103, floatArrayOf(0.40f, 0.52f, 0.62f), 2.4f)
        hills(img, p, p.hz * 0.18f, 107, floatArrayOf(0.16f, 0.27f, 0.18f), 4f, forest = true)
        road(img, p, floatArrayOf(0.30f, 0.30f, 0.31f), floatArrayOf(0.22f, 0.32f, 0.14f), skyRefl = 0.08f, lines = true, seed = 111)
    }

    /** 地平線から立ち上がる山並み。 */
    private fun hills(img: FImg, p: Persp, height: Float, seed: Int, col: FloatArray, freq: Float, forest: Boolean = false) {
        val w = img.w
        for (x in 0 until w) {
            val n = fbm(x.toFloat() / w * freq, 0.37f, 5, seed)
            val top = p.hz - height * (0.35f + 0.9f * n)
            for (y in max(0, top.toInt()) until min(img.h, p.hz.toInt() + 1)) {
                val i = y * w + x
                val edge = clamp01(y - top)
                var cr = col[0]; var cg = col[1]; var cb = col[2]
                val haze = smooth(top, p.hz, y.toFloat()) * 0.25f
                cr = mix(cr, img.r[i], 0f) + haze * 0.2f; cg += haze * 0.2f; cb += haze * 0.25f
                if (forest) {
                    val f = fbm(x * 0.09f, y * 0.12f, 3, seed + 3)
                    cr *= 0.75f + f * 0.5f; cg *= 0.75f + f * 0.5f; cb *= 0.75f + f * 0.5f
                }
                img.set(i, mix(img.r[i], cr, edge), mix(img.g[i], cg, edge), mix(img.b[i], cb, edge))
            }
        }
    }

    /** 遠近のついた道路（路肩の白線つき）。道の外は side の色。 */
    private fun road(img: FImg, p: Persp, asphalt: FloatArray, side: FloatArray, skyRefl: Float, lines: Boolean, seed: Int, fromY: Float = p.hz) {
        val w = img.w; val h = img.h
        val half = 4.2f
        val skyR = img.r[(max(0, p.hz.toInt() - 2)) * w + w / 2]; val skyG = img.g[(max(0, p.hz.toInt() - 2)) * w + w / 2]; val skyB = img.b[(max(0, p.hz.toInt() - 2)) * w + w / 2]
        for (y in max(0, fromY.toInt()) until h) {
            val z = p.groundZ(y + 0.5f)
            val d = clamp01((y - p.hz) / max(1f, h - p.hz))
            val fres = mix(skyRefl, 0f, smooth(0f, 0.6f, d))
            val oct = if (z > 60f) 2 else if (z > 20f) 3 else 4
            for (x in 0 until w) {
                val i = y * w + x
                val gx = p.groundX(x + 0.5f, z)
                val n = fbm(gx * 1.3f, z * 1.3f, oct, seed)
                val grain = (hash((gx * 40).toInt(), (z * 40).toInt(), seed) - 0.5f) * 0.05f * (1 - smooth(10f, 40f, z))
                val ax = abs(gx)
                val onRoad = 1 - smooth(half, half + 0.15f, ax)
                val sideN = fbm(gx * 0.8f, z * 0.8f, oct, seed + 7)
                var cr = mix(side[0] * (0.7f + sideN * 0.6f), asphalt[0] * (0.85f + n * 0.3f), onRoad) + grain
                var cg = mix(side[1] * (0.7f + sideN * 0.6f), asphalt[1] * (0.85f + n * 0.3f), onRoad) + grain
                var cb = mix(side[2] * (0.7f + sideN * 0.6f), asphalt[2] * (0.85f + n * 0.3f), onRoad) + grain
                if (lines) {
                    // 線の太さ 15cm。遠くは細くなりすぎないよう少し太らせる
                    val lw = 0.08f + z * 0.004f
                    val ln = (1 - smooth(lw * 0.6f, lw, abs(ax - (half - 0.3f)))) * 0.75f * (1 - smooth(40f, 90f, z))
                    cr = mix(cr, 0.85f, ln); cg = mix(cg, 0.84f, ln); cb = mix(cb, 0.8f, ln)
                }
                cr = mix(cr, skyR, fres); cg = mix(cg, skyG, fres); cb = mix(cb, skyB, fres)
                img.set(i, cr, cg, cb)
            }
        }
    }

    private fun blurAniso(img: FImg, rx: Float, ry: Float) {
        val tmp = FloatArray(max(img.w, img.h))
        for (ch in listOf(img.r, img.g, img.b)) repeat(2) {
            val a = rx.roundToInt(); val b = ry.roundToInt()
            if (a >= 1) for (y in 0 until img.h) boxLineHelper(ch, y * img.w, 1, img.w, a, tmp)
            if (b >= 1) for (x in 0 until img.w) boxLineHelper(ch, x, img.w, img.h, b, tmp)
        }
    }

    private fun boxLineHelper(a: FloatArray, off: Int, step: Int, n: Int, r: Int, tmp: FloatArray) = boxLine(a, off, step, n, r, tmp)

    /** 加算で丸い光（縁が少し明るい玉ボケ）。 */
    private fun disc(img: FImg, cx: Float, cy: Float, r: Float, c: FloatArray, a: Float) {
        val x0 = max(0, (cx - r - 2).toInt()); val x1 = min(img.w - 1, (cx + r + 2).toInt())
        val y0 = max(0, (cy - r - 2).toInt()); val y1 = min(img.h - 1, (cy + r + 2).toInt())
        for (y in y0..y1) for (x in x0..x1) {
            val d = sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy)) / r
            if (d > 1.05f) continue
            val v = (1 - smooth(0.9f, 1.05f, d)) * (0.75f + 0.25f * smooth(0.6f, 0.95f, d)) * a
            val i = y * img.w + x
            img.r[i] += c[0] * v; img.g[i] += c[1] * v; img.b[i] += c[2] * v
        }
    }

    private fun streak(img: FImg, cx: Float, cy: Float, rw: Float, len: Float, c: FloatArray, a: Float) {
        val x0 = max(0, (cx - rw * 2).toInt()); val x1 = min(img.w - 1, (cx + rw * 2).toInt())
        val y0 = max(0, (cy - rw).toInt()); val y1 = min(img.h - 1, (cy + len).toInt())
        for (y in y0..y1) for (x in x0..x1) {
            val dx = (x - cx) / rw; val dy = (y - cy) / len
            val v = exp(-dx * dx * 1.5f) * (1 - clamp01(dy)) * a
            val i = y * img.w + x
            img.r[i] += c[0] * v; img.g[i] += c[1] * v; img.b[i] += c[2] * v
        }
    }

    // ---------- 合成 ----------

    class CarBox(val minX: Int, val maxX: Int, val minY: Int, val maxY: Int) {
        val w get() = maxX - minX + 1
        val h get() = maxY - minY + 1
        val cx get() = (minX + maxX) / 2f
    }

    fun carBox(mask: FloatArray, w: Int, h: Int): CarBox? {
        var minX = w; var maxX = -1; var minY = h; var maxY = -1
        for (y in 0 until h) { val o = y * w; for (x in 0 until w) if (mask[o + x] > 0.5f) { if (x < minX) minX = x; if (x > maxX) maxX = x; if (y < minY) minY = y; if (y > maxY) maxY = y } }
        if (maxX - minX < 8 || maxY - minY < 8) return null
        return CarBox(minX, maxX, minY, maxY)
    }

    /** 車を大きさ・位置を変えて置き直す（足元の中心を基準に）。 */
    fun transformCar(fg: IntArray, mask: FloatArray, w: Int, h: Int, box: CarBox, o: SceneOpts): Pair<IntArray, FloatArray> {
        if (o.scale == 1f && o.dx == 0f && o.dy == 0f) return fg to mask
        val ax = box.cx; val ay = box.maxY.toFloat()
        val tx = o.dx * w; val ty = o.dy * h
        val nf = IntArray(w * h); val nm = FloatArray(w * h)
        val s = o.scale
        for (y in 0 until h) for (x in 0 until w) {
            val sx = (x - tx - ax) / s + ax; val sy = (y - ty - ay) / s + ay
            if (sx < 0 || sy < 0 || sx > w - 1 || sy > h - 1) continue
            val x0 = sx.toInt(); val y0 = sy.toInt(); val x1 = min(x0 + 1, w - 1); val y1 = min(y0 + 1, h - 1)
            val fx = sx - x0; val fy = sy - y0
            val i00 = y0 * w + x0; val i01 = y0 * w + x1; val i10 = y1 * w + x0; val i11 = y1 * w + x1
            val m = mix(mix(mask[i00], mask[i01], fx), mix(mask[i10], mask[i11], fx), fy)
            if (m <= 0.01f) continue
            val o2 = y * w + x
            nm[o2] = m
            fun ch(sh: Int): Int { val v = mix(mix(((fg[i00] shr sh) and 255).toFloat(), ((fg[i01] shr sh) and 255).toFloat(), fx), mix(((fg[i10] shr sh) and 255).toFloat(), ((fg[i11] shr sh) and 255).toFloat(), fx), fy); return v.roundToInt().coerceIn(0, 255) }
            nf[o2] = (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
        return nf to nm
    }

    /**
     * 車（fg と mask）を背景に合成する。bgPhoto は「自分の写真」のとき使う（同じ大きさに合わせ済みのもの）。
     */
    fun compose(fg0: IntArray, mask0: FloatArray, w: Int, h: Int, scene: Scene, opts: SceneOpts, bgPhoto: IntArray?): IntArray {
        val box0 = carBox(mask0, w, h) ?: return fg0
        val (fg, mask) = transformCar(fg0, mask0, w, h, box0, opts)
        val box = carBox(mask, w, h) ?: return fg0
        val ground = groundLine(mask, w, h, box)
        val horizon = (box.minY + box.h * 0.30f).coerceIn(h * 0.22f, ground - box.h * 0.2f)

        // 背景
        val bg: FImg = if (scene == Scene.PHOTO && bgPhoto != null) FImg.fromArgb(bgPhoto, w, h)
        else drawScene(scene, w, h, horizon, ground, box.cx, box.w.toFloat())
        val blurAmt = if (opts.blur < 0f) scene.defBlur else opts.blur
        if (blurAmt > 0.01f) depthBlur(bg, horizon, ground, blurAmt * max(w, h) * 0.012f, scene == Scene.PHOTO)
        if (scene == Scene.CITY_NIGHT) bokeh(bg, horizon)

        val car = FImg.fromArgb(fg, w, h)
        // 床への映り込み
        if (scene.reflect > 0f) reflection(bg, car, mask, box, ground, scene.reflect)
        // 影
        shadow(bg, mask, box, ground, if (scene == Scene.STUDIO) 0.75f * opts.shadow else opts.shadow, scene)
        // 車の色味を背景に寄せる
        if (opts.harmonize) harmonize(car, mask, bg, box, scene)
        // 背景の光を車の縁に少し回り込ませる（切り抜き感を減らす）
        lightWrap(car, mask, bg, w, h)

        // 重ねる
        val out = bg
        for (i in 0 until w * h) {
            val a = ((mask[i] - 0.2f) / 0.6f).let { if (it < 0f) 0f else if (it > 1f) 1f else it }
            if (a <= 0f) continue
            out.r[i] = mix(out.r[i], car.r[i], a); out.g[i] = mix(out.g[i], car.g[i], a); out.b[i] = mix(out.b[i], car.b[i], a)
        }
        // フィルムの粒子感をそろえる
        grain(out, if (scene == Scene.CITY_NIGHT) 0.022f else 0.012f)
        return out.toArgb()
    }

    /** 接地している行（下端の少し上：タイヤの接地面）。 */
    private fun groundLine(mask: FloatArray, w: Int, h: Int, box: CarBox): Float {
        val bottoms = ArrayList<Int>()
        for (x in box.minX..box.maxX) {
            var yb = -1
            for (y in box.maxY downTo box.minY) if (mask[y * w + x] > 0.5f) { yb = y; break }
            if (yb >= 0) bottoms.add(yb)
        }
        bottoms.sort()
        return bottoms[(bottoms.size * 0.97f).toInt().coerceAtMost(bottoms.size - 1)].toFloat()
    }

    /** 奥ほど強くぼかす（ピントは車の位置）。 */
    private fun depthBlur(bg: FImg, horizon: Float, ground: Float, radius: Float, photo: Boolean) {
        if (radius < 1f) return
        val far = bg.copy()
        val k = 4
        val small = resize(far, max(4, bg.w / k), max(4, bg.h / k))
        blur(small, radius / k)
        val big = resize(small, bg.w, bg.h)
        for (y in 0 until bg.h) {
            // 写真のときは全体を一様に。描いた背景は、車の足元付近をいちばんくっきりに
            val t = if (photo) 1f else {
                if (y <= horizon) 1f
                else { val near = abs(y - ground) / max(1f, ground - horizon); clamp01(near * 0.9f).coerceAtLeast(0.15f) }
            }
            for (x in 0 until bg.w) {
                val i = y * bg.w + x
                bg.r[i] = mix(bg.r[i], big.r[i], t); bg.g[i] = mix(bg.g[i], big.g[i], t); bg.b[i] = mix(bg.b[i], big.b[i], t)
            }
        }
    }

    private fun reflection(bg: FImg, car: FImg, mask: FloatArray, box: CarBox, ground: Float, strength: Float) {
        val w = bg.w; val h = bg.h
        val len = box.h * 0.7f
        val layer = FImg(w, h); val al = FloatArray(w * h)
        val y0 = ground.toInt()
        for (y in y0 until min(h, (ground + len).toInt())) {
            val sy = (2 * ground - y).toInt()
            if (sy < 0 || sy >= h) continue
            val fade = (1 - (y - ground) / len).pow(2f)
            for (x in box.minX..box.maxX) {
                val si = sy * w + x
                val a = mask[si] * fade
                if (a <= 0.01f) continue
                val i = y * w + x
                layer.r[i] = car.r[si] * a; layer.g[i] = car.g[si] * a; layer.b[i] = car.b[si] * a; al[i] = a
            }
        }
        val r = max(1, (box.h * 0.012f).roundToInt())
        blur(layer, r.toFloat()); blurChannel(al, w, h, r)
        for (i in 0 until w * h) {
            val a = al[i] * strength
            if (a <= 0.001f) continue
            val inv = 1f / max(al[i], 1e-3f)
            bg.r[i] = mix(bg.r[i], layer.r[i] * inv, a); bg.g[i] = mix(bg.g[i], layer.g[i] * inv, a); bg.b[i] = mix(bg.b[i], layer.b[i] * inv, a)
        }
    }

    private fun shadow(bg: FImg, mask: FloatArray, box: CarBox, ground: Float, amount: Float, scene: Scene) {
        if (amount <= 0f) return
        val w = bg.w; val h = bg.h
        // 小さい画像で影を作ってぼかしてから戻す
        val k = 2
        val sw = max(4, w / k); val sh = max(4, h / k)
        val s = FloatArray(sw * sh)
        val cx = box.cx / k; val gy = ground / k
        val rx = box.w / k * 0.54f; val ry = box.h / k * 0.075f
        // 車の左右の範囲（列ごとに下端が地面に近いか）
        val span = BooleanArray(sw)
        for (x in box.minX..box.maxX) {
            var yb = -1
            for (y in box.maxY downTo box.minY) if (mask[y * w + x] > 0.5f) { yb = y; break }
            if (yb >= 0 && yb > ground - box.h * 0.35f) span[(x / k).coerceIn(0, sw - 1)] = true
        }
        for (y in 0 until sh) for (x in 0 until sw) {
            val ex = (x - cx) / rx; val ey = (y - gy) / ry
            var v = clamp01(1 - (ex * ex + ey * ey)) * 0.55f                       // 車の下のやわらかい影
            if (span[x]) v += exp(-((y - gy) / (box.h / k * 0.018f)).let { it * it }) * 0.55f  // 接地部分の濃い影
            if (y < gy - box.h / k * 0.1f) v *= 0f
            s[y * sw + x] = clamp01(v)
        }
        blurChannel(s, sw, sh, max(1, (box.h / k * 0.02f).roundToInt()))
        val dark = when (scene) { Scene.CITY_NIGHT, Scene.SHOWROOM -> 0.85f; Scene.STUDIO -> 0.45f; else -> 0.7f } * amount
        for (y in 0 until h) {
            val sy = (y / k).coerceAtMost(sh - 1)
            for (x in 0 until w) {
                val v = s[sy * sw + (x / k).coerceAtMost(sw - 1)] * dark
                if (v <= 0.001f) continue
                val i = y * w + x
                val m = 1 - clamp01(v)
                bg.r[i] *= m; bg.g[i] *= m; bg.b[i] *= m
            }
        }
    }

    private fun harmonize(car: FImg, mask: FloatArray, bg: FImg, box: CarBox, scene: Scene) {
        // 車のまわりの背景の平均色
        var sr = 0.0; var sg = 0.0; var sb = 0.0; var n = 0
        val x0 = max(0, box.minX - box.w / 3); val x1 = min(bg.w - 1, box.maxX + box.w / 3)
        val y0 = max(0, box.minY - box.h / 2); val y1 = min(bg.h - 1, box.maxY + box.h / 4)
        for (y in y0..y1 step 2) for (x in x0..x1 step 2) { val i = y * bg.w + x; if (mask[i] < 0.5f) { sr += bg.r[i]; sg += bg.g[i]; sb += bg.b[i]; n++ } }
        if (n == 0) return
        val mr = (sr / n).toFloat(); val mg = (sg / n).toFloat(); val mb = (sb / n).toFloat()
        val ml = max(0.02f, (mr + mg + mb) / 3f)
        // 色かぶり（背景の色に少し寄せる）と明るさ
        val tint = 0.18f
        val tr = mix(1f, mr / ml, tint); val tg = mix(1f, mg / ml, tint); val tb = mix(1f, mb / ml, tint)
        val bright = when (scene) { Scene.CITY_NIGHT -> 0.72f; Scene.SUNSET -> 0.9f; Scene.SHOWROOM -> 0.92f; else -> 1f }
        for (i in 0 until car.w * car.h) {
            if (mask[i] <= 0.05f) continue
            car.r[i] = car.r[i] * tr * bright; car.g[i] = car.g[i] * tg * bright; car.b[i] = car.b[i] * tb * bright
        }
    }

    private fun lightWrap(car: FImg, mask: FloatArray, bg: FImg, w: Int, h: Int) {
        val k = 2
        val sw = max(4, w / k); val sh = max(4, h / k)
        val m = FloatArray(sw * sh) { i -> mask[((i / sw) * k).coerceAtMost(h - 1) * w + ((i % sw) * k).coerceAtMost(w - 1)] }
        val r = max(1, (min(w, h) * 0.006f / k).roundToInt())
        blurChannel(m, sw, sh, r)
        val small = resize(bg, sw, sh); blur(small, r.toFloat())
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (mask[i] <= 0.2f) continue
            val j = (y / k).coerceAtMost(sh - 1) * sw + (x / k).coerceAtMost(sw - 1)
            val wrap = clamp01((1 - m[j]) * 2.2f) * 0.45f
            if (wrap <= 0.01f) continue
            // スクリーン合成で縁を明るく
            car.r[i] = mix(car.r[i], 1 - (1 - car.r[i]) * (1 - small.r[j]), wrap)
            car.g[i] = mix(car.g[i], 1 - (1 - car.g[i]) * (1 - small.g[j]), wrap)
            car.b[i] = mix(car.b[i], 1 - (1 - car.b[i]) * (1 - small.b[j]), wrap)
        }
    }

    private fun grain(img: FImg, amt: Float) {
        val rnd = java.util.Random(77)
        for (i in 0 until img.w * img.h) {
            val n = (rnd.nextFloat() + rnd.nextFloat() - 1f) * amt
            img.r[i] += n; img.g[i] += n; img.b[i] += n
        }
    }
}
