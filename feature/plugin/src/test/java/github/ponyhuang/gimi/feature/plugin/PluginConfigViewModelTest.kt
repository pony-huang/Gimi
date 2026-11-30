package github.ponyhuang.gimi.feature.plugin

import github.ponyhuang.gimi.core.testing.MainDispatcherRule
import github.ponyhuang.gimi.domain.plugin.model.PluginActionCallback
import github.ponyhuang.gimi.domain.plugin.model.PluginActionCallbackRequest
import github.ponyhuang.gimi.domain.plugin.model.PluginActionDescriptor
import github.ponyhuang.gimi.domain.plugin.model.PluginActionExecution
import github.ponyhuang.gimi.domain.plugin.model.PluginActionOutcome
import github.ponyhuang.gimi.domain.plugin.model.PluginConfigDescriptor
import github.ponyhuang.gimi.domain.plugin.model.PluginConfigFieldDescriptor
import github.ponyhuang.gimi.domain.plugin.model.PluginDescriptor
import github.ponyhuang.gimi.domain.plugin.model.PluginMcpTestResult
import github.ponyhuang.gimi.domain.plugin.repository.PluginRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PluginConfigViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun loadPrefersStoredValueOverDefault() = runTest {
        val repository = FakePluginRepository(
            descriptor = PluginConfigDescriptor(
                fields = listOf(
                    PluginConfigFieldDescriptor(
                        key = "token",
                        label = "API Token",
                        kind = PluginConfigFieldDescriptor.Kind.TEXT,
                        secret = true,
                        defaultValue = "dflt",
                    ),
                ),
            ),
            stored = mapOf("token" to "stored"),
        )
        val viewModel = PluginConfigViewModel(repository)

        viewModel.load("zhihu")

        val field = viewModel.state.value.fields.single()
        assertEquals("token", field.key)
        assertEquals("stored", field.value)
        assertTrue(field.secret)
    }

    @Test
    fun loadReloadsFromRepositoryOnRepeatedOpenOfSamePlugin() = runTest {
        val repository = FakePluginRepository(
            descriptor = PluginConfigDescriptor(
                fields = listOf(
                    PluginConfigFieldDescriptor(
                        key = "token",
                        label = "API Token",
                        kind = PluginConfigFieldDescriptor.Kind.TEXT,
                    ),
                ),
            ),
            stored = mapOf("token" to "first"),
        )
        val viewModel = PluginConfigViewModel(repository)
        viewModel.load("v2ex")
        assertEquals("first", viewModel.state.value.fields.single().value)

        // 模拟返回列表后重进同一插件：ViewModel 被跨页复用，必须重读 store，
        // 不能命中幂等缓存显示旧值（否则看起来像配置被清空）。
        repository.stored = mapOf("token" to "second")
        viewModel.load("v2ex")

        assertEquals("second", viewModel.state.value.fields.single().value)
    }

    @Test
    fun loadFallsBackToDefaultWhenNoStoredValue() = runTest {
        val repository = FakePluginRepository(
            descriptor = PluginConfigDescriptor(
                fields = listOf(
                    PluginConfigFieldDescriptor(
                        key = "token",
                        label = "API Token",
                        kind = PluginConfigFieldDescriptor.Kind.TEXT,
                        defaultValue = "dflt",
                    ),
                ),
            ),
            stored = emptyMap(),
        )
        val viewModel = PluginConfigViewModel(repository)

        viewModel.load("zhihu")

        assertEquals("dflt", viewModel.state.value.fields.single().value)
    }

    @Test
    fun savePersistsEditedValues() = runTest {
        val repository = FakePluginRepository(
            descriptor = PluginConfigDescriptor(
                fields = listOf(
                    PluginConfigFieldDescriptor(
                        key = "token",
                        label = "API Token",
                        kind = PluginConfigFieldDescriptor.Kind.TEXT,
                    ),
                ),
            ),
            stored = emptyMap(),
        )
        val viewModel = PluginConfigViewModel(repository)
        viewModel.load("zhihu")

        viewModel.onAction(PluginConfigAction.SetValue("token", "abc"))
        viewModel.onAction(PluginConfigAction.Save)

        assertEquals("zhihu" to mapOf("token" to "abc"), repository.updatedConfig)
    }

    @Test
    fun saveShowsConfirmationToast() = runTest {
        val viewModel = PluginConfigViewModel(
            FakePluginRepository(
                descriptor = PluginConfigDescriptor(
                    fields = listOf(
                        PluginConfigFieldDescriptor(
                            key = "token",
                            label = "API Token",
                            kind = PluginConfigFieldDescriptor.Kind.TEXT,
                        ),
                    ),
                ),
            ),
        )
        viewModel.load("zhihu")

        viewModel.onAction(PluginConfigAction.Save)
        advanceUntilIdle()

        assertEquals(
            PluginConfigNotice.ShowToast(messageRes = R.string.plugin_config_saved),
            viewModel.state.value.notice,
        )
    }

    @Test
    fun loadExposesConfigActions() = runTest {
        val viewModel = PluginConfigViewModel(
            FakePluginRepository(
                descriptor = PluginConfigDescriptor(
                    actions = listOf(PluginActionDescriptor(id = "login", label = "Authorize")),
                ),
            ),
        )

        viewModel.load("spotify")

        assertEquals(listOf("login"), viewModel.state.value.actions.map { it.id })
        assertEquals("Authorize", viewModel.state.value.actions.single().label)
    }

    @Test
    fun runActionDelegatesAndEmitsResultToast() = runTest {
        val repository = FakePluginRepository(
            descriptor = PluginConfigDescriptor(
                actions = listOf(PluginActionDescriptor(id = "login", label = "Authorize")),
            ),
            runExecution = PluginActionExecution.Completed(
                PluginActionOutcome(message = "Authorized", success = true),
            ),
        )
        val viewModel = PluginConfigViewModel(repository)
        viewModel.load("spotify")

        viewModel.onAction(PluginConfigAction.RunAction("login"))
        advanceUntilIdle()

        assertEquals(PluginConfigNotice.ShowToast(message = "Authorized"), viewModel.state.value.notice)
        assertEquals(listOf("spotify" to "login"), repository.runActionCalls)
        // 执行结束后 running 复位。
        assertEquals(false, viewModel.state.value.actions.single().running)
    }

    @Test
    fun runActionAwaitingCallbackShowsCallbackPage() = runTest {
        val repository = FakePluginRepository(
            descriptor = PluginConfigDescriptor(
                actions = listOf(PluginActionDescriptor(id = "login", label = "Authorize")),
            ),
            runExecution = PluginActionExecution.AwaitingCallback(
                PluginActionCallbackRequest(
                    handlerId = "web",
                    parameters = mapOf(
                        "authorize_url" to "https://accounts.spotify.com/authorize?x",
                        "redirect_base" to "http://127.0.0.1:8888/callback",
                        "desktop_mode" to "true",
                    ),
                ),
            ),
        )
        val viewModel = PluginConfigViewModel(repository)
        viewModel.load("spotify")

        viewModel.onAction(PluginConfigAction.RunAction("login"))
        advanceUntilIdle()

        assertEquals("login", viewModel.state.value.callback?.actionId)
        assertEquals("web", viewModel.state.value.callback?.handlerId)
        assertEquals(
            "https://accounts.spotify.com/authorize?x",
            viewModel.state.value.callback?.parameters?.get("authorize_url"),
        )
        assertEquals(listOf("spotify" to "login"), repository.runActionCalls)
    }

    @Test
    fun actionCallbackDelegatesGenericValuesAndEmitsResultToast() = runTest {
        val values = mapOf("device_code" to "abc", "account_id" to "123")
        val repository = FakePluginRepository(
            descriptor = PluginConfigDescriptor(
                actions = listOf(PluginActionDescriptor(id = "login", label = "Authorize")),
            ),
            callbackOutcome = PluginActionOutcome(message = "Authorization succeeded", success = true),
            runExecution = PluginActionExecution.AwaitingCallback(
                PluginActionCallbackRequest(handlerId = "web", parameters = emptyMap()),
            ),
        )
        val viewModel = PluginConfigViewModel(repository)
        viewModel.load("spotify")

        viewModel.onAction(PluginConfigAction.RunAction("login"))
        advanceUntilIdle()
        assertEquals("login", viewModel.state.value.callback?.actionId)
        viewModel.onAction(PluginConfigAction.ReceiveActionCallback("login", values))
        advanceUntilIdle()

        assertEquals(
            PluginConfigNotice.ShowToast(message = "Authorization succeeded"),
            viewModel.state.value.notice,
        )
        assertEquals(
            listOf(Triple("spotify", "login", PluginActionCallback(values))),
            repository.actionCallbackCalls,
        )
        assertEquals(null, viewModel.state.value.callback)
    }

    @Test
    fun oauthLoginSavesCurrentFormBeforeStartingAuthorization() = runTest {
        val repository = FakePluginRepository(
            descriptor = PluginConfigDescriptor(
                fields = listOf(PluginConfigFieldDescriptor(
                    key = "private_key", label = "Private key", kind = PluginConfigFieldDescriptor.Kind.TEXT, secret = true,
                )),
                actions = listOf(PluginActionDescriptor(id = "oauth_login", label = "Sign in")),
            ),
            stored = mapOf("private_key" to "old-test-value"),
        )
        val viewModel = PluginConfigViewModel(repository)
        viewModel.load("provider")
        viewModel.onAction(PluginConfigAction.SetValue("private_key", "new-test-value"))
        viewModel.onAction(PluginConfigAction.RunAction("oauth_login"))
        advanceUntilIdle()
        assertEquals("provider" to mapOf("private_key" to "new-test-value"), repository.updatedConfig)
        assertEquals(listOf("config", "action"), repository.callOrder)
    }

    @Test
    fun mapTestUsesUnsavedKeyAndShowsResultOnlyInItsOwnCard() = runTest {
        val repository = fakeMapsRepository()
        val viewModel = PluginConfigViewModel(repository)
        viewModel.load("maps")
        viewModel.onAction(PluginConfigAction.SetValue("baidu_key", "draft"))

        viewModel.onAction(PluginConfigAction.RunAction("test_baidu"))
        advanceUntilIdle()

        assertEquals("draft", repository.probeCall?.third?.get("baidu_key"))
        assertEquals("false", repository.probeCall?.third?.get("baidu_enabled"))
        assertEquals(null, repository.updatedConfig)
        assertEquals(emptyList<Pair<String, String>>(), repository.runActionCalls)
        assertEquals(PluginMcpTestResult.Connected(2), viewModel.state.value.actions.first().mcpResult)
        assertEquals(null, viewModel.state.value.actions.last().mcpResult)
        assertEquals(null, viewModel.state.value.notice)
    }

    @Test
    fun mapCardClearsItsResultWhenItsKeyChanges() = runTest {
        val viewModel = PluginConfigViewModel(fakeMapsRepository())
        viewModel.load("maps")
        viewModel.onAction(PluginConfigAction.RunAction("test_baidu"))
        advanceUntilIdle()
        viewModel.onAction(PluginConfigAction.RunAction("test_amap"))
        advanceUntilIdle()

        viewModel.onAction(PluginConfigAction.SetValue("baidu_key", "replacement"))

        assertEquals(null, viewModel.state.value.actions.first().mcpResult)
        assertEquals(PluginMcpTestResult.Connected(2), viewModel.state.value.actions.last().mcpResult)
    }

    @Test
    fun mapTestDiscardsResultIfItsKeyChangesWhileConnecting() = runTest {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val viewModel = PluginConfigViewModel(fakeMapsRepository { gate.await() })
        viewModel.load("maps")
        viewModel.onAction(PluginConfigAction.RunAction("test_baidu"))
        advanceUntilIdle()
        viewModel.onAction(PluginConfigAction.SetValue("baidu_key", "replacement"))
        gate.complete(Unit)
        advanceUntilIdle()

        val action = viewModel.state.value.actions.first()
        assertEquals(null, action.mcpResult)
        assertEquals(false, action.running)
    }

    private fun fakeMapsRepository(beforeProbe: suspend () -> Unit = {}) = FakePluginRepository(
        descriptor = PluginConfigDescriptor(
            fields = listOf(
                PluginConfigFieldDescriptor("baidu_key", "AK", PluginConfigFieldDescriptor.Kind.TEXT, secret = true),
                PluginConfigFieldDescriptor("baidu_enabled", "Enabled", PluginConfigFieldDescriptor.Kind.TOGGLE, defaultValue = "false"),
                PluginConfigFieldDescriptor("amap_key", "Key", PluginConfigFieldDescriptor.Kind.TEXT, secret = true),
            ),
            actions = listOf(
                PluginActionDescriptor("test_baidu", "Test", testsMcpConnection = true),
                PluginActionDescriptor("test_amap", "Test", testsMcpConnection = true),
            ),
        ),
        stored = mapOf("baidu_key" to "saved", "amap_key" to "saved"),
        beforeProbe = beforeProbe,
    )

    private class FakePluginRepository(
        private val descriptor: PluginConfigDescriptor = PluginConfigDescriptor(),
        var stored: Map<String, String> = emptyMap(),
        private val runExecution: PluginActionExecution? = null,
        private val callbackOutcome: PluginActionOutcome? = null,
        private val beforeProbe: suspend () -> Unit = {},
    ) : PluginRepository {
        val pluginsFlow = MutableStateFlow<List<PluginDescriptor>>(emptyList())
        override val plugins: StateFlow<List<PluginDescriptor>> = pluginsFlow
        override val revision: StateFlow<Long> = MutableStateFlow(0L)
        var updatedConfig: Pair<String, Map<String, String>>? = null
        var probeCall: Triple<String, String, Map<String, String>>? = null
        val runActionCalls = mutableListOf<Pair<String, String>>()
        val callOrder = mutableListOf<String>()
        val actionCallbackCalls = mutableListOf<Triple<String, String, PluginActionCallback>>()

        override fun setEnabled(pluginId: String, enabled: Boolean) = Unit
        override fun configDescriptor(pluginId: String): PluginConfigDescriptor? = descriptor
        override fun configValues(pluginId: String): Map<String, String> = stored
        override fun updateConfig(pluginId: String, values: Map<String, String>) {
            callOrder += "config"
            updatedConfig = pluginId to values
        }

        override suspend fun runAction(pluginId: String, actionId: String): PluginActionExecution? {
            callOrder += "action"
            runActionCalls += pluginId to actionId
            return runExecution
        }

        override suspend fun testMcpConnection(
            pluginId: String,
            actionId: String,
            draft: Map<String, String>,
        ): PluginMcpTestResult {
            probeCall = Triple(pluginId, actionId, draft)
            beforeProbe()
            return PluginMcpTestResult.Connected(2)
        }

        override suspend fun refresh(): List<String> = emptyList()

        override suspend fun onActionCallback(
            pluginId: String,
            actionId: String,
            callback: PluginActionCallback,
        ): PluginActionOutcome? {
            actionCallbackCalls += Triple(pluginId, actionId, callback)
            return callbackOutcome
        }
    }
}
