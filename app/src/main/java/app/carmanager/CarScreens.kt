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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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

@Composable
fun CarPhoto(path: String?, sizeDp: Int, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val bmp by produceState<Bitmap?>(null, path) {
        value = if (path == null) null else withContext(Dispatchers.IO) {
            val f = Media.file(ctx, path)
            if (f.exists()) Media.decodeSampled(f, sizeDp * 3) else null
        }
    }
    Box(
        modifier.size(sizeDp.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFFE0E6EE)),
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b != null) Image(b.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(Icons.Default.DirectionsCar, null, tint = Brand, modifier = Modifier.size((sizeDp / 2).dp))
    }
}

@Composable
fun ReminderRow(r: Reminder, onClick: () -> Unit) {
    val d = r.daysLeft()
    val k = r.kmLeft
    val color = when {
        (d != null && d < 0) || (k != null && k <= 0) -> Warn
        (d != null && d <= 30) || (k != null && k <= 1000) -> Soon
        else -> Ok
    }
    val badge = listOfNotNull(
        d?.let { if (it < 0) "${-it}日超過" else if (it == 0) "今日" else "あと${it}日" },
        k?.let { if (it <= 0) "${fmtNum(-it)}km超過" else "あと${fmtNum(it)}km" },
    ).joinToString("・")
    Card(
        Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { onClick() },
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.08f)),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(6.dp).height(40.dp).background(color, RoundedCornerShape(3.dp)))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(r.title, fontWeight = FontWeight.Bold)
                if (r.detail.isNotBlank()) Text(r.detail, style = MaterialTheme.typography.bodySmall)
            }
            Text(badge, color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
fun HomeScreen(nav: Navigator) {
    val data = Store.data
    val ctx = LocalContext.current
    val current = data.cars.filter { it.isCurrent }
    val past = data.cars.count { !it.isCurrent }
    val reminders = computeReminders(data).filter {
        val d = it.daysLeft(); val k = it.kmLeft
        (d != null && d <= 60) || (k != null && k <= 1000)
    }
    Screen(
        "クルマ手帳",
        actions = { IconButton(onClick = { nav.go(Nav.Settings) }) { Icon(Icons.Default.Settings, "設定") } },
        fab = {
            ExtendedFloatingActionButton(
                onClick = {
                    if (data.cars.size >= MAX_CARS) Toast.makeText(ctx, "登録できるのは${MAX_CARS}台までです", Toast.LENGTH_LONG).show()
                    else nav.go(Nav.CarEdit(null))
                },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text("車を追加") },
            )
        },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).padding(horizontal = 12.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.NotificationsActive, null, tint = Brand)
                    Spacer(Modifier.width(4.dp))
                    SectionTitle("お知らせ")
                }
                if (reminders.isEmpty()) Text("近い期限はありません。各記録で「次回の目安」を入れると、ここと通知でお知らせします。", style = MaterialTheme.typography.bodySmall)
            }
            items(reminders, key = { it.key }) { r ->
                ReminderRow(r) { if (r.carId != null) nav.go(Nav.CarDetail(r.carId)) else nav.go(Nav.Settings) }
            }
            item { SectionTitle("いまの車") }
            if (current.isEmpty()) item {
                InfoCard {
                    Text("まだ車が登録されていません。")
                    Text("右下の「車を追加」から登録してください。", style = MaterialTheme.typography.bodySmall)
                }
            }
            items(current, key = { it.id }) { car -> CarCard(car, data) { nav.go(Nav.CarDetail(car.id)) } }
            item {
                OutlinedButton(onClick = { nav.go(Nav.Memories) }, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                    Icon(Icons.Default.Favorite, null, tint = Color(0xFFD81B60)); Spacer(Modifier.width(6.dp))
                    Text("思い出の車（${past}台）")
                }
                Spacer(Modifier.height(80.dp))
            }
        }
    }
}

