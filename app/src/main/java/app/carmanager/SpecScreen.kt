package app.carmanager

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 車両情報の項目：キー・名前・入力例。 */
data class SpecField(val key: String, val label: String, val hint: String = "")

data class SpecGroup(val title: String, val icon: String, val fields: List<SpecField>)

object Specs {
    val GROUPS = listOf(
        SpecGroup(
            "ホイール・タイヤ", "🛞", listOf(
                SpecField("pcd", "PCD・穴数", "例：100mm・4穴"),
                SpecField("hub", "ハブ径", "例：56mm"),
                SpecField("nut", "ナット・ボルト", "例：M12×P1.5 / 19HEX / 60°テーパー"),
                SpecField("torque", "締め付けトルク", "例：108N·m"),
                SpecField("wheel", "純正ホイール", "例：14×4.5J +40 / 15×4.5J +45"),
                SpecField("tire", "タイヤサイズ", "例：165/55R15 75V"),
                SpecField("tireRear", "タイヤサイズ（後ろが違う場合）"),
                SpecField("pressure", "空気圧（前／後）", "例：240kPa／230kPa"),
                SpecField("winter", "スタッドレス・冬用", "例：155/65R14 ホイール付き 物置に保管"),
            )
        ),
        SpecGroup(
            "バッテリー・電装", "🔋", listOf(
                SpecField("battery", "バッテリー", "例：44B19L（アイドリングストップ車は M-42 など）"),
                SpecField("headlight", "ヘッドライト", "例：H4 / LED（交換不可）"),
                SpecField("fog", "フォグランプ", "例：H16"),
                SpecField("bulbs", "その他の電球", "例：ポジション T10、ウインカー T20"),
                SpecField("keyBattery", "キーの電池", "例：CR2032"),
                SpecField("fuse", "ヒューズ", "例：平型ミニ"),
            )
        ),
        SpecGroup(
            "オイル・液体", "🛢", listOf(
                SpecField("engineOil", "エンジンオイル（粘度・規格）", "例：0W-20 SP"),
                SpecField("engineOilBrand", "エンジンオイル（銘柄）", "例：ホンダ ウルトラGREEN"),
                SpecField("engineOilQty", "オイル量", "例：交換時3.2L／フィルター同時3.4L"),
                SpecField("oilFilter", "オイルフィルター（エレメント）", "例：15400-RTA-003"),
                SpecField("atf", "AT・CVTフルード（銘柄・量）", "例：ホンダ HMMF 交換時3.5L"),
                SpecField("diff", "デフオイル（銘柄・量）", "例：75W-90 GL-5"),
                SpecField("transfer", "トランスファーオイル（4WD）"),
                SpecField("brakeFluid", "ブレーキフルード", "例：DOT4"),
                SpecField("coolant", "冷却水（LLC）", "例：ホンダ純正 タイプ2（青）"),
                SpecField("washer", "ウォッシャー液"),
            )
        ),
        SpecGroup(
            "消耗品・部品", "🔧", listOf(
                SpecField("wiperDriver", "ワイパー（運転席）", "例：650mm U字フック"),
                SpecField("wiperPassenger", "ワイパー（助手席）", "例：350mm"),
                SpecField("wiperRear", "ワイパー（リア）", "例：300mm 専用品"),
                SpecField("airFilter", "エアクリーナー品番"),
                SpecField("acFilter", "エアコンフィルター品番", "例：80292-T5A-J01"),
                SpecField("plug", "スパークプラグ", "例：NGK DILKAR7G11GS"),
                SpecField("padFront", "ブレーキパッド（前）"),
                SpecField("padRear", "ブレーキパッド・シュー（後）"),
                SpecField("belt", "ベルト類"),
            )
        ),
        SpecGroup(
            "その他", "📝", listOf(
                SpecField("fuelTank", "燃料タンク容量・油種", "例：40L レギュラー"),
                SpecField("fuelSide", "給油口の位置", "例：左側"),
                SpecField("dimensions", "全長・全幅・全高", "例：3995×1695×1515mm"),
                SpecField("color", "カラーの補足（ツートン・内装色など）", "例：ルーフ ブラック、内装 ベージュ"),
                SpecField("grade", "グレード・型式", "例：e:HEV HOME / 6AA-GR3"),
                SpecField("jack", "ジャッキアップポイント・工具の場所"),
            )
        ),
    )

