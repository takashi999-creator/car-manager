package app.carmanager

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.RGBLuminanceSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** 画像から車検証のQRコードを読む（端末内で処理）。 */
private fun decodeBitmap(b: Bitmap): List<com.google.zxing.Result> {
    val px = IntArray(b.width * b.height)
    b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
    val r = ShakenQr.decode(RGBLuminanceSource(b.width, b.height, px))
    if (r.isNotEmpty() || maxOf(b.width, b.height) <= 1600) return r
    // 大きすぎる・ボケている写真は、縮小するとうまく読めることがある
    val sc = 1600f / maxOf(b.width, b.height)
    val small = Bitmap.createScaledBitmap(b, (b.width * sc).toInt(), (b.height * sc).toInt(), true)
    val sp = IntArray(small.width * small.height)
    small.getPixels(sp, 0, small.width, 0, 0, small.width, small.height)
    return ShakenQr.decode(RGBLuminanceSource(small.width, small.height, sp))
}

private fun parseYmd(s: String): Long? = try {
    SimpleDateFormat("yyyy/MM/dd", Locale.JAPAN).parse(s)?.time?.let { it + 12 * 3600_000L }
} catch (e: Exception) { null }

/** 車検証の表示モード。QRコードの読み取り・券面の写真・手入力。 */
@Composable
fun ShakenScreen(nav: Navigator, carId: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val car = Store.data.car(carId)
    if (car == null) { LaunchedEffect(Unit) { nav.back() }; return }

    // 表示中は画面を消さない（窓口などで見せるとき用）
    val view = LocalView.current
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }

    val collector = remember { ShakenQr.Collector() }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    var selectedPhoto by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<File?>(null) }
    var pendingIsCard by remember { mutableStateOf(false) }

    fun update(f: (Car) -> Car) { Store.data.car(carId)?.let { Store.upsertCar(f(it)) } }

    fun applyCompleted() {
        val year = Calendar.getInstance().get(Calendar.YEAR)
        val parsed = mutableMapOf<String, String>()
        collector.completed.forEach { parsed.putAll(ShakenQr.parse(it, year)) }
        if (parsed.isEmpty()) return
        update { c ->
            val first = parsed["firstReg"]
            c.copy(
                shaken = c.shaken + parsed,
                plate = c.plate.ifBlank { parsed["plate"].orEmpty() },
                year = c.year.ifBlank { first?.let { "${it.substringBefore("/")}年${it.substringAfter("/").trimStart('0')}月" }.orEmpty() },
            )
        }
    }

    fun handleAll(pages: List<Bitmap>) {
        if (pages.isEmpty()) { Toast.makeText(ctx, "画像を読み込めませんでした", Toast.LENGTH_SHORT).show(); return }
        busy = true
        scope.launch {
            val results = withContext(Dispatchers.Default) { pages.flatMap { decodeBitmap(it) } }
            val before = collector.completed.size
            val added = collector.add(results)
            applyCompleted()
            val done = collector.completed.size
            val partial = collector.progress()
            status = buildString {
                append("読めたQRコード：${results.size}個")
                if (done > 0) append("　完成：${done}組")
                partial.forEach { (have, total) -> append("　読み取り途中：$have/$total") }
            }
            Toast.makeText(
                ctx,
                when {
                    results.isEmpty() -> "QRコードが見つかりませんでした。QRコードに近づけて、ピントを合わせて撮ってください"
                    done > before && partial.isEmpty() -> "読み取りました（${done}組）"
                    partial.isNotEmpty() -> "続きのQRコードも撮影してください（分割されたQRコードが足りません）"
                    added == 0 -> "すでに読み取ったQRコードでした"
                    else -> "読み取りました"
                },
                Toast.LENGTH_LONG,
            ).show()
            busy = false
        }
    }

    fun handle(b: Bitmap?) = handleAll(listOfNotNull(b))

    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pending
        val isCard = pendingIsCard
        pending = null
        if (!ok || f == null || f.length() == 0L) { f?.delete(); return@rememberLauncherForActivityResult }
        if (isCard) {
            update { c -> c.copy(shakenPhotos = c.shakenPhotos + f.name) }
        } else scope.launch {
            val b = withContext(Dispatchers.IO) { PhotoFx.loadFile(f, 3200) }
            f.delete(); handle(b)
        }
    }
    // 画像でもPDFでも選べる
    val pickQr = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (PdfUtil.isPdfUri(ctx, uri)) {
            scope.launch {
                val name = withContext(Dispatchers.IO) { PdfUtil.importPdf(ctx, uri) }
                if (name == null) { Toast.makeText(ctx, "PDFを読み込めませんでした", Toast.LENGTH_SHORT).show(); return@launch }
                // 読み取りに使ったPDFも、車検証の書類として保存しておく
                update { c -> c.copy(shakenPhotos = c.shakenPhotos + name) }
                val pages = withContext(Dispatchers.IO) { PdfUtil.render(Media.file(ctx, name)) }
                if (pages == null) Toast.makeText(ctx, "このPDFは開けませんでした（パスワード付きなど）", Toast.LENGTH_LONG).show()
                else handleAll(pages)
            }
        } else scope.launch { handle(withContext(Dispatchers.IO) { PhotoFx.loadUri(ctx, uri, 3200) }) }
    }
    val pickCard = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = if (PdfUtil.isPdfUri(ctx, uri)) PdfUtil.importPdf(ctx, uri) else Media.importUri(ctx, uri)?.path
        if (name != null) update { c -> c.copy(shakenPhotos = c.shakenPhotos + name) }
        else Toast.makeText(ctx, "読み込めませんでした", Toast.LENGTH_SHORT).show()
    }
    fun shoot(card: Boolean) {
        val f = Media.newFile(ctx, "jpg"); pending = f; pendingIsCard = card
        try { take.launch(Media.uriOf(ctx, f)) } catch (e: Exception) { Toast.makeText(ctx, "カメラを起動できません", Toast.LENGTH_SHORT).show() }
    }

    val sk = car.shaken
    val expiry = sk["expiry"]?.let { parseYmd(it) }

    Screen(
        "車検証（${car.displayName()}）", onBack = { nav.back() },
        actions = { IconButton(onClick = { editing = true }) { Icon(Icons.Default.Edit, "手入力・編集") } },
    ) { pad ->
        Column(Modifier.padding(pad).padding(12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // ナンバー（プレート風）
            val plate = sk["plate"] ?: car.plate.ifBlank { null }
            Box(
                Modifier.fillMaxWidth().border(3.dp, Color(0xFF2E7D32), RoundedCornerShape(10.dp)).padding(vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(plate ?: "ナンバー未登録", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1B5E20), textAlign = TextAlign.Center)
            }
            // 有効期間
            if (expiry != null) {
                val d = daysBetween(System.currentTimeMillis(), expiry)
                val col = when { d < 0 -> Warn; d <= 30 -> Soon; else -> Ok }
                Card(colors = CardDefaults.cardColors(containerColor = col.copy(alpha = 0.1f)), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("有効期間の満了する日", style = MaterialTheme.typography.labelMedium)
                            Text(sk["expiry"].orEmpty(), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(if (d < 0) "${-d}日超過" else "あと${d}日", color = col, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                }
                val nd = Store.data.recordsOf(carId, Category.INSPECTION).firstOrNull()?.nextDate
                if (nd == null || daysBetween(nd, expiry) != 0) {
                    OutlinedButton(onClick = {
                        Store.upsertRec(Rec(carId = carId, category = Category.INSPECTION, date = System.currentTimeMillis(),
                            extras = mapOf("kind" to "車検", "items" to "車検証から期限を登録"), nextDate = expiry))
                        Toast.makeText(ctx, "車検の期限としてお知らせに登録しました", Toast.LENGTH_SHORT).show()
                    }, modifier = Modifier.fillMaxWidth()) { Text("この満了日を車検のお知らせに登録") }
                }
            }

            // 記載事項
            val shown = ShakenQr.FIELDS.filter { (k, _) -> !sk[k].isNullOrBlank() && k != "plate" && k != "expiry" }
            if (shown.isNotEmpty()) {
                Card(Modifier.fillMaxWidth()) {
                    SelectionContainer {
                        Column(Modifier.padding(12.dp)) {
                            shown.forEachIndexed { i, (k, label) ->
                                if (i > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp))
                                Text(label, style = MaterialTheme.typography.labelMedium, color = Color.Gray)
                                Text(sk[k].orEmpty(), fontSize = 18.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            } else {
                InfoCard {
                    Text("まだ車検証の情報がありません", fontWeight = FontWeight.Bold)
                    Text("下の「QRコードを撮影して読み取る」で、車検証のQRコードから自動で入力できます。QRに入っていない項目は、右上の鉛筆ボタンから手入力できます。", style = MaterialTheme.typography.bodySmall)
                }
            }

            // QR読み取り
            SectionTitle("QRコードから読み取る")
            Button(enabled = !busy, onClick = { shoot(false) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.QrCodeScanner, null); Spacer(Modifier.width(6.dp)); Text("QRコードを撮影して読み取る")
            }
            OutlinedButton(enabled = !busy, onClick = { pickQr.launch(arrayOf("image/*", "application/pdf")) }, modifier = Modifier.fillMaxWidth()) {
                Text("画像・PDFから読み取る（車検証閲覧アプリの画面、記録事項のPDFなど）")
            }
            if (busy) Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.padding(4.dp)); Text("  読み取り中…") }
            if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
            Text(
                "車検証のQRコードは、小さいコードが2つ・3つに分かれています（全部で5つ）。全部が写るように近づいて撮るか、何回かに分けて撮ってください。\n" +
                    "電子車検証（ICカード）の券面のQRには「有効期間の満了日」が入っていません。車検証閲覧アプリの画面や「自動車検査証記録事項」のQRなら読み取れます。満了日は手入力もできます。\n" +
                    "QRに入っていない項目（車名・使用者・重さ・大きさなど）は手入力してください。",
                style = MaterialTheme.typography.bodySmall,
            )

            // 券面の写真
            SectionTitle("車検証の写真・PDF（${car.shakenPhotos.size}件）")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { shoot(true) }) { Icon(Icons.Default.CameraAlt, null); Spacer(Modifier.width(4.dp)); Text("撮る") }
                OutlinedButton(onClick = { pickCard.launch(arrayOf("image/*", "application/pdf")) }) {
                    Icon(Icons.Default.PhotoLibrary, null); Spacer(Modifier.width(4.dp)); Text("画像・PDFを選ぶ")
                }
            }
            if (car.shakenPhotos.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(car.shakenPhotos, key = { it }) { p ->
                        if (PdfUtil.isPdf(p)) PdfThumb(p, 110) { selectedPhoto = p } else Thumb(Attachment(p, MediaType.PHOTO), 110) { selectedPhoto = p }
                    }
                }
            }

            OutlinedButton(onClick = {
                val text = buildString {
                    append("【車検証の情報】${car.displayName()}\n")
                    ShakenQr.FIELDS.forEach { (k, label) -> sk[k]?.takeIf { it.isNotBlank() && k != "raw" }?.let { append("$label：$it\n") } }
                }
                Media.share(ctx, "車検証の情報", text, emptyList())
            }, modifier = Modifier.fillMaxWidth()) { Text("文字で共有（整備工場・保険の見積もりなどに）") }

            Text("※この画面は車検証の代わりにはなりません。車検証は車に備え付けておく必要があります。", style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.height(40.dp))
        }
    }

    selectedPhoto?.let { p ->
        AlertDialog(
            onDismissRequest = { selectedPhoto = null },
            title = { Text(if (PdfUtil.isPdf(p)) "車検証のPDF" else "車検証の写真") },
            text = {
                Column {
                    TextButton(onClick = {
                        if (PdfUtil.isPdf(p)) PdfUtil.open(ctx, p) else Media.open(ctx, Attachment(p, MediaType.PHOTO)); selectedPhoto = null
                    }) { Text("大きく表示する") }
                    TextButton(onClick = { pending = null; selectedPhoto = null; scope.launch {
                        if (PdfUtil.isPdf(p)) {
                            val pages = withContext(Dispatchers.IO) { PdfUtil.render(Media.file(ctx, p)) }
                            if (pages == null) Toast.makeText(ctx, "このPDFは開けませんでした", Toast.LENGTH_SHORT).show() else handleAll(pages)
                        } else handle(withContext(Dispatchers.IO) { PhotoFx.loadFile(Media.file(ctx, p), 3200) })
                    } }) { Text("ここに写っているQRコードを読み取る") }
                    TextButton(onClick = {
                        update { c -> c.copy(shakenPhotos = c.shakenPhotos - p) }; Media.deletePath(ctx, p); selectedPhoto = null
                    }) { Text("この写真を削除", color = Warn) }
                }
            },
            confirmButton = { TextButton(onClick = { selectedPhoto = null }) { Text("閉じる") } },
        )
    }

    if (editing) {
        val values = remember { mutableStateMapOf<String, String>().apply { putAll(car.shaken) } }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("車検証の手入力・編集") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ShakenQr.FIELDS.filter { it.first != "raw" }.forEach { (k, label) ->
                        Field(
                            label, values[k].orEmpty(), { values[k] = it },
                            placeholder = when (k) { "expiry" -> "例：2027/06/15"; "firstReg" -> "例：2019/04"; else -> "" },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val exp = values["expiry"].orEmpty().trim()
                    if (exp.isNotEmpty() && parseYmd(exp.replace("-", "/").replace(".", "/")) == null) {
                        Toast.makeText(ctx, "満了日は 2027/06/15 の形で入れてください", Toast.LENGTH_LONG).show(); return@TextButton
                    }
                    val cleaned = values.filterValues { it.isNotBlank() }.mapValues { (k, v) -> if (k == "expiry") v.trim().replace("-", "/").replace(".", "/") else v.trim() }
                    update { c -> c.copy(shaken = cleaned) }
                    editing = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("やめる") } },
        )
    }
}

