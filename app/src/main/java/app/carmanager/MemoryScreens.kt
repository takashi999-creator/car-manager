package app.carmanager

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private val Pink = Color(0xFFD81B60)

/** 乗っていた期間・走った距離などの1行説明。 */
private fun memorySummary(car: Car, data: AppData): List<String> {
    val out = mutableListOf<String>()
    val period = listOfNotNull(car.purchaseDate?.let { fmtMonth(it) }, car.releaseDate?.let { fmtMonth(it) }).joinToString(" 〜 ")
    if (period.isNotBlank()) out.add("乗っていた期間：$period")
    val start = car.startOdometer
    val end = data.latestOdometer(car.id)
    if (start != null && end != null && end > start) out.add("一緒に走った距離：${fmtNum(end - start)} km")
    else if (end != null) out.add("走行距離：${fmtNum(end)} km")
    return out
}

@Composable
fun MemoriesScreen(nav: Navigator) {
    val ctx = LocalContext.current
    val data = Store.data
    val past = data.cars.filter { !it.isCurrent }.sortedByDescending { it.releaseDate ?: it.purchaseDate ?: 0L }
    Screen(
        "思い出の車", onBack = { nav.back() },
        fab = {
            ExtendedFloatingActionButton(
                onClick = {
                    if (data.cars.size >= MAX_CARS) Toast.makeText(ctx, "登録できるのは${MAX_CARS}台までです", Toast.LENGTH_LONG).show()
                    else nav.go(Nav.CarEdit(null, memory = true))
                },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text("思い出の車を追加") },
            )
        },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).padding(horizontal = 12.dp)) {
            item {
                Text(
                    "これまで乗ってきた車のアルバムです（全${data.cars.size}台／最大${MAX_CARS}台）。昔の車も写真とコメントだけで追加できます。",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            if (past.isEmpty()) item {
                InfoCard {
                    Text("まだ思い出の車はありません。", fontWeight = FontWeight.Bold)
                    Text("右下の「思い出の車を追加」から、以前乗っていた車を写真付きで登録できます。", style = MaterialTheme.typography.bodySmall)
                }
            }
            items(past, key = { it.id }) { car ->
                Card(Modifier.fillMaxWidth().padding(vertical = 5.dp).clickable { nav.go(Nav.Memory(car.id)) }) {
                    Column {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top) {
                            CarPhoto(car.photo, 110)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(car.displayName(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                val sub = listOf(car.maker, car.model, car.year, car.color).filter { it.isNotBlank() }.joinToString(" ")
                                if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall)
                                memorySummary(car, data).forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                                Text("写真 ${car.allPhotos().size}枚・コメント ${car.comments.size}件", style = MaterialTheme.typography.labelMedium, color = Pink)
                            }
                        }
                        val latest = car.comments.maxByOrNull { it.date }
                        val preview = latest?.let { "${fmtDate(it.date)}　${it.text}" } ?: car.memo
                        if (preview.isNotBlank()) {
                            HorizontalDivider()
                            Text(preview, modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 3)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(90.dp)) }
        }
    }
}

@Composable
private fun LargePhoto(path: String?, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val bmp by produceState<Bitmap?>(null, path) {
        value = if (path == null) null else withContext(Dispatchers.IO) {
            val f = Media.file(ctx, path)
            if (f.exists()) Media.decodeSampled(f, 1080) else null
        }
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(4f / 3f).clip(RoundedCornerShape(12.dp)).background(Color(0xFFE0E6EE)).clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.DirectionsCar, null, tint = Brand, modifier = Modifier.size(64.dp))
            Text("写真を追加しましょう", color = Brand)
        }
    }
}

