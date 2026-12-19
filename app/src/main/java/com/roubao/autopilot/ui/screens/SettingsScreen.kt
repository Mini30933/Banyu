package com.roubao.autopilot.ui.screens

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.roubao.autopilot.BuildConfig
import com.roubao.autopilot.R
import com.roubao.autopilot.controller.AccessibilityBridge
import com.roubao.autopilot.controller.AdbBridge
import com.roubao.autopilot.data.ApiProvider
import com.roubao.autopilot.data.AppSettings
import com.roubao.autopilot.data.ControlMode
import com.roubao.autopilot.data.ChatSession
import com.roubao.autopilot.data.ChatExporter
import com.roubao.autopilot.data.ChatRepository
import com.roubao.autopilot.data.DeepSeekImporter
import com.roubao.autopilot.data.ExportFormat
import com.roubao.autopilot.data.contextSourceFor
import com.roubao.autopilot.data.contextTokensFor
import com.roubao.autopilot.ui.iosClickable
import com.roubao.autopilot.ui.theme.BaoziTheme
import com.roubao.autopilot.ui.theme.ThemeMode
import com.roubao.autopilot.utils.CrashHandler

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onBack: () -> Unit = {},
    onUpdateApiKey: (String) -> Unit,
    onUpdateBaseUrl: (String) -> Unit,
    onUpdateModel: (String) -> Unit,
    onUpdateCachedModels: (List<String>) -> Unit,
    onUpdateThemeMode: (ThemeMode) -> Unit,
    onUpdateMaxSteps: (Int) -> Unit,
    onUpdateAutoTimeoutPauseSeconds: (Int) -> Unit,
    onUpdateRootModeEnabled: (Boolean) -> Unit,
    onUpdateSuCommandEnabled: (Boolean) -> Unit,
    onUpdateControlMode: (ControlMode) -> Unit,
    onUpdateCustomSystemPrompt: (String) -> Unit,
    onUpdateCompressionModel: (String) -> Unit,
    onUpdateCompressionTriggerPercent: (Int) -> Unit,
    onUpdateCompressionKeepPercent: (Int) -> Unit,
    onUpdateModelContextLength: (Int) -> Unit,
    onClearLongTermMemory: () -> Unit,
    onSelectProvider: (ApiProvider) -> Unit,
    shizukuAvailable: Boolean,
    shizukuPrivilegeLevel: String = "ADB", // "ADB", "ROOT", "NONE"
    onFetchModels: ((onSuccess: (List<String>) -> Unit, onError: (String) -> Unit) -> Unit)? = null,
    onCheckUpdate: (() -> Unit)? = null
) {
    val colors = BaoziTheme.colors
    var showApiKeyDialog by remember { mutableStateOf(false) }
    var showModelDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showMaxStepsDialog by remember { mutableStateOf(false) }
    var showAutoTimeoutDialog by remember { mutableStateOf(false) }
    var sponsorPreview by remember { mutableStateOf<SponsorCode?>(null) }
    var showBaseUrlDialog by remember { mutableStateOf(false) }
    var showShizukuHelpDialog by remember { mutableStateOf(false) }
    var showOverlayHelpDialog by remember { mutableStateOf(false) }
    var showRootModeWarningDialog by remember { mutableStateOf(false) }
    var showSuCommandWarningDialog by remember { mutableStateOf(false) }
    var showControlModeDialog by remember { mutableStateOf(false) }
    var showSystemPromptDialog by remember { mutableStateOf(false) }
    var showMemoryDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var showExportAllDialog by remember { mutableStateOf(false) }
    var showCompressionModelDialog by remember { mutableStateOf(false) }
    var showCompressionRatioDialog by remember { mutableStateOf(false) }
    var showContextLengthDialog by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showScheduledTasks by remember { mutableStateOf(false) }
    var showPersistenceGuide by remember { mutableStateOf(false) }

    // 无障碍服务开启状态（从系统设置返回时刷新）
    val context = LocalContext.current
    var accessibilityEnabled by remember { mutableStateOf(AccessibilityBridge.isEnabled(context)) }
    DisposableEffect(context) {
        val activity = context as? ComponentActivity
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                accessibilityEnabled = AccessibilityBridge.isEnabled(context)
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // 顶部标题（居中 + 左侧圆形返回键，仿 DeepSeek 设置页）
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(colors.backgroundCard)
                        .align(Alignment.CenterStart)
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowLeft,
                        contentDescription = "返回",
                        tint = colors.textPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Text(
                    text = "设置",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
            }
        }

        // 外观设置分组
        item {
            SettingsSection(title = "外观")
        }

        // 主题模式设置
        item {
            SettingsItem(
                icon = if (colors.isDark) Icons.Default.Star else Icons.Outlined.Star,
                title = "主题模式",
                subtitle = when (settings.themeMode) {
                    ThemeMode.LIGHT -> "浅色模式"
                    ThemeMode.DARK -> "深色模式"
                    ThemeMode.SYSTEM -> "跟随系统"
                },
                onClick = { showThemeDialog = true }
            )
        }

        // 执行设置分组
        item {
            SettingsSection(title = "执行设置")
        }

        // 最大步数设置
        item {
            SettingsItem(
                icon = Icons.Default.Settings,
                title = "最大执行步数",
                subtitle = "${settings.maxSteps} 步",
                onClick = { showMaxStepsDialog = true }
            )
        }

        // 自动超时暂停：预设或自定义秒数，作用于操控任务与定时任务
        item {
            SettingsItem(
                icon = Icons.Default.Settings,
                title = "自动超时暂停",
                subtitle = if (settings.autoTimeoutPauseSeconds <= 0) "已关闭" else "${settings.autoTimeoutPauseSeconds} 秒",
                onClick = { showAutoTimeoutDialog = true }
            )
        }

        // 控制方式设置
        item {
            SettingsItem(
                icon = Icons.Default.Build,
                title = "控制方式",
                subtitle = when (settings.controlMode) {
                    ControlMode.SHIZUKU -> "Shizuku"
                    ControlMode.ACCESSIBILITY -> "无障碍"
                    ControlMode.ADB -> "ADB（无线调试）"
                },
                onClick = { showControlModeDialog = true }
            )
        }

        // 无障碍服务入口（无障碍模式时显示）
        if (settings.controlMode == ControlMode.ACCESSIBILITY) {
            item {
                SettingsItem(
                    icon = Icons.Default.Settings,
                    title = "无障碍服务",
                    subtitle = if (accessibilityEnabled) "已开启" else "未开启，点击前往开启",
                    onClick = {
                        context.startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                )
            }
        }

        // ADB 连接管理（ADB 模式时显示）
        if (settings.controlMode == ControlMode.ADB) {
            item {
                AdbSettingsCard()
            }
        }

        // 系统提示词设置
        item {
            SettingsItem(
                icon = Icons.Default.Info,
                title = "角色设定（系统提示词）",
                subtitle = if (settings.customSystemPrompt.isBlank()) "使用默认提示词" else "已自定义",
                onClick = { showSystemPromptDialog = true }
            )
        }

        // 长期记忆设置
        item {
            SettingsItem(
                icon = Icons.Default.Star,
                title = "长期记忆",
                subtitle = if (settings.longTermMemory.isBlank()) "暂无记录" else "已保存，角色会记住之前的互动",
                onClick = { showMemoryDialog = true }
            )
        }

        // 导入聊天记录（DeepSeek 导出包）
        item {
            SettingsItem(
                icon = Icons.Default.AddCircle,
                title = "导入聊天记录",
                subtitle = "导入 DeepSeek 导出的数据包，接着原来的对话继续聊",
                onClick = { showImportDialog = true }
            )
        }

        // 导出全部聊天记录（Markdown / JSON / DeepSeek 格式）
        item {
            SettingsItem(
                icon = Icons.Default.AddCircle,
                title = "导出全部聊天记录",
                subtitle = "把所有对话导出成文件保存或分享",
                onClick = { showExportAllDialog = true }
            )
        }

        // 对话压缩分组
        item {
            SettingsSection(title = "对话压缩")
        }

        item {
            SettingsItem(
                icon = Icons.Default.Settings,
                title = "压缩模型",
                subtitle = if (settings.compressionModel.isBlank()) "跟随对话模型" else settings.compressionModel,
                onClick = { showCompressionModelDialog = true }
            )
        }

        item {
            SettingsItem(
                icon = Icons.Default.Settings,
                title = "压缩时机与保留",
                subtitle = "达到上下文 ${settings.compressionTriggerPercent}% 时提示压缩，保留最新 ${settings.compressionKeepPercent}%",
                onClick = { showCompressionRatioDialog = true }
            )
        }

        item {
            SettingsItem(
                icon = Icons.Default.Settings,
                title = "模型上下文长度",
                subtitle = if (settings.modelContextLength > 0) "手动设置：${settings.modelContextLength / 1000}K tokens" else "自动识别：${settings.contextTokensFor(settings.model) / 1000}K tokens（${settings.contextSourceFor(settings.model)}）",
                onClick = { showContextLengthDialog = true }
            )
        }

        // Shizuku 高级设置分组（仅在 Shizuku 可用时显示）
        if (shizukuAvailable) {
            item {
                SettingsSection(title = "Shizuku 高级选项")
            }

            // 显示当前权限级别
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = colors.backgroundCard)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    when (shizukuPrivilegeLevel) {
                                        "ROOT" -> colors.error.copy(alpha = 0.15f)
                                        else -> colors.primary.copy(alpha = 0.15f)
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Info,
                                contentDescription = null,
                                tint = when (shizukuPrivilegeLevel) {
                                    "ROOT" -> colors.error
                                    else -> colors.primary
                                },
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "当前权限级别",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.textPrimary
                            )
                            Text(
                                text = when (shizukuPrivilegeLevel) {
                                    "ROOT" -> "Root 模式 (UID 0)"
                                    "ADB" -> "ADB 模式 (UID 2000)"
                                    else -> "未连接"
                                },
                                fontSize = 13.sp,
                                color = when (shizukuPrivilegeLevel) {
                                    "ROOT" -> colors.error
                                    else -> colors.textSecondary
                                },
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Root 模式开关（仅在 Shizuku 以 Root 权限运行时可用）
            item {
                val isShizukuRoot = shizukuPrivilegeLevel == "ROOT"
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = colors.backgroundCard)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isShizukuRoot) colors.error.copy(alpha = 0.15f)
                                    else colors.textHint.copy(alpha = 0.15f)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = if (isShizukuRoot) colors.error else colors.textHint,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Root 模式",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (isShizukuRoot) colors.textPrimary else colors.textHint
                            )
                            Text(
                                text = when {
                                    !isShizukuRoot -> "需要 Shizuku 以 Root 权限运行"
                                    settings.rootModeEnabled -> "已启用高级权限"
                                    else -> "启用后可使用 Root 功能"
                                },
                                fontSize = 13.sp,
                                color = when {
                                    !isShizukuRoot -> colors.textHint
                                    settings.rootModeEnabled -> colors.error
                                    else -> colors.textSecondary
                                },
                                maxLines = 1
                            )
                        }
                        Switch(
                            checked = settings.rootModeEnabled,
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    showRootModeWarningDialog = true
                                } else {
                                    onUpdateRootModeEnabled(false)
                                }
                            },
                            enabled = isShizukuRoot,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = colors.error,
                                checkedTrackColor = colors.error.copy(alpha = 0.5f),
                                uncheckedThumbColor = colors.textHint,
                                uncheckedTrackColor = colors.backgroundInput,
                                disabledCheckedThumbColor = colors.textHint,
                                disabledCheckedTrackColor = colors.backgroundInput,
                                disabledUncheckedThumbColor = colors.textHint.copy(alpha = 0.5f),
                                disabledUncheckedTrackColor = colors.backgroundInput.copy(alpha = 0.5f)
                            )
                        )
                    }
                }
            }

            // su -c 开关（仅在 Root 模式开启时显示）
            if (settings.rootModeEnabled) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = colors.backgroundCard)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.error.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = colors.error,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "允许 su -c 命令",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textPrimary
                                )
                                Text(
                                    text = if (settings.suCommandEnabled) "AI 可执行 Root 命令" else "禁止执行 su -c",
                                    fontSize = 13.sp,
                                    color = if (settings.suCommandEnabled) colors.error else colors.textSecondary,
                                    maxLines = 1
                                )
                            }
                            Switch(
                                checked = settings.suCommandEnabled,
                                onCheckedChange = { enabled ->
                                    if (enabled) {
                                        showSuCommandWarningDialog = true
                                    } else {
                                        onUpdateSuCommandEnabled(false)
                                    }
                                },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = colors.error,
                                    checkedTrackColor = colors.error.copy(alpha = 0.5f),
                                    uncheckedThumbColor = colors.textHint,
                                    uncheckedTrackColor = colors.backgroundInput
                                )
                            )
                        }
                    }
                }
            }
        }

        // API 设置分组
        item {
            SettingsSection(title = "API 配置")
        }

        // Base URL 设置
        item {
            SettingsItem(
                icon = Icons.Default.Settings,
                title = "API 服务商",
                subtitle = settings.currentProvider.name,
                onClick = { showBaseUrlDialog = true }
            )
        }

        // API Key 设置
        item {
            SettingsItem(
                icon = Icons.Default.Lock,
                title = "API Key",
                subtitle = if (settings.apiKey.isNotEmpty()) "已设置 (${maskApiKey(settings.apiKey)})" else "未设置",
                onClick = { showApiKeyDialog = true }
            )
        }

        // 模型设置
        item {
            SettingsItem(
                icon = Icons.Default.Build,
                title = "模型",
                subtitle = settings.model,
                onClick = { showModelDialog = true }
            )
        }

        // 反馈分组
        item {
            SettingsSection(title = "反馈与调试")
        }

        item {
            val context = LocalContext.current
            val logStats = remember { mutableStateOf(CrashHandler.getLogStats(context)) }

            SettingsItem(
                icon = Icons.Default.Info,
                title = "导出日志",
                subtitle = logStats.value,
                onClick = {
                    CrashHandler.shareLogs(context)
                }
            )
        }

        item {
            val context = LocalContext.current
            var showClearDialog by remember { mutableStateOf(false) }

            SettingsItem(
                icon = Icons.Default.Close,
                title = "清除日志",
                subtitle = "删除所有本地日志文件",
                onClick = { showClearDialog = true }
            )

            if (showClearDialog) {
                AlertDialog(
                    onDismissRequest = { showClearDialog = false },
                    containerColor = BaoziTheme.colors.backgroundCard,
                    title = { Text("确认清除", color = BaoziTheme.colors.textPrimary) },
                    text = { Text("确定要删除所有日志文件吗？", color = BaoziTheme.colors.textSecondary) },
                    confirmButton = {
                        TextButton(onClick = {
                            CrashHandler.clearLogs(context)
                            showClearDialog = false
                            android.widget.Toast.makeText(context, "日志已清除", android.widget.Toast.LENGTH_SHORT).show()
                        }) {
                            Text("确定", color = BaoziTheme.colors.error)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showClearDialog = false }) {
                            Text("取消", color = BaoziTheme.colors.textSecondary)
                        }
                    }
                )
            }
        }

        // 帮助分组
        item {
            SettingsSection(title = "帮助")
        }

        item {
            SettingsItem(
                icon = Icons.Default.Info,
                title = "Shizuku 使用指南",
                subtitle = "了解如何安装和配置 Shizuku",
                onClick = { showShizukuHelpDialog = true }
            )
        }

        item {
            SettingsItem(
                icon = Icons.Default.Settings,
                title = "悬浮窗权限说明",
                subtitle = "了解为什么需要悬浮窗权限",
                onClick = { showOverlayHelpDialog = true }
            )
        }

        // 定时任务分组
        item {
            SettingsSection(title = "定时任务")
        }

        item {
            SettingsItem(
                icon = Icons.Default.Star,
                title = "定时任务",
                subtitle = "到点自动执行并发通知",
                onClick = {
                    // 持久化权限未齐时先自动弹出引导页，齐了直接进任务页
                    if (com.roubao.autopilot.schedule.Persistence.allDone(context)) {
                        showScheduledTasks = true
                    } else {
                        showPersistenceGuide = true
                    }
                }
            )
        }

        // 关于分组
        item {
            SettingsSection(title = "关于")
        }

        item {
            SettingsItem(
                icon = Icons.Default.Info,
                title = "版本",
                subtitle = BuildConfig.VERSION_NAME,
                onClick = { showAbout = true }
            )
        }

        item {
            SettingsItem(
                icon = Icons.Default.Star,
                title = "检查更新",
                subtitle = "",
                onClick = { onCheckUpdate?.invoke() }
            )
        }

        item {
            SettingsItem(
                icon = Icons.Default.Build,
                title = "肉包 Autopilot",
                subtitle = "基于视觉语言模型的 Android 自动化工具",
                onClick = { }
            )
        }

        // 赞助作者（设置页最下面）
        item {
            SettingsSection(title = "赞助作者")
        }

        item {
            SponsorAuthorCard(onPreview = { sponsorPreview = it })
        }

        // 底部间距
        item {
            Spacer(modifier = Modifier.height(32.dp))
        }
    }

    // 主题选择对话框
    if (showThemeDialog) {
        ThemeSelectDialog(
            currentTheme = settings.themeMode,
            onDismiss = { showThemeDialog = false },
            onSelect = {
                onUpdateThemeMode(it)
                showThemeDialog = false
            }
        )
    }

    // 最大步数设置对话框
    if (showMaxStepsDialog) {
        MaxStepsDialog(
            currentSteps = settings.maxSteps,
            onDismiss = { showMaxStepsDialog = false },
            onConfirm = {
                onUpdateMaxSteps(it)
                showMaxStepsDialog = false
            }
        )
    }

    // 自动超时暂停对话框
    if (showAutoTimeoutDialog) {
        AutoTimeoutPauseDialog(
            currentSeconds = settings.autoTimeoutPauseSeconds,
            onDismiss = { showAutoTimeoutDialog = false },
            onConfirm = {
                onUpdateAutoTimeoutPauseSeconds(it)
                showAutoTimeoutDialog = false
            }
        )
    }

    // 赞助码大图预览（可保存到相册后用对应 App 扫码）
    sponsorPreview?.let { code ->
        SponsorCodeDialog(
            code = code,
            onDismiss = { sponsorPreview = null }
        )
    }

    // 控制方式选择对话框
    if (showControlModeDialog) {
        ControlModeDialog(
            currentMode = settings.controlMode,
            onDismiss = { showControlModeDialog = false },
            onSelect = {
                onUpdateControlMode(it)
                showControlModeDialog = false
            }
        )
    }

    // 系统提示词编辑对话框
    if (showSystemPromptDialog) {
        SystemPromptDialog(
            currentPrompt = settings.customSystemPrompt,
            onDismiss = { showSystemPromptDialog = false },
            onConfirm = {
                onUpdateCustomSystemPrompt(it)
                showSystemPromptDialog = false
            }
        )
    }

    // 导入聊天记录对话框
    if (showImportDialog) {
        ImportChatDialog(
            onDismiss = { showImportDialog = false }
        )
    }

    // 导出全部聊天记录：选格式后走系统分享
    if (showExportAllDialog) {
        AlertDialog(
            onDismissRequest = { showExportAllDialog = false },
            containerColor = colors.backgroundCard,
            title = { Text("导出全部聊天记录", color = colors.textPrimary) },
            text = {
                Column {
                    Text(
                        "选择导出格式，生成后通过系统分享保存或发送。",
                        color = colors.textSecondary,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    ExportFormat.values().forEach { format ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    val sessions = ChatRepository(context).loadSessions()
                                    if (sessions.isEmpty()) {
                                        android.widget.Toast.makeText(
                                            context, "还没有聊天记录可导出",
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    } else {
                                        ChatExporter.share(
                                            context, sessions, format, "伴语聊天记录"
                                        )
                                    }
                                    showExportAllDialog = false
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = format.label,
                                fontSize = 15.sp,
                                color = colors.textPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = when (format) {
                                    ExportFormat.MARKDOWN -> "直接阅读"
                                    ExportFormat.JSON -> "通用数据"
                                    ExportFormat.DEEPSEEK -> "可再导回伴语"
                                },
                                fontSize = 12.sp,
                                color = colors.textHint
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showExportAllDialog = false }) {
                    Text("取消", color = colors.textSecondary)
                }
            }
        )
    }

    // 压缩模型对话框
    if (showCompressionModelDialog) {
        CompressionModelDialog(
            currentModel = settings.compressionModel,
            chatModel = settings.model,
            cachedModels = settings.cachedModels,
            onDismiss = { showCompressionModelDialog = false },
            onConfirm = {
                onUpdateCompressionModel(it)
                showCompressionModelDialog = false
            }
        )
    }

    // 压缩时机与保留对话框
    if (showCompressionRatioDialog) {
        CompressionRatioDialog(
            triggerPercent = settings.compressionTriggerPercent,
            keepPercent = settings.compressionKeepPercent,
            onDismiss = { showCompressionRatioDialog = false },
            onConfirm = { trigger, keep ->
                onUpdateCompressionTriggerPercent(trigger)
                onUpdateCompressionKeepPercent(keep)
                showCompressionRatioDialog = false
            }
        )
    }

    // 模型上下文长度对话框
    if (showContextLengthDialog) {
        ContextLengthDialog(
            manualLength = settings.modelContextLength,
            effectiveLength = settings.contextTokensFor(settings.model),
            source = settings.contextSourceFor(settings.model),
            modelName = settings.model,
            onDismiss = { showContextLengthDialog = false },
            onConfirm = {
                onUpdateModelContextLength(it)
                showContextLengthDialog = false
            }
        )
    }

    // 长期记忆对话框
    if (showMemoryDialog) {
        LongTermMemoryDialog(
            memory = settings.longTermMemory,
            onDismiss = { showMemoryDialog = false },
            onClear = {
                onClearLongTermMemory()
                showMemoryDialog = false
            }
        )
    }

    // API Key 编辑对话框
    if (showApiKeyDialog) {
        ApiKeyDialog(
            currentKey = settings.apiKey,
            onDismiss = { showApiKeyDialog = false },
            onConfirm = {
                onUpdateApiKey(it)
                showApiKeyDialog = false
            }
        )
    }

    // 模型选择对话框（合并了自定义输入和从 API 获取）
    if (showModelDialog) {
        ModelSelectDialogWithFetch(
            currentModel = settings.model,
            cachedModels = settings.cachedModels,
            hasApiKey = settings.apiKey.isNotEmpty(),
            onDismiss = { showModelDialog = false },
            onSelect = {
                onUpdateModel(it)
                showModelDialog = false
            },
            onFetchModels = onFetchModels,
            onUpdateCachedModels = onUpdateCachedModels
        )
    }

    // 服务商选择对话框
    if (showBaseUrlDialog) {
        ProviderSelectDialog(
            currentProviderId = settings.currentProviderId,
            customBaseUrl = settings.currentConfig.customBaseUrl,
            onDismiss = { showBaseUrlDialog = false },
            onSelectProvider = { provider ->
                onSelectProvider(provider)
                showBaseUrlDialog = false
            },
            onUpdateCustomUrl = { url ->
                onUpdateBaseUrl(url)
            }
        )
    }

    // Shizuku 帮助对话框
    if (showShizukuHelpDialog) {
        ShizukuHelpDialog(onDismiss = { showShizukuHelpDialog = false })
    }

    // 悬浮窗权限帮助对话框
    if (showOverlayHelpDialog) {
        OverlayHelpDialog(onDismiss = { showOverlayHelpDialog = false })
    }

    // Root 模式警告对话框
    if (showRootModeWarningDialog) {
        RootModeWarningDialog(
            onDismiss = { showRootModeWarningDialog = false },
            onConfirm = {
                onUpdateRootModeEnabled(true)
                showRootModeWarningDialog = false
            }
        )
    }

    // su -c 命令警告对话框
    if (showSuCommandWarningDialog) {
        SuCommandWarningDialog(
            onDismiss = { showSuCommandWarningDialog = false },
            onConfirm = {
                onUpdateSuCommandEnabled(true)
                showSuCommandWarningDialog = false
            }
        )
    }

    // 后台持久化引导页：整页盖在设置之上，全部完成自动进定时任务页
    if (showPersistenceGuide) {
        PersistenceGuideScreen(
            onBack = { showPersistenceGuide = false },
            onComplete = {
                showPersistenceGuide = false
                showScheduledTasks = true
            },
            onSkip = {
                showPersistenceGuide = false
                showScheduledTasks = true
            }
        )
    }

    // 定时任务页：整页盖在设置之上
    if (showScheduledTasks) {
        ScheduledTasksScreen(
            onBack = { showScheduledTasks = false }
        )
    }

    // 「关于伴语」页：整页盖在设置之上，返回即回到设置（滚动位置保留）
    if (showAbout) {
        AboutScreen(
            onBack = { showAbout = false },
            onCheckUpdate = onCheckUpdate
        )
    }
}

@Composable
fun SettingsSection(title: String) {
    val colors = BaoziTheme.colors
    Text(
        text = title,
        fontSize = 13.sp,
        color = colors.textSecondary,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 8.dp)
    )
}

