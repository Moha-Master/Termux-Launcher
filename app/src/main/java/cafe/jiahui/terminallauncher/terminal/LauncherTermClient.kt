package cafe.jiahui.terminallauncher.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import cafe.jiahui.terminallauncher.App
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import kotlinx.coroutines.flow.MutableStateFlow

/** States of a Termux-style sticky modifier key. */
enum class ModMode { OFF, ONCE, LOCK }

class LauncherTermClient(private val context: Context) : TerminalSessionClient, TerminalViewClient {

    var view: TerminalView? = null

    val promptText = MutableStateFlow("")
    val sessionVersion = MutableStateFlow(0)

    /** Termux-style modifier state for the extra keys row: tap = ONCE (auto
     *  release after the next key), long-press = LOCK (until toggled off). */
    val ctrlMode = MutableStateFlow(ModMode.OFF)
    val altMode = MutableStateFlow(ModMode.OFF)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var scrapePending = false

    fun tapCtrl() { tapMod(ctrlMode) }
    fun lockCtrl() { lockMod(ctrlMode) }
    fun tapAlt() { tapMod(altMode) }
    fun lockAlt() { lockMod(altMode) }

    private fun tapMod(mode: MutableStateFlow<ModMode>) {
        mode.value = if (mode.value == ModMode.OFF) ModMode.ONCE else ModMode.OFF
    }

    private fun lockMod(mode: MutableStateFlow<ModMode>) {
        mode.value = if (mode.value == ModMode.LOCK) ModMode.OFF else ModMode.LOCK
    }

    private fun readMod(mode: MutableStateFlow<ModMode>): Boolean = when (mode.value) {
        ModMode.OFF -> false
        ModMode.ONCE -> {
            mode.value = ModMode.OFF
            true
        }
        ModMode.LOCK -> true
    }

    override fun readControlKey(): Boolean = readMod(ctrlMode)

    override fun readAltKey(): Boolean = readMod(altMode)

    override fun readShiftKey(): Boolean = false

    override fun readFnKey(): Boolean = false

    fun sendToSession(data: String): Boolean {
        val s = currentSession ?: return false
        s.write(data.toByteArray(Charsets.UTF_8), 0, data.length)
        return true
    }

    /** Kill the current input line at the shell prompt (Ctrl-U) so a launcher
     *  action (chip tap) doesn't leave the typed query lingering at the prompt. */
    fun clearInputLine() {
        currentSession?.write(byteArrayOf(0x15), 0, 1)
    }

    /** Send a key through the terminal view's mode-aware path so navigation keys
     *  (arrows/home/end) emit the right escape sequence for the current xterm
     *  application-cursor mode (e.g. ESC O A vs ESC [ A). Raw byte writes always
     *  send the single-line version, which some TUIs (dialog) misread as ESC = exit. */
    fun sendKeyCode(keyCode: Int, keyMod: Int = 0) {
        view?.handleKeyCode(keyCode, keyMod)
    }

    /** Echo a launcher status line into the live terminal by injecting it as a
     *  shell comment (` # [launcher] ...`): one clean line at the prompt, no
     *  execution side effects, and the leading space keeps it out of history
     *  (HISTCONTROL=ignoreboth). ANSI color bytes must NOT be used here — the
     *  bytes travel readline's input path, which eats ESC sequences as
     *  keystrokes. Skipped while a full-screen app (alternate buffer) owns the
     *  display. */
    fun echo(text: String) {
        val s = currentSession ?: return
        if (s.getEmulator().isAlternateBufferActive()) return
        clearInputLine()
        val line = " # [launcher] ${text.replace('\n', ' ').replace('\r', ' ')}\n"
        val bytes = line.toByteArray(Charsets.UTF_8)
        try {
            s.write(bytes, 0, bytes.size)
        } catch (e: Exception) {
            Log.w("LauncherTermClient", "echo write failed", e)
        }
    }

    var currentSession: TerminalSession? = null

    /** Set by HomeScreen on each recomposition. Returns true when the Enter line was
     *  intercepted by the launcher (must not be forwarded to the pty). */
    var enterHandler: (String) -> Boolean = { false }

    /** PS1 matching Termux's default: green working dir, bright-white $ / #.
     *  The bar locates the input line by the trailing "$ " / "# " (see stripPrompt). */
    companion object {
        const val PROMPT = "\\[\\e[0;32m\\]\\w\\[\\e[0m\\] \\[\\e[0;97m\\]\\$\\[\\e[0m\\] "
    }

    fun currentInputLine(session: TerminalSession?): String? {
        val em = session?.getEmulator() ?: return null
        val buf = em.getScreen()
        val row = em.getCursorRow()
        val col = em.getCursorCol()
        return try {
            val raw = buf.getSelectedText(0, row, col.coerceAtLeast(1), row) ?: return null
            stripPrompt(raw)
        } catch (e: Exception) {
            null
        }
    }

    private fun stripPrompt(raw: String): String {
        // The prompt ends with "$ " (non-root) or "# " (root); \w is dynamic, so match
        // the trailing marker rather than a fixed prefix. If the cursor row has no
        // marker (program output on it, or a "Process completed" notice) there is no
        // query — return empty so the bar falls back to default chips.
        if (!raw.contains("$ ") && !raw.contains("# ")) return ""
        return raw.substringAfterLast("$ ").substringAfterLast("# ").trimStart()
    }

