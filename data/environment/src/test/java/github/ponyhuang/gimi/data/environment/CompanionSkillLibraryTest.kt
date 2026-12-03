package github.ponyhuang.gimi.data.environment

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Bundle
import github.ponyhuang.gimi.domain.environment.EnvironmentRepository
import github.ponyhuang.gimi.domain.environment.EnvironmentStatus
import github.ponyhuang.gimi.domain.environment.RuntimeVersion
import github.ponyhuang.gimi.domain.skills.repository.SkillLibraryFailure
import github.ponyhuang.gimi.domain.skills.repository.SkillLibraryFailure.Reason
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class CompanionSkillLibraryTest {
    private val resolver = mockk<ContentResolver>()
    private val environment = mockk<EnvironmentRepository>()
    private val context = mockk<Context> { every { contentResolver } returns resolver }
    private val library = CompanionSkillLibrary(context, environment)
    private val ready = EnvironmentStatus(available = true, installed = true, enabled = true)

    @Test
    fun disabledAndIncompatibleEnvironmentsNeverReachTheSkillProvider() = runTest {
        for (status in listOf(
            ready.copy(installed = false),
            ready.copy(enabled = false),
            ready.copy(connectionAvailable = false),
            ready.copy(runtimeVersion = RuntimeVersion(1, "old", 2), bundledRuntimeVersion = RuntimeVersion(1, "new", 3)),
        )) {
            coEvery { environment.status() } returns status
            val error = runCatching { library.contains("demo") }.exceptionOrNull() as SkillLibraryFailure
            assertEquals(Reason.EnvironmentUnavailable, error.reason)
        }
        verify(exactly = 0) { resolver.call(any<Uri>(), any(), any(), any()) }
    }

    @Test
    fun mapsProviderFailuresWithoutLosingTheReason() = runTest {
        coEvery { environment.status() } returns ready
        every { resolver.call(any<Uri>(), "prepareSkill", null, any()) } answers {
            val request = arg<Bundle>(3)
            assertEquals("chat", request.getString("session"))
            assertEquals("demo", request.getString("name"))
            Bundle().apply { putString("skillFailure", "Disabled") }
        }

        val error = runCatching { library.prepareInSession("chat", "demo") }.exceptionOrNull() as SkillLibraryFailure
        assertEquals(Reason.Disabled, error.reason)
    }
}
