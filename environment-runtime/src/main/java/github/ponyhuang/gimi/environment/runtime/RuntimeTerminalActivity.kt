package github.ponyhuang.gimi.environment.runtime

import android.os.Bundle
import android.os.Process
import android.util.Log
import android.util.TypedValue
import android.view.KeyEvent
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.termux.terminal.TerminalSession
import com.termux.view.TerminalView
import github.ponyhuang.gimi.ui.theme.GimiTheme
import java.io.IOException
import kotlinx.coroutines.delay

/** 桌面入口只响应页面操作，不从外部 Intent 取得安装参数、命令或 Agent 权限。 */
class RuntimeTerminalActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        enableEdgeToEdge()
        val engine = RuntimeEngine.get(this)
        setContent { GimiTheme { RuntimeTerminalRoute(engine) } }
    }
}

@Composable
private fun RuntimeTerminalRoute(engine: RuntimeEngine) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var installStatus by remember(engine) { mutableStateOf(engine.terminalInstallStatus()) }
    val session by engine.terminal.session.collectAsStateWithLifecycle()
    val processId = Process.myPid()
    var openedInProcess by rememberSaveable { mutableIntStateOf(0) }
    val opened = openedInProcess == processId
    var openFailed by rememberSaveable { mutableStateOf(false) }

    fun openTerminal() {
        // 转屏保留退出状态。若系统回收过进程，恢复桌面页面时打开新的 Bash。
        openedInProcess = processId
        openFailed = false
        try {
            engine.openTerminal()
        } catch (error: IOException) {
            Log.w("RuntimeTerminal", "Terminal launch failed: ${error.javaClass.simpleName}")
            openFailed = true
        } catch (error: IllegalArgumentException) {
            Log.w("RuntimeTerminal", "Terminal home is unavailable")
            openFailed = true
        }
    }

    LaunchedEffect(engine, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                installStatus = engine.terminalInstallStatus()
                delay(250)
            }
        }
    }
    LaunchedEffect(installStatus.installed) {
        if (installStatus.installed && !opened) openTerminal()
    }

    val activeSession = session
    when {
        activeSession != null -> RuntimeTerminalScreen(engine.terminal, activeSession)
        !installStatus.installed -> RuntimeSetupScreen(
            status = installStatus,
            onInstall = {
                engine.installFromTerminal()
                installStatus = engine.terminalInstallStatus()
            },
            onCancel = {
                engine.cancelTerminalInstall()
                installStatus = engine.terminalInstallStatus()
            },
        )
        else -> RuntimeClosedScreen(opened, openFailed, ::openTerminal)
    }
}

@Composable
private fun RuntimeTerminalScreen(terminal: RuntimeTerminal, session: TerminalSession) {
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val controlArmed by terminal.controlArmed.collectAsStateWithLifecycle()
    val foreground = MaterialTheme.colorScheme.onSurface.toArgb()
    val background = MaterialTheme.colorScheme.surface.toArgb()
    SideEffect { terminal.setColors(foreground, background) }

    RuntimeTerminalLayout(
        keyboardVisible = keyboardVisible,
        controlArmed = controlArmed,
        onToggleKeyboard = { terminal.setKeyboardVisible(!keyboardVisible) },
        onControl = terminal::toggleControl,
        onKey = terminal::sendKey,
    ) { modifier ->
        AndroidView(
            factory = { context ->
                TerminalView(context, null).apply {
                    setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13f, resources.displayMetrics).toInt())
                    terminal.attach(this, session)
                }
            },
            update = { view -> if (view.currentSession !== session) terminal.attach(view, session) },
            onRelease = terminal::detach,
            modifier = modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun RuntimeTerminalLayout(
    keyboardVisible: Boolean,
    controlArmed: Boolean,
    onToggleKeyboard: () -> Unit,
    onControl: () -> Unit,
    onKey: (Int) -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            RuntimeTerminalHeader(showShell = true, onToggleKeyboard = onToggleKeyboard)
            HorizontalDivider()
            content(Modifier.weight(1f).fillMaxWidth())
            if (keyboardVisible) TerminalShortcuts(controlArmed, onControl, onKey)
        }
    }
}

@Composable
private fun RuntimeTerminalHeader(showShell: Boolean = false, onToggleKeyboard: (() -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.runtime_terminal_title), style = MaterialTheme.typography.titleLarge)
            if (showShell) {
                Text(
                    stringResource(R.string.runtime_terminal_shell),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        if (onToggleKeyboard != null) {
            IconButton(onClick = onToggleKeyboard) {
                Icon(Icons.Outlined.Keyboard, stringResource(R.string.runtime_terminal_keyboard))
            }
        }
    }
}

