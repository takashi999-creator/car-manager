package app.carmanager

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private enum class DiagMode { HOME, OBD, SYMPTOM }

private fun levelColor(l: Int) = when (l) { 3 -> Warn; 2 -> Soon; 1 -> Ok; else -> Color(0xFF607D8B) }

/** 故障診断：OBD2アダプタで読む／症状から診断。 */
@Composable
fun DiagScreen(nav: Navigator, carId: String) {
    val car = Store.data.car(carId)
    if (car == null) { LaunchedEffect(Unit) { nav.back() }; return }
    var mode by remember { mutableStateOf(DiagMode.HOME) }
    BackHandler(enabled = mode != DiagMode.HOME) { mode = DiagMode.HOME }
    val title = when (mode) { DiagMode.HOME -> "故障診断"; DiagMode.OBD -> "OBD2で診断"; DiagMode.SYMPTOM -> "症状から診断" }
    Screen("$title（${car.displayName()}）", onBack = { if (mode == DiagMode.HOME) nav.back() else mode = DiagMode.HOME }) { pad ->
        Column(Modifier.padding(pad)) {
            when (mode) {
                DiagMode.HOME -> DiagHome { mode = it }
                DiagMode.OBD -> ObdPanel(nav, car)
                DiagMode.SYMPTOM -> SymptomPanel(nav, car)
            }
        }
    }
}

