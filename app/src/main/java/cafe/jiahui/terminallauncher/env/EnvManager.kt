package cafe.jiahui.terminallauncher.env

import android.content.Context
import android.os.Build
import android.system.Os
import android.util.Log
import cafe.jiahui.terminallauncher.data.AppStorage
import cafe.jiahui.terminallauncher.model.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.Date
import java.util.zip.ZipFile

/**
 * Storage layout (all real data lives inside our own app directory):
 *
 *   filesDir/env/            envDir, the real tree (normal naming, never exposed)
 *     files/usr              bootstrap (re-deployable)
 *     files/home             user data (preserved across re-deploys)
 *     files/tmp
 *     cache                  apt cache (disposable)
 *     view/                  exposure layer: ONLY relative symlinks
 *       files -> ../files
 *       cache -> ../cache
 *     com.termux -> view     app-managed relative link (proot guest path)
 *
 *   /data/data/com.termux    root-created symlink -> envDir/view (native mode only)
 *
 * The ROM boot-cleanup on this device removes the contents of /data/data/com.termux,
 * which follows the top symlink. Pointing it at `view` (a directory of symlinks) makes the
 * cleanup delete two harmless links; check() re-creates them without root.
 */
class EnvManager(private val context: Context, private val storage: AppStorage) {

    sealed interface Status {
        data object Checking : Status
        /** Setup wizard not completed (mode unset) or env missing/corrupt.
         *  Never auto-installed: the user completes the wizard explicitly. */
        data object NotInitialized : Status
        data object Installing : Status
        data object Ready : Status
        data object Unsupported : Status
        data class Failed(val message: String) : Status
    }

    /** How the terminal reaches the env. PROOT = virtualized mapping (no root needed);
     *  SYMLINK = native, env exposed at /data/data/com.termux via a root-created symlink. */
    enum class EnvMode { PROOT, SYMLINK }

    data class InstallProgress(val stage: String, val fraction: Float)

