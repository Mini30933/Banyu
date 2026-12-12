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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roubao.autopilot.data.ThinkingLevel
import com.roubao.autopilot.ui.theme.BaoziTheme
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 思考等级滑块：模仿 Codex 的粒子动效。
 * - 五档 Off / Low / Medium / High / Max，拖动跟手、松手弹簧吸附
 * - 粒子沿已填充轨道流动，档位越高粒子越密、越亮、流速越快
 * - 换档时滑块处粒子迸发一圈；Off 时粒子熄灭、轨道变灰
 */
@Composable
fun ThinkingSlider(
    level: ThinkingLevel,
    onLevelChange: (ThinkingLevel) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = BaoziTheme.colors
    val scope = rememberCoroutineScope()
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
                spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)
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
    // 换档迸发：记录最近一次换档时刻
    var burstAt by remember { mutableStateOf(0L) }
    var lastLevel by remember { mutableStateOf(level) }
    LaunchedEffect(level) {
        if (level != lastLevel) {
            burstAt = frameTime
            lastLevel = level
        }
    }

    fun fractionToValue(x: Float): Float =
        (x / trackWidthPx).coerceIn(0f, 1f) * maxIndex

    fun snapToNearest() {
        val target = position.value.roundToInt().coerceIn(0, maxIndex)
        scope.launch {
            position.animateTo(
                target.toFloat(),
                spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMedium)
            )
        }
        onLevelChange(ThinkingLevel.fromIndex(target))
    }

    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        scope.launch {
                            position.animateTo(
                                fractionToValue(offset.x),
                                spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium)
                            )
                            snapToNearest()
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            dragging = true
                            scope.launch { position.snapTo(fractionToValue(offset.x)) }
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
                        scope.launch { position.snapTo(fractionToValue(change.position.x)) }
                        // 拖动中跨过档位即实时切换（粒子密度随之变化）
                        val nearest = position.value.roundToInt().coerceIn(0, maxIndex)
                        if (nearest != level.ordinal) {
                            onLevelChange(ThinkingLevel.fromIndex(nearest))
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(56.dp)) {
                val w = size.width
                val centerY = size.height / 2f
                val padX = 14.dp.toPx()
                val trackLeft = padX
                val trackRight = w - padX
                val trackW = trackRight - trackLeft
                val fraction = (position.value / maxIndex).coerceIn(0f, 1f)
                val thumbX = trackLeft + trackW * fraction
                val intensity = position.value / maxIndex // 0..1，档位越高越强
                val violet = Color(0xFF9B5CFF)
                val cyan = Color(0xFF4DD8FE)

                // 轨道底
                drawRoundRect(
                    color = colors.surfaceVariant,
                    topLeft = Offset(trackLeft, centerY - 3.dp.toPx()),
                    size = Size(trackW, 6.dp.toPx()),
                    cornerRadius = CornerRadius(3.dp.toPx())
                )
                // 已填充轨道（蓝→紫渐变，Off 时不填充）
                if (fraction > 0.001f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(colors.primary, violet),
                            startX = trackLeft,
                            endX = trackRight
                        ),
                        topLeft = Offset(trackLeft, centerY - 3.dp.toPx()),
                        size = Size(trackW * fraction, 6.dp.toPx()),
                        cornerRadius = CornerRadius(3.dp.toPx())
                    )
                }
                // 档位刻度
                for (i in 0..maxIndex) {
                    val x = trackLeft + trackW * i / maxIndex
                    val active = i <= position.value + 0.5f && level != ThinkingLevel.OFF
                    drawCircle(
                        color = if (active) Color.White.copy(alpha = 0.9f)
                        else colors.textHint.copy(alpha = 0.55f),
                        radius = if (i == level.ordinal) 3.5.dp.toPx() else 2.5.dp.toPx(),
                        center = Offset(x, centerY)
                    )
                }

                // 流动粒子：沿填充轨道向滑块汇聚，密度/亮度/速度随档位
                if (level != ThinkingLevel.OFF && fraction > 0.01f) {
                    val t = frameTime / 1000f
                    val particleCount = (14 + intensity * 70).toInt()
                    val speed = 0.12f + intensity * 0.45f + if (dragging) 0.25f else 0f
                    for (i in 0 until particleCount) {
                        val seed = pseudoRandom(i)
                        val seed2 = pseudoRandom(i + 1000)
                        val flow = (seed + t * speed * (0.6f + seed2 * 0.8f)) % 1f
                        val x = trackLeft + trackW * fraction * flow
                        val wobble = sin((t * (2f + seed2 * 3f) + seed * 20f).toDouble()).toFloat()
                        val spread = (4f + intensity * 13f) * (0.3f + seed2 * 0.7f)
                        val y = centerY + wobble * spread.dp.toPx() * 0.6f
                        val nearThumb = 1f - abs(x - thumbX) / (trackW * 0.35f + 1f)
                        val alpha = (0.25f + intensity * 0.75f) *
                            (0.35f + 0.65f * nearThumb.coerceIn(0f, 1f)) *
                            (0.5f + 0.5f * sin((t * 3f + seed * 40f).toDouble()).toFloat())
                        val radius = (0.9f + seed2 * 1.9f + intensity * 1.2f).dp.toPx()
                        val color = when (i % 3) {
                            0 -> colors.primaryLight
                            1 -> violet
                            else -> cyan
                        }
                        drawCircle(
                            color = color.copy(alpha = alpha.coerceIn(0f, 1f)),
                            radius = radius,
                            center = Offset(x, y)
                        )
                    }
                    // 换档迸发：从滑块向外扩散一圈粒子（约 0.55 秒）
                    val burstAge = (frameTime - burstAt) / 1000f
                    if (burstAt > 0 && burstAge < 0.55f) {
                        val progress = burstAge / 0.55f
                        val burstCount = 18 + (intensity * 22).toInt()
                        for (i in 0 until burstCount) {
                            val seed = pseudoRandom(i + 5000)
                            val angle = seed * 2f * PI.toFloat()
                            val dist = (10f + seed * 34f) * progress
                            val x = thumbX + cos(angle) * dist.dp.toPx()
                            val y = centerY + sin(angle) * dist.dp.toPx() * 0.62f
                            drawCircle(
                                color = (if (i % 2 == 0) violet else cyan)
                                    .copy(alpha = (1f - progress) * 0.9f),
                                radius = (1f + seed * 1.8f).dp.toPx(),
                                center = Offset(x, y)
                            )
                        }
                    }
                }

                // 滑块光晕 + 本体
                if (level != ThinkingLevel.OFF) {
                    val glowAlpha = 0.16f + intensity * 0.30f
                    drawCircle(
                        color = violet.copy(alpha = glowAlpha),
                        radius = (17f + intensity * 9f).dp.toPx(),
                        center = Offset(thumbX, centerY)
                    )
                    drawCircle(
                        color = colors.primary.copy(alpha = glowAlpha + 0.08f),
                        radius = 12.dp.toPx(),
                        center = Offset(thumbX, centerY)
                    )
                }
                drawCircle(
                    color = if (level == ThinkingLevel.OFF) colors.textHint else Color.White,
                    radius = 10.dp.toPx(),
                    center = Offset(thumbX, centerY)
                )
                drawCircle(
                    color = if (level == ThinkingLevel.OFF) colors.surfaceVariant else colors.primary,
                    radius = 4.5.dp.toPx(),
                    center = Offset(thumbX, centerY)
                )
            }
        }
        // 档位英文标签
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
            ThinkingLevel.values().forEach { item ->
                val selected = item == level
                Text(
                    text = item.label,
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    color = if (selected) colors.primaryLight else colors.textHint,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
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
