package com.roubao.autopilot.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay

/**
 * 全局动效规范（v1.16，Campfire 风格的动效部分）。
 *
 * 只改动效、不改视觉：配色、字号、布局全部保持原样。
 * - 快进慢停：CubicBezier(0.22, 1, 0.36, 1)，进场快、落点柔和收住
 * - 文字/卡片分行错峰淡入 + 轻微上移落定
 * - 卡片滑入带缩放落定（由屏幕切换过渡 + enterOnce 共同实现）
 */
object BanyuMotion {
    /** 快进慢停，与 Campfire 视频里卡片入场的 easing 一致 */
    val EaseOut = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    /** 屏幕切换时长 */
    const val ScreenMs = 350

    /** 单条内容（消息/卡片）入场时长 */
    const val ItemMs = 300

    /** 入场上移距离 */
    const val RiseDp = 18f

    /** 错峰延迟：每行 40ms，最多 240ms，避免长列表等太久 */
    fun staggerDelay(index: Int): Long = (index * 40L).coerceAtMost(240L)
}

/**
 * 一次性入场动画：淡入 + 轻微上移落定，带错峰延迟。
 * 只在该 key 首次组合时播放一次。
 */
fun Modifier.campfireEnter(index: Int = 0, key: Any? = null): Modifier = composed {
    val alpha = remember(key) { Animatable(0f) }
    val offsetY = remember(key) { Animatable(BanyuMotion.RiseDp) }
    LaunchedEffect(key) {
        delay(BanyuMotion.staggerDelay(index))
        alpha.animateTo(1f, tween(BanyuMotion.ItemMs, easing = BanyuMotion.EaseOut))
    }
    LaunchedEffect(key) {
        delay(BanyuMotion.staggerDelay(index))
        offsetY.animateTo(0f, tween(BanyuMotion.ItemMs, easing = BanyuMotion.EaseOut))
    }
    graphicsLayer {
        this.alpha = alpha.value
        this.translationY = offsetY.value
    }
}

/**
 * 列表项专用的“只播一次”入场：同一批 key 只在第一次出现时播，
 * 滚出屏幕再滚回来不再重播。seen 集合由列表所在的屏幕持有
 * （remember），切出屏幕即丢弃，下次进屏幕重新错峰入场。
 */
fun Modifier.enterOnce(seen: MutableSet<String>, key: String, index: Int = 0): Modifier =
    composed {
        val isNew = remember(key) { seen.add(key) }
        if (isNew) campfireEnter(index = index, key = key) else this
    }

/** 新建一个“已播过”集合，供 enterOnce 使用。普通集合即可：enterOnce 只在 remember(key) 里 add 一次，不需要快照状态。 */
@Composable
fun rememberSeenKeys(): MutableSet<String> = remember { mutableSetOf() }

/**
 * iOS 式点击：按下时整卡轻微缩小（0.97），松开弹簧回弹；
 * 高亮裁进卡片圆角内，绝不出现方角方框。
 * 用法：把原来 Modifier.clickable(...) 换成 Modifier.iosClickable(卡片形状, onClick)。
 */
fun Modifier.iosClickable(shape: Shape, onClick: () -> Unit): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val indication = LocalIndication.current
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "iosPressScale"
    )
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clip(shape)
        .clickable(interactionSource = interactionSource, indication = indication, onClick = onClick)
}

/**
 * 只加按压缩放（给 combinedClickable 等自带点击的行用）：
 * interactionSource 与点击共用同一个，按下缩小、松开弹簧回弹。
 */
fun Modifier.iosPressScale(interactionSource: MutableInteractionSource): Modifier = composed {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.98f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "iosPressScale"
    )
    graphicsLayer { scaleX = scale; scaleY = scale }
}
