package de.crysxd.pocketknife.settings.print

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.settings.schema.CompiledSchema
import de.crysxd.pocketknife.settings.schema.Navigation
import de.crysxd.pocketknife.settings.schema.Schema
import de.crysxd.pocketknife.settings.schema.View

/**
 * Schema of Model settings (arrange-objects AC24): [Schema.subset] of the print schema over the rows the engine accepts per object
 * ([PrintGenerated.perObjectKeys], generated from Orca's PrintObjectConfig + PrintRegionConfig). Simple = a curated set of six rows,
 * Advanced = every per-object row of the print schema with its sections, help and
 * dependencies. One scrolling list (the Simple rows come from four sections; a section menu would be four one-row pages).
 */
internal object ObjectSettingsSchema {
    /** The Simple rows in display order (all are per-object options in Orca; checked by a test). */
    val simpleKeys: List<String> = Strings.Arrange.MODEL_SETTINGS_LABELS.keys.toList()

    fun build(): Schema = PrintSchema.build().subset(
        navigation = Navigation.Scroll,
        adjust = { f ->
            val key = f.key
            val label = key?.let { Strings.Arrange.MODEL_SETTINGS_LABELS[it] }
            f.withCommon(f.common.with(view = if (key in simpleKeys) View.Simple else View.Advanced, label = label ?: f.label))
        },
        keep = { f -> f.key?.let { it in PrintGenerated.perObjectKeys } == true },
    )

    val compiled: CompiledSchema by lazy { CompiledSchema(build()) }
}
