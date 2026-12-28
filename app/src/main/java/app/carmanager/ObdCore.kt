package app.carmanager

/**
 * OBD2（ELM327）の通信と解析。Androidに依存しない部分（テストしやすいように分けている）。
 *
 * ELM327 は文字のコマンドを送ると、16進の文字で答えを返し、最後に「>」を出す。
 *   例）「010C」（エンジン回転数）→「41 0C 1A F8」→ (0x1A*256+0xF8)/4 = 1726 rpm
 */

/** アダプタとの通信路（Bluetooth・Wi-Fi・デモ）。 */
interface ObdLink {
    /** コマンドを送り、「>」までの返事を返す。 */
    fun send(cmd: String, timeoutMs: Long = 3000): String
    fun close()
}

data class Dtc(val code: String, val kind: String) // kind：保存（確定）・保留・永久

data class LiveValue(val pid: String, val label: String, val value: Double?, val unit: String, val text: String)

object Obd {
    // ---------- 返事の整理 ----------

    /** 返事から、データの行（16進）だけを取り出す。エラー語や「SEARCHING...」は除く。 */
    fun dataLines(raw: String): List<String> = raw
        .replace(">", "")
        .split('\r', '\n')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .filterNot { l ->
            val u = l.uppercase()
            u.startsWith("SEARCHING") || u.startsWith("BUS INIT") || u == "OK" || u.startsWith("STOPPED") || u.startsWith("ELM")
        }
        .map { it.replace(" ", "").uppercase() }
        // CANの長い返事は「0:」「1:」の行番号が付くので外す。長さだけの行（3桁）も外す
        .map { it.replace(Regex("^[0-9A-F]:"), "") }
        .filter { it.length > 3 && it.all { c -> c in '0'..'9' || c in 'A'..'F' } }

    fun isError(raw: String): String? {
        val u = raw.uppercase()
        return listOf("NO DATA", "UNABLE TO CONNECT", "CAN ERROR", "BUS ERROR", "BUFFER FULL", "STOPPED", "?", "ERROR")
            .firstOrNull { u.contains(it) && dataLines(raw).isEmpty() }
    }

    private fun bytes(hex: String): List<Int> = hex.chunked(2).filter { it.length == 2 }.map { it.toInt(16) }

    // ---------- 故障コード ----------

    /** 2バイトを「P0133」の形に。 */
    fun decodeDtc(a: Int, b: Int): String {
        val sys = "PCBU"[(a shr 6) and 0x03]
        val d1 = (a shr 4) and 0x03
        val rest = "%X%02X".format(a and 0x0F, b)
        return "$sys$d1$rest"
    }

    /**
     * モード03/07/0A の返事を解析する。
     * CAN（新しい車）：「43 02 01 33 04 20」＝ 件数＋コード
     * それ以外（古い車）：1行に「43」＋コード3つ（足りない所は0000）
     */
    fun parseDtcs(raw: String, mode: String, isCan: Boolean): List<String> {
        val reply = "%02X".format(mode.toInt(16) + 0x40)
        val out = linkedSetOf<String>()
        val lines = dataLines(raw)
        if (isCan) {
            // 複数行（長い返事）は1つにつなぐ。複数のECUの返事は「43」から始まる塊ごと
            val joined = lines.joinToString("")
            var i = joined.indexOf(reply)
            while (i >= 0 && i + 4 <= joined.length) {
                val count = joined.substring(i + 2, i + 4).toIntOrNull(16) ?: 0
                val start = i + 4
                val end = minOf(joined.length, start + count * 4)
                val body = joined.substring(start, end)
                bytes(body).chunked(2).filter { it.size == 2 && (it[0] != 0 || it[1] != 0) }.forEach { out.add(decodeDtc(it[0], it[1])) }
                i = joined.indexOf(reply, end)
                if (count == 0) i = joined.indexOf(reply, start)
            }
        } else {
            for (l in lines) {
                if (!l.startsWith(reply)) continue
                bytes(l.substring(2)).chunked(2).filter { it.size == 2 && (it[0] != 0 || it[1] != 0) }.forEach { out.add(decodeDtc(it[0], it[1])) }
            }
        }
        return out.toList()
    }

    // ---------- リアルタイムの値（モード01） ----------

    data class Pid(val pid: String, val label: String, val unit: String, val calc: (List<Int>) -> Double?)

