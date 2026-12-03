package github.ponyhuang.gimi.feature.chat.a2ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 横向 List 的子项可能收到无限宽，普通卡片仍以父容器的可用宽度为准。 */
@Composable
internal fun Modifier.a2uiCardWidth(): Modifier =
    widthIn(max = LocalConfiguration.current.screenWidthDp.coerceAtLeast(1).dp)

@Composable
internal fun Modifier.boundedHorizontalScroll(): Modifier =
    a2uiCardWidth().horizontalScroll(rememberScrollState())

@Composable
internal fun BoxWithConstraintsScope.fitsTwoColumns(gap: Dp): Boolean {
    val minimumCellWidth = 116.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    return maxWidth >= minimumCellWidth * 2 + gap
}

@Composable
internal fun AdaptiveLabelValue(
    label: String,
    value: String,
    valueStyle: TextStyle,
    modifier: Modifier = Modifier,
    labelStyle: TextStyle = MaterialTheme.typography.bodySmall,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    hint: String = "",
    scrollLongValue: Boolean = true,
) {
    val secondaryColor = MaterialTheme.colorScheme.onSurfaceVariant
    val hintStyle = MaterialTheme.typography.labelSmall
    val textMeasurer = rememberTextMeasurer(cacheSize = 3)
    val gap = 12.dp

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val available = constraints.maxWidth
        val valueWidth = textMeasurer.measure(value, valueStyle, softWrap = false).size.width
        val labelWidth = textMeasurer.measure(label, labelStyle, softWrap = false).size.width
        val hintWidth = if (hint.isBlank()) 0 else {
            textMeasurer.measure(hint, hintStyle, softWrap = false).size.width
        }
        val gapPx = with(LocalDensity.current) { gap.roundToPx() }
        val inline = labelWidth + gapPx + maxOf(valueWidth, hintWidth) <= available
        val labelContent: @Composable () -> Unit = {
            Text(label, style = labelStyle, color = secondaryColor)
        }
        val valueContent: @Composable () -> Unit = {
            Column(horizontalAlignment = if (inline) Alignment.End else Alignment.Start) {
                // 完整标识符可单独横滑，带空格的正文仍按卡片宽度换行。
                val scrollValue = scrollLongValue && valueWidth > available && value.all { it in '!'..'~' }
                Text(
                    text = value,
                    modifier = if (scrollValue) Modifier.boundedHorizontalScroll() else Modifier,
                    style = valueStyle,
                    color = valueColor,
                    softWrap = !scrollValue,
                    textAlign = if (inline) TextAlign.End else TextAlign.Start,
                )
                if (hint.isNotBlank()) {
                    Text(hint, style = hintStyle, color = secondaryColor)
                }
            }
        }
        if (inline) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(gap, Alignment.End),
            ) {
                // 权重占据剩余空间，让短值靠尾端对齐。
                Column(Modifier.weight(1f)) { labelContent() }
                valueContent()
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                labelContent()
                valueContent()
            }
        }
    }
}
