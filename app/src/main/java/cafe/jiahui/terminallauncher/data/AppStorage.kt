package cafe.jiahui.terminallauncher.data

import android.content.Context
import android.util.Log
import cafe.jiahui.terminallauncher.model.AliasDefinition
import cafe.jiahui.terminallauncher.model.HiddenApp
import cafe.jiahui.terminallauncher.model.PinnedShortcut
import cafe.jiahui.terminallauncher.model.Settings
import cafe.jiahui.terminallauncher.model.TerminalThemePreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File

class AppStorage(context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    private val baseDir: File = context.getExternalFilesDir(null) ?: context.filesDir

    private val settingsFile = File(baseDir, "settings.json")
    private val _settings = MutableStateFlow(
        readJson(settingsFile) { json.decodeFromString(Settings.serializer(), it) } ?: Settings()
    )
    val settings: StateFlow<Settings> = _settings

    fun updateSettings(transform: (Settings) -> Settings) {
        val next = transform(_settings.value)
        if (next == _settings.value) return
        writeJson(settingsFile) { json.encodeToString(Settings.serializer(), next) }
        _settings.value = next
    }

    /** Selects a read-only preset: `light`/`dark` overwrite that slot only, `both`
     *  overwrites both slots so a universal theme stays in sync. */
    fun selectThemePreset(preset: TerminalThemePreset) {
        val active = preset.toActive()
        updateSettings { s ->
            when (preset.variant) {
                TerminalThemePreset.VARIANT_LIGHT -> s.copy(lightTheme = active)
                TerminalThemePreset.VARIANT_DARK -> s.copy(darkTheme = active)
                else -> s.copy(lightTheme = active, darkTheme = active)
            }
        }
    }

    /** Manual tweak of the background opacity for one slot (light or dark). */
    fun setThemeOpacity(light: Boolean, opacity: Float) {
        updateSettings { s ->
            if (light) s.copy(lightTheme = s.lightTheme.copy(backgroundOpacity = opacity))
            else s.copy(darkTheme = s.darkTheme.copy(backgroundOpacity = opacity))
        }
    }

    /** Manual tweak of the font, applied to both slots. */
    fun setThemeFont(font: String) {
        updateSettings { s ->
            s.copy(
                lightTheme = s.lightTheme.copy(font = font),
                darkTheme = s.darkTheme.copy(font = font),
            )
        }
    }

    private val hiddenFile = File(baseDir, "hidden.json")
    private val _hidden = MutableStateFlow(
        readJson(hiddenFile) { json.decodeFromString(ListSerializer(HiddenApp.serializer()), it) }
            ?: emptyList()
    )
    val hidden: StateFlow<List<HiddenApp>> = _hidden

    fun setHidden(id: String, label: String, hide: Boolean) {
        val current = _hidden.value
        val next = if (hide) current + HiddenApp(id, label) else current.filter { it.id != id }
        if (next == current) return
        writeJson(hiddenFile) { json.encodeToString(ListSerializer(HiddenApp.serializer()), next) }
        _hidden.value = next
    }

    private val pinnedFile = File(baseDir, "pinned.json")
    private val _pinned = MutableStateFlow(
        readJson(pinnedFile) { json.decodeFromString(ListSerializer(PinnedShortcut.serializer()), it) }
            ?: emptyList()
    )
    val pinned: StateFlow<List<PinnedShortcut>> = _pinned

    fun addPinned(shortcut: PinnedShortcut) {
        if (_pinned.value.any { it.id == shortcut.id }) return
        val next = _pinned.value + shortcut
        writeJson(pinnedFile) { json.encodeToString(ListSerializer(PinnedShortcut.serializer()), next) }
        _pinned.value = next
    }

    fun savePinnedIcon(bitmap: android.graphics.Bitmap): String? {
        return try {
            val dir = File(baseDir, "pin_icons").apply { mkdirs() }
            val file = File(dir, "pin_${System.currentTimeMillis()}.png")
            file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            file.absolutePath
        } catch (e: Exception) {
            Log.w(TAG, "savePinnedIcon failed", e)
            null
        }
    }

    fun removePinned(id: String) {
        val current = _pinned.value
        val next = current.filter { it.id != id }
        if (next == current) return
        writeJson(pinnedFile) { json.encodeToString(ListSerializer(PinnedShortcut.serializer()), next) }
        _pinned.value = next
    }

    private val usageFile = File(baseDir, "usage.json")
    private val _usage = MutableStateFlow(
        readJson(usageFile) {
            json.decodeFromString(MapSerializer(String.serializer(), Long.serializer()), it)
        } ?: emptyMap()
    )
    val usage: StateFlow<Map<String, Long>> = _usage

    fun recordLaunch(id: String) {
        val next = _usage.value.toMutableMap().apply { this[id] = (this[id] ?: 0L) + 1L }
        writeJson(usageFile) {
            json.encodeToString(MapSerializer(String.serializer(), Long.serializer()), next)
        }
        _usage.value = next
        Log.d("FreqDebug", "recordLaunch $id -> ${next[id]}")
    }

    private val userPinsFile = File(baseDir, "user_pins.json")
    private val _userPins = MutableStateFlow(
        readJson(userPinsFile) { json.decodeFromString(ListSerializer(String.serializer()), it) }
            ?: emptyList()
    )
    val userPins: StateFlow<List<String>> = _userPins

    fun setUserPinned(id: String, pinned: Boolean) {
        val current = _userPins.value
        val next = if (pinned) current + id else current.filter { it != id }
        if (next == current) return
        writeJson(userPinsFile) {
            json.encodeToString(ListSerializer(String.serializer()), next)
        }
        _userPins.value = next
    }

    private val aliasFile = File(baseDir, "aliases.json")
    private val _aliases = MutableStateFlow(
        readJson(aliasFile) { json.decodeFromString(ListSerializer(AliasDefinition.serializer()), it) }
            ?: emptyList()
    )
    val aliases: StateFlow<List<AliasDefinition>> = _aliases

    fun setAlias(name: String, targetId: String) {
        val current = _aliases.value
        val next = current.filter { it.name != name } + AliasDefinition(name, targetId)
        writeJson(aliasFile) { json.encodeToString(ListSerializer(AliasDefinition.serializer()), next) }
        _aliases.value = next
    }

    fun removeAlias(name: String) {
        val current = _aliases.value
        val next = current.filter { it.name != name }
        if (next == current) return
        writeJson(aliasFile) { json.encodeToString(ListSerializer(AliasDefinition.serializer()), next) }
        _aliases.value = next
    }

    private inline fun <T> readJson(file: File, parse: (String) -> T): T? = try {
        if (file.exists()) parse(file.readText()) else null
    } catch (e: Exception) {
        Log.w(TAG, "failed to read ${file.name}, falling back to default", e)
        null
    }

    private inline fun writeJson(file: File, render: () -> String) {
        try {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(render())
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "failed to write ${file.name}", e)
        }
    }

    companion object {
        private const val TAG = "AppStorage"
    }
}