    val PIDS = listOf(
        Pid("05", "冷却水の温度", "℃") { it.getOrNull(0)?.let { a -> a - 40.0 } },
        Pid("0C", "エンジン回転数", "rpm") { if (it.size >= 2) (it[0] * 256 + it[1]) / 4.0 else null },
        Pid("0D", "車速", "km/h") { it.getOrNull(0)?.toDouble() },
        Pid("42", "電圧（ECU）", "V") { if (it.size >= 2) (it[0] * 256 + it[1]) / 1000.0 else null },
        Pid("04", "エンジン負荷", "%") { it.getOrNull(0)?.let { a -> a * 100.0 / 255 } },
        Pid("11", "アクセル開度（スロットル）", "%") { it.getOrNull(0)?.let { a -> a * 100.0 / 255 } },
        Pid("0F", "吸気温度", "℃") { it.getOrNull(0)?.let { a -> a - 40.0 } },
        Pid("2F", "燃料の残り", "%") { it.getOrNull(0)?.let { a -> a * 100.0 / 255 } },
        Pid("06", "燃料補正（短期）", "%") { it.getOrNull(0)?.let { a -> (a - 128) * 100.0 / 128 } },
        Pid("07", "燃料補正（長期）", "%") { it.getOrNull(0)?.let { a -> (a - 128) * 100.0 / 128 } },
        Pid("46", "外気温", "℃") { it.getOrNull(0)?.let { a -> a - 40.0 } },
        Pid("1F", "エンジン始動からの時間", "秒") { if (it.size >= 2) (it[0] * 256 + it[1]).toDouble() else null },
        Pid("21", "警告灯点灯後の走行距離", "km") { if (it.size >= 2) (it[0] * 256 + it[1]).toDouble() else null },
        Pid("31", "コード消去後の走行距離", "km") { if (it.size >= 2) (it[0] * 256 + it[1]).toDouble() else null },
    )

    /** 「41 05 7B」のような返事から、データ部分（7B）を取り出す。 */
    fun pidData(raw: String, pid: String): List<Int>? {
        val head = "41" + pid.uppercase()
        for (l in dataLines(raw)) {
            val i = l.indexOf(head)
            if (i >= 0) return bytes(l.substring(i + head.length))
        }
        return null
    }

    fun live(raw: String, p: Pid): LiveValue {
        val v = pidData(raw, p.pid)?.let { p.calc(it) }
        val text = when {
            v == null -> "—"
            p.unit == "rpm" || p.unit == "km/h" || p.unit == "km" || p.unit == "秒" || p.unit == "℃" -> "%.0f".format(v)
            p.unit == "V" -> "%.1f".format(v)
            else -> "%.0f".format(v)
        }
        return LiveValue(p.pid, p.label, v, p.unit, text)
    }

    /** モード01 PID01：警告灯（MIL）が点いているか・コードの数。 */
    fun monitorStatus(raw: String): Pair<Boolean, Int>? {
        val d = pidData(raw, "01") ?: return null
        val a = d.getOrNull(0) ?: return null
        return ((a and 0x80) != 0) to (a and 0x7F)
    }

    /** 「ATDPN」の返事（例「A6」「6」）から、CANかどうか。CANはプロトコル6〜9。 */
    fun isCanProtocol(dpn: String): Boolean {
        val c = dpn.replace(">", "").trim().uppercase().removePrefix("A").firstOrNull() ?: return true
        return c in '6'..'9' || c in 'A'..'C'
    }

    /** 「ATRV」（アダプタが測るバッテリー電圧）→ 12.4 */
    fun parseVoltage(raw: String): Double? = Regex("""(\d{1,2}\.\d)\s*V""", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.toDoubleOrNull()
}

/** 接続後の手順（初期化・コード読み取り・消去）。 */
class ObdSession(private val link: ObdLink) {
    var isCan = true
        private set
    var protocol = ""
        private set
    var elmVersion = ""
        private set

