package com.roubao.autopilot.schedule

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.roubao.autopilot.controller.AccessibilityBridge
import com.roubao.autopilot.controller.AdbBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 后台持久化权限检测与引导跳转。
 *
 * 引导步骤（顺序即用户定稿）：无障碍 → 电池白名单 → 自启动 → 通知权限 → 精确闹钟。
 * 前四步里自启动没有系统 API 可检测（各品牌私有），用「去设置后返回即视为完成」
 * 并在本地记标记；其余步骤全部真实检测，回到伴语自动推进。
 */
enum class PersistenceStep(val title: String, val why: String) {
    ACCESSIBILITY(
        "开启无障碍服务",
        "无障碍是系统绑定的服务：伴语进程被系统清理后，系统会自动把它重新拉起来，这是后台持久化的复活锚点。"
    ),
    BATTERY(
        "允许后台运行（电池白名单）",
        "把伴语加入电池优化白名单，国产系统才不会为了省电把后台进程清掉，定时任务才能准时跑。"
    ),
    AUTOSTART(
        "开启自启动并锁定任务",
        "允许伴语开机自启动，重启后闹钟自动恢复；再到最近任务里把伴语锁定，清理后台时不会被误杀。"
    ),
    NOTIFICATION(
        "允许发送通知",
        "定时任务执行完靠通知把结果发给你，没有通知权限结果只能躺在会话里。"
    ),
    EXACT_ALARM(
        "允许精确闹钟",
        "精确闹钟保证任务在你设定的时间准时执行（比如早上 6:00），而不是被系统推迟。"
    )
}

object Persistence {

    private const val PREFS = "persistence"
    private const val KEY_AUTOSTART_DONE = "autostart_done"

    fun isStepDone(context: Context, step: PersistenceStep): Boolean = when (step) {
        PersistenceStep.ACCESSIBILITY -> AccessibilityBridge.isEnabled(context)
        PersistenceStep.BATTERY -> {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            pm.isIgnoringBatteryOptimizations(context.packageName)
        }
        PersistenceStep.AUTOSTART ->
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_AUTOSTART_DONE, false)
        PersistenceStep.NOTIFICATION ->
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        PersistenceStep.EXACT_ALARM -> TaskScheduler.canScheduleExact(context)
    }

    fun allDone(context: Context): Boolean =
        PersistenceStep.entries.all { isStepDone(context, it) }

    fun firstUndone(context: Context): PersistenceStep? =
        PersistenceStep.entries.firstOrNull { !isStepDone(context, it) }

    fun markAutostartDone(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_AUTOSTART_DONE, true).apply()
    }

    /** 跳到对应系统设置页。返回 false 表示没找到可用页面（已兜底到应用详情）。 */
    fun openStepSettings(context: Context, step: PersistenceStep) {
        val intent = when (step) {
            PersistenceStep.ACCESSIBILITY ->
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            PersistenceStep.BATTERY -> Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}")
            )
            PersistenceStep.AUTOSTART -> autostartIntent(context)
            PersistenceStep.NOTIFICATION -> Intent(
                Settings.ACTION_APP_NOTIFICATION_SETTINGS
            ).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            PersistenceStep.EXACT_ALARM -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Intent(
                        Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:${context.packageName}")
                    )
                } else {
                    appDetailsIntent(context)
                }
            }
        }
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            try {
                context.startActivity(
                    appDetailsIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
            }
        }
    }

    private fun appDetailsIntent(context: Context) = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${context.packageName}")
    )

    /**
     * 各品牌自启动设置页（公开的组件名事实，逐个尝试，失败兜底应用详情）。
     * 华为/荣耀、OPPO/一加/realme、小米/红米、vivo、魅族、三星。
     */
    private fun autostartIntent(context: Context): Intent {
        val brand = Build.MANUFACTURER.lowercase()
        val candidates: List<ComponentName> = when {
            brand.contains("huawei") || brand.contains("honor") -> listOf(
                ComponentName(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
                ),
                ComponentName(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.optimize.process.ProtectActivity"
                )
            )
            brand.contains("oppo") || brand.contains("oneplus") || brand.contains("realme") -> listOf(
                ComponentName(
                    "com.coloros.safecenter",
                    "com.coloros.safecenter.permission.startup.StartupAppListActivity"
                ),
                ComponentName(
                    "com.oppo.safe",
                    "com.oppo.safe.permission.startup.StartupAppListActivity"
                ),
                ComponentName(
                    "com.coloros.safecenter",
                    "com.coloros.safecenter.startupapp.StartupAppListActivity"
                )
            )
            brand.contains("xiaomi") || brand.contains("redmi") -> listOf(
                ComponentName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
            )
            brand.contains("vivo") -> listOf(
                ComponentName(
                    "com.vivo.permissionmanager",
                    "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"
                ),
                ComponentName(
                    "com.iqoo.secure",
                    "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"
                )
            )
            brand.contains("meizu") -> listOf(
                ComponentName(
                    "com.meizu.safe",
                    "com.meizu.safe.permission.SmartBGActivity"
                )
            )
            brand.contains("samsung") -> listOf(
                ComponentName(
                    "com.samsung.android.lool",
                    "com.samsung.android.sm.ui.battery.BatteryActivity"
                )
            )
            else -> emptyList()
        }
        for (component in candidates) {
            val intent = Intent().setComponent(component)
            if (context.packageManager.resolveActivity(intent, 0) != null) {
                return intent
            }
        }
        return appDetailsIntent(context)
    }

    /**
     * ADB 通道持久化：已有 ADB 无线调试连接时，用 shell 权限直接把保活相关
     * 权限/白名单配好，省去手动引导。实际能做的：
     * - 电池优化白名单（deviceidle whitelist）
     * - 通知权限授予（pm grant POST_NOTIFICATIONS）
     * - 后台运行 appop 放行（RUN_IN_BACKGROUND / RUN_ANY_IN_BACKGROUND）
     * - 精确闹钟 appop 放行（SCHEDULE_EXACT_ALARM，部分机型有效）
     * 做不到的：无障碍开启（需用户在设置里确认，ADB 改 secure 设置在多数机型
     * 被限制且不稳定，不做）、各品牌自启动开关（私有数据库，无通用命令）。
     *
     * @return 每条命令的结果说明列表；ADB 未连接返回 null。
     */
    suspend fun applyViaAdb(context: Context): List<String>? = withContext(Dispatchers.IO) {
        if (!AdbBridge.isConnected() && !AdbBridge.ensureConnected()) return@withContext null
        val pkg = context.packageName
        val commands = listOf(
            "dumpsys deviceidle whitelist +$pkg" to "电池白名单",
            "pm grant $pkg android.permission.POST_NOTIFICATIONS" to "通知权限",
            "appops set $pkg RUN_IN_BACKGROUND allow" to "后台运行",
            "appops set $pkg RUN_ANY_IN_BACKGROUND allow" to "后台运行（任意）",
            "appops set $pkg SCHEDULE_EXACT_ALARM allow" to "精确闹钟"
        )
        commands.map { (cmd, label) ->
            val out = try {
                AdbBridge.exec(cmd).trim()
            } catch (e: Exception) {
                "失败：${e.message}"
            }
            if (out.isEmpty() || out.contains("Added", true) || out.contains("allow", true)) {
                "$label：已设置"
            } else {
                "$label：$out"
            }
        }
    }
}
