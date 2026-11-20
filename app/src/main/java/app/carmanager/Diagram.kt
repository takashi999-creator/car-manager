package app.carmanager

import android.graphics.Bitmap
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

enum class RoadTemplate(val label: String) { CROSS("十字路"), TEE("T字路"), STRAIGHT("直線道路"), PARKING("駐車場") }

enum class ItemType(val label: String, val short: String) {
    ME("自分の車", "自"),
    OTHER("相手の車", "相"),
    THIRD("その他の車", "他"),
    BIKE("自転車・バイク", "二"),
    PED("歩行者", "歩"),
    SIGNAL("信号", ""),
    STOP("止まれ", "止"),
    IMPACT("衝突地点", ""),
}

/** x, y は 0〜1、rot は度（0 = 上向き）。variant は信号の色（0 青 / 1 黄 / 2 赤）。 */
data class DItem(val type: ItemType, val x: Float, val y: Float, val rot: Float = 0f, val variant: Int = 0)

data class Diagram(val template: RoadTemplate = RoadTemplate.CROSS, val items: List<DItem> = emptyList()) {
    fun toJson(): String {
        val a = JSONArray()
        items.forEach {
            a.put(JSONObject().put("t", it.type.name).put("x", it.x.toDouble()).put("y", it.y.toDouble()).put("r", it.rot.toDouble()).put("v", it.variant))
        }
        return JSONObject().put("template", template.name).put("items", a).toString()
    }

    /** AI に渡す文章での説明。 */
    fun describe(): String {
        if (items.isEmpty()) return ""
        val dir = { r: Float ->
            val n = (((r % 360) + 360) % 360)
            when {
                n < 22.5 || n >= 337.5 -> "上（北）向き"
                n < 67.5 -> "右上向き"
                n < 112.5 -> "右（東）向き"
                n < 157.5 -> "右下向き"
                n < 202.5 -> "下（南）向き"
                n < 247.5 -> "左下向き"
                n < 292.5 -> "左（西）向き"
                else -> "左上向き"
            }
        }
        val sig = listOf("青", "黄", "赤")
        val lines = items.map {
            val pos = "位置(横${(it.x * 100).toInt()}%, 縦${(it.y * 100).toInt()}%)"
            when (it.type) {
                ItemType.SIGNAL -> "信号（${sig.getOrElse(it.variant) { "?" }}）$pos"
                ItemType.IMPACT, ItemType.STOP -> "${it.type.label} $pos"
                else -> "${it.type.label} $pos 進行方向:${dir(it.rot)}"
            }
        }
        return "現場図（${template.label}、上が北）:\n" + lines.joinToString("\n")
    }

    companion object {
        fun from(s: String): Diagram = try {
            if (s.isBlank()) Diagram() else {
                val o = JSONObject(s)
                val list = mutableListOf<DItem>()
                val a = o.optJSONArray("items") ?: JSONArray()
                for (i in 0 until a.length()) {
                    val it = a.getJSONObject(i)
                    val t = ItemType.entries.firstOrNull { e -> e.name == it.optString("t") } ?: continue
                    list.add(DItem(t, it.optDouble("x", .5).toFloat(), it.optDouble("y", .5).toFloat(), it.optDouble("r", 0.0).toFloat(), it.optInt("v", 0)))
                }
                Diagram(RoadTemplate.entries.firstOrNull { it.name == o.optString("template") } ?: RoadTemplate.CROSS, list)
            }
        } catch (e: Exception) {
            Diagram()
        }
    }
}

// ---------- 描画（画面表示と画像書き出しで共通） ----------