    private fun handleEnterIntercept(session: TerminalSession?): Boolean {
        val em = session?.getEmulator() ?: return false
        if (em.isAlternateBufferActive()) return false
        val line = currentInputLine(session) ?: return false
        if (enterHandler(line)) {
            // The typed text already reached the shell's line buffer but the Enter was
            // consumed — kill the line so it doesn't linger at the prompt.
            session.write(byteArrayOf(0x15), 0, 1)
            return true
        }
        return false
    }

    /** Enter at a dead session restarts it (the "Process completed ... press Enter" state). */
    private fun handleDeadSessionEnter(): Boolean {
        val app = context as? App ?: return false
        val s = currentSession ?: return false
        if (s.isRunning) return false
        app.restartShellSession()
        return true
    }

    private fun schedulePromptScrape(session: TerminalSession) {
        if (scrapePending) return
        scrapePending = true
        mainHandler.postDelayed({
            scrapePending = false
            promptText.value = extractPromptLine(session)
        }, 120)
    }

    private fun extractPromptLine(session: TerminalSession): String =
        if (session.isRunning) (currentInputLine(session) ?: "") else ""

    // ---- TerminalSessionClient ----

    private var lastRenderWarnAt = 0L

    override fun onTextChanged(changedSession: TerminalSession) {
        val v = view
        if (v == null || !v.isAttachedToWindow) {
            // Diagnostics: this state means the screen keeps stale content while
            // prompt scraping (and thus the chip bar) still works. Rate-limited.
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastRenderWarnAt > 2000) {
                lastRenderWarnAt = now
                Log.w(
                    "LauncherTermClient",
                    "onTextChanged but view unusable (null=${v == null}, " +
                        "attached=${v?.isAttachedToWindow}) — terminal display will stay stale",
                )
            }
        } else {
            v.onScreenUpdated()
        }
        schedulePromptScrape(changedSession)
    }

    override fun onTitleChanged(changedSession: TerminalSession) {}

    override fun onSessionFinished(finishedSession: TerminalSession) {
        promptText.value = ""
        sessionVersion.value++
    }

    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("terminal", text))
    }

    override fun onPasteTextFromClipboard(session: TerminalSession?) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip ?: return
        if (clip.itemCount > 0) {
            val text = clip.getItemAt(0).coerceToText(context)?.toString() ?: return
            session?.getEmulator()?.paste(text)
        }
    }

    override fun onBell(session: TerminalSession) {}
    override fun onColorsChanged(session: TerminalSession) { view?.onScreenUpdated() }
    override fun onTerminalCursorStateChange(state: Boolean) {}
    override fun setTerminalShellPid(session: TerminalSession, pid: Int) {}
    override fun getTerminalCursorStyle(): Int = 0

    override fun logError(tag: String, message: String) { Log.e(tag, message) }
    override fun logWarn(tag: String, message: String) { Log.w(tag, message) }
    override fun logInfo(tag: String, message: String) { Log.i(tag, message) }
    override fun logDebug(tag: String, message: String) { Log.d(tag, message) }
    override fun logVerbose(tag: String, message: String) { Log.v(tag, message) }
    // Upstream (2026-12): lets the emulator skip building debug/verbose payloads.
    override fun hasLogLevelDebug(): Boolean = Log.isLoggable("TtySession", Log.DEBUG)
    override fun hasLogLevelVerbose(): Boolean = Log.isLoggable("TtySession", Log.VERBOSE)
    override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) {
        Log.e(tag, message, e)
    }
    override fun logStackTrace(tag: String, e: Exception) { Log.e(tag, "", e) }

    // ---- TerminalViewClient ----

    private var textSize = 14

    override fun onScale(scale: Float): Float {
        val v = view ?: return scale
        val newSize = (textSize * scale).toInt().coerceIn(8, 48)
        if (newSize != textSize) {
            textSize = newSize
            v.setTextSize(newSize)
        }
        return 1f
    }

    override fun onSingleTapUp(e: MotionEvent) {
        val v = view ?: return
        if (!v.isFocused) {
            v.requestFocus()
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            imm.showSoftInput(v, 0)
        }
    }

    override fun shouldBackButtonBeMappedToEscape(): Boolean = false
    override fun shouldEnforceCharBasedInput(): Boolean = true
    override fun shouldUseCtrlSpaceWorkaround(): Boolean = false
    override fun isTerminalViewSelected(): Boolean = view?.isFocused == true
    override fun copyModeChanged(copyMode: Boolean) {}

    override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession?): Boolean {
        if (e.action == KeyEvent.ACTION_DOWN &&
            (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) &&
            !e.isCtrlPressed && !e.isAltPressed && !e.isShiftPressed
        ) {
            if (handleDeadSessionEnter()) return true
            return handleEnterIntercept(session)
        }
        return false
    }

    override fun onKeyUp(keyCode: Int, e: KeyEvent): Boolean = false
    override fun onLongPress(event: MotionEvent): Boolean = false

    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession?): Boolean {
        // IME Enter arrives as ctrl+m (view converts \n/\r to the ctrl+m mapping → CR).
        // Ctrl+M at a shell prompt is semantically the same as Enter.
        if (codePoint == 'm'.code && ctrlDown) {
            if (handleDeadSessionEnter()) return true
            return handleEnterIntercept(session)
        }
        if (!ctrlDown && (codePoint == '\n'.code || codePoint == '\r'.code)) {
            if (handleDeadSessionEnter()) return true
            return handleEnterIntercept(session)
        }
        return false
    }
    override fun onEmulatorSet() {}
}
