package app.carmanager

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.NotFoundException
import com.google.zxing.Result
import com.google.zxing.ResultMetadataType
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.ResultPoint
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.multi.GenericMultipleBarcodeReader
import com.google.zxing.multi.qrcode.detector.MultiDetector
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.Decoder
import java.nio.charset.Charset

/**
 * 車検証の二次元コード（国土交通省「二次元コードの項目定義」）。
 * 二次元コード2（2分割）と二次元コード3（3分割）は「連結（Structured Append）」された複数のQRコードで、
 * 項目は半角スラッシュ「/」区切り。
 */
object ShakenQr {
    private val SJIS: Charset = Charset.forName("Shift_JIS")

    /** 読み取った断片（分割QRの1つ分）。 */
    private class Part(val text: String, val bytes: ByteArray?)

    /** 複数回の撮影にまたがって断片を集める。 */
    class Collector {
        private val groups = mutableMapOf<Int, Array<Part?>>() // パリティ → 断片
        private val done = mutableListOf<String>()

        /** 完成したコードの中身（分割を復元したもの）。 */
        val completed: List<String> get() = done.toList()

        /** 集まり具合（例：「2/3」）を表示用に返す。 */
        fun progress(): List<Pair<Int, Int>> = groups.values.map { arr -> arr.count { it != null } to arr.size }

        fun add(results: List<Result>): Int {
            var added = 0
            for (r in results) {
                val text = r.text ?: continue
                val seq = r.resultMetadata?.get(ResultMetadataType.STRUCTURED_APPEND_SEQUENCE) as? Int
                val parity = r.resultMetadata?.get(ResultMetadataType.STRUCTURED_APPEND_PARITY) as? Int
                @Suppress("UNCHECKED_CAST")
                val seg = (r.resultMetadata?.get(ResultMetadataType.BYTE_SEGMENTS) as? List<ByteArray>)
                    ?.fold(ByteArray(0)) { a, b -> a + b }
                if (seq == null || parity == null || seq < 0) {
                    if (text !in done) { done.add(text); added++ }
                    continue
                }
                val index = seq shr 4
                val total = (seq and 0x0F) + 1
                val arr = groups.getOrPut(parity) { arrayOfNulls(total) }
                if (index !in arr.indices || arr[index] != null) continue
                arr[index] = Part(text, seg)
                added++
                if (arr.all { it != null }) {
                    val parts = arr.map { it!! }
                    var joined = parts.joinToString("") { it.text }
                    // 全角文字が分割の境目で割れていた場合は、バイト列をつないで読み直す
                    if (joined.contains('�') && parts.all { it.bytes != null && it.bytes.isNotEmpty() }) {
                        joined = String(parts.fold(ByteArray(0)) { a, p -> a + p.bytes!! }, SJIS)
                    }
                    if (joined !in done) done.add(joined)
                    groups.remove(parity)
                }
            }
            return added
        }
    }

