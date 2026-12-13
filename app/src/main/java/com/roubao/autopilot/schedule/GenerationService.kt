package com.roubao.autopilot.schedule

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.roubao.autopilot.MainActivity
import com.roubao.autopilot.R
import com.roubao.autopilot.ui.GenerationManager

/**
 * 生成回复期间的前台服务：模型输出/思考时把进程优先级拉到前台级别，
 * 用户切设置页、退桌面、息屏都不会被系统冻结或清掉，流式请求继续跑。
 * 生成结束即停。保活服务（KeepAliveService）已开时不启动本服务，
 * 避免两条常驻通知。
 */
class GenerationService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
        val pi = PendingIntent.getActivity(
            this, 2,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, GenerationManager.CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("伴语正在生成回复")
            .setContentText("切到后台也不会中断，生成完会提醒你")
            .setContentIntent(pi)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setShowWhen(false)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            // 前台服务启动受限时静默退出：生成协程在 App 作用域照常跑，
            // 只是少一层进程优先级保护
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 生成任务由 GenerationManager 持有，服务被杀不自动重启
        // （重启也恢复不了已断的网络流），下一次生成再拉起
        return START_NOT_STICKY
    }

    companion object {
        private const val NOTIFICATION_ID = 4202

        fun start(context: Context) {
            try {
                val intent = Intent(context, GenerationService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, GenerationService::class.java))
            } catch (_: Exception) {
            }
        }

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(GenerationManager.CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        GenerationManager.CHANNEL_ID, "生成回复",
                        NotificationManager.IMPORTANCE_LOW
                    ).apply { description = "后台生成回复的进度与完成提醒" }
                )
            }
        }
    }
}
