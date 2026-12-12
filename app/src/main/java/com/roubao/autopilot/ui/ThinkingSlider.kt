package com.roubao.autopilot.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roubao.autopilot.data.ThinkingLevel
import com.roubao.autopilot.ui.theme.BaoziTheme
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

// Codex 风格档位色：Off 灰 → Low/Medium 蓝 → High 紫 → Max 深紫，位置连续驱动渐变
private val EffortColors = listOf(
    Color(0xFF6B7280), // Off 灰
    Color(0xFF4D93F8), // Low 蓝
    Color(0xFF4D93F8), // Medium 蓝（低档段恒为蓝）
    Color(0xFF9333EA), // High 紫
    Color(0xFF4C1D95)  // Max 深紫
)

/** 位置（0..4 连续值）对应的当前颜色，档位之间平滑渐变 */
private fun effortColorAt(position: Float): Color {
    val clamped = position.coerceIn(0f, EffortColors.lastIndex.toFloat())
    val lower = floor(clamped).toInt().coerceAtMost(EffortColors.lastIndex - 1)
    val fraction = clamped - lower
    return lerp(EffortColors[lower], EffortColors[lower + 1], fraction)
}

/** 星尘粒子数由位置连续驱动：低档几乎没有，High 约 11 颗，Max 约 22 颗 */
private fun particleCountAt(position: Float): Float = when {
    position <= 2f -> position * 1.5f               // Off 0 → Medium 3
    position <= 3f -> 3f + (position - 2f) * 4f     // → High 7
    else -> 7f + (position - 3f) * 7f               // → Max 14（稀疏柔光，不密麻）
}

/**
 * 思考等级滑块：模仿 Codex 的推理强度滑条。
 * - 粗圆角胶囊轨道（30dp），填充色由滑块位置连续驱动：灰→蓝→紫→深紫渐变
 * - 旋钮是白色圆形钮，略大于轨道高度，带轻微阴影；轨道上有档位刻度小点（到达亮白、未到达暗色）
 * - 星尘粒子在填充段轨道内部流动，数量/速度随位置连续变化，带星光微闪与流星短尾；
 *   跨入 Max 时旋钮附近迸发一簇星光
 * - 五档 Off / Low / Medium / High / Max，拖动连续跟手，松手弹簧吸附
 */
