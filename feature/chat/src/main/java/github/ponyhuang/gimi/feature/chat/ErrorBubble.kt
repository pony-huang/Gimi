package github.ponyhuang.gimi.feature.chat

import android.content.ClipData
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import github.ponyhuang.gimi.domain.conversation.model.Message
import github.ponyhuang.gimi.domain.conversation.model.Messages
import github.ponyhuang.gimi.ui.chatcontent.ChatMessageBubble
import github.ponyhuang.gimi.ui.theme.GimiTheme
import github.ponyhuang.gimi.ui.theme.LocalGimiDarkTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

/** 默认折叠状态下的最大显示行数；超过此行数时展示底部「展开完整信息 / 收起」操作行。 */
private const val ERROR_COLLAPSED_MAX_LINES = 3

/**
 * 错误气泡（方案 B · 柔和降饱和 M3 Tonal 红底卡片）：
 * - 容器采用 `MaterialTheme.shapes.large`（16.dp 圆角），并将 `errorContainer` 柔化混合到 `surface`
 *   （浅色 42% / 深色 36%），消除高饱和大粉块在黑白墨灰画布上的刺眼感；
 * - 左侧固定搭配 `ErrorOutline` 错误图标，符合品牌规范“颜色 + 图标共同传达错误语义”；
 * - 不对错误来源做特定业务假设（兼容短报错、底层异常堆栈、长 JSON）：
 *   - 短异常（≤ 3 行）：单行/多行紧凑呈现 + 右侧一键复制图标按钮；
 *   - 长异常（> 3 行）：默认折叠为 3 行防止连续刷屏，底部浮现「展开完整信息 / 收起」与「复制」入口。
 */
@Composable
fun ErrorBubble(
    message: Message,
    modifier: Modifier = Modifier,
) {
    val errorText = message.error.orEmpty()
    val isDark = LocalGimiDarkTheme.current
    val colorScheme = MaterialTheme.colorScheme
    val containerColor = colorScheme.errorContainer
        .copy(alpha = if (isDark) 0.36f else 0.42f)
        .compositeOver(colorScheme.surface)
    val contentColor = colorScheme.onErrorContainer
    val accentColor = colorScheme.error

    var expanded by rememberSaveable(message.id) { mutableStateOf(false) }
    var hasOverflow by remember(errorText) { mutableStateOf(false) }
    val isCollapsible = hasOverflow || expanded

    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val copiedMessage = stringResource(R.string.chat_message_copied)
    var justCopied by remember(message.id) { mutableStateOf(false) }

    val copyError: () -> Unit = {
        scope.launch {
            clipboard.setClipEntry(
                ClipEntry(ClipData.newPlainText("error message", errorText)),
            )
            justCopied = true
            Toast.makeText(context, copiedMessage, Toast.LENGTH_SHORT).show()
            delay(1_600.milliseconds)
            justCopied = false
        }
    }

    ChatMessageBubble(
        role = message.role.toChatBubbleRole(),
        modifier = modifier,
        assistantHorizontalInset = 4.dp,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(),
            color = containerColor,
            contentColor = contentColor,
            shape = MaterialTheme.shapes.large,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = if (isCollapsible) Alignment.Top else Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier
                            .padding(top = if (isCollapsible) 2.dp else 0.dp)
                            .size(18.dp),
                    )
                    Text(
                        text = errorText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = contentColor,
                        maxLines = if (expanded) Int.MAX_VALUE else ERROR_COLLAPSED_MAX_LINES,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { layoutResult ->
                            if (!expanded && layoutResult.hasVisualOverflow) {
                                hasOverflow = true
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    if (!isCollapsible) {
                        IconButton(
                            onClick = copyError,
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = if (justCopied) Icons.Default.Check else Icons.Default.ContentCopy,
                                contentDescription = stringResource(R.string.chat_error_copy),
                                tint = accentColor,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }

                if (isCollapsible) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 28.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { expanded = !expanded }
                                .padding(vertical = 2.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(
                                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(
                                    if (expanded) R.string.chat_error_collapse else R.string.chat_error_expand,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = accentColor,
                            )
                        }

                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = copyError)
                                .padding(vertical = 2.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = if (justCopied) Icons.Default.Check else Icons.Default.ContentCopy,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = stringResource(
                                    if (justCopied) R.string.chat_message_copied else R.string.chat_error_copy,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = accentColor,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ── Preview ──────────────────────────────────────────────────────────────

@Preview(name = "短异常 · 浅色", showBackground = true, widthDp = 390)
@Preview(
    name = "短异常 · 深色",
    showBackground = true,
    widthDp = 390,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun ErrorBubbleShortPreview() {
    GimiTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            ErrorBubble(
                message = Messages.fromError("java.net.SocketTimeoutException: Read timed out"),
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}

@Preview(name = "长异常折叠 · 浅色", showBackground = true, widthDp = 390)
@Preview(
    name = "长异常折叠 · 深色",
    showBackground = true,
    widthDp = 390,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun ErrorBubbleLongPreview() {
    GimiTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            ErrorBubble(
                message = Messages.fromError(
                    """400: 400: {"type":"error","error":{"type":"invalid_request_error","message":"The latest_reminder message is unavailable for model deepseek-v4-pro. Please use deepseek-flash instead. (request_id: 81108333-cbbf-403b-bfec-b1d02337d735)"}}""",
                ),
                modifier = Modifier.padding(12.dp),
            )
        }
    }
}