/** 車の画面に出す車検証の入口。 */
@Composable
fun ShakenEntry(car: Car, onClick: () -> Unit) {
    val exp = car.shaken["expiry"]
    Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { onClick() }) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("📄", fontSize = 22.sp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("車検証を表示", fontWeight = FontWeight.Bold)
                Text(
                    if (car.shaken.isEmpty() && car.shakenPhotos.isEmpty()) "QRコードを読み取って登録できます"
                    else listOfNotNull(car.shaken["plate"], exp?.let { "満了 $it" }, car.shaken["model"]).joinToString("　").ifBlank { "写真 ${car.shakenPhotos.size}枚" },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

/** 車検証のPDF（自動車検査証記録事項など）の保存・表示・ページ画像化。 */
object PdfUtil {
    fun isPdf(name: String) = name.lowercase(Locale.ROOT).endsWith(".pdf")

    fun isPdfUri(context: android.content.Context, uri: android.net.Uri): Boolean =
        context.contentResolver.getType(uri) == "application/pdf" || uri.toString().lowercase(Locale.ROOT).endsWith(".pdf")

    /** アプリ内にコピーしてファイル名を返す。 */
    fun importPdf(context: android.content.Context, uri: android.net.Uri): String? = try {
        val f = Media.newFile(context, "pdf")
        context.contentResolver.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) } }
        if (f.length() > 0) f.name else { f.delete(); null }
    } catch (e: Exception) {
        null
    }

    /** ページを画像にする（QR読み取り・サムネイル用）。開けないPDFは null。 */
    fun render(f: File, maxPages: Int = 4, width: Int = 2400): List<Bitmap>? = try {
        android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            android.graphics.pdf.PdfRenderer(pfd).use { r ->
                (0 until minOf(r.pageCount, maxPages)).map { i ->
                    r.openPage(i).use { page ->
                        val h = (width.toLong() * page.height / page.width.coerceAtLeast(1)).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(android.graphics.Color.WHITE) // PDFの背景は透明なので白で塗る
                        page.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }
            }
        }
    } catch (e: Exception) {
        null
    }

    fun open(context: android.content.Context, name: String) {
        val i = android.content.Intent(android.content.Intent.ACTION_VIEW)
            .setDataAndType(Media.uriOf(context, Media.file(context, name)), "application/pdf")
            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { context.startActivity(i) } catch (e: Exception) {
            Toast.makeText(context, "PDFを開けるアプリがありません", Toast.LENGTH_SHORT).show()
        }
    }
}

/** PDFの1ページ目の小さい画像。 */
@Composable
fun PdfThumb(name: String, sizeDp: Int, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val bmp by androidx.compose.runtime.produceState<Bitmap?>(null, name) {
        value = withContext(Dispatchers.IO) { PdfUtil.render(Media.file(ctx, name), maxPages = 1, width = sizeDp * 3)?.firstOrNull() }
    }
    Box(
        Modifier.width(sizeDp.dp).height(sizeDp.dp).border(1.dp, Color(0xFFCCCCCC), RoundedCornerShape(8.dp)).clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b != null) androidx.compose.foundation.Image(b.asImageBitmap(), "PDF", contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.matchParentSize())
        Text("PDF", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp,
            modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).background(Color(0xFFD32F2F), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp))
    }
}