@Composable
fun ThinkingSlider(
    level: ThinkingLevel,
    onLevelChange: (ThinkingLevel) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = BaoziTheme.colors
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val maxIndex = ThinkingLevel.values().size - 1

    // 滑块位置（0..maxIndex 的连续值，拖动时跟手，松手吸附）
    val position = remember { Animatable(level.ordinal.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    var trackWidthPx by remember { mutableStateOf(1f) }

    // 外部档位变化（非拖动）时弹簧跟随
    LaunchedEffect(level) {
        if (!dragging && abs(position.value - level.ordinal) > 0.01f) {
            position.animateTo(
                level.ordinal.toFloat(),
                spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMedium)
            )
        }
    }

    // 粒子时钟：相位逐帧按 delta time 累加积分，速度只由档位位置决定。
    // 不能用「绝对时间 × 速度」算相位：拖动时速度变化会乘上已累积的大时间，
    // 相位瞬间跳变，粒子看起来抽筋加速；积分式推进则拖动/静止速度一致。
    var frameTime by remember { mutableStateOf(0L) }
    var particlePhase by remember { mutableStateOf(0f) }
    LaunchedEffect(Unit) {
        var lastFrame = 0L
        while (true) {
            withFrameMillis { now ->
                if (lastFrame != 0L) {
                    val dtSec = (now - lastFrame).coerceIn(0L, 50L) / 1000f
                    val speed = 0.05f + (position.value / maxIndex) * 0.16f
                    particlePhase += dtSec * speed
                }
                lastFrame = now
                frameTime = now
            }
        }
    }

    // 跨档反馈：预览档位变化时轻震；跨入 Max 时记录迸发时刻
    var burstAt by remember { mutableStateOf(0L) }
    var lastPreview by remember { mutableStateOf(level.ordinal) }
    fun onPreviewChanged(preview: Int) {
        if (preview != lastPreview) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            if (preview == maxIndex && lastPreview < maxIndex) {
                burstAt = frameTime
            }
            lastPreview = preview
        }
    }

    // 触摸 x → 位置值（旋钮中心行程两端各内缩半个旋钮宽）
    fun xToValue(x: Float, thumbWidthPx: Float): Float {
        val travel = (trackWidthPx - thumbWidthPx).coerceAtLeast(1f)
        return ((x - thumbWidthPx / 2f) / travel).coerceIn(0f, 1f) * maxIndex
    }

    fun snapToNearest() {
        val target = position.value.roundToInt().coerceIn(0, maxIndex)
        scope.launch {
            position.animateTo(
                target.toFloat(),
                spring(dampingRatio = 0.85f, stiffness = 2600f)
            )
        }
        onPreviewChanged(target)
        onLevelChange(ThinkingLevel.fromIndex(target))
    }

    val previewIndex = position.value.roundToInt().coerceIn(0, maxIndex)
    val currentColor = effortColorAt(position.value)

    Column(modifier = modifier) {
        // 当前档位名：滑块上方居中，颜色跟随档位（Max 紫色，与参考图一致）
        Text(
            text = ThinkingLevel.fromIndex(previewIndex).label,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (previewIndex == 0) EffortColors[0] else effortColorAt(previewIndex.toFloat()),
            modifier = Modifier.fillMaxWidth(),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(Unit) {
                    val thumbWidthPx = 38.dp.toPx()
                    detectTapGestures { offset ->
                        scope.launch {
                            position.animateTo(
                                xToValue(offset.x, thumbWidthPx),
                                spring(dampingRatio = 0.85f, stiffness = 2600f)
                            )
                            snapToNearest()
                        }
                    }
                }
                .pointerInput(Unit) {
                    val thumbWidthPx = 38.dp.toPx()
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            dragging = true
                            scope.launch { position.snapTo(xToValue(offset.x, thumbWidthPx)) }
                        },
                        onDragEnd = {
                            dragging = false
                            snapToNearest()
                        },
                        onDragCancel = {
                            dragging = false
                            snapToNearest()
                        }
                    ) { change, _ ->
                        change.consume()
                        scope.launch { position.snapTo(xToValue(change.position.x, thumbWidthPx)) }
                        // 拖动中跨过档位即实时切换（颜色/粒子/预览档位一起变化）
                        val nearest = position.value.roundToInt().coerceIn(0, maxIndex)
                        onPreviewChanged(nearest)
                        if (nearest != level.ordinal) {
                            onLevelChange(ThinkingLevel.fromIndex(nearest))
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(48.dp)) {
                val w = size.width
                val centerY = size.height / 2f
                val trackH = 30.dp.toPx()
                val trackTop = centerY - trackH / 2f
                val thumbR = 19.dp.toPx() // 大号白色圆钮半径（直径 38dp，明显大于轨道高 30dp）
                val travel = w - thumbR * 2f
                val fraction = (position.value / maxIndex).coerceIn(0f, 1f)
                val thumbCenterX = thumbR + travel * fraction
                val fillRight = thumbCenterX + thumbR * 0.5f // 填充段到旋钮中心偏右，被圆钮盖住收口

                // 轨道底（未填充段）
                drawRoundRect(
                    color = colors.surfaceVariant,
                    topLeft = Offset(0f, trackTop),
                    size = Size(w, trackH),
                    cornerRadius = CornerRadius(trackH / 2f)
                )
                // 填充段：颜色由位置连续驱动（蓝→当前色渐变，Off 为灰）
                if (fillRight > 1f) {
                    // 整条填充是蓝→紫→品红横向渐变带（渐变固定在轨道坐标上，
                    // 填充到哪露到哪）；Off 档为灰
                    val fillBrush = if (position.value < 0.5f) {
                        Brush.horizontalGradient(
                            colors = listOf(Color(0xFF9CA3AF), EffortColors[0]),
                            startX = 0f,
                            endX = w
                        )
                    } else {
                        Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0f to Color(0xFF2E6BFF),
                                0.55f to Color(0xFF7B4DFF),
                                1f to Color(0xFFC04DFF)
                            ),
                            startX = 0f,
                            endX = w
                        )
                    }
                    drawRoundRect(
                        brush = fillBrush,
                        topLeft = Offset(0f, trackTop),
                        size = Size(fillRight, trackH),
                        cornerRadius = CornerRadius(trackH / 2f)
                    )
                }

                // 档位刻度小点：已到达亮白，未到达暗色
                for (i in 0..maxIndex) {
                    val x = thumbR + travel * i / maxIndex
                    val reached = i <= position.value + 0.001f
                    drawCircle(
                        color = if (reached) Color.White.copy(alpha = 0.95f)
                        else colors.textHint.copy(alpha = 0.45f),
                        radius = 2.2.dp.toPx(),
                        center = Offset(x, centerY)
                    )
                }

                // 星尘粒子：只在填充段轨道内部流动（裁剪到填充胶囊内）
                val countFloat = particleCountAt(position.value)
                if (countFloat > 0.5f && fillRight > thumbR * 2f) {
                    val t = frameTime / 1000f
                    val fillPath = Path().apply {
                        addRoundRect(
                            androidx.compose.ui.geometry.RoundRect(
                                left = 0f,
                                top = trackTop,
                                right = fillRight,
                                bottom = trackTop + trackH,
                                cornerRadius = CornerRadius(trackH / 2f)
                            )
                        )
                    }
                    clipPath(fillPath) {
                        val count = countFloat.roundToInt()
                        for (i in 0 until count) {
                            val seed = pseudoRandom(i)
                            val seed2 = pseudoRandom(i + 1000)
                            val seed3 = pseudoRandom(i + 2000)
                            val flow = (seed + particlePhase * (0.55f + seed2 * 0.9f)) % 1f
                            val x = fillRight * flow
                            val yBase = trackTop + trackH * (0.18f + seed3 * 0.64f)
                            val drift = sin((t * (0.7f + seed2) + seed * 20f).toDouble()).toFloat()
                            val y = yBase + drift * 2.2.dp.toPx()
                            // 星光微闪：各粒子错开明暗相位
                            val twinkle = 0.45f + 0.55f *
                                (0.5f + 0.5f * sin((t * (2.2f + seed2 * 2.4f) + seed * 40f).toDouble()).toFloat())
                            // 两端淡入淡出，避免粒子在边缘突现
                            val edgeFade = (flow * 6f).coerceAtMost(1f) *
                                ((1f - flow) * 6f).coerceAtMost(1f)
                            val alpha = (twinkle * edgeFade * 0.85f).coerceIn(0f, 1f)
                            val radius = (0.7f + seed2 * 1.0f).dp.toPx()
                            // 偶有流星：带短尾划过
                            if (i % 7 == 3) {
                                val tailLen = (10f + seed3 * 14f).dp.toPx()
                                drawLine(
                                    brush = Brush.horizontalGradient(
                                        colors = listOf(
                                            Color.White.copy(alpha = 0f),
                                            Color.White.copy(alpha = alpha * 0.85f)
                                        ),
                                        startX = x - tailLen,
                                        endX = x
                                    ),
                                    start = Offset(x - tailLen, y),
                                    end = Offset(x, y),
                                    strokeWidth = 1.4.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                            }
                            drawCircle(
                                color = Color.White.copy(alpha = alpha),
                                radius = radius,
                                center = Offset(x, y)
                            )
                            // 大粒子加一层柔光晕，星云感
                            if (seed2 > 0.72f) {
                                drawCircle(
                                    color = Color.White.copy(alpha = alpha * 0.22f),
                                    radius = radius * 2.6f,
                                    center = Offset(x, y)
                                )
                            }
                        }
                    }
                }

                // 跨入 Max 迸发：旋钮附近一簇星光（约 0.5 秒）
                val burstAge = (frameTime - burstAt) / 1000f
                if (burstAt > 0 && burstAge < 0.5f) {
                    val progress = burstAge / 0.5f
                    for (i in 0 until 18) {
                        val seed = pseudoRandom(i + 5000)
                        val seed2 = pseudoRandom(i + 6000)
                        val angle = seed * 2f * PI.toFloat()
                        val dist = (8f + seed2 * 30f) * progress
                        val x = thumbCenterX + cos(angle) * dist.dp.toPx()
                        val y = centerY + sin(angle) * dist.dp.toPx() * 0.55f
                        drawCircle(
                            color = Color.White.copy(alpha = (1f - progress) * 0.95f),
                            radius = (0.9f + seed * 1.6f).dp.toPx(),
                            center = Offset(x, y)
                        )
                    }
                }

                // 旋钮：白色圆形钮，轻微阴影；高档带当前色微光晕
                if (position.value > 2.5f) {
                    drawCircle(
                        color = currentColor.copy(alpha = 0.35f),
                        radius = thumbR + 3.dp.toPx(),
                        center = Offset(thumbCenterX, centerY)
                    )
                }
                drawCircle(
                    color = Color.Black.copy(alpha = 0.06f),
                    radius = thumbR + 1.dp.toPx(),
                    center = Offset(thumbCenterX, centerY + 2.5.dp.toPx())
                )
                drawCircle(
                    color = Color.Black.copy(alpha = 0.09f),
                    radius = thumbR,
                    center = Offset(thumbCenterX, centerY + 1.5.dp.toPx())
                )
                drawCircle(
                    color = Color.White,
                    radius = thumbR,
                    center = Offset(thumbCenterX, centerY)
                )
                // 旋钮中心档位色小点，呼应当前颜色（所有档位一致）
                drawCircle(
                    color = currentColor,
                    radius = 3.dp.toPx(),
                    center = Offset(thumbCenterX, centerY)
                )
            }
        }
        // 档位英文标签：单行不换行，按刻度 x 坐标精确对齐居中（两端夹紧防溢出）
        Layout(
            content = {
                ThinkingLevel.values().forEachIndexed { index, item ->
                    val selected = index == previewIndex
                    Text(
                        text = item.label,
                        fontSize = 12.sp,
                        maxLines = 1,
                        softWrap = false,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = when {
                            selected && index == 0 -> EffortColors[0]
                            selected -> effortColorAt(index.toFloat())
                            else -> colors.textHint
                        }
                    )
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { measurables, constraints ->
            val placeables = measurables.map {
                it.measure(constraints.copy(minWidth = 0, minHeight = 0))
            }
            val height = placeables.maxOfOrNull { it.height } ?: 0
            layout(constraints.maxWidth, height) {
                val thumbR = 19.dp.roundToPx()
                val travel = constraints.maxWidth - thumbR * 2
                placeables.forEachIndexed { index, placeable ->
                    val tickX = thumbR + travel * index / maxIndex
                    val x = (tickX - placeable.width / 2)
                        .coerceIn(0, (constraints.maxWidth - placeable.width).coerceAtLeast(0))
                    placeable.placeRelative(x, 0)
                }
            }
        }
        Spacer(modifier = Modifier.height(2.dp))
    }
}

/** 确定性伪随机（粒子种子稳定，不闪烁） */
private fun pseudoRandom(seed: Int): Float {
    var x = seed * 1103515245 + 12345
    x = x xor (x ushr 13)
    x *= 1274126177
    x = x xor (x ushr 16)
    return (x and 0x7fffffff) / 2147483647f
}
