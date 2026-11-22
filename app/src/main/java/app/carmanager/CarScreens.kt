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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Computer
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
    val selId = data.settings.selectedCarId?.takeIf { id -> current.any { it.id == id } } ?: current.firstOrNull()?.id
    val all = computeReminders(data)
    val license = all.filter { it.carId == null && (it.daysLeft() ?: Int.MAX_VALUE) <= 60 }
    fun addCar() {
        if (data.cars.size >= MAX_CARS) Toast.makeText(ctx, "登録できるのは${MAX_CARS}台までです", Toast.LENGTH_LONG).show()
        else nav.go(Nav.CarEdit(null))
    }
    Screen(
        "クルマ手帳",
        actions = {
            IconButton(onClick = { PcShare.share(ctx) }) { Icon(Icons.Default.Computer, "PCへ共有") }
            IconButton(onClick = { addCar() }) { Icon(Icons.Default.Add, "車を追加") }
            IconButton(onClick = { nav.go(Nav.Settings) }) { Icon(Icons.Default.Settings, "設定") }
        },
        fab = {
            if (selId != null) ExtendedFloatingActionButton(
                onClick = { nav.go(Nav.RecEdit(selId, Category.FUEL, null)) },
                icon = { Icon(Icons.Default.LocalGasStation, null) },
                text = { Text("給油を記録") },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad)) {
            if (current.size >= 2 && selId != null) CarTabs(current, selId, all) { Store.selectCar(it) }
            LazyColumn(Modifier.padding(horizontal = 12.dp)) {
                if (license.isNotEmpty()) {
                    item { Spacer(Modifier.height(8.dp)) }
                    items(license, key = { it.key }) { r -> ReminderRow(r) { nav.go(Nav.Settings) } }
                }
                if (selId == null) {
                    item {
                        Spacer(Modifier.height(12.dp))
                        InfoCard {
                            Text("まだ車が登録されていません。", fontWeight = FontWeight.Bold)
                            Text("車を登録すると、オイル交換・車検・保険などの記録とお知らせが使えます。2台以上登録すると、上のタブで切り替えられます。", style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { addCar() }) { Text("車を追加") }
                        }
                    }
                } else {
                    carDashboard(nav, data, selId)
                }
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
}

/** いま乗っている車を切り替えるタブ。期限が近いものがあれば数字を出す。 */
@Composable
fun CarTabs(cars: List<Car>, selId: String, reminders: List<Reminder>, onSelect: (String) -> Unit) {
    val idx = cars.indexOfFirst { it.id == selId }.coerceAtLeast(0)
    val tabs = @Composable {
        cars.forEach { car ->
            val n = reminders.count { r ->
                val d = r.daysLeft(); val k = r.kmLeft
                r.carId == car.id && ((d != null && d <= 30) || (k != null && k <= 1000))
            }
            Tab(selected = car.id == selId, onClick = { onSelect(car.id) }, text = {
                BadgedBox(badge = { if (n > 0) Badge { Text("$n") } }) {
                    Text(car.displayName(), maxLines = 1, modifier = Modifier.padding(end = if (n > 0) 8.dp else 0.dp))
                }
            })
        }
    }
    if (cars.size <= 3) {
        TabRow(selectedTabIndex = idx, containerColor = Brand.copy(alpha = 0.92f), contentColor = Color.White) { tabs() }
    } else {
        ScrollableTabRow(selectedTabIndex = idx, containerColor = Brand.copy(alpha = 0.92f), contentColor = Color.White, edgePadding = 8.dp) { tabs() }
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
                if (carId == null && saved.isCurrent) Store.selectCar(saved.id)
                nav.back()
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
    Screen(car.displayName(), onBack = { nav.back() }) { pad ->
        LazyColumn(Modifier.padding(pad).padding(horizontal = 12.dp)) {
            carDashboard(nav, data, carId)
            item { Spacer(Modifier.height(40.dp)) }
        }
    }
}

/** 車1台分のまとめ（ホームと車の画面で共通）。 */
fun LazyListScope.carDashboard(nav: Navigator, data: AppData, carId: String) {
    val car = data.car(carId) ?: return
    val odo = data.latestOdometer(carId)
    val reminders = computeReminders(data).filter { it.carId == carId }
    item(key = "head-$carId") {
        Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            CarPhoto(car.photo, 96)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(car.displayName(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                val sub = listOf(car.maker, car.model, car.year).filter { it.isNotBlank() }.joinToString(" ")
                if (sub.isNotBlank() && sub != car.displayName()) Text(sub)
                if (car.plate.isNotBlank()) Text(car.plate)
                Text("走行距離 ${odo?.let { fmtNum(it) + " km" } ?: "未記録"}", fontWeight = FontWeight.Bold)
                averageEconomy(data.recordsOf(carId, Category.FUEL))?.let { Text("平均燃費 %.1f km/L".format(it), color = Ok) }
                if (!car.isCurrent) Text("思い出の車", color = Color(0xFFD81B60))
            }
            IconButton(onClick = { nav.go(Nav.CarEdit(carId)) }) { Icon(Icons.Default.Edit, "車の情報を編集", tint = Brand) }
        }
    }
    if (reminders.isNotEmpty()) {
        item(key = "nexttitle-$carId") { SectionTitle("次の予定") }
        items(reminders, key = { it.key }) { r -> ReminderRow(r) { r.category?.let { nav.go(Nav.RecList(carId, it)) } } }
    }
    item(key = "rectitle-$carId") { SectionTitle("記録") }
    items(TILE_ORDER, key = { "tile-$carId-${it.name}" }) { cat ->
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
    item(key = "cost-$carId") {
        val total = data.records.filter { it.carId == carId && it.category != Category.FUEL && it.category != Category.RESERVATION }.sumOf { it.cost ?: 0 }
        val fuel = data.recordsOf(carId, Category.FUEL).sumOf { it.cost ?: 0 }
        InfoCard {
            Text("費用の合計", fontWeight = FontWeight.Bold)
            Text("整備・修理・保険など ${fmtYen(total)}")
            Text("ガソリン代 ${fmtYen(fuel)}")
        }
    }
}