    /** 初期化。成功したらtrue。失敗したら理由を返す。 */
    fun init(): String? {
        val z = link.send("ATZ", 5000)
        elmVersion = Regex("ELM327\\s*v?[0-9.]+", RegexOption.IGNORE_CASE).find(z)?.value.orEmpty()
        listOf("ATE0", "ATL0", "ATS0", "ATH0", "ATAT1", "ATSP0").forEach { link.send(it) }
        // 最初の問い合わせで、車との通信方式を自動で探す（数秒かかる）
        val r = link.send("0100", 15000)
        Obd.isError(r)?.let { return when {
            it.contains("UNABLE") -> "車と通信できませんでした。エンジンをかける（またはイグニッションをON）してから、もう一度試してください"
            it.contains("NO DATA") -> "車から返事がありません。エンジンをかけてからもう一度試してください"
            else -> "車と通信できませんでした（$it）"
        } }
        val dpn = link.send("ATDPN")
        protocol = dpn.replace(">", "").trim()
        isCan = Obd.isCanProtocol(dpn)
        return null
    }

    fun readDtcs(): List<Dtc> {
        val out = mutableListOf<Dtc>()
        Obd.parseDtcs(link.send("03", 8000), "03", isCan).forEach { out.add(Dtc(it, "確定")) }
        Obd.parseDtcs(link.send("07", 8000), "07", isCan).filter { c -> out.none { it.code == c } }.forEach { out.add(Dtc(it, "保留（様子見中）")) }
        Obd.parseDtcs(link.send("0A", 8000), "0A", isCan).filter { c -> out.none { it.code == c } }.forEach { out.add(Dtc(it, "永久（修理後しばらく残る）")) }
        return out
    }

    fun status(): Pair<Boolean, Int>? = Obd.monitorStatus(link.send("0101"))

    fun voltage(): Double? = Obd.parseVoltage(link.send("ATRV"))

    fun clearDtcs(): Boolean {
        val r = link.send("04", 8000)
        return Obd.dataLines(r).any { it.startsWith("44") } || r.uppercase().contains("44")
    }

    fun read(p: Obd.Pid): LiveValue = Obd.live(link.send("01" + p.pid), p)

    fun close() = link.close()
}

/** アダプタがなくても画面を試せるデモ（それらしい返事を返す）。 */
class DemoLink : ObdLink {
    private var cleared = false
    private var t = 0
    override fun send(cmd: String, timeoutMs: Long): String {
        Thread.sleep(if (cmd == "0100") 600 else 60)
        t++
        val c = cmd.uppercase().trim()
        fun hex(v: Int) = "%02X".format(v.coerceIn(0, 255))
        return when {
            c == "ATZ" -> "\r\rELM327 v1.5\r\r>"
            c.startsWith("AT") && c != "ATDPN" && c != "ATRV" -> "OK\r\r>"
            c == "ATDPN" -> "A6\r\r>"
            c == "ATRV" -> "12.4V\r\r>"
            c == "0100" -> "SEARCHING...\r4100BE3FA813\r\r>"
            c == "0101" -> if (cleared) "4101000F0000\r\r>" else "4101820F0000\r\r>"
            c == "03" -> if (cleared) "4300\r\r>" else "430204200301\r\r>"
            c == "07" -> if (cleared) "4700\r\r>" else "47010171\r\r>"
            c == "0A" -> "4A00\r\r>"
            c == "04" -> { cleared = true; "44\r\r>" }
            c == "0105" -> "4105${hex(40 + 88 + (t % 5))}\r\r>"
            c == "010C" -> { val rpm = 750 + (t * 37 % 300); "410C${hex(rpm * 4 / 256)}${hex(rpm * 4 % 256)}\r\r>" }
            c == "010D" -> "410D00\r\r>"
            c == "0142" -> { val mv = 14100 + (t % 7) * 10; "4142${hex(mv / 256)}${hex(mv % 256)}\r\r>" }
            c == "0104" -> "4104${hex(52)}\r\r>"
            c == "0111" -> "4111${hex(36)}\r\r>"
            c == "010F" -> "410F${hex(40 + 24)}\r\r>"
            c == "012F" -> "412F${hex(150)}\r\r>"
            c == "0106" -> "4106${hex(128 + (t % 9) - 4)}\r\r>"
            c == "0107" -> "4107${hex(128 + 12)}\r\r>"
            c == "0146" -> "4146${hex(40 + 9)}\r\r>"
            c == "011F" -> "411F${hex(0)}${hex(120 + t % 100)}\r\r>"
            c == "0121" -> "412100${hex(34)}\r\r>"
            c == "0131" -> "41310520\r\r>"
            else -> "NO DATA\r\r>"
        }
    }
    override fun close() {}
}