fun drawDiagram(c: android.graphics.Canvas, w: Float, h: Float, d: Diagram, selected: Int? = null) {
    val s = min(w, h)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    // 地面
    p.color = 0xFFE3EBD7.toInt(); c.drawRect(0f, 0f, w, h, p)
    val road = 0xFF7A7F85.toInt()
    val rw = s * 0.30f
    val cx = w / 2; val cy = h / 2
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt(); strokeWidth = s * 0.008f; style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(s * 0.03f, s * 0.025f), 0f)
    }
    val stripe = Paint().apply { color = 0xFFFFFFFF.toInt() }
    fun crosswalkV(x0: Float, y: Float) { // 横断歩道（縦方向の道路を横切る）
        var x = x0 - rw / 2 + s * 0.01f
        while (x < x0 + rw / 2 - s * 0.01f) { c.drawRect(x, y, x + s * 0.02f, y + s * 0.05f, stripe); x += s * 0.04f }
    }
    fun crosswalkH(x: Float, y0: Float) {
        var y = y0 - rw / 2 + s * 0.01f
        while (y < y0 + rw / 2 - s * 0.01f) { c.drawRect(x, y, x + s * 0.05f, y + s * 0.02f, stripe); y += s * 0.04f }
    }
    p.color = road
    when (d.template) {
        RoadTemplate.CROSS -> {
            c.drawRect(cx - rw / 2, 0f, cx + rw / 2, h, p)
            c.drawRect(0f, cy - rw / 2, w, cy + rw / 2, p)
            c.drawLine(cx, 0f, cx, cy - rw / 2 - s * 0.07f, line); c.drawLine(cx, cy + rw / 2 + s * 0.07f, cx, h, line)
            c.drawLine(0f, cy, cx - rw / 2 - s * 0.07f, cy, line); c.drawLine(cx + rw / 2 + s * 0.07f, cy, w, cy, line)
            crosswalkV(cx, cy - rw / 2 - s * 0.065f); crosswalkV(cx, cy + rw / 2 + s * 0.015f)
            crosswalkH(cx - rw / 2 - s * 0.065f, cy); crosswalkH(cx + rw / 2 + s * 0.015f, cy)
        }
        RoadTemplate.TEE -> {
            c.drawRect(0f, cy - rw / 2, w, cy + rw / 2, p)
            c.drawRect(cx - rw / 2, cy, cx + rw / 2, h, p)
            c.drawLine(0f, cy, cx - rw / 2 - s * 0.07f, cy, line); c.drawLine(cx + rw / 2 + s * 0.07f, cy, w, cy, line)
            c.drawLine(cx, cy + rw / 2 + s * 0.07f, cx, h, line)
            crosswalkV(cx, cy + rw / 2 + s * 0.015f)
        }
        RoadTemplate.STRAIGHT -> {
            c.drawRect(cx - rw * 0.75f, 0f, cx + rw * 0.75f, h, p)
            c.drawLine(cx, 0f, cx, h, line)
        }
        RoadTemplate.PARKING -> {
            c.drawRect(w * 0.05f, h * 0.05f, w * 0.95f, h * 0.95f, p)
            val solid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); strokeWidth = s * 0.006f }
            val stall = s * 0.11f
            var x = w * 0.08f
            while (x < w * 0.92f) {
                c.drawLine(x, h * 0.07f, x, h * 0.27f, solid)
                c.drawLine(x, h * 0.73f, x, h * 0.93f, solid)
                x += stall
            }
            c.drawLine(w * 0.08f, h * 0.27f, w * 0.92f, h * 0.27f, solid)
            c.drawLine(w * 0.08f, h * 0.73f, w * 0.92f, h * 0.73f, solid)
        }
    }

    // 方位
    val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF333333.toInt(); textSize = s * 0.04f; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    c.drawText("↑北", w - s * 0.07f, s * 0.06f, txt)

    d.items.forEachIndexed { i, it -> drawItem(c, s, it.copy(x = it.x * w, y = it.y * h), i == selected) }
}

