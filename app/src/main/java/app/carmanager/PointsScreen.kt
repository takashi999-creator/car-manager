package app.carmanager

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.widget.Toast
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import java.io.File

@SuppressLint("MissingPermission")
private fun lastLocation(ctx: Context): Location? {
    if (!DriveService.hasPermission(ctx)) return null
    val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    return listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        .mapNotNull { try { lm.getLastKnownLocation(it) } catch (e: Exception) { null } }
        .maxByOrNull { it.time }
}

@SuppressLint("MissingPermission")
private fun currentLocation(ctx: Context, done: (Location?) -> Unit) {
    if (!DriveService.hasPermission(ctx)) { done(null); return }
    val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    if (Build.VERSION.SDK_INT >= 30 && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
        lm.getCurrentLocation(LocationManager.GPS_PROVIDER, null, ctx.mainExecutor) { done(it ?: lastLocation(ctx)) }
    } else done(lastLocation(ctx))
}

private fun kindColor(kind: String): Int = when (kind) {
    "取締り" -> 0xFFD32F2F.toInt()
    "オービス" -> 0xFF8E24AA.toInt()
    "速度が変わる" -> 0xFF1E88E5.toInt()
    "一時停止" -> 0xFFF4511E.toInt()
    "危ない所" -> 0xFFFFA000.toInt()
    else -> 0xFF546E7A.toInt()
}

/** 地図（OpenStreetMap）。長押しで登録、マーカーを押すと編集。 */
@Composable
private fun PointsMap(points: List<WatchPoint>, focus: GeoPoint?, onLongPress: (GeoPoint) -> Unit, onSelect: (WatchPoint) -> Unit) {
    val ctx = LocalContext.current
    val mapView = remember {
        Configuration.getInstance().apply {
            userAgentValue = ctx.packageName
            osmdroidBasePath = File(ctx.cacheDir, "osmdroid")
            osmdroidTileCache = File(osmdroidBasePath, "tiles")
        }
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(15.0)
            val start = focus ?: lastLocation(ctx)?.let { GeoPoint(it.latitude, it.longitude) } ?: points.firstOrNull()?.let { GeoPoint(it.lat, it.lon) } ?: GeoPoint(35.681, 139.767)
            controller.setCenter(start)
            if (DriveService.hasPermission(ctx)) {
                overlays.add(MyLocationNewOverlay(GpsMyLocationProvider(ctx), this).apply { enableMyLocation() })
            }
        }
    }
    val lastFocus = remember { arrayOfNulls<GeoPoint>(1) }
    val longPress by androidx.compose.runtime.rememberUpdatedState(onLongPress)
    val select by androidx.compose.runtime.rememberUpdatedState(onSelect)
    DisposableEffect(Unit) {
        mapView.overlays.add(0, MapEventsOverlay(object : MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean = false
            override fun longPressHelper(p: GeoPoint?): Boolean { p?.let { longPress(it) }; return true }
        }))
        mapView.onResume()
        onDispose { mapView.onPause(); mapView.onDetach() }
    }
    AndroidView(factory = { mapView }, modifier = Modifier.fillMaxWidth().height(320.dp), update = { mv ->
        mv.overlays.removeAll { it is Marker || it is Polygon }
        points.forEach { p ->
            val c = kindColor(p.kind)
            mv.overlays.add(Polygon(mv).apply {
                setPoints(Polygon.pointsAsCircle(GeoPoint(p.lat, p.lon), p.radius.toDouble()))
                fillPaint.color = (c and 0x00FFFFFF) or (if (p.enabled) 0x30000000 else 0x12000000)
                outlinePaint.color = c; outlinePaint.strokeWidth = 3f
            })
            mv.overlays.add(Marker(mv).apply {
                position = GeoPoint(p.lat, p.lon)
                title = "${p.kind}：${p.name}"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                setOnMarkerClickListener { _, _ -> select(p); true }
            })
        }
        // 選んだ場所が変わったときだけ移動する
        if (focus != null && focus != lastFocus[0]) { lastFocus[0] = focus; mv.controller.animateTo(focus) }
        mv.invalidate()
    })
}