@Composable
private fun TerminalShortcuts(controlArmed: Boolean, onControl: () -> Unit, onKey: (Int) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            TerminalKey("Ctrl", onControl, Modifier.weight(1f), selected = controlArmed)
            TerminalKey("Esc", { onKey(KeyEvent.KEYCODE_ESCAPE) }, Modifier.weight(1f))
            TerminalKey("Tab", { onKey(KeyEvent.KEYCODE_TAB) }, Modifier.weight(1f))
            TerminalKey("←", { onKey(KeyEvent.KEYCODE_DPAD_LEFT) }, Modifier.weight(1f))
            TerminalKey("↑", { onKey(KeyEvent.KEYCODE_DPAD_UP) }, Modifier.weight(1f))
            TerminalKey("↓", { onKey(KeyEvent.KEYCODE_DPAD_DOWN) }, Modifier.weight(1f))
            TerminalKey("→", { onKey(KeyEvent.KEYCODE_DPAD_RIGHT) }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun TerminalKey(label: String, onClick: () -> Unit, modifier: Modifier, selected: Boolean = false) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(48.dp).semantics { this.selected = selected },
        shape = MaterialTheme.shapes.small,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun RuntimeSetupScreen(status: RuntimeInstallStatus, onInstall: () -> Unit, onCancel: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            RuntimeTerminalHeader()
            Column(Modifier.weight(1f).padding(horizontal = 24.dp), verticalArrangement = Arrangement.Center) {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Box(Modifier.padding(14.dp)) {
                        Text(">_", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.headlineSmall)
                    }
                }
                Spacer(Modifier.height(20.dp))
                val title = when {
                    status.installing -> R.string.runtime_terminal_installing
                    status.failed -> R.string.runtime_terminal_install_failed
                    else -> R.string.runtime_terminal_install
                }
                Text(stringResource(title), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(if (status.failed) R.string.runtime_terminal_install_failed_detail else R.string.runtime_terminal_install_detail),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(24.dp))
                if (status.installing) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        val phase = if (status.progress < 80) R.string.runtime_terminal_downloading else R.string.runtime_terminal_extracting
                        Text(stringResource(phase), style = MaterialTheme.typography.labelMedium)
                        Text(stringResource(R.string.runtime_terminal_percent, status.progress), style = MaterialTheme.typography.labelMedium)
                    }
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(progress = { status.progress / 100f }, modifier = Modifier.fillMaxWidth())
                } else if (!status.failed) {
                    HorizontalDivider()
                    Spacer(Modifier.height(10.dp))
                    InstallSizeRow(R.string.runtime_terminal_download, R.string.runtime_terminal_download_size)
                    Spacer(Modifier.height(8.dp))
                    InstallSizeRow(R.string.runtime_terminal_storage, R.string.runtime_terminal_storage_size)
                }
            }
            val actionModifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 20.dp).height(48.dp)
            if (status.installing) {
                if (status.canCancel) {
                    OutlinedButton(onClick = onCancel, modifier = actionModifier) {
                        Text(stringResource(R.string.runtime_terminal_cancel))
                    }
                }
            } else {
                Button(onClick = onInstall, modifier = actionModifier) {
                    Text(stringResource(if (status.failed) R.string.runtime_terminal_retry else R.string.runtime_terminal_install))
                }
            }
        }
    }
}

@Composable
private fun InstallSizeRow(label: Int, value: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(label), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        Text(stringResource(value), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun RuntimeClosedScreen(opened: Boolean, failed: Boolean, onOpen: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding()) {
            RuntimeTerminalHeader()
            Column(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                val title = when {
                    failed -> R.string.runtime_terminal_open_failed
                    opened -> R.string.runtime_terminal_closed
                    else -> R.string.runtime_terminal_opening
                }
                Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
                if (opened) {
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onOpen) { Text(stringResource(R.string.runtime_terminal_open)) }
                }
            }
        }
    }
}

@Preview(name = "Install Debian", showBackground = true)
@Composable
private fun RuntimeSetupPreview() {
    GimiTheme(darkTheme = false) {
        RuntimeSetupScreen(RuntimeInstallStatus(false, false, 0, false, false), {}, {})
    }
}

@Preview(name = "Installing Debian", showBackground = true)
@Composable
private fun RuntimeInstallingPreview() {
    GimiTheme(darkTheme = true) {
        RuntimeSetupScreen(RuntimeInstallStatus(false, true, 62, false, true), {}, {})
    }
}

@Preview(name = "Terminal light", showBackground = true)
@Preview(name = "Terminal dark", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun RuntimeTerminalPreview() {
    GimiTheme {
        RuntimeTerminalLayout(true, false, {}, {}, {}) { modifier ->
            Text(
                "~ $ pwd\n/home/user\n~ $ ls\nnotes.txt\n~ $ ▌",
                modifier = modifier.padding(14.dp),
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
            )
        }
    }
}