private fun drawItem(c: android.graphics.Canvas, s: Float, it: DItem, selected: Boolean) {
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt(); textSize = s * 0.04f; textAlign = Paint.Align.CENTER; isFakeBoldText = true
    }
    val x = it.x; val y = it.y
    if (selected) {
        p.color = 0x55FFC107; c.drawCircle(x, y, s * 0.10f, p)
    }
    when (it.type) {
        ItemType.ME, ItemType.OTHER, ItemType.THIRD, ItemType.BIKE -> {
            val color = when (it.type) {
                ItemType.ME -> 0xFF1E63C6.toInt(); ItemType.OTHER -> 0xFFD32F2F.toInt()
                ItemType.THIRD -> 0xFF555555.toInt(); else -> 0xFF2E7D32.toInt()
            }
            val bw = if (it.type == ItemType.BIKE) s * 0.035f else s * 0.065f
            val bl = if (it.type == ItemType.BIKE) s * 0.08f else s * 0.12f
            c.save()
            c.rotate(it.rot, x, y)
            // 進行方向の矢印
            val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color; strokeWidth = s * 0.008f; style = Paint.Style.STROKE
                pathEffect = DashPathEffect(floatArrayOf(s * 0.02f, s * 0.012f), 0f)
            }
            c.drawLine(x, y - bl / 2, x, y - bl / 2 - s * 0.10f, arrow)
            val head = Path().apply {
                moveTo(x, y - bl / 2 - s * 0.13f); lineTo(x - s * 0.025f, y - bl / 2 - s * 0.09f); lineTo(x + s * 0.025f, y - bl / 2 - s * 0.09f); close()
            }
            p.color = color; p.style = Paint.Style.FILL
            c.drawPath(head, p)
            // 車体
            c.drawRoundRect(RectF(x - bw / 2, y - bl / 2, x + bw / 2, y + bl / 2), s * 0.015f, s * 0.015f, p)
            // フロントガラス（前側がわかるように）
            p.color = 0xCCFFFFFF.toInt()
            c.drawRect(x - bw / 2 + s * 0.008f, y - bl / 2 + s * 0.015f, x + bw / 2 - s * 0.008f, y - bl / 2 + s * 0.03f, p)
            c.restore()
            c.drawText(it.type.short, x, y + s * 0.015f, label)
        }
        ItemType.PED -> {
            p.color = 0xFF6A1B9A.toInt()
            c.drawCircle(x, y - s * 0.025f, s * 0.015f, p)
            c.drawRect(x - s * 0.012f, y - s * 0.01f, x + s * 0.012f, y + s * 0.03f, p)
            c.save(); c.rotate(it.rot, x, y)
            val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF6A1B9A.toInt(); strokeWidth = s * 0.006f }
            c.drawLine(x, y - s * 0.045f, x, y - s * 0.09f, arrow)
            c.restore()
        }
        ItemType.SIGNAL -> {
            p.color = 0xFF222222.toInt()
            c.drawRoundRect(RectF(x - s * 0.06f, y - s * 0.022f, x + s * 0.06f, y + s * 0.022f), s * 0.01f, s * 0.01f, p)
            val cols = intArrayOf(0xFF00C853.toInt(), 0xFFFFD600.toInt(), 0xFFD50000.toInt())
            for (k in 0..2) {
                p.color = if (k == it.variant) cols[k] else 0xFF555555.toInt()
                c.drawCircle(x - s * 0.038f + k * s * 0.038f, y, s * 0.015f, p)
            }
        }
        ItemType.STOP -> {
            p.color = 0xFFD50000.toInt()
            val r = s * 0.04f
            val path = Path().apply { moveTo(x, y + r); lineTo(x - r, y - r * 0.8f); lineTo(x + r, y - r * 0.8f); close() }
            c.drawPath(path, p)
            label.textSize = s * 0.028f
            c.drawText("止まれ", x, y - r * 0.1f, label)
        }
        ItemType.IMPACT -> {
            p.color = 0xFFFF6D00.toInt()
            val path = Path()
            val n = 8
            for (k in 0 until n * 2) {
                val r = if (k % 2 == 0) s * 0.05f else s * 0.022f
                val a = Math.PI * k / n
                val px = x + (r * sin(a)).toFloat(); val py = y - (r * cos(a)).toFloat()
                if (k == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            path.close(); c.drawPath(path, p)
        }
    }
}

