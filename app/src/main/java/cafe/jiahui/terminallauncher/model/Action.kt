package cafe.jiahui.terminallauncher.model

import android.graphics.drawable.Drawable

sealed interface Action : ChipEntry

data class BuiltInAction(
    override val id: String,
    override val label: String,
    override val pinyin: String,
    override val initials: String,
    val type: BuiltInActionType,
) : Action {
    override val icon: Drawable? = null
}

enum class BuiltInActionType { INFO, UNINSTALL, HIDE, PIN, REMOVE, BIND, UNBIND }

data class ShortcutAction(
    override val id: String,
    override val label: String,
    override val pinyin: String,
    override val initials: String,
    override val icon: Drawable?,
    val packageName: String,
    val shortcutId: String,
) : Action
