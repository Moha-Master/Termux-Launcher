package cafe.jiahui.terminallauncher.data

import android.content.Context
import android.util.Log
import cafe.jiahui.terminallauncher.model.TerminalThemePreset
import cafe.jiahui.terminallauncher.model.TerminalThemePreset.Companion.VARIANT_BOTH
import cafe.jiahui.terminallauncher.model.TerminalThemePreset.Companion.VARIANT_DARK
import cafe.jiahui.terminallauncher.model.TerminalThemePreset.Companion.VARIANT_LIGHT
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Loads the read-only preset themes bundled in assets. */
class ThemeRegistry(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    val presets: List<TerminalThemePreset> by lazy {
        try {
            val text = context.assets.open(PRESETS_PATH).bufferedReader().use { it.readText() }
            json.decodeFromString(ListSerializer(TerminalThemePreset.serializer()), text)
        } catch (e: Exception) {
            Log.w(TAG, "failed to load theme presets", e)
            emptyList()
        }
    }

    /** Presets selectable for the given UI mode: light-list shows `light`+`both`,
     *  dark-list shows `dark`+`both`. */
    fun presetsFor(variant: String): List<TerminalThemePreset> = when (variant) {
        VARIANT_LIGHT -> presets.filter { it.variant == VARIANT_LIGHT || it.variant == VARIANT_BOTH }
        VARIANT_DARK -> presets.filter { it.variant == VARIANT_DARK || it.variant == VARIANT_BOTH }
        else -> presets
    }

    fun find(name: String): TerminalThemePreset? = presets.firstOrNull { it.name == name }

    companion object {
        private const val TAG = "ThemeRegistry"
        private const val PRESETS_PATH = "themes/presets.json"
    }
}

/** Maps a font name (stored in a theme) to its bundled asset path. */
object FontCatalog {
    val fonts: List<String> = listOf("UbuntuMono")

    fun assetPath(font: String): String = when (font) {
        "UbuntuMono" -> "fonts/UbuntuMono-R.ttf"
        else -> "fonts/UbuntuMono-R.ttf"
    }
}