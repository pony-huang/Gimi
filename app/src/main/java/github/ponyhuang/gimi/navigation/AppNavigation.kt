package github.ponyhuang.gimi.navigation

import android.Manifest
import android.content.Intent
import github.ponyhuang.gimi.core.storage.ShareableFileUriFactory
import github.ponyhuang.gimi.data.environment.EnvironmentStorage
import github.ponyhuang.gimi.data.environment.RUNTIME_PACKAGE
import github.ponyhuang.gimi.feature.environment.EnvironmentDestination
import github.ponyhuang.gimi.feature.environment.EnvironmentEntryProvider
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import kotlinx.coroutines.delay
import github.ponyhuang.gimi.BuildConfig
import github.ponyhuang.gimi.domain.assistant.model.isPresentationResultIdle
import github.ponyhuang.gimi.feature.chat.ChatDestination
import github.ponyhuang.gimi.feature.chat.ChatEntryProvider
import github.ponyhuang.gimi.feature.chat.ChatNavigationCallbacks
import github.ponyhuang.gimi.domain.assistant.repository.AssistantSessionCoordinator
import github.ponyhuang.gimi.feature.a2a.A2aEntryProvider
import github.ponyhuang.gimi.feature.a2a.RemoteAgentDestination
import github.ponyhuang.gimi.feature.assistant.AssistantSurface
import github.ponyhuang.gimi.feature.assistant.AssistantSurfaceMode
import github.ponyhuang.gimi.feature.appfunction.AppFunctionDestination
import github.ponyhuang.gimi.feature.appfunction.AppFunctionEntryProvider
import github.ponyhuang.gimi.feature.mcp.McpDestination
import github.ponyhuang.gimi.feature.mcp.McpEntryProvider
import github.ponyhuang.gimi.feature.memory.MemoryDestination
import github.ponyhuang.gimi.feature.memory.MemoryEntryProvider
import github.ponyhuang.gimi.feature.mobileuse.MobileUseDestination
import github.ponyhuang.gimi.feature.mobileuse.MobileUseEntryProvider
import github.ponyhuang.gimi.feature.modelsettings.ModelSettingsDestination
import github.ponyhuang.gimi.feature.modelsettings.ModelSettingsEntryProvider
import github.ponyhuang.gimi.feature.permissions.PermissionDestination
import github.ponyhuang.gimi.feature.permissions.PermissionEntryProvider
import github.ponyhuang.gimi.feature.plugin.PluginDestination
import github.ponyhuang.gimi.feature.plugin.PluginEntryProvider
import github.ponyhuang.gimi.feature.recommendation.RecommendationDestination
import github.ponyhuang.gimi.feature.recommendation.RecommendationEntryProvider
import github.ponyhuang.gimi.feature.settings.SettingsDestination
import github.ponyhuang.gimi.feature.sandbox.SandboxDestination
import github.ponyhuang.gimi.feature.sandbox.SandboxEntryProvider
import github.ponyhuang.gimi.feature.settings.SettingsEntryProvider
import github.ponyhuang.gimi.feature.settings.SettingsNavigationCallbacks
import github.ponyhuang.gimi.feature.skills.SkillsDestination
import github.ponyhuang.gimi.feature.skills.SkillsEntryProvider
import github.ponyhuang.gimi.voice.AssistantPanelInteractor
import github.ponyhuang.gimi.domain.voice.repository.RealtimeVoiceCallController
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import kotlin.time.Duration.Companion.milliseconds

