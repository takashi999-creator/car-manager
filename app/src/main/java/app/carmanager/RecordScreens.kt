package app.carmanager

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.FilterChip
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BeachAccess
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

fun categoryIcon(c: Category): ImageVector = when (c) {
    Category.OIL -> Icons.Default.Opacity
    Category.CVT -> Icons.Default.Settings
    Category.AIR_FILTER -> Icons.Default.Cloud
    Category.AC_FILTER -> Icons.Default.AcUnit
    Category.WIPER -> Icons.Default.BeachAccess
    Category.INSPECTION -> Icons.Default.Event
    Category.INSURANCE -> Icons.Default.Security
    Category.ETC -> Icons.Default.Memory
    Category.ETC_CARD -> Icons.Default.CreditCard
    Category.MOD -> Icons.Default.Extension
    Category.RESERVATION -> Icons.Default.EventAvailable
    Category.REPAIR -> Icons.Default.Build
    Category.BREAKDOWN -> Icons.Default.ReportProblem
    Category.ACCIDENT -> Icons.Default.Warning
    Category.FUEL -> Icons.Default.LocalGasStation
    Category.ODO -> Icons.Default.Speed
}

// ---------- 種類ごとの入力項目 ----------

sealed class XF(val key: String, val label: String) {
    class Txt(key: String, label: String, val placeholder: String = "", val multi: Boolean = false) : XF(key, label)
    class Num(key: String, label: String) : XF(key, label)
    class Bool(key: String, label: String) : XF(key, label)
    class Choice(key: String, label: String, val options: List<String>) : XF(key, label)
}