@Composable
fun SettingsItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    trailing: @Composable (() -> Unit)? = null
) {
    val colors = BaoziTheme.colors
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 3.dp)
            .iosClickable(RoundedCornerShape(18.dp), onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = colors.backgroundCard)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 15.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.textPrimary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = title,
                fontSize = 16.sp,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.weight(1f))
            // 小字为空时不占位（v1.16：“检查更新”只留标题，不写来源）
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 14.sp,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 140.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            if (trailing != null) {
                trailing()
            } else {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.textHint,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}



@Composable
fun ThemeSelectDialog(
    currentTheme: ThemeMode,
    onDismiss: () -> Unit,
    onSelect: (ThemeMode) -> Unit
) {
    val colors = BaoziTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.backgroundCard,
        title = {
            Text("选择主题", color = colors.textPrimary)
        },
        text = {
            Column {
                listOf(
                    ThemeMode.LIGHT to "浅色模式",
                    ThemeMode.DARK to "深色模式",
                    ThemeMode.SYSTEM to "跟随系统"
                ).forEach { (mode, label) ->
                    val isSelected = mode == currentTheme
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSelect(mode) },
                        shape = RoundedCornerShape(8.dp),
                        color = if (isSelected) colors.primary.copy(alpha = 0.15f) else Color.Transparent
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .border(2.dp, colors.textHint, CircleShape)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = label,
                                fontSize = 14.sp,
                                color = if (isSelected) colors.primary else colors.textPrimary
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = colors.textSecondary)
            }
        }
    )
}