/** App-level composition root. Feature modules own destination dispatch and never navigate directly. */
@Composable
fun MainScreen(
    voiceCallController: RealtimeVoiceCallController,
    assistantSessionCoordinator: AssistantSessionCoordinator,
    assistantPanelInteractor: AssistantPanelInteractor,
    openChatRequest: Int = 0,
    chatLaunchRequest: github.ponyhuang.gimi.domain.conversation.model.ChatLaunchRequest? = null,
    openPermissionsRequest: Int = 0,
    sharedMediaUris: List<Uri> = emptyList(),
    onSharedMediaConsumed: () -> Unit = {},
) {
    // NavEntry 内容可能保留创建时的闭包，必须读取实时分享状态，不能重放已消费的 URI。
    val currentSharedMediaUris by rememberUpdatedState(sharedMediaUris)
    val consumeSharedMedia by rememberUpdatedState(onSharedMediaConsumed)
    val backStack = rememberNavBackStack(ChatDestination.Chat)
    val assistantState by assistantSessionCoordinator.state.collectAsStateWithLifecycle()
    val recording by assistantPanelInteractor.recording.collectAsStateWithLifecycle()
    val audioLevel by assistantPanelInteractor.audioLevel.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var micPermissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        micPermissionGranted = granted
        if (granted) assistantPanelInteractor.toggleMic()
    }
    val onMicToggle = {
        if (micPermissionGranted) {
            assistantPanelInteractor.toggleMic()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val goBack: () -> Unit = {
        if (backStack.size > 1) backStack.removeLastOrNull()
    }
    // 普通入口和权限通知共用守卫，回调执行时读取通话状态以覆盖连接和挂断期间。
    val navigate: (NavKey) -> Unit = { destination ->
        if (!voiceCallController.state.value.configurationLocked) backStack.add(destination)
    }
    val replaceCurrent: (NavKey) -> Unit = { destination ->
        if (!voiceCallController.state.value.configurationLocked) {
            if (backStack.size > 1) backStack.removeLastOrNull()
            backStack.add(destination)
        }
    }
    val returnToChat = {
        // 不用 removeLast：minSdk 34 下 lint 会报 NewApi（API 35 的 java.util.List#removeLast）。
        while (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    LaunchedEffect(sharedMediaUris) {
        if (sharedMediaUris.isNotEmpty()) returnToChat()
    }

    LaunchedEffect(openChatRequest) {
        if (openChatRequest > 0) returnToChat()
    }
    LaunchedEffect(chatLaunchRequest) {
        if (chatLaunchRequest != null) returnToChat()
    }

    LaunchedEffect(openPermissionsRequest) {
        if (openPermissionsRequest > 0 && backStack.lastOrNull() != PermissionDestination.Settings) {
            navigate(PermissionDestination.Settings)
        }
    }

    NavDisplay(
        backStack = backStack,
        onBack = goBack,
        // 将 hiltViewModel() 绑定到单个 NavEntry，避免相同 Route 类型错误复用 Activity 级状态。
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = { destination ->
            NavEntry(
                key = destination,
                contentKey = destination.navigationContentKey(),
            ) {
                AppEntryContent(
                    destination = destination,
                    goBack = goBack,
                    navigate = navigate,
                    replaceCurrent = replaceCurrent,
                    returnToChat = returnToChat,
                    chatLaunchRequest = chatLaunchRequest,
                    sharedMediaUris = currentSharedMediaUris,
                    onSharedMediaConsumed = consumeSharedMedia,
                )
            }
        },
        transitionSpec = {
            slideInHorizontally(initialOffsetX = { it }) togetherWith
                slideOutHorizontally(targetOffsetX = { -it })
        },
        popTransitionSpec = {
            slideInHorizontally(initialOffsetX = { -it }) togetherWith
                slideOutHorizontally(targetOffsetX = { it })
        },
        predictivePopTransitionSpec = {
            slideInHorizontally(initialOffsetX = { -it }) togetherWith
                slideOutHorizontally(targetOffsetX = { it })
        },
    )

    if (
        assistantState.presentationVisible
    ) {
        // 与悬浮窗/锁屏一致的空闲自动收起：结果停留 5 秒后隐藏。
        LaunchedEffect(assistantState.phase) {
            if (assistantState.phase.isPresentationResultIdle()) {
                delay(AssistantResultStayMs.milliseconds)
                assistantSessionCoordinator.hidePresentation()
            }
        }
        // 应用内助手层：与悬浮窗/锁屏渲染同一套胶囊/面板视觉；
        // 不再用 ModalBottomSheet 承载，避免同一状态在不同宿主呈现不同样式。
        // 非获焦 Popup：点击穿透到下层应用内容，显隐完全由助手状态驱动。
        Popup(
            alignment = Alignment.BottomStart,
            properties = PopupProperties(
                focusable = false,
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
        ) {
            Box(
                // 底部沉浸式：面板自行延伸到导航栏后面；键盘高度由 imePadding 处理。
                modifier = Modifier.fillMaxWidth().imePadding(),
            ) {
                AssistantSurface(
                    state = assistantState,
                    mode = AssistantSurfaceMode.SHEET,
                    onDismiss = {
                        assistantPanelInteractor.cancelRecording()
                        assistantSessionCoordinator.hidePresentation()
                    },
                    onOpenChat = {
                        assistantPanelInteractor.cancelRecording()
                        assistantSessionCoordinator.hidePresentation()
                        returnToChat()
                    },
                    onMicToggle = onMicToggle,
                    onTextSubmit = assistantPanelInteractor::submitText,
                    recording = recording,
                    audioLevel = audioLevel,
                )
            }
        }
    }
}

/**
 * 导航内容分发体：把当前 destination 依次交给各 feature 的公开 EntryProvider，
 * 未注册的 destination 由 fail-fast check 兜底。抽成独立函数，让导航冒烟测试能
 * 以同一分发逻辑直接驱动全部目的地，而无需拉起带权限弹窗与后台服务的 MainActivity。
 */
@Composable
internal fun AppEntryContent(
    destination: NavKey,
    goBack: () -> Unit,
    navigate: (NavKey) -> Unit,
    replaceCurrent: (NavKey) -> Unit,
    returnToChat: () -> Unit,
    chatLaunchRequest: github.ponyhuang.gimi.domain.conversation.model.ChatLaunchRequest?,
    sharedMediaUris: List<Uri>,
    onSharedMediaConsumed: () -> Unit,
) {
    val context = LocalContext.current
    val handled = ChatEntryProvider(
        destination = destination,
        callbacks = ChatNavigationCallbacks(
            chatLaunchRequest = chatLaunchRequest,
            onBack = goBack,
            onReturnToChat = returnToChat,
            onOpenSettings = { navigate(SettingsDestination.Settings) },
            onOpenPersonalization = { navigate(RecommendationDestination.Settings) },
            onConfigureModels = { navigate(ModelSettingsDestination.ServiceList) },
            onOpenPlugins = { navigate(PluginDestination.Settings) },
            onOpenLocalEnvironment = { navigate(EnvironmentDestination.Local) },
            onOpenChatbotPromptSettings = { navigate(ChatDestination.ChatbotPromptSettings) },
            sharedMediaUris = sharedMediaUris,
            onSharedMediaConsumed = onSharedMediaConsumed,
        ),
    ) || SettingsEntryProvider(
        destination = destination,
        appVersionName = BuildConfig.VERSION_NAME,
        callbacks = SettingsNavigationCallbacks(
            onBack = goBack,
            onNavigateToModelService = {
                navigate(ModelSettingsDestination.ServiceList)
            },
            onNavigateToDefaultModels = {
                navigate(ModelSettingsDestination.Defaults())
            },
            onNavigateToMcpServers = { navigate(McpDestination.ServerList) },
            onNavigateToRemoteAgents = { navigate(RemoteAgentDestination.AgentList) },
            onNavigateToAppFunctions = { navigate(AppFunctionDestination.Apps) },
            onNavigateToSandbox = { navigate(EnvironmentDestination.Overview) },
            onNavigateToMobileUse = { navigate(MobileUseDestination.Settings) },
            onNavigateToPlugins = { navigate(PluginDestination.Settings) },
            onNavigateToSkills = { navigate(SkillsDestination.Settings) },
            onNavigateToPermissions = { navigate(PermissionDestination.Settings) },
            onNavigateToRecommendations = {
                navigate(RecommendationDestination.Settings)
            },
            onNavigateToMemory = { navigate(MemoryDestination.Settings) },
            onNavigateToAbout = { navigate(SettingsDestination.About) },
            onNavigateToPrivacyPolicy = { navigate(SettingsDestination.PrivacyPolicy) },
        ),
    ) || ModelSettingsEntryProvider(destination, goBack, navigate) ||
        EnvironmentEntryProvider(destination, goBack, navigate,
            runtimePackage = RUNTIME_PACKAGE,
            onOpenE2b = { navigate(SandboxDestination.Settings) },
            onInstallPackage = { path ->
                if (!context.packageManager.canRequestPackageInstalls()) {
                    context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
                } else {
                    // UI 边界无法注入工厂，走受管目录静态入口，路径由环境存储 spec 校验。
                    val uri = ShareableFileUriFactory.uriFor(context, java.io.File(path), EnvironmentStorage.CompanionApk)
                    context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }
            }) ||
        SandboxEntryProvider(destination, goBack) ||
        McpEntryProvider(destination, goBack, navigate, replaceCurrent) ||
        A2aEntryProvider(destination, goBack, navigate) ||
        AppFunctionEntryProvider(destination, goBack, navigate) ||
        PluginEntryProvider(destination, goBack, navigate) ||
        MobileUseEntryProvider(destination, goBack) ||
        RecommendationEntryProvider(
            destination = destination,
            onBack = goBack,
            navigate = navigate,
            onOpenFastModelSettings = { navigate(ModelSettingsDestination.Defaults()) },
            onOpenChatbotPromptSettings = { navigate(ChatDestination.ChatbotPromptSettings) },
        ) ||
        MemoryEntryProvider(destination, goBack, navigate) ||
        PermissionEntryProvider(destination, goBack) ||
        SkillsEntryProvider(destination, goBack, onOpenLocalEnvironment = { navigate(EnvironmentDestination.Overview) })

    check(handled) { "No feature entry provider for $destination" }
}

private const val AssistantResultStayMs = 5_000L
