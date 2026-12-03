package github.ponyhuang.gimi.environment.runtime

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowInsets
import com.termux.terminal.KeyHandler
import com.termux.terminal.TerminalColors
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import java.io.IOException
import java.util.Locale
import java.util.Properties
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 安装界面的快照，进度来自共享 rootfs 安装，取消权限属于发起安装的终端入口。 */
internal data class RuntimeInstallStatus(
    val installed: Boolean,
    val installing: Boolean,
    val progress: Int,
    val failed: Boolean,
    val canCancel: Boolean,
)

/** 持有进程内唯一的 PTY 会话，终端视图可随 Activity 重建，所有 Termux 回调运行在主线程。 */
internal class RuntimeTerminal(private val context: Context) : TerminalSessionClient, TerminalViewClient {
    private val main = Handler(Looper.getMainLooper())
    private val current = MutableStateFlow<TerminalSession?>(null)
    private val armedControl = MutableStateFlow(false)
    private var view: TerminalView? = null
    private var stopCompletion: CountDownLatch? = null
    private var palette: Pair<Int, Int>? = null
    val session = current.asStateFlow()
    val controlArmed = armedControl.asStateFlow()
    val active: Boolean get() = current.value != null

    fun open(command: List<String>, workingDirectory: String, environment: Map<String, String>) {
        if (active) return
        current.value = TerminalSession(
            command.first(),
            workingDirectory,
            command.toTypedArray(),
            environment.map { (name, value) -> "$name=$value" }.toTypedArray(),
            null,
            this,
        )
    }

    fun attach(terminalView: TerminalView, session: TerminalSession) {
        view = terminalView
        // TerminalView 由代码创建，补上 Termux 原布局中的触摸模式焦点。
        terminalView.isFocusableInTouchMode = true
        terminalView.setTerminalViewClient(this)
        terminalView.attachSession(session)
        terminalView.requestFocus()
    }

    fun detach(terminalView: TerminalView) {
        if (view === terminalView) {
            view = null
            armedControl.value = false
        }
    }

    fun setColors(foreground: Int, background: Int) {
        if (palette == (foreground to background)) return
        palette = foreground to background
        TerminalColors.COLOR_SCHEME.updateWith(Properties().apply {
            setProperty("foreground", cssColor(foreground))
            setProperty("background", cssColor(background))
            setProperty("cursor", cssColor(foreground))
        })
        current.value?.emulator?.mColors?.reset()
        view?.onScreenUpdated()
    }

    private fun cssColor(color: Int) = String.format(Locale.ROOT, "#%06x", color and 0xffffff)

    fun setKeyboardVisible(visible: Boolean) {
        val terminalView = view ?: return
        val insets = terminalView.windowInsetsController ?: return
        if (visible) {
            if (terminalView.requestFocus()) insets.show(WindowInsets.Type.ime())
        } else {
            armedControl.value = false
            insets.hide(WindowInsets.Type.ime())
        }
    }

    fun toggleControl() { armedControl.value = !armedControl.value }

    fun sendKey(keyCode: Int) {
        view?.handleKeyCode(keyCode, if (armedControl.value) KeyHandler.KEYMOD_CTRL else 0)
        armedControl.value = false
    }

    /** 宿主的 Binder 调用等待 PTY 退出，安装器才会接手 APK 替换。 */
    fun stopForUpdate() {
        if (Looper.myLooper() == main.looper) {
            check(requestStop().count == 0L) { "Terminal stop requires a worker thread" }
            return
        }
        val request = FutureTask(::requestStop)
        if (!main.post(request)) throw IOException("Unable to stop terminal")
        try {
            val completion = request.get(5, TimeUnit.SECONDS)
            if (!completion.await(5, TimeUnit.SECONDS)) throw IOException("Terminal did not exit")
        } catch (error: TimeoutException) {
            request.cancel(false)
            throw IOException("Terminal stop timed out", error)
        } catch (error: ExecutionException) {
            throw IOException("Terminal stop failed", error.cause)
        } catch (error: InterruptedException) {
            request.cancel(false)
            Thread.currentThread().interrupt()
            throw IOException("Terminal stop interrupted", error)
        }
    }

    private fun requestStop(): CountDownLatch {
        stopCompletion?.let { return it }
        val session = current.value
        if (session == null || session.pid <= 0) {
            // 会话可能仍在等待视图布局，PID 为 0 时还没有可停止的进程。
            current.value = null
            return CountDownLatch(0)
        }
        val completion = CountDownLatch(1)
        stopCompletion = completion
        try {
            Os.kill(session.pid, OsConstants.SIGTERM)
        } catch (_: ErrnoException) {
            // 子进程若已退出，Termux 会通过等待线程交付完成事件。
        }
        main.postDelayed({
            if (current.value === session && session.pid > 0) session.finishIfRunning()
        }, 1_000)
        return completion
    }

    override fun onSessionFinished(finishedSession: TerminalSession) {
        if (current.value !== finishedSession) return
        current.value = null
        setKeyboardVisible(false)
        stopCompletion?.countDown()
        stopCompletion = null
    }

    override fun onTextChanged(changedSession: TerminalSession) {
        if (current.value === changedSession) view?.onScreenUpdated()
    }

    override fun onTitleChanged(changedSession: TerminalSession) = Unit
    override fun onColorsChanged(session: TerminalSession) = onTextChanged(session)
    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        context.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText(context.getString(R.string.runtime_terminal_title), text))
    }
    override fun onPasteTextFromClipboard(session: TerminalSession) = Unit
    override fun onBell(session: TerminalSession) = Unit
    override fun onTerminalCursorStateChange(state: Boolean) = Unit
    override fun getTerminalCursorStyle(): Int? = null

    override fun onScale(scale: Float) = 1f
    override fun onSingleTapUp(event: MotionEvent) = setKeyboardVisible(true)
    override fun shouldBackButtonBeMappedToEscape() = false
    override fun shouldEnforceCharBasedInput() = true
    override fun shouldUseCtrlSpaceWorkaround() = false
    override fun isTerminalViewSelected() = view?.isFocused == true
    override fun copyModeChanged(copyMode: Boolean) = Unit
    override fun onKeyDown(keyCode: Int, event: KeyEvent, session: TerminalSession) = false
    override fun onKeyUp(keyCode: Int, event: KeyEvent) = false
    override fun onLongPress(event: MotionEvent) = false
    override fun readControlKey() = armedControl.value
    override fun readAltKey() = false
    override fun readShiftKey() = false
    override fun readFnKey() = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession): Boolean {
        armedControl.value = false
        return false
    }
    override fun onEmulatorSet() = Unit

    override fun logError(tag: String, message: String) { Log.e(tag, message) }
    override fun logWarn(tag: String, message: String) { Log.w(tag, message) }
    override fun logInfo(tag: String, message: String) = Unit
    override fun logDebug(tag: String, message: String) = Unit
    override fun logVerbose(tag: String, message: String) = Unit
    override fun logStackTraceWithMessage(tag: String, message: String, error: Exception) { Log.w(tag, message, error) }
    override fun logStackTrace(tag: String, error: Exception) { Log.w(tag, error.javaClass.simpleName) }
}
