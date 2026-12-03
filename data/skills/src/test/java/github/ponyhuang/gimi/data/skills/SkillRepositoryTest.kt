package github.ponyhuang.gimi.data.skills

import app.cash.turbine.test
import github.ponyhuang.gimi.domain.skills.model.SkillImportFailure
import github.ponyhuang.gimi.domain.skills.model.SkillImportSource
import github.ponyhuang.gimi.domain.skills.model.SkillLibraryState
import github.ponyhuang.gimi.domain.skills.repository.SkillLibraryFailure
import github.ponyhuang.gimi.domain.skills.repository.SkillLibraryFailure.Reason
import github.ponyhuang.gimi.domain.skills.repository.SkillLibraryStorage
import github.ponyhuang.gimi.domain.skills.usecase.InstallSkillArchiveUseCase
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SkillRepositoryTest {
    @get:Rule val directory = TemporaryFolder()
    private val library = FakeSkillLibrary()
    private val staging get() = File(directory.root, "staging")

    @Test
    fun binaryImportIsImmediatelyDiscoverableWithItsCompleteResources() = runTest {
        val (repository, source) = fixture()
        val installed = InstallSkillArchiveUseCase(repository)(SkillImportSource.ArchiveBytes(archive()))

        assertEquals("demo", installed.name)
        val frontmatter = source.listFrontmatters().getOrThrow().single()
        assertEquals("demo", frontmatter.name)
        assertEquals("MIT", frontmatter.license)
        assertTrue(source.loadInstructions("demo").getOrThrow().contains("# Instructions"))
        assertEquals(listOf("assets/data.bin"), source.listResources("demo", "assets").getOrThrow())
        assertTrue(source.loadResource("demo", "assets/data.bin").getOrThrow().contentEquals(byteArrayOf(0, -1, 7)))
        assertTrue(staging.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun malformedShellWrittenManifestDoesNotHideOtherSkills() = runTest {
        val (repository, source) = fixture()
        InstallSkillArchiveUseCase(repository)(SkillImportSource.ArchiveBytes(archive()))
        library.archives["unfinished"] = ByteArrayOutputStream().also { bytes ->
            ZipOutputStream(bytes).use { zip ->
                zip.putNextEntry(ZipEntry("SKILL.md"))
                zip.write("# Unfinished manifest".toByteArray())
            }
        }.toByteArray()

        assertEquals(listOf("demo"), source.listFrontmatters().getOrThrow().map { it.name })
        assertTrue(source.loadInstructions("unfinished").isFailure)
    }

    @Test
    fun unavailableRuntimeStopsImportBeforeReadingTheSource() = runTest {
        library.available = false
        val (repository, _) = fixture(opener = { error("Unavailable runtime must stop import before reading") })
        val failure = runCatching { repository.prepareImport(SkillImportSource.LocalDocument("content://demo")) }
            .exceptionOrNull() as SkillImportFailure

        assertEquals(SkillImportFailure.Reason.EnvironmentUnavailable, failure.reason)
        assertTrue(staging.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun observedLibraryPausesAndRestoresInstalledSkillsWithTheEnvironment() = runTest {
        val (repository, source) = fixture()
        repository.observeLibrary().test {
            assertEquals(SkillLibraryState.Available(emptyList()), awaitItem())
            val prepared = repository.prepareImport(SkillImportSource.LocalDocument("content://demo"))
            repository.commitImport(prepared.id, allowReplace = false)
            assertEquals("demo", (awaitItem() as SkillLibraryState.Available).skills.single().name)
            repository.setEnabled("demo", false)
            assertFalse((awaitItem() as SkillLibraryState.Available).skills.single().enabled)
            assertTrue(source.listFrontmatters().getOrThrow().isEmpty())
            assertTrue(source.loadInstructions("demo").isFailure)

            library.available = false
            assertEquals(SkillLibraryState.Unavailable, awaitItem())
            library.available = true
            assertFalse((awaitItem() as SkillLibraryState.Available).skills.single().enabled)

            repository.setEnabled("demo", true)
            assertTrue((awaitItem() as SkillLibraryState.Available).skills.single().enabled)
            repository.remove("demo")
            assertEquals(SkillLibraryState.Available(emptyList()), awaitItem())
        }
    }

    @Test
    fun cancellationDuringImportPreparationReleasesTheTicket() = runTest {
        val importing = Job()
        val (repository, _) = fixture(opener = {
            importing.cancel()
            ByteArrayInputStream(archive())
        })
        val error = runCatching {
            withContext(importing) { repository.prepareImport(SkillImportSource.LocalDocument("content://demo")) }
        }.exceptionOrNull()

        assertTrue(error is CancellationException)
        assertTrue(staging.listFiles().orEmpty().isEmpty())
        assertTrue(library.archives.isEmpty())
    }

    @Test
    fun rejectsInvalidBinaryArchiveAndCleansStaging() = runTest {
        val (repository, _) = fixture()
        val failure = runCatching {
            repository.prepareImport(SkillImportSource.ArchiveBytes("not a zip".toByteArray()))
        }.exceptionOrNull() as SkillImportFailure
        assertEquals(SkillImportFailure.Reason.InvalidStructure, failure.reason)
        assertTrue(staging.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun archiveInputChecksSizeAndSourceBeforeExtraction() = runTest {
        val reader = SkillArchiveReader(OkHttpClient()) { null }
        for ((source, reason) in listOf(
            SkillImportSource.ArchiveBytes(ByteArray(20 * 1024 * 1024 + 1)) to SkillImportFailure.Reason.ArchiveTooLarge,
            SkillImportSource.Url("http://example.com/skill.zip") to SkillImportFailure.Reason.InvalidSource,
            SkillImportSource.LocalDocument("content://missing") to SkillImportFailure.Reason.InvalidSource,
        )) {
            val failure = runCatching { reader.open(source).close() }.exceptionOrNull() as SkillImportFailure
            assertEquals(reason, failure.reason)
        }
    }

    @Test
    fun importWorkRunsOnConfiguredDispatcher() = runTest {
        val executor = Executors.newSingleThreadExecutor { task -> Thread(task, "skill-import-worker") }
        executor.asCoroutineDispatcher().use { dispatcher ->
            var openerThread = ""
            val store = SkillArchiveStore(staging)
            val source = LinuxSkillSource(library, store)
            val reader = SkillArchiveReader(OkHttpClient()) {
                openerThread = Thread.currentThread().name
                ByteArrayInputStream(archive())
            }
            val repository = LinuxSkillRepository(store, reader, library, source, dispatcher)

            repository.prepareImport(SkillImportSource.LocalDocument("content://demo"))
            assertEquals("skill-import-worker", openerThread)
        }
    }

    private fun TestScope.fixture(
        opener: (String) -> ByteArrayInputStream = { ByteArrayInputStream(archive()) },
    ): Pair<LinuxSkillRepository, LinuxSkillSource> {
        val store = SkillArchiveStore(staging)
        val source = LinuxSkillSource(library, store)
        val repository = LinuxSkillRepository(
            store, SkillArchiveReader(OkHttpClient(), opener), library, source, StandardTestDispatcher(testScheduler),
        )
        return repository to source
    }

    private class FakeSkillLibrary : SkillLibraryStorage {
        var available = true
        val archives = mutableMapOf<String, ByteArray>()
        private val disabled = mutableSetOf<String>()

        override suspend fun isAvailable() = available

        override suspend fun contains(name: String): Boolean {
            checkReady()
            return name in archives
        }

        override suspend fun copyCatalog(destination: String) {
            checkReady()
            ZipOutputStream(File(destination).outputStream()).use { zip ->
                for ((name, bytes) in archives) {
                    ZipInputStream(ByteArrayInputStream(bytes)).use { input ->
                        while (true) {
                            val entry = input.nextEntry ?: break
                            if (entry.name != "SKILL.md") continue
                            zip.putNextEntry(ZipEntry("$name/SKILL.md"))
                            input.copyTo(zip)
                            zip.closeEntry()
                        }
                    }
                    if (name in disabled) {
                        zip.putNextEntry(ZipEntry("$name/.disabled"))
                        zip.closeEntry()
                    }
                }
            }
        }

        override suspend fun copySkill(name: String, destination: String) {
            checkReady()
            if (name in disabled) throw SkillLibraryFailure(Reason.Disabled)
            File(destination).writeBytes(archives[name] ?: throw SkillLibraryFailure(Reason.NotInstalled))
        }

        override suspend fun install(name: String, archive: String, allowReplace: Boolean) {
            checkReady()
            if (!allowReplace && name in archives) throw SkillLibraryFailure(Reason.ReplacementNotAllowed)
            archives[name] = File(archive).readBytes()
        }

        override suspend fun remove(name: String) {
            checkReady()
            archives.remove(name)
            disabled.remove(name)
        }

        override suspend fun setEnabled(name: String, enabled: Boolean) {
            checkReady()
            if (enabled) disabled.remove(name) else disabled.add(name)
        }

        private fun checkReady() {
            if (!available) throw SkillLibraryFailure(Reason.EnvironmentUnavailable)
        }
    }

    private fun archive(): ByteArray = ByteArrayOutputStream().apply {
        ZipOutputStream(this).use { zip ->
            zip.putNextEntry(ZipEntry("demo/SKILL.md"))
            zip.write("---\nname: demo\ndescription: Demo\nlicense: MIT\n---\n\n# Instructions".toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("demo/assets/data.bin"))
            zip.write(byteArrayOf(0, -1, 7))
            zip.closeEntry()
        }
    }.toByteArray()
}
