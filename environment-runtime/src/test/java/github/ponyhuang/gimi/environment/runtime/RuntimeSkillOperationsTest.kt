package github.ponyhuang.gimi.environment.runtime

import android.os.Bundle
import android.os.ParcelFileDescriptor
import github.ponyhuang.gimi.domain.skills.repository.LOCAL_SKILL_DIRECTORY
import github.ponyhuang.gimi.domain.skills.repository.SkillLibraryFailure
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RuntimeSkillOperationsTest {
    @Before
    fun setUp() {
        // Robolectric 每个测试方法重建 Application；沿用上一个测试的单例会绑定旧 filesDir，
        // 导致本测试写入的 installed 标记对引擎不可见并误报环境未安装。
        RuntimeEngine::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
    }

    @Test
    fun installsInLinuxAndPreparesPerConversationOnlyWhileEnabled() {
        val app = RuntimeEnvironment.getApplication()
        val root = File(app.filesDir, "rootfs")
        File(app.filesDir, "installed").writeText("debian")
        val engine = RuntimeEngine.get(app)
        engine.disable()
        val skill = Bundle().apply { putString("name", "demo") }
        val unavailable = assertThrows(SkillLibraryFailure::class.java) { engine.call("skillContains", skill) }
        assertEquals(SkillLibraryFailure.Reason.EnvironmentUnavailable, unavailable.reason)

        engine.enable()
        val zip = File(app.cacheDir, "demo.zip")
        ZipOutputStream(zip.outputStream()).use { archive ->
            for ((name, content) in listOf("SKILL.md" to "Instructions", "scripts/run.py" to "print('hello')")) {
                archive.putNextEntry(ZipEntry(name))
                archive.write(content.toByteArray())
                archive.closeEntry()
            }
        }
        engine.call("skillInstall", Bundle(skill).apply {
            putParcelable("descriptor", ParcelFileDescriptor.open(zip, ParcelFileDescriptor.MODE_READ_ONLY))
        })
        val installed = File(root, "${LOCAL_SKILL_DIRECTORY.trimStart('/')}/demo")
        assertEquals("Instructions", File(installed, "SKILL.md").readText())

        fun prepare(session: String): String = checkNotNull(engine.call("prepareSkill", Bundle(skill).apply {
            putString("session", session)
        }).getString("path"))

        val first = prepare("first")
        val second = prepare("second")
        assertNotEquals(first, second)
        assertEquals("print('hello')", File(root, first.trimStart('/') + "/scripts/run.py").readText())
        assertEquals(first, prepare("first"))
        File(installed, "scripts/run.py").writeText("print('updated')")
        val updated = prepare("first")
        assertNotEquals(first, updated)
        assertEquals("print('updated')", File(root, updated.trimStart('/') + "/scripts/run.py").readText())

        engine.call("skillSetEnabled", Bundle(skill).apply { putBoolean("enabled", false) })
        engine.disable()
        assertEquals(SkillLibraryFailure.Reason.EnvironmentUnavailable,
            assertThrows(SkillLibraryFailure::class.java) { prepare("first") }.reason)
        engine.enable()
        assertTrue(engine.call("skillContains", skill).getBoolean("contains"))
        assertEquals(SkillLibraryFailure.Reason.Disabled,
            assertThrows(SkillLibraryFailure::class.java) { prepare("first") }.reason)
    }
}
