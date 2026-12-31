package de.crysxd.pocketknife.settings.editor

enum class EditListItemKind { Banner, Line, Note }

/**
 * One lazy-list item of the editor. Plain class (no sealed hierarchy) so Swift can switch on [kind].
 * [text] = banner text (empty for a line); [row] is set for a line only.
 */
data class EditListItem(
    val kind: EditListItemKind,
    /** Stable list key, unique across the list. */
    val key: String,
    /** Compose content type: rows of the same kind share composition slots. */
    val contentType: String,
    /** Banner: the section id; line: the row id. */
    val targetId: String,
    val text: String,
    val row: EditRow?,
    val first: Boolean,
    val last: Boolean,
    val flash: Boolean,
)

/**
 * Sticky header of an [EditListBlock]: a section or one of its groups (Scroll, titled "Section › Group"), or a group (Pages).
 * [id] is what `scrollToRowId` may name. [resetGroupId] is set when the group under this header has changes: the header then carries the reload button that resets it.
 */
data class EditListHeader(val key: String, val id: String, val title: String, val resetGroupId: String? = null)

/** [groupId]: what `onGroupInView` reports for items of this block: the group (Pages) or the section (Scroll). */
data class EditListBlock(val header: EditListHeader?, val items: List<EditListItem>, val groupId: String) {
    /** Stable identity of the block (SwiftUI `ForEach`). */
    val key: String get() = header?.key ?: items.firstOrNull()?.key ?: "empty"
}

/**
 * Flat render model of the editor list, built once per state emission by both UIs (`EditList.from`), so the structure,
 * the scroll anchors and the group in view are decided here and not re-implemented in Compose and SwiftUI. O(rows).
 */
class EditList private constructor(val blocks: List<EditListBlock>) {
    private val groupByKey: Map<String, String>
    private val itemGroups: List<String>

    init {
        val byKey = HashMap<String, String>()
        val groups = ArrayList<String>()
        for (block in blocks) {
            block.header?.let { byKey[it.key] = block.groupId; groups += block.groupId }
            for (item in block.items) { byKey[item.key] = block.groupId; groups += block.groupId }
        }
        groupByKey = byKey
        itemGroups = groups
    }

    /** Group (Pages) or section (Scroll) of the lazy list item at [index], where headers count as items; null when empty. */
    fun groupAt(index: Int): String? = itemGroups.getOrNull(index.coerceAtMost(itemGroups.size - 1).coerceAtLeast(0))

    /** Same as [groupAt] for a header key or item key (SwiftUI reports the id of the top view). */
    fun groupOfKey(key: String): String? = groupByKey[key]

    /** Lazy list index of the item for [id] (a row, group or section id), null when it is not in the list. */
    fun indexOf(id: String): Int? {
        var index = 0
        for (block in blocks) {
            if (block.header != null) {
                if (block.header.id == id || block.header.key == id) return index
                index++
            }
            for (item in block.items) {
                if (matches(item, id)) return index
                index++
            }
        }
        return null
    }

    /** Index to scroll to for [id]: headers exactly, rows one item earlier so the sticky header does not cover them. */
    fun scrollIndexOf(id: String): Int? {
        val index = indexOf(id) ?: return null
        return if (isHeader(id)) index else (index - 1).coerceAtLeast(0)
    }

    /** The key of the view to scroll to for [id] (header key or item key), null when it is not in the list. */
    fun anchorOf(id: String): String? {
        for (block in blocks) {
            if (block.header != null && (block.header.id == id || block.header.key == id)) return block.header.key
            block.items.firstOrNull { matches(it, id) }?.let { return it.key }
        }
        return null
    }

    private fun isHeader(id: String) = blocks.any { it.header != null && (it.header.id == id || it.header.key == id) }

    private fun matches(item: EditListItem, id: String) = item.key == id

    companion object {
        fun from(state: EditState): EditList {
            val pages = state.navigation == EditNavigation.Pages
            val blocks = ArrayList<EditListBlock>()
            for (section in state.sections) {
                val firstGroup = section.groups.firstOrNull()?.id ?: section.id
                if (pages) {
                    section.warning?.let { blocks += EditListBlock(header = null, items = listOf(banner(section.id, it)), groupId = firstGroup) }
                    section.advancedOnlyNote?.let { blocks += EditListBlock(header = null, items = listOf(item(EditListItemKind.Note, "note:${section.id}", section.id, it)), groupId = firstGroup) }
                    for (group in section.groups) {
                        val header = group.title?.let { EditListHeader(key = "group:${group.id}", id = group.id, title = it) }
                        blocks += EditListBlock(header = header, items = lines(group.rows, state.flashRowId), groupId = group.id)
                    }
                } else {
                    // One block (sticky header) per group; the first one is the section's, so it carries the section id, the banner and the reset button.
                    val groups = section.groups.ifEmpty { listOf(null) }
                    groups.forEachIndexed { index, group ->
                        val items = ArrayList<EditListItem>()
                        if (index == 0) section.warning?.let { items += banner(section.id, it) }
                        group?.let { items += lines(it.rows, state.flashRowId) }
                        val header = if (index == 0) {
                            EditListHeader(
                                key = "section:${section.id}",
                                id = section.id,
                                title = listOfNotNull(section.title, group?.title).joinToString(" › "),
                                resetGroupId = group?.id.takeIf { group?.canReset == true },
                            )
                        } else {
                            EditListHeader(
                                key = "group:${group!!.id}",
                                id = group.id,
                                title = listOfNotNull(section.title, group.title).joinToString(" › "),
                                resetGroupId = group.id.takeIf { group.canReset },
                            )
                        }
                        blocks += EditListBlock(header = header, items = items, groupId = section.id)
                    }
                }
            }
            return EditList(blocks)
        }

        private fun item(kind: EditListItemKind, key: String, targetId: String, text: String) = EditListItem(
            kind = kind,
            key = key,
            contentType = kind.name,
            targetId = targetId,
            text = text,
            row = null,
            first = false,
            last = false,
            flash = false,
        )

        private fun banner(sectionId: String, text: String) = item(EditListItemKind.Banner, "banner:$sectionId", sectionId, text)



        private fun lines(rows: List<EditRow>, flashId: String?): List<EditListItem> =
            rows.mapIndexed { index, row ->
                EditListItem(
                    kind = EditListItemKind.Line,
                    key = row.id,
                    contentType = row.kind.name,
                    targetId = row.id,
                    text = "",
                    row = row,
                    first = index == 0,
                    last = index == rows.lastIndex,
                    flash = row.id == flashId,
                )
            }
    }
}
