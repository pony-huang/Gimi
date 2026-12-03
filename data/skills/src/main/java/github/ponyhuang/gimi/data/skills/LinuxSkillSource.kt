package github.ponyhuang.gimi.data.skills

import com.google.adk.kt.skills.Frontmatter
import com.google.adk.kt.skills.NewFileSystemSource
import com.google.adk.kt.skills.SkillSource
import com.google.adk.kt.skills.SkillSourceException
import github.ponyhuang.gimi.domain.skills.model.InstalledSkill
import github.ponyhuang.gimi.domain.skills.model.SkillImportFailure
import github.ponyhuang.gimi.domain.skills.repository.SkillLibraryFailure
import github.ponyhuang.gimi.domain.skills.repository.SkillLibraryStorage
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 使用 ADK 解析运行组件提供的只读临时归档，每次读取使用当前技能版本和开关。 */
internal class LinuxSkillSource(
    private val library: SkillLibraryStorage,
    private val archives: SkillArchiveStore,
) : SkillSource {
    suspend fun installed(): List<InstalledSkill> = readCatalog { metadata, enabled ->
        InstalledSkill(metadata.name, metadata.description, enabled)
    }

    override suspend fun listFrontmatters(): Result<List<Frontmatter>> = sourceResult {
        if (!library.isAvailable()) return@sourceResult emptyList()
        readCatalog { metadata, enabled -> metadata.takeIf { enabled } }.filterNotNull()
    }

    override suspend fun listResources(skillName: String, resourceDirectoryPath: String): Result<List<String>> =
        readSkill(skillName) { it.listResources(skillName, resourceDirectoryPath).getOrThrow() }

    override suspend fun loadFrontmatter(skillName: String): Result<Frontmatter> =
        readSkill(skillName) { it.loadFrontmatter(skillName).getOrThrow() }

    override suspend fun loadInstructions(skillName: String): Result<String> =
        readSkill(skillName) { it.loadInstructions(skillName).getOrThrow() }

    override suspend fun loadResource(skillName: String, resourcePath: String): Result<ByteArray> =
        readSkill(skillName) { it.loadResource(skillName, resourcePath).getOrThrow() }

    private suspend fun <T> readCatalog(row: (Frontmatter, Boolean) -> T): List<T> =
        archives.read(copyArchive = library::copyCatalog) { root ->
            val source = NewFileSystemSource(root.absolutePath)
            // shell 中正在编辑的清单可能暂时无效，逐项解析以便其他技能继续可用。
            root.listFiles().orEmpty().filter(File::isDirectory).sortedBy(File::getName).mapNotNull { directory ->
                val metadata = source.loadFrontmatter(directory.name).getOrElse { error ->
                    if (error is SkillSourceException) return@mapNotNull null
                    throw error
                }
                row(metadata, !File(directory, ".disabled").exists())
            }
        }

    private suspend fun <T> readSkill(name: String, read: suspend (SkillSource) -> T): Result<T> = sourceResult {
        if (!SKILL_NAME.matches(name) || "--" in name) throw SkillSourceException("Invalid skill name.")
        archives.read(name, { destination -> library.copySkill(name, destination) }) { root ->
            read(NewFileSystemSource(root.absolutePath))
        }
    }

    private suspend fun <T> sourceResult(block: suspend () -> T): Result<T> = withContext(Dispatchers.IO) {
        try {
            Result.success(block())
        } catch (error: SkillLibraryFailure) {
            val message = when (error.reason) {
                SkillLibraryFailure.Reason.EnvironmentUnavailable -> "Skills require an enabled local Linux environment. Use get_environment_status."
                SkillLibraryFailure.Reason.Disabled -> "The skill is disabled. Enable it in Skills settings."
                SkillLibraryFailure.Reason.NotInstalled -> "The skill is not installed. Use list_skills to see available skills."
                else -> "Could not read the skill library."
            }
            Result.failure(SkillSourceException(message))
        } catch (error: SkillSourceException) {
            Result.failure(error)
        } catch (_: SkillImportFailure) {
            Result.failure(SkillSourceException("The skill archive could not be read."))
        } catch (_: IOException) {
            Result.failure(SkillSourceException("The skill archive could not be read."))
        }
    }

    private companion object {
        val SKILL_NAME = Regex("[a-z0-9](?:[a-z0-9-]{0,62}[a-z0-9])?")
    }
}
