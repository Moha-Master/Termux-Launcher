package cafe.jiahui.terminallauncher.ui.setup

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cafe.jiahui.terminallauncher.App
import cafe.jiahui.terminallauncher.env.EnvManager
import cafe.jiahui.terminallauncher.model.Settings
import kotlinx.coroutines.launch

/** Four-step interactive setup wizard:
 *  1. runtime permissions, 2. root detection, 3. run mode, 4. deploy. */
@Composable
fun SetupScreen(app: App, onDone: () -> Unit, onFallback: () -> Unit) {
    val storage = app.storage
    val env = app.env
    val settings by storage.settings.collectAsState()
    val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(1) }
    var rootAvailable by remember { mutableStateOf<Boolean?>(null) }
    var termuxInstalled by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        termuxInstalled = runCatching {
            app.packageManager.getPackageInfo("com.termux", 0)
            true
        }.getOrDefault(false)
        rootAvailable = env.detectRoot()
    }

    // Auto-pick the recommended mode once detection finished and none was chosen.
    LaunchedEffect(rootAvailable) {
        if (rootAvailable != null && settings.envMode == Settings.ENV_MODE_UNSPECIFIED) {
            val rec = if (rootAvailable == true && !termuxInstalled) {
                Settings.ENV_MODE_SYMLINK
            } else {
                Settings.ENV_MODE_PROOT
            }
            storage.updateSettings { it.copy(envMode = rec) }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (step > 1) {
                IconButton(onClick = { step-- }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "上一步")
                }
            }
            Text(
                text = "终端环境配置",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "第 $step / 4 步 · ${stepTitle(step)}",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(4) { i ->
                Box(
                    modifier = Modifier
                        .size(if (i + 1 == step) 12.dp else 8.dp)
                        .background(
                            if (i + 1 <= step) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            CircleShape,
                        ),
                )
            }
        }
        Spacer(Modifier.height(20.dp))

        Box(modifier = Modifier.weight(1f)) {
            when (step) {
                1 -> PermissionsStep()
                2 -> RootStep(
                    rootAvailable = rootAvailable,
                    onRedetect = { scope.launch { rootAvailable = env.detectRoot() } },
                )
                3 -> ModeStep(
                    settings = settings,
                    rootAvailable = rootAvailable,
                    termuxInstalled = termuxInstalled,
                    onSelect = { mode -> storage.updateSettings { s -> s.copy(envMode = mode) } },
                )
                4 -> DeployStep(app = app, settings = settings, onDone = onDone)
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            TextButton(
                onClick = onFallback,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                Text("暂用系统终端")
            }
            when (step) {
                1 -> StepButton(
                    label = "下一步",
                    enabled = true,
                    onClick = { step = 2 },
                    modifier = Modifier.weight(1f),
                )
                2 -> StepButton(
                    label = "下一步",
                    enabled = rootAvailable != null,
                    onClick = { step = 3 },
                    modifier = Modifier.weight(1f),
                )
                3 -> StepButton(
                    label = "下一步",
                    enabled = settings.envMode != Settings.ENV_MODE_UNSPECIFIED,
                    onClick = { step = 4 },
                    modifier = Modifier.weight(1f),
                )
                else -> Spacer(Modifier.size(1.dp))
            }
        }
    }
}

private fun stepTitle(step: Int): String = when (step) {
    1 -> "权限"
    2 -> "Root 探测"
    3 -> "运行方式"
    else -> "展开文件"
}

@Composable
private fun StepButton(label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier) {
        Text(label)
    }
}

@Composable
private fun PermissionsStep() {
    val context = LocalContext.current
    val perms = remember {
        listOf(
            Manifest.permission.READ_EXTERNAL_STORAGE,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
        )
    }
    var permTick by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ -> permTick++ }

    // Reading permTick here makes the state observed, so granting a permission
    // (which bumps permTick) triggers recomposition with fresh check results.
    val allGranted = remember(permTick) {
        perms.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }

    Column {
        Text(
            text = "授予正常运行权限",
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "终端内需要读写 /sdcard（共享存储），请授予以下权限。",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(16.dp))
        perms.forEach { p ->
            val granted = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
            PermissionRow(shortName(p), granted)
            Spacer(Modifier.height(8.dp))
        }
        if (allGranted) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "权限已就绪",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        } else {
            Spacer(Modifier.height(16.dp))
            Button(onClick = { launcher.launch(perms.toTypedArray()) }) { Text("授予权限") }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "也可以先跳过，之后在系统设置中手动授予；未授权时终端访问 /sdcard 会失败。",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun shortName(permission: String): String = permission.substringAfterLast('.')
    .lowercase()
    .replaceFirstChar { it.uppercase() }

@Composable
private fun PermissionRow(name: String, granted: Boolean) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = name,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = if (granted) "已授予" else "未授予",
                style = MaterialTheme.typography.bodyMedium,
                color = if (granted) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun RootStep(rootAvailable: Boolean?, onRedetect: () -> Unit) {
    Column {
        Text(
            text = "Root 探测",
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "检测 KernelSU / Magisk 的 su 是否可用（仅尝试执行，不会修改系统）。",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(16.dp))
        when (rootAvailable) {
            null -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.size(12.dp))
                Text("探测中…", style = MaterialTheme.typography.bodyMedium)
            }

            true -> ResultCard(
                title = "已检测到 Root",
                body = "su 可用，下一步可选择原生（符号链接）运行方式。",
                positive = true,
            )

            false -> ResultCard(
                title = "未检测到 Root",
                body = "下一步只能使用虚拟化（proot）运行方式，功能完整、无需 root。",
                positive = false,
            )
        }
        Spacer(Modifier.height(16.dp))
        TextButton(onClick = onRedetect) { Text("重新探测") }
    }
}

