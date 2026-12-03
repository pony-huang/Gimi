package github.ponyhuang.gimi.domain.skills.repository

/** Agent 与运行组件共同使用的 Linux 技能目录，独立于用户自定义的 HOME。 */
const val LOCAL_SKILL_DIRECTORY = "/home/agent/.agents/skills"

/** 本地环境技能库的进程间存储接口。归档路径指向调用方拥有的临时文件。 */
interface SkillLibraryStorage {
    suspend fun isAvailable(): Boolean
    suspend fun contains(name: String): Boolean

    /** 导出各技能的 SKILL.md 及禁用标记，归档内每项技能使用名称作为一级目录。 */
    suspend fun copyCatalog(destination: String)

    /** 导出一个已启用技能，归档根目录为其 SKILL.md 所在目录。 */
    suspend fun copySkill(name: String, destination: String)

    /** 安装经过校验的单技能归档，SKILL.md 位于归档根目录。 */
    suspend fun install(name: String, archive: String, allowReplace: Boolean)
    suspend fun remove(name: String)
    suspend fun setEnabled(name: String, enabled: Boolean)
}

/** 本地环境技能库的稳定失败分类，用于设置页和 Agent 恢复提示。 */
class SkillLibraryFailure(val reason: Reason, cause: Throwable? = null) : IllegalStateException(reason.name, cause) {
    enum class Reason { EnvironmentUnavailable, NotInstalled, Disabled, ReplacementNotAllowed, StorageFailure }
}