/** 思い出の車1台分のアルバム。写真とコメントを追加できる。 */
@Composable
fun MemoryScreen(nav: Navigator, carId: String) {
    val ctx = LocalContext.current
    val data = Store.data
    val car = data.car(carId)
    if (car == null) { LaunchedEffect(Unit) { nav.back() }; return }

    var selected by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf("") }
    var date by remember { mutableStateOf<Long?>(System.currentTimeMillis()) }
    var editing by remember { mutableStateOf<Comment?>(null) }
    var deleting by remember { mutableStateOf<Comment?>(null) }
    var pending by remember { mutableStateOf<File?>(null) }

    fun update(f: (Car) -> Car) { Store.data.car(carId)?.let { Store.upsertCar(f(it)) } }
    fun addPhotos(paths: List<String>) {
        if (paths.isEmpty()) return
        update { c -> if (c.photo == null) c.copy(photo = paths.first(), photos = c.photos + paths.drop(1)) else c.copy(photos = c.photos + paths) }
    }
    fun setCover(p: String) = update { c -> c.copy(photo = p, photos = c.allPhotos() - p) }
    fun removePhoto(p: String) {
        update { c ->
            val rest = c.allPhotos() - p
            val cover = if (c.photo == p) rest.firstOrNull() else c.photo
            c.copy(photo = cover, photos = rest - setOfNotNull(cover))
        }
        Media.deletePath(ctx, p)
    }

    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pending
        if (ok && f != null && f.length() > 0) addPhotos(listOf(f.name)) else f?.delete()
        pending = null
    }
    val pickMany = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { uris ->
        addPhotos(uris.mapNotNull { Media.importUri(ctx, it)?.path })
    }

    val photos = car.allPhotos()
    val recCount = data.records.count { it.carId == carId }

    Screen(
        car.displayName(), onBack = { nav.back() },
        actions = { IconButton(onClick = { nav.go(Nav.CarEdit(carId)) }) { Icon(Icons.Default.Edit, "車の情報を編集") } },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                Spacer(Modifier.height(8.dp))
                LargePhoto(car.photo) { car.photo?.let { Media.open(ctx, Attachment(it, MediaType.PHOTO)) } }
            }
            item {
                Text(car.displayName(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                val sub = listOf(car.maker, car.model, car.year, car.color, car.plate).filter { it.isNotBlank() }.joinToString("　")
                if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodyMedium)
                memorySummary(car, data).forEach { Text(it) }
                if (car.memo.isNotBlank()) Text(car.memo, modifier = Modifier.padding(top = 6.dp))
            }

            // 写真
            item {
                SectionTitle("写真（${photos.size}枚）")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val f = Media.newFile(ctx, "jpg"); pending = f
                        try { take.launch(Media.uriOf(ctx, f)) } catch (e: Exception) { Toast.makeText(ctx, "カメラを起動できません", Toast.LENGTH_SHORT).show() }
                    }) { Icon(Icons.Default.CameraAlt, null); Spacer(Modifier.width(4.dp)); Text("撮る") }
                    OutlinedButton(onClick = {
                        pickMany.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) { Icon(Icons.Default.PhotoLibrary, null); Spacer(Modifier.width(4.dp)); Text("アルバムから選ぶ（複数可）") }
                }
                OutlinedButton(onClick = { nav.go(Nav.Studio(carId)) }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Text("📷 撮影モードで加工（きれい補正・背景・昔の日付）")
                }
                if (photos.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        items(photos, key = { it }) { p ->
                            Box {
                                Thumb(Attachment(p, MediaType.PHOTO), 96) { selected = p }
                                if (p == car.photo) Text(
                                    "表紙", color = Color.White, style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).background(Pink, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
                                )
                            }
                        }
                    }
                    Text("写真を押すと、表示・表紙にする・削除ができます", style = MaterialTheme.typography.bodySmall)
                }
            }

            // コメント
            item {
                SectionTitle("コメント（${car.comments.size}件）")
                Field("思い出・エピソード", text, { text = it }, singleLine = false, placeholder = "例：納車の日に家族でドライブ。初めての遠出は箱根でした")
                DateField("日付", date, { date = it }, clearable = false)
                Button(
                    enabled = text.isNotBlank(),
                    onClick = {
                        val cm = Comment(date = date ?: System.currentTimeMillis(), text = text.trim())
                        update { c -> c.copy(comments = c.comments + cm) }
                        text = ""
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                ) { Text("コメントを追加") }
            }
            items(car.comments.sortedByDescending { it.date }, key = { it.id }) { cm ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            Text(fmtDate(cm.date), style = MaterialTheme.typography.labelMedium, color = Pink)
                            Text(cm.text)
                        }
                        IconButton(onClick = { editing = cm }) { Icon(Icons.Default.Edit, "編集", tint = Brand) }
                        IconButton(onClick = { deleting = cm }) { Icon(Icons.Default.Delete, "削除", tint = Color.Gray) }
                    }
                }
            }

            item {
                Spacer(Modifier.height(8.dp))
                if (recCount > 0) {
                    OutlinedButton(onClick = { nav.go(Nav.CarDetail(carId)) }, modifier = Modifier.fillMaxWidth()) {
                        Text("整備・給油などの記録を見る（${recCount}件）")
                    }
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }

    selected?.let { p ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text("写真") },
            text = {
                Column {
                    TextButton(onClick = { Media.open(ctx, Attachment(p, MediaType.PHOTO)); selected = null }) { Text("大きく表示する") }
                    if (p != car.photo) TextButton(onClick = { setCover(p); selected = null }) { Text("表紙にする") }
                    TextButton(onClick = { removePhoto(p); selected = null }) { Text("この写真を削除", color = Warn) }
                }
            },
            confirmButton = { TextButton(onClick = { selected = null }) { Text("閉じる") } },
        )
    }

    editing?.let { cm ->
        var t by remember(cm.id) { mutableStateOf(cm.text) }
        var d by remember(cm.id) { mutableStateOf<Long?>(cm.date) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("コメントを編集") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field("コメント", t, { t = it }, singleLine = false)
                    DateField("日付", d, { d = it }, clearable = false)
                }
            },
            confirmButton = {
                TextButton(enabled = t.isNotBlank(), onClick = {
                    update { c -> c.copy(comments = c.comments.map { if (it.id == cm.id) it.copy(text = t.trim(), date = d ?: it.date) else it }) }
                    editing = null
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("やめる") } },
        )
    }

    deleting?.let { cm ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("コメントを削除しますか？") },
            text = { Text(cm.text, maxLines = 4) },
            confirmButton = {
                TextButton(onClick = { update { c -> c.copy(comments = c.comments.filter { it.id != cm.id }) }; deleting = null }) { Text("削除する", color = Warn) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("やめる") } },
        )
    }
}