    /** 画像（明るさの配列）からQRコードを全部読む。見つからなければ空。 */
    fun decode(source: LuminanceSource): List<Result> {
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.CHARACTER_SET to "Shift_JIS",
        )
        val found = linkedMapOf<String, Result>()
        fun keep(list: List<Result>) = list.forEach { r ->
            val k = (r.resultMetadata?.get(ResultMetadataType.STRUCTURED_APPEND_SEQUENCE)?.toString() ?: "") + "|" + r.text
            found.putIfAbsent(k, r)
        }
        // 2通りの白黒化で試す（照明ムラに強い方・ボケに強い方）
        for (bin in listOf(HybridBinarizer(source), GlobalHistogramBinarizer(source))) {
            val bmp = BinaryBitmap(bin)
            // 1) 複数のQRを探して1つずつ復号（分割QRの番号・パリティを保ったまま）
            try {
                val decoder = Decoder()
                for (det in MultiDetector(bmp.blackMatrix).detectMulti(hints)) {
                    try {
                        val dr = decoder.decode(det.bits, hints)
                        val r = Result(dr.text, dr.rawBytes, det.points ?: arrayOf<ResultPoint>(), BarcodeFormat.QR_CODE)
                        dr.byteSegments?.let { r.putMetadata(ResultMetadataType.BYTE_SEGMENTS, it) }
                        if (dr.hasStructuredAppend()) {
                            r.putMetadata(ResultMetadataType.STRUCTURED_APPEND_SEQUENCE, dr.structuredAppendSequenceNumber)
                            r.putMetadata(ResultMetadataType.STRUCTURED_APPEND_PARITY, dr.structuredAppendParity)
                        }
                        keep(listOf(r))
                    } catch (_: Exception) {
                    }
                }
            } catch (_: Exception) {
            }
            // 2) 画像を区切りながら1つずつ探す方法でも試す
            try { keep(GenericMultipleBarcodeReader(QRCodeReader()).decodeMultiple(bmp, hints).toList()) } catch (_: Exception) {}
        }
        return found.values.toList()
    }

    // ---------- 中身の解釈 ----------

    private val FUEL = mapOf(
        "01" to "ガソリン", "02" to "軽油", "03" to "LPG", "04" to "灯油", "05" to "電気", "06" to "ガソリン・LPG",
        "07" to "ガソリン・灯油", "08" to "メタノール", "09" to "CNG", "11" to "LNG", "12" to "ANG", "13" to "圧縮水素",
        "14" to "ガソリン・電気（ハイブリッド）", "15" to "LPG・電気", "16" to "軽油・電気", "99" to "その他",
    )
    private val DRIVE = mapOf("1" to "全輪駆動", "2" to "全輪駆動以外")
    private val NOISE = mapOf("10" to "平成10年規制", "11" to "平成11年規制", "12" to "平成12年規制", "13" to "平成13年規制", "26" to "平成26年規制", "28" to "平成28年規制")

    /** 全角の英数字・記号を半角にする。 */
    fun toHalf(s: String): String = buildString {
        for (c in s) append(if (c in '！'..'～') (c.code - 0xFEE0).toChar() else if (c == '　') ' ' else c)
    }

    /** 西暦下2桁を4桁に（未来すぎる年は1900年代）。 */
    private fun year(yy: Int, nowYear: Int): Int { val y = 2000 + yy; return if (y > nowYear + 1) y - 100 else y }

    private fun ymd(s: String, nowYear: Int): String? {
        if (s.length != 6 || s == "999999" || !s.all { it.isDigit() }) return null
        return "%d/%s/%s".format(year(s.substring(0, 2).toInt(), nowYear), s.substring(2, 4), s.substring(4, 6))
    }

    private fun ym(s: String, nowYear: Int): String? {
        if (s.length != 4 || s == "9999" || !s.all { it.isDigit() }) return null
        return "%d/%s".format(year(s.substring(0, 2).toInt(), nowYear), s.substring(2, 4))
    }

    /** 登録番号（全角12桁：標板4・分類3・カナ1・一連4）を「品川 500 あ 12-34」の形にする。 */
    fun plate(raw: String): String {
        if (raw.length != 12) {
            val h = toHalf(raw).replace(" ", "")
            val m = Regex("""^(\D+?)(\w{1,3})([\u3040-\u309F\u30A0-\u30FFA-Z])([\d・]{1,4})$""").find(h) ?: return h
            val (region, klass, kana, num) = m.destructured
            val serial = if (num.length == 4 && num.all { it.isDigit() }) num.substring(0, 2) + "-" + num.substring(2) else num
            return "$region $klass $kana $serial"
        }
        val region = raw.substring(0, 4).replace("　", "").trim()
        val klass = toHalf(raw.substring(4, 7)).trim()
        val kana = raw.substring(7, 8).trim()
        val num = toHalf(raw.substring(8, 12)).replace(" ", "")
        val digits = num.filter { it.isDigit() }
        val serial = when {
            digits.length == 4 -> digits.substring(0, 2) + "-" + digits.substring(2)
            digits.isNotEmpty() -> "・".repeat(4 - digits.length) + digits
            else -> num
        }
        return listOf(region, klass, kana, serial).filter { it.isNotBlank() }.joinToString(" ")
    }

    private fun axle(s: String): String? = s.trim().takeIf { it.isNotEmpty() && it != "-" && it.all { c -> c.isDigit() } }?.let { "${it.toInt() * 10}kg" }

    private fun clean(s: String): String? = s.trim().takeIf { it.isNotEmpty() && it != "-" }

    /**
     * 読み取った文字列を、表示用の項目（キー → 値）にする。
     * 二次元コード2・3どちらでもよく、わからない形式は「QRの内容」としてそのまま残す。
     */
    fun parse(text: String, nowYear: Int): Map<String, String> {
        val f = text.split("/")
        val out = linkedMapOf<String, String>()
        fun put(k: String, v: String?) { if (!v.isNullOrBlank()) out[k] = v }
        when {
            // 二次元コード2：バージョン/登録番号(全角12)/標板識別/車台番号/原動機型式/帳票種別
            f.size in 5..7 && f[1].length >= 10 && f[1].any { it.code > 0x2FF } -> {
                put("plate", plate(f[1]))
                put("chassis", clean(f[3]))
                put("engine", clean(f.getOrElse(4) { "" }))
            }
            // 二次元コード3：…/型式指定・類別/有効期間満了日×3/初度登録年月/型式/軸重×4/騒音/近接/駆動/…/保安基準適用年月日/燃料
            f.size >= 15 -> {
                val tk = clean(f[2])?.replace(" ", "")
                if (tk != null) put("typeNo", if (tk.length > 5) tk.substring(0, 5) + "-" + tk.substring(5) else tk)
                put("expiry", listOf(f[3], f[4], f[5]).firstNotNullOfOrNull { ymd(it.trim(), nowYear) })
                put("firstReg", ym(f[6].trim(), nowYear))
                put("model", clean(f[7]))
                listOf("axleFF" to 8, "axleFR" to 9, "axleRF" to 10, "axleRR" to 11).forEach { (k, i) -> put(k, axle(f.getOrElse(i) { "" })) }
                put("noise", NOISE[f.getOrElse(12) { "" }.trim()])
                put("closeNoise", clean(f.getOrElse(13) { "" })?.let { "${it}dB" })
                put("drive", DRIVE[f.getOrElse(14) { "" }.trim()])
                put("madeDate", ymd(f.getOrElse(19) { "" }.trim(), nowYear))
                put("fuel", FUEL[f.getOrElse(20) { "" }.trim()])
            }
            else -> put("raw", text)
        }
        return out
    }

    /** 表示順とラベル（QRで読めるもの＋手入力するもの）。 */
    val FIELDS: List<Pair<String, String>> = listOf(
        "plate" to "自動車登録番号（車両番号）",
        "expiry" to "有効期間の満了する日",
        "carName" to "車名",
        "model" to "型式",
        "chassis" to "車台番号",
        "engine" to "原動機の型式",
        "typeNo" to "型式指定番号・類別区分番号",
        "firstReg" to "初度登録年月（初度検査年月）",
        "madeDate" to "保安基準適用年月日（製作年月日）",
        "fuel" to "燃料の種類",
        "displacement" to "総排気量または定格出力",
        "drive" to "駆動方式",
        "kind" to "自動車の種別",
        "use" to "用途",
        "privateUse" to "自家用・事業用の別",
        "body" to "車体の形状",
        "capacity" to "乗車定員",
        "maxLoad" to "最大積載量",
        "weight" to "車両重量",
        "grossWeight" to "車両総重量",
        "length" to "長さ",
        "width" to "幅",
        "height" to "高さ",
        "axleFF" to "前前軸重",
        "axleFR" to "前後軸重",
        "axleRF" to "後前軸重",
        "axleRR" to "後後軸重",
        "noise" to "騒音規制",
        "closeNoise" to "近接排気騒音規制値",
        "user" to "使用者の氏名または名称",
        "issued" to "交付年月日",
        "note" to "備考",
        "raw" to "QRの内容（形式不明）",
    )

    /** QRからは読めず、手入力する項目。 */
    val MANUAL = listOf("carName", "displacement", "kind", "use", "privateUse", "body", "capacity", "maxLoad", "weight", "grossWeight", "length", "width", "height", "user", "issued", "note", "expiry")
}
