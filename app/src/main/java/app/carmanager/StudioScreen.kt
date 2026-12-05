package app.carmanager

import android.graphics.Bitmap
import android.graphics.RectF
import android.graphics.Typeface
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class Tool(val label: String) { CLEAN("✨ きれい補正"), PLATE("🔲 ナンバー"), BACK("🖼 背景"), DATE("📅 日付") }

/** 愛車の撮影モード：きれい補正・ナンバーのモザイク・背景変更・日付の焼き付け。 */
@Composable
fun StudioScreen(nav: Navigator, carId: String?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val car = carId?.let { Store.data.car(it) }
    val seg: Typeface? = remember { try { ResourcesCompat.getFont(ctx, R.font.dseg7) } catch (e: Exception) { null } }

    var original by remember { mutableStateOf<Bitmap?>(null) }
    var result by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var tool by remember { mutableStateOf(Tool.CLEAN) }

    var clean by remember { mutableStateOf(0.7f) }
    val plates = remember { mutableStateListOf<RectF>() }
    var selPlate by remember { mutableStateOf<Int?>(null) }
    var backdrop by remember { mutableStateOf(Backdrop.NONE) }
    var bgPhoto by remember { mutableStateOf<Bitmap?>(null) }
    var mask by remember { mutableStateOf<FloatArray?>(null) }
    var stampOn by remember { mutableStateOf(false) }
    var stampDate by remember { mutableStateOf<Long?>(System.currentTimeMillis()) }
    var stampColor by remember { mutableStateOf(PhotoFx.StampColor.ORANGE) }
    var plateVersion by remember { mutableStateOf(0) } // 範囲を動かしたら再描画

    fun setSource(b: Bitmap?) {
        if (b == null) { Toast.makeText(ctx, "写真を読み込めませんでした", Toast.LENGTH_SHORT).show(); return }
        original = b; mask = null; plates.clear(); selPlate = null; backdrop = Backdrop.NONE
        // ナンバーを自動で探す
        busy = "ナンバーを探しています…"
        scope.launch {
            try {
                val found = CarAi.findPlates(b)
                plates.addAll(found); plateVersion++
                if (found.isNotEmpty()) Toast.makeText(ctx, "ナンバーらしき所を${found.size}か所ぼかしました。ずれていたら「ナンバー」で直せます", Toast.LENGTH_LONG).show()
                else Toast.makeText(ctx, "ナンバーが見つかりませんでした。「ナンバー」→「範囲を追加」で手動でぼかせます", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(ctx, "自動検出は使えませんでした（初回は部品のダウンロードが必要です）。手動でぼかせます", Toast.LENGTH_LONG).show()
            } finally { busy = null }
        }
    }

    var pending by remember { mutableStateOf<File?>(null) }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pending
        if (ok && f != null && f.length() > 0) scope.launch {
            val b = withContext(Dispatchers.IO) { PhotoFx.loadFile(f) }
            f.delete(); setSource(b)
        } else f?.delete()
        pending = null
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { setSource(withContext(Dispatchers.IO) { PhotoFx.loadUri(ctx, uri) }) }
    }
    val pickBg = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            bgPhoto = withContext(Dispatchers.IO) { PhotoFx.loadUri(ctx, uri) }
            if (bgPhoto != null) backdrop = Backdrop.PHOTO
        }
    }

    // 背景を変えるときだけ、車の切り抜きをする（初回のみ）
    LaunchedEffect(backdrop, original) {
        val o = original ?: return@LaunchedEffect
        if (backdrop != Backdrop.NONE && mask == null) {
            busy = "車を切り抜いています…"
            try {
                mask = CarAi.segment(o)
            } catch (e: Exception) {
                Toast.makeText(ctx, "切り抜きができませんでした。初回は部品のダウンロードが必要です。Wi-Fiにつないで少し待ってから、もう一度選んでください", Toast.LENGTH_LONG).show()
                backdrop = Backdrop.NONE
            } finally { busy = null }
        }
    }

    // 仕上がりを作る（設定が変わるたびに）
    LaunchedEffect(original, clean, plateVersion, backdrop, bgPhoto, mask, stampOn, stampDate, stampColor) {
        val o = original ?: run { result = null; return@LaunchedEffect }
        val rects = plates.map { RectF(it) }
        result = withContext(Dispatchers.Default) {
            var b = PhotoFx.enhance(o.copy(Bitmap.Config.ARGB_8888, true), clean)
            val m = mask
            if (backdrop != Backdrop.NONE && m != null) b = PhotoFx.composite(b, m, PhotoFx.backdrop(backdrop, b.width, b.height, bgPhoto))
            b = PhotoFx.mosaic(b.copy(Bitmap.Config.ARGB_8888, true), rects)
            if (stampOn) b = PhotoFx.stamp(b, stampDate ?: System.currentTimeMillis(), seg, stampColor)
            b
        }
    }

    Screen("撮影モード" + (car?.let { "（${it.displayName()}）" } ?: ""), onBack = { nav.back() }) { pad ->
        Column(Modifier.padding(pad).padding(12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // 写真を選ぶ
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val f = Media.newFile(ctx, "jpg"); pending = f
                    try { take.launch(Media.uriOf(ctx, f)) } catch (e: Exception) { Toast.makeText(ctx, "カメラを起動できません", Toast.LENGTH_SHORT).show() }
                }) { Icon(Icons.Default.CameraAlt, null); Spacer(Modifier.width(4.dp)); Text("撮影する") }
                OutlinedButton(onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Icon(Icons.Default.PhotoLibrary, null); Spacer(Modifier.width(4.dp)); Text("写真を選ぶ")
                }
            }
            val carPhotos = car?.allPhotos().orEmpty()
            if (carPhotos.isNotEmpty()) {
                Text("この車の写真から選ぶ", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(carPhotos, key = { it }) { p ->
                        Thumb(Attachment(p, MediaType.PHOTO), 64) {
                            scope.launch { setSource(withContext(Dispatchers.IO) { PhotoFx.loadFile(Media.file(ctx, p)) }) }
                        }
                    }
                }
            }

            val shown = result ?: original
            if (shown == null) {
                InfoCard {
                    Text("愛車をきれいに撮ろう", fontWeight = FontWeight.Bold)
                    Text("撮影するか写真を選ぶと、次の加工ができます（すべてスマホの中で処理します）。", style = MaterialTheme.typography.bodySmall)
                    Text("・きれい補正：くすみ・色かぶりを取り、ツヤと色を整えます\n・ナンバー：自動で探してモザイク（手動で調整も可）\n・背景：車を切り抜いてスタジオ・青空・夕焼け・夜・好きな写真に\n・日付：昔のフィルムカメラ風の日付を焼き付け", style = MaterialTheme.typography.bodySmall)
                }
            } else {
                // プレビュー（ナンバー編集中は範囲を表示・ドラッグで移動）
                Box(
                    Modifier.fillMaxWidth().aspectRatio(shown.width.toFloat() / shown.height)
                        .pointerInput(tool) {
                            if (tool != Tool.PLATE) return@pointerInput
                            detectTapGestures { o ->
                                val x = o.x / size.width; val y = o.y / size.height
                                selPlate = plates.indexOfFirst { it.contains(x, y) }.takeIf { it >= 0 }
                            }
                        }
                        .pointerInput(tool) {
                            if (tool != Tool.PLATE) return@pointerInput
                            detectDragGestures(
                                onDragStart = { o ->
                                    val x = o.x / size.width; val y = o.y / size.height
                                    plates.indexOfFirst { it.contains(x, y) }.takeIf { it >= 0 }?.let { selPlate = it }
                                },
                                onDrag = { ch, d ->
                                    val i = selPlate ?: return@detectDragGestures
                                    if (i !in plates.indices) return@detectDragGestures
                                    ch.consume()
                                    val r = RectF(plates[i])
                                    val dx = d.x / size.width; val dy = d.y / size.height
                                    r.offset(dx.coerceIn(-r.left, 1f - r.right), dy.coerceIn(-r.top, 1f - r.bottom))
                                    plates[i] = r
                                },
                                onDragEnd = { plateVersion++ },
                            )
                        }
                ) {
                    Image(shown.asImageBitmap(), "プレビュー", contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
                    if (tool == Tool.PLATE) {
                        Canvas(Modifier.fillMaxSize()) {
                            plates.forEachIndexed { i, r ->
                                drawRect(
                                    color = if (i == selPlate) Color(0xFFFFC107) else Color.White,
                                    topLeft = Offset(r.left * size.width, r.top * size.height),
                                    size = Size(r.width() * size.width, r.height() * size.height),
                                    style = Stroke(width = if (i == selPlate) 6f else 3f),
                                )
                            }
                        }
                    }
                    busy?.let {
                        Column(
                            Modifier.align(Alignment.Center).background(Color(0xAA000000), MaterialTheme.shapes.medium).padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) { CircularProgressIndicator(color = Color.White); Text(it, color = Color.White) }
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Tool.entries.forEach { t -> FilterChip(selected = tool == t, onClick = { tool = t }, label = { Text(t.label) }) }
                }

                when (tool) {
                    Tool.CLEAN -> {
                        Text("補正の強さ：${(clean * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                        Slider(value = clean, onValueChange = { clean = it }, valueRange = 0f..1f)
                        Text("くすみ・色かぶりを取り、ツヤと色を整えて「洗車後っぽく」します。泥汚れそのものは消えません。汚れを消したいときは下の「AIアプリで汚れを消す」を使ってください。", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = {
                            val b = result ?: return@OutlinedButton
                            val f = Media.saveBitmapForShare(ctx, b, "car_clean_request.png")
                            shareToAiApp(
                                ctx, "愛車の写真の加工",
                                "この車の写真の汚れ・泥・水あかを消して、洗車直後のようにきれいにしてください。車の形・色・背景・構図は変えず、ナンバープレートのぼかしもそのままにしてください。",
                                emptyList(), listOf(f),
                            )
                        }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Star, null); Text(" AIアプリで汚れを消す（Gemini・ChatGPTなど）")
                        }
                    }
                    Tool.PLATE -> {
                        Text("枠を指で動かして位置を合わせます。枠を押すと選択（黄色）。", style = MaterialTheme.typography.bodySmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = {
                                plates.add(RectF(0.4f, 0.6f, 0.6f, 0.7f)); selPlate = plates.lastIndex; plateVersion++
                            }) { Text("＋範囲を追加") }
                            OutlinedButton(onClick = {
                                val o = original ?: return@OutlinedButton
                                busy = "ナンバーを探しています…"
                                scope.launch {
                                    try {
                                        val found = CarAi.findPlates(o)
                                        plates.clear(); plates.addAll(found); selPlate = null; plateVersion++
                                        Toast.makeText(ctx, if (found.isEmpty()) "見つかりませんでした" else "${found.size}か所見つかりました", Toast.LENGTH_SHORT).show()
                                    } catch (e: Exception) {
                                        Toast.makeText(ctx, "自動検出が使えませんでした", Toast.LENGTH_SHORT).show()
                                    } finally { busy = null }
                                }
                            }) { Text("自動で探す") }
                            val s = selPlate
                            if (s != null && s in plates.indices) {
                                OutlinedButton(onClick = { plates.removeAt(s); selPlate = null; plateVersion++ }) { Text("選んだ枠を削除", color = Warn) }
                            }
                        }
                        val s = selPlate
                        if (s != null && s in plates.indices) {
                            val r = plates[s]
                            fun resize(w: Float? = null, h: Float? = null) {
                                val cx = r.centerX(); val cy = r.centerY()
                                val nw = (w ?: r.width()) / 2; val nh = (h ?: r.height()) / 2
                                plates[s] = RectF((cx - nw).coerceAtLeast(0f), (cy - nh).coerceAtLeast(0f), (cx + nw).coerceAtMost(1f), (cy + nh).coerceAtMost(1f))
                                plateVersion++
                            }
                            Text("枠の幅", style = MaterialTheme.typography.labelLarge)
                            Slider(value = r.width(), onValueChange = { resize(w = it) }, valueRange = 0.03f..0.8f)
                            Text("枠の高さ", style = MaterialTheme.typography.labelLarge)
                            Slider(value = r.height(), onValueChange = { resize(h = it) }, valueRange = 0.02f..0.5f)
                        }
                    }
                    Tool.BACK -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Backdrop.entries.forEach { b ->
                                FilterChip(selected = backdrop == b, onClick = {
                                    if (b == Backdrop.PHOTO) pickBg.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    else backdrop = b
                                }, label = { Text(b.label) })
                            }
                        }
                        Text("スマホの中のAIで車を切り抜いて、背景を差し替えます。人や物が一緒に写っていると、それも残ることがあります。初回は部品のダウンロードのため少し時間がかかります。", style = MaterialTheme.typography.bodySmall)
                    }
                    Tool.DATE -> {
                        SwitchRow("日付を焼き付ける", stampOn) { stampOn = it }
                        DateField("日付", stampDate, { stampDate = it }, clearable = false)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PhotoFx.StampColor.entries.forEach { c ->
                                FilterChip(selected = stampColor == c, onClick = { stampColor = c; stampOn = true }, label = { Text(c.label) })
                            }
                        }
                        Text("昔のフィルムカメラ風の日付です。思い出の車なら、当時の日付にするのもおすすめです。", style = MaterialTheme.typography.bodySmall)
                    }
                }

                // 保存
                SectionTitle("できあがり")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = {
                        val b = result ?: return@Button
                        val ok = PhotoFx.saveToGallery(ctx, b)
                        Toast.makeText(ctx, if (ok) "ギャラリーの「クルマ手帳」に保存しました" else "保存できませんでした（下の「共有」から保存してください）", Toast.LENGTH_LONG).show()
                    }) { Text("ギャラリーに保存") }
                    if (car != null) OutlinedButton(onClick = {
                        val b = result ?: return@OutlinedButton
                        val name = PhotoFx.saveToApp(ctx, b)
                        Store.data.car(car.id)?.let { c ->
                            Store.upsertCar(if (c.photo == null) c.copy(photo = name) else c.copy(photos = c.photos + name))
                        }
                        Toast.makeText(ctx, "「${car.displayName()}」の写真に追加しました", Toast.LENGTH_SHORT).show()
                    }) { Text("この車の写真に追加") }
                    OutlinedButton(onClick = {
                        val b = result ?: return@OutlinedButton
                        Media.share(ctx, "愛車の写真", "", emptyList(), listOf(Media.saveBitmapForShare(ctx, b, "my_car.png")))
                    }) { Icon(Icons.Default.Share, null); Text(" 共有") }
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}
