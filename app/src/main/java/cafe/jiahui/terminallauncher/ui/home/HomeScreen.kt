package cafe.jiahui.terminallauncher.ui.home

import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Process
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cafe.jiahui.terminallauncher.App
import cafe.jiahui.terminallauncher.data.FontCatalog
import cafe.jiahui.terminallauncher.data.InstalledAppsRepository
import cafe.jiahui.terminallauncher.model.Action
import cafe.jiahui.terminallauncher.model.AliasDefinition
import cafe.jiahui.terminallauncher.model.AliasItem
import cafe.jiahui.terminallauncher.model.AppItem
import cafe.jiahui.terminallauncher.model.BuiltInAction
import cafe.jiahui.terminallauncher.model.BuiltInActionType
import cafe.jiahui.terminallauncher.model.CommandItem
import cafe.jiahui.terminallauncher.model.ChipEntry
import cafe.jiahui.terminallauncher.model.ChipHint
import cafe.jiahui.terminallauncher.model.HiddenApp
import cafe.jiahui.terminallauncher.model.LaunchableItem
import cafe.jiahui.terminallauncher.model.PinnedItem
import cafe.jiahui.terminallauncher.model.PinnedShortcut
import cafe.jiahui.terminallauncher.model.Settings
import cafe.jiahui.terminallauncher.model.ShortcutAction
import cafe.jiahui.terminallauncher.search.AppSearcher
import cafe.jiahui.terminallauncher.search.PinyinUtil
import cafe.jiahui.terminallauncher.terminal.SuggestionBarView
import com.jakewharton.processphoenix.ProcessPhoenix
import com.termux.view.TerminalView

/** Shell-builtin names our built-in commands must not intercept in terminal mode. */
private val SHELL_RESERVED_COMMANDS = setOf("clear")

private const val TERMINAL_TEXT_SIZE = 42

/** Parsed `alias<connector>name<connector>target` input.
 *
 * `targetQuery == null` means the second connector has not been typed yet.
 * An empty (but non-null) target query means the user has typed the second
 * connector and is now choosing the target from the normal launch list.
 */
internal data class AliasCommandParse(
    val aliasName: String,
    val targetQuery: String?,
)

internal fun parseAliasCommandInput(text: String, connector: String): AliasCommandParse? {
    if (connector.isEmpty()) return null
    val prefix = "alias$connector"
    if (!text.startsWith(prefix)) return null
    val remainder = text.substring(prefix.length)
    val separatorIndex = remainder.indexOf(connector)
    return if (separatorIndex < 0) {
        AliasCommandParse(remainder.trim(), null)
    } else {
        AliasCommandParse(
            remainder.substring(0, separatorIndex).trim(),
            remainder.substring(separatorIndex + connector.length).trim(),
        )
    }
}

