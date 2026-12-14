package cafe.jiahui.terminallauncher

import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import cafe.jiahui.terminallauncher.data.AppStorage
import cafe.jiahui.terminallauncher.env.EnvManager
import cafe.jiahui.terminallauncher.model.PinnedShortcut
import cafe.jiahui.terminallauncher.model.Settings
import cafe.jiahui.terminallauncher.ui.env.CheckingScreen
import cafe.jiahui.terminallauncher.ui.env.EnvErrorScreen
import cafe.jiahui.terminallauncher.ui.env.EnvInstallScreen
import cafe.jiahui.terminallauncher.ui.home.HomeScreen
import cafe.jiahui.terminallauncher.ui.settings.SettingsScreen
import cafe.jiahui.terminallauncher.ui.setup.SetupScreen
import cafe.jiahui.terminallauncher.ui.theme.TerminalLauncherTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        val themeMode = (application as App).storage.settings.value.theme
        setTheme(
            when (themeMode) {
                Settings.THEME_LIGHT -> android.R.style.Theme_Material_Light_NoActionBar
                Settings.THEME_DARK -> android.R.style.Theme_Material_NoActionBar
                else -> R.style.Theme_TerminalLauncher
            },
        )
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        val app = application as App
        val pinData = extractPinData(app.storage)

        setContent {
            val settings by app.storage.settings.collectAsState()
            val envStatus by app.env.status.collectAsState()
            val envProgress by app.env.progress.collectAsState()
            var showSettings by remember { mutableStateOf(false) }
            var showSetup by remember { mutableStateOf(false) }

            // The system-shell fallback lives in Settings now (survives restarts).
            fun useSystemShell(enabled: Boolean) {
                app.storage.updateSettings { it.copy(useSystemShell = enabled) }
            }

            BackHandler(enabled = showSettings || showSetup) {
                if (showSettings) showSettings = false
                // Inside the setup wizard, back is consumed: finish the wizard or
                // use the "暂用系统终端" fallback.
            }

            TerminalLauncherTheme(themeMode = settings.theme) {
                val es = envStatus
                when {
                    pinData != null -> PinConfirmDialog(
                        data = pinData,
                        onConfirm = {
                            pinData.onAccept()
                            finish()
                        },
                        onCancel = { finish() },
                    )

                    es is EnvManager.Status.Unsupported && !settings.useSystemShell ->
                        EnvErrorScreen(
                            message = "此设备架构不支持内置终端环境 (需要 arm64-v8a)",
                            onRetry = null,
                            onFallback = { useSystemShell(true) },
                        )

                    es is EnvManager.Status.Failed && !settings.useSystemShell ->
                        EnvErrorScreen(
                            message = es.message,
                            onRetry = { app.env.deploy() },
                            onFallback = { useSystemShell(true) },
                        )

                    showSetup -> SetupScreen(
                        app = app,
                        onDone = {
                            showSetup = false
                            app.env.markSetupCompleted()
                        },
                        onFallback = {
                            useSystemShell(true)
                            showSetup = false
                        },
                    )

                    es is EnvManager.Status.NotInitialized && !settings.useSystemShell ->
                        SetupScreen(
                            app = app,
                            onDone = {
                                showSetup = false
                                app.env.markSetupCompleted()
                            },
                            onFallback = { useSystemShell(true) },
                        )

                    es is EnvManager.Status.Checking -> CheckingScreen()

                    es is EnvManager.Status.Installing ->
                        EnvInstallScreen(progress = envProgress)

                    showSettings -> SettingsScreen(
                        storage = app.storage,
                        themes = app.themes,
                        envVersion = app.env.envVersion(),
                        onOpenSetup = { showSetup = true },
                        onResetEnv = { app.env.reset() },
                        onBack = { showSettings = false },
                    )

                    else -> HomeScreen(
                        app = app,
                        onOpenSettings = { showSettings = true },
                    )
                }
            }
        }
    }

    private fun extractPinData(storage: AppStorage): PinRequestData? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val intent = intent ?: return null
        Log.d("PinDebug", "intent action=${intent.action} extras=${intent.extras?.keySet()}")
        val acceptedActions = setOf(
            "android.content.pm.action.CONFIRM_PIN_SHORTCUT",
            "android.content.pm.action.PIN_DEEP_LINK",
        )
        if (intent.action !in acceptedActions) return null
        val launcherApps = getSystemService(LauncherApps::class.java)
        if (launcherApps == null) {
            Log.w(TAG, "LauncherApps unavailable")
            return null
        }
        val request = try {
            launcherApps.getPinItemRequest(intent)
        } catch (e: Exception) {
            Log.w(TAG, "getPinItemRequest failed", e)
            null
        }
        if (request == null) return null
        Log.d(
            "PinDebug",
            "request valid=${request.isValid} hasShortcutInfo=${request.shortcutInfo != null} " +
                    "extrasKeys=${request.extras?.keySet()}",
        )
        if (!request.isValid) return null

        val si = request.shortcutInfo
        return if (si != null) {
            val label = si.shortLabel?.toString()
                ?: si.longLabel?.toString()
                ?: "快捷方式"
            val bitmap = try {
                launcherApps.getShortcutIconDrawable(si, resources.displayMetrics.densityDpi)?.toBitmap()
            } catch (e: Exception) {
                Log.w(TAG, "getShortcutIconDrawable failed", e)
                null
            }
            PinRequestData(label, bitmap) {
                if (request.accept(null)) {
                    val rawIntent = si.intent
                    storage.addPinned(
                        PinnedShortcut(
                            id = "ps:${si.`package`}:${si.id}",
                            label = label,
                            packageName = si.`package` ?: "",
                            action = rawIntent?.action,
                            data = rawIntent?.data?.toString(),
                            componentName = rawIntent?.component?.className,
                            targetPackage = rawIntent?.`package`,
                            isPwa = rawIntent?.component == null &&
                                    rawIntent?.data != null &&
                                    (rawIntent.data!!.scheme == "http" || rawIntent.data!!.scheme == "https"),
                            iconPath = bitmap?.let { storage.savePinnedIcon(it) },
                            shortcutId = si.id,
                        ),
                    )
                }
            }
        } else {
            @Suppress("DEPRECATION")
            val raw = request.extras?.get(Intent.EXTRA_INTENT) as? Intent
            if (raw == null) return null
            val label = request.extras?.getString(Intent.EXTRA_SHORTCUT_NAME)
                ?: raw.data?.toString()
                ?: "快捷方式"
            PinRequestData(label, null) {
                if (request.accept(null)) {
                    storage.addPinned(
                        PinnedShortcut(
                            id = "pl:${System.currentTimeMillis()}",
                            label = label,
                            packageName = callingPackage ?: "",
                            action = raw.action,
                            data = raw.data?.toString(),
                            componentName = raw.component?.className,
                            targetPackage = raw.`package`,
                        ),
                    )
                }
            }
        }
    }

    private companion object {
        const val TAG = "MainActivity"
    }
}

private class PinRequestData(
    val label: String,
    val bitmap: Bitmap?,
    val onAccept: () -> Unit,
)

@Composable
private fun PinConfirmDialog(
    data: PinRequestData,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("添加到桌面") },
        text = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (data.bitmap != null) {
                    Image(
                        bitmap = data.bitmap.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.size(40.dp),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant,
                                RoundedCornerShape(8.dp),
                            ),
                    )
                }
                Text(data.label)
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("添加") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("取消") } },
    )
}
