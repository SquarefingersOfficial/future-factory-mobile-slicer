package de.crysxd.pocketknife.feature.settings

/** The bundled license list (App settings AC14 to AC16): alphabetical by name, engine components included. */
internal object LicenseCatalog {
    val components: List<LicenseComponent> by lazy { GeneratedLicenses.components.sortedBy { it.name.lowercase() } }

    fun find(id: String): LicenseComponent? = components.firstOrNull { it.id == id }

    /** Notice, then every license text of the component; paragraphs are blank-line separated blocks. */
    fun paragraphs(component: LicenseComponent): List<String> {
        val blocks = ArrayList<String>()
        component.notice?.let { blocks += it }
        for ((index, id) in component.textIds.withIndex()) {
            if (index > 0) blocks += "-----"
            val text = GeneratedLicenses.texts[id].orEmpty()
            // The texts are hard wrapped: a blank-line separated block becomes one paragraph the UI wraps to its width.
            blocks += text.split(Regex("\n\\s*\n")).map { block -> block.lines().joinToString(" ") { it.trim() }.trim() }.filter { it.isNotBlank() }
        }
        return blocks
    }
}
