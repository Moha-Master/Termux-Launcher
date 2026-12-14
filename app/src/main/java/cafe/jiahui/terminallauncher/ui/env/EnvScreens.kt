package cafe.jiahui.terminallauncher.ui.env

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cafe.jiahui.terminallauncher.env.EnvManager

@Composable
fun EnvInstallScreen(progress: EnvManager.InstallProgress?) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "正在配置终端环境…",
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = progress?.stage ?: "准备中",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(24.dp))
        LinearProgressIndicator(
            progress = { progress?.fraction ?: 0f },
            modifier = Modifier
                .fillMaxWidth(0.6f)
                .height(4.dp),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "首次启动需要解压内置软件包, 约需数十秒",
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun CheckingScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "正在检查终端环境…",
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@Composable
fun EnvErrorScreen(
    message: String,
    onRetry: (() -> Unit)?,
    onFallback: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "终端环境不可用",
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(32.dp))
        if (onRetry != null) {
            TextButton(onClick = onRetry) { Text("重试安装") }
        }
        if (onFallback != null) {
            TextButton(onClick = onFallback) { Text("暂用系统终端") }
        }
    }
}