@Composable
fun ApiKeyDialog(
    currentKey: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val colors = BaoziTheme.colors
    var key by remember { mutableStateOf(currentKey) }
    var showKey by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.backgroundCard,
        title = {
            Text("API Key", color = colors.textPrimary)
        },
        text = {
            Column {
                Text(
                    text = "请输入您的 API Key",
                    fontSize = 14.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(bottom = 16.dp)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.backgroundInput)
                        .padding(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicTextField(
                            value = key,
                            onValueChange = { key = it },
                            textStyle = TextStyle(
                                color = colors.textPrimary,
                                fontSize = 14.sp
                            ),
                            cursorBrush = SolidColor(colors.primary),
                            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                            modifier = Modifier
                                .weight(1f)
                                .padding(12.dp)
                        )
                        TextButton(onClick = { showKey = !showKey }) {
                            Text(
                                text = if (showKey) "隐藏" else "显示",
                                fontSize = 12.sp,
                                color = colors.textHint
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(key) }) {
                Text("确定", color = colors.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.textSecondary)
            }
        }
    )
}


/**
 * 模型选择对话框（合并了自定义输入和从 API 获取）
 */
@Composable
fun ModelSelectDialogWithFetch(
    currentModel: String,
    cachedModels: List<String>,
    hasApiKey: Boolean,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
    onFetchModels: ((onSuccess: (List<String>) -> Unit, onError: (String) -> Unit) -> Unit)? = null,
    onUpdateCachedModels: (List<String>) -> Unit
) {
    val colors = BaoziTheme.colors
    val context = LocalContext.current
    var customModel by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }

    // 默认推荐模型
    val defaultModel = "qwen3-vl-plus"

    // 过滤后的模型列表
    val filteredModels = remember(cachedModels, searchQuery) {
        if (searchQuery.isBlank()) {
            cachedModels
        } else {
            cachedModels.filter { it.contains(searchQuery, ignoreCase = true) }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.backgroundCard,
        title = {
            Text("选择模型", color = colors.textPrimary)
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                // 默认推荐模型
                Text(
                    text = "推荐模型",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textHint,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                val isDefaultSelected = currentModel == defaultModel
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onSelect(defaultModel) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (isDefaultSelected) colors.primary.copy(alpha = 0.15f) else colors.backgroundInput
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isDefaultSelected) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .border(2.dp, colors.textHint, CircleShape)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = defaultModel,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (isDefaultSelected) colors.primary else colors.textPrimary
                            )
                            Text(
                                text = "阿里云通义千问视觉模型",
                                fontSize = 11.sp,
                                color = colors.textHint
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 自定义模型输入
                Text(
                    text = "自定义模型",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textHint,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.backgroundInput)
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                    ) {
                        if (customModel.isEmpty()) {
                            Text(
                                text = "输入模型名称，如 gpt-4o",
                                color = colors.textHint,
                                fontSize = 14.sp
                            )
                        }
                        BasicTextField(
                            value = customModel,
                            onValueChange = { customModel = it },
                            textStyle = TextStyle(
                                color = colors.textPrimary,
                                fontSize = 14.sp
                            ),
                            cursorBrush = SolidColor(colors.primary),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    // 确认按钮
                    Surface(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = customModel.isNotBlank()) {
                                onSelect(customModel.trim())
                            },
                        shape = RoundedCornerShape(12.dp),
                        color = if (customModel.isNotBlank()) colors.primary else colors.backgroundInput
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "确认",
                                tint = if (customModel.isNotBlank()) Color.White else colors.textHint,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 从 API 获取模型 - 更明显的按钮
                if (onFetchModels != null) {
                    Button(
                        onClick = {
                            if (!hasApiKey) {
                                android.widget.Toast.makeText(context, "请先设置 API Key", android.widget.Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            isLoading = true
                            onFetchModels(
                                { models ->
                                    isLoading = false
                                    onUpdateCachedModels(models)
                                    android.widget.Toast.makeText(context, "获取到 ${models.size} 个模型", android.widget.Toast.LENGTH_SHORT).show()
                                },
                                { error ->
                                    isLoading = false
                                    android.widget.Toast.makeText(context, "获取失败: $error", android.widget.Toast.LENGTH_SHORT).show()
                                }
                            )
                        },
                        enabled = !isLoading && hasApiKey,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            disabledContainerColor = colors.backgroundInput
                        )
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("获取中...", fontSize = 14.sp, color = Color.White)
                        } else {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = if (hasApiKey) Color.White else colors.textHint
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "从 API 获取可用模型",
                                fontSize = 14.sp,
                                color = if (hasApiKey) Color.White else colors.textHint
                            )
                        }
                    }

                    if (cachedModels.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(12.dp))

                        Text(
                            text = "API 模型列表 (${cachedModels.size})",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.textHint,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    // 搜索框（模型数量超过 10 个时显示）
                    if (cachedModels.size > 10) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.backgroundInput)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Search,
                                    contentDescription = null,
                                    tint = colors.textHint,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(modifier = Modifier.weight(1f)) {
                                    if (searchQuery.isEmpty()) {
                                        Text(
                                            text = "搜索模型...",
                                            color = colors.textHint,
                                            fontSize = 14.sp
                                        )
                                    }
                                    BasicTextField(
                                        value = searchQuery,
                                        onValueChange = { searchQuery = it },
                                        textStyle = TextStyle(
                                            color = colors.textPrimary,
                                            fontSize = 14.sp
                                        ),
                                        cursorBrush = SolidColor(colors.primary),
                                        modifier = Modifier.fillMaxWidth(),
                                        singleLine = true
                                    )
                                }
                                if (searchQuery.isNotEmpty()) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "清除",
                                        tint = colors.textHint,
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clickable { searchQuery = "" }
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }

                // 模型列表
                if (cachedModels.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (hasApiKey) "点击「从 API 获取」加载模型列表" else "请先设置 API Key",
                            fontSize = 13.sp,
                            color = colors.textHint
                        )
                    }
                } else if (filteredModels.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "没有匹配「$searchQuery」的模型",
                            fontSize = 13.sp,
                            color = colors.textHint
                        )
                    }
                } else {
                    // 显示过滤结果数量
                    if (searchQuery.isNotBlank()) {
                        Text(
                            text = "找到 ${filteredModels.size} 个模型",
                            fontSize = 11.sp,
                            color = colors.textHint,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                    filteredModels.forEach { model ->
                        val isSelected = model == currentModel
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onSelect(model) },
                            shape = RoundedCornerShape(8.dp),
                            color = if (isSelected) colors.primary.copy(alpha = 0.15f) else Color.Transparent
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = colors.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .border(2.dp, colors.textHint, CircleShape)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = model,
                                    fontSize = 14.sp,
                                    color = if (isSelected) colors.primary else colors.textPrimary
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = colors.textSecondary)
            }
        }
    )
}

