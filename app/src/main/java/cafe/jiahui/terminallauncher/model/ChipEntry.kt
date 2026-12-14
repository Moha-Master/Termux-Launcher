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
