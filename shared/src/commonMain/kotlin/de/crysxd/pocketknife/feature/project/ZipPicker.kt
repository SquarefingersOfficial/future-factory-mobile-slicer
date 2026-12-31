package de.crysxd.pocketknife.feature.project

import de.crysxd.pocketknife.core.Strings

/** One model inside a ZIP: [path] is the entry path (open it with okio), [size] its unpacked bytes. */
class ZipEntryInfo(val path: String, val size: Long)

/** Tri-state of a checkbox (zip-picker AC5, AC7). */
enum class CheckState { Checked, Unchecked, Partial }

/** The ZIP picker sheet, render-ready. */
data class ZipPickerState(
    val title: String,
    /** The ZIP's display name. */
    val subtitle: String,
    val selectAllLabel: String,
    val selectAll: CheckState,
    /** "Select all, Partly checked". */
    val selectAllAccessibilityLabel: String,
    /** Visible rows only, in display order (children of collapsed folders left out). */
    val rows: List<ZipPickerRowState>,
    val importLabel: String,
    val importEnabled: Boolean,
    /** AC8 limit message, null when fine. */
    val hint: String?,
    val cancelLabel: String,
)

data class ZipPickerRowState(
    /** Entry path inside the ZIP; folders: the folder path with a trailing "/". */
    val id: String,
    val name: String,
    /** "2.4 MB" / "3 models". */
    val detail: String,
    val depth: Int,
    val isFolder: Boolean,
    /** Folders only. */
    val expanded: Boolean,
    val check: CheckState,
    val checkAccessibilityLabel: String,
    /** Folders only. */
    val expandAccessibilityLabel: String?,
)

/** A ZIP waiting in the picker sheet: the copied file stays until the user imports or cancels. */
class PendingZip(val fileName: String, val temp: String, val onFinished: () -> Unit)

/**
 * Tree + selection of the ZIP picker sheet, immutable: every intent returns the next picker. Pure logic shared by the editor and
 * the Projects view model (zip-picker AC2 to AC8).
 */
