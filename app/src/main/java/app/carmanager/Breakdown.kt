package app.carmanager

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 故障時の基本ガイド（AIなしでも常に表示）。 */
object BreakdownGuide {
    const val SYSTEM = """あなたは自動車の整備に詳しいアシスタントです。
ユーザーは車の不調で困っています。やさしい日本語で、次の順に簡潔に答えてください。
1. 安全の判断：このまま走ってよいか、すぐ止めるべきか、ロードサービスを呼ぶべきか
2. 考えられる原因（可能性が高い順に3つ程度。それぞれ理由も）
3. 自分でできる確認（危険のない範囲で）
4. 整備工場に伝えるとよいこと
5. 修理費のおおまかな目安（幅をもって、あくまで目安と明記）
最後に「実際の診断は整備工場で受けてください」と添えてください。"""

    fun advice(r: Rec): List<Pair<String, Boolean>> {
        val out = mutableListOf<Pair<String, Boolean>>()
        if (r.flag("smoke")) out.add("安全な場所に止めてエンジンを切り、車から離れてください。火が見えたらすぐ119番へ" to true)
        if (r.flag("brake")) out.add("ブレーキ・ハンドルの異常は重大事故につながります。運転をやめて、ロードサービスを呼んでください" to true)
        if (r.flag("overheat")) out.add("安全な場所に止め、水温計が下がるまで走らないでください。ラジエーターキャップは熱いうちに絶対に開けないこと（やけどの危険）。ロードサービスに相談を" to true)
        when (r.x("lampColor")) {
            "赤" -> out.add("赤い警告灯は「すぐ止まるべき」異常のサインです。安全な場所に止め、取扱説明書で警告灯の意味を確認し、ロードサービスか整備工場へ連絡してください" to true)
            "黄・オレンジ" -> out.add("黄色・オレンジの警告灯は「早めの点検」のサインです。走れても、近いうちに整備工場で見てもらいましょう" to false)
        }
        if (r.x("drivable") == "走れない・エンジンがかからない") out.add("無理に動かさず、ハザードランプを点けて安全な場所で待ちましょう。ロードサービス（保険付帯・JAFなど）を呼んでください" to true)
        if (r.flag("leak")) out.add("もれている液の色を写真に撮っておきましょう。色の目安：赤＝ATF・CVTフルード、緑・ピンク＝冷却水、茶・黒＝エンジンオイル。透明で無臭の水はエアコンの水で正常なこともあります" to false)
        out.add("動画や異音の録音を残すと、整備工場に伝わりやすく、原因が早く見つかります" to false)
        out.add("ロードサービスは自動車保険に無料で付いていることが多いです。保険の記録に電話番号を入れておくと、ここから電話できます" to false)
        return out
    }

    fun situationText(data: AppData, r: Rec): String {
        val car = data.car(r.carId)
        val sb = StringBuilder("車の調子が悪いです。次の状況から、どうしたらよいか教えてください。\n\n")
        car?.let {
            val name = listOf(it.maker, it.model, it.year).filter { s -> s.isNotBlank() }.joinToString(" ")
            if (name.isNotBlank()) sb.append("車：$name\n")
        }
        (r.odometer ?: data.latestOdometer(r.carId))?.let { sb.append("走行距離：${fmtNum(it)} km\n") }
        sb.append("発生日：${fmtDate(r.date)}\n")
        extraFields(Category.BREAKDOWN).forEach { f ->
            val v = r.x(f.key)
            if (f is XF.Bool) { if (v == "true") sb.append("・${f.label}\n") }
            else if (v.isNotBlank() && f.key != "status") sb.append("${f.label}：$v\n")
        }
        if (r.memo.isNotBlank()) sb.append("メモ：${r.memo}\n")
        // 最近の整備（原因の手がかり）
        val hist = listOf(Category.OIL, Category.CVT, Category.AIR_FILTER, Category.INSPECTION, Category.REPAIR).mapNotNull { c ->
            data.recordsOf(r.carId, c).firstOrNull()?.let { last ->
                "${c.label}：${fmtDate(last.date)}${last.odometer?.let { " / ${fmtNum(it)}km" } ?: ""}${if (c == Category.REPAIR) "（${last.x("content").lineSequence().firstOrNull().orEmpty()}）" else ""}"
            }
        }
        if (hist.isNotEmpty()) sb.append("\n最近の整備：\n").append(hist.joinToString("\n")).append("\n")
        val v = r.attachments.count { it.type != MediaType.PHOTO }
        if (v > 0) sb.append("\n（動画・録音が${v}件あります）\n")
        return sb.toString()
    }
}

