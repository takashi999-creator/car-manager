package app.carmanager

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AccidentScreen(nav: Navigator, carId: String, recId: String?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val data = Store.data
    val insurance = remember { data.recordsOf(carId, Category.INSURANCE).firstOrNull() }
    val orig = remember {
        recId?.let { data.rec(it) } ?: Rec(
            carId = carId, category = Category.ACCIDENT,
            extras = mapOf("lawyerRider" to (insurance?.x("lawyerRider")?.ifBlank { null } ?: "わからない")),
        )
    }
    var r by remember { mutableStateOf(orig) }
    var odo by remember { mutableStateOf(orig.odometer?.toString().orEmpty()) }
    var diagram by remember { mutableStateOf(Diagram.from(orig.x("diagram"))) }
    var aiBusy by remember { mutableStateOf(false) }
    val skipAutoSave = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun build(): Rec = r.copy(odometer = parseIntLoose(odo), extras = r.extras + ("diagram" to diagram.toJson()))
    fun set(k: String, v: String) { r = r.copy(extras = r.extras + (k to v)) }

    // 事故の最中は保存ボタンを押し忘れやすいので、画面を離れるときに自動保存する
    DisposableEffect(Unit) {
        onDispose { if (!skipAutoSave.get()) Store.upsertRec(build()) }
    }

    fun dial(num: String) {
        try { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$num"))) } catch (_: Exception) {}
    }

    Screen("事故の記録", onBack = { nav.back() }) { pad ->
        Column(
            Modifier.padding(pad).padding(12.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 緊急連絡
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = { dial("110") }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0)), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Phone, null, Modifier.size(18.dp)); Text(" 110 警察")
                }
                Button(onClick = { dial("119") }, colors = ButtonDefaults.buttonColors(containerColor = Warn), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Phone, null, Modifier.size(18.dp)); Text(" 119 救急")
                }
            }
            val insPhone = insurance?.x("phone").orEmpty()
            OutlinedButton(onClick = {
                if (insPhone.isNotBlank()) dial(insPhone)
                else Toast.makeText(ctx, "自動車保険の記録に「事故受付の電話番号」を登録すると、ここから電話できます", Toast.LENGTH_LONG).show()
            }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Phone, null); Text(" 保険会社に電話${insurance?.place?.let { "（$it）" } ?: ""}")
            }

            SectionTitle("まずやること")
            AccidentGuide.firstSteps.forEachIndexed { i, step ->
                val k = "chk$i"
                Row(verticalAlignment = Alignment.Top, modifier = Modifier.fillMaxWidth().clickable { set(k, (!r.flag(k)).toString()) }) {
                    Checkbox(checked = r.flag(k), onCheckedChange = { set(k, it.toString()) })
                    Text(step, modifier = Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium)
                }
            }

            SectionTitle("いつ・どこで")
            DateField("発生日時", r.date, { if (it != null) r = r.copy(date = it) }, withTime = true, clearable = false)
            Field("場所", r.place, { r = r.copy(place = it) }, placeholder = "例：○○交差点（国道1号と県道2号）")
            Field("走行距離(km)", odo, { odo = it }, number = true)
            ChoiceRow("天気・路面", listOf("晴れ", "くもり", "雨", "雪", "夜間", "路面凍結"), r.x("weather")) { set("weather", it) }
            Field("ひとことで（一覧に表示）", r.x("summary"), { set("summary", it) }, placeholder = "例：交差点で右折車と接触")

            SectionTitle("相手の情報")
            Field("相手の名前", r.x("otherName"), { set("otherName", it) })
            Field("相手の電話番号", r.x("otherPhone"), { set("otherPhone", it) })
            Field("相手の車のナンバー・車種", r.x("otherPlate"), { set("otherPlate", it) })
            Field("相手の保険会社", r.x("otherInsurer"), { set("otherInsurer", it) })
            Field("目撃者の連絡先", r.x("witness"), { set("witness", it) })

            SectionTitle("状況")
            ChoiceRow("けが人", listOf("なし", "自分", "相手", "双方", "同乗者"), r.x("injury")) { set("injury", it) }
            ChoiceRow("警察への届け出", listOf("届け出済み", "まだ"), r.x("police")) { set("police", it) }
            if (r.x("police") == "届け出済み") Field("警察署・担当者・受理番号", r.x("policeInfo"), { set("policeInfo", it) })
            ChoiceRow("ドライブレコーダー", listOf("あり（保存済み）", "あり（未保存）", "相手にあり", "なし"), r.x("dashcam")) { set("dashcam", it) }
            ChoiceRow("弁護士費用特約", listOf("あり", "なし", "わからない"), r.x("lawyerRider")) { set("lawyerRider", it) }
            SwitchRow("自分は止まっていた・過失がないと思う（もらい事故）", r.flag("zeroFault")) { set("zeroFault", it.toString()) }
            SwitchRow("相手と言い分が食い違っている", r.flag("dispute")) { set("dispute", it.toString()) }
            SwitchRow("相手が任意保険に入っていない", r.flag("otherUninsured")) { set("otherUninsured", it.toString()) }
            SwitchRow("ひき逃げ・当て逃げされた", r.flag("hitAndRun")) { set("hitAndRun", it.toString()) }
            Field("事故の様子（時系列で）", r.x("description"), { set("description", it) }, singleLine = false,
                placeholder = "例：青信号で直進中、対向の右折車が急に曲がってきて左前に衝突")
            Field("修理費・示談などのメモ", r.memo, { r = r.copy(memo = it) }, singleLine = false)
            Field("費用(円)", r.cost?.toString().orEmpty(), { r = r.copy(cost = parseIntLoose(it)) }, number = true)

            SectionTitle("現場の図")
            DiagramEditor(diagram) { diagram = it }

            SectionTitle("写真・動画")
            Text("車の損傷（自分・相手）、相手のナンバー、免許証・車検証、現場全体、信号・標識、ブレーキ痕を撮っておきましょう。", style = MaterialTheme.typography.bodySmall)
            AttachmentsEditor(r.attachments, { r = r.copy(attachments = it) })

            SectionTitle("どうしたらいい？（目安）")
            AccidentGuide.advice(build()).forEach { (text, strong) ->
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = if (strong) Warn.copy(alpha = 0.10f) else Brand.copy(alpha = 0.07f)),
                ) {
                    Text((if (strong) "⚠ " else "・") + text, modifier = Modifier.padding(10.dp), fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal)
                }
            }

            SectionTitle("AIに相談")
            Text("相談文・現場の図・写真（最大3枚）を、Claude・ChatGPT・Gemini などのAIアプリに送って相談します。APIキーや追加の料金はいりません（無料プランでも使えます）。", style = MaterialTheme.typography.bodySmall)
            Button(onClick = {
                val rec = build()
                Store.upsertRec(rec)
                val text = aiPromptText(rec, diagram)
                try {
                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                        .setPrimaryClip(ClipData.newPlainText("事故の相談", text))
                } catch (_: Exception) {}
                val photos = rec.attachments.filter { it.type == MediaType.PHOTO }.take(3)
                val extra = if (diagram.items.isNotEmpty()) listOf(Media.saveBitmapForShare(ctx, renderDiagram(diagram), "accident_diagram.png")) else emptyList()
                Toast.makeText(ctx, "相談文をコピーしました。AIアプリに文章が入っていなければ、入力欄に貼り付けてください", Toast.LENGTH_LONG).show()
                Media.share(ctx, "事故の相談", text, photos, extra)
            }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Star, null); Text(" AIアプリで相談する")
            }
            Text("①送り先にAIアプリ（Claudeなど）を選ぶ → ②送信 → ③回答をコピーして下の欄に貼り付けると、この記録に残ります。", style = MaterialTheme.typography.bodySmall)
            Field("AIの回答（貼り付けて保存）", r.x("aiAnswer"), { set("aiAnswer", it) }, singleLine = false)

            if (Store.data.settings.apiKey.isNotBlank()) {
                OutlinedButton(
                    enabled = !aiBusy,
                    onClick = {
                        val key = Store.data.settings.apiKey
                        val rec = build()
                        aiBusy = true
                        scope.launch {
                            try {
                                val images = withContext(Dispatchers.IO) {
                                    val list = mutableListOf<Bitmap>()
                                    if (diagram.items.isNotEmpty()) list.add(renderDiagram(diagram, 900))
                                    rec.attachments.filter { it.type == MediaType.PHOTO }.take(3).forEach { a ->
                                        Media.decodeSampled(Media.file(ctx, a.path), 1280)?.let { list.add(it) }
                                    }
                                    list
                                }
                                val ans = ClaudeApi.askAccident(key, Store.data.settings.aiModel, situationText(rec, diagram), images)
                                r = r.copy(extras = r.extras + ("aiAnswer" to ans))
                            } catch (e: Exception) {
                                Toast.makeText(ctx, e.message ?: "エラーが発生しました", Toast.LENGTH_LONG).show()
                            } finally {
                                aiBusy = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (aiBusy) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Text("  考え中…") }
                    else Text("APIキーで直接聞く（回答は上の欄に入ります）")
                }
            }
            Text("※ここでの案内は一般的な情報で、法的な助言ではありません。", style = MaterialTheme.typography.labelSmall)

            OutlinedButton(onClick = {
                val rec = build()
                Store.upsertRec(rec)
                val extra = if (diagram.items.isNotEmpty()) listOf(Media.saveBitmapForShare(ctx, renderDiagram(diagram), "accident_diagram.png")) else emptyList()
                Media.share(ctx, "事故の記録", reportText(rec, diagram), rec.attachments, extra)
            }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Share, null); Spacer(Modifier.width(6.dp)); Text("保険会社・弁護士に送る")
            }
            Button(onClick = { Store.upsertRec(build()); skipAutoSave.set(true); nav.back() }, modifier = Modifier.fillMaxWidth()) { Text("保存して戻る") }
            if (recId != null) TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) { Text("この記録を削除", color = Warn) }
            Spacer(Modifier.height(40.dp))
        }
    }
    if (confirmDelete && recId != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("削除しますか？") },
            text = { Text("写真・動画・図もすべて削除されます。") },
            confirmButton = { TextButton(onClick = { skipAutoSave.set(true); Store.deleteRec(recId); nav.back() }) { Text("削除する", color = Warn) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("やめる") } },
        )
    }
}

