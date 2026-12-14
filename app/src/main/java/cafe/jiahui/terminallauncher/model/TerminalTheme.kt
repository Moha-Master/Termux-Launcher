package cafe.jiahui.terminallauncher.model

import java.util.Properties
import kotlinx.serialization.Serializable

/**
 * Terminal color palette in the Windows-Terminal flat JSON convention (`purple`
 * / `brightPurple` / `cursorColor` / `selectionBackground`). This is the closest
 * thing to a universal interchange format for terminal color schemes and lets us
 * reuse existing theme resources verbatim.
 */
@Serializable
data class TerminalPalette(
    val foreground: String = "#ffffff",
    val background: String = "#000000",
    val cursorColor: String = "#ffffff",
    val selectionBackground: String = "#ffffff", // reserved: Termux renderer has no selection color
    val black: String = "#000000",
    val red: String = "#cd0000",
    val green: String = "#00cd00",
    val yellow: String = "#cdcd00",
    val blue: String = "#6495ed",
    val purple: String = "#cd00cd",
    val cyan: String = "#00cdcd",
    val white: String = "#e5e5e5",
    val brightBlack: String = "#7f7f7f",
    val brightRed: String = "#ff0000",
    val brightGreen: String = "#00ff00",
    val brightYellow: String = "#ffff00",
    val brightBlue: String = "#5c5cff",
    val brightPurple: String = "#ff00ff",
    val brightCyan: String = "#00ffff",
    val brightWhite: String = "#ffffff",
) {
    /** Maps to the Termux {TerminalColorScheme} properties: `foreground`, `background`,
     *  `cursor` and `color0`..`color15`. `selectionBackground` is intentionally omitted
     *  (the renderer rejects unknown keys). */
    fun toProperties(): Properties = Properties().apply {
        setProperty("foreground", foreground)
        setProperty("background", background)
        setProperty("cursor", cursorColor)
        setProperty("color0", black)
        setProperty("color1", red)
        setProperty("color2", green)
        setProperty("color3", yellow)
        setProperty("color4", blue)
        setProperty("color5", purple)
        setProperty("color6", cyan)
        setProperty("color7", white)
        setProperty("color8", brightBlack)
        setProperty("color9", brightRed)
        setProperty("color10", brightGreen)
        setProperty("color11", brightYellow)
        setProperty("color12", brightBlue)
        setProperty("color13", brightPurple)
        setProperty("color14", brightCyan)
        setProperty("color15", brightWhite)
    }

    companion object {
        /** Classic Ubuntu terminal palette (GNOME Terminal default). */
        val UBUNTU = TerminalPalette(
            foreground = "#FFFFFF",
            background = "#300A24",
            cursorColor = "#FFFFFF",
            selectionBackground = "#FFFFFF",
            black = "#171421",
            red = "#C21A23",
            green = "#26A269",
            yellow = "#A2734C",
            blue = "#0037DA",
            purple = "#881798",
            cyan = "#3A96DD",
            white = "#CCCCCC",
            brightBlack = "#767676",
            brightRed = "#C01C28",
            brightGreen = "#26A269",
            brightYellow = "#A2734C",
            brightBlue = "#08458F",
            brightPurple = "#A347BA",
            brightCyan = "#2C9FB3",
            brightWhite = "#F2F2F2",
        )
    }
}

/** The effectively-applied theme. This is the writable copy users tweak; presets
 *  only overwrite its fields when selected, leaving preset definitions untouched. */
@Serializable
data class ActiveTheme(
    val font: String = "UbuntuMono",
    val backgroundOpacity: Float = 1f, // 0 = wallpaper, 1 = solid
    val palette: TerminalPalette = TerminalPalette.UBUNTU,
)

/** Read-only preset bundled in assets. `variant` decides which dropdown it appears in. */
@Serializable
data class TerminalThemePreset(
    val name: String,
    val variant: String = VARIANT_BOTH, // light | dark | both
    val font: String = "UbuntuMono",
    val backgroundOpacity: Float = 1f,
    val palette: TerminalPalette,
) {
    fun toActive(): ActiveTheme = ActiveTheme(font, backgroundOpacity, palette)

    companion object {
        const val VARIANT_LIGHT = "light"
        const val VARIANT_DARK = "dark"
        const val VARIANT_BOTH = "both"
    }
}