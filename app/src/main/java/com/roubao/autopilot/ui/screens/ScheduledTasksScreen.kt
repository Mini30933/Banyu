package com.roubao.autopilot.ui.screens

import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.roubao.autopilot.controller.AdbBridge
import com.roubao.autopilot.schedule.KeepAliveService
import com.roubao.autopilot.schedule.Persistence
import com.roubao.autopilot.schedule.PersistenceStep
import com.roubao.autopilot.schedule.ScheduledTask
import com.roubao.autopilot.schedule.ScheduledTaskRepository
import com.roubao.autopilot.schedule.TaskRepeat
import com.roubao.autopilot.schedule.TaskScheduler
import com.roubao.autopilot.ui.iosClickable
import com.roubao.autopilot.ui.theme.BaoziTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun PageHeader(title: String, onBack: () -> Unit, trailing: @Composable (() -> Unit)? = null) {
    val colors = BaoziTheme.colors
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
            text = title,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary
        )
        if (trailing != null) {
            Box(modifier = Modifier.align(Alignment.CenterEnd)) { trailing() }
        }
    }
}

/**
 * 后台持久化引导页：一步步开权限。
 * 用户去系统设置开启后切回伴语（ON_RESUME），自动检测并跳到下一步，
 * 全部完成自动关闭引导进入定时任务页。
 */
