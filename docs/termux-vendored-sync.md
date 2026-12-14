# Vendored Termux 代码同步说明

`app/src/main/java/com/termux/**` 与 `app/src/main/cpp/termux.c` 是从
[termux/termux-app](https://github.com/termux/termux-app) 拷入的源码（GPL-3，
本应用整体构成衍生作品；私有构建无碍，若公开发布须附源码）。

## 当前基线

- **上游分支**: `master`
- **基线 commit**: `29e2f153cbc2434c7a448b16125cd800889ccf15`
- **同步日期**: 2026-12-14
- 注意：最新 *stable tag* 是 `v0.118.3`，但我们的历史快照一直跟随 master，
  且 master 包含 0.118.3 没有的修复（KeyHandler PgUp/PgDn、JNI 字符串释放 bug、
  sixel 图形、输入合并优化、topRow 缓存），因此以 master 为基线。

## 目录映射

| 我们的路径 | 上游路径 |
|---|---|
| `app/src/main/java/com/termux/terminal/` | `terminal-emulator/src/main/java/com/termux/terminal/` |
| `app/src/main/java/com/termux/view/` | `terminal-view/src/main/java/com/termux/view/` |
| `app/src/main/cpp/termux.c` | `terminal-emulator/src/main/jni/termux.c` |
| `app/src/test/java/com/termux/terminal/` | `terminal-emulator/src/test/java/com/termux/terminal/`（19 类 148 用例） |
| `res/drawable/text_select_handle_*.xml`、`res/values/strings.xml` 中 3 条字符串 | `terminal-view/src/main/res/` |

前提：`app/build.gradle.kts` 已设 `testOptions.unitTests.isReturnDefaultValues = true`
（上游模块同款设置，否则 JVM 单测因 `SystemClock`/`Log` 未 mock 全红）。
验证命令：`./gradlew.bat testDebugUnitTest`。

`termux-shared` 与 `app` 模块 **不引入**（依赖过重，且我们自行实现了会话管理）。

## 本地补丁清单（同步后必须重新套用）

所有补丁均以 `LOCAL PATCH` 注释标记，可用
`grep -rn "LOCAL PATCH" app/src/main/java/com/termux` 定位。

### 1. 壁纸透明度（核心特性）

**`view/TerminalRenderer.java`**
- 新增 `public int mBackgroundOpacity = 255;` 字段
- 新增 `withAlpha(color, opacity)` 位运算工具
- `render()` 开头：上游只在 reverse-video 时 `drawColor`；我们改为
  **两个分支都绘制**背景且带 alpha（上游依赖 View 背景绘制，无法半透明）

**`view/TerminalView.java`**
- 新增 `mBackgroundOpacity` 字段 + `setBackgroundOpacity(int)` setter
  （setter 中失效父视图，因为 `isOpaque()` 结果依赖该值）
- `isOpaque()`：上游硬编码 `return true`；我们改为 `mBackgroundOpacity == 255`
  （Compose AndroidView 依据 opaque 决定是否做半透明合成——这是透壁纸的关键）
- `onDraw()`：调用 `mRenderer.render(...)` 前转发
  `mRenderer.mBackgroundOpacity = mBackgroundOpacity;`

### 2. vendored 包名适配

**`view/textselection/TextSelectionCursorController.java`、`TextSelectionHandleView.java`**
- `import com.termux.view.R;` → `import cafe.jiahui.terminallauncher.R;`
  （上游模块自带 R，vendored 后必须指向宿主应用 R）

### 3. 宿主侧接口实现（非补丁，列此备查）

`LauncherTermClient` 实现 `TerminalSessionClient` 全部方法，包括上游 2026-12
新增的 `hasLogLevelDebug()/hasLogLevelVerbose()`（按 `Log.isLoggable` 门控）。

## 同步流程（下次升级时）

```bash
# 1. 下载上游
curl -sL -o termux-master.tar.gz \
  https://github.com/termux/termux-app/archive/refs/heads/master.tar.gz
tar xzf termux-master.tar.gz

# 2. 覆盖（行尾会变为 LF，无碍）
cp -r termux-app-master/terminal-emulator/src/main/java/com/termux/terminal/. \
      app/src/main/java/com/termux/terminal/
cp -r termux-app-master/terminal-view/src/main/java/com/termux/view/. \
      app/src/main/java/com/termux/view/
cp termux-app-master/terminal-emulator/src/main/jni/termux.c \
      app/src/main/cpp/termux.c

# 3. 按上文「本地补丁清单」重新套用（grep LOCAL PATCH 对照，含 R import 适配）
# 4. 检查接口漂移：diff TerminalSessionClient.java / TerminalViewClient.java
#    与本仓库 LauncherTermClient 的实现
# 5. 若上游 terminal-view res 有新增资源，同步到 app res
# 6. 更新本文档的基线 commit 与日期
# 7. ./gradlew.bat assembleDebug && 装机回归：透明度 / ~ 提示符 / 六屏图形 / 长按连发
```

## 已知上游新增能力（本次同步获得）

- **sixel / iTerm 图形渲染**（`TerminalSixel`、`TerminalBitmap`、image/format/tiff）
- `termux.c`：修复 `ReleaseStringUTFChars` 误用 `cmd` 释放 `cmd_cwd` 的 bug
- `TerminalSession`：MSG_NEW_INPUT 合并，高频输出时减少主线程消息风暴
- `TerminalView`：topRow 跨会话/键盘开合缓存
- `KeyHandler`：PgUp/PgDn 修饰键序列、kP/kN 映射修正
- 渲染器：italic / strikethrough 绘制