fun dial(context: Context, number: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))))
    } catch (_: Exception) {
    }
}

/** 相談文をクリップボードにコピーし、写真と一緒にAIアプリへ共有する。 */
fun shareToAiApp(context: Context, subject: String, text: String, photos: List<Attachment>, extra: List<java.io.File> = emptyList()) {
    try {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(subject, text))
    } catch (_: Exception) {
    }
    Toast.makeText(context, "相談文をコピーしました。AIアプリに文章が入っていなければ、入力欄に貼り付けてください", Toast.LENGTH_LONG).show()
    Media.share(context, subject, text, photos, extra)
}

/** 故障の記録画面に出す「どうしたらいい？」とAI相談。 */
@Composable
fun BreakdownHelp(carId: String, r: Rec, build: () -> Rec, onAnswer: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val insurance = Store.data.recordsOf(carId, Category.INSURANCE).firstOrNull()
    val roadPhone = insurance?.x("roadPhone")?.ifBlank { null } ?: insurance?.x("phone")?.ifBlank { null }

    SectionTitle("どうしたらいい？（目安）")
    BreakdownGuide.advice(r).forEach { (text, strong) ->
        Card(
            Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = if (strong) Warn.copy(alpha = 0.10f) else Brand.copy(alpha = 0.07f)),
        ) {
            Text((if (strong) "⚠ " else "・") + text, modifier = Modifier.padding(10.dp), fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        Button(onClick = { dial(ctx, "#8139") }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF6C00)), modifier = Modifier.weight(1f)) {
            Icon(Icons.Default.Phone, null, Modifier.size(18.dp)); Text(" JAF #8139")
        }
        OutlinedButton(onClick = {
            if (roadPhone != null) dial(ctx, roadPhone)
            else Toast.makeText(ctx, "自動車保険の記録に「ロードサービスの電話番号」を入れると、ここから電話できます", Toast.LENGTH_LONG).show()
        }, modifier = Modifier.weight(1f)) {
            Icon(Icons.Default.Phone, null, Modifier.size(18.dp)); Text(" 保険のロードサービス")
        }
    }

    SectionTitle("AIに相談")
    Text("症状・警告灯・最近の整備記録・写真（最大3枚）を、Claude・ChatGPT・Gemini などのAIアプリに送って、原因や走ってよいかを聞けます。APIキー不要です。", style = MaterialTheme.typography.bodySmall)
    Button(onClick = {
        val rec = build()
        Store.upsertRec(rec)
        val text = BreakdownGuide.SYSTEM + "\n\n---\n\n" + BreakdownGuide.situationText(Store.data, rec)
        shareToAiApp(ctx, "車の故障の相談", text, rec.attachments.filter { it.type == MediaType.PHOTO }.take(3))
    }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Default.Star, null); Text(" AIアプリで相談する")
    }
    Text("①送り先にAIアプリを選ぶ → ②送信 → ③回答をコピーして下の欄に貼り付けると、この記録に残ります。動画や録音は、AIアプリ側で追加して送ることもできます。", style = MaterialTheme.typography.bodySmall)
    Field("AIの回答（貼り付けて保存）", r.x("aiAnswer"), onAnswer, singleLine = false)

    val key = Store.data.settings.apiKey
    if (key.isNotBlank()) {
        OutlinedButton(enabled = !busy, onClick = {
            val rec = build()
            busy = true
            scope.launch {
                try {
                    val images = withContext(Dispatchers.IO) {
                        rec.attachments.filter { it.type == MediaType.PHOTO }.take(3)
                            .mapNotNull { Media.decodeSampled(Media.file(ctx, it.path), 1280) }
                    }
                    val ans = ClaudeApi.ask(key, Store.data.settings.aiModel, BreakdownGuide.SYSTEM, BreakdownGuide.situationText(Store.data, rec), images)
                    onAnswer(ans)
                } catch (e: Exception) {
                    Toast.makeText(ctx, e.message ?: "エラーが発生しました", Toast.LENGTH_LONG).show()
                } finally {
                    busy = false
                }
            }
        }, modifier = Modifier.fillMaxWidth()) {
            if (busy) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Text("  考え中…") }
            else Text("APIキーで直接聞く（回答は上の欄に入ります）")
        }
    }
    Text("※AIの回答は一般的な目安です。実際の診断は整備工場で受けてください。", style = MaterialTheme.typography.labelSmall)
}
