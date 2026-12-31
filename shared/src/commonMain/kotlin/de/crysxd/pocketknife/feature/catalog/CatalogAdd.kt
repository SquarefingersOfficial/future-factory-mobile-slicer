package de.crysxd.pocketknife.feature.catalog

/*
 * The catalog add screen: one scrolling list of library entries grouped by vendor, a top "Custom" row, vendor chips as a jump bar that
 * follows the scroll position, a search field and a Custom section at the end. Shared by the printer add flow (step 1 of 3) and the
 * filament add flow (the only step). The state is render-ready ([CatalogAddState]); the pure navigation logic lives in [CatalogNav].
 * UIs: composeApp/.../ui/catalog/CatalogAddList.kt, iosApp/iosApp/Catalog/CatalogAddListView.swift.
 */

data class AddChip(val id: String, val label: String, val selected: Boolean)

data class AddModelRow(val id: String, val title: String, val subtitle: String)

/** The bottom sheet behind the top "Custom" row when there are several custom options (one option is picked directly, no sheet). */
data class CustomPickerState(val title: String, val rows: List<AddModelRow>)

data class AddVendorGroup(
    val id: String,
    val title: String,
    /** Section header text (upper case); the header scrolls with the list. */
    val header: String,
    /** Row id of the header: what `scrollToRowId` and the row ids in a scroll report use. */
    val headerId: String,
    val models: List<AddModelRow>,
)

/** Row id of the top "Custom" / generic row (first row of the list): "All" jumps here. */
const val GENERIC_ROW_ID = "generic"

/** Id (and chip) of the Custom section, always the last one. */
const val CUSTOM_VENDOR = "Custom"

internal const val HEADER_PREFIX = "h:"

internal fun headerRowId(vendorId: String) = HEADER_PREFIX + vendorId

/** Everything the catalog list renders; the owner's state embeds or derives one. */
data class CatalogAddState(
    val title: String,
    val query: String,
    val searchPlaceholder: String,
    /** "All" + one per vendor with matches: a jump bar following the list's scroll position, not a filter. */
    val vendorChips: List<AddChip>,
    /** Row id (a group `headerId` or [GENERIC_ROW_ID]) the list scrolls to (animated), then answers with the scrolled intent. */
    val scrollToRowId: String?,
    val groups: List<AddVendorGroup>,
    /** The top row that jumps to the Custom section. */
    val customTitle: String,
    val customSubtitle: String,
    /** Non-null while the Custom sheet is open: lists the custom options; a tap answers with the normal row-pick intent, swipe / scrim with `onCustomPickerDismissed`. */
    val customPicker: CustomPickerState? = null,
    /** False hides the top Custom row (filament add flow: its Custom section at the end of the list is enough). */
    val showCustomRow: Boolean = true,
    /** The library is being read (skeleton). */
    val loading: Boolean,
    /** The library failed to load. */
    val error: String?,
    /** Search without result: message + clear button. */
    val noResults: String?,
    val clearSearchLabel: String,
    val cancelLabel: String,
    /** A profile is being created (rows are inert). */
    val creating: Boolean,
)

/** Search text, jump target and the vendor in view of a catalog list; pure and immutable. */
internal data class CatalogNav(
    val query: String = "",
    /** Vendor group at the top of the list ("" = the top row / nothing yet): selects the chip, set by scroll reports and chip taps. */
    val vendorInView: String = "",
    /** A programmatic jump the UI has not acknowledged yet: row id to scroll to. Scroll reports are ignored meanwhile. */
    val scrollTo: String? = null,
    /** The Custom sheet is open (several custom options). */
    val customPickerOpen: Boolean = false,
) {
    fun openCustomPicker(): CatalogNav = copy(customPickerOpen = true)

    fun closeCustomPicker(): CatalogNav = if (customPickerOpen) copy(customPickerOpen = false) else this

    /** The sheet state: [options] of the top Custom row, only while the sheet is open and there is a choice (more than one). */
    fun customPicker(title: String, options: List<AddModelRow>): CustomPickerState? =
        if (customPickerOpen && options.size > 1) CustomPickerState(title = title, rows = options) else null


    /** The list changes under the scroll position: back to the top ("All"), the UI scrolls there and acknowledges. */
    fun search(text: String): CatalogNav = if (text == query) this else copy(query = text, vendorInView = "", scrollTo = GENERIC_ROW_ID)

    /** A chip was tapped: select it and jump to the vendor's first row ([vendorId] empty = "All" = top). */
    fun pickVendor(vendorId: String, groups: List<AddVendorGroup>): CatalogNav =
        if (vendorId.isNotEmpty() && groups.none { it.id == vendorId }) {
            this
        } else {
            copy(vendorInView = vendorId, scrollTo = if (vendorId.isEmpty()) GENERIC_ROW_ID else headerRowId(vendorId))
        }

    fun scrolled(): CatalogNav = copy(scrollTo = null)

    /** Scroll report: the topmost of [rowIds] (top row, group header ids, row ids) decides which chip is selected. Ignored while a jump is pending. */
    fun inView(rowIds: List<String>, groups: List<AddVendorGroup>): CatalogNav {
        if (scrollTo != null) return this
        val top = rowIds.minOfOrNull { id ->
            when {
                id == GENERIC_ROW_ID -> -1
                id.startsWith(HEADER_PREFIX) -> groups.indexOfFirst { it.id == id.removePrefix(HEADER_PREFIX) }.takeIf { it >= 0 } ?: Int.MAX_VALUE
                else -> groups.indexOfFirst { g -> g.models.any { it.id == id } }.takeIf { it >= 0 } ?: Int.MAX_VALUE
            }
        } ?: return this
        val vendor = if (top < 0 || top == Int.MAX_VALUE) "" else groups[top].id
        return if (vendor != vendorInView) copy(vendorInView = vendor) else this
    }

    /** "All" + the vendors that have matches; the one in view is selected ("All" when it has no group any more). */
    fun chips(groups: List<AddVendorGroup>, allLabel: String): List<AddChip> {
        val current = vendorInView.takeIf { v -> groups.any { it.id == v } } ?: ""
        return listOf(AddChip(id = "", label = allLabel, selected = current.isEmpty())) +
            groups.map { AddChip(id = it.id, label = it.title, selected = it.id == current) }
    }
}

/** The Custom section goes last, whatever order the rest has. */
internal fun List<AddVendorGroup>.customLast(): List<AddVendorGroup> = filter { it.id != CUSTOM_VENDOR } + filter { it.id == CUSTOM_VENDOR }