fun extraFields(c: Category): List<XF> = when (c) {
    Category.OIL -> listOf(
        XF.Bool("element", "オイルエレメント（フィルター）も交換した"),
        XF.Txt("oilType", "オイルの種類・粘度", "例：0W-20 部分合成"),
        XF.Num("amount", "量(L)"),
    )
    Category.CVT -> listOf(
        XF.Choice("fluidKind", "種類", listOf("CVTフルード", "ATフルード", "DCTオイル")),
        XF.Choice("method", "交換方法", listOf("ドレン交換（抜き替え）", "圧送交換", "わからない")),
        XF.Txt("fluidType", "銘柄", ""),
        XF.Bool("strainer", "ストレーナー（フィルター）も交換した"),
    )
    Category.AIR_FILTER -> listOf(XF.Txt("part", "品番・メーカー"))
    Category.AC_FILTER -> listOf(
        XF.Choice("type", "タイプ", listOf("標準", "活性炭（脱臭）", "高機能（抗菌・PM2.5）")),
        XF.Txt("part", "品番・メーカー"),
    )
    Category.WIPER -> listOf(
        XF.Choice("position", "交換した場所", listOf("フロント運転席", "フロント助手席", "フロント両方", "リア", "前後すべて")),
        XF.Choice("kind", "交換したもの", listOf("ブレードごと", "替えゴムのみ")),
        XF.Txt("part", "品番・サイズ", "例：650mm / 350mm"),
    )
    Category.INSPECTION -> listOf(
        XF.Choice("kind", "種類", listOf("車検", "12ヶ月点検", "6ヶ月点検", "その他の点検")),
        XF.Txt("items", "主な交換・整備内容", "", multi = true),
    )
    Category.INSURANCE -> listOf(
        XF.Txt("policyNo", "証券番号"),
        XF.Txt("phone", "事故受付の電話番号", "例：0120-XXX-XXX"),
        XF.Txt("roadPhone", "ロードサービスの電話番号", "故障時の画面から電話できます"),
        XF.Choice("lawyerRider", "弁護士費用特約", listOf("あり", "なし", "わからない")),
        XF.Choice("vehicle", "車両保険", listOf("一般型", "エコノミー型", "なし")),
        XF.Txt("plan", "補償内容メモ", "対人・対物無制限 など", multi = true),
        XF.Num("contractOdo", "契約時の走行距離(km)"),
        XF.Num("limitKm", "契約の走行距離(km)（例：年間5,000km）"),
    )
    Category.RESERVATION -> listOf(
        XF.Txt("content", "予約内容", "例：異音の点検、タイヤ交換"),
        XF.Txt("phone", "お店の電話番号"),
        XF.Bool("done", "完了した"),
    )
    Category.REPAIR -> listOf(
        XF.Txt("content", "修理内容", "", multi = true),
        XF.Txt("warranty", "保証", "例：部品6ヶ月保証"),
    )
    Category.BREAKDOWN -> listOf(
        XF.Txt("symptom", "症状", "例：エンジンをかけるとキュルキュル音がする", multi = true),
        XF.Choice("when", "いつ起きるか", listOf("エンジン始動時", "走行中", "加速時", "ブレーキ時", "曲がるとき", "停車中", "エアコン使用時", "常に")),
        XF.Choice("freq", "頻度", listOf("毎回", "ときどき", "一度だけ")),
        XF.Choice("lampColor", "警告灯の色", listOf("赤", "黄・オレンジ", "緑・青", "点灯なし")),
        XF.Txt("lamp", "点灯した警告灯", "例：エンジンマーク（黄色）"),
        XF.Choice("drivable", "走れる？", listOf("ふつうに走れる", "走れるが不安", "走れない・エンジンがかからない")),
        XF.Bool("smoke", "煙・焦げ臭い・ガソリン臭がする"),
        XF.Bool("brake", "ブレーキ・ハンドルがおかしい"),
        XF.Bool("overheat", "水温計が高い・オーバーヒートした"),
        XF.Bool("leak", "車の下に液体がもれている"),
        XF.Choice("status", "状態", listOf("未修理", "修理予約済み", "修理済み", "様子見")),
    )
    Category.ETC -> listOf(
        XF.Txt("mgmtNo", "車載器管理番号（19桁）", "例：12345-123456789-12345"),
        XF.Choice("etcType", "種類", listOf("ETC", "ETC2.0")),
        XF.Txt("maker", "メーカー・型番"),
        XF.Txt("serial", "シリアル番号（Serial No.）"),
        XF.Txt("modelNo", "型式登録番号"),
    )
    Category.ETC_CARD -> listOf(
        XF.Choice("kind", "カードの種類", listOf("クレジット一体型", "ETC専用カード", "ETCパーソナルカード", "法人カード")),
        XF.Txt("last4", "カード番号の下4桁（全部の番号は入れないでください）"),
        XF.Txt("holder", "名義"),
        XF.Txt("phone", "カード会社の電話番号"),
    )
    Category.FUEL -> listOf(
        XF.Num("liters", "給油量(L)"),
        XF.Num("unitPrice", "単価(円/L)"),
        XF.Bool("full", "満タンにした（燃費計算に使います）"),
        XF.Choice("fuelType", "油種", listOf("レギュラー", "ハイオク", "軽油")),
    )
    Category.ACCIDENT -> emptyList()
    Category.ODO -> emptyList()
    Category.MOD -> listOf(
        XF.Choice("modType", "種類", listOf(
            "ドラレコ", "ナビ・オーディオ", "スピーカー", "ETC・電装", "ライト・LED", "エアロ・スポイラー", "ホイール", "タイヤ",
            "マフラー", "サスペンション・車高調", "ブレーキ", "内装・シート", "フィルム・コーティング", "セキュリティ", "キャリア・ヒッチ", "その他",
        )),
        XF.Txt("item", "品名・メーカー・型番", "例：コムテック ZDR035（前後2カメラ）"),
        XF.Choice("source", "取り付け", listOf("新車時の純正オプション", "ディーラーオプション", "社外品（お店で取り付け）", "自分で取り付け")),
        XF.Choice("state", "今の状態", listOf("付いている", "取り外した", "純正に戻した")),
        XF.Choice("legal", "車検", listOf("車検対応", "要確認・非対応", "関係なし")),
        XF.Txt("warranty", "保証", "例：1年保証 〜2027/12"),
        XF.Txt("removed", "取り外した部品・保管場所", "例：純正マフラーは物置に保管"),
    )
}