    data class Paths(
        val root: File,
        val usr: File,
        val home: File,
        val tmp: File,
        val proot: File,
        val loader: File,
    ) {
        val guestPrefix = GUEST_PREFIX
        val guestHome get() = "$GUEST_FILES/home"
        val guestTmp get() = "$GUEST_PREFIX/tmp"
        val guestBash get() = "$GUEST_PREFIX/bin/bash"
        /** Official session entry: termux-tools' login script — prints the MOTD
         *  (~/.hushlogin honored), resolves ~/.termux/shell, exports LD_PRELOAD
         *  with a device probe, then execs "$SHELL" -l. */
        val guestLogin get() = "$GUEST_PREFIX/bin/login"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _status = MutableStateFlow<Status>(Status.Checking)
    val status: StateFlow<Status> = _status
    private val _progress = MutableStateFlow<InstallProgress?>(null)
    val progress: StateFlow<InstallProgress?> = _progress
    private val _mode = MutableStateFlow(EnvMode.PROOT)
    val mode: StateFlow<EnvMode> = _mode

    /** Real tree root; also the proot bind source. */
    val envDir: File get() = File(context.filesDir, "env")
    private val viewDir: File get() = File(envDir, "view")
    private val guestLink: File get() = File(envDir, "com.termux")
    private val files: File get() = File(envDir, "files")
    private val usr: File get() = File(files, "usr")
    private val home: File get() = File(files, "home")
    private val tmp: File get() = File(files, "tmp")
    private val cache: File get() = File(envDir, "cache")
    private val proot: File get() = File(usr, "bin/proot")
    private val loader: File get() = File(usr, "libexec/proot/loader")
    private val homeBackup: File get() = File(context.filesDir, "env_home_backup")

    /** Fast, non-destructive boot check. Validates the completed setup (mode +
     *  deployed env), re-creates the exposure links the ROM cleanup may have
     *  removed, and self-heals the top symlink. Never (re)extracts anything.
     *  Ends in [Status.Ready] or [Status.NotInitialized] (wizard required). */
    fun check() {
        scope.launch {
            if (Build.SUPPORTED_ABIS.none { it == "arm64-v8a" }) {
                Log.w(TAG, "unsupported ABI: ${Build.SUPPORTED_ABIS}")
                _status.value = Status.Unsupported
                return@launch
            }
            val wanted = storage.settings.value.envMode
            if (wanted == Settings.ENV_MODE_UNSPECIFIED) {
                Log.i(TAG, "check: envMode unset -> NotInitialized")
                _status.value = Status.NotInitialized
                return@launch
            }
            if (!isInstalled()) {
                Log.i(TAG, "check: env missing or corrupt -> NotInitialized (no auto-install)")
                _status.value = Status.NotInitialized
                return@launch
            }
            removeLegacyMotd()
            ensureAptCache()
            ensureUsrTmp()
            ensureSu()
            ensureSudo()
            ensureViewLinks()
            if (wanted == Settings.ENV_MODE_SYMLINK) {
                // Idempotent; also migrates a legacy top-symlink target.
                runUpgradeScript()
            } else {
                _mode.value = EnvMode.PROOT
            }
            clearSystemShellFallback()
            _status.value = Status.Ready
            Log.i(TAG, "check: OK, runtime mode=${_mode.value}")
        }
    }

    /** Deploys the env (extraction). Preserves the existing home directory. */
    fun deploy() {
        scope.launch { install() }
    }

    /** Synchronous "wizard finished" transition: flips to [Status.Ready] on the
     *  caller's (main) thread when mode is set and the env is deployed, so the UI
     *  switches away from the wizard in the same recomposition (no flash). A
     *  background [check] follows to self-heal (e.g. recreate a missing symlink). */
    fun markSetupCompleted() {
        val wanted = storage.settings.value.envMode
        if (wanted == Settings.ENV_MODE_UNSPECIFIED || !isInstalled()) {
            Log.w(TAG, "markSetupCompleted: preconditions not met (mode=$wanted)")
            return
        }
        _mode.value = if (wanted == Settings.ENV_MODE_SYMLINK && symlinkIsOurs()) {
            EnvMode.SYMLINK
        } else {
            EnvMode.PROOT
        }
        clearSystemShellFallback()
        _status.value = Status.Ready
        Log.i(TAG, "setup completed, runtime mode=${_mode.value}")
        check()
    }

    /** Wipes the env and returns to the wizard state. Explicit user action only. */
    fun reset() {
        scope.launch {
            envDir.deleteRecursively()
            homeBackup.deleteRecursively()
            storage.updateSettings { it.copy(envMode = Settings.ENV_MODE_UNSPECIFIED) }
            _status.value = Status.NotInitialized
            Log.i(TAG, "env reset by user")
        }
    }

    /** Runs the bundled upgrade script (manages the /data/data/com.termux symlink).
     *  Set [remove] to unlink it (Termux got installed). Sets [mode] from the result. */
    fun runUpgradeScript(remove: Boolean = false): String {
        val status = try {
            val script = File(context.cacheDir, "upgrade.sh")
            context.assets.open("env/upgrade.sh").use { input ->
                script.outputStream().use { input.copyTo(it) }
            }
            Os.chmod(script.absolutePath, 493)
            val args = if (remove) {
                arrayOf("/system/bin/sh", script.absolutePath, "remove", viewDir.absolutePath,
                    File("/data/data/${context.packageName}").absolutePath)
            } else {
                arrayOf("/system/bin/sh", script.absolutePath, "setup", viewDir.absolutePath,
                    File("/data/data/${context.packageName}").absolutePath)
            }
            val process = Runtime.getRuntime().exec(args)
            val out = process.inputStream.bufferedReader().readText().trim()
            process.waitFor()
            out.ifEmpty { if (remove) "LINK_OTHER" else "SYMLINK_FAILED" }
        } catch (e: Exception) {
            Log.e(TAG, "upgrade script failed", e)
            "SCRIPT_ERROR"
        }
        Log.i(TAG, "upgrade script: $status")
        if (!remove) {
            _mode.value = if (status == "ALREADY_SYMLINK" || status == "SYMLINK_CREATED") {
                EnvMode.SYMLINK
            } else {
                EnvMode.PROOT
            }
        }
        return status
    }

    /** Probes root availability by directly exec'ing su.
     *  SELinux may hide /system/bin/su from this uid (stat -> ENOENT) while exec
     *  still works, so we never stat it. */
    suspend fun detectRoot(): Boolean = withContext(Dispatchers.IO) {
        try {
            val script = File(context.cacheDir, "root_detect.sh")
            script.writeText("#!/system/bin/sh\nexec /system/bin/su -c id\n")
            Os.chmod(script.absolutePath, 493)
            val process = Runtime.getRuntime().exec(arrayOf("/system/bin/sh", script.absolutePath))
            val out = process.inputStream.bufferedReader().readText()
            val watchdog = Thread {
                try {
                    Thread.sleep(ROOT_PROBE_TIMEOUT_MS)
                    process.destroy()
                } catch (_: Exception) {
                }
            }
            watchdog.start()
            val code = process.waitFor()
            watchdog.interrupt()
            val ok = code == 0 && out.contains("uid=0")
            Log.i(TAG, "root detection: $ok (code=$code)")
            ok
        } catch (e: Exception) {
            Log.w(TAG, "root detection failed", e)
            false
        }
    }

    fun ready(): Paths? =
        if (_status.value is Status.Ready) {
            Paths(envDir, usr, home, tmp, proot, loader)
        } else null

    /** Bootstrap version currently deployed, or null when no marker exists. */
    fun envVersion(): String? = try {
        val marker = File(files, ".install-info")
        if (!marker.exists()) null
        else marker.readText().lineSequence()
            .firstOrNull { it.startsWith("version=") }
            ?.removePrefix("version=")
    } catch (e: Exception) {
        Log.w(TAG, "failed to read install-info", e)
        null
    }

    fun isInstalled(): Boolean {
        val marker = File(files, ".install-info")
        if (!marker.exists()) {
            Log.i(TAG, "isInstalled: marker missing (${marker.absolutePath})")
            return false
        }
        val version = marker.readText().lineSequence()
            .firstOrNull { it.startsWith("version=") }
            ?.removePrefix("version=")
            ?: run {
                Log.i(TAG, "isInstalled: no version= line in marker")
                return false
            }
        if (version != BOOTSTRAP_VERSION) {
            Log.i(TAG, "isInstalled: version mismatch env=$version apk=$BOOTSTRAP_VERSION")
            return false
        }
        val bash = File(usr, "bin/bash")
        if (!bash.exists()) {
            Log.i(TAG, "isInstalled: missing ${bash.absolutePath}")
            return false
        }
        if (!proot.exists()) {
            Log.i(TAG, "isInstalled: missing ${proot.absolutePath}")
            return false
        }
        if (!loader.exists()) {
            Log.i(TAG, "isInstalled: missing ${loader.absolutePath}")
            return false
        }
        Log.i(TAG, "isInstalled: OK (version $version)")
        return true
    }

    /** True when /data/data/com.termux is a symlink pointing at our view dir. */
    fun symlinkIsOurs(): Boolean = try {
        normalizeDataPath(Os.readlink(LINK_PATH)) == normalizeDataPath(viewDir.absolutePath)
    } catch (e: Exception) {
        false
    }

    /** Termux got installed: drop our symlink (root op) and fall back to proot. */
    fun onTermuxInstalled() {
        scope.launch {
            runUpgradeScript(remove = true)
            _mode.value = EnvMode.PROOT
        }
    }

    /** Termux got uninstalled: re-create the symlink when the user chose native mode. */
    fun onTermuxRemoved() {
        scope.launch {
            if (storage.settings.value.envMode == Settings.ENV_MODE_SYMLINK) {
                runUpgradeScript()
            }
        }
    }

     /** Re-creates the exposure layer (view dir + relative links) if missing.
     *  App-uid only; this is the self-heal for the ROM boot-cleanup that removes
     *  /data/data/com.termux (which deletes exactly these links). */
    private fun ensureViewLinks() {
        try {
            files.mkdirs()
            cache.mkdirs()
            viewDir.mkdirs()
            ensureLink(File(viewDir, "files"), "../files")
            ensureLink(File(viewDir, "cache"), "../cache")
            ensureLink(guestLink, "view")
        } catch (e: Exception) {
            Log.e(TAG, "ensureViewLinks failed", e)
        }
    }

    private fun ensureLink(link: File, relativeTarget: String) {
        val current = safeReadlink(link)
        if (current == relativeTarget && link.exists()) return
        if (current == null && link.exists()) {
            // Real file/directory from a legacy layout: merge content into the
            // real location, then replace with the symlink.
            if (link.isDirectory) {
                val real = if (link.name == "files") files else cache
                real.mkdirs()
                link.listFiles()?.forEach { src ->
                    val dst = File(real, src.name)
                    if (!dst.exists()) src.renameTo(dst)
                }
                link.deleteRecursively()
            } else {
                link.delete()
            }
        } else {
            link.delete()
        }
        Os.symlink(relativeTarget, link.absolutePath)
        Log.i(TAG, "view link ensured: ${link.name} -> $relativeTarget")
    }

    private fun safeReadlink(p: File): String? = try {
        Os.readlink(p.absolutePath)
    } catch (e: Exception) {
        null
    }

    private suspend fun install() {
        withContext(Dispatchers.IO) {
            try {
                _status.value = Status.Installing
                // One-time migration: the legacy layout stored the real tree under
                // envDir/com.termux/; move it to the new flat locations.
                migrateLegacyLayout()
                // Preserve the user's home across re-extraction.
                val savedHome: File? = if (home.exists() && !home.listFiles().isNullOrEmpty()) {
                    homeBackup.deleteRecursively()
                    if (home.renameTo(homeBackup)) homeBackup else null
                } else null
                envDir.deleteRecursively()
                envDir.mkdirs()
                files.mkdirs()
                tmp.mkdirs()
                cache.mkdirs()
                home.mkdirs()

                _progress.value = InstallProgress("Writing core tools", 0f)
                copyAsset("env/proot", proot, 493) // 0755
                copyAsset("env/proot-loader", loader, 493) // 0755
                copyAsset("env/proot-loader32", File(usr, "libexec/proot/loader32"), 493) // 0755
                copyAsset("env/libtalloc.so.2", File(usr, "lib/libtalloc.so.2"), 420) // 0644
                copyAsset("env/libandroid-shmem.so", File(usr, "lib/libandroid-shmem.so"), 420) // 0644

                _progress.value = InstallProgress("Extracting bootstrap", 0f)
                val zipCache = File(context.cacheDir, "bootstrap.zip")
                context.assets.open("env/bootstrap.zip").use { input ->
                    zipCache.outputStream().use { input.copyTo(it) }
                }
                var done = 0L
                ZipFile(zipCache).use { zf ->
                    val entries = zf.entries().asSequence().toList()
                    val total = entries.sumOf { it.size }.coerceAtLeast(1L)
                    entries.forEachIndexed { i, e ->
                        val name = e.name.trimStart('.').removePrefix("/")
                        if (name.isEmpty()) return@forEachIndexed
                        val out = usr.resolve(name)
                        ensureInside(out, usr)
                        if (e.isDirectory) {
                            out.mkdirs()
                        } else {
                            out.parentFile?.mkdirs()
                            zf.getInputStream(e).use { inStream ->
                                out.outputStream().use { inStream.copyTo(it) }
                            }
                        }
                        done += e.size
                        if (i % 128 == 0) {
                            _progress.value =
                                InstallProgress("Extracting bootstrap", done.toFloat() / total * 0.9f)
                        }
                    }
                }
                zipCache.delete()

                _progress.value = InstallProgress("Creating symlinks", 0.92f)
                val symlinksFile = File(usr, "SYMLINKS.txt")
                val lines = symlinksFile.readText().lineSequence()
                    .filter { it.isNotBlank() }
                    .toList()
                for (line in lines) {
                    val idx = line.indexOf(ARROW)
                    if (idx <= 0) continue
                    val target = line.substring(0, idx)
                    val link = usr.resolve(line.substring(idx + 1))
                    ensureInside(link, usr)
                    link.parentFile?.mkdirs()
                    if (link.exists()) link.delete()
                    Os.symlink(target, link.absolutePath)
                }
                symlinksFile.delete()

                _progress.value = InstallProgress("Fixing permissions", 0.96f)
                context.assets.open("env/MODES.txt").bufferedReader().useLines { lines ->
                    for (line in lines) {
                        val tab = line.indexOf('\t')
                        if (tab < 0) continue
                        val mode = line.substring(0, tab).toInt(8)
                        val path = usr.resolve(line.substring(tab + 1))
                        if (path.exists()) Os.chmod(path.absolutePath, mode)
                    }
                }

                _progress.value = InstallProgress("Finalizing", 0.99f)
                if (savedHome != null) {
                    home.delete()
                    if (!savedHome.renameTo(home)) {
                        savedHome.copyRecursively(home, overwrite = false)
                        savedHome.deleteRecursively()
                    }
                }
                migrateLegacyHome()
                writeDefaultBashrc()
                removeLegacyMotd()
                ensureAptCache()
                ensureUsrTmp()
                ensureSu()
                ensureSudo()
                File(files, ".install-info").writeText(
                    "version=$BOOTSTRAP_VERSION\n" +
                        "installed=${Date()}\n" +
                        "abi=arm64-v8a\n",
                )
                ensureViewLinks()
                if (storage.settings.value.envMode == Settings.ENV_MODE_SYMLINK) {
                    runUpgradeScript()
                }
                clearSystemShellFallback()
                _status.value = Status.Ready
                Log.i(TAG, "environment installed at ${envDir.absolutePath}")
            } catch (e: Exception) {
                Log.e(TAG, "environment install failed", e)
                _status.value = Status.Failed(e.message ?: "Unknown error")
            }
        }
    }

    /** Moves legacy data (envDir/com.termux/{files,cache} as real dirs) into the
     *  flat locations, then removes the legacy directory. */
    private fun migrateLegacyLayout() {
        val legacy = File(envDir, "com.termux")
        if (!legacy.exists()) return
        if (safeReadlink(legacy) != null) return // already a symlink (new layout)
        Log.i(TAG, "migrating legacy layout out of ${legacy.absolutePath}")
        val legacyFiles = File(legacy, "files")
        if (legacyFiles.isDirectory) {
            files.mkdirs()
            legacyFiles.listFiles()?.forEach { src ->
                val dst = File(files, src.name)
                if (!dst.exists()) src.renameTo(dst)
            }
        }
        val legacyCache = File(legacy, "cache")
        if (legacyCache.isDirectory) {
            cache.mkdirs()
            legacyCache.listFiles()?.forEach { src ->
                val dst = File(cache, src.name)
                if (!dst.exists()) src.renameTo(dst)
            }
        }
        legacy.deleteRecursively()
    }

    /** Removes the launcher banner script installed by older builds. Sessions now
     *  start through $PREFIX/bin/login, which renders $PREFIX/etc/motd (editable
     *  by the user, or replaced by ~/.termux/motd.sh) — the official mechanism. */
    private fun removeLegacyMotd() {
        try {
            File(usr, "etc/profile.d/00-launcher-motd.sh").delete()
        } catch (e: Exception) {
            Log.e(TAG, "failed to remove legacy motd", e)
        }
    }

    /** Termux 的 apt 把 Dir::Cache 硬编码为 /data/data/com.termux/cache/apt/archives，
     *  两种模式下该路径都解析到 envDir/cache，因此需补建完整缓存目录。 */
    private fun ensureAptCache() {
        try {
            File(cache, "apt/archives/partial").mkdirs()
        } catch (e: Exception) {
            Log.e(TAG, "failed to create apt cache dirs", e)
        }
    }

    /** Official Termux TMPDIR is $PREFIX/tmp; create it so $TMPDIR always resolves. */
    private fun ensureUsrTmp() {
        try {
            File(usr, "tmp").mkdirs()
        } catch (e: Exception) {
            Log.e(TAG, "failed to create usr tmp dir", e)
        }
    }

    /** The bundled env works again: revoke a previously chosen system-shell fallback. */
    private fun clearSystemShellFallback() {
        storage.updateSettings { it.copy(useSystemShell = false) }
    }

    /** Writes the su wrapper script so guest `su` works despite SELinux hiding
     *  /system/bin/su from stat (direct exec still succeeds). Written unconditionally:
     *  without root it simply fails at runtime, which is the correct behavior. */
    private fun ensureSu() {
        try {
            val dest = File(usr, "bin/su")
            if (dest.isDirectory) dest.deleteRecursively() else dest.delete()
            dest.writeText("#!/system/bin/sh\nexec /system/bin/su \"$@\"\n")
            Os.chmod(dest.absolutePath, 493) // 0755
        } catch (e: Exception) {
            Log.e(TAG, "failed to install su wrapper", e)
        }
    }

    /** Termux 自带的 sudo（agnostic-apollo/sudo）参数解析与标准语法不兼容，跑 `sudo <cmd>`
     *  会打印帮助。替换为包装脚本，把 `sudo <cmd>` 转成 `/system/bin/su -c "<cmd>"`。 */
    private fun ensureSudo() {
        try {
            val dest = File(usr, "bin/sudo")
            if (dest.isDirectory) dest.deleteRecursively() else dest.delete()
            dest.writeText(
                "#!/system/bin/sh\n" +
                    "if [ \$# -eq 0 ]; then exec /system/bin/su; fi\n" +
                    "exec /system/bin/su -c \"\$*\"\n",
            )
            Os.chmod(dest.absolutePath, 493) // 0755
        } catch (e: Exception) {
            Log.e(TAG, "failed to install sudo wrapper", e)
        }
    }

    private fun migrateLegacyHome() {
        val legacy = File(context.filesDir, "home")
        val list = legacy.listFiles() ?: return
        if (list.isEmpty()) return
        for (f in list) {
            val dst = File(home, f.name)
            if (!dst.exists()) f.copyTo(dst)
        }
    }

    private fun writeDefaultBashrc() {
        val bashrc = File(home, ".bashrc")
        if (bashrc.exists()) return
        bashrc.writeText("# Add personal shell customizations here.\n")
    }

    private fun copyAsset(assetPath: String, dest: File, mode: Int) {
        dest.parentFile?.mkdirs()
        context.assets.open(assetPath).use { input ->
            dest.outputStream().use { input.copyTo(it) }
        }
        Os.chmod(dest.absolutePath, mode)
    }

    private fun ensureInside(path: File, base: File) {
        val p = path.absoluteFile
        val b = base.absoluteFile
        if (p != b && !p.path.startsWith(b.path + File.separator)) {
            throw SecurityException("zip entry escapes base dir: ${path.path}")
        }
    }

    private fun normalizeDataPath(p: String): String =
        p.replaceFirst(Regex("^/data/user/\\d+/"), "/data/data/")

    companion object {
        private const val TAG = "EnvManager"
        const val BOOTSTRAP_VERSION = "2026.08.23-r1"
        const val GUEST_FILES = "/data/data/com.termux/files"
        const val GUEST_PREFIX = "$GUEST_FILES/usr"
        const val LINK_PATH = "/data/data/com.termux"
        private const val ARROW = "←"
        private const val ROOT_PROBE_TIMEOUT_MS = 8000L
    }
}
