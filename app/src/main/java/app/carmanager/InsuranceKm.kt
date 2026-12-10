package app.carmanager

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** 走行距離型の保険：契約時の距離・超えてはいけない距離・残り・ペースを表示する。 */
@Composable
fun InsuranceKmCard(ik: InsuranceKm, carId: String) {
    val ctx = LocalContext.current
    var input by remember { mutableStateOf(false) }
    val left = ik.left
    val used = ik.used
    val color = when {
        left != null && left <= 0 -> Warn
        (left != null && left <= 1000) || ik.paceOver -> Soon
        else -> Ok
    }
    Card(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.08f)),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("保険の契約距離${ik.rec.place.ifBlank { "" }.let { if (it.isNotBlank()) "（$it）" else "" }}", fontWeight = FontWeight.Bold)
            Row {
                Column(Modifier.weight(1f)) {
                    Text("契約時", style = MaterialTheme.typography.labelSmall)
                    Text("${fmtNum(ik.contractOdo)} km", fontWeight = FontWeight.Bold)
                }
                Column(Modifier.weight(1f)) {
                    Text("超えてはいけない距離", style = MaterialTheme.typography.labelSmall)
                    Text("${fmtNum(ik.maxOdo)} km", fontWeight = FontWeight.Bold, color = Warn)
                }
                Column(Modifier.weight(1f)) {
                    Text("残り", style = MaterialTheme.typography.labelSmall)
                    Text(
                        when {
                            left == null -> "—"
                            left <= 0 -> "${fmtNum(-left)} km 超過"
                            else -> "${fmtNum(left)} km"
                        },
                        fontWeight = FontWeight.Bold, color = color,
                    )
                }
            }
            if (used != null) {
                LinearProgressIndicator(
                    progress = { (used.toFloat() / ik.limitKm).coerceIn(0f, 1f) },
                    color = color, trackColor = Color(0x22000000),
                    modifier = Modifier.fillMaxWidth().height(8.dp).padding(vertical = 2.dp),
                )
                Text(
                    "契約 ${fmtNum(ik.limitKm)} km のうち ${fmtNum(used)} km 走行（${(used * 100 / ik.limitKm.coerceAtLeast(1))}%）" +
                        (ik.rec.nextDate?.let { "　満期 ${fmtDate(it)}" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            ik.projected?.let { p ->
                Text(
                    if (ik.paceOver) "⚠ 今のペースだと、満期までに約 ${fmtNum(p)} km 走り、契約を約 ${fmtNum(p - ik.limitKm)} km 超えそうです"
                    else "今のペースなら、満期までに約 ${fmtNum(p)} km（契約内に収まりそうです）",
                    style = MaterialTheme.typography.bodySmall, color = if (ik.paceOver) Soon else Color.Unspecified,
                    fontWeight = if (ik.paceOver) FontWeight.Bold else FontWeight.Normal,
                )
            }
            Text(
                "今のメーター：${ik.current?.let { "${fmtNum(it)} km" } ?: "未記録"}${ik.currentDate?.let { "（${fmtDate(it)} の記録）" } ?: ""}",
                style = MaterialTheme.typography.bodySmall,
            )
            if (left != null && left <= 0) Text("契約の距離を超えています。補償に影響することがあるので、早めに保険会社へ連絡してください。", color = Warn, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = { input = true }) { Text("今のメーターを入力") }
        }
    }
    if (input) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { input = false },
            title = { Text("今の走行距離") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("メーター（オドメーター）の数字を入れてください。給油の記録で入れた距離も自動で使われます。", style = MaterialTheme.typography.bodySmall)
                    Field("走行距離(km)", text, { text = it }, number = true, placeholder = ik.current?.let { "前回 ${fmtNum(it)}" } ?: "")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val n = parseIntLoose(text)
                    if (n == null) { Toast.makeText(ctx, "数字を入れてください", Toast.LENGTH_SHORT).show(); return@TextButton }
                    if (ik.current != null && n < ik.current) {
                        Toast.makeText(ctx, "前回（${fmtNum(ik.current)} km）より小さい数字です。確認してください", Toast.LENGTH_LONG).show()
                        return@TextButton
                    }
                    Store.upsertRec(Rec(carId = carId, category = Category.ODO, odometer = n))
                    input = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { input = false }) { Text("やめる") } },
        )
    }
}