fun placeLabel(c: Category) = when (c) {
    Category.INSURANCE -> "保険会社"
    Category.ETC -> "セットアップした店"
    Category.ETC_CARD -> "カード会社"
    Category.MOD -> "取り付けた店"
    Category.FUEL -> "ガソリンスタンド"
    Category.INSPECTION -> "車検・点検をしたお店"
    Category.RESERVATION, Category.REPAIR -> "整備工場・お店"
    Category.BREAKDOWN -> "発生場所"
    else -> "交換したお店"
}

fun dateLabel(c: Category) = when (c) {
    Category.INSURANCE -> "契約開始日"
    Category.ETC -> "セットアップ日"
    Category.ETC_CARD -> "発行・更新日"
    Category.MOD -> "取り付け日"
    Category.RESERVATION -> "予約日時"
    Category.BREAKDOWN -> "発生日"
    Category.FUEL -> "給油日"
    Category.INSPECTION -> "実施日"
    Category.REPAIR -> "修理日"
    else -> "交換日"
}

fun nextLabel(c: Category) = when (c) {
    Category.INSURANCE -> "満期日"
    Category.ETC_CARD -> "有効期限"
    Category.INSPECTION -> "次回の期限（車検証の有効期限など）"
    else -> "次回交換の目安日"
}

fun hasNext(c: Category) = c in listOf(Category.OIL, Category.CVT, Category.AIR_FILTER, Category.AC_FILTER, Category.WIPER, Category.INSPECTION, Category.INSURANCE, Category.ETC_CARD)
fun hasNextKm(c: Category) = c in listOf(Category.OIL, Category.CVT, Category.AIR_FILTER, Category.AC_FILTER)
fun hasMedia(c: Category) = c in listOf(Category.REPAIR, Category.BREAKDOWN, Category.RESERVATION, Category.INSPECTION, Category.INSURANCE, Category.OIL, Category.ETC, Category.MOD)

fun summary(r: Rec): String {
    val parts = mutableListOf<String>()
    extraFields(r.category).forEach { f ->
        val v = r.extras[f.key].orEmpty()
        when (f) {
            is XF.Bool -> if (v == "true") parts.add(f.label.substringBefore("（").replace("した", "").ifBlank { f.label })
            else -> if (v.isNotBlank()) parts.add(v.lineSequence().first())
        }
    }
    if (r.category == Category.FUEL && r.extras["full"] == "false") parts.add("継ぎ足し")
    return parts.joinToString("・")
}

/** 整備工場などに送る文章。 */
fun shareText(context: Context, r: Rec): String {
    val car = Store.data.car(r.carId)
    val sb = StringBuilder()
    sb.append("【${r.category.label}の相談】\n")
    if (car != null) {
        sb.append("車：${listOf(car.maker, car.model, car.year).filter { it.isNotBlank() }.joinToString(" ").ifBlank { car.displayName() }}\n")
        if (car.plate.isNotBlank()) sb.append("ナンバー：${car.plate}\n")
    }
    sb.append("${dateLabel(r.category)}：${if (r.category == Category.RESERVATION) fmtDateTime(r.date) else fmtDate(r.date)}\n")
    r.odometer?.let { sb.append("走行距離：${fmtNum(it)} km\n") }
    extraFields(r.category).forEach { f ->
        val v = r.extras[f.key].orEmpty()
        if (f is XF.Bool) { if (v == "true") sb.append("・${f.label}\n") }
        else if (v.isNotBlank()) sb.append("${f.label}：$v\n")
    }
    if (r.memo.isNotBlank()) sb.append("メモ：${r.memo}\n")
    if (r.attachments.isNotEmpty()) sb.append("\n写真・動画・録音を${r.attachments.size}件添付します。\n")
    sb.append("\nよろしくお願いいたします。")
    return sb.toString()
}

