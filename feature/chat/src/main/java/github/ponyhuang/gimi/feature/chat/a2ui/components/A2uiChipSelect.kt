package github.ponyhuang.gimi.feature.chat.a2ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import github.ponyhuang.gimi.feature.chat.R

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChipSelect(
    label: String,
    selectedValues: List<String>,
    options: List<Pair<String, String>>,
    update: ((List<String>?) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val selectedSet = selectedValues.toSet()

    // 方案 A：M3 Tonal 无框容器 + M3 FilterChip（8dp small 圆角令牌，选中态为 secondaryContainer 无描边）
    Surface(
        modifier = modifier.a2uiCardWidth().fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerLow,
        contentColor = colors.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (label.isNotBlank() || selectedSet.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (label.isNotBlank()) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.onSurface,
                        )
                    }
                    if (selectedSet.isNotEmpty()) {
                        M3TonalBadge(
                            text = stringResource(R.string.chat_a2ui_selected_count, selectedSet.size),
                            tone = "neutral",
                        )
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                options.forEach { (optionValue, optionLabel) ->
                    val isSelected = optionValue in selectedSet
                    val chipShape = MaterialTheme.shapes.small
                    val bg = if (isSelected) colors.secondaryContainer else Color.Transparent
                    val borderColor = if (isSelected) Color.Transparent else colors.outline
                    val textColor = if (isSelected) colors.onSecondaryContainer else colors.onSurfaceVariant

                    Row(
                        modifier = Modifier
                            .heightIn(min = 32.dp)
                            .clip(chipShape)
                            .background(bg, chipShape)
                            .then(
                                if (!isSelected) {
                                    Modifier.border(1.dp, borderColor, chipShape)
                                } else {
                                    Modifier
                                },
                            )
                            .semantics { selected = isSelected }
                            .clickable(enabled = update != null, role = Role.Checkbox) {
                                val next = if (isSelected) {
                                    selectedValues.filterNot { it == optionValue }
                                } else {
                                    selectedValues + optionValue
                                }
                                update?.invoke(next)
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = colors.onSecondaryContainer,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = optionLabel.ifBlank { optionValue },
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.5.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = textColor,
                        )
                    }
                }
            }
        }
    }
}
