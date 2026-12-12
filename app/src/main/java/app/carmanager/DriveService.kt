package app.carmanager

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.util.Locale

/**
 * 運転モード：位置情報を見ながら、登録した注意ポイントに近づいたら音声と通知で知らせる。
 * 画面を消していても動くよう、通知を出したまま動く（フォアグラウンドサービス）。
 */
class DriveService : Service(), LocationListener, TextToSpeech.OnInitListener {

    companion object {
        private const val CH_RUN = "drive"
        private const val CH_ALERT = "drive_alert"
        private const val NOTI_ID = 4201
        private const val ACTION_STOP = "app.carmanager.STOP_DRIVE"

        /** 画面表示用の状態。 */
        val running = mutableStateOf(false)
        val speedKmh = mutableStateOf<Int?>(null)
        val lastAlert = mutableStateOf<String?>(null)

        fun hasPermission(ctx: Context) =
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun start(ctx: Context) {
            if (!hasPermission(ctx)) return
            ContextCompat.startForegroundService(ctx, Intent(ctx, DriveService::class.java))
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, DriveService::class.java).setAction(ACTION_STOP))
        }
    }

    private var lm: LocationManager? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var tone: ToneGenerator? = null

    private var points: List<WatchPoint> = emptyList()
    private var pointsLoadedAt = 0L
    private val lastDist = mutableMapOf<String, Double>()
    /** 一度知らせたポイント（離れるまで何度も言わない）。 */
    private val inside = mutableSetOf<String>()
    private val alertedAt = mutableMapOf<String, Long>()
    private var lastSpeedWarn = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        if (!hasPermission(this)) { stopSelf(); return START_NOT_STICKY }
        channels()
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        ServiceCompat.startForeground(this, NOTI_ID, runningNotification("注意ポイントに近づいたら音声でお知らせします"), type)
        if (lm == null) startLocation()
        if (tts == null) tts = TextToSpeech(this, this)
        if (tone == null) tone = try { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90) } catch (e: Exception) { null }
        running.value = true
        return START_STICKY
    }

    override fun onInit(status: Int) {
        val t = tts ?: return
        if (status == TextToSpeech.SUCCESS) {
            t.language = Locale.JAPAN
            ttsReady = true
            say("運転モードを開始しました。安全運転でお願いします。")
        }
    }

    @SuppressLint("MissingPermission")
    private fun startLocation() {
        val m = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        lm = m
        try {
            if (m.isProviderEnabled(LocationManager.GPS_PROVIDER))
                m.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 5f, this, Looper.getMainLooper())
            if (m.isProviderEnabled(LocationManager.NETWORK_PROVIDER))
                m.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 3000L, 10f, this, Looper.getMainLooper())
        } catch (e: SecurityException) {
            stopSelf()
        }
    }

    override fun onLocationChanged(loc: Location) {
        // GPSがあるときは、精度の低いネットワーク位置は使わない
        if (loc.provider == LocationManager.NETWORK_PROVIDER && loc.accuracy > 100) return
        val now = System.currentTimeMillis()
        if (now - pointsLoadedAt > 30_000) {
            points = Store.loadFresh(this).points.filter { it.enabled }
            pointsLoadedAt = now
        }
        val kmh = if (loc.hasSpeed()) (loc.speed * 3.6f).toInt() else null
        speedKmh.value = kmh

        for (p in points) {
            val d = distanceM(loc.latitude, loc.longitude, p.lat, p.lon)
            val prev = lastDist[p.id]
            lastDist[p.id] = d
            if (d > p.radius * 1.5) { inside.remove(p.id); continue }
            if (d <= p.radius && p.id !in inside) {
                // 近づいているときだけ（遠ざかる向きでは言わない）。10分以内に知らせた所は言わない
                val approaching = prev == null || prev > d + 2
                val recent = now - (alertedAt[p.id] ?: 0) < 10 * 60_000
                inside.add(p.id)
                if (approaching && !recent) {
                    alertedAt[p.id] = now
                    alert(p, d)
                }
            }
            // 制限速度を登録している所で、速度が超えていたら一言
            val lim = p.speedLimit
            if (lim != null && d <= p.radius && kmh != null && kmh > lim + 5 && now - lastSpeedWarn > 45_000) {
                lastSpeedWarn = now
                beep()
                say("速度に注意してください。制限速度は${lim}キロです。")
            }
        }
    }

    private fun alert(p: WatchPoint, d: Double) {
        val name = p.name.ifBlank { "登録した場所" }
        val dist = if (d >= 100) "${(d / 50).toInt() * 50}メートル先、" else "まもなく、"
        val text = buildString {
            append("${dist}${p.kind}ポイントです。")
            if (p.name.isNotBlank()) append("$name。")
            p.speedLimit?.let { append("制限速度は${it}キロです。") }
        }
        lastAlert.value = "${p.kind}：$name"
        beep()
        say(text)
        // 画面を見なくても分かるよう短く。音は音声で出しているので通知は静かに
        val n = NotificationCompat.Builder(this, CH_ALERT)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("${p.kind}ポイント：$name")
            .setContentText(p.speedLimit?.let { "制限速度 ${it}km/h" } ?: p.memo.ifBlank { "この先に注意" })
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setTimeoutAfter(60_000)
            .setAutoCancel(true)
            .build()
        try { NotificationManagerCompat.from(this).notify(("pt" + p.id).hashCode(), n) } catch (_: SecurityException) {}
    }

    private fun beep() { try { tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 300) } catch (_: Exception) {} }

    private fun say(text: String) {
        if (!ttsReady) return
        tts?.speak(text, TextToSpeech.QUEUE_ADD, Bundle().apply { putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_NOTIFICATION) }, "pt${System.nanoTime()}")
    }

    private fun channels() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CH_RUN, "運転モード（実行中）", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(CH_ALERT, "注意ポイントのお知らせ", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null) })
        }
    }

    private fun runningNotification(text: String) = NotificationCompat.Builder(this, CH_RUN)
        .setSmallIcon(android.R.drawable.ic_menu_mylocation)
        .setContentTitle("運転モード中")
        .setContentText(text)
        .setOngoing(true)
        .setContentIntent(PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .addAction(0, "停止", PendingIntent.getService(this, 2, Intent(this, DriveService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE))
        .build()

    override fun onDestroy() {
        try { lm?.removeUpdates(this) } catch (_: Exception) {}
        lm = null
        tts?.stop(); tts?.shutdown(); tts = null
        tone?.release(); tone = null
        running.value = false
        speedKmh.value = null
        super.onDestroy()
    }

    // 古いAndroid向け（必須メソッド）
    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}
}
