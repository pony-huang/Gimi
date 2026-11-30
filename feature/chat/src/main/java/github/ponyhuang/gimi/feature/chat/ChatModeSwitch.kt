package github.ponyhuang.gimi.feature.chat

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import github.ponyhuang.gimi.domain.conversation.model.ChatMode
import github.ponyhuang.gimi.ui.theme.LocalGimiDarkTheme
import kotlin.math.roundToInt

/** 分段控件整体高度与圆角；柔和色阶滑块在容器内按档位整段平移。 */
private val ChatModeSwitchHeight = 40.dp
private val ChatModeSwitchCornerRadius = 20.dp
private val ChatModeThumbCornerRadius = 17.dp

/** 每档文字的左右留白：决定自适应宽度下的呼吸感。 */
private val ChatModeSegmentHorizontalPadding = 16.dp

/**
 * 页面模式分段控件（M3 Tonal Surface 风格）。
 *
 * 轨道采用 [MaterialTheme.colorScheme.surfaceContainer]，选中滑块在浅色主题下抬升为纯白
 * [MaterialTheme.colorScheme.surfaceContainerLowest]（辅以微阴影），深色主题下抬升为
 * [MaterialTheme.colorScheme.surfaceContainerHighest]，避免在顶栏出现刺眼的纯黑高对比块。
 */
@Composable
internal fun ChatModeSwitch(mode: ChatMode, onModeChange: (ChatMode) -> Unit, modifier: Modifier = Modifier) {
    val isDark = LocalGimiDarkTheme.current
    val selectedIndex = ChatMode.entries.indexOf(mode).coerceIn(0, ChatMode.entries.lastIndex)
    val slide by animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "chatModeThumbSlide",
    )
    val thumbColor = if (isDark) {
        MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    }

    Layout(
        content = {
            // 滑块：采用柔和 Tonal 色阶抬升，无自绘内容，宽度由 measure 阶段按段宽定住后随 slide 平移。
            Box(
                Modifier
                    .then(
                        if (!isDark) {
                            Modifier.shadow(1.dp, RoundedCornerShape(ChatModeThumbCornerRadius), clip = false)
                        } else {
                            Modifier
                        },
                    )
                    .clip(RoundedCornerShape(ChatModeThumbCornerRadius))
                    .background(thumbColor),
            )
            ChatMode.entries.forEach { value ->
                val selected = mode == value
                val contentColor by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = tween(durationMillis = 180),
                    label = "chatModeLabel",
                )
                Text(
                    text = stringResource(if (value == ChatMode.ASSISTANT) R.string.chat_mode_assistant else R.string.chat_mode_chatbot),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = contentColor,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(ChatModeThumbCornerRadius))
                        .selectable(selected, role = Role.Tab, onClick = { onModeChange(value) })
                        .padding(horizontal = ChatModeSegmentHorizontalPadding, vertical = 7.dp),
                )
            }
        },
        measurePolicy = { measurables, constraints ->
            val height = constraints.maxHeight
            // 先不约束宽度测各档文字，取实宽定段宽。
            val loose = Constraints(minWidth = 0, maxWidth = Constraints.Infinity, minHeight = 0, maxHeight = height)
            val labels = measurables.drop(1).map { it.measure(loose) }
            val contentWidth = labels.maxOf { it.width } * labels.size
            // 调用方给固定宽（min == max）就用给定宽；否则取内容宽，但不超出可用宽。
            val width = if (constraints.hasFixedWidth) constraints.maxWidth else minOf(contentWidth, constraints.maxWidth)
            val segment = width / labels.size
            val thumb = measurables[0].measure(Constraints.fixed(segment, height))
            layout(width, height) {
                thumb.place((slide * segment).roundToInt(), 0)
                labels.forEachIndexed { index, placeable ->
                    placeable.place(
                        index * segment + (segment - placeable.width) / 2,
                        (height - placeable.height) / 2,
                    )
                }
            }
        },
        modifier = modifier
            .height(ChatModeSwitchHeight)
            .clip(RoundedCornerShape(ChatModeSwitchCornerRadius))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(3.dp),
    )
}
