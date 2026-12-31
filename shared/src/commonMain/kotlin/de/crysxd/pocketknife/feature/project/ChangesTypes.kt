package de.crysxd.pocketknife.feature.project

import de.crysxd.pocketknife.core.Strings

/** What a profile list does with the project's changes when the project moves to another profile of that kind (project-changes AC9). */
enum class Carry {
    Transfer,
    Discard,

    /** The new profile has exactly the saved values of the old one (a "Project only" profile was saved): the changes stay as they are. */
    Keep,
}

/** What an event from a profile list does to the project's changes of that kind. */
sealed interface ChangesUpdate {
    data object Keep : ChangesUpdate

    data object Clear : ChangesUpdate

    /** Editor Done: these are the project's changes now (already measured against the saved profile). */
    data class Set(val values: Map<String, String>) : ChangesUpdate
}

enum class SwitchAction { Transfer, Discard, SaveFirst, Cancel }

data class SwitchPromptAction(val action: SwitchAction, val label: String, val destructive: Boolean)

/** One changed setting: [path] = "Section › Group" (empty for [ChangeGroup]s of keys no schema field knows), [value] = "saved → yours", [note] muted ("Same in <new>"), "" = none. */
data class ChangeRow(val label: String, val value: String, val note: String)

/** Rows under one header: a schema section (AC9) or an affected profile (AC10). */
data class ChangeGroup(val title: String, val rows: List<ChangeRow>)

/**
 * "tapped another profile while the project has changes" (AC9) and the auto switch of AC10: one sheet that lists the changes
 * ([groups]) above the [actions]. [canDismiss] = swipe / tap outside answers Cancel (false = no Cancel action, the sheet stays until answered).
 */
data class SwitchPromptState(
    val title: String,
    val message: String,
    val groups: List<ChangeGroup>,
    val actions: List<SwitchPromptAction>,
    val canDismiss: Boolean,
)

/**
 * A profile the open project still runs on (its snapshot) although the saved profile is gone: deleted, or its library preset removed.
 * The owner pushes it into the list of its kind, which shows a "Project only" row for [id] with a Save item (project-changes AC17).
 * [name] = the project's profile name, [values] = the snapshot (without the project's changes).
 */
data class ProjectOnly(val id: String, val name: String, val values: Map<String, String>)

/** The menu's "Discard changes" (AC8): the sheet of [SwitchPromptState] listing the [groups], answered Discard or Cancel only. */
internal fun discardPromptOf(count: Int, name: String, groups: List<ChangeGroup>) = SwitchPromptState(
    title = Strings.Changes.discardTitle(count = count, name = name),
    message = Strings.Changes.DISCARD_MESSAGE,
    groups = groups,
    canDismiss = true,
    actions = listOf(
        SwitchPromptAction(SwitchAction.Discard, Strings.Changes.DISCARD, destructive = true),
        SwitchPromptAction(SwitchAction.Cancel, Strings.Changes.CANCEL, destructive = false),
    ),
)
