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
 * 全局动效规范（苹果式弹簧物理，用户 2026-12-02 定）。
 *
 * 只改动效、不改视觉：配色、字号、布局全部保持原样。
 * - 位置/缩放走解析弹簧：速度全程连续，落点轻过冲约 1% 后柔和静止，
 *   是 iOS 那种「像真实物体」的顺滑，不是卡通弹跳
 * - 透明度/模糊走快进慢停 ease-out，不过冲
 * - 文字/卡片分行错峰：弹簧上移 + 缩放落定 + 淡入
 */
object BanyuMotion {
    /** 快进慢停（透明度等不过冲的量用它） */
    val EaseOut = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    /** 入场弹簧：ζ=0.82、刚度 380，过冲约 1.1%，苹果式落定 */
    val EnterSpring = spring<Float>(dampingRatio = 0.82f, stiffness = 380f)

    /** 屏幕切换弹簧：稍稳一点，ζ=0.85、刚度 380 */
    val ScreenSpring = spring<Float>(dampingRatio = 0.85f, stiffness = 380f)

    /** 屏幕滑入弹簧（slideInHorizontally 用，IntOffset 型） */
    val ScreenSlideSpring = spring<androidx.compose.ui.unit.IntOffset>(
        dampingRatio = 0.85f, stiffness = 380f
    )

    /** 尺寸展开/收起弹簧（expandVertically / shrinkVertically 用，IntSize 型） */
    val SizeSpring = spring<androidx.compose.ui.unit.IntSize>(
        dampingRatio = 0.85f, stiffness = 380f
    )

    /** 列表项跟位弹簧（animateItemPlacement 用） */
    val ItemPlacementSpring = spring<androidx.compose.ui.unit.IntOffset>(
        dampingRatio = 0.85f, stiffness = 380f
    )

    /** 按压弹簧：ζ=0.8、刚度 500，按下跟手、松开柔和回弹 */
    val PressSpring = spring<Float>(dampingRatio = 0.8f, stiffness = 500f)

    /** 屏幕切换淡入时长 */
    const val ScreenMs = 350

    /** 单条内容淡入时长 */
    const val ItemMs = 260

    /** 入场上移距离 */
    const val RiseDp = 22f

    /** 入场起始缩放 */
    const val EnterScale = 0.96f

    /** 错峰延迟：每行 35ms，最多 210ms */
    fun staggerDelay(index: Int): Long = (index * 35L).coerceAtMost(210L)
}

/**
 * 一次性入场动画：淡入 + 轻微上移落定，带错峰延迟。
 * 只在该 key 首次组合时播放一次。
 */
fun Modifier.campfireEnter(index: Int = 0, key: Any? = null): Modifier = composed {
    val alpha = remember(key) { Animatable(0f) }
    val offsetY = remember(key) { Animatable(BanyuMotion.RiseDp) }
    val scale = remember(key) { Animatable(BanyuMotion.EnterScale) }
    LaunchedEffect(key) {
        delay(BanyuMotion.staggerDelay(index))
        alpha.animateTo(1f, tween(BanyuMotion.ItemMs, easing = BanyuMotion.EaseOut))
    }
    LaunchedEffect(key) {
        delay(BanyuMotion.staggerDelay(index))
        offsetY.animateTo(0f, BanyuMotion.EnterSpring)
    }
    LaunchedEffect(key) {
        delay(BanyuMotion.staggerDelay(index))
        scale.animateTo(1f, BanyuMotion.EnterSpring)
    }
    graphicsLayer {
        this.alpha = alpha.value
        this.translationY = offsetY.value
        this.scaleX = scale.value
        this.scaleY = scale.value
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
        animationSpec = BanyuMotion.PressSpring,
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
        animationSpec = BanyuMotion.PressSpring,
        label = "iosPressScale"
    )
    graphicsLayer { scaleX = scale; scaleY = scale }
}
