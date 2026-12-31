package de.crysxd.pocketknife.settings.print

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.feature.project.PlateSettings
import de.crysxd.pocketknife.settings.editor.EditSession
import de.crysxd.pocketknife.settings.editor.OverrideTexts
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.ProfileFacts

/** Done of Plate settings: the new name (already trimmed and cut, a default for an empty one) and the new settings; false = the plate is gone. */
internal typealias ApplyPlate = suspend (name: String, settings: Map<String, String>) -> Boolean

/**
 * [EditSession] of one plate (multi-plate AC34 to AC36). [process] is the effective process config the plate follows (profile + project
 * changes, plus the printer's bed type), so a row that differs from it is a plate setting and "reset" brings back "Same as process".
 * [current] = process + the plate's [settings]. Done ([save]) turns the draft into the plate's new settings: only keys the user set or reset
 * change, a value equal to the process value drops the setting, the filament orders only stay while their choice is Customize.
 */
internal class PlateSettingsSession(
    private val plateName: String,
    private val defaultName: String,
    process: Map<String, String>,
    private val settings: Map<String, String>,
    private val slots: Int,
    private val plates: List<String>,
    override val facts: ProfileFacts,
    private val apply: ApplyPlate,
) : EditSession {
    val schema: CompiledSchema = CompiledSchema(PlateSettingsSchema.build(plates = plates, slots = slots))

    override val title: String = Strings.Plates.SETTINGS_TITLE
    override val caption: String = plateName
    override val name: String = plateName
    override val base: Map<String, String> = process.filterKeys { it in PlateSettings.keys }
    override val current: Map<String, String> = base + settings
    override val saveWithoutChanges: Boolean get() = true
    override val blankNameAllowed: Boolean get() = true
    override val nameMaxLength: Int get() = Strings.Plates.MAX_NAME_LENGTH

    override val overrideTexts = OverrideTexts(
        note = Strings.Plates.SETTINGS_NOTE,
        resetAllLabel = Strings.Plates.RESET_ALL_SETTINGS,
        resetAllTitle = Strings.Plates.resetAllSettingsTitle(plateName),
        resetAllMessage = Strings.Plates::resetAllSettingsMessage,
        overriddenA11y = Strings.Plates::settingOverriddenA11y,
        unsetValue = Strings.Plates.SAME_AS_PROCESS,
    )

    override suspend fun save(changes: Map<String, String>, name: String): Result<Unit> {
        val next = LinkedHashMap(settings)
        for ((key, value) in changes) {
            if (key !in PlateSettings.keys) continue
            if (equalsProcess(key, value)) next.remove(key) else next[key] = value
        }
        // A Customize choice with an untouched order uses the default (ascending) order; Auto has no order.
        for ((choice, order) in listOf(PlateSettings.FIRST_CHOICE to PlateSettings.FIRST_ORDER, PlateSettings.OTHER_CHOICE to PlateSettings.OTHER_ORDER)) {
            if (next[choice] == PlateSettings.CUSTOMIZE) {
                if (next[order].isNullOrBlank()) next[order] = PlateSettingsSchema.rawOf((1..slots).toList())
            } else {
                next.remove(order)
            }
        }
        val cut = name.trim().take(Strings.Plates.MAX_NAME_LENGTH).ifEmpty { defaultName }
        return try {
            if (apply(cut, next)) Result.success(Unit) else Result.failure(IllegalStateException())
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    private fun equalsProcess(key: String, value: String): Boolean {
        val codec = schema.fieldsByKey[key]?.firstOrNull()?.codec
        return if (codec != null) codec.decode(base[key]) == codec.decode(value) else base[key] == value
    }
}