    val ALL: List<SpecField> = GROUPS.flatMap { it.fields }

    fun filledCount(car: Car) = car.specs.count { it.value.isNotBlank() } + car.customSpecs.count { it.second.isNotBlank() }

    fun asText(car: Car): String = buildString {
        append("【車両情報】${car.displayName()}\n")
        GROUPS.forEach { g ->
            val items = g.fields.filter { !car.specs[it.key].isNullOrBlank() }
            if (items.isNotEmpty()) {
                append("\n■ ${g.title}\n")
                items.forEach { append("${it.label}：${car.specs[it.key]}\n") }
            }
        }
        val custom = car.customSpecs.filter { it.first.isNotBlank() || it.second.isNotBlank() }
        if (custom.isNotEmpty()) {
            append("\n■ メモ\n")
            custom.forEach { (l, v) -> append("$l：$v\n") }
        }
    }
}

/** 車両情報（スペックメモ）：表示と手入力。 */
@Composable
fun SpecScreen(nav: Navigator, carId: String) {
    val ctx = LocalContext.current
    val car = Store.data.car(carId)
    if (car == null) { LaunchedEffect(Unit) { nav.back() }; return }
    var editing by remember { mutableStateOf(Specs.filledCount(car) == 0) }

    Screen(
        "車両情報（${car.displayName()}）", onBack = { nav.back() },
        actions = {
            if (!editing) {
                IconButton(onClick = { Media.share(ctx, "車両情報", Specs.asText(car), emptyList()) }) { Icon(Icons.Default.Share, "共有") }
                IconButton(onClick = { editing = true }) { Icon(Icons.Default.Edit, "編集") }
            }
        },
    ) { pad ->
        if (editing) SpecEditor(car, Modifier.padding(pad)) { editing = false }
        else SpecView(car, Modifier.padding(pad)) { editing = true }
    }
}