@Composable
fun PersistenceGuideScreen(
    onBack: () -> Unit,
    onComplete: () -> Unit,
    onSkip: () -> Unit
) {
    val colors = BaoziTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var doneMap by remember {
        mutableStateOf(PersistenceStep.entries.associateWith { Persistence.isStepDone(context, it) })
    }
    var pendingAutostart by remember { mutableStateOf(false) }
    var adbWorking by remember { mutableStateOf(false) }
    var adbResult by remember { mutableStateOf<String?>(null) }
    val adbConnected = remember { AdbBridge.isConnected() }

    fun refresh() {
        if (pendingAutostart) {
            // 自启动没有系统 API 可检测：从设置页返回即视为已设置（本地记标记）
            Persistence.markAutostartDone(context)
            pendingAutostart = false
        }
        doneMap = PersistenceStep.entries.associateWith { Persistence.isStepDone(context, it) }
    }

    DisposableEffect(context) {
        val activity = context as? ComponentActivity
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }

    val currentStep = PersistenceStep.entries.firstOrNull { doneMap[it] != true }
    val doneCount = doneMap.values.count { it }

    LaunchedEffect(currentStep) {
        if (currentStep == null) {
            delay(900)
            onComplete()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        PageHeader(title = "后台持久化", onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Text(
                text = "定时任务要在后台准时跑，需要先把伴语设成「杀不掉」。按下面一步步开，开完一项切回来会自动跳到下一步。",
                fontSize = 14.sp,
                color = colors.textSecondary,
                lineHeight = 21.sp
            )
            Spacer(modifier = Modifier.height(14.dp))

            // 进度条
            val progress by animateFloatAsState(
                targetValue = doneCount.toFloat() / PersistenceStep.entries.size,
                animationSpec = spring(stiffness = Spring.StiffnessLow),
                label = "guideProgress"
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(colors.surfaceVariant)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(colors.primary)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "已完成 $doneCount / ${PersistenceStep.entries.size}",
                fontSize = 12.sp,
                color = colors.textHint
            )
            Spacer(modifier = Modifier.height(16.dp))

            if (adbConnected) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .iosClickable(RoundedCornerShape(18.dp)) {
                            if (!adbWorking) {
                                adbWorking = true
                                scope.launch {
                                    val results = Persistence.applyViaAdb(context)
                                    adbResult = results?.joinToString("\n")
                                        ?: "ADB 未连接"
                                    adbWorking = false
                                    refresh()
                                }
                            }
                        },
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = colors.backgroundCard)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = if (adbWorking) "正在用 ADB 配置…" else "已连接 ADB：一键配好保活权限",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.primary
                        )
                        Text(
                            text = "电池白名单、通知、后台运行、精确闹钟可由 ADB 直接设置；无障碍和自启动仍需手动开。",
                            fontSize = 13.sp,
                            color = colors.textSecondary,
                            lineHeight = 19.sp
                        )
                        if (adbResult != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = adbResult!!,
                                fontSize = 12.sp,
                                color = colors.textSecondary,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            PersistenceStep.entries.forEachIndexed { index, step ->
                val done = doneMap[step] == true
                val isCurrent = step == currentStep
                StepCard(
                    index = index,
                    step = step,
                    done = done,
                    isCurrent = isCurrent,
                    onOpen = {
                        if (step == PersistenceStep.AUTOSTART) pendingAutostart = true
                        Persistence.openStepSettings(context, step)
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
            }

            if (currentStep == null) {
                Text(
                    text = "全部完成，正在进入定时任务…",
                    fontSize = 14.sp,
                    color = colors.success,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }

            TextButton(
                onClick = onSkip,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Text(text = "先跳过，直接去定时任务", color = colors.textSecondary, fontSize = 13.sp)
            }
            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

@Composable
private fun StepCard(
    index: Int,
    step: PersistenceStep,
    done: Boolean,
    isCurrent: Boolean,
    onOpen: () -> Unit
) {
    val colors = BaoziTheme.colors
    val borderColor by animateColorAsState(
        targetValue = if (isCurrent) colors.primary else Color.Transparent,
        animationSpec = tween(300),
        label = "stepBorder"
    )
    val checkScale by animateFloatAsState(
        targetValue = if (done) 1f else 0.6f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "stepCheck"
    )
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.5.dp, borderColor, RoundedCornerShape(18.dp)),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = colors.backgroundCard)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (done) colors.success else colors.surfaceVariant)
                        .scale(checkScale),
                    contentAlignment = Alignment.Center
                ) {
                    if (done) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        Text(
                            text = "${index + 1}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textSecondary
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = step.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (done) colors.textSecondary else colors.textPrimary
                )
                Spacer(modifier = Modifier.weight(1f))
                if (done) {
                    Text(text = "已开启", fontSize = 12.sp, color = colors.success)
                }
            }

            AnimatedContent(
                targetState = isCurrent,
                transitionSpec = {
                    (fadeIn(tween(250)) + slideInHorizontally(tween(300)) { it / 6 })
                        .togetherWith(fadeOut(tween(150)) + slideOutHorizontally(tween(200)) { -it / 6 })
                },
                label = "stepExpand"
            ) { expanded ->
                if (expanded) {
                    Column {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = step.why,
                            fontSize = 13.sp,
                            color = colors.textSecondary,
                            lineHeight = 19.sp
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.primary)
                                .iosClickable(RoundedCornerShape(14.dp), onOpen)
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "去开启",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                        Text(
                            text = "开完切回伴语，会自动跳到下一步",
                            fontSize = 12.sp,
                            color = colors.textHint,
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(top = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

/** 定时任务列表 + 编辑。 */
@Composable
fun ScheduledTasksScreen(onBack: () -> Unit) {
    val colors = BaoziTheme.colors
    val context = LocalContext.current
    val repo = remember { ScheduledTaskRepository(context) }
    var tasks by remember { mutableStateOf(repo.load()) }
    var editing by remember { mutableStateOf<ScheduledTask?>(null) }
    var creating by remember { mutableStateOf(false) }
    var keepAlive by remember { mutableStateOf(KeepAliveService.isEnabled(context)) }

    fun persist(updated: List<ScheduledTask>) {
        tasks = updated
        // 用户刚编辑/开关/删除：旧时间的兜底 Worker 必须清掉再排新的。
        TaskScheduler.rescheduleAll(context, replacePendingFallback = true)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        PageHeader(title = "定时任务", onBack = onBack) {
            IconButton(
                onClick = { creating = true },
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(colors.backgroundCard)
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "新建定时任务",
                    tint = colors.textPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = colors.backgroundCard)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "后台保活",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary
                            )
                            Text(
                                text = "常驻通知把伴语留在后台，配合无障碍一周不重启也能准时执行",
                                fontSize = 12.sp,
                                color = colors.textSecondary,
                                lineHeight = 17.sp
                            )
                        }
                        Switch(
                            checked = keepAlive,
                            onCheckedChange = {
                                keepAlive = it
                                KeepAliveService.setEnabled(context, it)
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = colors.primary
                            )
                        )
                    }
                }
            }

            if (tasks.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "还没有定时任务",
                            fontSize = 15.sp,
                            color = colors.textSecondary
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "点右上角 + 新建，比如每天 06:00 搜集新闻发给我",
                            fontSize = 13.sp,
                            color = colors.textHint
                        )
                    }
                }
            }

            items(tasks, key = { it.id }) { task ->
                TaskCard(
                    task = task,
                    onToggle = { enabled ->
                        persist(repo.upsert(task.copy(enabled = enabled)))
                    },
                    onClick = { editing = task }
                )
            }

            item { Spacer(modifier = Modifier.height(32.dp)) }
        }
    }

    if (creating || editing != null) {
        TaskEditDialog(
            initial = editing ?: ScheduledTask(),
            isNew = creating,
            onDismiss = {
                creating = false
                editing = null
            },
            onSave = { task ->
                persist(repo.upsert(task))
                creating = false
                editing = null
            },
            onDelete = if (editing != null) {
                {
                    TaskScheduler.cancel(context, editing!!.id)
                    persist(repo.delete(editing!!.id))
                    editing = null
                }
            } else null,
            onRunNow = if (editing != null) {
                {
                    TaskScheduler.runNow(context, editing!!.id)
                    Toast.makeText(
                        context,
                        "已开始试运行，结果会发通知",
                        Toast.LENGTH_SHORT
                    ).show()
                    editing = null
                }
            } else null
        )
    }
}