fun renderDiagram(d: Diagram, size: Int = 1024): Bitmap {
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    drawDiagram(android.graphics.Canvas(bmp), size.toFloat(), size.toFloat(), d)
    return bmp
}

// ---------- 編集画面 ----------

@Composable
fun DiagramEditor(diagram: Diagram, onChange: (Diagram) -> Unit) {
    var sel by remember { mutableStateOf<Int?>(null) }
    val cur by rememberUpdatedState(diagram)
    val change by rememberUpdatedState(onChange)

    fun nearest(px: Float, py: Float, w: Float, h: Float): Int? {
        var best: Int? = null; var bd = Float.MAX_VALUE
        cur.items.forEachIndexed { i, it ->
            val dd = hypot(it.x * w - px, it.y * h - py)
            if (dd < bd) { bd = dd; best = i }
        }
        return if (bd < min(w, h) * 0.09f) best else null
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            RoadTemplate.entries.forEach { t ->
                FilterChip(selected = diagram.template == t, onClick = { change(cur.copy(template = t)) }, label = { Text(t.label) })
            }
        }
        Canvas(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .border(1.dp, MaterialTheme.colorScheme.outline)
                .pointerInput(Unit) {
                    detectTapGestures { o -> sel = nearest(o.x, o.y, size.width.toFloat(), size.height.toFloat()) }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { o -> nearest(o.x, o.y, size.width.toFloat(), size.height.toFloat())?.let { sel = it } },
                        onDrag = { ch, amount ->
                            val i = sel ?: return@detectDragGestures
                            ch.consume()
                            val list = cur.items.toMutableList()
                            if (i !in list.indices) return@detectDragGestures
                            val it = list[i]
                            list[i] = it.copy(
                                x = (it.x + amount.x / size.width).coerceIn(0f, 1f),
                                y = (it.y + amount.y / size.height).coerceIn(0f, 1f),
                            )
                            change(cur.copy(items = list))
                        },
                    )
                }
        ) {
            drawIntoCanvas { drawDiagram(it.nativeCanvas, size.width, size.height, diagram, sel) }
        }
        Text("置きたいものを押して追加 → 図の上でドラッグして移動", style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ItemType.entries.forEach { t ->
                AssistChip(onClick = {
                    val n = cur.items.size
                    change(cur.copy(items = cur.items + DItem(t, 0.5f + (n % 3) * 0.05f, 0.5f + (n % 3) * 0.05f)))
                    sel = n
                }, label = { Text("+" + t.label) })
            }
        }
        val s = sel
        if (s != null && s in diagram.items.indices) {
            val item = diagram.items[s]
            Text("選択中：${item.type.label}", style = MaterialTheme.typography.labelLarge, color = Color(0xFFB26A00))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                fun upd(f: (DItem) -> DItem) {
                    val list = cur.items.toMutableList(); if (s in list.indices) { list[s] = f(list[s]); change(cur.copy(items = list)) }
                }
                if (item.type != ItemType.SIGNAL && item.type != ItemType.IMPACT && item.type != ItemType.STOP) {
                    AssistChip(onClick = { upd { it.copy(rot = it.rot - 45f) } }, label = { Text("↺ 左に回す") })
                    AssistChip(onClick = { upd { it.copy(rot = it.rot + 45f) } }, label = { Text("↻ 右に回す") })
                }
                if (item.type == ItemType.SIGNAL) {
                    AssistChip(onClick = { upd { it.copy(variant = (it.variant + 1) % 3) } }, label = { Text("信号の色を変える") })
                }
                AssistChip(onClick = {
                    change(cur.copy(items = cur.items.filterIndexed { i, _ -> i != s })); sel = null
                }, label = { Text("削除") })
            }
        }
    }
}
