package github.ponyhuang.gimi.environment.runtime

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RuntimeSkillLibraryTest {
    @get:Rule val directory = TemporaryFolder()

    @Test
    fun discoversSkillWrittenDirectlyByLinuxAndReadsTheLatestFiles() {
        val library = RuntimeSkillLibrary(directory.root)
        val skill = directory.newFolder("probe-skill")
        File(skill, "SKILL.md").writeText("first")
        File(skill, "scripts").mkdir()
        File(skill, "scripts/run.sh").writeText("fixture")

        assertEquals(mapOf("probe-skill/SKILL.md" to "first"), catalog(library))
        File(skill, "SKILL.md").writeText("edited")
        assertEquals(mapOf("SKILL.md" to "edited", "scripts/run.sh" to "fixture"), contents(library, "probe-skill"))
    }

    @Test
    fun importWritesItsManifestAndResourcesToTheSharedDirectory() {
        val library = RuntimeSkillLibrary(directory.root)
        library.install("example", archive("instructions", "scripts/run.sh"), allowReplace = false)

        assertEquals("instructions", File(directory.root, "example/SKILL.md").takeIf(File::isFile)?.readText())
        assertTrue(File(directory.root, "example/scripts/run.sh").isFile)
    }

    @Test
    fun replacementRetainsDisabledStateAcrossLibraryInstances() {
        val library = RuntimeSkillLibrary(directory.root)
        library.install("example", archive("first"), allowReplace = false)
        library.setEnabled("example", false)

        val reopened = RuntimeSkillLibrary(directory.root)
        assertThrows(IllegalStateException::class.java) { contents(reopened, "example") }
        reopened.install("example", archive("second"), allowReplace = true)
        assertEquals(mapOf("example/SKILL.md" to "second", "example/.disabled" to ""), catalog(reopened))
        reopened.setEnabled("example", true)
        assertEquals("second", contents(reopened, "example").getValue("SKILL.md"))
    }

    @Test
    fun failedReplacementLeavesInstalledArchiveIntact() {
        val library = RuntimeSkillLibrary(directory.root)
        library.install("example", archive("first"), allowReplace = false)

        assertThrows(IllegalStateException::class.java) { library.install("example", archive("second"), false) }
        assertThrows(IllegalArgumentException::class.java) {
            library.install("example", archive("unsafe", additionalPath = "../escaped"), true)
        }

        assertEquals(mapOf("example/SKILL.md" to "first"), catalog(library))
    }

    @Test
    fun removalClearsDisabledStateForReinstall() {
        val library = RuntimeSkillLibrary(directory.root)
        library.install("example", archive("first"), false)
        library.setEnabled("example", false)
        library.remove("example")
        assertFalse(catalog(library).keys.any { it.startsWith("example/") })

        library.install("example", archive("second"), false)
        assertEquals(mapOf("example/SKILL.md" to "second"), catalog(library))
    }

    private fun catalog(library: RuntimeSkillLibrary): Map<String, String> =
        entries(ByteArrayOutputStream().also(library::copyCatalog).toByteArray())

    private fun contents(library: RuntimeSkillLibrary, name: String): Map<String, String> =
        entries(ByteArrayOutputStream().also { library.copyEnabledArchive(name, it) }.toByteArray())

    private fun archive(content: String, additionalPath: String? = null) = ByteArrayInputStream(
        ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zip ->
                zip.putNextEntry(ZipEntry("SKILL.md"))
                zip.write(content.toByteArray())
                zip.closeEntry()
                additionalPath?.let {
                    zip.putNextEntry(ZipEntry(it))
                    zip.closeEntry()
                }
            }
        }.toByteArray(),
    )

    private fun entries(bytes: ByteArray): Map<String, String> = ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
        buildMap {
            while (true) {
                val entry = zip.nextEntry ?: break
                put(entry.name, zip.readBytes().decodeToString())
            }
        }
    }
}
