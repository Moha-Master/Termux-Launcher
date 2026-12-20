package cafe.jiahui.terminallauncher.model

import kotlinx.serialization.Serializable

@Serializable
data class Settings(
    val theme: String = THEME_SYSTEM,
    val lightTheme: ActiveTheme = ActiveTheme(),
    val darkTheme: ActiveTheme = ActiveTheme(),
    val connector: String = DEFAULT_CONNECTOR,
    val passThroughWhitelist: List<String> = DEFAULT_PASS_THROUGH,
    /** Chosen environment run mode; "" = setup wizard not completed yet. */
    val envMode: String = ENV_MODE_UNSPECIFIED,
    /** User opted to keep using the system shell instead of the bundled env. */
    val useSystemShell: Boolean = false,
    /** Alias behavior: "chip" shows suggestion chips, "direct" launches immediately. */
    val aliasBehavior: String = ALIAS_BEHAVIOR_CHIP,
) {
    companion object {
        const val THEME_SYSTEM = "system"
        const val THEME_LIGHT = "light"
        const val THEME_DARK = "dark"
        const val DEFAULT_CONNECTOR = "."
        val DEFAULT_PASS_THROUGH = listOf("clear")
        const val ENV_MODE_UNSPECIFIED = ""
        const val ENV_MODE_PROOT = "PROOT"
        const val ENV_MODE_SYMLINK = "SYMLINK"
        const val ALIAS_BEHAVIOR_CHIP = "chip"
        const val ALIAS_BEHAVIOR_DIRECT = "direct"
    }
}
