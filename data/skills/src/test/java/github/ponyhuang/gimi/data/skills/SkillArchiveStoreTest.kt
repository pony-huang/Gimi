package github.ponyhuang.gimi.data.skills

import github.ponyhuang.gimi.domain.skills.model.SkillImportFailure
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SkillArchiveStoreTest {
    private lateinit var testRoot: File
    private lateinit var stagingRoot: File
    private lateinit var store: SkillArchiveStore

    @Before
    fun setUp() {
        testRoot = createTempDirectory("skill-store-").toFile()
        stagingRoot = File(testRoot, "staging")
        store = SkillArchiveStore(stagingRoot)
    }

    @After
    fun tearDown() {
        testRoot.deleteRecursively()
    }

    @Test
    fun preparesAndCommitsSingleSkillArchive() = runTest {
        val prepared = store.prepare(validArchive("zhihu-search", "搜索知乎"))

        assertEquals("zhihu-search", prepared.name)
        assertEquals("搜索知乎", prepared.description)
        assertFalse(prepared.replacesExisting)

        store.commit(prepared.id) { name, archive ->
            assertEquals("zhihu-search", name)
            ZipFile(archive).use { zip ->
                assertEquals(setOf("SKILL.md", "scripts/example.py"), zip.entries().asSequence().map { it.name }.toSet())
                assertEquals(0L, zip.getEntry("SKILL.md").time)
            }
        }
        assertTrue(stagingRoot.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun rejectsArchiveWithMultipleTopLevelDirectories() = runTest {
        val failure = runCatching {
            store.prepare(
                archive(
                    "first/SKILL.md" to skillMd("first", "First"),
                    "second/SKILL.md" to skillMd("second", "Second"),
                ),
            )
        }.exceptionOrNull() as SkillImportFailure

        assertEquals(SkillImportFailure.Reason.InvalidStructure, failure.reason)
        assertTrue(stagingRoot.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun rejectsZipSlipEntry() = runTest {
        val failure = runCatching {
            store.prepare(
                archive(
                    "safe/SKILL.md" to skillMd("safe", "Safe"),
                    "../escaped.txt" to "escaped",
                ),
            )
        }.exceptionOrNull() as SkillImportFailure

        assertEquals(SkillImportFailure.Reason.UnsafeArchive, failure.reason)
        assertFalse(File(testRoot.parentFile, "escaped.txt").exists())
    }

    @Test
    fun rejectsMalformedFrontmatter() = runTest {
        val failure = runCatching {
            store.prepare(archive("demo/SKILL.md" to "# Missing frontmatter"))
        }.exceptionOrNull() as SkillImportFailure

        assertEquals(SkillImportFailure.Reason.InvalidManifest, failure.reason)
    }

    @Test
    fun rejectsArchiveThatExceedsCompressedLimit() = runTest {
        store = SkillArchiveStore(
            stagingRoot,
            SkillArchiveLimits(
                archiveBytes = 16,
                extractedBytes = 1_024,
                entries = 10,
            ),
        )

        val failure = runCatching {
            store.prepare(validArchive("demo", "Demo"))
        }.exceptionOrNull() as SkillImportFailure

        assertEquals(SkillImportFailure.Reason.ArchiveTooLarge, failure.reason)
    }

    @Test
    fun rejectsArchiveThatExceedsExtractedLimit() = runTest {
        store = SkillArchiveStore(
            stagingRoot,
            SkillArchiveLimits(
                archiveBytes = 10_000,
                extractedBytes = 10,
                entries = 10,
            ),
        )

        val failure = runCatching {
            store.prepare(validArchive("demo", "Demo"))
        }.exceptionOrNull() as SkillImportFailure

        assertEquals(SkillImportFailure.Reason.ArchiveTooLarge, failure.reason)
    }

    @Test
    fun rejectsArchiveThatExceedsEntryLimit() = runTest {
        store = SkillArchiveStore(
            stagingRoot,
            SkillArchiveLimits(
                archiveBytes = 10_000,
                extractedBytes = 10_000,
                entries = 1,
            ),
        )

        val failure = runCatching {
            store.prepare(validArchive("demo", "Demo"))
        }.exceptionOrNull() as SkillImportFailure

        assertEquals(SkillImportFailure.Reason.TooManyEntries, failure.reason)
    }

    @Test
    fun readsCatalogArchive() = runTest {
        val bytes = archive(
            "demo/SKILL.md" to skillMd("demo", "Demo"),
            "demo/.disabled" to "",
        ).readBytes()

        val names = store.read(
            copyArchive = { path -> File(path).writeBytes(bytes) },
            useFiles = { root -> root.walkTopDown().filter { it.isFile }.map { it.relativeTo(root).invariantSeparatorsPath }.sorted().toList() },
        )

        assertEquals(listOf("demo/.disabled", "demo/SKILL.md"), names)
        assertTrue(stagingRoot.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun rejectsCatalogArchiveThatExceedsExtractedLimit() = runTest {
        store = SkillArchiveStore(
            stagingRoot,
            catalogLimits = SkillArchiveLimits(archiveBytes = 10_000, extractedBytes = 10, entries = 10),
        )
        val bytes = archive("demo/SKILL.md" to skillMd("demo", "Demo")).readBytes()

        val failure = runCatching {
            store.read(copyArchive = { path -> File(path).writeBytes(bytes) }, useFiles = {})
        }.exceptionOrNull() as SkillImportFailure

        assertEquals(SkillImportFailure.Reason.ArchiveTooLarge, failure.reason)
        assertTrue(stagingRoot.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun discardsOnlyTheSelectedTicket() = runTest {
        val prepared = store.prepare(validArchive("demo", "Demo"))
        val other = store.prepare(validArchive("other", "Other"))
        store.discard(prepared.id)

        assertEquals(listOf(other.id), stagingRoot.listFiles().orEmpty().map { it.name })
        val failure = runCatching { store.commit(prepared.id) { _, _ -> error("Discarded ticket") } }
            .exceptionOrNull() as SkillImportFailure
        assertEquals(SkillImportFailure.Reason.PreparedImportNotFound, failure.reason)
    }

    @Test
    fun installsSelectedSkillFromRepositoryArchive() = runTest {
        val prepared = store.prepare(archive(
            "repo-main/README.md" to "Repository",
            "repo-main/skills/demo/SKILL.md" to skillMd("demo", "Demo"),
            "repo-main/skills/demo/scripts/main.py" to "print('ok')",
            "repo-main/skills/other/SKILL.md" to skillMd("other", "Other"),
        ), directory = "repo-main/skills/demo")
        store.commit(prepared.id) { name, archive ->
            assertEquals("demo", name)
            ZipFile(archive).use { zip ->
                assertEquals(setOf("SKILL.md", "scripts/main.py"), zip.entries().asSequence().map { it.name }.toSet())
            }
        }
    }

    @Test
    fun selectedDirectoryCannotEscapeArchiveOrSelectMissingSkill() = runTest {
        for (directory in listOf("../outside", "/demo", "missing")) {
            val failure = runCatching { store.prepare(validArchive("demo", "Demo"), directory) }.exceptionOrNull()
            assertTrue(failure is SkillImportFailure)
            assertTrue(stagingRoot.listFiles().orEmpty().isEmpty())
        }
    }

    @Test
    fun selectedSkillWithMissingDescriptionReturnsManifestError() = runTest {
        val failure = runCatching {
            store.prepare(archive("repo-main/demo/SKILL.md" to "---\nname: demo\n---\nInstructions"), "repo-main/demo")
        }.exceptionOrNull() as SkillImportFailure
        assertEquals(SkillImportFailure.Reason.InvalidManifest, failure.reason)
        assertTrue(stagingRoot.listFiles().orEmpty().isEmpty())
    }

    private fun validArchive(name: String, description: String) =
        archive(
            "$name/SKILL.md" to skillMd(name, description),
            "$name/scripts/example.py" to "print('ok')",
        )

    private fun skillMd(name: String, description: String) = """
        ---
        name: $name
        description: $description
        ---

        # Instructions
    """.trimIndent()

    private fun archive(vararg entries: Pair<String, String>): ByteArrayInputStream {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            entries.forEach { (path, content) ->
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return ByteArrayInputStream(bytes.toByteArray())
    }
}