private fun maskApiKey(key: String): String {
    return if (key.length > 8) {
        "${key.take(4)}****${key.takeLast(4)}"
    } else {
        "****"
    }
}

@Composable
fun ShizukuHelpDialog(onDismiss: () -> Unit) {
    val colors = BaoziTheme.colors
    val context = LocalContext.current

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.backgroundCard,
        title = {
            Text("Shizuku 使用指南", color = colors.textPrimary)
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                HelpStep(
                    number = "1",
                    title = "下载 Shizuku",
                    description = "从 Google Play 或 GitHub 下载 Shizuku 应用"
                )
                Spacer(modifier = Modifier.height(8.dp))
                // 下载按钮
                Button(
                    onClick = {
                        val intent = android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse("https://github.com/RikkaApps/Shizuku/releases")
                        )
                        context.startActivity(intent)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("前往下载 Shizuku", color = Color.White)
                }
                Spacer(modifier = Modifier.height(16.dp))
                HelpStep(
                    number = "2",
                    title = "启动 Shizuku",
                    description = "打开 Shizuku 应用，根据您的设备选择启动方式：\n\n• 无线调试（推荐）：需要 Android 11+，在开发者选项中开启无线调试\n• 连接电脑：通过 ADB 命令启动"
                )
                Spacer(modifier = Modifier.height(16.dp))
                HelpStep(
                    number = "3",
                    title = "授权肉包",
                    description = "在 Shizuku 的「应用管理」中找到「肉包」，点击授权按钮"
                )
                Spacer(modifier = Modifier.height(16.dp))
                HelpStep(
                    number = "4",
                    title = "开始使用",
                    description = "授权完成后，返回肉包应用，即可开始使用"
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("知道了", color = colors.primary)
            }
        }
    )
}

