package app.carmanager

import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/** 事故時の基本ガイド（AIなしで常に表示）。 */
object AccidentGuide {
    val firstSteps = listOf(
        "安全な場所へ移動し、ハザードランプ・発炎筒・三角表示板で後続車に知らせる",
        "けが人がいればすぐ救護し、119番に通報する（頭を打った場合は動かさない）",
        "警察（110番）に必ず連絡する。軽い事故でも届け出は法律上の義務で、届け出ないと「交通事故証明書」が出ず保険請求で困ります",
        "相手の氏名・住所・電話番号・車のナンバー・加入している保険会社を確認する（免許証や車検証を見せてもらい撮影）",
        "現場・車の損傷・道路標識・信号・ブレーキ痕を写真に残す。目撃者がいれば連絡先を聞く",
        "ドライブレコーダーの映像を保存する（上書きされないうちにSDカードを抜く・保護する）",
        "自分の保険会社（事故受付）に連絡する",
        "その場で示談したり「全部こちらが悪い」と約束したりしない",
        "痛みがなくても当日〜翌日に病院を受診する（むちうちは後から出ることがあります）",
    )

    /** 入力内容から、弁護士相談などの目安を返す。 */
    fun advice(r: Rec): List<Pair<String, Boolean>> {
        val out = mutableListOf<Pair<String, Boolean>>() // (文言, 強い推奨か)
        val injured = r.x("injury").let { it.isNotBlank() && it != "なし" }
        val dispute = r.flag("dispute")
        val noInsurance = r.flag("otherUninsured")
        val hitRun = r.flag("hitAndRun")
        val zeroFault = r.flag("zeroFault")
        val lawyerRider = r.x("lawyerRider")
        val dashcam = r.x("dashcam")

        if (r.x("police") != "届け出済み") out.add("まだなら、すぐ警察に届け出てください（交通事故証明書に必要）" to true)
        if (injured) out.add("けが人がいる人身事故です。弁護士への相談をおすすめします（慰謝料・後遺障害の認定で受け取る額が大きく変わることがあります）" to true)
        if (dispute) out.add("過失割合で意見が食い違っています。ドラレコ映像・写真を確保し、弁護士への相談を検討してください" to true)
        if (zeroFault) out.add("自分に過失がない「もらい事故」では、自分の保険会社は示談交渉を代行できません。弁護士に依頼するのが一般的です" to true)
        if (noInsurance) out.add("相手が任意保険に入っていない場合、賠償を受けにくくなります。弁護士への相談と、自分の保険（人身傷害・車両保険・無保険車傷害）の確認を" to true)
        if (hitRun) out.add("ひき逃げ・当て逃げは直ちに110番。ナンバーや車の特徴、ドラレコ映像が重要です。政府保障事業の対象になる場合があります" to true)
        when (dashcam) {
            "あり（未保存）" -> out.add("ドラレコ映像が上書きされる前に、必ず保存してください" to true)
            "なし" -> out.add("ドラレコ映像がないため、写真・目撃者・現場の図（このアプリの交差点図）をできるだけ残しましょう" to false)
        }
        when (lawyerRider) {
            "あり" -> out.add("「弁護士費用特約」があるので、多くの場合、自己負担なしで弁護士に相談・依頼できます。保険会社に使いたいと伝えてください" to false)
            "わからない" -> out.add("保険証券で「弁護士費用特約」の有無を確認しましょう（家族の保険や火災保険に付いていることもあります）" to false)
        }
        if (out.none { it.second }) out.add("物損のみで相手とも合意できているなら、まずは保険会社の担当者に任せて大丈夫なことが多いです" to false)
        return out
    }
}

/** Google の Gemini API（任意。設定でAPIキーを入れたときだけ使う）。 */
object AiApi {
    const val DEFAULT_MODEL = "gemini-3.6-flash"
    /** 指定モデルが使えないとき（無料枠の対象外など）に試すモデル。 */
    private val FALLBACK = listOf("gemini-3.6-flash", "gemini-3.1-flash-lite")
    private const val BASE = "https://generativelanguage.googleapis.com/v1beta/models/"

