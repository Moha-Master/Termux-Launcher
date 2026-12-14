# Terminal Launcher

终端启动器：将 Termux 作为你的桌面。

## 快速开始

### 安装
从 [Releases](../../releases) 下载 APK 安装。首次启动进入四步向导：
授予存储权限 → 探测 root → 选择运行模式 → 展开终端环境。环境数据存于应用私有目录，重启不丢。

### 两种运行模式
| 模式 | 条件 | 特点 |
|---|---|---|
| 原生（符号链接） | 已 root | 性能最佳，`su` 直用，第三方脚本 shebang 自动重写 |
| 虚拟化（proot） | 无 root | 命名空间映射，可与官方 Termux 共存 |

### 日常操作
- 输入应用名（中文 / 拼音 / 首字母均可）→ **回车启动**，或点下方芯片
- `应用.动作`：`微信.uninstall` · `微信.hide` · `微信.pin` · `微信.alias`（把当前查询词绑定为别名，此后输 `微信` 直达）
- 基本内置命令：`config` 设置页 · `bar` / `bash` 显隐启动条 · `restart` 重启应用
- 长按终端文本选择复制；背景透明度可透出系统壁纸；主题亮/暗/跟随系统

## 开发者

### 构建与测试
```bash
./gradlew assembleDebug      # JDK 21（daemon toolchain 已锁定）
./gradlew testDebugUnitTest  # 148 项终端仿真回归
```

### 项目结构
```
app/src/main/java/cafe/jiahui/terminallauncher/   应用本体
  env/EnvManager.kt      环境部署 / 启动检查 / 链接自愈
  App.kt                 会话构造（经 $PREFIX/bin/login 启动 shell）
  ui/                    Compose：home · settings · setup · env
  terminal/              终端客户端 · 启动条 · 辅助键
app/src/main/java/com/termux/                     vendored 终端库（Apache-2.0）
app/src/main/cpp/                                 PTY / JNI
app/src/main/assets/env/                          bootstrap.zip · proot · upgrade.sh
docs/termux-vendored-sync.md                      上游同步指南
```

### 关键设计
- **环境布局**：真实数据全部位于 `filesDir/env/`；`/data/data/com.termux` 只是 root 建立的符号链接，指向 `env/view` 暴露层（仅含相对链接）。
- **会话入口**：与官方 Termux 一致经 `bin/login` 起 shell，MOTD、`~/.termux/shell`、LD_PRELOAD 探针等官方语义完整；改欢迎语直接编辑 `$PREFIX/etc/motd`
- **HOME 取 canonical 路径**：getcwd 会穿透符号链接，HOME 若用链接路径则提示符 `\w` 无法缩写为 `~`
- **启动器反馈注入为 shell 注释**（` # [launcher] …`）：ANSI 序列走 pty 输入会被 readline 当按键吃掉，不可用于注入
- **targetSdk 28 有意为之**：终端内直通共享存储（`/sdcard`），规避 SAF
- **可以但不建议与官方 Termux 共存**：监听安装/卸载事件，自动在 proot / 符号链接模式间切换

## 许可
- `app/src/main/java/com/termux/**` 与 `app/src/main/cpp/termux.c`：**Apache-2.0**
- 其余第三方组件与 bootstrap 软件包：见 [NOTICE](NOTICE)