@Composable
fun OverlayHelpDialog(onDismiss: () -> Unit) {
    val colors = BaoziTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.backgroundCard,
        title = {
            Text("悬浮窗权限说明", color = colors.textPrimary)
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "为什么需要悬浮窗权限？",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.primary
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "肉包在执行任务时需要显示悬浮窗来：",
                    fontSize = 14.sp,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(8.dp))
                BulletPoint("显示当前执行进度")
                BulletPoint("提供停止按钮，随时中断任务")
                BulletPoint("在其他应用上方显示状态信息")

                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "如何开启？",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.primary
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "1. 点击执行任务时会自动提示\n2. 或前往：设置 > 应用 > 肉包 > 悬浮窗权限\n3. 开启「允许显示在其他应用上层」",
                    fontSize = 14.sp,
                    color = colors.textPrimary,
                    lineHeight = 22.sp
                )

                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "隐私安全",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.primary
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "悬浮窗仅在任务执行期间显示，不会收集任何个人信息。任务完成后悬浮窗会自动消失。",
                    fontSize = 14.sp,
                    color = colors.textSecondary
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("知道了", color = colors.primary)
            }
        }
    )
}

@Composable
private fun HelpStep(
    number: String,
    title: String,
    description: String
) {
    val colors = BaoziTheme.colors
    Row {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(colors.primary),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = number,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = description,
                fontSize = 13.sp,
                color = colors.textSecondary,
                lineHeight = 20.sp
            )
        }
    }
}

@Composable
private fun BulletPoint(text: String) {
    val colors = BaoziTheme.colors
    Row(
        modifier = Modifier.padding(start = 8.dp, top = 4.dp)
    ) {
        Text(
            text = "•",
            fontSize = 14.sp,
            color = colors.primary
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            fontSize = 14.sp,
            color = colors.textPrimary
        )
    }
}

@Composable
fun MaxStepsDialog(
    currentSteps: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    val colors = BaoziTheme.colors
    var steps by remember { mutableStateOf(currentSteps.toFloat()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.backgroundCard,
        title = {
            Text("最大执行步数", color = colors.textPrimary)
        },
        text = {
            Column {
                Text(
                    text = "设置 Agent 单次任务的最大执行步数。步数越多，能完成的任务越复杂、会话越长，但消耗的 token 也越多。",
                    fontSize = 14.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(bottom = 16.dp)
                )

                // 当前值显示
                Text(
                    text = "${steps.toInt()} 步",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )

                // 滑块
                Slider(
                    value = steps,
                    onValueChange = { steps = it },
                    valueRange = 5f..300f,
                    steps = 58, // (300-5)/5 - 1 = 58 个刻度点，每 5 步一个
                    colors = SliderDefaults.colors(
                        thumbColor = colors.primary,
                        activeTrackColor = colors.primary,
                        inactiveTrackColor = colors.backgroundInput
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                // 范围提示
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "5",
                        fontSize = 12.sp,
                        color = colors.textHint
                    )
                    Text(
                        text = "300",
                        fontSize = 12.sp,
                        color = colors.textHint
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                // 快捷选项
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(25, 50, 100, 200).forEach { preset ->
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { steps = preset.toFloat() },
                            shape = RoundedCornerShape(8.dp),
                            color = if (steps.toInt() == preset) colors.primary else colors.backgroundInput
                        ) {
                            Text(
                                text = "$preset",
                                fontSize = 14.sp,
                                color = if (steps.toInt() == preset) Color.White else colors.textSecondary,
                                modifier = Modifier.padding(vertical = 8.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(steps.toInt()) }) {
                Text("确定", color = colors.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.textSecondary)
            }
        }
    )
}

/**
 * 服务商选择对话框
 */
@Composable
fun ProviderSelectDialog(
    currentProviderId: String,
    customBaseUrl: String,
    onDismiss: () -> Unit,
    onSelectProvider: (ApiProvider) -> Unit,
    onUpdateCustomUrl: (String) -> Unit
) {
    val colors = BaoziTheme.colors
    var selectedProviderId by remember { mutableStateOf(currentProviderId) }
    var customUrl by remember { mutableStateOf(customBaseUrl) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.backgroundCard,
        title = {
            Text("API 服务商", color = colors.textPrimary)
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "选择 API 服务商（支持 OpenAI 兼容接口）",
                    fontSize = 14.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(bottom = 16.dp)
                )

                // 服务商列表
                ApiProvider.ALL.forEach { provider ->
                    val isSelected = provider.id == selectedProviderId
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                selectedProviderId = provider.id
                                onSelectProvider(provider)
                            },
                        shape = RoundedCornerShape(8.dp),
                        color = if (isSelected) colors.primary.copy(alpha = 0.15f) else Color.Transparent
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = colors.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .border(2.dp, colors.textHint, CircleShape)
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = provider.name,
                                    fontSize = 14.sp,
                                    color = if (isSelected) colors.primary else colors.textPrimary
                                )
                            }
                            // 对于非自定义服务商，显示其 URL
                            if (provider.id != "custom") {
                                Text(
                                    text = provider.baseUrl,
                                    fontSize = 11.sp,
                                    color = colors.textHint,
                                    modifier = Modifier.padding(start = 28.dp, top = 2.dp)
                                )
                            }
                        }
                    }

                    // 自定义服务商或 MAI-UI 选中时显示 URL 输入框
                    if ((provider.id == "custom" || provider.id == "mai_ui") && isSelected) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 28.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.backgroundInput)
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            if (customUrl.isEmpty()) {
                                Text(
                                    text = if (provider.id == "mai_ui") "http://your-server:8000/v1" else "https://api.example.com/v1",
                                    color = colors.textHint,
                                    fontSize = 14.sp
                                )
                            }
                            BasicTextField(
                                value = customUrl,
                                onValueChange = { newUrl ->
                                    customUrl = newUrl
                                    onUpdateCustomUrl(newUrl)
                                },
                                textStyle = TextStyle(
                                    color = colors.textPrimary,
                                    fontSize = 14.sp
                                ),
                                cursorBrush = SolidColor(colors.primary),
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                        }
                        Text(
                            text = if (provider.id == "mai_ui") "留空使用默认地址 (localhost:8000)" else "输入自定义 API 端点地址",
                            fontSize = 11.sp,
                            color = colors.textHint,
                            modifier = Modifier.padding(start = 28.dp, top = 4.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("完成", color = colors.primary)
            }
        }
    )
}

/**
 * Root 模式警告对话框
 */
@Composable
fun RootModeWarningDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val colors = BaoziTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.backgroundCard,
        icon = {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = colors.error,
                modifier = Modifier.size(48.dp)
            )
        },
        title = {
            Text(
                "启用 Root 模式",
                color = colors.error,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column {
                Text(
                    text = "Root 模式将允许应用使用更高级的系统权限。",
                    fontSize = 14.sp,
                    color = colors.textPrimary,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                Text(
                    text = "警告：",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.error
                )
                Spacer(modifier = Modifier.height(8.dp))
                BulletPoint("Root 权限可能导致系统不稳定")
                BulletPoint("不当操作可能损坏设备数据")
                BulletPoint("请确保您了解 Root 权限的风险")
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "仅在您完全了解风险并需要高级功能时才启用此选项。",
                    fontSize = 13.sp,
                    color = colors.textSecondary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = colors.error)
            ) {
                Text("我了解风险，启用", color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.textSecondary)
            }
        }
    )
}

/**
 * su -c 命令警告对话框
 */
