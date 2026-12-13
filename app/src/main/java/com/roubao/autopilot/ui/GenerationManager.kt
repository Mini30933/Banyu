package com.roubao.autopilot.ui

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import com.roubao.autopilot.MainActivity
import com.roubao.autopilot.R
import com.roubao.autopilot.data.ChatMessage
import com.roubao.autopilot.data.ChatSession
import com.roubao.autopilot.schedule.GenerationService
import com.roubao.autopilot.schedule.KeepAliveService
import com.roubao.autopilot.vlm.VLMClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 对话运行时状态（App 级单例，不随页面销毁）。
 *
 * 之前会话/消息/流式状态都存在 ChatScreen 的 remember 里：切到设置页
 * ChatScreen 被销毁，状态全丢；生成协程绑 rememberCoroutineScope，
 * 页面销毁即被取消——这就是「生成中切设置页/退出就断」的根源。
 *
 * 现在状态上提到这里，ChatScreen 只是它的视图：页面销毁重建后
 * 直接复用同一份状态，生成在后台继续，回来能看到实时进度。
 * 进程被杀（划掉后台/强行停止）时状态自然消失，重启从落盘数据加载。
 */
object ChatRuntime {
    /** 是否已从落盘数据初始化过（进程存活期间只初始化一次） */
    var initialized = false

    var sessions by mutableStateOf<List<ChatSession>>(emptyList())
    var currentId by mutableStateOf<String?>(null)
    var messages by mutableStateOf<List<ChatMessage>>(emptyList())
    var summary by mutableStateOf("")
    var coveredCount by mutableStateOf(0)

    /** 列表滚动状态也上提：切页回来保持原位置，不跳顶不跳底 */
    val listState = LazyListState()

    /** 已播过入场动画的消息 key（切页回来不重播，避免整屏闪烁） */
    val seenMessageKeys: MutableSet<String> = mutableSetOf()

    /** 上次已自动定位到底部的会话（避免切页回来重复强制拉底） */
    var lastOpenedSessionId: String? = null
}

/**
 * 生成任务管理器（App 级作用域）。
 *
 * 流式请求跑在这里的作用域里，与 UI 生命周期完全解耦：
 * 切设置页、按主页/返回退出（不划后台）、息屏都不中断；
 * 生成期间拉起前台服务保进程优先级（保活服务已开时不重复拉，
 * 避免两条常驻通知刷屏）；生成完若 App 在后台，发一条低调的
 * 完成通知，点开回到对话。划掉后台/强行停止属系统杀进程，不保证。
 */
object GenerationManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // 流式中间状态（ChatScreen 直接委托读取，页面重建后无缝续上）
    var isSending by mutableStateOf(false)
    var streamingContent by mutableStateOf("")
    var streamingReasoning by mutableStateOf("")
    var searchingNote by mutableStateOf<String?>(null)
    var streamingSources by mutableStateOf<List<String>>(emptyList())

    var job: Job? = null
    var activeClient: VLMClient? = null
    var stopRequested = false

    /** App 是否在前台（MainActivity onStart/onStop 维护） */
    @Volatile
    var appInForeground = false

    /** 对话页是否正在显示（ChatScreen DisposableEffect 维护） */
    @Volatile
    var chatVisible = false

    /** 生成在用户不在对话页时完成：回来后亮回到底部红点 */
    var finishedUnseen by mutableStateOf(false)

    /**
     * 在 App 级作用域启动一轮生成。block 内部负责 isSending 等状态
     * 与落盘；这里负责前台服务保活与后台完成通知。
     */
    fun launch(context: Context, block: suspend () -> Unit) {
        val appContext = context.applicationContext
        job = scope.launch {
            // 生成期间保进程优先级；保活服务已开则它已是前台级别，不重复拉
            val startedService = !KeepAliveService.isEnabled(appContext)
            if (startedService) GenerationService.start(appContext)
            try {
                block()
            } finally {
                if (startedService) GenerationService.stop(appContext)
                if (!chatVisible) {
                    // 用户不在对话页（设置页/桌面/息屏）时生成完：标记未读，
                    // 回到对话页亮红点；App 在后台再补一条完成通知
                    finishedUnseen = true
                    if (!appInForeground && !stopRequested) {
                        notifyFinished(appContext)
                    }
                }
            }
        }
    }

    private fun notifyFinished(context: Context) {
        try {
            ensureChannel(context)
            val pi = PendingIntent.getActivity(
                context, 1,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("伴语")
                .setContentText("回复已生成，点开查看")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(FINISHED_NOTIFICATION_ID, notification)
        } catch (_: Exception) {
            // 通知权限未授予等情况静默，不影响生成本身
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID, "生成回复", NotificationManager.IMPORTANCE_LOW
                ).apply { description = "后台生成回复的进度与完成提醒" }
            )
        }
    }

    const val CHANNEL_ID = "banyu_generation"
    private const val FINISHED_NOTIFICATION_ID = 4203
}