class ZipPicker private constructor(
    private val zipName: String,
    private val roots: List<Node>,
    private val checked: Set<String>,
    private val collapsed: Set<String>,
) {

    private sealed class Node(val name: String, val id: String) {
        class File(name: String, id: String, val size: Long) : Node(name, id)
        class Folder(name: String, id: String, val children: List<Node>) : Node(name, id) {
            val files: List<File> = children.flatMap { if (it is File) listOf(it) else (it as Folder).files }
        }
    }

    private val allFiles: List<Node.File> = roots.flatMap { filesOf(it) }

    /** Entry paths of the checked files in list order (top to bottom, expanded order), AC9. */
    fun selectedPaths(): List<String> = allFiles.filter { it.id in checked }.map { it.id }

    fun selectedCount(): Int = allFiles.count { it.id in checked }

    /** AC5: a file toggles; a folder checks all files below it, or unchecks them when all were checked. */
    fun toggled(id: String): ZipPicker {
        val node = find(roots, id) ?: return this
        val files = filesOf(node).map { it.id }
        val allChecked = files.all { it in checked }
        return copy(checked = if (allChecked) checked - files.toSet() else checked + files)
    }

    /** AC6: collapsing keeps the selection. */
    fun expandToggled(id: String): ZipPicker {
        if (find(roots, id) !is Node.Folder) return this
        return copy(collapsed = if (id in collapsed) collapsed - id else collapsed + id)
    }

    /** AC7. */
    fun selectAllToggled(): ZipPicker {
        val all = allFiles.map { it.id }
        return copy(checked = if (checkOf(allFiles) == CheckState.Checked) emptySet() else all.toSet())
    }

    fun render(): ZipPickerState {
        val count = selectedCount()
        val bytes = allFiles.filter { it.id in checked }.sumOf { it.size }
        val hint = when {
            count > ModelZip.MAX_MODELS -> Strings.ZipPicker.TOO_MANY
            bytes > ModelZip.MAX_UNPACKED_BYTES -> Strings.ZipPicker.TOO_LARGE
            else -> null
        }
        val rows = ArrayList<ZipPickerRowState>()
        addRows(nodes = roots, depth = 0, into = rows)
        return ZipPickerState(
            title = Strings.ZipPicker.TITLE,
            subtitle = zipName,
            selectAllLabel = Strings.ZipPicker.SELECT_ALL,
            selectAll = checkOf(allFiles),
            selectAllAccessibilityLabel = Strings.ZipPicker.checkLabel(name = Strings.ZipPicker.SELECT_ALL, state = checkOf(allFiles)),
            rows = rows,
            importLabel = Strings.ZipPicker.importLabel(count),
            importEnabled = count in 1..ModelZip.MAX_MODELS && bytes <= ModelZip.MAX_UNPACKED_BYTES,
            hint = hint,
            cancelLabel = Strings.CANCEL,
        )
    }

    private fun addRows(nodes: List<Node>, depth: Int, into: MutableList<ZipPickerRowState>) {
        for (node in nodes) {
            when (node) {
                is Node.File -> {
                    val check = if (node.id in checked) CheckState.Checked else CheckState.Unchecked
                    into += ZipPickerRowState(
                        id = node.id,
                        name = node.name,
                        detail = Strings.ZipPicker.sizeLabel(node.size),
                        depth = depth,
                        isFolder = false,
                        expanded = false,
                        check = check,
                        checkAccessibilityLabel = Strings.ZipPicker.checkLabel(name = node.name, state = check),
                        expandAccessibilityLabel = null,
                    )
                }
                is Node.Folder -> {
                    val open = node.id !in collapsed
                    val check = checkOf(node.files)
                    into += ZipPickerRowState(
                        id = node.id,
                        name = node.name,
                        detail = Strings.ZipPicker.modelCount(node.files.size),
                        depth = depth,
                        isFolder = true,
                        expanded = open,
                        check = check,
                        checkAccessibilityLabel = Strings.ZipPicker.checkLabel(name = node.name, state = check),
                        expandAccessibilityLabel = Strings.ZipPicker.expandLabel(name = node.name, expanded = open),
                    )
                    if (open) addRows(nodes = node.children, depth = depth + 1, into = into)
                }
            }
        }
    }

    private fun checkOf(files: List<Node.File>): CheckState {
        val n = files.count { it.id in checked }
        return when {
            n == 0 -> CheckState.Unchecked
            n == files.size -> CheckState.Checked
            else -> CheckState.Partial
        }
    }

    private fun copy(checked: Set<String> = this.checked, collapsed: Set<String> = this.collapsed) =
        ZipPicker(zipName = zipName, roots = roots, checked = checked, collapsed = collapsed)

    companion object {
        /** Everything checked, every folder expanded (AC4). [entries] are the model files of the ZIP (filter already applied). */
        fun open(zipName: String, entries: List<ZipEntryInfo>): ZipPicker {
            val parts = entries.map { entry -> entry to entry.path.split('/').filter { it.isNotEmpty() } }
            var tree = build(parts = parts, prefix = "")
            // AC2: one common root folder is left out.
            if (tree.size == 1 && tree[0] is Node.Folder) tree = (tree[0] as Node.Folder).children
            return ZipPicker(zipName = zipName, roots = tree, checked = entries.map { it.path }.toSet(), collapsed = emptySet())
        }

        private fun build(parts: List<Pair<ZipEntryInfo, List<String>>>, prefix: String): List<Node> {
            val files = parts.filter { it.second.size == 1 }
                .map { (entry, segments) -> Node.File(name = segments[0], id = entry.path, size = entry.size) }
            val folders = parts.filter { it.second.size > 1 }
                .groupBy { it.second[0] }
                .map { (name, group) ->
                    val id = "$prefix$name/"
                    Node.Folder(name = name, id = id, children = build(parts = group.map { (e, s) -> e to s.drop(1) }, prefix = id))
                }
            val byName = compareBy<Node> { it.name.lowercase() }.thenBy { it.name }
            return folders.sortedWith(byName) + files.sortedWith(byName)
        }

        private fun filesOf(node: Node): List<Node.File> = if (node is Node.File) listOf(node) else (node as Node.Folder).files

        private fun find(nodes: List<Node>, id: String): Node? {
            for (node in nodes) {
                if (node.id == id) return node
                if (node is Node.Folder && id.startsWith(node.id)) find(node.children, id)?.let { return it }
            }
            return null
        }
    }
}
