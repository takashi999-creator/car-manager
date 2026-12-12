package app.carmanager

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
fun SettingsScreen(nav: Navigator) {
    val ctx = LocalContext.current
    val s = Store.data.settings
    var key by remember { mutableStateOf(s.apiKey) }
    var model by remember { mutableStateOf(s.aiModel) }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) try {
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(Store.exportJson().toByteArray()) }
            Toast.makeText(ctx, "バックアップを保存しました", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(ctx, "保存できませんでした", Toast.LENGTH_SHORT).show()
        }
    }
    val mergeFromPc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = try { ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } } catch (e: Exception) { null }
            val r = text?.let { Store.mergeJson(it) }
            Toast.makeText(
                ctx,
                if (r == null) "読み込めませんでした。PC版で保存した .json ファイルを選んでください"
                else "取り込みました（追加 ${r.added}件・更新 ${r.updated}件・削除 ${r.removed}件）",
                Toast.LENGTH_LONG,
            ).show()
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = try { ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } } catch (e: Exception) { null }
            val ok = text != null && Store.importJson(text)
            Toast.makeText(ctx, if (ok) "バックアップを読み込みました" else "読み込めませんでした", Toast.LENGTH_SHORT).show()
        }
    }

    Screen("設定", onBack = { nav.back() }) { pad ->
        Column(
            Modifier.padding(pad).padding(12.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SectionTitle("運転免許")
            DateField("有効期限", s.licenseExpiry, { Store.updateSettings(Store.data.settings.copy(licenseExpiry = it)) })
            ChoiceRow("免許の色", listOf("グリーン", "ブルー", "ゴールド"), s.licenseColor) {
                Store.updateSettings(Store.data.settings.copy(licenseColor = it))
            }
            Text("免許証の「○年○月○日まで有効」の日付を入れてください。更新は有効期限の年の誕生日の前後1か月にできます。", style = MaterialTheme.typography.bodySmall)

            SectionTitle("お知らせのタイミング")
            Text("期限の何日前に通知するか（複数選択）", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(60, 30, 14, 7, 3, 1, 0).forEach { d ->
                    val on = d in s.notifyDays
                    FilterChip(selected = on, onClick = {
                        val list = if (on) s.notifyDays - d else s.notifyDays + d
                        Store.updateSettings(Store.data.settings.copy(notifyDays = list.sortedDescending()))
                    }, label = { Text(if (d == 0) "当日" else "${d}日前") })
                }
            }
            OutlinedButton(onClick = {
                notify(ctx, 1, "クルマ手帳", "通知のテストです。このように期限をお知らせします。")
                Scheduler.runNow(ctx)
            }) { Text("通知をテスト") }

            SectionTitle("（任意）Gemini APIで直接AIに聞く")
            Text("ふだんは不要です。事故・故障の相談は「AIアプリで相談する」でAIアプリに送れます。アプリ内で直接回答を受け取りたい場合だけ、Google AI Studio（aistudio.google.com）で作った Gemini の API キーを入れてください。無料枠（回数制限あり）で使えます。無料枠では、送った内容がGoogleのサービス改善に使われることがあります。キーはこのスマホの中だけに保存され、バックアップには含まれません。", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(
                value = key, onValueChange = { key = it }, label = { Text("Gemini APIキー") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(onClick = {
                try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://aistudio.google.com/apikey"))) } catch (_: Exception) {}
            }) { Text("APIキーを作る（Google AI Studio を開く）") }
            OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("モデル（ふつうは変更不要）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("使えないモデルのときは、自動で別のモデル（gemini-3.1-flash-lite など）で試します。", style = MaterialTheme.typography.bodySmall)
            Button(onClick = {
                Store.updateSettings(Store.data.settings.copy(apiKey = key.trim(), aiModel = model.trim().ifBlank { AiApi.DEFAULT_MODEL }))
                Toast.makeText(ctx, "保存しました", Toast.LENGTH_SHORT).show()
            }) { Text("AIの設定を保存") }

            SectionTitle("PCで見る")
            Text("記録をファイルにしてPCへ送ります（Googleドライブ・メール・LINEなど）。PCでは下のページを開き、届いたファイルを読み込むと、期限のアラート付きで一覧・入力できます。", style = MaterialTheme.typography.bodySmall)
            Button(onClick = { PcShare.share(ctx) }, modifier = Modifier.fillMaxWidth()) { Text("PCへ共有") }
            Text("PC用ページ：${PcShare.VIEWER_URL}", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { mergeFromPc.launch(arrayOf("application/json", "text/plain", "*/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text("PCで編集したデータを取り込む")
            }
            Text("PC版で「スマホへ送るファイルを保存」したファイルを選びます。スマホとPCの両方で変更していても、項目ごとに新しい方を残して統合します（写真・動画はスマホのものがそのまま残ります）。", style = MaterialTheme.typography.bodySmall)

            SectionTitle("バックアップ")
            Text("機種変更や再インストールに備えて、記録をファイルに保存できます（写真・動画・録音はファイルに含まれません）。", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { export.launch("car-manager-backup-${fmtDate(System.currentTimeMillis()).replace("/", "")}.json") }, modifier = Modifier.fillMaxWidth()) {
                Text("バックアップを保存")
            }
            OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "text/plain", "*/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text("バックアップから復元（今のデータは置き換わります）")
            }

            SectionTitle("このアプリについて")
            Text("クルマ手帳 ${BuildConfigInfo.version(ctx)}\nデータはすべてこのスマホの中に保存されます。", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(40.dp))
        }
    }
}

object BuildConfigInfo {
    fun version(ctx: android.content.Context): String = try {
        "v" + ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
    } catch (e: Exception) { "" }
}
