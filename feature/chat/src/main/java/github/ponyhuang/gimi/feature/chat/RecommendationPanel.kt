package github.ponyhuang.gimi.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import github.ponyhuang.gimi.domain.recommendation.model.AgentRecommendation
import github.ponyhuang.gimi.domain.recommendation.model.RecommendationCategory
import github.ponyhuang.gimi.ui.theme.GimiTheme

/**
 * 空会话中的全局推荐面板（M3 Tonal Suggestion Cards + 顶部居中欢迎锚点）：
 * - 上方提供轻量品牌欢迎锚点（星标徽章 + 标题），平衡空会话首屏视觉重心；
 * - 下方紧贴输入舱展示 M3 `surfaceContainer` 建议卡片（14sp `bodyMedium` + 分类图标容器），
 *   消除旧版 11sp 小灰块“像已发出历史消息残影”的错觉。
 */
@Composable
internal fun RecommendationPanel(
    recommendations: List<AgentRecommendation>,
    onRecommendationClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.stream_ai_compose_composer_input_placeholder),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
        }
        Text(
            text = stringResource(R.string.chat_recommendations_title),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp),
        )
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
            recommendations.forEach { recommendation ->
                RecommendationAction(
                    recommendation = recommendation,
                    onClick = { onRecommendationClick(recommendation.prompt) },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecommendationAction(
    recommendation: AgentRecommendation,
    onClick: () -> Unit,
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
            TooltipAnchorPosition.Above,
        ),
        tooltip = {
            PlainTooltip(maxWidth = 320.dp) {
                Text(text = recommendation.prompt)
            }
        },
        state = rememberTooltipState(isPersistent = true),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Surface(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = recommendation.prompt }
                .testTag("recommendation-${recommendation.id}"),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = recommendation.category.icon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = recommendation.prompt,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val RecommendationCategory.icon: ImageVector
    get() = when (this) {
        RecommendationCategory.REASONING -> Icons.Default.Psychology
        RecommendationCategory.VISION -> Icons.Default.ImageSearch
        RecommendationCategory.RESEARCH -> Icons.Default.Search
        RecommendationCategory.WRITING -> Icons.Default.Create
        RecommendationCategory.DEVICE -> Icons.Default.Devices
        RecommendationCategory.PRODUCTIVITY -> Icons.Default.TaskAlt
        RecommendationCategory.GENERAL -> Icons.Default.AutoAwesome
    }

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun RecommendationPanelPreview() {
    GimiTheme {
        RecommendationPanel(
            recommendations = listOf(
                AgentRecommendation(
                    id = "rec-1",
                    prompt = "查询今晚上海的天气情况",
                    category = RecommendationCategory.DEVICE,
                ),
                AgentRecommendation(
                    id = "rec-2",
                    prompt = "帮我规划从当前位置到上海虹桥火车站的驾车路线",
                    category = RecommendationCategory.RESEARCH,
                ),
                AgentRecommendation(
                    id = "rec-3",
                    prompt = "把这份会议记录整理成按负责人分组的待办事项清单并标注优先级",
                    category = RecommendationCategory.PRODUCTIVITY,
                ),
            ),
            onRecommendationClick = {},
        )
    }
}
