package de.crysxd.pocketknife.feature.profileimport

import de.crysxd.pocketknife.core.Strings

/** What the Printers / Filaments / Print settings lists use to open the import flow (AC10); implemented by [ProfileImportViewModel]. */
interface ProfileImportEntry {
    /** "+" menu "Import from Orca or Bambu Studio": the system file picker. */
    fun onChooseFile()

    /** Printers empty state "Import from Orca": the help screen. */
    fun onHowToExport()
}

/** The "+" menu of a list: its own add action first, then the import (AC10). */
data class AddMenuState(
    val addLabel: String,
    val importLabel: String,
    /** Pro badge text after the add item (Printers while a printer model exists, AC5); null = none. */
    val addBadge: String? = null,
    /** Pro badge text after "Import from Orca or Bambu Studio" (AC5); null = none. */
    val importBadge: String? = null,
) {
    companion object {
        fun of(addLabel: String, addBadge: String? = null, importBadge: String? = null) =
            AddMenuState(addLabel = addLabel, importLabel = Strings.ProfileImport.MENU_ITEM, addBadge = addBadge, importBadge = importBadge)
    }
}