@Composable
fun HomeScreen(app: App, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val storage = app.storage

    val repository = remember { InstalledAppsRepository(context) }
    val searcher = remember { AppSearcher() }

    val allApps by repository.apps.collectAsState()
    val pins by storage.pinned.collectAsState()
    val hidden by storage.hidden.collectAsState()
    val usage by storage.usage.collectAsState()
    val userPins by storage.userPins.collectAsState()
    val aliases by storage.aliases.collectAsState()
    val settings by storage.settings.collectAsState()
    val activeTheme by app.activeTheme.collectAsState()

    val monoTypeface = remember(context, activeTheme.font) {
        Typeface.createFromAsset(context.assets, FontCatalog.assetPath(activeTheme.font))
    }

    val termClient = app.obtainTermClient()
    val promptText by termClient.promptText.collectAsState()
    val barEnabled by app.barEnabled.collectAsState()

    val terminalCommands = remember(onOpenSettings) {
        listOf(
            CommandItem(
                id = "cmd:config", label = "config",
                pinyin = PinyinUtil.toPinyin("config"),
                initials = PinyinUtil.toInitials("config"),
                icon = null,
                imageVector = Icons.Default.Settings,
                onExecute = onOpenSettings,
            ),
            CommandItem(
                id = "cmd:restart", label = "restart",
                pinyin = PinyinUtil.toPinyin("restart"),
                initials = PinyinUtil.toInitials("restart"),
                icon = null,
                imageVector = Icons.Default.Settings,
                onExecute = { ProcessPhoenix.triggerRebirth(context) },
            ),
            CommandItem(
                id = "cmd:reload", label = "reload",
                pinyin = PinyinUtil.toPinyin("reload"),
                initials = PinyinUtil.toInitials("reload"),
                icon = null,
                imageVector = Icons.Default.Settings,
                onExecute = {
                    repository.refreshShortcuts()
                    repository.loadApps()
                },
            ),
            CommandItem(
                id = "cmd:bash", label = "bash",
                pinyin = PinyinUtil.toPinyin("bash"),
                initials = PinyinUtil.toInitials("bash"),
                icon = null,
                imageVector = Icons.Default.Settings,
                onExecute = {
                    app.setBarEnabled(false)
                    termClient.echo("bar hidden — type `bar` to bring it back")
                },
            ),
            CommandItem(
                id = "cmd:alias", label = "alias",
                pinyin = PinyinUtil.toPinyin("alias"),
                initials = PinyinUtil.toInitials("alias"),
                icon = null,
                imageVector = Icons.Default.Settings,
                onExecute = {
                    termClient.echo("alias usage: alias.<name>.<target>")
                    termClient.echo("e.g. alias.wx.wechat binds 'wx' as alias for WeChat")
                },
            ),
        ).filter { it.label !in SHELL_RESERVED_COMMANDS }
    }

    DisposableEffect(repository) {
        repository.register()
        onDispose { repository.unregister() }
    }

    fun performLaunch(item: LaunchableItem) {
        when (item) {
            is AppItem -> {
                val intent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                    setClassName(item.packageName, item.activityName)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                }
                context.startActivity(intent)
            }
            is PinnedItem -> {
                val pin = item.pin
                var launched = false
                val sid = pin.shortcutId
                if (sid != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
                    try {
                        val la = context.getSystemService(LauncherApps::class.java)
                        if (la != null) {
                            la.startShortcut(pin.packageName, sid, null, null, Process.myUserHandle())
                            launched = true
                        }
                    } catch (e: Exception) {
                        Log.w("HomeScreen", "startShortcut failed for ${pin.label}", e)
                    }
                }
                if (!launched) {
                    val intent = Intent()
                    pin.action?.let { intent.action = it }
                    pin.data?.let { intent.data = Uri.parse(it) }
                    pin.componentName?.let { intent.setClassName(pin.packageName, it) }
                    pin.targetPackage?.let { intent.setPackage(it) }
                    if (intent.action == null && intent.data == null && intent.component == null) {
                        throw IllegalStateException("shortcut has no launchable target")
                    }
                    intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    context.startActivity(intent)
                }
            }
            is CommandItem -> item.onExecute()
            is AliasItem -> performLaunch(item.target)
        }
    }

    fun launchItem(item: LaunchableItem) {
        termClient.clearInputLine()
        try {
            when (item) {
                is CommandItem -> {
                    termClient.echo("${item.label}: done")
                    item.onExecute()
                    return
                }
                else -> performLaunch(item)
            }
        } catch (e: Exception) {
            termClient.echo("launch failed: ${e.message}")
            return
        }
        storage.recordLaunch(item.id)
        // Attribute the launch to the underlying item as well, so launching
        // through an alias or a pinned shortcut keeps growing the target's
        // frequency instead of scattering counts across id namespaces.
        when (item) {
            is AliasItem -> storage.recordLaunch(item.target.id)
            is PinnedItem -> {
                val pin = item.pin
                val matches = allApps.filter { app ->
                    app.packageName == pin.packageName &&
                        (pin.componentName == null || app.id == "${pin.packageName}/${pin.componentName}")
                }
                // Only attribute when unambiguous: a single app for the package,
                // or an exact component match.
                if (matches.size == 1) storage.recordLaunch(matches[0].id)
            }
            else -> {}
        }
        termClient.echo("launched: ${item.label}")
    }

    /** “别名”动作：把当前查询词绑定为该条目（Enter 路径与芯片路径共用）。 */
    fun aliasBindAction() = BuiltInAction(
        id = "action:alias", label = "Alias",
        pinyin = PinyinUtil.toPinyin("别名"),
        initials = PinyinUtil.toInitials("别名"),
        type = BuiltInActionType.BIND,
    )

    fun getActionsForItem(item: LaunchableItem): List<Action> {
        val actions = mutableListOf<Action>()
        val pinnedNow = storage.userPins.value.contains(item.id)
        actions += BuiltInAction(
            id = "action:pin",
            label = if (pinnedNow) "Unpin" else "Pin",
            pinyin = PinyinUtil.toPinyin("Unpin"),
            initials = PinyinUtil.toInitials("Unpin"),
            type = BuiltInActionType.PIN,
        )
        when (item) {
            is AppItem -> {
                actions += BuiltInAction(
                    id = "action:info", label = "Info",
                    pinyin = PinyinUtil.toPinyin("Info"),
                    initials = PinyinUtil.toInitials("Info"),
                    type = BuiltInActionType.INFO,
                )
                actions += BuiltInAction(
                    id = "action:uninstall", label = "Uninstall",
                    pinyin = PinyinUtil.toPinyin("Uninstall"),
                    initials = PinyinUtil.toInitials("Uninstall"),
                    type = BuiltInActionType.UNINSTALL,
                )
                actions += BuiltInAction(
                    id = "action:hide", label = "Hide",
                    pinyin = PinyinUtil.toPinyin("Hide"),
                    initials = PinyinUtil.toInitials("Hide"),
                    type = BuiltInActionType.HIDE,
                )
                actions += aliasBindAction()
                val sc = repository.getShortcutsForPackage(item.packageName)
                actions += sc
            }
            is PinnedItem -> {
                actions += BuiltInAction(
                    id = "action:remove", label = "Remove",
                    pinyin = PinyinUtil.toPinyin("Remove"),
                    initials = PinyinUtil.toInitials("Remove"),
                    type = BuiltInActionType.REMOVE,
                )
                actions += aliasBindAction()
            }
            is CommandItem -> { /* commands have no action menu */ }
            is AliasItem -> { /* aliases have no action menu in terminal mode */ }
        }
        return actions
    }

    fun executeAction(target: LaunchableItem, action: Action, line: String) {
        try {
            if (action is BuiltInAction) {
                when (action.type) {
                    BuiltInActionType.INFO -> {
                        val app = target as? AppItem ?: return
                        val intent = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.fromParts("package", app.packageName, null)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        context.startActivity(intent)
                        termClient.echo("info: ${app.label}")
                    }
                    BuiltInActionType.UNINSTALL -> {
                        val app = target as? AppItem ?: return
                        val intent = Intent(Intent.ACTION_DELETE).apply {
                            data = Uri.fromParts("package", app.packageName, null)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        context.startActivity(intent)
                        termClient.echo("uninstall: ${app.label}")
                    }
                    BuiltInActionType.HIDE -> {
                        val app = target as? AppItem ?: return
                        storage.setHidden(app.id, app.label, true)
                        termClient.echo("hidden: ${app.label}")
                    }
                    BuiltInActionType.BIND -> {
                        // The query word before the connector becomes the alias name:
                        // e.g. typing "wx.alias" binds "wx" -> the top match.
                        val connector = settings.connector
                        val query = if (connector.isNotEmpty()) {
                            line.substringBefore(connector).trim()
                        } else {
                            line.trim()
                        }
                        if (query.isEmpty() || query == target.label) {
                            termClient.echo("alias needs a search word (e.g. wx$connector${action.label})")
                            return
                        }
                        storage.setAlias(query, target.id)
                        termClient.echo("aliased '$query' -> ${target.label}")
                    }
                    BuiltInActionType.PIN -> {
                        val nowPinned = !storage.userPins.value.contains(target.id)
                        storage.setUserPinned(target.id, nowPinned)
                        termClient.echo(if (nowPinned) "pinned: ${target.label}" else "unpinned: ${target.label}")
                    }
                    BuiltInActionType.REMOVE -> {
                        val pinItem = target as? PinnedItem ?: return
                        storage.removePinned(pinItem.pin.id)
                        val sid = pinItem.pin.shortcutId
                        if (sid != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
                            try {
                                val la = context.getSystemService(LauncherApps::class.java)
                                if (la != null) {
                                    val query = LauncherApps.ShortcutQuery().apply {
                                        setPackage(pinItem.pin.packageName)
                                        setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
                                    }
                                    val current = la.getShortcuts(query, Process.myUserHandle())
                                    val keep = current?.map { it.id }?.filter { it != sid } ?: emptyList()
                                    la.pinShortcuts(pinItem.pin.packageName, keep, Process.myUserHandle())
                                }
                            } catch (e: Exception) {
                                Log.w("HomeScreen", "unpin failed for ${pinItem.label}", e)
                            }
                        }
                        termClient.echo("removed: ${pinItem.label}")
                    }
                    BuiltInActionType.UNBIND -> {
                        val alias = target as? AliasItem ?: return
                        storage.removeAlias(alias.label)
                        termClient.echo("unbound: ${alias.label}")
                    }
                }
            } else if (action is ShortcutAction) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
                    val la = context.getSystemService(LauncherApps::class.java)
                    if (la != null) {
                        la.startShortcut(action.packageName, action.shortcutId, null, null, Process.myUserHandle())
                        termClient.echo("shortcut: ${action.label}")
                    }
                }
            }
        } catch (e: Exception) {
            termClient.echo("action failed: ${e.message}")
        }
    }

    var pinnedEntry by remember { mutableStateOf<ChipEntry?>(null) }

    /**
     * Direct-mode alias accelerator: when the input exactly equals an alias
     * name, resolve deterministically to its bound target (following alias
     * chains). The target is placed at the top of the candidate list, but the
     * normal fuzzy matches still follow — the alias match is only a priority
     * boost, not an exclusive replacement. Returns null in chip mode or when
     * there is no exact match.
     */
    fun directAliasTarget(query: String): LaunchableItem? {
        if (settings.aliasBehavior != Settings.ALIAS_BEHAVIOR_DIRECT) return null
        val name = query.trim()
        if (name.isEmpty()) return null
        val def = aliases.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: return null
        val targetId = resolveAliasTargetId(def.targetId, aliases.associateBy { it.name }) ?: return null
        if (hidden.any { it.id == targetId }) return null
        val items = buildAllItems(allApps, pins, terminalCommands, emptyList())
        return items.firstOrNull { it.id == targetId }
    }

    /** 当前输入对应的候选列表：长按置顶项（若有）提到首位。显示与回车决策共用，保证"显示即拦截"。 */
    fun singleQueryList(query: String): List<LaunchableItem> {
        val includeAliases = settings.aliasBehavior != Settings.ALIAS_BEHAVIOR_DIRECT
        val cands = computeVisible(searcher, allApps, pins, hidden, usage, userPins, query, terminalCommands, aliases, includeAliases)
        val direct = directAliasTarget(query)
        val merged = if (direct != null) {
            // Exact alias match wins priority; fuzzy matches still follow.
            listOf(direct) + cands.filter { it != direct }
        } else {
            cands
        }
        val p = pinnedEntry
        if (p is LaunchableItem && p in merged) {
            return listOf(p) + merged.filter { it != p }
        }
        return merged
    }

    /**
     * Resolves the app part of a `app<connector>action` line to a launchable app.
     * Returns null when the line is not a confident app reference.
     */
    fun appFromLine(line: String): LaunchableItem? {
        val trimmed = line.trim()
        if (trimmed.isBlank()) return null
        val connector = settings.connector
        if (connector.isEmpty() || !trimmed.contains(connector)) return null
        val appPart = trimmed.substringBefore(connector).trim()
        if (appPart.isBlank()) return null
        // Direct-mode alias: an exact alias name is an explicit reference to
        // its target, regardless of fuzzy-match confidence.
        val direct = directAliasTarget(appPart)
        if (direct != null) return direct
        val cands = singleQueryList(appPart)
        val top = cands.firstOrNull() ?: return null
        val sc = AppSearcher.scoreItem(top, appPart, appPart.lowercase())
        if (!AppSearcher.isConfidentLaunch(sc, appPart)) return null
        return if (top is AliasItem) top.target else top
    }

    /**
     * Enter decision. Returns true when the line was consumed by the launcher
     * (the shell must not see it).
     */
    fun handleEnterDecision(line: String): Boolean {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return false
        val connector = settings.connector

        // Built-in alias command: alias.<name>.<target>. The target is whatever
        // the suggestion bar would launch for the final query, including apps,
        // pinned shortcuts, built-in commands and other aliases.
        val aliasCommand = parseAliasCommandInput(trimmed, connector)
        if (aliasCommand != null) {
            val aliasName = aliasCommand.aliasName
            val targetQuery = aliasCommand.targetQuery
            if (aliasName.isEmpty() || targetQuery.isNullOrEmpty()) {
                termClient.echo("alias usage: alias.<name>.<target>")
                return true
            }
            val top = singleQueryList(targetQuery).firstOrNull()
            if (top == null) {
                termClient.echo("alias target not found: $targetQuery")
                return true
            }
            storage.setAlias(aliasName, top.id)
            termClient.echo("aliased '$aliasName' -> ${top.label}")
            return true
        }

        if (connector.isNotEmpty() && trimmed.contains(connector)) {
            val app = appFromLine(line) ?: return false
            if (app is AliasItem || app is CommandItem) return false
            val actionPart = trimmed.substringAfter(connector).trim()
            val action = AppSearcher.searchActions(getActionsForItem(app), actionPart).firstOrNull()
                ?: return false
            executeAction(app, action, trimmed)
            return true
        }
        // "Show is intercept": the Enter decision uses exactly the same ranked
        // candidate list as the suggestion bar. No confidence gate — SuggestionBar
        // wins whenever it has a match, and a plain command falls through otherwise.
        // In direct mode an exact alias name already resolves to its target
        // inside singleQueryList, so Enter launches it from here as well.
        val top = singleQueryList(trimmed).firstOrNull() ?: return false
        launchItem(top)
        return true
    }

    fun handleTerminalEnter(line: String): Boolean {
        val firstWord = line.trim().split(Regex("\\s+")).firstOrNull()?.trim() ?: ""
        // `restart` is a launcher-level command available in both bar modes.
        if (firstWord == "restart") {
            ProcessPhoenix.triggerRebirth(context)
            return true
        }
        // Built-in bar control: `bar` always (re)shows the suggestion bar.
        if (firstWord == "bar") {
            app.setBarEnabled(true)
            pinnedEntry = null
            return true
        }
        if (barEnabled) {
            // Bar command: hide the launcher bar.
            if (firstWord == "bash") {
                app.setBarEnabled(false)
                termClient.echo("bar hidden — type `bar` to bring it back")
                pinnedEntry = null
                return true
            }
            // Whitelisted shell builtins always pass through to the shell.
            if (firstWord.isNotEmpty() && firstWord in settings.passThroughWhitelist) {
                pinnedEntry = null
                return false
            }
            val consumed = handleEnterDecision(line)
            pinnedEntry = null
            return consumed
        }
        pinnedEntry = null
        return false
    }

    termClient.enterHandler = { line -> handleTerminalEnter(line) }

    fun barEntries(text: String): List<ChipEntry> {
        val trimmed = text.trim()
        val includeAliases = settings.aliasBehavior != Settings.ALIAS_BEHAVIOR_DIRECT
        if (trimmed.isEmpty()) {
            return computeVisible(searcher, allApps, pins, hidden, usage, userPins, "", terminalCommands, aliases, includeAliases)
        }
        val connector = settings.connector

        // Built-in alias workflow:
        // alias        -> normal candidate list (includes the `alias` command)
        // alias.       -> "adding alias" hint
        // alias.xx     -> "bind xx to ..." hint
        // alias.xx.    -> normal default launch list
        // alias.xx.yy  -> launch list matched by yy, with the same ranking
        val aliasCommand = parseAliasCommandInput(trimmed, connector)
        if (aliasCommand != null) {
            val aliasName = aliasCommand.aliasName
            val targetQuery = aliasCommand.targetQuery
            return when {
                aliasName.isEmpty() -> listOf(
                    ChipHint(id = "alias-hint:adding", label = "正在添加别名..."),
                )
                targetQuery == null -> listOf(
                    ChipHint(
                        id = "alias-hint:target:$aliasName",
                        label = "将${aliasName}绑定到...",
                    ),
                )
                else -> singleQueryList(targetQuery)
            }
        }

        if (connector.isNotEmpty() && trimmed.contains(connector)) {
            val appPart = trimmed.substringBefore(connector).trim()
            val actionPart = trimmed.substringAfter(connector).trim()
            val app = appFromLine(trimmed) ?: return emptyList()
            if (app is AliasItem || app is CommandItem) return emptyList()
            return AppSearcher.searchActions(getActionsForItem(app), actionPart)
        }

        // singleQueryList already resolves exact direct-mode aliases to their
        // targets and excludes aliases from the fuzzy pool, so no extra filter.
        return singleQueryList(trimmed)
    }

    fun onChipClick(entry: ChipEntry) {
        if (entry is Action) {
            val line = termClient.promptText.value
            val app = appFromLine(line) ?: return
            if (app is AliasItem || app is CommandItem) return
            executeAction(app, entry, line)
            return
        }
        if (entry is LaunchableItem) launchItem(entry)
    }

    val chipEntries = remember(allApps, pins, hidden, usage, userPins, aliases, promptText, terminalCommands, settings) {
        barEntries(promptText)
    }

    val displayEntries = remember(chipEntries, pinnedEntry) {
        val p = pinnedEntry
        if (p != null && p in chipEntries) {
            listOf(p) + chipEntries.filter { it != p }
        } else {
            chipEntries
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(android.graphics.Color.TRANSPARENT))
            .statusBarsPadding()
            .imePadding()
    ) {
        AndroidView(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            factory = { ctx ->
                val view = TerminalView(ctx, null).apply {
                    setTextSize(TERMINAL_TEXT_SIZE)
                    setTypeface(monoTypeface)
                    isFocusableInTouchMode = true
                    isFocusable = true
                    setTerminalViewClient(termClient)
                    attachSession(app.obtainTerminalSession())
                    termClient.view = this
                    // Theme refresh may have run before this view existed.
                    setBackgroundOpacity((app.activeTheme.value.backgroundOpacity * 255).toInt())
                    setOnTouchListener { v, event ->
                        if (event.action == android.view.MotionEvent.ACTION_DOWN) {
                            v.requestFocus()
                            (ctx.getSystemService(Context.INPUT_METHOD_SERVICE)
                                as android.view.inputmethod.InputMethodManager)
                                .showSoftInput(v, 0)
                        }
                        false
                    }
                }
                android.util.Log.i("HomeScreen", "terminal view created")
                view
            },
            update = { v ->
                // Font choice changes without recreating the view (factory runs once).
                v.setTypeface(monoTypeface)
                // Self-heal the client's view reference. The Compose AndroidView
                // release ordering can transiently leave it null or stale, which
                // freezes terminal rendering (onTextChanged -> view?.onScreenUpdated()
                // becomes a no-op) and makes isTerminalViewSelected() lie to the IME.
                termClient.view = v
            },
            onRelease = { released ->
                // Only drop the reference if it still points at this view, so a
                // late release from a previous view can't clear the current one.
                if (termClient.view === released) termClient.view = null
                android.util.Log.i("HomeScreen", "terminal view released")
            },
        )
        if (barEnabled) {
            // Rebuild the bar whenever the active theme changes (palette colors and
            // font are constructor args of SuggestionBarView).
            key(activeTheme) {
                AndroidView(
                    factory = { ctx ->
                        SuggestionBarView(
                            ctx,
                            TERMINAL_TEXT_SIZE,
                            monoTypeface,
                            chipTextColor = themeColor(activeTheme.palette.foreground, android.graphics.Color.WHITE),
                            firstChipColor = themeColor(activeTheme.palette.green, 0xFF00796B.toInt()),
                            defaultChipColor = themeColor(activeTheme.palette.brightBlack, 0xFF424242.toInt()),
                            onChipClick = { entry ->
                                if (entry is Action) {
                                    val line = termClient.promptText.value
                                    val app = appFromLine(line)
                                    if (app != null && app !is AliasItem && app !is CommandItem) {
                                        executeAction(app, entry, line)
                                    }
                                } else if (entry is LaunchableItem) {
                                    launchItem(entry)
                                }
                            },
                            onLongPress = { entry ->
                                pinnedEntry = entry
                            },
                        )
                    },
                    update = { it.setChips(displayEntries) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        ExtraKeysRow(
            client = termClient,
            typeface = monoTypeface,
        )
    }
}

private val pinnedIconCache = HashMap<String, android.graphics.drawable.Drawable?>()

/** Parses a palette hex color (#RRGGBB) with a fallback for malformed presets. */
private fun themeColor(hex: String, fallback: Int): Int = try {
    android.graphics.Color.parseColor(hex)
} catch (e: Exception) {
    fallback
}

private fun decodePinnedIcon(path: String): android.graphics.drawable.Drawable? =
    pinnedIconCache.getOrPut(path) {
        try {
            android.graphics.BitmapFactory.decodeFile(path)?.let { bmp ->
                android.graphics.drawable.BitmapDrawable(android.content.res.Resources.getSystem(), bmp)
            }
        } catch (e: Exception) {
            Log.w("HomeScreen", "decodePinnedIcon failed for $path", e)
            null
        }
    }

/**
 * Follows alias chains to a concrete target id. Returns null on cycles or
 * dangling references. Concrete ids (apps, pins, commands) are returned as-is.
 */
internal fun resolveAliasTargetId(
    startId: String,
    aliasesByName: Map<String, AliasDefinition>,
): String? {
    var cur = startId
    val seen = mutableSetOf<String>()
    while (cur.startsWith("alias:")) {
        if (!seen.add(cur)) return null
        cur = aliasesByName[cur.removePrefix("alias:")]?.targetId ?: return null
    }
    return cur
}

private fun buildAllItems(
    apps: List<AppItem>,
    pinned: List<PinnedShortcut>,
    commands: List<CommandItem>,
    aliases: List<AliasDefinition>,
): List<LaunchableItem> {
    val base = commands + pinned.map { pin ->
        PinnedItem(
            id = "pin:${pin.id}",
            label = pin.label,
            pinyin = PinyinUtil.toPinyin(pin.label),
            initials = PinyinUtil.toInitials(pin.label),
            icon = pin.iconPath?.let(::decodePinnedIcon),
            pin = pin,
        )
    } + apps
    val byId = base.associateBy { it.id }
    val byName = aliases.associateBy { it.name }
    val aliasItems = aliases.mapNotNull { def ->
        val targetId = resolveAliasTargetId(def.targetId, byName) ?: return@mapNotNull null
        val target = byId[targetId] ?: return@mapNotNull null
        AliasItem(
            id = "alias:${def.name}",
            label = def.name,
            pinyin = PinyinUtil.toPinyin(def.name),
            initials = PinyinUtil.toInitials(def.name),
            icon = target.icon,
            imageVector = target.imageVector,
            definition = def,
            target = target,
        )
    }
    return base + aliasItems
}

private fun computeVisible(
    searcher: AppSearcher,
    apps: List<AppItem>,
    pins: List<PinnedShortcut>,
    hidden: List<HiddenApp>,
    usage: Map<String, Long>,
    userPins: List<String>,
    query: String,
    commands: List<CommandItem>,
    aliases: List<AliasDefinition>,
    includeAliases: Boolean = true,
): List<LaunchableItem> {
    val hiddenIds = hidden.mapTo(HashSet()) { it.id }
    val poolAliases = if (includeAliases) aliases else emptyList()
    val all = buildAllItems(apps, pins, commands, poolAliases).filter { it.id !in hiddenIds }
    if (query.isBlank()) {
        val pinSet = userPins.toHashSet()
        val pinnedTop = all.filter { it.id in pinSet }
        val rest = all.filter { it.id !in pinSet }
        return pinnedTop + AppSearcher.rankByFrequency(rest) { id -> usage[id] ?: 0L }
    }
    return searcher.search(all, query) { id -> usage[id] ?: 0L }
}