@Composable
private fun DiagHome(go: (DiagMode) -> Unit) {
    Column(Modifier.padding(12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(Modifier.fillMaxWidth().clickable { go(DiagMode.SYMPTOM) }) {
            Column(Modifier.padding(16.dp)) {
                Text("🩺 症状から診断", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text("アダプタ不要。「どんな音？いつ？警告灯は？」などの質問に答えると、考えられる原因・危険度・修理費の目安を表示します。", style = MaterialTheme.typography.bodySmall)
            }
        }
        Card(Modifier.fillMaxWidth().clickable { go(DiagMode.OBD) }) {
            Column(Modifier.padding(16.dp)) {
                Text("🔌 OBD2アダプタで診断", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text("車の診断コネクタにアダプタを挿して、故障コード（P0420 など）の読み取り・意味の表示・消去、水温や電圧などのリアルタイム表示ができます。アダプタがなくても「デモ」で試せます。", style = MaterialTheme.typography.bodySmall)
            }
        }
        Text("※診断はあくまで目安です。最終的な判断は整備工場で受けてください。危ないと感じたら、すぐ安全な場所に止めてください。", style = MaterialTheme.typography.labelSmall)
    }
}

// ======================================================================
// OBD2
// ======================================================================

private enum class LinkKind { BT, WIFI, DEMO }

@SuppressLint("MissingPermission")
private fun bondedDevices(ctx: Context): List<BluetoothDevice> = try {
    (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter?.bondedDevices?.toList().orEmpty()
        .sortedByDescending { d -> (d.name ?: "").let { it.contains("OBD", true) || it.contains("ELM", true) || it.contains("V-LINK", true) || it.contains("iCar", true) } }
} catch (e: Exception) { emptyList() }

@SuppressLint("MissingPermission")
private fun deviceName(d: BluetoothDevice) = try { d.name ?: d.address } catch (e: Exception) { d.address }

@Composable
private fun ObdPanel(nav: Navigator, car: Car) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val lock = remember { Mutex() }
    var session by remember { mutableStateOf<ObdSession?>(null) }
    var kind by remember { mutableStateOf(LinkKind.BT) }
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var devices by remember { mutableStateOf<List<BluetoothDevice>>(emptyList()) }
    var host by remember { mutableStateOf("192.168.0.10") }
    var port by remember { mutableStateOf("35000") }
    var info by remember { mutableStateOf("") }
    var voltage by remember { mutableStateOf<Double?>(null) }
    var mil by remember { mutableStateOf<Pair<Boolean, Int>?>(null) }
    var dtcs by remember { mutableStateOf<List<Dtc>?>(null) }
    var liveOn by remember { mutableStateOf(false) }
    val live = remember { mutableStateMapOf<String, LiveValue>() }
    var confirmClear by remember { mutableStateOf(false) }

    val hasBtPerm = { Build.VERSION.SDK_INT < 31 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED }
    val btPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) devices = bondedDevices(ctx) else Toast.makeText(ctx, "Bluetoothの「付近のデバイス」の許可が必要です", Toast.LENGTH_LONG).show()
    }
    LaunchedEffect(kind) { if (kind == LinkKind.BT && hasBtPerm()) devices = bondedDevices(ctx) }
    DisposableEffect(Unit) { onDispose { session?.close() } }

    fun run(label: String, block: suspend (ObdSession) -> Unit) {
        val s = session ?: return
        busy = label; error = null
        scope.launch {
            try { lock.withLock { withContext(Dispatchers.IO) { block(s) } } }
            catch (e: Exception) { error = "通信が切れました。アダプタとの接続を確認してください（${e.message ?: ""}）"; liveOn = false }
            finally { busy = null }
        }
    }

    fun connect(open: () -> ObdLink) {
        busy = "接続しています…（車との通信方式を探すので、10秒ほどかかります）"; error = null
        scope.launch {
            try {
                val s = withContext(Dispatchers.IO) {
                    val link = open()
                    val ses = ObdSession(link)
                    val err = ses.init()
                    if (err != null) { ses.close(); throw RuntimeException(err) }
                    ses
                }
                session = s
                withContext(Dispatchers.IO) {
                    voltage = s.voltage(); mil = s.status()
                    info = listOf(s.elmVersion, "通信方式 ${s.protocol}").filter { it.isNotBlank() }.joinToString("　")
                    dtcs = s.readDtcs()
                }
            } catch (e: Exception) {
                error = e.message ?: "接続できませんでした"
            } finally { busy = null }
        }
    }

    // リアルタイム表示：画面に出ている間、順番に読み続ける
    LaunchedEffect(liveOn, session) {
        val s = session ?: return@LaunchedEffect
        while (liveOn && isActive) {
            for (p in Obd.PIDS) {
                if (!liveOn) break
                try {
                    val v = lock.withLock { withContext(Dispatchers.IO) { s.read(p) } }
                    if (v.value != null) live[p.pid] = v
                } catch (e: Exception) { error = "通信が切れました"; liveOn = false; break }
            }
            delay(200)
        }
    }

    Column(Modifier.padding(12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val s = session
        if (s == null) {
            InfoCard {
                Text("はじめに", fontWeight = FontWeight.Bold)
                Text(
                    "① ELM327対応のOBD2アダプタを用意（Bluetooth〈クラシック〉タイプか Wi-Fiタイプ。BLE専用品は今は使えません）\n" +
                        "② 運転席の足元（ハンドルの下あたり）にある診断コネクタ（16ピン）に挿す\n" +
                        "③ エンジンをかける（またはイグニッションをON）\n" +
                        "④ Bluetoothの場合：最初だけAndroidの「設定 → Bluetooth」でアダプタとペアリング（PINは 1234 か 0000 が多い）\n" +
                        "   Wi-Fiの場合：スマホのWi-Fiをアダプタにつなぐ",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Text("つなぎ方", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = kind == LinkKind.BT, onClick = { kind = LinkKind.BT }, label = { Text("Bluetooth") })
                FilterChip(selected = kind == LinkKind.WIFI, onClick = { kind = LinkKind.WIFI }, label = { Text("Wi-Fi") })
                FilterChip(selected = kind == LinkKind.DEMO, onClick = { kind = LinkKind.DEMO }, label = { Text("デモ（アダプタなし）") })
            }
            when (kind) {
                LinkKind.BT -> {
                    if (!hasBtPerm()) {
                        Button(onClick = { btPerm.launch(Manifest.permission.BLUETOOTH_CONNECT) }) { Text("Bluetoothの使用を許可する") }
                    } else if (devices.isEmpty()) {
                        Text("ペアリング済みの機器がありません。Androidの「設定 → Bluetooth」でアダプタとペアリングしてから、下のボタンを押してください。", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = { devices = bondedDevices(ctx) }) { Text("もう一度探す") }
                    } else {
                        Text("アダプタを選んでください（「OBD」「ELM」などの名前が多いです）", style = MaterialTheme.typography.bodySmall)
                        devices.forEach { d ->
                            OutlinedButton(enabled = busy == null, onClick = { connect { BtLink.connect(d) } }, modifier = Modifier.fillMaxWidth()) {
                                Text("🔌 ${deviceName(d)}")
                            }
                        }
                    }
                }
                LinkKind.WIFI -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(2f)) { Field("アドレス", host, { host = it }) }
                        Column(Modifier.weight(1f)) { Field("ポート", port, { port = it }, number = true) }
                    }
                    Text("多くのアダプタは 192.168.0.10 / 35000 です（説明書で確認）。", style = MaterialTheme.typography.bodySmall)
                    Button(enabled = busy == null, onClick = { connect { WifiLink.connect(ctx, host.trim(), parseIntLoose(port) ?: 35000) } }, modifier = Modifier.fillMaxWidth()) { Text("接続する") }
                }
                LinkKind.DEMO -> {
                    Text("アダプタがなくても、画面や操作を試せます（表示される値・故障コードはサンプルです）。", style = MaterialTheme.typography.bodySmall)
                    Button(enabled = busy == null, onClick = { connect { DemoLink() } }, modifier = Modifier.fillMaxWidth()) { Text("デモで試す") }
                }
            }
        } else {
            // 接続中
            Card(colors = CardDefaults.cardColors(containerColor = Ok.copy(alpha = 0.1f)), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(if (kind == LinkKind.DEMO) "🧪 デモで接続中" else "✅ 接続中", fontWeight = FontWeight.Bold)
                    if (info.isNotBlank()) Text(info, style = MaterialTheme.typography.bodySmall)
                    voltage?.let { v ->
                        Text("バッテリー電圧：%.1f V　%s".format(v, when {
                            v < 11.8 -> "（低い：バッテリーの劣化・充電不足の可能性）"
                            v < 12.4 && (live["0C"]?.value ?: 0.0) < 300 -> "（やや低め）"
                            v >= 13.2 -> "（充電中：正常）"
                            else -> "（正常）"
                        }), style = MaterialTheme.typography.bodySmall)
                    }
                    mil?.let { (on, n) -> Text(if (on) "エンジン警告灯：点灯（記録されている故障 $n 件）" else "エンジン警告灯：消灯", color = if (on) Warn else Ok, style = MaterialTheme.typography.bodySmall) }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(enabled = busy == null, onClick = { run("故障コードを読んでいます…") { dtcs = it.readDtcs(); mil = it.status() } }) { Text("故障コードを読む") }
                OutlinedButton(enabled = busy == null || liveOn, onClick = { liveOn = !liveOn }) { Text(if (liveOn) "リアルタイム表示を止める" else "リアルタイム表示") }
                OutlinedButton(enabled = busy == null && !liveOn, onClick = { confirmClear = true }) { Text("故障コードを消す") }
                TextButton(onClick = { liveOn = false; session?.close(); session = null; dtcs = null; live.clear() }) { Text("切断") }
            }
        }
        busy?.let { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.padding(4.dp)); Text("  $it", style = MaterialTheme.typography.bodySmall) } }
        error?.let { Text(it, color = Warn, style = MaterialTheme.typography.bodyMedium) }

        // リアルタイムの値
        if (liveOn || live.isNotEmpty()) {
            SectionTitle("リアルタイム表示")
            val shown = Obd.PIDS.mapNotNull { live[it.pid] }
            if (shown.isEmpty()) Text("読み取り中…", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                shown.forEach { v ->
                    val warn = (v.pid == "05" && (v.value ?: 0.0) >= 105) || (v.pid == "42" && (v.value ?: 13.0) < 12.0)
                    Card(colors = CardDefaults.cardColors(containerColor = if (warn) Warn.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.width(160.dp)) {
                        Column(Modifier.padding(10.dp)) {
                            Text(v.label, style = MaterialTheme.typography.labelSmall)
                            Text("${v.text} ${v.unit}", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = if (warn) Warn else Color.Unspecified)
                        }
                    }
                }
            }
            Text("冷却水はふつう80〜100℃。105℃を超えたらオーバーヒートに注意。燃料補正が±10%を大きく超え続けるときは、吸気もれ・センサー不良の可能性があります。", style = MaterialTheme.typography.labelSmall)
        }

        // 故障コード
        dtcs?.let { list ->
            SectionTitle("故障コード（${list.size}件）")
            if (list.isEmpty()) {
                InfoCard { Text("故障コードはありません 👍", fontWeight = FontWeight.Bold); Text("記録されている故障はありません。症状がある場合は「症状から診断」も試してください。", style = MaterialTheme.typography.bodySmall) }
            } else {
                list.forEach { d -> DtcCard(d) }
                if (list.any { DtcDb.info(it.code).level >= 3 }) {
                    Card(colors = CardDefaults.cardColors(containerColor = Warn.copy(alpha = 0.1f)), modifier = Modifier.fillMaxWidth()) {
                        Text("⚠ すぐ点検が必要なコードがあります。症状が出ているときは無理に走らず、整備工場かロードサービスに相談してください。", modifier = Modifier.padding(10.dp), fontWeight = FontWeight.Bold)
                    }
                }
                DiagActions(nav, car, "故障コードの相談", obdText(car, list, voltage, mil, live.values.toList()), list.joinToString("、") { "${it.code}（${DtcDb.info(it.code).title}）" }, list.maxOf { DtcDb.info(it.code).level })
            }
        }
        Spacer(Modifier.height(30.dp))
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("故障コードを消しますか？") },
            text = {
                Text(
                    "・エンジン警告灯が消え、記録されていた故障コードも消えます\n" +
                        "・原因が直っていなければ、また点きます（消しても故障は直りません）\n" +
                        "・整備工場で原因を調べるときの手がかりがなくなるので、先に「記録に保存」しておくのがおすすめです\n" +
                        "・エンジンを止めて、イグニッションONの状態で行うのが安全です",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    run("消去しています…") { s ->
                        val ok = s.clearDtcs()
                        dtcs = s.readDtcs(); mil = s.status()
                        withContext(Dispatchers.Main) { Toast.makeText(ctx, if (ok) "故障コードを消しました" else "消せませんでした（エンジンを止めてイグニッションONで試してください）", Toast.LENGTH_LONG).show() }
                    }
                }) { Text("消す", color = Warn) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("やめる") } },
        )
    }
}

