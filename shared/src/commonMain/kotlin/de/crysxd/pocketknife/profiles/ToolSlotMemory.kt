package de.crysxd.pocketknife.profiles

import de.crysxd.pocketknife.core.InMemoryPreferences
import de.crysxd.pocketknife.core.Preferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** The filament slots of a tool changer: [filaments] = profile refs, [colors] = display colours (0xAARRGGBB, parallel). */
@Serializable
data class ToolSlots(val filaments: List<String>, val colors: List<Long>)

/** The slots the user last set up on each tool changer (multi-color AC56), kept on the device: what sits in the tools stays there between projects. */
class ToolSlotMemory(private val preferences: Preferences = InMemoryPreferences()) {

    fun load(printerId: String): ToolSlots? = all()[printerId]?.takeIf { it.filaments.isNotEmpty() && it.filaments.size == it.colors.size }

    /** Stores [slots] for [printerId]; entries of printers not in [knownPrinters] go. */
    fun save(printerId: String, slots: ToolSlots, knownPrinters: Set<String>) {
        val old = all()
        val next = old.filterKeys { it in knownPrinters } + (printerId to slots)
        if (next != old) preferences.toolSlotMemory = Json.encodeToString(serializer, next)
    }

    private fun all(): Map<String, ToolSlots> =
        preferences.toolSlotMemory?.let { runCatching { Json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()

    private companion object {
        val serializer = MapSerializer(String.serializer(), ToolSlots.serializer())
    }
}