@Composable
fun SuCommandWarningDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val colors = BaoziTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.backgroundCard,
        icon = {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = colors.error,
                modifier = Modifier.size(48.dp)
            )
        },
        title = {
            Text(
                "允许 su -c 命令",
                color = colors.error,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column {
                Text(
                    text = "此选项将允许 AI 执行 su -c 命令，这意味着 AI 可以以 Root 权限执行任意 Shell 命令。",
                    fontSize = 14.sp,
                    color = colors.textPrimary,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                Text(
                    text = "极度危险：",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.error
                )
                Spacer(modifier = Modifier.height(8.dp))
                BulletPoint("AI 可能执行危险的系统命令")
                BulletPoint("可能导致数据丢失或系统损坏")
                BulletPoint("可能被恶意指令利用")
                BulletPoint("不建议在日常使用中启用")
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "强烈建议：仅在完全可控的测试环境中使用，并在使用完毕后立即关闭。",
                    fontSize = 13.sp,
                    color = colors.error,
                    fontWeight = FontWeight.Medium
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = colors.error)
            ) {
                Text("我了解风险，启用", color = Color.White)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.textSecondary)
            }
        }
    )
}

@Composable
fun ControlModeDialog(
    currentMode: ControlMode,
    onDismiss: () -> Unit,
    onSelect: (ControlMode) -> Unit
) {
    val colors = BaoziTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.backgroundCard,
        title = {
            Text("选择控制方式", color = colors.textPrimary)
        },
        text = {
            Column {
                listOf(
                    ControlMode.SHIZUKU to "Shizuku",
                    ControlMode.ACCESSIBILITY to "无障碍",
                    ControlMode.ADB to "ADB（无线调试）"
                ).forEach { (mode, label) ->
                    val isSelected = mode == currentMode
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSelect(mode) },
                        shape = RoundedCornerShape(8.dp),
                        color = if (isSelected) colors.primary.copy(alpha = 0.15f) else Color.Transparent
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .border(2.dp, colors.textHint, CircleShape)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = label,
                                fontSize = 14.sp,
                                color = if (isSelected) colors.primary else colors.textPrimary
                            )
                        }
                    }
                }
                Text(
                    text = "Shizuku 模式通过 Shizuku 执行 shell 命令；无障碍模式通过无障碍服务执行点击、滑动、返回、输入与截图（截图需 Android 11+），无需 Shizuku；ADB 模式通过无线调试直连本机 ADB 执行 shell 命令，首次使用需配对一次（见下方的 ADB 设置）。无障碍服务开启时，任意模式下都可使用元素序号点选。",
                    fontSize = 13.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = colors.textSecondary)
            }
        }
    )
}

@Composable
fun SystemPromptDialog(
    currentPrompt: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val colors = BaoziTheme.colors
    var prompt by remember { mutableStateOf(currentPrompt) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.backgroundCard,
        title = {
            Text("系统提示词", color = colors.textPrimary)
        },
        text = {
            Column {
                Text(
                    text = "在这里填写角色设定或系统提示词，Agent 会以这个角色的身份操控手机执行任务，并作为最高优先级指令加入每次任务。留空则使用默认提示词。",
                    fontSize = 14.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(bottom = 16.dp)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.backgroundInput)
                        .padding(4.dp)
                ) {
                    BasicTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        textStyle = TextStyle(color = colors.textPrimary, fontSize = 14.sp),
                        cursorBrush = SolidColor(colors.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 240.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp)
                    )
                }
                TextButton(onClick = { prompt = "" }) {
                    Text("恢复默认", fontSize = 13.sp, color = colors.textHint)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(prompt.trim()) }) {
                Text("保存", color = colors.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.textSecondary)
            }
        }
    )
}

@Composable
fun LongTermMemoryDialog(
    memory: String,
    onDismiss: () -> Unit,
    onClear: () -> Unit
) {
    val colors = BaoziTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.backgroundCard,
        title = {
            Text("长期记忆", color = colors.textPrimary)
        },
        text = {
            Text(
                text = if (memory.isBlank()) {
                    "暂无记录。每次任务结束后，任务指令、结果和关键过程会自动记入长期记忆，下次任务时带入上下文，让角色记得你们之前的互动。记忆写满后会自动用模型压缩：最新约 10% 保留原文，其余压成摘要。"
                } else {
                    "已保存约 ${memory.length} 字的互动记忆，下次任务时会自动带入上下文。记忆攒到 8000 字后会自动用模型压缩：其中最新 10% 保留原文，其余压成摘要，重要的事不会丢。清除后角色将不再记得之前的互动。"
                },
                fontSize = 14.sp,
                color = colors.textSecondary
            )
        },
        confirmButton = {
            if (memory.isNotBlank()) {
                TextButton(onClick = onClear) {
                    Text("清除记忆", color = colors.error)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = colors.textSecondary)
            }
        }
    )
}

/**
 * ADB（无线调试）设置卡片：首次配对、连接/断开与状态显示。
 * 配对只需一次：开发者选项 → 无线调试 → 使用配对码配对设备，把端口和配对码填进来。
 * 配对后点连接即可（端口自动搜索；失败时填无线调试主页的连接端口再连）。
 */
@Composable
fun AdbSettingsCard() {
    val colors = BaoziTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var connected by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var pairPort by remember { mutableStateOf("") }
    var pairCode by remember { mutableStateOf("") }
    var connectPort by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        AdbBridge.init(context)
        connected = withContext(Dispatchers.IO) { AdbBridge.isConnected() }
    }

    fun runAction(okMsg: String, failMsg: String, action: () -> Boolean) {
        if (busy) return
        busy = true
        message = "处理中…"
        scope.launch {
            val ok = withContext(Dispatchers.IO) { action() }
            connected = withContext(Dispatchers.IO) { AdbBridge.isConnected() }
            message = if (ok) okMsg else failMsg
            busy = false
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = colors.backgroundCard)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(if (connected) Color(0xFF2FBF71) else colors.textHint)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (connected) "ADB 已连接" else "ADB 未连接",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textPrimary
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "使用前：打开「开发者选项 → 无线调试」。点「使用配对码配对设备」，把弹窗里的端口和 6 位配对码填到下面配对（只需一次）；之后点「连接」即可，任务开始时也会自动重连。需要 Android 11 及以上。",
                fontSize = 13.sp,
                color = colors.textSecondary
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = pairPort,
                onValueChange = { pairPort = it.filter { ch -> ch.isDigit() }.take(5) },
                label = { Text("配对端口") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = pairCode,
                onValueChange = { pairCode = it.filter { ch -> ch.isDigit() }.take(6) },
                label = { Text("配对码（6 位）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = {
                    val port = pairPort.toIntOrNull()
                    if (port == null || pairCode.length != 6) {
                        message = "请先填好配对端口和 6 位配对码"
                    } else {
                        runAction("配对成功，点下面的连接就能用了", "配对失败：确认无线调试已打开、端口和配对码没填错（弹窗关掉就要重新打开）") {
                            AdbBridge.pair(port, pairCode)
                        }
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("配对")
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = connectPort,
                onValueChange = { connectPort = it.filter { ch -> ch.isDigit() }.take(5) },
                label = { Text("连接端口（可留空，自动搜索）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        val port = connectPort.toIntOrNull()
                        if (port != null) {
                            runAction("已连接", "连接失败：确认无线调试开着、端口填的是无线调试主页的端口") {
                                AdbBridge.connect(port)
                            }
                        } else {
                            runAction("已连接", "自动搜索连接失败：把无线调试主页的端口填进来再连") {
                                AdbBridge.connectNow(20000)
                            }
                        }
                    },
                    enabled = !busy && !connected,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("连接")
                }
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(
                    onClick = {
                        runAction("已断开", "已断开") {
                            AdbBridge.disconnect()
                            true
                        }
                    },
                    enabled = !busy && connected,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("断开")
                }
            }
            if (message.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = message,
                    fontSize = 13.sp,
                    color = colors.textSecondary
                )
            }
        }
    }
}

/**
 * 导入聊天记录对话框：
 * 第一步粘贴 DeepSeek 导出包的下载链接，或选择本地的 deepseek_data 压缩包，解析出会话列表；
 * 第二步勾选要导入的会话（支持全选/全不选，已在应用里的会话会标出并自动排除），确认后导入。
 */
