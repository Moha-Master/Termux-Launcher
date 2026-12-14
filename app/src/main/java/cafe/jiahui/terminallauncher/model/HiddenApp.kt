package cafe.jiahui.terminallauncher.model

import kotlinx.serialization.Serializable

@Serializable
data class HiddenApp(
    val id: String,
    val label: String,
)
