package dev.orchard.launcher.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Everything about where apps live. App ids are [AppInfo.id]. An app is in exactly one place. */
@Immutable
@Serializable
data class HomeLayout(
    /** The top row. Its apps show their Top Shelf when highlighted. */
    val dock: List<String> = emptyList(),
    val grid: List<GridNode> = emptyList(),
    /** Installed apps the user chose not to see. */
    val hidden: Set<String> = emptySet(),
)

@Immutable
@Serializable
sealed interface GridNode {
    /** Stable identity for animation and focus. */
    val key: String

    @Immutable
    @Serializable
    @SerialName("app")
    data class App(val id: String) : GridNode {
        override val key: String get() = id
    }

    @Immutable
    @Serializable
    @SerialName("folder")
    data class Folder(val folderId: String, val name: String, val apps: List<String>) : GridNode {
        override val key: String get() = "folder:$folderId"
    }
}