@Composable
private fun ResultCard(title: String, body: String, positive: Boolean) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = if (positive) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(text = body, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun ModeStep(
    settings: Settings,
    rootAvailable: Boolean?,
    termuxInstalled: Boolean,
    onSelect: (String) -> Unit,
) {
    val canSymlink = rootAvailable == true && !termuxInstalled
    Column {
        Text(
            text = "运行方式",
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "选择终端环境的工作方式，可随时在设置中重新配置。",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(16.dp))
        ModeOptionCard(
            title = "原生（符号链接）",
            desc = if (canSymlink) {
                "性能最佳，环境直接挂载到 /data/data/com.termux，su 原生可用"
            } else {
                "不可用：" + (if (rootAvailable == false) "未检测到 Root" else "已安装 Termux")
            },
            selected = settings.envMode == Settings.ENV_MODE_SYMLINK,
            enabled = canSymlink,
            onClick = { onSelect(Settings.ENV_MODE_SYMLINK) },
        )
        Spacer(Modifier.height(12.dp))
        ModeOptionCard(
            title = "虚拟化（proot）",
            desc = "无需 Root，任何设备可用，用户态仿真，速度略慢",
            selected = settings.envMode == Settings.ENV_MODE_PROOT,
            enabled = true,
            onClick = { onSelect(Settings.ENV_MODE_PROOT) },
        )
    }
}

@Composable
private fun ModeOptionCard(
    title: String,
    desc: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.5f)
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(MaterialTheme.colorScheme.onPrimary, CircleShape),
                    )
                }
            }
            Spacer(Modifier.size(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(2.dp))
                Text(text = desc, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun DeployStep(app: App, settings: Settings, onDone: () -> Unit) {
    val env = app.env
    val envStatus by env.status.collectAsState()
    val envProgress by env.progress.collectAsState()
    var phase by remember { mutableStateOf("checking") }

    LaunchedEffect(Unit) {
        val ok = env.isInstalled() && env.envVersion() == EnvManager.BOOTSTRAP_VERSION
        phase = if (ok) "done" else "idle"
    }
    LaunchedEffect(envStatus) {
        if (envStatus is EnvManager.Status.Ready && phase == "deploying") phase = "done"
        if (envStatus is EnvManager.Status.Failed && phase == "deploying") phase = "failed"
    }

    Column {
        Text(
            text = "展开文件",
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(16.dp))
        when (phase) {
            "checking" -> Text(
                text = "检查现有环境…",
                style = MaterialTheme.typography.bodyMedium,
            )

            "idle" -> {
                val oldVersion = env.envVersion()
                Text(
                    text = if (oldVersion != null) {
                        "检测到旧版本环境（$oldVersion），需要重新展开"
                    } else {
                        "尚未部署终端环境"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "解压内置 Termux 引导包（约 96 MB），需数十秒。已有的 home 目录（~/）会被保留。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = {
                    phase = "deploying"
                    env.deploy()
                }) {
                    Text(if (oldVersion != null) "重新展开" else "开始展开")
                }
            }

            "deploying" -> {
                Text(
                    text = envProgress?.stage ?: "展开中…",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(16.dp))
                LinearProgressIndicator(
                    progress = { envProgress?.fraction ?: 0f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp),
                )
                Spacer(Modifier.height(8.dp))
                if (settings.envMode == Settings.ENV_MODE_SYMLINK) {
                    Text(
                        text = "完成后将自动创建 /data/data/com.termux 符号链接",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            "failed" -> {
                val msg = (envStatus as? EnvManager.Status.Failed)?.message ?: "未知错误"
                Text(
                    text = "展开失败：$msg",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = {
                    phase = "deploying"
                    env.deploy()
                }) {
                    Text("重试")
                }
            }

            else -> {
                Text(
                    text = "环境已就绪（版本 ${EnvManager.BOOTSTRAP_VERSION}）",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (settings.envMode == Settings.ENV_MODE_SYMLINK) {
                        "运行方式：原生（符号链接）"
                    } else {
                        "运行方式：虚拟化（proot）"
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(20.dp))
                Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
                    Text("完成，进入终端")
                }
            }
        }
    }
}
