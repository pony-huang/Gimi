package github.ponyhuang.gimi.feature.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import github.ponyhuang.gimi.ui.theme.LocalGimiDarkTheme

/**
 * 聊天输入舱与挂起面板共用的 M3 Tonal Surface 容器色：
 * 浅色用 [MaterialTheme.colorScheme.surfaceContainer]（`#EFEFF1`）与宣纸白画布（`#FAFAFA`）自然拉开明度差；
 * 深色用 [MaterialTheme.colorScheme.surfaceContainerLow]（`#161618`）浮于徽墨黑画布（`#0D0D0F`）之上。
 */
@Composable
internal fun chatCapsuleColor(): Color = if (LocalGimiDarkTheme.current) {
    MaterialTheme.colorScheme.surfaceContainerLow
} else {
    MaterialTheme.colorScheme.surfaceContainer
}

/**
 * 胶囊描边：遵循 M3 Tonal Surface 规范，依靠 5 级容器色阶区分层级，不再叠加粗 outline 线框。
 */
@Composable
internal fun chatCapsuleBorder(): BorderStroke? = null