    const val SYSTEM = """あなたは日本の交通事故に詳しいアシスタントです。
ユーザーは事故の当事者で、混乱しているかもしれません。やさしい日本語で、次の順に簡潔に答えてください。
1. 今すぐやるべきこと（安全・救護・警察・保険会社）
2. 状況の整理（図や写真から読み取れる位置関係・進行方向・信号などを文章で）
3. 一般的に考えられる過失割合の傾向（あくまで目安と明記し、断定しない）
4. 弁護士に相談したほうがよいかどうかと、その理由（弁護士費用特約にも触れる）
5. 残しておくべき証拠・記録
最後に「これは一般的な情報で、法的な助言ではありません。最終的な判断は保険会社・弁護士に確認してください」と添えてください。"""

    private class ApiError(val code: Int, message: String) : RuntimeException(message)

    suspend fun askAccident(apiKey: String, model: String, situation: String, images: List<Bitmap>): String =
        ask(apiKey, model, SYSTEM, situation, images)

    suspend fun ask(apiKey: String, model: String, system: String, situation: String, images: List<Bitmap>): String =
        withContext(Dispatchers.IO) {
            val parts = JSONArray()
            images.take(4).forEach { bmp ->
                parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", toBase64Jpeg(bmp))))
            }
            parts.put(JSONObject().put("text", situation))
            val body = JSONObject()
                .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
                .toString()

            // 指定のモデル → だめなら予備のモデルの順に試す
            val models = (listOf(model.trim().ifBlank { DEFAULT_MODEL }) + FALLBACK).distinct()
            var last: ApiError? = null
            for (m in models) {
                try {
                    return@withContext call(apiKey, m, body)
                } catch (e: ApiError) {
                    last = e
                    // キーの間違いなどは、別のモデルでも同じなのですぐやめる
                    if (e.code == 400 || e.code == 401 || e.code == 403 && !e.message.orEmpty().contains("model", true)) break
                }
            }
            throw RuntimeException(explain(last))
        }

    private fun call(apiKey: String, model: String, body: String): String {
        val conn = (URL(BASE + model + ":generateContent").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 120_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("x-goog-api-key", apiKey.trim())
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val msg = try { JSONObject(text).optJSONObject("error")?.optString("message") } catch (_: Exception) { null }
                throw ApiError(code, msg.orEmpty())
            }
            val root = JSONObject(text)
            val cand = root.optJSONArray("candidates")?.optJSONObject(0)
            val arr = cand?.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
            val sb = StringBuilder()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (!o.optBoolean("thought", false)) sb.append(o.optString("text"))
            }
            if (sb.isBlank()) {
                val reason = cand?.optString("finishReason").orEmpty()
                    .ifBlank { root.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty() }
                return if (reason == "SAFETY" || reason.isNotBlank() && reason != "STOP") "回答を作れませんでした（$reason）。内容を少し変えてもう一度試してください。" else "回答が空でした"
            }
            return sb.toString()
        } finally {
            conn.disconnect()
        }
    }

    private fun explain(e: ApiError?): String {
        if (e == null) return "AIに接続できませんでした"
        val hint = when (e.code) {
            400 -> if (e.message.orEmpty().contains("API key", true)) "APIキーが正しくないようです。設定画面で確認してください" else "送った内容に問題がありました"
            401, 403 -> "APIキーが正しくないか、使えない状態です。設定画面で確認してください"
            404 -> "モデル名が見つかりません。設定画面のモデルを確認してください"
            429 -> "無料枠の回数制限に達しました。しばらく待ってからもう一度試してください"
            else -> "通信エラーです。電波の良い場所でもう一度試してください"
        }
        return "AIに接続できませんでした（${e.code}）：$hint"
    }

    private fun toBase64Jpeg(src: Bitmap): String {
        val max = 1280
        val scale = minOf(1f, max.toFloat() / maxOf(src.width, src.height))
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).toInt(), (src.height * scale).toInt(), true) else src
        val bos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 85, bos)
        return Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
    }
}