@Composable
private fun DtcCard(d: Dtc) {
    val inf = DtcDb.info(d.code)
    val col = levelColor(inf.level)
    Card(colors = CardDefaults.cardColors(containerColor = col.copy(alpha = 0.08f)), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.code, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(DtcDb.levelLabel(inf.level), color = col, fontWeight = FontWeight.Bold)
            }
            Text(inf.title, fontWeight = FontWeight.Medium)
            if (inf.note.isNotBlank()) Text(inf.note, style = MaterialTheme.typography.bodySmall)
            Text("状態：${d.kind}", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
        }
    }
}

private fun obdText(car: Car, list: List<Dtc>, voltage: Double?, mil: Pair<Boolean, Int>?, live: List<LiveValue>): String = buildString {
    append("OBD2アダプタで読み取った故障コードです。\n\n")
    append("車：${listOf(car.maker, car.model, car.year).filter { it.isNotBlank() }.joinToString(" ").ifBlank { car.displayName() }}\n")
    Store.data.latestOdometer(car.id)?.let { append("走行距離：${fmtNum(it)} km\n") }
    mil?.let { append("エンジン警告灯：${if (it.first) "点灯" else "消灯"}\n") }
    list.forEach { append("・${it.code}（${it.kind}）：${DtcDb.info(it.code).title}\n") }
    voltage?.let { append("バッテリー電圧：%.1f V\n".format(it)) }
    if (live.isNotEmpty()) append("読み取った値：" + live.joinToString("、") { "${it.label} ${it.text}${it.unit}" } + "\n")
}