@Composable
fun CarCard(car: Car, data: AppData, onClick: () -> Unit) {
    val odo = data.latestOdometer(car.id)
    val avg = averageEconomy(data.recordsOf(car.id, Category.FUEL))
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onClick() }) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            CarPhoto(car.photo, 72)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(car.displayName(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                val sub = listOf(car.maker, car.model, car.year).filter { it.isNotBlank() }.joinToString(" ")
                if (sub.isNotBlank() && sub != car.displayName()) Text(sub, style = MaterialTheme.typography.bodySmall)
                if (car.plate.isNotBlank()) Text(car.plate, style = MaterialTheme.typography.bodySmall)
                Text(
                    listOfNotNull(odo?.let { "${fmtNum(it)} km" }, avg?.let { "燃費 %.1f km/L".format(it) }).joinToString("　"),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (!car.isCurrent) {
                    Text(
                        listOfNotNull(car.purchaseDate?.let { fmtMonth(it) }, car.releaseDate?.let { fmtMonth(it) }).joinToString(" 〜 "),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
fun MemoriesScreen(nav: Navigator) {
    val data = Store.data
    val past = data.cars.filter { !it.isCurrent }.sortedByDescending { it.releaseDate ?: it.purchaseDate ?: 0L }
    Screen("思い出の車", onBack = { nav.back() }) { pad ->
        LazyColumn(Modifier.padding(pad).padding(horizontal = 12.dp)) {
            item {
                Text(
                    "これまで乗ってきた車の記録です（全${data.cars.size}台／最大${MAX_CARS}台）。車の編集画面で「いま乗っている」をオフにするとここに移ります。",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            if (past.isEmpty()) item { InfoCard { Text("まだ思い出の車はありません。") } }
            items(past, key = { it.id }) { car ->
                val recs = data.records.filter { it.carId == car.id }
                val odo = data.latestOdometer(car.id)
                val driven = if (odo != null && car.startOdometer != null) odo - car.startOdometer else null
                Card(Modifier.fillMaxWidth().padding(vertical = 5.dp).clickable { nav.go(Nav.CarDetail(car.id)) }) {
                    Column {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top) {
                            CarPhoto(car.photo, 110)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(car.displayName(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(listOf(car.maker, car.model, car.year, car.color).filter { it.isNotBlank() }.joinToString(" "), style = MaterialTheme.typography.bodySmall)
                                val period = listOfNotNull(car.purchaseDate?.let { fmtMonth(it) }, car.releaseDate?.let { fmtMonth(it) }).joinToString(" 〜 ")
                                if (period.isNotBlank()) Text("乗っていた期間：$period")
                                if (driven != null && driven > 0) Text("一緒に走った距離：${fmtNum(driven)} km")
                                Text("記録 ${recs.size}件　整備費合計 ${fmtYen(recs.filter { it.category != Category.FUEL }.sumOf { it.cost ?: 0 })}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        if (car.memo.isNotBlank()) {
                            HorizontalDivider()
                            Text(car.memo, modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }
}

@Composable
fun CarEditScreen(nav: Navigator, carId: String?) {
    val ctx = LocalContext.current
    val orig = remember { carId?.let { Store.data.car(it) } ?: Car() }
    var c by remember { mutableStateOf(orig) }
    var odoText by remember { mutableStateOf(orig.startOdometer?.toString().orEmpty()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pendingPhoto by remember { mutableStateOf<File?>(null) }

    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = pendingPhoto
        if (ok && f != null && f.length() > 0) c = c.copy(photo = f.name) else f?.delete()
        pendingPhoto = null
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) Media.importUri(ctx, uri)?.let { c = c.copy(photo = it.path) }
    }

    Screen(if (carId == null) "車を追加" else "車の情報", onBack = { nav.back() }) { pad ->
        Column(
            Modifier.padding(pad).padding(12.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CarPhoto(c.photo, 110)
                Spacer(Modifier.width(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(onClick = {
                        val f = Media.newFile(ctx, "jpg"); pendingPhoto = f
                        try { take.launch(Media.uriOf(ctx, f)) } catch (e: Exception) { Toast.makeText(ctx, "カメラを起動できません", Toast.LENGTH_SHORT).show() }
                    }) { Text("写真を撮る") }
                    OutlinedButton(onClick = {
                        pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) { Text("写真を選ぶ") }
                }
            }
            Field("愛称・呼び名", c.name, { c = c.copy(name = it) }, placeholder = "例：白いフィット")
            Field("メーカー", c.maker, { c = c.copy(maker = it) })
            Field("車種", c.model, { c = c.copy(model = it) })
            Field("年式", c.year, { c = c.copy(year = it) }, placeholder = "例：2019年")
            Field("ナンバー", c.plate, { c = c.copy(plate = it) })
            Field("色", c.color, { c = c.copy(color = it) })
            Field("乗り始めたときの走行距離(km)", odoText, { odoText = it }, number = true)
            DateField("乗り始めた日", c.purchaseDate, { c = c.copy(purchaseDate = it) })
            SwitchRow("いま乗っている車", c.isCurrent) { c = c.copy(isCurrent = it) }
            if (!c.isCurrent) DateField("手放した日", c.releaseDate, { c = c.copy(releaseDate = it) })
            Field("思い出・メモ", c.memo, { c = c.copy(memo = it) }, singleLine = false, placeholder = "家族で行った旅行、初めての車、など")
            Button(onClick = {
                val saved = c.copy(startOdometer = parseIntLoose(odoText))
                Store.upsertCar(saved)
                if (orig.photo != null && orig.photo != saved.photo) Media.deletePath(ctx, orig.photo)
                if (carId == null) nav.replace(Nav.CarDetail(saved.id)) else nav.back()
            }, modifier = Modifier.fillMaxWidth()) { Text("保存") }
            if (carId != null) {
                TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) { Text("この車を削除", color = Warn) }
            }
            Spacer(Modifier.height(40.dp))
        }
    }
    if (confirmDelete && carId != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("削除しますか？") },
            text = { Text("この車と、すべての記録・写真・動画が削除されます。思い出として残したい場合は「いま乗っている車」をオフにしてください。") },
            confirmButton = { TextButton(onClick = { Store.deleteCar(carId); nav.home() }) { Text("削除する", color = Warn) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("やめる") } },
        )
    }
}

private val TILE_ORDER = listOf(
    Category.OIL, Category.CVT, Category.AIR_FILTER, Category.AC_FILTER, Category.WIPER,
    Category.INSPECTION, Category.INSURANCE, Category.RESERVATION, Category.REPAIR,
    Category.BREAKDOWN, Category.ACCIDENT, Category.FUEL,
)

@Composable
fun CarDetailScreen(nav: Navigator, carId: String) {
    val data = Store.data
    val car = data.car(carId)
    if (car == null) { LaunchedEffect(Unit) { nav.back() }; return }
    val odo = data.latestOdometer(carId)
    val reminders = computeReminders(data).filter { it.carId == carId }
    Screen(
        car.displayName(), onBack = { nav.back() },
        actions = { IconButton(onClick = { nav.go(Nav.CarEdit(carId)) }) { Icon(Icons.Default.Edit, "編集") } },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).padding(horizontal = 12.dp)) {
            item {
                Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CarPhoto(car.photo, 96)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(listOf(car.maker, car.model, car.year).filter { it.isNotBlank() }.joinToString(" "))
                        if (car.plate.isNotBlank()) Text(car.plate)
                        Text("走行距離 ${odo?.let { fmtNum(it) + " km" } ?: "未記録"}", fontWeight = FontWeight.Bold)
                        averageEconomy(data.recordsOf(carId, Category.FUEL))?.let { Text("平均燃費 %.1f km/L".format(it), color = Ok) }
                        if (!car.isCurrent) Text("思い出の車", color = Color(0xFFD81B60))
                    }
                }
            }
            if (reminders.isNotEmpty()) {
                item { SectionTitle("次の予定") }
                items(reminders, key = { it.key }) { r -> ReminderRow(r) { r.category?.let { nav.go(Nav.RecList(carId, it)) } } }
            }
            item { SectionTitle("記録") }
            items(TILE_ORDER) { cat ->
                val recs = data.recordsOf(carId, cat)
                val last = recs.firstOrNull()
                Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { nav.go(Nav.RecList(carId, cat)) }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(categoryIcon(cat), null, tint = Brand)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(cat.label, fontWeight = FontWeight.Bold)
                            Text(
                                if (last == null) "記録なし" else "最新 ${fmtDate(last.date)}${if (last.place.isNotBlank()) "　" + last.place else ""}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Text("${recs.size}件", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            item {
                val total = data.records.filter { it.carId == carId && it.category != Category.FUEL && it.category != Category.RESERVATION }.sumOf { it.cost ?: 0 }
                val fuel = data.recordsOf(carId, Category.FUEL).sumOf { it.cost ?: 0 }
                InfoCard {
                    Text("費用の合計", fontWeight = FontWeight.Bold)
                    Text("整備・修理・保険など ${fmtYen(total)}")
                    Text("ガソリン代 ${fmtYen(fuel)}")
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}
