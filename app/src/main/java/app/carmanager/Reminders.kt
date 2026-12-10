package app.carmanager

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/** お知らせ1件。dueDate があれば日付、kmLeft があれば距離での期限。 */
data class Reminder(
    val key: String,
    val carId: String?,
    val title: String,
    val detail: String,
    val dueDate: Long?,
    val kmLeft: Int? = null,
    val category: Category? = null,
    /** 保険の距離：このペースだと契約距離を超えそう。 */
    val paceOver: Boolean = false,
) {
    fun daysLeft(now: Long = System.currentTimeMillis()): Int? = dueDate?.let { daysBetween(now, it) }

    /** 並べ替え用の緊急度（小さいほど急ぎ）。距離は 1日 = 50km 換算。 */
    fun urgency(): Int {
        val d = daysLeft() ?: Int.MAX_VALUE
        val k = kmLeft?.let { it / 50 } ?: Int.MAX_VALUE
        return minOf(d, k)
    }
}

private val MAINT = listOf(
    Category.OIL, Category.CVT, Category.AIR_FILTER, Category.AC_FILTER,
    Category.WIPER, Category.INSPECTION, Category.INSURANCE, Category.ETC_CARD,
)

fun computeReminders(data: AppData): List<Reminder> {
    val out = mutableListOf<Reminder>()
    for (car in data.cars.filter { it.isCurrent }) {
        val odo = data.latestOdometer(car.id)
        for (cat in MAINT) {
            val last = data.recordsOf(car.id, cat).firstOrNull() ?: continue
            val title = when (cat) {
                Category.INSPECTION -> "次回の${last.x("kind").ifBlank { "車検・点検" }}"
                Category.INSURANCE -> "自動車保険の満期"
                Category.ETC_CARD -> "ETCカードの有効期限"
                else -> "${cat.label}の交換"
            }
            val where = when (cat) {
                Category.INSURANCE -> last.place.ifBlank { "保険会社未登録" }
                Category.ETC_CARD -> listOf(last.place, last.x("last4").let { if (it.isNotBlank()) "下4桁 $it" else "" })
                    .filter { it.isNotBlank() }.joinToString(" ") + "　更新カードが届いたら差し替えを"
                else -> if (last.place.isNotBlank()) "前回: ${last.place}" else ""
            }
            // 保険の距離は下で別のお知らせにする
            val kmLeft = if (cat != Category.INSURANCE && last.nextOdometer != null && odo != null) last.nextOdometer - odo else null
            if (last.nextDate != null || kmLeft != null) {
                out.add(
                    Reminder(
                        key = "${cat.name}:${last.id}",
                        carId = car.id,
                        title = "${car.displayName()}：$title",
                        detail = listOfNotNull(
                            last.nextDate?.let { "期限 ${fmtDate(it)}" },
                            last.nextOdometer?.takeIf { cat != Category.INSURANCE }?.let { "目安 ${fmtNum(it)}km" },
                            where.ifBlank { null },
                        ).joinToString("／"),
                        dueDate = last.nextDate,
                        kmLeft = kmLeft,
                        category = cat,
                    )
                )
            }
        }
        // 走行距離型の保険：契約の距離を超えないように
        insuranceKm(data, car.id)?.let { ik ->
            val left = ik.left
            if (left != null && (left <= 1000 || ik.paceOver)) {
                out.add(
                    Reminder(
                        key = "INSKM:${ik.rec.id}",
                        carId = car.id,
                        title = "${car.displayName()}：保険の契約距離",
                        detail = listOfNotNull(
                            "上限 ${fmtNum(ik.maxOdo)}km（契約時 ${fmtNum(ik.contractOdo)}km＋${fmtNum(ik.limitKm)}km）",
                            ik.projected?.takeIf { ik.paceOver }?.let { "このペースだと満期までに約${fmtNum(it - ik.limitKm)}km超えそうです" },
                        ).joinToString("／"),
                        dueDate = null,
                        kmLeft = left,
                        category = Category.INSURANCE,
                        paceOver = ik.paceOver,
                    )
                )
            }
        }
        // 修理予約（未完了のもの）
        data.recordsOf(car.id, Category.RESERVATION)
            .filter { !it.flag("done") && it.date > System.currentTimeMillis() - DAY }
            .forEach {
                out.add(
                    Reminder(
                        key = "RES:${it.id}",
                        carId = car.id,
                        title = "${car.displayName()}：修理予約",
                        detail = "${fmtDateTime(it.date)}　${it.place}　${it.x("content")}".trim(),
                        dueDate = it.date,
                        category = Category.RESERVATION,
                    )
                )
            }
    }
    data.settings.licenseExpiry?.let {
        out.add(
            Reminder(
                key = "LICENSE:$it",
                carId = null,
                title = "運転免許の更新",
                detail = "有効期限 ${fmtDate(it)}（更新は誕生日の前後1か月）",
                dueDate = it,
            )
        )
    }
    return out.sortedBy { it.urgency() }
}

