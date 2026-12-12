package com.roubao.autopilot.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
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
    position <= 2f -> position * 2f                 // Off 0 → Medium 4
    position <= 3f -> 4f + (position - 2f) * 7f     // → High 11
    else -> 11f + (position - 3f) * 11f             // → Max 22
}

/**
 * 思考等级滑块：模仿 Codex 的推理强度滑条。
 * - 粗圆角胶囊轨道（30dp），填充色由滑块位置连续驱动：灰→蓝→紫→深紫渐变
 * - 旋钮是浅色圆角矩形，嵌在轨道内滑动；轨道上有档位刻度小点（到达亮白、未到达暗色）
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

    // 粒子时钟：面板可见期间逐帧推进
    var frameTime by remember { mutableStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            withFrameMillis { frameTime = it }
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
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(Unit) {
                    val thumbWidthPx = 36.dp.toPx()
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
                    val thumbWidthPx = 36.dp.toPx()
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
                val thumbW = 36.dp.toPx()
                val thumbH = 22.dp.toPx()
                val travel = w - thumbW
                val fraction = (position.value / maxIndex).coerceIn(0f, 1f)
                val thumbCenterX = thumbW / 2f + travel * fraction
                val fillRight = thumbCenterX + thumbW / 2f // 填充段到旋钮右缘

                // 轨道底（未填充段）
                drawRoundRect(
                    color = colors.surfaceVariant,
                    topLeft = Offset(0f, trackTop),
                    size = Size(w, trackH),
                    cornerRadius = CornerRadius(trackH / 2f)
                )
                // 填充段：颜色由位置连续驱动（蓝→当前色渐变，Off 为灰）
                if (fillRight > 1f) {
                    val startColor = if (position.value < 0.5f) {
                        EffortColors[0]
                    } else {
                        EffortColors[1]
                    }
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(startColor, currentColor),
                            startX = 0f,
                            endX = fillRight
                        ),
                        topLeft = Offset(0f, trackTop),
                        size = Size(fillRight, trackH),
                        cornerRadius = CornerRadius(trackH / 2f)
                    )
                }

                // 档位刻度小点：已到达亮白，未到达暗色
                for (i in 0..maxIndex) {
                    val x = thumbW / 2f + travel * i / maxIndex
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
                if (countFloat > 0.5f && fillRight > thumbW) {
                    val t = frameTime / 1000f
                    // 速度随位置连续提升，Max 约为 High 的 2 倍
                    val speed = 0.05f + (position.value / maxIndex) * 0.16f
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
                            val flow = (seed + t * speed * (0.55f + seed2 * 0.9f)) % 1f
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
                            val alpha = (twinkle * edgeFade).coerceIn(0f, 1f)
                            val radius = (0.9f + seed2 * 1.3f).dp.toPx()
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

                // 旋钮：浅色圆角矩形嵌在轨道内，高档带当前色微光
                if (position.value > 2.5f) {
                    drawRoundRect(
                        color = currentColor.copy(alpha = 0.35f),
                        topLeft = Offset(
                            thumbCenterX - thumbW / 2f - 3.dp.toPx(),
                            centerY - thumbH / 2f - 3.dp.toPx()
                        ),
                        size = Size(thumbW + 6.dp.toPx(), thumbH + 6.dp.toPx()),
                        cornerRadius = CornerRadius(11.dp.toPx())
                    )
                }
                drawRoundRect(
                    color = Color(0xFFF4F4F5),
                    topLeft = Offset(thumbCenterX - thumbW / 2f, centerY - thumbH / 2f),
                    size = Size(thumbW, thumbH),
                    cornerRadius = CornerRadius(8.dp.toPx())
                )
                // 旋钮上的档位色小点，呼应当前颜色
                drawCircle(
                    color = currentColor,
                    radius = 3.dp.toPx(),
                    center = Offset(thumbCenterX, centerY)
                )
            }
        }
        // 档位英文标签（与刻度对齐，当前档颜色跟随档位色，Off 保持灰）
        Row(modifier = Modifier.fillMaxWidth()) {
            ThinkingLevel.values().forEachIndexed { index, item ->
                val selected = index == previewIndex
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = when (index) {
                        0 -> Alignment.CenterStart
                        maxIndex -> Alignment.CenterEnd
                        else -> Alignment.Center
                    }
                ) {
                    Text(
                        text = item.label,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = when {
                            selected && index == 0 -> EffortColors[0]
                            selected -> effortColorAt(index.toFloat())
                            else -> colors.textHint
                        },
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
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