@Composable
fun ImportChatDialog(
    onDismiss: () -> Unit
) {
    val colors = BaoziTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    // 第二步的选择状态：解析出的全部会话 / 应用里已有的会话 id / 当前勾选的会话 id
    var parsed by remember { mutableStateOf<List<ChatSession>?>(null) }
    var existingIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    fun onParsed(sessions: List<ChatSession>, existing: Set<String>) {
        parsed = sessions
        existingIds = existing
        selectedIds = sessions.map { it.id }.filter { it !in existing }.toSet()
        status = ""
    }

    fun parseLoaded(bytes: ByteArray) {
        scope.launch {
            busy = true
            status = "正在解析…"
            try {
                val sessions = withContext(Dispatchers.IO) { DeepSeekImporter.parseExport(bytes) }
                val existing = withContext(Dispatchers.IO) { DeepSeekImporter.existingSessionIds(context) }
                onParsed(sessions, existing)
            } catch (e: Exception) {
                status = "解析失败：${e.message ?: "未知错误"}"
            } finally {
                busy = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && !busy) {
            scope.launch {
                busy = true
                status = "正在读取压缩包…"
                try {
                    val bytes = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: throw IllegalStateException("读不到这个文件")
                    }
                    busy = false
                    parseLoaded(bytes)
                } catch (e: Exception) {
                    busy = false
                    status = "读取失败：${e.message ?: "未知错误"}"
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = colors.backgroundCard,
        title = {
            Text("导入聊天记录", color = colors.textPrimary)
        },
        text = {
            Column {
                val sessions = parsed
                if (sessions == null) {
                    // —— 第一步：拿到导出包 ——
                    Text(
                        text = "支持 DeepSeek 官方导出的数据包（deepseek_data-*.zip）：在 DeepSeek 里「设置 → 数据管理 → 导出数据」拿到下载链接后粘贴到下面，或直接选择下载好的压缩包。解析后可以挑选要导入哪些对话。",
                        fontSize = 14.sp,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(bottom = 16.dp)
                    )

                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("导出包下载链接") },
                        placeholder = { Text("https://…deepseek_data-….zip…") },
                        singleLine = true,
                        enabled = !busy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                    )

                    Button(
                        onClick = {
                            if (url.isBlank() || busy) return@Button
                            scope.launch {
                                busy = true
                                status = "正在下载导出包…"
                                try {
                                    val bytes = DeepSeekImporter.downloadZip(url)
                                    busy = false
                                    parseLoaded(bytes)
                                } catch (e: Exception) {
                                    busy = false
                                    status = "下载失败：${e.message ?: "未知错误"}"
                                }
                            }
                        },
                        enabled = !busy && url.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("从链接导入")
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedButton(
                        onClick = {
                            if (!busy) picker.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*"))
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("选择压缩包文件导入")
                    }
                } else {
                    // —— 第二步：勾选要导入的会话 ——
                    val selectableIds = sessions.map { it.id }.filter { it !in existingIds }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "共 ${sessions.size} 个会话，已选 ${selectedIds.size} 个",
                            fontSize = 14.sp,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { selectedIds = selectableIds.toSet() },
                            enabled = !busy
                        ) { Text("全选") }
                        TextButton(
                            onClick = { selectedIds = emptySet() },
                            enabled = !busy
                        ) { Text("全不选") }
                    }

                    val dateFmt = remember { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA) }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(300.dp)
                    ) {
                        items(sessions, key = { it.id }) { s ->
                            val exists = s.id in existingIds
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !exists && !busy) {
                                        selectedIds = if (s.id in selectedIds) selectedIds - s.id else selectedIds + s.id
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = s.id in selectedIds,
                                    onCheckedChange = { checked ->
                                        selectedIds = if (checked) selectedIds + s.id else selectedIds - s.id
                                    },
                                    enabled = !exists && !busy
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = s.title,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (exists) colors.textSecondary else colors.textPrimary
                                    )
                                    Text(
                                        text = "${s.messages.size} 条消息 · ${dateFmt.format(java.util.Date(s.createdAt))}" +
                                            if (exists) " · 已在应用里" else "",
                                        fontSize = 12.sp,
                                        color = colors.textSecondary
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { parsed = null; selectedIds = emptySet(); status = "" },
                            enabled = !busy,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("重新选来源")
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Button(
                            onClick = {
                                val chosen = sessions.filter { it.id in selectedIds }
                                if (chosen.isEmpty() || busy) return@Button
                                scope.launch {
                                    busy = true
                                    status = "正在导入…"
                                    try {
                                        val outcome = withContext(Dispatchers.IO) {
                                            DeepSeekImporter.mergeInto(context, chosen)
                                        }
                                        parsed = null
                                        selectedIds = emptySet()
                                        status = "导入完成：新增 ${outcome.added} 个会话。返回对话页就能看到，可以点开接着聊。"
                                    } catch (e: Exception) {
                                        status = "导入失败：${e.message ?: "未知错误"}"
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                            enabled = !busy && selectedIds.isNotEmpty(),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("导入选中（${selectedIds.size}）")
                        }
                    }
                }

                if (busy) {
                    Row(
                        modifier = Modifier.padding(top = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(status, fontSize = 14.sp, color = colors.textSecondary)
                    }
                } else if (status.isNotEmpty()) {
                    Text(
                        text = status,
                        fontSize = 14.sp,
                        color = colors.textPrimary,
                        modifier = Modifier.padding(top = 16.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (!busy) onDismiss() }) {
                Text("关闭", color = colors.primary)
            }
        }
    )
}

/**
 * 压缩模型对话框：留空 = 跟随对话模型；可从已缓存的模型列表里选，也可以手动输入模型名
 */
@Composable
fun CompressionModelDialog(
    currentModel: String,
    chatModel: String,
    cachedModels: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val colors = BaoziTheme.colors
    var model by remember { mutableStateOf(currentModel) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.backgroundCard,
        title = {
            Text("压缩模型", color = colors.textPrimary)
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "把较早的对话总结成摘要时用的模型。留空则跟随对话模型（当前：$chatModel）。压缩只是做摘要，用便宜的小模型也行。",
                    fontSize = 14.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(bottom = 16.dp)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.backgroundInput)
                        .padding(4.dp)
                ) {
                    BasicTextField(
                        value = model,
                        onValueChange = { model = it },
                        textStyle = TextStyle(
                            color = colors.textPrimary,
                            fontSize = 14.sp
                        ),
                        cursorBrush = SolidColor(colors.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        decorationBox = { inner ->
                            Box {
                                if (model.isEmpty()) {
                                    Text("跟随对话模型", color = colors.textHint, fontSize = 14.sp)
                                }
                                inner()
                            }
                        }
                    )
                }
                if (cachedModels.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    cachedModels.forEach { m ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { model = m },
                            shape = RoundedCornerShape(8.dp),
                            color = if (model == m) colors.primary.copy(alpha = 0.18f) else colors.backgroundInput
                        ) {
                            Text(
                                text = m,
                                fontSize = 14.sp,
                                color = colors.textPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(model.trim()) }) {
                Text("确定", color = colors.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.textSecondary)
            }
        }
    )
}

/**
 * 压缩时机与保留对话框：两个滑块——达到上下文百分之多少时提示压缩、压缩后保留最新百分之多少
 */
@Composable
fun CompressionRatioDialog(
    triggerPercent: Int,
    keepPercent: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit
) {
    val colors = BaoziTheme.colors
    var trigger by remember { mutableStateOf(triggerPercent.toFloat()) }
    var keep by remember { mutableStateOf(keepPercent.toFloat()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.backgroundCard,
        title = {
            Text("压缩时机与保留", color = colors.textPrimary)
        },
        text = {
            Column {
                Text(
                    text = "对话长度（含摘要）达到模型上下文的这个比例时，聊天页会提示压缩，不压缩就不能继续发送。",
                    fontSize = 14.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
                Text(
                    text = "达到 ${trigger.toInt()}% 时压缩",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.primary
                )
                Slider(
                    value = trigger,
                    onValueChange = { trigger = it },
                    valueRange = 50f..95f,
                    steps = 8,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.primary,
                        activeTrackColor = colors.primary,
                        inactiveTrackColor = colors.backgroundInput
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "压缩后保留最新 ${keep.toInt()}%",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.primary
                )
                Text(
                    text = "保留下来的部分是原文，其余总结成摘要。原文始终能在对话里往上翻看，摘要只是不再逐字发给模型。",
                    fontSize = 13.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)
                )
                Slider(
                    value = keep,
                    onValueChange = { keep = it },
                    valueRange = 5f..50f,
                    steps = 8,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.primary,
                        activeTrackColor = colors.primary,
                        inactiveTrackColor = colors.backgroundInput
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(trigger.toInt(), keep.toInt()) }) {
                Text("确定", color = colors.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.textSecondary)
            }
        }
    )
}

/**
 * 模型上下文长度对话框（tokens）：留空 = 自动识别（接口读取 / 内置对照表 / 默认值），也可手动指定
 */
@Composable
fun ContextLengthDialog(
    manualLength: Int,
    effectiveLength: Int,
    source: String,
    modelName: String,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    val colors = BaoziTheme.colors
    var text by remember { mutableStateOf(if (manualLength > 0) manualLength.toString() else "") }

    fun fmt(n: Int): String = when {
        n >= 1000000 -> "${n / 1000000}M"
        n >= 1000 -> "${n / 1000}K"
        else -> n.toString()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.backgroundCard,
        title = {
            Text("模型上下文长度", color = colors.textPrimary)
        },
        text = {
            Column {
                Text(
                    text = "当前模型 $modelName 的上下文约 ${fmt(effectiveLength)} tokens（$source）。多数平台的模型列表接口不返回这个值，读不到时按内置对照表估算；留空即恢复自动识别。",
                    fontSize = 14.sp,
                    color = colors.textSecondary,
                    modifier = Modifier.padding(bottom = 16.dp)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.backgroundInput)
                        .padding(4.dp)
                ) {
                    BasicTextField(
                        value = text,
                        onValueChange = { text = it.filter { c -> c.isDigit() } },
                        textStyle = TextStyle(
                            color = colors.textPrimary,
                            fontSize = 14.sp
                        ),
                        cursorBrush = SolidColor(colors.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        decorationBox = { inner ->
                            Box {
                                if (text.isEmpty()) {
                                    Text("自动识别", color = colors.textHint, fontSize = 14.sp)
                                }
                                inner()
                            }
                        }
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(32768 to "32K", 65536 to "64K", 131072 to "128K", 204800 to "200K").forEach { (v, label) ->
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { text = v.toString() },
                            shape = RoundedCornerShape(8.dp),
                            color = if (text == v.toString()) colors.primary else colors.backgroundInput
                        ) {
                            Text(
                                text = label,
                                fontSize = 13.sp,
                                color = if (text == v.toString()) Color.White else colors.textPrimary,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.padding(vertical = 9.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(if (text.isBlank()) 0 else (text.toIntOrNull()?.coerceIn(4000, 2000000) ?: manualLength)) }) {
                Text("确定", color = colors.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.textSecondary)
            }
        }
    )
}


/** 赞助码类型：设置页底部模块与大图预览共用。 */
enum class SponsorCode(
    val title: String,
    val imageRes: Int,
    val thumbnailRes: Int,
    val aspectRatio: Float,
    val fileName: String
) {
    ALIPAY("支付宝", R.drawable.sponsor_alipay, R.drawable.sponsor_alipay_thumb, 2f / 3f, "banyu_sponsor_alipay.jpg"),
    WECHAT("微信赞赏", R.drawable.sponsor_wechat, R.drawable.sponsor_wechat_thumb, 1f, "banyu_sponsor_wechat.jpg")
}

/**
 * 设置页最下面的「赞助作者」模块。
 * 两张码并排完整显示（Fit，不裁切二维码），点开看大图并可保存到相册。
 */
@Composable
fun SponsorAuthorCard(onPreview: (SponsorCode) -> Unit) {
    val colors = BaoziTheme.colors
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 3.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = colors.backgroundCard)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Star,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "请作者喝杯奶茶",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.textPrimary
                    )
                    Text(
                        text = "伴语免费开源，赞助完全自愿。点开任意一张，用对应 App 扫码即可。",
                        fontSize = 13.sp,
                        color = colors.textSecondary,
                        lineHeight = 19.sp
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SponsorCode.values().forEach { code ->
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(176.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (code == SponsorCode.ALIPAY) Color(0xFF1677FF)
                                    else Color(0xFF1A1A1A)
                                )
                                .iosClickable(RoundedCornerShape(14.dp)) { onPreview(code) }
                                .padding(6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(id = code.thumbnailRes),
                                contentDescription = "${code.title}赞助码，点击放大",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = code.title,
                            fontSize = 14.sp,
                            color = colors.textPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SponsorCodeDialog(code: SponsorCode, onDismiss: () -> Unit) {
    val colors = BaoziTheme.colors
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.backgroundCard,
        title = { Text("${code.title}赞助", color = colors.textPrimary) },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Image(
                    painter = painterResource(id = code.imageRes),
                    contentDescription = "${code.title}赞助码",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(code.aspectRatio)
                        .heightIn(max = 520.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "可以用另一台手机扫码；本机赞助时先保存到相册，再到${code.title}里选图扫码。",
                    fontSize = 13.sp,
                    color = colors.textSecondary,
                    lineHeight = 19.sp
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val ok = saveSponsorCodeToGallery(context, code)
                android.widget.Toast.makeText(
                    context,
                    if (ok) "已保存到相册" else "保存失败，请截图保存",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }) {
                Text("保存到相册", color = colors.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = colors.textSecondary)
            }
        }
    )
}

private fun saveSponsorCodeToGallery(context: Context, code: SponsorCode): Boolean {
    return try {
        val bitmap = BitmapFactory.decodeResource(context.resources, code.imageRes) ?: return false
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, code.fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_PICTURES + "/Banyu"
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = context.contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            values
        ) ?: return false
        val written = context.contentResolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
        } ?: false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            context.contentResolver.update(uri, values, null, null)
        }
        written
    } catch (e: Exception) {
        false
    }
}

/**
 * 自动超时暂停：关闭 / 30 / 60 / 120 / 300 秒预设，也可手动输入 5～3600 秒。
 * 到时暂停当前操控任务或定时任务，避免卡住一直跑。
 */
@Composable
fun AutoTimeoutPauseDialog(
    currentSeconds: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    val colors = BaoziTheme.colors
    var selected by remember { mutableStateOf(currentSeconds) }
    var customText by remember {
        mutableStateOf(
            if (currentSeconds > 0 && currentSeconds !in listOf(30, 60, 120, 300)) {
                currentSeconds.toString()
            } else {
                ""
            }
        )
    }
    val customSeconds = customText.toIntOrNull()
    val customValid = customText.isBlank() || (customSeconds != null && customSeconds in 5..3600)
    val effectiveSeconds = if (customText.isNotBlank()) customSeconds ?: -1 else selected

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.backgroundCard,
        title = { Text("自动超时暂停", color = colors.textPrimary) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "操控任务或定时任务运行超过设定时间还没结束时，自动暂停本次执行，避免卡住一直跑。选「关闭」则不限制时长。",
                    fontSize = 14.sp,
                    color = colors.textSecondary,
                    lineHeight = 20.sp
                )
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(0 to "关闭", 30 to "30秒", 60 to "60秒").forEach { (value, label) ->
                        val active = customText.isBlank() && selected == value
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    selected = value
                                    customText = ""
                                },
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) colors.primary else colors.backgroundInput
                        ) {
                            Text(
                                text = label,
                                fontSize = 14.sp,
                                color = if (active) Color.White else colors.textPrimary,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.padding(vertical = 10.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(120 to "120秒", 300 to "300秒").forEach { (value, label) ->
                        val active = customText.isBlank() && selected == value
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    selected = value
                                    customText = ""
                                },
                            shape = RoundedCornerShape(10.dp),
                            color = if (active) colors.primary else colors.backgroundInput
                        ) {
                            Text(
                                text = label,
                                fontSize = 14.sp,
                                color = if (active) Color.White else colors.textPrimary,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.padding(vertical = 10.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                }
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "自定义秒数",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.backgroundInput)
                        .padding(horizontal = 14.dp, vertical = 13.dp)
                ) {
                    if (customText.isEmpty()) {
                        Text(
                            text = "输入秒数，例如 45",
                            color = colors.textHint,
                            fontSize = 14.sp
                        )
                    }
                    BasicTextField(
                        value = customText,
                        onValueChange = { input ->
                            customText = input.filter { it.isDigit() }.take(4)
                        },
                        textStyle = TextStyle(color = colors.textPrimary, fontSize = 15.sp),
                        cursorBrush = SolidColor(colors.primary),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = when {
                        !customValid -> "请输入 5～3600 之间的整数秒数"
                        effectiveSeconds <= 0 -> "当前选择：关闭自动超时暂停"
                        else -> "当前选择：运行满 $effectiveSeconds 秒自动暂停"
                    },
                    fontSize = 13.sp,
                    color = if (customValid) colors.textSecondary else colors.error
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(effectiveSeconds) },
                enabled = customValid && effectiveSeconds >= 0
            ) {
                Text(
                    "确定",
                    color = if (customValid && effectiveSeconds >= 0) colors.primary else colors.textHint
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.textSecondary)
            }
        }
    )
}
