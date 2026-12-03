package github.ponyhuang.gimi.data.conversation.repository

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import github.ponyhuang.gimi.data.conversation.local.ConversationToolConfigurationCodec
import github.ponyhuang.gimi.domain.conversation.model.ConversationToolConfiguration
import javax.inject.Inject
import javax.inject.Singleton

/** 保存空白助手会话中手动调整过的官方工具选择，由会话解析器串行读写。 */
@Singleton
class OfficialToolDefaultsPreferences @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val preferences = context.getSharedPreferences("official_tool_defaults", Context.MODE_PRIVATE)

    internal fun read(): Map<String, Set<String>> =
        ConversationToolConfigurationCodec.decode(preferences.getString(SELECTIONS_KEY, null))
            ?.enabledOfficialFunctionIds.orEmpty()

    internal fun remember(toolId: String, functionIds: Set<String>) {
        val configuration = ConversationToolConfiguration(
            enabledOfficialFunctionIds = read() + (toolId to functionIds),
        )
        preferences.edit {
            putString(SELECTIONS_KEY, ConversationToolConfigurationCodec.encode(configuration))
        }
    }

    private companion object {
        const val SELECTIONS_KEY = "selections"
    }
}
