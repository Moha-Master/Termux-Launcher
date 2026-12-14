package cafe.jiahui.terminallauncher

import android.app.Application
import android.content.res.Configuration
import android.os.Build
import android.util.Log
import cafe.jiahui.terminallauncher.data.AppStorage
import cafe.jiahui.terminallauncher.data.ThemeRegistry
import cafe.jiahui.terminallauncher.env.EnvManager
import cafe.jiahui.terminallauncher.model.ActiveTheme
import cafe.jiahui.terminallauncher.model.Settings
import cafe.jiahui.terminallauncher.terminal.LauncherTermClient
import com.termux.terminal.TerminalColors
import com.termux.terminal.TerminalSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

class App : Application() {

    lateinit var storage: AppStorage
        private set
    lateinit var env: EnvManager
        private set
    lateinit var themes: ThemeRegistry
        private set

    var termClient: LauncherTermClient? = null
        private set
    var session: TerminalSession? = null
        private set

    val homeDir: File by lazy { File(filesDir, "home").apply { mkdirs() } }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Whether the launcher suggestion bar is active. Default on; not persisted —
     *  a fresh process always starts with the bar shown. Toggled by `bash`
     *  (hide) and `bar` (show) commands. */
    private val _barEnabled = MutableStateFlow(true)
    val barEnabled: StateFlow<Boolean> = _barEnabled

    fun setBarEnabled(enabled: Boolean) {
        _barEnabled.value = enabled
    }

    /** The theme currently in effect, selected by the UI mode (light/dark). */
    private val _activeTheme = MutableStateFlow(ActiveTheme())
    val activeTheme: StateFlow<ActiveTheme> = _activeTheme

    /** The run mode the current session was built for. Mode changes only restart the
     *  session when it was actually built for a different mode — this suppresses the
     *  spurious startup restart caused by the default PROOT flipping to the detected
     *  SYMLINK before the first session even exists. */
    private var sessionMode: EnvManager.EnvMode? = null

    override fun onCreate() {
        super.onCreate()
        storage = AppStorage(this)
        env = EnvManager(this, storage)
        themes = ThemeRegistry(this)
        env.check()
        appScope.launch {
            storage.settings.collect {
                refreshActiveTheme()
            }
        }
        appScope.launch {
            env.mode.collect { mode ->
                if (sessionMode != null && sessionMode != mode && session?.isRunning == true) {
                    restartShellSession()
                }
            }
        }
    }

    /** Recomputes the effective theme from the current UI mode and applies it to
     *  the terminal renderer (palette, cursor) and notifies the view to redraw. */
    fun refreshActiveTheme() {
        val s = storage.settings.value
        val dark = when (s.theme) {
            Settings.THEME_LIGHT -> false
            Settings.THEME_DARK -> true
            else -> isSystemDark()
        }
        val active = if (dark) s.darkTheme else s.lightTheme
        _activeTheme.value = active
        try {
            TerminalColors.COLOR_SCHEME.updateWith(active.palette.toProperties())
        } catch (e: Exception) {
            Log.w(TAG, "failed to apply terminal palette", e)
        }
        session?.getEmulator()?.mColors?.reset()
        termClient?.view?.let { v ->
            v.setBackgroundOpacity((active.backgroundOpacity * 255).toInt())
            v.onScreenUpdated()
        }
    }

