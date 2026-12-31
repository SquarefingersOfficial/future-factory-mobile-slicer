package de.crysxd.pocketknife.settings.print

import de.crysxd.pocketknife.core.Strings.Plates as T
import de.crysxd.pocketknife.feature.project.PlateSettings
import de.crysxd.pocketknife.settings.schema.Condition
import de.crysxd.pocketknife.settings.schema.EnumPick
import de.crysxd.pocketknife.settings.schema.Kind
import de.crysxd.pocketknife.settings.schema.Navigation
import de.crysxd.pocketknife.settings.schema.OrcaType
import de.crysxd.pocketknife.settings.schema.Option
import de.crysxd.pocketknife.settings.schema.Scalar
import de.crysxd.pocketknife.settings.schema.Schema
import de.crysxd.pocketknife.settings.schema.Value
import de.crysxd.pocketknife.settings.schema.VectorItem
import de.crysxd.pocketknife.settings.schema.schema

/**
 * Schema of Plate settings (multi-plate AC34 / AC35): a name row and Orca's six plate options in one list. Bed type only for a printer with
 * more than one bed type ([plates]), the two filament sequences only with at least two slots ([slots]).
 */
internal object PlateSettingsSchema {
    const val NAME_ID = "name"

    /** Orca's 3MF / config value of the bed type pick: the plate ids of `FilamentSchema` / the printer's Default plate row. */
    fun build(plates: List<String>, slots: Int): Schema = schema(Kind.Print, Navigation.Scroll, jumpMenu = false) {
        tab(id = "plate", title = T.SETTINGS_TITLE, plain = true) {
            text(id = NAME_ID, key = null, label = T.FIELD_LABEL, modifiedExempt = true)
            if (plates.size > 1) {
                pick(
                    id = PlateSettings.BED_TYPE,
                    key = PlateSettings.BED_TYPE,
                    label = T.BED_TYPE,
                    codec = EnumPick(values = plates.toSet(), default = Value.Choice(plates.first())),
                    options = plates.map { Option(id = it, label = it, description = null) },
                )
            }
            number(
                id = PlateSettings.SKIRT_START_ANGLE,
                key = PlateSettings.SKIRT_START_ANGLE,
                label = T.SKIRT_START,
                codec = Scalar(type = OrcaType.Float, default = Value.Num(-135.0)),
                unit = "°",
                min = -180.0,
                max = 180.0,
                decimals = 1,
            )
            pick(
                id = PlateSettings.PRINT_SEQUENCE,
                key = PlateSettings.PRINT_SEQUENCE,
                label = T.PRINT_SEQUENCE,
                codec = EnumPick(values = setOf("by layer", "by object"), default = Value.Choice("by layer")),
                options = listOf(Option("by layer", "By layer", null), Option("by object", "By object", null)),
            )
            toggle(
                id = PlateSettings.SPIRAL_MODE,
                key = PlateSettings.SPIRAL_MODE,
                label = T.SPIRAL_VASE,
                codec = Scalar(type = OrcaType.Bool, default = Value.Flag(false)),
            )
            if (slots >= 2) {
                sequence(
                    choiceKey = PlateSettings.FIRST_CHOICE,
                    orderKey = PlateSettings.FIRST_ORDER,
                    choiceLabel = T.FIRST_LAYER_SEQUENCE,
                    orderLabel = T.FIRST_LAYER_ORDER,
                    slots = slots,
                )
                sequence(
                    choiceKey = PlateSettings.OTHER_CHOICE,
                    orderKey = PlateSettings.OTHER_ORDER,
                    choiceLabel = T.OTHER_LAYERS_SEQUENCE,
                    orderLabel = T.OTHER_LAYERS_ORDER,
                    slots = slots,
                )
            }
        }
    }

    /** Orders offered for [slots] filaments: every permutation up to four slots, else ascending and descending. */
    fun orders(slots: Int): List<List<Int>> {
        val ascending = (1..slots).toList()
        if (slots > 4) return listOf(ascending, ascending.reversed())
        fun permutations(items: List<Int>): List<List<Int>> =
            if (items.size <= 1) listOf(items) else items.flatMap { head -> permutations(items - head).map { listOf(head) + it } }
        return permutations(ascending)
    }

    /** "1,2,3" (Orca's list format) of [order]. */
    fun rawOf(order: List<Int>): String = order.joinToString(",")

    private fun de.crysxd.pocketknife.settings.schema.TabBuilder.sequence(
        choiceKey: String,
        orderKey: String,
        choiceLabel: String,
        orderLabel: String,
        slots: Int,
    ) {
        pick(
            id = choiceKey,
            key = choiceKey,
            label = choiceLabel,
            codec = EnumPick(values = setOf(PlateSettings.AUTO, PlateSettings.CUSTOMIZE), default = Value.Choice(PlateSettings.AUTO)),
            options = listOf(
                Option(PlateSettings.AUTO, T.SEQUENCE_AUTO, null),
                Option(PlateSettings.CUSTOMIZE, T.SEQUENCE_CUSTOMIZE, null),
            ),
        )
        val orders = orders(slots)
        pick(
            id = orderKey,
            key = orderKey,
            label = orderLabel,
            codec = VectorItem(
                index = 0,
                inner = EnumPick(values = orders.map { rawOf(it) }.toSet(), default = Value.Choice(rawOf(orders.first())), lenient = true),
                whole = true,
            ),
            options = orders.map { Option(id = rawOf(it), label = T.orderLabel(it), description = null) },
            visibleWhen = Condition.Eq(key = choiceKey, raw = PlateSettings.CUSTOMIZE),
            modifiedExempt = true,
        )
    }
}