// ---------- 通知 ----------

const val CHANNEL_ID = "reminders"

fun ensureChannel(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "期限のお知らせ", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }
}

fun notify(context: Context, id: Int, title: String, text: String) {
    if (Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return
    ensureChannel(context)
    val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    val pi = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val n = NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setContentIntent(pi)
        .setAutoCancel(true)
        .build()
    try {
        NotificationManagerCompat.from(context).notify(id, n)
    } catch (_: SecurityException) {
    }
}

/** 1日1回、期限が近いものを通知する。 */
class ReminderWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val ctx = applicationContext
        val data = Store.loadFresh(ctx)
        val prefs = ctx.getSharedPreferences("notified", Context.MODE_PRIVATE)
        val days = data.settings.notifyDays.toSet()
        val sent = prefs.getStringSet("keys", emptySet())!!.toMutableSet()
        for (r in computeReminders(data)) {
            val d = r.daysLeft()
            val trigger = when {
                d != null && d in days -> "d$d"
                d != null && d < 0 && d % 7 == 0 -> "over$d" // 期限切れは週1回
                r.kmLeft != null && r.kmLeft <= 500 -> "km${if (r.kmLeft <= 0) 0 else 500}"
                r.key.startsWith("INSKM") && r.kmLeft != null && r.kmLeft <= 1000 -> "km1000"
                r.paceOver -> "pace"
                else -> null
            } ?: continue
            val tag = "${r.key}|$trigger"
            if (tag in sent) continue
            val msg = when {
                trigger == "pace" -> "今の走り方だと、満期までに契約の距離を超えそうです"
                trigger.startsWith("km") && r.key.startsWith("INSKM") -> if (r.kmLeft!! <= 0) "契約の距離を${fmtNum(-r.kmLeft)}km超えています。保険会社に連絡してください" else "契約の距離まで、あと約${fmtNum(r.kmLeft)}kmです"
                trigger.startsWith("km") -> if (r.kmLeft!! <= 0) "目安の距離を${fmtNum(-r.kmLeft)}km超えています" else "あと約${fmtNum(r.kmLeft)}kmです"
                d!! < 0 -> "期限を${-d}日過ぎています"
                d == 0 -> "今日が期限です"
                else -> "あと${d}日です"
            }
            notify(ctx, tag.hashCode(), r.title, "$msg\n${r.detail}")
            sent.add(tag)
        }
        // 古い記録が溜まりすぎないように
        val trimmed = if (sent.size > 500) sent.toList().takeLast(300).toSet() else sent
        prefs.edit().putStringSet("keys", trimmed).apply()
        return Result.success()
    }
}

/** 修理予約の時刻の少し前に通知する。 */
class ReservationWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val id = inputData.getString("recId") ?: return Result.success()
        val data = Store.loadFresh(applicationContext)
        val rec = data.rec(id) ?: return Result.success()
        if (rec.flag("done")) return Result.success()
        val car = data.car(rec.carId)?.displayName().orEmpty()
        notify(
            applicationContext, ("resv$id").hashCode(), "まもなく修理予約（$car）",
            "${fmtDateTime(rec.date)}　${rec.place}\n${rec.x("content")}"
        )
        return Result.success()
    }
}

object Scheduler {
    fun scheduleDaily(context: Context) {
        val req = PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(1, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("daily-reminders", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** 予約の2時間前（過ぎていればすぐ）に通知。 */
    fun scheduleReservation(context: Context, rec: Rec) {
        val wm = WorkManager.getInstance(context)
        val name = "resv-${rec.id}"
        val at = rec.date - 2 * 60 * 60 * 1000L
        val delay = at - System.currentTimeMillis()
        if (rec.flag("done") || rec.date < System.currentTimeMillis()) {
            wm.cancelUniqueWork(name); return
        }
        val req = OneTimeWorkRequestBuilder<ReservationWorker>()
            .setInitialDelay(maxOf(0L, delay), TimeUnit.MILLISECONDS)
            .setInputData(workDataOf("recId" to rec.id))
            .build()
        wm.enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, req)
    }

    fun runNow(context: Context) {
        WorkManager.getInstance(context).enqueue(OneTimeWorkRequestBuilder<ReminderWorker>().build())
    }
}
