package de.crysxd.pocketknife.profiles.store

/** Name rules of user profiles (printers spec AC4), pure so they are tested without a store. */
internal object NameRules {
    private val nozzleSuffix = Regex("""\s+\d+(\.\d+)?\s+nozzle$""", RegexOption.IGNORE_CASE)

    /** Library variant name without its nozzle suffix: "Voron 2.4 350 0.4 nozzle" -> "Voron 2.4 350" (the nozzle shows in the subtitle). */
    fun modelName(variantName: String): String = variantName.replace(nozzleSuffix, "").trim().ifEmpty { variantName }

    /** [name] if free, else "name 2", "name 3", ... (names compare exactly). */
    fun unique(name: String, taken: Collection<String>): String {
        if (name !in taken) return name
        var n = 2
        while ("$name $n" in taken) n++
        return "$name $n"
    }

    /** New library printer: model name, made unique. */
    fun forLibraryPrinter(variantName: String, taken: Collection<String>): String = unique(modelName(variantName), taken)

    /** Duplicate: "name copy", "name copy 2", "name copy 3", ... */
    fun copyOf(name: String, taken: Collection<String>): String {
        var candidate = "$name copy"
        var n = 2
        while (candidate in taken) candidate = "$name copy ${n++}"
        return candidate
    }
}
