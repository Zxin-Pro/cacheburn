package io.github.zxinpro.cacheburn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 前台保活 + 通知栏实时状态（缓存率 / 请求数 / token）+ 通知栏「停止」按钮。
 */
class BurnService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        if (nm != null) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "CacheBurn 运行状态",
                NotificationManager.IMPORTANCE_LOW
            )
            ch.description = "空转保活通知"
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            BurnEngine.stop()
            stopSelf()
            return START_NOT_STICKY
        }
        if (BurnEngine.state.value != EngineState.RUNNING) {
            stopSelf()
            return START_NOT_STICKY
        }
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification("高缓存率 Token 焚烧炉运行中"),
            foregroundType(),
        )

        if (observeJob == null) {
            observeJob = serviceScope.launch {
                combine(BurnEngine.state, BurnEngine.stats) { st, s -> st to s }
                    .map { (st, s) ->
                        if (st == EngineState.PAUSED) {
                            "已暂停 · 缓存率 ${(s.cacheRate * 100).toInt()}% · ${s.requests} 次"
                        } else {
                            "缓存率 ${(s.cacheRate * 100).toInt()}% · ${s.requests} 次 · ${fmtTokens(s.totalTokens)} tok"
                        }
                    }
                    .distinctUntilChanged()
                    .collect { text ->
                        val nm = getSystemService(NotificationManager::class.java)
                        nm?.notify(NOTIFICATION_ID, buildNotification(text))
                    }
            }
        }
        return START_STICKY
    }

    private fun foregroundType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }

    private fun buildNotification(text: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_burn)
            .setContentTitle("CacheBurn 正在空转")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(contentIntent())
            .addAction(R.drawable.ic_stop, "停止", stopIntent())
            .build()

    private fun contentIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun stopIntent(): PendingIntent = PendingIntent.getService(
        this,
        1,
        Intent(this, BurnService::class.java).setAction(ACTION_STOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun fmtTokens(n: Long): String = when {
        n >= 1_000_000L -> String.format(Locale.US, "%.2fM", n / 1_000_000.0)
        n >= 1_000L -> String.format(Locale.US, "%.1fk", n / 1_000.0)
        else -> n.toString()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "cacheburn_service"
        const val NOTIFICATION_ID = 1001
        const val ACTION_STOP = "io.github.zxinpro.cacheburn.action.STOP"
    }
}