@Composable
private fun TaskCard(task: ScheduledTask, onToggle: (Boolean) -> Unit, onClick: () -> Unit) {
    val colors = BaoziTheme.colors
    val next = task.nextTriggerAt()
    val nextLabel = when {
        !task.enabled -> "已暂停"
        next == null -> "已完成"
        else -> "下次 " + SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(next))
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .iosClickable(RoundedCornerShape(18.dp), onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = colors.backgroundCard)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = task.timeLabel,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (task.enabled) colors.textPrimary else colors.textHint
                )
                Text(
                    text = "${task.repeat.label} · $nextLabel",
                    fontSize = 12.sp,
                    color = colors.textSecondary
                )
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.instruction,
                    fontSize = 14.sp,
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 20.sp
                )
                if (task.lastResult.isNotBlank()) {
                    val whenLabel = if (task.lastFinishedAt > 0L) {
                        SimpleDateFormat("M月d日 HH:mm", Locale.CHINA)
                            .format(Date(task.lastFinishedAt)) + " "
                    } else {
                        ""
                    }
                    Text(
                        text = "最近：$whenLabel${task.lastResult}",
                        fontSize = 12.sp,
                        color = colors.textHint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Switch(
                checked = task.enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = colors.primary
                )
            )
        }
    }
}

@Composable
private fun TaskEditDialog(
    initial: ScheduledTask,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (ScheduledTask) -> Unit,
    onDelete: (() -> Unit)?,
    onRunNow: (() -> Unit)?
) {
    val colors = BaoziTheme.colors
    var instruction by remember { mutableStateOf(initial.instruction) }
    var hour by remember { mutableStateOf(initial.hour) }
    var minute by remember { mutableStateOf(initial.minute) }
    var repeat by remember { mutableStateOf(initial.repeat) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.backgroundCard,
        title = {
            Text(
                text = if (isNew) "新建定时任务" else "编辑定时任务",
                color = colors.textPrimary
            )
        },
        text = {
            Column {
                OutlinedTextField(
                    value = instruction,
                    onValueChange = { instruction = it },
                    placeholder = {
                        Text("指令，如：搜集今天的新闻整理发给我", color = colors.textHint)
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                        focusedBorderColor = colors.primary,
                        unfocusedBorderColor = colors.surfaceVariant
                    ),
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2
                )
                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    TimeStepper(value = hour, range = 0..23, onChange = { hour = it })
                    Text(
                        text = " : ",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                    TimeStepper(value = minute, range = 0..59, step = 1, onChange = { minute = it })
                }
                Spacer(modifier = Modifier.height(16.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TaskRepeat.entries.forEach { r ->
                        val selected = repeat == r
                        val bg by animateColorAsState(
                            targetValue = if (selected) colors.primary else colors.surfaceVariant,
                            animationSpec = tween(200),
                            label = "repeatChip"
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(bg)
                                .iosClickable(RoundedCornerShape(50)) { repeat = r }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = r.label,
                                fontSize = 13.sp,
                                color = if (selected) Color.White else colors.textSecondary
                            )
                        }
                    }
                }

                if (onRunNow != null || onDelete != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row {
                        if (onRunNow != null) {
                            TextButton(onClick = onRunNow) {
                                Text("立即试运行", color = colors.primary, fontSize = 13.sp)
                            }
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        if (onDelete != null) {
                            TextButton(onClick = onDelete) {
                                Text("删除任务", color = colors.error, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (instruction.isNotBlank()) {
                        onSave(
                            initial.copy(
                                instruction = instruction.trim(),
                                hour = hour,
                                minute = minute,
                                repeat = repeat,
                                enabled = true,
                                lastRunAt = if (repeat == TaskRepeat.ONCE) 0L else initial.lastRunAt,
                                lastRunScheduledFor = if (repeat == TaskRepeat.ONCE) {
                                    0L
                                } else {
                                    initial.lastRunScheduledFor
                                }
                            )
                        )
                    }
                }
            ) {
                Text("保存", color = colors.primary, fontWeight = FontWeight.SemiBold)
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
private fun TimeStepper(
    value: Int,
    range: IntRange,
    step: Int = 1,
    onChange: (Int) -> Unit
) {
    val colors = BaoziTheme.colors
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        TextButton(onClick = {
            val next = value + step
            onChange(if (next > range.last) range.first else next)
        }) {
            Text("▲", color = colors.textSecondary, fontSize = 12.sp)
        }
        Text(
            text = "%02d".format(value),
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary
        )
        TextButton(onClick = {
            val next = value - step
            onChange(if (next < range.first) range.last else next)
        }) {
            Text("▼", color = colors.textSecondary, fontSize = 12.sp)
        }
    }
}