@Composable
private fun SpecView(car: Car, modifier: Modifier, onEdit: () -> Unit) {
    Column(modifier.padding(12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Specs.GROUPS.forEach { g ->
                    val items = g.fields.filter { !car.specs[it.key].isNullOrBlank() }
                    if (items.isNotEmpty()) {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text("${g.icon} ${g.title}", fontWeight = FontWeight.Bold, color = Brand, fontSize = 16.sp)
                                items.forEachIndexed { i, f ->
                                    if (i > 0) HorizontalDivider(Modifier.padding(vertical = 5.dp)) else Spacer(Modifier.height(6.dp))
                                    Text(f.label, style = MaterialTheme.typography.labelMedium, color = Color.Gray)
                                    Text(car.specs[f.key].orEmpty(), fontSize = 18.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                    }
                }
                val custom = car.customSpecs.filter { it.first.isNotBlank() || it.second.isNotBlank() }
                if (custom.isNotEmpty()) {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text("📝 自分で追加した項目", fontWeight = FontWeight.Bold, color = Brand, fontSize = 16.sp)
                            custom.forEachIndexed { i, (l, v) ->
                                if (i > 0) HorizontalDivider(Modifier.padding(vertical = 5.dp)) else Spacer(Modifier.height(6.dp))
                                Text(l, style = MaterialTheme.typography.labelMedium, color = Color.Gray)
                                Text(v, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
        if (Specs.filledCount(car) == 0) InfoCard { Text("まだ何も入っていません。右上の鉛筆ボタンから入力してください。") }
        Text("文字を長押しするとコピーできます（お店で品番を伝えるときなどに）。", style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = onEdit, modifier = Modifier.fillMaxWidth()) { Text("編集する") }
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun SpecEditor(car: Car, modifier: Modifier, onDone: () -> Unit) {
    val values = remember { mutableStateMapOf<String, String>().apply { putAll(car.specs) } }
    val custom = remember { mutableStateListOf<Pair<String, String>>().apply { addAll(car.customSpecs) } }
    // 最初は入力済みのグループだけ開く（何もなければ全部開く）
    val open = remember {
        mutableStateMapOf<String, Boolean>().apply {
            val empty = car.specs.values.all { it.isBlank() }
            Specs.GROUPS.forEach { g -> put(g.title, empty || g.fields.any { !car.specs[it.key].isNullOrBlank() } || g == Specs.GROUPS.first()) }
        }
    }
    fun save() {
        Store.data.car(car.id)?.let { c ->
            Store.upsertCar(c.copy(
                specs = values.filterValues { it.isNotBlank() }.mapValues { it.value.trim() },
                customSpecs = custom.filter { it.first.isNotBlank() || it.second.isNotBlank() }.map { it.first.trim() to it.second.trim() },
            ))
        }
        onDone()
    }
    Column(modifier.padding(12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("わかる項目だけ入れてください。空欄の項目は表示されません。", style = MaterialTheme.typography.bodySmall)
        Specs.GROUPS.forEach { g ->
            val isOpen = open[g.title] == true
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth().clickable { open[g.title] = !isOpen }, verticalAlignment = Alignment.CenterVertically) {
                        Text("${g.icon} ${g.title}", fontWeight = FontWeight.Bold, color = Brand, modifier = Modifier.weight(1f))
                        val n = g.fields.count { !values[it.key].isNullOrBlank() }
                        Text((if (n > 0) "${n}件　" else "") + if (isOpen) "▲" else "▼", color = Color.Gray)
                    }
                    if (isOpen) g.fields.forEach { f ->
                        Field(f.label, values[f.key].orEmpty(), { values[f.key] = it }, placeholder = f.hint)
                    }
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("📝 自分で追加する項目", fontWeight = FontWeight.Bold, color = Brand)
                custom.forEachIndexed { i, (l, v) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Field("項目名", l, { custom[i] = it to custom[i].second }, placeholder = "例：ドラレコのSDカード")
                            Field("内容", v, { custom[i] = custom[i].first to it }, placeholder = "例：microSD 64GB")
                        }
                        IconButton(onClick = { custom.removeAt(i) }) { Icon(Icons.Default.Delete, "削除", tint = Color.Gray) }
                    }
                    if (i < custom.lastIndex) HorizontalDivider()
                }
                OutlinedButton(onClick = { custom.add("" to "") }) { Text("＋項目を追加") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { save() }, modifier = Modifier.weight(1f)) { Text("保存") }
            if (Specs.filledCount(car) > 0) OutlinedButton(onClick = onDone, modifier = Modifier.weight(1f)) { Text("やめる") }
        }
        Spacer(Modifier.height(40.dp))
    }
}

/** 車の画面に出す入口。入っている主な項目をその場で見せる。 */
@Composable
fun SpecEntry(car: Car, onClick: () -> Unit) {
    val keys = listOf("pcd", "hub", "wheel", "tire", "battery", "engineOil", "wiperDriver", "wiperPassenger")
    val shown = keys.mapNotNull { k -> car.specs[k]?.takeIf { it.isNotBlank() }?.let { v -> Specs.ALL.first { it.key == k }.label to v } }
    Card(Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable { onClick() }) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("🔧", fontSize = 22.sp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("車両情報（タイヤ・オイル・部品など）", fontWeight = FontWeight.Bold)
                    val n = Specs.filledCount(car)
                    Text(if (n == 0) "適合ホイール・バッテリー・オイル・ワイパーなどをメモできます" else "${n}項目　押すと全部表示", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (shown.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                shown.forEach { (l, v) ->
                    Row(Modifier.padding(vertical = 1.dp)) {
                        Text(l, style = MaterialTheme.typography.bodySmall, color = Color.Gray, modifier = Modifier.width(120.dp))
                        Text(v, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}