/** 注意ポイントの一覧・地図・運転モード。 */
@Composable
fun PointsScreen(nav: Navigator) {
    val ctx = LocalContext.current
    val points = Store.data.points
    var editing by remember { mutableStateOf<WatchPoint?>(null) }
    var focus by remember { mutableStateOf<GeoPoint?>(null) }
    val running by DriveService.running
    val speed by DriveService.speedKmh
    val lastAlert by DriveService.lastAlert

    var afterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res[Manifest.permission.ACCESS_FINE_LOCATION] == true) afterPermission?.invoke()
        else Toast.makeText(ctx, "位置情報の許可（正確な位置）が必要です", Toast.LENGTH_LONG).show()
        afterPermission = null
    }
    fun withLocation(action: () -> Unit) {
        if (DriveService.hasPermission(ctx)) action()
        else { afterPermission = action; perm.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
    }

    Screen("注意ポイント・運転モード", onBack = { nav.back() }) { pad ->
        LazyColumn(Modifier.padding(pad).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Spacer(Modifier.height(4.dp))
                Card(colors = CardDefaults.cardColors(containerColor = if (running) Ok.copy(alpha = 0.12f) else Brand.copy(alpha = 0.06f)), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(if (running) "🚗 運転モード中" else "運転モード", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                Text(
                                    if (running) "登録したポイントに近づくと、音声でお知らせします。画面を消しても動きます。"
                                    else "出発前にオンにしておくと、登録したポイントに近づいたとき音声でお知らせします。",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            if (running && speed != null) Text("${speed}\nkm/h", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Brand)
                        }
                        lastAlert?.let { if (running) Text("最後のお知らせ：$it", style = MaterialTheme.typography.bodySmall) }
                        if (running) {
                            Button(onClick = { DriveService.stop(ctx) }, colors = ButtonDefaults.buttonColors(containerColor = Warn), modifier = Modifier.fillMaxWidth()) { Text("運転モードを終わる") }
                        } else {
                            Button(onClick = {
                                if (points.none { it.enabled }) Toast.makeText(ctx, "先に注意ポイントを登録してください", Toast.LENGTH_SHORT).show()
                                else withLocation { DriveService.start(ctx) }
                            }, modifier = Modifier.fillMaxWidth()) { Text("運転モードを始める") }
                        }
                        Text("※運転中はスマホを操作しないでください。お知らせは音声だけで分かるようにしています。", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            item {
                PointsMap(points, focus, onLongPress = { g ->
                    editing = WatchPoint(name = "", lat = g.latitude, lon = g.longitude)
                }, onSelect = { editing = it })
                Text("地図を長押しすると、その場所を登録できます。　© OpenStreetMap contributors", style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    OutlinedButton(onClick = {
                        withLocation {
                            currentLocation(ctx) { loc ->
                                if (loc == null) Toast.makeText(ctx, "現在地がわかりませんでした。屋外で少し待ってからもう一度", Toast.LENGTH_LONG).show()
                                else { focus = GeoPoint(loc.latitude, loc.longitude); editing = WatchPoint(lat = loc.latitude, lon = loc.longitude) }
                            }
                        }
                    }) { Text("📍 今いる場所を登録") }
                    OutlinedButton(onClick = { withLocation { lastLocation(ctx)?.let { focus = GeoPoint(it.latitude, it.longitude) } } }) { Text("現在地へ") }
                }
            }
            item { SectionTitle("登録したポイント（${points.size}か所）") }
            if (points.isEmpty()) item {
                InfoCard {
                    Text("まだ登録がありません", fontWeight = FontWeight.Bold)
                    Text("よく取締りをしている場所、制限速度が変わる所、見通しの悪い交差点などを登録しておくと、運転モードで近づいたときに知らせます。PC版の地図からも登録できます。", style = MaterialTheme.typography.bodySmall)
                }
            }
            items(points.sortedBy { it.name }, key = { it.id }) { p ->
                Card(Modifier.fillMaxWidth().clickable { focus = GeoPoint(p.lat, p.lon); editing = p }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text("●", color = Color(kindColor(p.kind)), fontSize = 20.sp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${p.kind}：${p.name.ifBlank { "（名前なし）" }}", fontWeight = FontWeight.Bold)
                            Text(
                                listOfNotNull(p.speedLimit?.let { "制限 ${it}km/h" }, "${p.radius}m手前で通知", p.memo.ifBlank { null }).joinToString("　"),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Switch(checked = p.enabled, onCheckedChange = { Store.upsertPoint(p.copy(enabled = it)) })
                    }
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }

    editing?.let { p -> PointDialog(p, onDismiss = { editing = null }) }
}

@Composable
private fun PointDialog(orig: WatchPoint, onDismiss: () -> Unit) {
    var p by remember(orig.id) { mutableStateOf(orig) }
    var limit by remember(orig.id) { mutableStateOf(orig.speedLimit?.toString().orEmpty()) }
    val isNew = Store.data.points.none { it.id == orig.id }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "注意ポイントを登録" else "注意ポイントを編集") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("名前", p.name, { p = p.copy(name = it) }, placeholder = "例：○○交差点の先、△△バイパス下り")
                Text("種類", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WatchPoint.KINDS.forEach { k -> FilterChip(selected = p.kind == k, onClick = { p = p.copy(kind = k) }, label = { Text(k) }) }
                }
                Field("制限速度（km/h・わかれば）", limit, { limit = it }, number = true)
                Text("何m手前で知らせるか", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(100, 200, 300, 500, 800, 1000).forEach { r -> FilterChip(selected = p.radius == r, onClick = { p = p.copy(radius = r) }, label = { Text("${r}m") }) }
                }
                Text("一般道は200〜300m、高速道路は800〜1000mがおすすめです。", style = MaterialTheme.typography.bodySmall)
                Field("メモ", p.memo, { p = p.copy(memo = it) }, singleLine = false, placeholder = "例：朝の通勤時間によくやっている")
                SwitchRow("お知らせする", p.enabled) { p = p.copy(enabled = it) }
                Text("位置：%.5f, %.5f".format(p.lat, p.lon), style = MaterialTheme.typography.labelSmall)
            }
        },
        confirmButton = {
            TextButton(onClick = { Store.upsertPoint(p.copy(speedLimit = parseIntLoose(limit))); onDismiss() }) { Text("保存") }
        },
        dismissButton = {
            Row {
                if (!isNew) TextButton(onClick = { Store.deletePoint(orig.id); onDismiss() }) { Text("削除", color = Warn) }
                TextButton(onClick = onDismiss) { Text("やめる") }
            }
        },
    )
}

/** ホームに出す入口。 */
@Composable
fun PointsEntry(onClick: () -> Unit) {
    val running by DriveService.running
    val n = Store.data.points.count { it.enabled }
    Card(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onClick() },
        colors = CardDefaults.cardColors(containerColor = if (running) Ok.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("🚓", fontSize = 22.sp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (running) "運転モード中" else "注意ポイント・運転モード", fontWeight = FontWeight.Bold)
                Text(if (n == 0) "取締り・速度が変わる所などを登録して、近づいたら音声で知らせる" else "${n}か所を登録中", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
