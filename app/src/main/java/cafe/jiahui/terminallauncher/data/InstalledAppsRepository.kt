package cafe.jiahui.terminallauncher.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.util.Log
import android.util.Xml
import cafe.jiahui.terminallauncher.model.AppItem
import cafe.jiahui.terminallauncher.model.ShortcutAction
import cafe.jiahui.terminallauncher.search.PinyinUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.xmlpull.v1.XmlPullParser

class InstalledAppsRepository(private val context: Context) {

    private val _apps = MutableStateFlow<List<AppItem>>(emptyList())
    val apps: StateFlow<List<AppItem>> = _apps

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_PACKAGE_ADDED,
                Intent.ACTION_PACKAGE_REMOVED,
                Intent.ACTION_PACKAGE_CHANGED -> {
                    shortcutsCache.clear()
                    loadApps()
                }
            }
        }
    }

    fun loadApps() {
        val pm = context.packageManager
        val packages = pm.getInstalledPackages(0)
        val appList = packages.mapNotNull { pkg ->
            val appInfo = pkg.applicationInfo ?: return@mapNotNull null
            val launchIntent = pm.getLaunchIntentForPackage(pkg.packageName) ?: return@mapNotNull null
            val component = launchIntent.component ?: return@mapNotNull null

            val label = appInfo.loadLabel(pm).toString()
            AppItem(
                id = "${pkg.packageName}/${component.className}",
                label = label,
                pinyin = PinyinUtil.toPinyin(label),
                initials = PinyinUtil.toInitials(label),
                icon = appInfo.loadIcon(pm),
                packageName = pkg.packageName,
                activityName = component.className,
            )
        }
        _apps.value = appList
    }

    fun register() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        context.registerReceiver(packageReceiver, filter)
        loadApps()
    }

    fun unregister() {
        context.unregisterReceiver(packageReceiver)
    }

    private val shortcutsCache = HashMap<String, List<ShortcutAction>>()

    var lastQueryDebug: String = ""
        private set

    fun getShortcutsForPackage(packageName: String): List<ShortcutAction> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) {
            lastQueryDebug = "sdk<25"
            return emptyList()
        }
        shortcutsCache[packageName]?.let {
            lastQueryDebug = "cached(${it.size})"
            return it
        }
        val result = queryShortcuts(packageName)
        if (result.isNotEmpty()) shortcutsCache[packageName] = result
        return result
    }

    fun refreshShortcuts() {
        shortcutsCache.clear()
    }

    private fun queryShortcuts(packageName: String): List<ShortcutAction> {
        // Layer 1: LauncherApps API
        try {
            val la = context.getSystemService(LauncherApps::class.java) ?: run {
                lastQueryDebug = "no LauncherApps"
                return emptyList()
            }
            val flags = LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED or
                    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                        LauncherApps.ShortcutQuery.FLAG_MATCH_CACHED else 0)
            val query = LauncherApps.ShortcutQuery().apply {
                setPackage(packageName)
                setQueryFlags(flags)
            }
            val densityDpi = context.resources.displayMetrics.densityDpi
            val raw = try {
                la.getShortcuts(query, Process.myUserHandle())
            } catch (e: SecurityException) {
                lastQueryDebug = "secEx"
                null
            }
            if (raw != null) lastQueryDebug = "launcherApps=${raw.size}"
            val result = raw
                ?.filter { it.isEnabled }
                ?.mapNotNull { si ->
                    val label = si.shortLabel?.toString()
                        ?: si.longLabel?.toString()
                        ?: return@mapNotNull null
                    ShortcutAction(
                        id = "shortcut:$packageName/${si.id}",
                        label = label,
                        pinyin = PinyinUtil.toPinyin(label),
                        initials = PinyinUtil.toInitials(label),
                        icon = try {
                            la.getShortcutIconDrawable(si, densityDpi)
                        } catch (e: Exception) {
                            null
                        },
                        packageName = packageName,
                        shortcutId = si.id,
                    )
                } ?: emptyList()
            if (result.isNotEmpty()) return result
        } catch (e: Exception) {
            lastQueryDebug = "launcherApps error: ${e.javaClass.simpleName}"
        }

        // Layer 2: Parse APK metadata for static shortcuts
        val fallback = parseStaticShortcuts(packageName)
        if (fallback.isNotEmpty()) {
            lastQueryDebug = "${lastQueryDebug}+apk=${fallback.size}"
            return fallback
        }
        if (lastQueryDebug.isBlank()) lastQueryDebug = "empty"
        return emptyList()
    }

    private fun parseStaticShortcuts(packageName: String): List<ShortcutAction> {
        return try {
            val pm = context.packageManager
            val launchIntent = pm.getLaunchIntentForPackage(packageName)
                ?: return emptyList()
            val componentName = launchIntent.component ?: return emptyList()
            val activityInfo = pm.getActivityInfo(componentName, PackageManager.GET_META_DATA)

            val resId = activityInfo.metaData?.getInt("android.app.shortcuts", 0)
                ?: pm.getApplicationInfo(packageName, PackageManager.GET_META_DATA)
                    .metaData?.getInt("android.app.shortcuts", 0)
                ?: return emptyList()
            if (resId == 0) return emptyList()

            // Use createPackageContext for correct resource loading
            val pkgContext = context.createPackageContext(packageName, 0)
            val parser = pkgContext.resources.getXml(resId)
            val shortcuts = mutableListOf<ShortcutAction>()
            val ANDROID_NS = "http://schemas.android.com/apk/res/android"

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                if (eventType == XmlPullParser.START_TAG && parser.name == "shortcut") {
                    val enabled = parser.getAttributeValue(ANDROID_NS, "enabled")
                    if (enabled == "false") {
                        eventType = parser.next()
                        continue
                    }

                    val id = parser.getAttributeValue(ANDROID_NS, "shortcutId")
                        ?: parser.getAttributeValue(null, "shortcutId")
                        ?: continue

                    val label = readAttr(parser, "shortcutShortLabel")
                        ?: readAttr(parser, "shortcutLongLabel")
                        ?: continue

                    val iconRes = parser.getAttributeResourceValue(ANDROID_NS, "icon", 0)
                    val icon = if (iconRes != 0) {
                        try { pkgContext.getDrawable(iconRes) } catch (e: Exception) { null }
                    } else null

                    // Parse intent
                    var intentAction: String? = null
                    var intentClass: String? = null
                    var intentPkg: String? = null
                    var intentData: String? = null
                    var inIntent = false
                    var depth = parser.depth
                    while (parser.next() != XmlPullParser.END_DOCUMENT) {
                        if (parser.eventType == XmlPullParser.START_TAG && parser.name == "intent") {
                            inIntent = true
                            intentAction = parser.getAttributeValue(ANDROID_NS, "action")
                            intentClass = parser.getAttributeValue(ANDROID_NS, "targetClass")
                            intentPkg = parser.getAttributeValue(ANDROID_NS, "targetPackage")
                            intentData = parser.getAttributeValue(ANDROID_NS, "data")
                        }
                        if (parser.eventType == XmlPullParser.END_TAG && parser.depth <= depth) break
                    }

                    shortcuts += ShortcutAction(
                        id = "shortcut:$packageName/$id",
                        label = label,
                        pinyin = PinyinUtil.toPinyin(label),
                        initials = PinyinUtil.toInitials(label),
                        icon = icon,
                        packageName = intentPkg ?: packageName,
                        shortcutId = id,
                    )
                }
                eventType = parser.next()
            }
            shortcuts
        } catch (e: Exception) {
            Log.w("InstalledAppsRepo", "parseStaticShortcuts failed for $packageName", e)
            emptyList()
        }
    }

    private fun readAttr(parser: android.content.res.XmlResourceParser, name: String): String? {
        val ANDROID_NS = "http://schemas.android.com/apk/res/android"
        val resId = parser.getAttributeResourceValue(ANDROID_NS, name, 0)
        return if (resId != 0) {
            try { context.resources.getString(resId) } catch (e: Exception) { null }
        } else {
            parser.getAttributeValue(ANDROID_NS, name)
        }
    }
}