    private fun isSystemDark(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    fun obtainTermClient(): LauncherTermClient =
        termClient ?: LauncherTermClient(this).also { termClient = it }

    fun obtainTerminalSession(): TerminalSession {
        session?.let { s -> if (s.isRunning) return s }
        val client = obtainTermClient()
        val envPaths = if (!storage.settings.value.useSystemShell) env.ready() else null
        if (envPaths != null) {
            val e = envPaths
            val native = env.mode.value == EnvManager.EnvMode.SYMLINK
            // Use the canonical home path (not the /data/data/com.termux symlink) so
            // bash's \w abbreviates it to ~ (PWD is canonical after the kernel resolves
            // the symlink; a mismatched HOME would show the full path instead).
            val homePath = if (native) e.home.absolutePath else e.guestHome
            // Sessions start through $PREFIX/bin/login (like official Termux): it
            // prints the MOTD (~/.termux/motd.sh or etc/motd, honoring ~/.hushlogin),
            // resolves ~/.termux/shell, exports LD_PRELOAD=libtermux-exec-ld-preload.so
            // with a device-support probe, then execs "$SHELL" -l. So LD_PRELOAD is
            // intentionally NOT set here.
            val env = buildList {
                add("HOME=$homePath")
                add("PREFIX=${e.guestPrefix}")
                // Termux v0119+ naming; $PREFIX kept as a deprecated alias.
                add("TERMUX__PREFIX=${e.guestPrefix}")
                add("TERMUX__ROOTFS=${EnvManager.GUEST_FILES}")
                add("TMPDIR=${e.guestTmp}")
                add("PATH=${e.guestPrefix}/bin")
                add("TERM=xterm-256color")
                add("COLORTERM=truecolor")
                add("LANG=en_US.UTF-8")
                add("SHELL=${e.guestBash}")
                add("EXTERNAL_STORAGE=/sdcard")
                add("TERM_LAUNCHER_VERSION=${Build.VERSION.RELEASE}")
                if (!native) {
                    // Host-side paths consumed by proot itself (before the remap applies).
                    add("PROOT_TMP_DIR=${e.tmp.absolutePath}")
                    add("PROOT_LOADER=${e.loader.absolutePath}")
                }
                // Fixed prompt so the bar can reliably locate the input line.
                add("PS1=" + LauncherTermClient.PROMPT)
            }.toTypedArray()
            val executable = if (native) e.guestLogin else e.proot.absolutePath
            val argv = if (native) {
                // No args: login only prints the MOTD when $# = 0.
                arrayOf(e.guestLogin)
            } else {
                // The env:/data/data bind keeps the legacy com.termux -> view chain as a
                // fallback; the two direct binds shadow it so that $PREFIX resolves
                // without following intermediate symlinks (clean realpath, working ~).
                arrayOf(
                    "proot", "-r", "/",
                    "-b", "${e.root.absolutePath}:/data/data",
                    "-b", "${e.root.absolutePath}/files:/data/data/com.termux/files",
                    "-b", "${e.root.absolutePath}/cache:/data/data/com.termux/cache",
                    e.guestLogin,
                )
            }
            val s = TerminalSession(
                executable,
                e.home.absolutePath,
                argv,
                env,
                null,
                client,
            )
            client.currentSession = s
            session = s
            sessionMode = if (native) EnvManager.EnvMode.SYMLINK else EnvManager.EnvMode.PROOT
            return s
        }
        val motdFile = File(homeDir, ".term-motd")
        if (!motdFile.exists()) {
            motdFile.writeText(
                "printf '\\033[1mTerminal Launcher\\033[0m — 终端 + 启动器条\\n'\n" +
                    "printf '  输入应用名回车启动, 或点终端下方的芯片\\n'\n" +
                    "printf '  输入 应用.动作 (如 weixin.uninstall) 执行动作\\n'\n",
            )
        }
        val env = buildList {
            add("HOME=${homeDir.absolutePath}")
            add("PATH=/system/bin:/system/xbin:/vendor/bin")
            add("TERM=xterm-256color")
            add("COLORTERM=truecolor")
            add("LANG=en_US.UTF-8")
            add("TMPDIR=${cacheDir.absolutePath}")
            add("SHELL=/system/bin/sh")
            add("ANDROID_ROOT=/system")
            add("ANDROID_DATA=/data")
            add("EXTERNAL_STORAGE=/sdcard")
            add("TERM_LAUNCHER_VERSION=${Build.VERSION.RELEASE}")
            // Fixed prompt so the bar can reliably locate the input line.
            // ENV points to our motd script (printed at shell startup); it also
            // keeps the system mkshrc from overriding PS1.
            add("PS1=" + LauncherTermClient.PROMPT)
            add("ENV=" + motdFile.absolutePath)
        }.toTypedArray()
        val s = TerminalSession(
            "/system/bin/sh",
            homeDir.absolutePath,
            arrayOf("sh"),
            env,
            null,
            client,
        )
        client.currentSession = s
        session = s
        sessionMode = null
        return s
    }

    fun restartShellSession(): TerminalSession {
        session?.let { if (it.isRunning) it.finishIfRunning() }
        session = null
        val s = obtainTerminalSession()
        termClient?.view?.attachSession(s)
        return s
    }

    private companion object {
        const val TAG = "App"
    }
}
