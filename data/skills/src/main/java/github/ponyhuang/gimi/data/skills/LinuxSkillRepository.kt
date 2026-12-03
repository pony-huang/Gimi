package github.ponyhuang.gimi.data.skills

import com.google.adk.kt.skills.SkillSourceException
import github.ponyhuang.gimi.domain.skills.model.PreparedSkillImport
import github.ponyhuang.gimi.domain.skills.model.SkillImportFailure
import github.ponyhuang.gimi.domain.skills.model.SkillImportSource
import github.ponyhuang.gimi.domain.skills.model.SkillLibraryState
import github.ponyhuang.gimi.domain.skills.repository.SkillLibraryFailure
import github.ponyhuang.gimi.domain.skills.repository.SkillLibraryStorage
import github.ponyhuang.gimi.domain.skills.repository.SkillRepository
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

internal class LinuxSkillRepository(
    private val archives: SkillArchiveStore,
    private val archiveReader: SkillArchiveReader,
    private val library: SkillLibraryStorage,
    private val source: LinuxSkillSource,
    private val workerDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : SkillRepository {
    private val changes = MutableStateFlow(0L)

    override fun observeLibrary(): Flow<SkillLibraryState> = flow {
        // 环境可从运行组件独立关闭。仅在设置页订阅期间检查状态，状态变化才重新读取目录。
        while (true) {
            emit(library.isAvailable())
            delay(1_000)
        }
    }.distinctUntilChanged().combine(changes) { ready, _ ->
        if (!ready) SkillLibraryState.Unavailable else readLibrary()
    }.distinctUntilChanged().flowOn(workerDispatcher)

    override suspend fun prepareImport(source: SkillImportSource): PreparedSkillImport {
        var pending: PreparedSkillImport? = null
        var delivered = false
        try {
            val prepared = worker {
                if (!library.isAvailable()) throw SkillLibraryFailure(SkillLibraryFailure.Reason.EnvironmentUnavailable)
                archiveReader.open(source).use { input ->
                    archives.prepare(input, (source as? SkillImportSource.Url)?.directory)
                }.also { pending = it }.let { it.copy(replacesExisting = library.contains(it.name)) }
            }
            delivered = true
            return prepared
        } finally {
            // 调用者没收到票据时，暂存目录由仓储回收，包括 IO 切回调用方时被取消的情况。
            if (!delivered) pending?.let { withContext(NonCancellable + workerDispatcher) { archives.discard(it.id) } }
        }
    }

    override suspend fun commitImport(preparedId: String, allowReplace: Boolean) = mutate {
        archives.commit(preparedId) { name, archive -> library.install(name, archive.absolutePath, allowReplace) }
    }

    override suspend fun discardImport(preparedId: String) {
        worker { archives.discard(preparedId) }
    }

    override suspend fun remove(name: String) = mutate { library.remove(name) }

    override suspend fun setEnabled(name: String, enabled: Boolean) = mutate { library.setEnabled(name, enabled) }

    private suspend fun mutate(operation: suspend () -> Unit) = worker {
        try {
            operation()
        } finally {
            changes.update { it + 1 }
        }
    }

    private suspend fun readLibrary(): SkillLibraryState = try {
        SkillLibraryState.Available(source.installed())
    } catch (error: SkillLibraryFailure) {
        if (error.reason == SkillLibraryFailure.Reason.EnvironmentUnavailable) SkillLibraryState.Unavailable
        else SkillLibraryState.ReadFailed
    } catch (_: SkillImportFailure) {
        SkillLibraryState.ReadFailed
    } catch (_: SkillSourceException) {
        SkillLibraryState.ReadFailed
    } catch (_: IOException) {
        SkillLibraryState.ReadFailed
    }

    private suspend fun <T> worker(operation: suspend () -> T): T = withContext(workerDispatcher) {
        try {
            operation()
        } catch (error: SkillLibraryFailure) {
            val reason = when (error.reason) {
                SkillLibraryFailure.Reason.EnvironmentUnavailable -> SkillImportFailure.Reason.EnvironmentUnavailable
                SkillLibraryFailure.Reason.ReplacementNotAllowed -> SkillImportFailure.Reason.ReplacementNotAllowed
                else -> SkillImportFailure.Reason.StorageFailure
            }
            throw SkillImportFailure(reason, reason.name, error)
        } catch (error: IOException) {
            throw SkillImportFailure(SkillImportFailure.Reason.StorageFailure, "The skill operation failed.", error)
        }
    }
}
