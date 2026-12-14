package cafe.jiahui.terminallauncher.model

import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.serialization.Serializable

sealed interface LaunchableItem : ChipEntry

data class AppItem(
    override val id: String,
    override val label: String,
    override val pinyin: String,
    override val initials: String,
    override val icon: Drawable?,
    val packageName: String,
    val activityName: String,
) : LaunchableItem

@Serializable
data class PinnedShortcut(
    val id: String,
    val label: String,
    val packageName: String,
    val action: String? = null,
    val data: String? = null,
    val componentName: String? = null,
    val targetPackage: String? = null,
    val isPwa: Boolean = false,
    val iconPath: String? = null,
    val shortcutId: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
)

data class PinnedItem(
    override val id: String,
    override val label: String,
    override val pinyin: String,
    override val initials: String,
    override val icon: Drawable?,
    val pin: PinnedShortcut,
) : LaunchableItem

data class CommandItem(
    override val id: String,
    override val label: String,
    override val pinyin: String,
    override val initials: String,
    override val icon: Drawable?,
    override val imageVector: ImageVector?,
    val onExecute: () -> Unit,
) : LaunchableItem

@Serializable
data class AliasDefinition(
    val name: String,
    val targetId: String,
)

data class AliasItem(
    override val id: String,
    override val label: String,
    override val pinyin: String,
    override val initials: String,
    override val icon: Drawable?,
    override val imageVector: ImageVector?,
    val definition: AliasDefinition,
    val target: LaunchableItem,
) : LaunchableItem
