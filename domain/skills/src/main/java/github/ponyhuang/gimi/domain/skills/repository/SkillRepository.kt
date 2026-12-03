package github.ponyhuang.gimi.domain.skills.repository

import github.ponyhuang.gimi.domain.skills.model.PreparedSkillImport
import github.ponyhuang.gimi.domain.skills.model.SkillImportSource
import github.ponyhuang.gimi.domain.skills.model.SkillLibraryState
import kotlinx.coroutines.flow.Flow

interface SkillRepository {
    fun observeLibrary(): Flow<SkillLibraryState>

    suspend fun prepareImport(source: SkillImportSource): PreparedSkillImport

    suspend fun commitImport(preparedId: String, allowReplace: Boolean)

    suspend fun discardImport(preparedId: String)

    suspend fun remove(name: String)

    /** 持久化技能的启用状态；禁用的技能不会暴露给助手运行时。 */
    suspend fun setEnabled(name: String, enabled: Boolean)
}
