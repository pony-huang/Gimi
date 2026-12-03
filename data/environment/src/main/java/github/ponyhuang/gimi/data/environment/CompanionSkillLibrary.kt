package github.ponyhuang.gimi.data.environment

import android.content.Context
import android.os.Bundle
import android.os.ParcelFileDescriptor
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import github.ponyhuang.gimi.domain.environment.EnvironmentRepository
import github.ponyhuang.gimi.domain.skills.repository.SkillLibraryFailure
import github.ponyhuang.gimi.domain.skills.repository.SkillLibraryFailure.Reason
import github.ponyhuang.gimi.domain.skills.repository.SkillLibraryStorage
import java.io.File
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 技能操作经过签名保护的运行组件。大文件经描述符传递，避免 Binder 大小限制。 */
internal class CompanionSkillLibrary @Inject constructor(
    @ApplicationContext private val context: Context,
    private val environment: EnvironmentRepository,
) : SkillLibraryStorage {
    override suspend fun isAvailable(): Boolean = environment.status().let { it.installed && it.enabled && it.runtimeUsable }

    override suspend fun contains(name: String): Boolean = call("skillContains", args(name)).getBoolean("contains")

    override suspend fun copyCatalog(destination: String) = transfer("skillCatalog", destination, OUTPUT_MODE, Bundle())

    override suspend fun copySkill(name: String, destination: String) = transfer("skillRead", destination, OUTPUT_MODE, args(name))

    override suspend fun install(name: String, archive: String, allowReplace: Boolean) =
        transfer("skillInstall", archive, ParcelFileDescriptor.MODE_READ_ONLY, args(name).apply {
            putBoolean("allowReplace", allowReplace)
        })

    override suspend fun remove(name: String) {
        call("skillRemove", args(name))
    }

    override suspend fun setEnabled(name: String, enabled: Boolean) {
        call("skillSetEnabled", args(name).apply { putBoolean("enabled", enabled) })
    }

    suspend fun prepareInSession(session: String, name: String): String =
        call("prepareSkill", args(name).apply { putString("session", session) }).getString("path")
            ?: throw SkillLibraryFailure(Reason.StorageFailure)

    private fun args(name: String) = Bundle().apply { putString("name", name) }

    private suspend fun transfer(method: String, path: String, mode: Int, args: Bundle) = withContext(Dispatchers.IO) {
        try {
            ParcelFileDescriptor.open(File(path), mode).use { descriptor ->
                call(method, args.apply { putParcelable("descriptor", descriptor) })
            }
        } catch (error: IOException) {
            throw SkillLibraryFailure(Reason.StorageFailure, error)
        }
        Unit
    }

    private suspend fun call(method: String, args: Bundle): Bundle = withContext(Dispatchers.IO) {
        if (!isAvailable()) throw SkillLibraryFailure(Reason.EnvironmentUnavailable)
        val response = try {
            context.contentResolver.call("content://$RUNTIME_PACKAGE".toUri(), method, null, args)
        } catch (error: IllegalArgumentException) {
            throw SkillLibraryFailure(Reason.EnvironmentUnavailable, error)
        } catch (error: SecurityException) {
            throw SkillLibraryFailure(Reason.EnvironmentUnavailable, error)
        } ?: throw SkillLibraryFailure(Reason.EnvironmentUnavailable)
        response.getString("skillFailure")?.let { code ->
            throw SkillLibraryFailure(Reason.entries.firstOrNull { it.name == code } ?: Reason.StorageFailure)
        }
        if (response.getBoolean("failed")) throw SkillLibraryFailure(Reason.StorageFailure)
        response
    }

    private companion object {
        const val OUTPUT_MODE = ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_TRUNCATE
    }
}
