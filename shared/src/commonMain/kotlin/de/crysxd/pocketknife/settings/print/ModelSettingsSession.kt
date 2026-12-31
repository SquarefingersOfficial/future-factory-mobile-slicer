package de.crysxd.pocketknife.settings.print

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.settings.editor.ApplyChanges
import de.crysxd.pocketknife.settings.editor.EditSession
import de.crysxd.pocketknife.settings.editor.OverrideTexts
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.ProfileFacts

/** One object (or clone group, by its first clone) the Model settings edit: its id and its current overrides. */
internal data class ModelSettingsTarget(val id: String, val overrides: Map<String, String>)

/** Done of several objects: the new overrides by object id (one undo step for all). False = an object is gone. */
internal typealias ApplyTargets = suspend (Map<String, Map<String, String>>) -> Boolean

/**
 * [EditSession] of the settings of one or several objects (arrange-objects AC24 / AC25, multi-color AC13b). [base] is the plate's
 * effective print config (profile + project changes, what the slice uses), so a row that differs from it is an override and "reset"
 * brings back the plate value. [current] = plate + the first object's overrides; with several [targets] the keys whose effective value
 * differs between them are [mixedKeys] (the row shows "Mixed"). Done ([save]) turns the draft into each object's new override map:
 * only keys the user set or reset change, a value equal to the plate value drops the override, other keys keep each object's own;
 * [apply] stores the maps (one undo step, AC26).
 */
internal class ModelSettingsSession(
    private val label: String,
    private val plate: Map<String, String>,
    private val targets: List<ModelSettingsTarget>,
    override val facts: ProfileFacts,
    private val apply: ApplyTargets,
) : EditSession {
    /** One object: [apply] takes its new override map. */
    constructor(
        objectName: String,
        plate: Map<String, String>,
        overrides: Map<String, String>,
        facts: ProfileFacts,
        apply: ApplyChanges,
    ) : this(
        label = objectName,
        plate = plate,
        targets = listOf(ModelSettingsTarget(id = "", overrides = overrides)),
        facts = facts,
        apply = { next -> apply(next.values.first()) },
    )

    private val many = targets.size > 1

    val schema: CompiledSchema get() = ObjectSettingsSchema.compiled

    override val title: String = Strings.Arrange.MODEL_SETTINGS_TITLE
    override val caption: String = if (many) Strings.Arrange.modelSettingsObjects(targets.size) else label
    override val name: String = label
    override val base: Map<String, String> = plate
    override val current: Map<String, String> = plate + targets.first().overrides
    override val saveWithoutChanges: Boolean get() = true

    override val mixedKeys: Set<String> = if (many) {
        targets.flatMap { it.overrides.keys }.toSet().filterTo(HashSet()) { key ->
            targets.map { t -> decoded(key, t.overrides[key] ?: plate[key]) }.distinct().size > 1
        }
    } else {
        emptySet()
    }

    override val overrideTexts = OverrideTexts(
        note = if (many) Strings.Arrange.MODEL_SETTINGS_NOTE_MANY else Strings.Arrange.MODEL_SETTINGS_NOTE,
        resetAllLabel = Strings.Arrange.RESET_ALL_OVERRIDES,
        resetAllTitle = Strings.Arrange.resetAllOverridesTitle(caption),
        resetAllMessage = Strings.Arrange::resetAllOverridesMessage,
        overriddenA11y = Strings.Arrange::overriddenA11y,
    )

    override suspend fun save(changes: Map<String, String>, name: String): Result<Unit> {
        val next = LinkedHashMap<String, Map<String, String>>()
        for (target in targets) {
            val overrides = LinkedHashMap(target.overrides)
            for ((key, value) in changes) {
                if (key !in PrintGenerated.perObjectKeys) continue
                if (equalsPlate(key, value)) overrides.remove(key) else overrides[key] = value
            }
            next[target.id] = overrides
        }
        return apply.applyChecked(next)
    }

    /** Same contract as `ApplyChanges.applyChecked`: false or an error is a failed save (cancellation is rethrown). */
    private suspend fun ApplyTargets.applyChecked(values: Map<String, Map<String, String>>): Result<Unit> = try {
        if (invoke(values)) Result.success(Unit) else Result.failure(IllegalStateException())
    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }

    private fun decoded(key: String, raw: String?): Any? {
        val codec = schema.fieldsByKey[key]?.firstOrNull()?.codec
        return if (codec != null) codec.decode(raw) else raw
    }

    /** Same decoded value as the plate (so "0.20" typed over a plate "0.2" is no override). */
    private fun equalsPlate(key: String, value: String): Boolean = decoded(key, plate[key]) == decoded(key, value)
}

/** Which keys may be object overrides (what the engine accepts). */
internal object ObjectOverrides {
    /** [overrides] without the keys the engine would reject as per-object settings. */
    fun pruned(overrides: Map<String, String>): Map<String, String> =
        if (overrides.keys.all { it in PrintGenerated.objectKeys }) overrides else overrides.filterKeys { it in PrintGenerated.objectKeys }
}