/** 記録に保存・AIアプリで相談・整備工場に送る。 */
@Composable
private fun DiagActions(nav: Navigator, car: Car, subject: String, text: String, summary: String, level: Int) {
    val ctx = LocalContext.current
    SectionTitle("次にすること")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Button(onClick = {
            val rec = Rec(
                carId = car.id, category = Category.BREAKDOWN,
                odometer = Store.data.latestOdometer(car.id),
                extras = mapOf("symptom" to "【故障診断】$summary", "status" to "未修理"),
                memo = text.take(1500),
            )
            Store.upsertRec(rec)
            Toast.makeText(ctx, "故障の記録に保存しました", Toast.LENGTH_SHORT).show()
            nav.go(Nav.RecEdit(car.id, Category.BREAKDOWN, rec.id))
        }) { Text("記録に保存") }
        OutlinedButton(onClick = { shareToAiApp(ctx, subject, BreakdownGuide.SYSTEM + "\n\n---\n\n" + text, emptyList()) }) { Text("AIアプリで相談") }
        OutlinedButton(onClick = { Media.share(ctx, subject, text + "\nよろしくお願いいたします。", emptyList()) }) { Text("整備工場に送る") }
    }
    if (level >= 3) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(onClick = { dial(ctx, "#8139") }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF6C00))) { Text("JAF #8139") }
            val ins = Store.data.recordsOf(car.id, Category.INSURANCE).firstOrNull()
            val road = ins?.x("roadPhone")?.ifBlank { null } ?: ins?.x("phone")?.ifBlank { null }
            if (road != null) OutlinedButton(onClick = { dial(ctx, road) }) { Text("保険のロードサービス") }
        }
    }
}

// ======================================================================
// 症状から診断
// ======================================================================

