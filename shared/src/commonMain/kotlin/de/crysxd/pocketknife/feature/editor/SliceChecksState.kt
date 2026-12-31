package de.crysxd.pocketknife.feature.editor

/**
 * The "Can't slice this plate" sheet (multi-color AC19 to AC23): Orca's validation failed on a multi-color plate. [cards] = the problems
 * left; with none the sheet says "Ready to slice" and offers [sliceLabel]. Dismiss = [EditorViewModel.onCantSliceDismissed].
 */
data class CantSliceState(
    /** "Can't slice this plate" / "Ready to slice". */
    val title: String,
    /** "Fix this before slicing:" / "Fix these 2 things before slicing:" / "All fixed. You can slice now.". */
    val lead: String,
    val cards: List<CantSliceCardState>,
    val doneLabel: String,
    /** "Slice" once every problem is fixed, null while [cards] is not empty. */
    val sliceLabel: String?,
)

/** One problem: [text] in our words (Orca's reason), [hint] below it, [actionLabel] button (null = nothing to do here). */
data class CantSliceCardState(
    val id: String,
    val text: String,
    val hint: String?,
    val actionLabel: String?,
)

/**
 * The "Slice in one color?" sheet a free user sees on Slice with a multi-color plate (multi-color AC44). [rows] = the used slots with
 * what happens to them; [trialLabel] = "Try Pro free for 3 days" (`onSliceGateTrialClicked`), [oneColorLabel] (`onSliceGateOneColorClicked`).
 */
data class SliceGateState(
    val title: String,
    val text: String,
    val rows: List<SliceGateRowState>,
    val trialLabel: String,
    val oneColorLabel: String,
)

data class SliceGateRowState(
    /** Slot number, 1-based. */
    val number: String,
    val color: Long,
    val name: String,
    /** "stays slot 1" / "prints as slot 1". */
    val note: String,
)

/**
 * The extra of a multi-color result (AC25, AC26, AC23a): per slot rows, waste and the number of filament changes. Null on single filament
 * results. [details] is the phone's sheet (state `detailsOpen`), the tablet sidebar lists the same rows inline.
 */
data class ResultDetailsState(
    /** "Filaments". */
    val title: String,
    /** "46 changes". */
    val changes: String,
    val rows: List<ResultRowState>,
    val waste: ResultWasteState?,
    val doneLabel: String,
    val accessibilityLabel: String,
)

data class ResultRowState(
    val number: String,
    val color: Long,
    val name: String,
    /** "4.76 m". */
    val length: String,
    /** "14.2 g". */
    val grams: String,
)

/** "Waste", "Flush 6.1 g · prime tower 3.3 g", "9.4 g". */
data class ResultWasteState(
    val title: String,
    val detail: String,
    val total: String,
)

/** A warning of the result (AC23a, AC26): amber note above the result, [actionLabel] runs `onResultWarningClicked(id)`. */
data class ResultWarningState(
    val id: String,
    val text: String,
    val actionLabel: String?,
)
