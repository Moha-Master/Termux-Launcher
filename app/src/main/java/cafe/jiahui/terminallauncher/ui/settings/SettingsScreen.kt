package cafe.jiahui.terminallauncher.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.jiahui.terminallauncher.data.AppStorage
import cafe.jiahui.terminallauncher.data.FontCatalog
import cafe.jiahui.terminallauncher.data.ThemeRegistry
import cafe.jiahui.terminallauncher.model.ActiveTheme
import cafe.jiahui.terminallauncher.model.Settings
import cafe.jiahui.terminallauncher.model.TerminalThemePreset
import cafe.jiahui.terminallauncher.model.TerminalThemePreset.Companion.VARIANT_DARK
import cafe.jiahui.terminallauncher.model.TerminalThemePreset.Companion.VARIANT_LIGHT

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    storage: AppStorage,
    themes: ThemeRegistry,
    envVersion: String?,
    onOpenSetup: () -> Unit,
    onResetEnv: () -> Unit,
    onBack: () -> Unit,
) {
    val settings by storage.settings.collectAsState()
    val hidden by storage.hidden.collectAsState()
    var confirmReset by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsSection("外观") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("UI 主题", modifier = Modifier.weight(1f))
                    ThemeToggleGroup(theme = settings.theme, onSelect = { theme ->
                        storage.updateSettings { it.copy(theme = theme) }
                    })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("字体", modifier = Modifier.weight(1f))
                    FontSelect(
                        current = settings.lightTheme.font,
                        fonts = FontCatalog.fonts,
                        modifier = Modifier.weight(2f),
                        onSelect = { storage.setThemeFont(it) },
                    )
                }
            }

            SettingsSection("亮色主题") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("预置主题", modifier = Modifier.weight(1f))
                    ThemePresetDropdown(
                        presets = themes.presetsFor(VARIANT_LIGHT),
                        currentActive = settings.lightTheme,
                        modifier = Modifier.weight(2f),
                        onSelect = { storage.selectThemePreset(it) },
                    )
                }
                BackgroundOpacitySlider(
                    value = settings.lightTheme.backgroundOpacity,
                    onCommit = { v -> storage.setThemeOpacity(true, v) },
                )
            }

            SettingsSection("暗色主题") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("预置主题", modifier = Modifier.weight(1f))
                    ThemePresetDropdown(
                        presets = themes.presetsFor(VARIANT_DARK),
                        currentActive = settings.darkTheme,
                        modifier = Modifier.weight(2f),
                        onSelect = { storage.selectThemePreset(it) },
                    )
                }
                BackgroundOpacitySlider(
                    value = settings.darkTheme.backgroundOpacity,
                    onCommit = { v -> storage.setThemeOpacity(false, v) },
                )
            }

            SettingsSection("终端") {
                Text("连接符")
                TextField(
                    value = settings.connector,
                    onValueChange = { value -> storage.updateSettings { it.copy(connector = value) } },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                var passThroughText by remember {
                    mutableStateOf(settings.passThroughWhitelist.joinToString(", "))
                }
                Text("回车透传命令（逗号分隔，这些命令始终交给 shell，启动器不拦截）")
                TextField(
                    value = passThroughText,
                    onValueChange = { value ->
                        passThroughText = value
                        val list = value.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                        storage.updateSettings { it.copy(passThroughWhitelist = list) }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Text("别名行为")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToggleButton(
                        checked = settings.aliasBehavior == Settings.ALIAS_BEHAVIOR_CHIP,
                        onCheckedChange = { storage.updateSettings { it.copy(aliasBehavior = Settings.ALIAS_BEHAVIOR_CHIP) } },
                        modifier = Modifier.weight(1f),
                    ) { Text("显示 chip") }
                    ToggleButton(
                        checked = settings.aliasBehavior == Settings.ALIAS_BEHAVIOR_DIRECT,
                        onCheckedChange = { storage.updateSettings { it.copy(aliasBehavior = Settings.ALIAS_BEHAVIOR_DIRECT) } },
                        modifier = Modifier.weight(1f),
                    ) { Text("直接匹配") }
                }
                Text(
                    text = if (settings.aliasBehavior == Settings.ALIAS_BEHAVIOR_CHIP) {
                        "别名作为候选项出现在 chip 列表中，按回车或点击 chip 启动"
                    } else {
                        "别名自身不出现在候选列表；输入精确的别名内容时，绑定目标置顶，其余匹配照常跟随"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SettingsSection("别名管理") {
                val aliases by storage.aliases.collectAsState()
                if (aliases.isEmpty()) {
                    Text("暂无别名", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    aliases.forEach { alias ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${alias.name} → ${alias.targetId}", modifier = Modifier.weight(1f))
                            IconButton(onClick = { storage.removeAlias(alias.name) }) {
                                Icon(Icons.Default.Delete, contentDescription = "删除别名")
                            }
                        }
                    }
                }
            }

            SettingsSection("环境") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("运行方式", modifier = Modifier.weight(1f))
                    Text(
                        when (settings.envMode) {
                            Settings.ENV_MODE_SYMLINK -> "原生（符号链接）"
                            Settings.ENV_MODE_PROOT -> "虚拟化（proot）"
                            else -> "未配置"
                        },
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("环境版本", modifier = Modifier.weight(1f))
                    Text(envVersion ?: "未部署")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onOpenSetup) { Text("重新配置") }
                    TextButton(onClick = { confirmReset = true }) { Text("重置环境") }
                }
                Text(
                    text = "重置将清空终端环境（home 目录一并移除），并返回配置向导。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SettingsSection("隐藏的应用") {
                if (hidden.isEmpty()) {
                    Text("暂无", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    hidden.forEach { hiddenApp ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(hiddenApp.label, modifier = Modifier.weight(1f))
                            IconButton(onClick = { storage.setHidden(hiddenApp.id, hiddenApp.label, false) }) {
                                Icon(Icons.Default.Delete, contentDescription = "恢复显示")
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }

        if (confirmReset) {
            AlertDialog(
                onDismissRequest = { confirmReset = false },
                title = { Text("重置终端环境？") },
                text = { Text("将清空整个终端环境（包括 home 目录与已安装软件包），并返回配置向导。此操作不可撤销。") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmReset = false
                            onResetEnv()
                            onBack()
                        },
                    ) { Text("重置") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmReset = false }) { Text("取消") }
                },
            )
        }
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            content()
        }
    }
}

@Composable
private fun ThemePresetDropdown(
    presets: List<TerminalThemePreset>,
    currentActive: ActiveTheme,
    modifier: Modifier = Modifier,
    onSelect: (TerminalThemePreset) -> Unit,
) {
    val currentName = presets.firstOrNull { it.toActive() == currentActive }?.name ?: "自定义"
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = presets.isNotEmpty()) { expanded = true },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(currentName, modifier = Modifier.weight(1f))
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            presets.forEach { preset ->
                DropdownMenuItem(
                    text = { Text(preset.name) },
                    onClick = {
                        onSelect(preset)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun FontSelect(
    current: String,
    fonts: List<String>,
    modifier: Modifier = Modifier,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = true },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(current, modifier = Modifier.weight(1f))
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            fonts.forEach { font ->
                DropdownMenuItem(
                    text = { Text(font) },
                    onClick = {
                        onSelect(font)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun BackgroundOpacitySlider(value: Float, onCommit: (Float) -> Unit) {
    var dragValue by remember { mutableStateOf<Float?>(null) }
    val shown = (dragValue ?: value).coerceIn(0f, 1f)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("背景透明度", modifier = Modifier.weight(1f))
            Text(
                text = "${(shown * 100).toInt()}%",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = shown,
            onValueChange = { dragValue = it },
            onValueChangeFinished = {
                onCommit(shown)
                dragValue = null
            },
        )
        Text(
            text = "0% 时显示系统壁纸",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ThemeToggleGroup(theme: String, onSelect: (String) -> Unit) {
    val options = listOf(
        Settings.THEME_SYSTEM to "跟随系统",
        Settings.THEME_LIGHT to "亮色",
        Settings.THEME_DARK to "暗色",
    )
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { index, (value, label) ->
            ToggleButton(
                checked = theme == value,
                onCheckedChange = { onSelect(value) },
                shapes =
                    when (index) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
            ) {
                Text(
                    text = label,
                    softWrap = false,
                    maxLines = 1,
                    overflow = TextOverflow.Visible,
                )
            }
        }
    }
}