@Composable
private fun SymptomPanel(nav: Navigator, car: Car) {
    var cat by remember { mutableStateOf<SCategory?>(null) }
    val answers = remember { mutableStateMapOf<String, String>() }
    var shown by remember { mutableStateOf(false) }

    Column(Modifier.padding(12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val c = cat
        if (c == null) {
            Text("どんな症状ですか？", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Symptoms.CATEGORIES.forEach { k ->
                Card(Modifier.fillMaxWidth().clickable { cat = k; answers.clear(); shown = false }) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(k.icon, fontSize = 22.sp); Spacer(Modifier.width(12.dp)); Text(k.title, fontWeight = FontWeight.Medium)
                    }
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${c.icon} ${c.title}", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { cat = null; answers.clear(); shown = false }) { Text("症状を選び直す") }
            }
            c.questions.forEach { q ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(q.text, fontWeight = FontWeight.Medium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            q.options.forEach { o ->
                                FilterChip(selected = answers[q.id] == o, onClick = {
                                    if (answers[q.id] == o) answers.remove(q.id) else answers[q.id] = o
                                    shown = false
                                }, label = { Text(o) })
                            }
                        }
                    }
                }
            }
            Button(enabled = answers.isNotEmpty(), onClick = { shown = true }, modifier = Modifier.fillMaxWidth()) { Text("診断する") }
            if (shown) {
                val results = Symptoms.diagnose(c, answers.toMap()).take(4)
                SectionTitle("考えられる原因")
                if (results.isEmpty()) {
                    InfoCard { Text("当てはまる原因が見つかりませんでした。質問の答えを変えるか、「AIアプリで相談」を使ってください。") }
                } else {
                    if (results.first().cause.level >= 3) {
                        Card(colors = CardDefaults.cardColors(containerColor = Warn.copy(alpha = 0.12f)), modifier = Modifier.fillMaxWidth()) {
                            Text("⚠ 危険な原因の可能性があります。安全な場所に止めて、無理に走らないでください。", modifier = Modifier.padding(10.dp), fontWeight = FontWeight.Bold, color = Warn)
                        }
                    }
                    val top = results.first().score
                    results.forEachIndexed { i, r -> CauseCard(i + 1, r, top) }
                }
                Text("※原因の順番と修理費は一般的な目安です。車種・年式・お店によって大きく変わります。", style = MaterialTheme.typography.labelSmall)
                val text = buildString {
                    append("車の症状から原因を知りたいです。\n\n")
                    append("車：${listOf(car.maker, car.model, car.year).filter { it.isNotBlank() }.joinToString(" ").ifBlank { car.displayName() }}\n")
                    Store.data.latestOdometer(car.id)?.let { append("走行距離：${fmtNum(it)} km\n") }
                    append("症状：${c.title}\n")
                    c.questions.forEach { q -> answers[q.id]?.let { append("・${q.text} → $it\n") } }
                    if (results.isNotEmpty()) append("\nアプリの目安で考えられる原因：" + results.joinToString("、") { it.cause.name } + "\n")
                }
                DiagActions(nav, car, "車の症状の相談", text, "${c.title}：" + c.questions.mapNotNull { answers[it.id] }.joinToString("・"), results.firstOrNull()?.cause?.level ?: 0)
                InfoCard {
                    Text("🔌 もっと詳しく調べるには", fontWeight = FontWeight.Bold)
                    Text("エンジン警告灯が点いているときは、OBD2アダプタで故障コードを読むと原因を絞り込めます。", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Spacer(Modifier.height(30.dp))
    }
}

@Composable
private fun CauseCard(rank: Int, r: SResult, top: Int) {
    val c = r.cause
    val col = levelColor(c.level)
    val fit = when { r.score >= top && rank == 1 -> "いちばん可能性が高い"; r.score * 2 >= top -> "可能性あり"; else -> "可能性は低め" }
    Card(colors = CardDefaults.cardColors(containerColor = col.copy(alpha = 0.07f)), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$rank. ${c.name}", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(fit, style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            }
            Text("危険度：${Symptoms.levelLabel(c.level)}", color = col, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
            Text("修理費の目安：${c.cost}", style = MaterialTheme.typography.bodySmall)
            Text(c.desc, style = MaterialTheme.typography.bodyMedium)
            if (c.checks.isNotEmpty()) {
                Text("自分で確認できること", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
                c.checks.forEach { Text("・$it", style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

/** 車の画面に出す入口。 */
@Composable
fun DiagEntry(onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { onClick() }) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("🩺", fontSize = 22.sp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("故障診断", fontWeight = FontWeight.Bold)
                Text("症状から診断／OBD2アダプタで故障コードを読む", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
