package github.ponyhuang.gimi.domain.voice.repository

import github.ponyhuang.gimi.domain.voice.model.CustomVoice
import github.ponyhuang.gimi.domain.voice.model.CustomVoiceScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * 自定义音色仓库：按「厂商 + 具体模型」持久化用户新建的音色。
 *
 * 新增不做重复校验，按用户输入保存；删除仅按单条记录的 [CustomVoice.uid] 生效。
 */
interface CustomVoiceRepository {
    /** 全量自定义音色状态流，供各界面按当前模型作用域实时过滤派生。 */
    val customVoices: StateFlow<List<CustomVoice>>

    /** 按模型作用域观察自定义音色列表（最新添加在前）。 */
    fun observe(scope: CustomVoiceScope): Flow<List<CustomVoice>>

    /** 新增一条自定义音色记录并返回新条目。 */
    suspend fun add(scope: CustomVoiceScope, voiceId: String, displayName: String = ""): CustomVoice

    /** 按条目唯一标识删除单条自定义音色记录。 */
    suspend fun delete(uid: String)
}