// ---------- 一覧 ----------

@Composable
fun RecListScreen(nav: Navigator, carId: String, cat: Category) {
    val data = Store.data
    val car = data.car(carId)
    val recs = data.recordsOf(carId, cat)
    fun open(id: String?) = if (cat == Category.ACCIDENT) nav.go(Nav.Accident(carId, id)) else nav.go(Nav.RecEdit(carId, cat, id))
    Screen(
        "${cat.label}${car?.let { "（${it.displayName()}）" } ?: ""}", onBack = { nav.back() },
        fab = { ExtendedFloatingActionButton(onClick = { open(null) }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("記録する") }) },
    ) { pad ->
        val econ = if (cat == Category.FUEL) fuelEconomy(recs) else emptyList()
        LazyColumn(Modifier.padding(pad).padding(horizontal = 12.dp)) {
            if (cat == Category.FUEL) item { FuelSummary(recs, econ) }
            if (cat == Category.ACCIDENT) item {
                InfoCard {
                    Text("事故にあったら", fontWeight = FontWeight.Bold, color = Warn)
                    Text("右下の「記録する」から、チェックリスト・写真・現場の図・AI相談が使えます。", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (recs.isEmpty()) item { Text("まだ記録がありません。", modifier = Modifier.padding(vertical = 16.dp)) }
            items(recs, key = { it.id }) { r ->
                val e = econ.firstOrNull { it.odometer == r.odometer && it.date == r.date }
                Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { open(r.id) }) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (cat == Category.RESERVATION) fmtDateTime(r.date) else fmtDate(r.date), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            if (e != null) Text("%.1f km/L".format(e.kmPerL), color = Ok, fontWeight = FontWeight.Bold)
                            else if (r.cost != null) Text(fmtYen(r.cost))
                        }
                        val line = listOfNotNull(r.place.ifBlank { null }, r.odometer?.let { "${fmtNum(it)}km" }).joinToString("　")
                        if (line.isNotBlank()) Text(line, style = MaterialTheme.typography.bodySmall)
                        val s = if (cat == Category.ACCIDENT) r.x("summary") else summary(r)
                        if (s.isNotBlank()) Text(s, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                        if (cat == Category.RESERVATION && r.flag("done")) Text("完了", color = Ok)
                        if (r.attachments.isNotEmpty()) Text("添付 ${r.attachments.size}件", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            item { Spacer(Modifier.height(90.dp)) }
        }
    }
}

@Composable
fun FuelSummary(recs: List<Rec>, econ: List<FuelPoint>) {
    val avg = averageEconomy(recs)
    InfoCard {
        Text("燃費（満タン法で自動計算）", fontWeight = FontWeight.Bold)
        Row {
            Column(Modifier.weight(1f)) {
                Text("平均", style = MaterialTheme.typography.labelSmall)
                Text(avg?.let { "%.1f km/L".format(it) } ?: "—", style = MaterialTheme.typography.headlineSmall, color = Ok)
            }
            Column(Modifier.weight(1f)) {
                Text("前回", style = MaterialTheme.typography.labelSmall)
                Text(econ.lastOrNull()?.let { "%.1f km/L".format(it.kmPerL) } ?: "—", style = MaterialTheme.typography.headlineSmall)
            }
        }
        val liters = recs.sumOf { it.x("liters").toDoubleOrNull() ?: 0.0 }
        Text("給油 ${recs.size}回　合計 %.1f L　${fmtYen(recs.sumOf { it.cost ?: 0 })}".format(liters), style = MaterialTheme.typography.bodySmall)
        if (econ.size >= 2) {
            Spacer(Modifier.height(8.dp))
            val pts = econ.takeLast(20)
            val mx = pts.maxOf { it.kmPerL }; val mn = pts.minOf { it.kmPerL }
            val range = (mx - mn).takeIf { it > 0.1 } ?: 1.0
            Canvas(Modifier.fillMaxWidth().height(120.dp)) {
                val stepX = size.width / (pts.size - 1)
                fun y(v: Double) = (size.height * (1 - (v - mn) / range * 0.8 - 0.1)).toFloat()
                for (i in 1 until pts.size) {
                    drawLine(Ok, Offset((i - 1) * stepX, y(pts[i - 1].kmPerL)), Offset(i * stepX, y(pts[i].kmPerL)), strokeWidth = 5f)
                }
                pts.forEachIndexed { i, p -> drawCircle(Ok, 8f, Offset(i * stepX, y(p.kmPerL))) }
            }
            Text("最近${pts.size}回の燃費の推移（%.1f〜%.1f km/L）".format(mn, mx), style = MaterialTheme.typography.labelSmall)
        } else {
            Text("満タン給油を2回以上記録すると燃費が出ます。", style = MaterialTheme.typography.bodySmall)
        }
    }
}

// ---------- 入力・編集 ----------

@Composable
fun RecEditScreen(nav: Navigator, carId: String, cat: Category, recId: String?) {
    val ctx = LocalContext.current
    val data = Store.data
    val prev = remember { data.recordsOf(carId, cat).firstOrNull { it.id != recId } }
    val orig = remember {
        recId?.let { data.rec(it) } ?: Rec(
            carId = carId, category = cat,
            place = if (cat in listOf(Category.BREAKDOWN, Category.RESERVATION)) "" else prev?.place.orEmpty(),
            extras = when (cat) {
                Category.FUEL -> mapOf("full" to "true", "fuelType" to prev?.x("fuelType").orEmpty())
                Category.INSURANCE -> (prev?.extras?.filterKeys { it in listOf("phone", "roadPhone", "lawyerRider", "vehicle", "plan", "limitKm") } ?: emptyMap()) +
                    (data.latestOdometer(carId)?.let { mapOf("contractOdo" to it.toString()) } ?: emptyMap())
                Category.ETC_CARD -> prev?.extras?.filterKeys { it in listOf("kind", "last4", "holder", "phone") } ?: emptyMap()
                else -> emptyMap()
            },
            date = if (cat == Category.RESERVATION) startOfDay(System.currentTimeMillis()) + DAY + 10 * 3600_000L else System.currentTimeMillis(),
        )
    }
    var r by remember { mutableStateOf(orig) }
    var odo by remember { mutableStateOf(orig.odometer?.toString().orEmpty()) }
    var cost by remember { mutableStateOf(orig.cost?.toString().orEmpty()) }
    var nextOdo by remember { mutableStateOf(orig.nextOdometer?.toString().orEmpty()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val latestOdo = data.latestOdometer(carId)

    fun build(): Rec {
        var c = parseIntLoose(cost)
        if (cat == Category.FUEL && c == null) {
            val l = parseDoubleLoose(r.x("liters")); val u = parseDoubleLoose(r.x("unitPrice"))
            if (l != null && u != null) c = Math.round(l * u).toInt()
        }
        // ETCカードの有効期限は「月/年」なので月末にそろえる
        val next = if (cat == Category.ETC_CARD) r.nextDate?.let { endOfMonth(it) } else r.nextDate
        // 保険は「契約時の距離＋契約距離」を超えてはいけない距離として持つ
        val nextKm = if (cat == Category.INSURANCE) {
            val s = parseIntLoose(r.x("contractOdo")); val l = parseIntLoose(r.x("limitKm"))
            if (s != null && l != null && l > 0) s + l else null
        } else parseIntLoose(nextOdo)
        return r.copy(odometer = parseIntLoose(odo), cost = c, nextOdometer = nextKm, nextDate = next)
    }

    fun save(andThen: () -> Unit = { nav.back() }) {
        val saved = build()
        Store.upsertRec(saved)
        if (cat == Category.RESERVATION) Scheduler.scheduleReservation(ctx, saved)
        andThen()
    }

    Screen(cat.label + if (recId == null) "を記録" else "", onBack = { nav.back() }) { pad ->
        Column(
            Modifier.padding(pad).padding(12.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DateField(dateLabel(cat), r.date, { if (it != null) r = r.copy(date = it) }, withTime = cat == Category.RESERVATION, clearable = false)
            if (cat == Category.ETC) {
                Text("車載器のラベル（本体の側面・裏面など）に書かれている番号です。ラベルの写真も下で保存しておくと安心です。", style = MaterialTheme.typography.bodySmall)
            }
            if (cat !in listOf(Category.INSURANCE, Category.RESERVATION, Category.ETC, Category.ETC_CARD)) {
                Field("走行距離(km)", odo, { odo = it }, number = true, placeholder = latestOdo?.let { "前回 ${fmtNum(it)}" } ?: "")
            }
            Field(placeLabel(cat), r.place, { r = r.copy(place = it) })
            extraFields(cat).forEach { f ->
                val v = r.extras[f.key].orEmpty()
                val set = { nv: String -> r = r.copy(extras = r.extras + (f.key to nv)) }
                when (f) {
                    is XF.Txt -> Field(f.label, v, set, singleLine = !f.multi, placeholder = f.placeholder)
                    is XF.Num -> Field(f.label, v, set, number = true)
                    is XF.Bool -> SwitchRow(f.label, v == "true") { set(it.toString()) }
                    is XF.Choice -> ChoiceRow(f.label, f.options, v, set)
                }
            }
            if (cat == Category.INSURANCE) {
                Text("走行距離で契約する保険なら、よくある区分から選べます", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(3000, 5000, 7000, 10000, 15000).forEach { km ->
                        FilterChip(selected = parseIntLoose(r.x("limitKm")) == km, onClick = {
                            r = r.copy(extras = r.extras + ("limitKm" to km.toString()))
                        }, label = { Text("${fmtNum(km)}km") })
                    }
                }
                val s = parseIntLoose(r.x("contractOdo")); val l = parseIntLoose(r.x("limitKm"))
                if (s != null && l != null && l > 0) {
                    InfoCard {
                        Text("超えてはいけない距離：${fmtNum(s + l)} km", fontWeight = FontWeight.Bold, color = Warn)
                        Text("契約時 ${fmtNum(s)} km ＋ 契約 ${fmtNum(l)} km。メーターがこの数字に近づくとお知らせします。", style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    Text("契約時の走行距離は、保険証券や申込時の記録（またはその日のメーター）を入れてください。", style = MaterialTheme.typography.bodySmall)
                }
            }
            Field(
                when (cat) { Category.ETC_CARD -> "年会費(円)"; Category.ETC -> "購入・セットアップ費用(円)"; Category.MOD -> "部品代＋工賃(円)"; Category.INSURANCE -> "保険料(円/年)"; Category.FUEL -> "金額(円)（空欄なら自動計算）"; Category.RESERVATION -> "見積もり(円)"; else -> "費用(円)" },
                cost, { cost = it }, number = true,
            )
            if (hasNext(cat)) {
                SectionTitle("次回のお知らせ")
                DateField(nextLabel(cat), r.nextDate, { r = r.copy(nextDate = it) })
                if (hasNextKm(cat)) Field("次回交換の目安距離(km)", nextOdo, { nextOdo = it }, number = true)
                if (cat != Category.ETC_CARD) OutlinedButton(onClick = {
                    val months = when (cat) {
                        Category.INSPECTION -> when (r.x("kind")) { "車検" -> 24; "6ヶ月点検" -> 6; else -> 12 }
                        else -> cat.defaultMonths
                    }
                    if (months > 0) r = r.copy(nextDate = addMonths(r.date, months))
                    val o = parseIntLoose(odo)
                    if (cat.defaultKm > 0 && o != null) nextOdo = (o + cat.defaultKm).toString()
                }) { Text("一般的な目安で入力") }
                Text(
                    when (cat) {
                        Category.OIL -> "目安：半年または5,000kmごと（車種・乗り方で変わります。取扱説明書を確認してください）"
                        Category.CVT -> "目安：40,000km前後（メーカーにより「無交換」の場合もあります）"
                        Category.INSPECTION -> "車検は新車から3年、その後2年ごと。正確な期限は車検証の「有効期間の満了する日」を入れてください"
                        Category.INSURANCE -> "満期の30日前・7日前などにお知らせします"
                        Category.ETC_CARD -> "カード表面の有効期限（月/年）の月を選んでください（月末に自動でそろえます）。更新カードはふつう期限の1か月ほど前に届くので、届いたら車載器のカードを差し替えましょう。30日前・7日前などにお知らせします"
                        else -> "期限の30日前・7日前・前日・当日にお知らせします（設定で変更可）"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Field("メモ", r.memo, { r = r.copy(memo = it) }, singleLine = false)
            if (hasMedia(cat)) {
                AttachmentsEditor(
                    r.attachments, { r = r.copy(attachments = it) },
                    title = when (cat) {
                        Category.BREAKDOWN -> "症状を記録（動画・異音の録音が整備工場に伝わりやすいです）"
                        Category.ETC -> "車載器ラベルの写真（管理番号が読めるように撮影）"
                        Category.MOD -> "取り付けたパーツ・説明書・保証書の写真"
                        else -> "写真・動画・録音"
                    },
                )
            }
            if (cat == Category.BREAKDOWN) {
                OutlinedButton(onClick = { nav.go(Nav.Diag(carId)) }, modifier = Modifier.fillMaxWidth()) {
                    Text("🩺 故障診断を開く（症状から診断・OBD2で故障コードを読む）")
                }
                BreakdownHelp(carId, r, ::build) { ans -> r = r.copy(extras = r.extras + ("aiAnswer" to ans)) }
            }
            Button(onClick = { save() }, modifier = Modifier.fillMaxWidth()) { Text("保存") }
            if (cat in listOf(Category.BREAKDOWN, Category.REPAIR, Category.RESERVATION)) {
                OutlinedButton(onClick = {
                    val saved = build()
                    Store.upsertRec(saved)
                    Media.share(ctx, "${cat.label}の相談", shareText(ctx, saved), saved.attachments)
                }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Share, null); Spacer(Modifier.width(6.dp)); Text("整備工場に送る（メール・LINEなど）")
                }
            }
            if (cat == Category.RESERVATION && recId != null && !r.flag("done")) {
                OutlinedButton(onClick = {
                    r = r.copy(extras = r.extras + ("done" to "true"))
                    save {
                        val repair = Rec(
                            carId = carId, category = Category.REPAIR, date = r.date, place = r.place,
                            extras = mapOf("content" to r.x("content")), odometer = parseIntLoose(odo),
                        )
                        Store.upsertRec(repair)
                        nav.replace(Nav.RecEdit(carId, Category.REPAIR, repair.id))
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("完了にして修理履歴に記録する") }
            }
            if (cat == Category.BREAKDOWN && recId != null) {
                OutlinedButton(onClick = {
                    save {
                        val resv = Rec(
                            carId = carId, category = Category.RESERVATION,
                            date = startOfDay(System.currentTimeMillis()) + DAY + 10 * 3600_000L,
                            extras = mapOf("content" to "故障の点検：" + r.x("symptom").lineSequence().firstOrNull().orEmpty()),
                        )
                        Store.upsertRec(resv)
                        nav.replace(Nav.RecEdit(carId, Category.RESERVATION, resv.id))
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("修理を予約する") }
            }
            if (recId != null) TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) { Text("この記録を削除", color = Warn) }
            Spacer(Modifier.height(40.dp))
        }
    }
    if (confirmDelete && recId != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("削除しますか？") },
            text = { Text("添付した写真・動画・録音も削除されます。") },
            confirmButton = { TextButton(onClick = { Store.deleteRec(recId); nav.back() }) { Text("削除する", color = Warn) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("やめる") } },
        )
    }
}
