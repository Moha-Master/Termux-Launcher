package cafe.jiahui.terminallauncher.model

import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.vector.ImageVector

interface ChipEntry {
    val id: String
    val label: String
    val pinyin: String
    val initials: String
    val icon: Drawable?
    val imageVector: ImageVector? get() = null
}

/** Non-interactive suggestion-bar hint, e.g. the alias-creation workflow. */
data class ChipHint(
    override val id: String,
    override val label: String,
    override val pinyin: String = "",
    override val initials: String = "",
    override val icon: Drawable? = null,
) : ChipEntry
