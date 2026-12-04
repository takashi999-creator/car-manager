package app.carmanager

import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

const val DAY = 24L * 60 * 60 * 1000

fun fmtDate(t: Long): String = SimpleDateFormat("yyyy/MM/dd", Locale.JAPAN).format(Date(t))
fun fmtDateTime(t: Long): String = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.JAPAN).format(Date(t))
fun fmtMonth(t: Long): String = SimpleDateFormat("yyyy年M月", Locale.JAPAN).format(Date(t))
fun fmtNum(n: Int): String = NumberFormat.getIntegerInstance(Locale.JAPAN).format(n)
fun fmtYen(n: Int?): String = if (n == null) "" else "¥" + fmtNum(n)

fun startOfDay(t: Long): Long {
    val c = Calendar.getInstance()
    c.timeInMillis = t
    c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

/** from の日から to の日まで何日あるか（同じ日なら 0、過去ならマイナス）。 */
fun daysBetween(from: Long, to: Long): Int =
    Math.round((startOfDay(to) - startOfDay(from)).toDouble() / DAY).toInt()

fun addMonths(t: Long, months: Int): Long {
    val c = Calendar.getInstance()
    c.timeInMillis = t
    c.add(Calendar.MONTH, months)
    return c.timeInMillis
}

fun endOfMonth(t: Long): Long {
    val c = Calendar.getInstance()
    c.timeInMillis = t
    c.set(Calendar.DAY_OF_MONTH, c.getActualMaximum(Calendar.DAY_OF_MONTH))
    c.set(Calendar.HOUR_OF_DAY, 12); c.set(Calendar.MINUTE, 0)
    return c.timeInMillis
}

fun addYears(t: Long, years: Int): Long = addMonths(t, years * 12)

/** "12,345" や "12345km" のような入力を数値にする。 */
fun parseIntLoose(s: String): Int? = s.filter { it.isDigit() }.takeIf { it.isNotEmpty() && it.length <= 9 }?.toInt()
fun parseDoubleLoose(s: String): Double? = s.replace(",", "").filter { it.isDigit() || it == '.' }.toDoubleOrNull()
