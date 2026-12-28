package dev.orchard.launcher.model

import dev.orchard.launcher.model.GridNode.App
import dev.orchard.launcher.model.GridNode.Folder

/** Pure edits to a [HomeLayout]. Each returns the same instance when nothing changes. */

fun HomeLayout.isInDock(id: String): Boolean = id in dock

fun HomeLayout.folderOf(id: String): Folder? = grid.firstNotNullOfOrNull { node -> (node as? Folder)?.takeIf { id in it.apps } }

fun HomeLayout.folder(folderId: String): Folder? = grid.firstNotNullOfOrNull { node -> (node as? Folder)?.takeIf { it.folderId == folderId } }

/** [edited], or this very instance if the edit came to nothing. */
private fun HomeLayout.changedTo(edited: HomeLayout): HomeLayout = if (edited == this) this else edited

private fun HomeLayout.detach(id: String): HomeLayout = copy(
    dock = dock - id,
    grid = grid.mapNotNull { node ->
        when (node) {
            is App -> node.takeIf { it.id != id }
            is Folder -> if (id !in node.apps) node else node.copy(apps = node.apps - id).takeIf { it.apps.isNotEmpty() }
        }
    },
    hidden = hidden - id,
)

/** Puts [id] in the Dock at [index]. When the Dock is full its last app drops to the front of the grid, as on tvOS. */
fun HomeLayout.placeInDock(id: String, index: Int, capacity: Int): HomeLayout {
    val without = detach(id)
    // Past the end of a full Dock means its last place; otherwise the app itself would be the one to drop out.
    val dock = without.dock.toMutableList().apply { add(index.coerceIn(0, minOf(size, capacity - 1)), id) }
    return changedTo(without.copy(dock = dock.take(capacity), grid = dock.drop(capacity).map(::App) + without.grid))
}

/** Puts [id] in the grid at [index], taking it out of the Dock, a folder or hiding if needed. */
fun HomeLayout.placeInGrid(id: String, index: Int): HomeLayout {
    val without = detach(id)
    return changedTo(without.copy(grid = without.grid.toMutableList().apply { add(index.coerceIn(0, size), App(id)) }))
}

/** Moves the node with [key] (an app or a whole folder) within the grid. */
fun HomeLayout.moveNode(key: String, index: Int): HomeLayout {
    val from = grid.indexOfFirst { it.key == key }
    val to = index.coerceIn(0, grid.lastIndex.coerceAtLeast(0))
    if (from < 0 || from == to) return this
    return copy(grid = grid.toMutableList().apply { add(to, removeAt(from)) })
}

/** Creates a folder where [targetId] sits, holding it and [id]. */
fun HomeLayout.createFolder(folderId: String, name: String, targetId: String, id: String): HomeLayout {
    if (targetId == id) return this
    val without = detach(id)
    if (without.grid.none { it is App && it.id == targetId }) return this
    return without.copy(grid = without.grid.map { if (it is App && it.id == targetId) Folder(folderId, name, listOf(targetId, id)) else it })
}

/** "Move to > New Folder": [id] alone in a folder, in the place it had (or the end of the grid). */
fun HomeLayout.wrapInFolder(folderId: String, name: String, id: String): HomeLayout {
    val index = grid.indexOfFirst { it is App && it.id == id }
    val without = detach(id)
    val folder = Folder(folderId, name, listOf(id))
    return without.copy(grid = without.grid.toMutableList().apply { add(if (index < 0) size else index.coerceAtMost(size), folder) })
}

fun HomeLayout.addToFolder(folderId: String, id: String, index: Int = Int.MAX_VALUE): HomeLayout {
    if (folder(folderId) == null) return this
    val without = detach(id)
    // Detaching the folder's only app would have removed the folder itself.
    if (without.folder(folderId) == null) return this
    return changedTo(without.copy(grid = without.grid.map { node ->
        if (node is Folder && node.folderId == folderId) {
            node.copy(apps = node.apps.toMutableList().apply { add(index.coerceIn(0, size), id) })
        } else node
    }))
}

fun HomeLayout.renameFolder(folderId: String, name: String): HomeLayout =
    changedTo(copy(grid = grid.map { if (it is Folder && it.folderId == folderId) it.copy(name = name) else it }))

/** "Move to > Home Screen": takes [id] out of its folder and puts it right after it. */
fun HomeLayout.moveOutOfFolder(id: String): HomeLayout {
    val folder = folderOf(id) ?: return this
    val at = grid.indexOfFirst { it.key == folder.key }
    return placeInGrid(id, if (folder.apps.size == 1) at else at + 1)
}

fun HomeLayout.hide(id: String): HomeLayout = if (id in hidden) this else detach(id).let { it.copy(hidden = it.hidden + id) }

fun HomeLayout.unhide(id: String): HomeLayout = if (id !in hidden) this else placeInGrid(id, grid.size)

/** Drops apps that are gone, appends new ones to the end of the grid and keeps the Dock within [dockCapacity]. */
fun HomeLayout.reconcile(installed: List<String>, dockCapacity: Int): HomeLayout {
    val present = installed.toHashSet()
    val seen = HashSet<String>()
    fun keep(id: String) = id in present && seen.add(id)

    val keptDock = dock.filter(::keep)
    val overflow = keptDock.drop(dockCapacity).map(::App)
    val keptGrid = grid.mapNotNull { node ->
        when (node) {
            is App -> node.takeIf { keep(it.id) }
            is Folder -> node.copy(apps = node.apps.filter(::keep)).takeIf { it.apps.isNotEmpty() }
        }
    }
    val keptHidden = hidden.filterTo(LinkedHashSet(), ::keep)
    val added = installed.filter(::keep).map(::App)
    return changedTo(HomeLayout(keptDock.take(dockCapacity), overflow + keptGrid + added, keptHidden))
}

/** Every app this layout has a place for. */
val HomeLayout.ids: Set<String>
    get() = LinkedHashSet(dock).apply {
        grid.forEach { if (it is Folder) addAll(it.apps) else add(it.key) }
        addAll(hidden)
    }

/** Appends apps this layout does not know yet, without dropping the ones that are missing. */
fun HomeLayout.withNew(installed: List<String>): HomeLayout {
    val known = ids
    val added = installed.distinct().filter { it !in known }
    return if (added.isEmpty()) this else copy(grid = grid + added.map(::App))
}

/**
 * Apps that let you pick an icon (NuvioTV does) switch to another launcher component, which looks like one app leaving
 * and another arriving. The newcomer takes over the old one's place.
 */
fun HomeLayout.followRenames(installed: List<String>): HomeLayout {
    fun packageOf(id: String) = id.substringBefore('/')
    val known = ids
    val present = installed.toHashSet()
    val arrivals = installed.filterTo(ArrayList()) { it !in known }
    val renamed = HashMap<String, String>()
    for (gone in known) {
        if (gone in present) continue
        val heir = arrivals.firstOrNull { packageOf(it) == packageOf(gone) } ?: continue
        arrivals -= heir
        renamed[gone] = heir
    }
    if (renamed.isEmpty()) return this
    fun now(id: String) = renamed[id] ?: id
    return HomeLayout(
        dock.map(::now),
        grid.map { if (it is Folder) it.copy(apps = it.apps.map(::now)) else App(now(it.key)) },
        hidden.mapTo(LinkedHashSet(), ::now),
    )
}
