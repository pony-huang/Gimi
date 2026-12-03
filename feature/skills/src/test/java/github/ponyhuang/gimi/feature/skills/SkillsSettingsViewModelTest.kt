package github.ponyhuang.gimi.feature.skills

import app.cash.turbine.test
import github.ponyhuang.gimi.core.testing.MainDispatcherRule
import github.ponyhuang.gimi.domain.skills.model.InstalledSkill
import github.ponyhuang.gimi.domain.skills.model.PreparedSkillImport
import github.ponyhuang.gimi.domain.skills.model.SkillImportSource
import github.ponyhuang.gimi.domain.skills.model.SkillLibraryState
import github.ponyhuang.gimi.domain.skills.repository.SkillRepository
import github.ponyhuang.gimi.domain.skills.usecase.CommitSkillImportUseCase
import github.ponyhuang.gimi.domain.skills.usecase.DiscardSkillImportUseCase
import github.ponyhuang.gimi.domain.skills.usecase.ObserveSkillLibraryUseCase
import github.ponyhuang.gimi.domain.skills.usecase.PrepareSkillImportUseCase
import github.ponyhuang.gimi.domain.skills.usecase.RemoveSkillUseCase
import github.ponyhuang.gimi.domain.skills.usecase.SetSkillEnabledUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SkillsSettingsViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun urlImportInstallsPreparedSkillAndPublishesNotice() = runTest {
        val repository = FakeSkillRepository()
        val viewModel = viewModel(repository)

        viewModel.onAction(SkillsSettingsAction.OpenUrlDialog)
        viewModel.onAction(SkillsSettingsAction.UrlChanged("https://example.com/skill.zip"))
        viewModel.onAction(SkillsSettingsAction.SubmitUrl)
        advanceUntilIdle()

        assertEquals(
            SkillImportSource.Url("https://example.com/skill.zip"),
            repository.lastPreparedSource,
        )
        assertEquals("prepared", repository.lastCommittedId)
        assertFalse(repository.lastAllowReplace)
        assertEquals(SkillsNotice.Installed("demo"), viewModel.uiState.value.notice)
    }

    @Test
    fun duplicateWaitsForExplicitReplacementConfirmation() = runTest {
        val repository = FakeSkillRepository(replacesExisting = true)
        val viewModel = viewModel(repository)

        viewModel.onAction(
            SkillsSettingsAction.LocalArchiveSelected("content://skills/demo.zip"),
        )
        advanceUntilIdle()

        assertNotNull(viewModel.uiState.value.pendingReplacement)
        assertNull(repository.lastCommittedId)

        viewModel.onAction(SkillsSettingsAction.ConfirmReplacement)
        advanceUntilIdle()

        assertEquals("prepared", repository.lastCommittedId)
        assertTrue(repository.lastAllowReplace)
        assertNull(viewModel.uiState.value.pendingReplacement)
    }

    @Test
    fun cancellingReplacementDiscardsPreparedImport() = runTest {
        val repository = FakeSkillRepository(replacesExisting = true)
        val viewModel = viewModel(repository)
        viewModel.onAction(
            SkillsSettingsAction.LocalArchiveSelected("content://skills/demo.zip"),
        )
        advanceUntilIdle()

        viewModel.onAction(SkillsSettingsAction.CancelReplacement)
        advanceUntilIdle()

        assertEquals("prepared", repository.lastDiscardedId)
        assertNull(viewModel.uiState.value.pendingReplacement)
    }

    @Test
    fun removalRequiresConfirmation() = runTest {
        val repository = FakeSkillRepository(
            installed = listOf(InstalledSkill("demo", "Demo")),
        )
        val viewModel = viewModel(repository)

        viewModel.uiState.test {
            var state = awaitItem()
            while (state.skills.isEmpty()) state = awaitItem()
            viewModel.onAction(SkillsSettingsAction.RequestRemove(state.skills.single()))
            assertEquals("demo", awaitItem().pendingRemoval?.name)
            assertNull(repository.lastRemovedName)

            viewModel.onAction(SkillsSettingsAction.ConfirmRemoval)
            advanceUntilIdle()
            assertEquals("demo", repository.lastRemovedName)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun toggleDelegatesToRepositoryAndStateFollowsFlow() = runTest {
        val repository = FakeSkillRepository(
            installed = listOf(InstalledSkill("demo", "Demo")),
        )
        val viewModel = viewModel(repository)

        viewModel.uiState.test {
            var state = awaitItem()
            while (state.skills.isEmpty()) state = awaitItem()
            viewModel.onAction(SkillsSettingsAction.ToggleSkill(state.skills.single(), enabled = false))
            advanceUntilIdle()
            assertEquals("demo", repository.lastToggledName)
            assertFalse(repository.lastToggledEnabled)
            assertFalse(awaitItem().skills.single().enabled)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun closingTheEnvironmentDismissesReplacementAndReleasesItsTicket() = runTest {
        val repository = FakeSkillRepository(replacesExisting = true)
        val viewModel = viewModel(repository)
        viewModel.onAction(SkillsSettingsAction.LocalArchiveSelected("content://skills/demo.zip"))
        runCurrent()
        assertNotNull(viewModel.uiState.value.pendingReplacement)

        repository.available.value = false
        runCurrent()
        assertEquals(SkillLibraryState.Unavailable, viewModel.uiState.value.library)
        assertNull(viewModel.uiState.value.pendingReplacement)
        assertEquals("prepared", repository.lastDiscardedId)
        viewModel.onAction(SkillsSettingsAction.LocalArchiveSelected("content://skills/other.zip"))
        runCurrent()
        assertEquals(SkillImportSource.LocalDocument("content://skills/demo.zip"), repository.lastPreparedSource)
    }

    @Test
    fun closingEnvironmentCancelsInFlightImportAndResetsProgress() = runTest {
        val gate = CompletableDeferred<Unit>()
        val repository = FakeSkillRepository(prepareGate = gate)
        val viewModel = viewModel(repository)
        viewModel.onAction(SkillsSettingsAction.LocalArchiveSelected("content://skills/demo.zip"))
        runCurrent()
        assertTrue(viewModel.uiState.value.isImporting)

        repository.available.value = false
        runCurrent()

        assertEquals(SkillLibraryState.Unavailable, viewModel.uiState.value.library)
        assertFalse(viewModel.uiState.value.isImporting)
        assertTrue(repository.prepareCancelled)
        assertNull(viewModel.uiState.value.notice)
    }

    private fun TestScope.viewModel(repository: SkillRepository) = SkillsSettingsViewModel(
        observeLibrary = ObserveSkillLibraryUseCase(repository),
        prepareImport = PrepareSkillImportUseCase(repository),
        commitImport = CommitSkillImportUseCase(repository),
        discardImport = DiscardSkillImportUseCase(repository),
        removeSkill = RemoveSkillUseCase(repository),
        setSkillEnabled = SetSkillEnabledUseCase(repository),
    ).also {
        backgroundScope.launch { it.uiState.collect() }
        runCurrent()
    }

    private class FakeSkillRepository(
        installed: List<InstalledSkill> = emptyList(),
        private val replacesExisting: Boolean = false,
        private val prepareGate: CompletableDeferred<Unit>? = null,
    ) : SkillRepository {
        private val skills = MutableStateFlow(installed)
        val available = MutableStateFlow(true)
        var prepareCancelled = false
        var lastPreparedSource: SkillImportSource? = null
        var lastCommittedId: String? = null
        var lastAllowReplace: Boolean = false
        var lastDiscardedId: String? = null
        var lastRemovedName: String? = null
        var lastToggledName: String? = null
        var lastToggledEnabled: Boolean = true

        override fun observeLibrary(): Flow<SkillLibraryState> = skills.combine(available) { installed, ready ->
            if (ready) SkillLibraryState.Available(installed) else SkillLibraryState.Unavailable
        }

        override suspend fun prepareImport(source: SkillImportSource): PreparedSkillImport {
            lastPreparedSource = source
            try {
                prepareGate?.await()
            } catch (cancelled: CancellationException) {
                prepareCancelled = true
                throw cancelled
            }
            return PreparedSkillImport(
                id = "prepared",
                name = "demo",
                description = "Demo",
                replacesExisting = replacesExisting,
            )
        }

        override suspend fun commitImport(preparedId: String, allowReplace: Boolean) {
            lastCommittedId = preparedId
            lastAllowReplace = allowReplace
            skills.value = listOf(InstalledSkill("demo", "Demo"))
        }

        override suspend fun discardImport(preparedId: String) {
            lastDiscardedId = preparedId
        }

        override suspend fun remove(name: String) {
            lastRemovedName = name
            skills.value = skills.value.filterNot { it.name == name }
        }

        override suspend fun setEnabled(name: String, enabled: Boolean) {
            lastToggledName = name
            lastToggledEnabled = enabled
            skills.value = skills.value.map {
                if (it.name == name) it.copy(enabled = enabled) else it
            }
        }
    }
}