private val ACC_FIELDS = listOf(
    "weather" to "天気・路面", "injury" to "けが人", "police" to "警察への届け出", "policeInfo" to "警察の情報",
    "dashcam" to "ドライブレコーダー", "lawyerRider" to "弁護士費用特約",
    "otherName" to "相手の名前", "otherPhone" to "相手の電話", "otherPlate" to "相手の車", "otherInsurer" to "相手の保険会社",
    "witness" to "目撃者", "description" to "事故の様子",
)

private fun baseText(r: Rec): String {
    val car = Store.data.car(r.carId)
    val sb = StringBuilder()
    sb.append("発生日時：${fmtDateTime(r.date)}\n")
    if (r.place.isNotBlank()) sb.append("場所：${r.place}\n")
    car?.let { sb.append("自分の車：${listOf(it.maker, it.model, it.plate).filter { s -> s.isNotBlank() }.joinToString(" ").ifBlank { it.displayName() }}\n") }
    ACC_FIELDS.forEach { (k, label) -> r.x(k).takeIf { it.isNotBlank() }?.let { sb.append("$label：$it\n") } }
    if (r.flag("zeroFault")) sb.append("自分は停止中・過失がないと考えている\n")
    if (r.flag("dispute")) sb.append("相手と言い分が食い違っている\n")
    if (r.flag("otherUninsured")) sb.append("相手は任意保険に未加入\n")
    if (r.flag("hitAndRun")) sb.append("ひき逃げ・当て逃げ\n")
    return sb.toString()
}

fun situationText(r: Rec, d: Diagram): String =
    "交通事故にあいました。以下の状況です。\n\n" + baseText(r) +
        (if (d.items.isNotEmpty()) "\n" + d.describe() + "\n（道路の図の画像が現場の図です。青=自分の車、赤=相手の車、点線の矢印=進行方向）\n" else "") +
        "\nどうしたらよいか教えてください。"

fun aiPromptText(r: Rec, d: Diagram): String = ClaudeApi.SYSTEM + "\n\n---\n\n" + situationText(r, d)

fun reportText(r: Rec, d: Diagram): String =
    "【交通事故の記録】\n" + baseText(r) + (if (r.memo.isNotBlank()) "メモ：${r.memo}\n" else "") +
        (if (d.items.isNotEmpty()) "\n現場の図を添付します（青=自分の車、赤=相手の車、矢印=進行方向）。\n" else "") +
        (if (r.attachments.isNotEmpty()) "写真・動画 ${r.attachments.size}件を添付します。\n" else "")
