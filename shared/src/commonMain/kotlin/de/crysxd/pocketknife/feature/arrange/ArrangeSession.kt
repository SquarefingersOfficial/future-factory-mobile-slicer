package de.crysxd.pocketknife.feature.arrange

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.feature.project.ProjectObject
import kotlin.math.abs

/** UI state of the Arrange sheet that is not part of the plate: selection, open panel, step chips (cycle order), lock, lay on face. */
data class ArrangeSession(
    val selectedId: String? = null,
    val panel: ArrangePanel = ArrangePanel.Tools,
    val moveStep: Int = 0,
    val axis: PlateAxis = PlateAxis.Z,
    val rotateStep: Int = 0,
    val scaleStep: Int = 0,
    val keepProportions: Boolean = true,
    val copies: Int = 1,
    /** Lay on face mode is open (AC20). */
    val layOnFace: Boolean = false,
    /** World normal of the picked face region, null = none. */
    val faceNormal: List<Double>? = null,
    /** Numeric field dialog (a tap on a value): which field and the text typed so far. */
    val editField: ArrangeField? = null,
    val editText: String = "",
) {
    val moveStepMm: Double get() = MOVE_STEPS[moveStep % MOVE_STEPS.size]
    val rotateStepDegrees: Double get() = ROTATE_STEPS[rotateStep % ROTATE_STEPS.size]
    val scaleStepPercent: Double get() = SCALE_STEPS[scaleStep % SCALE_STEPS.size]

    companion object {
        val MOVE_STEPS = listOf(10.0, 1.0, 5.0)
        val ROTATE_STEPS = listOf(15.0, 45.0, 90.0, 5.0)
        val SCALE_STEPS = listOf(5.0, 10.0, 25.0)
        const val MAX_COPIES = 50
    }
}

/** Builds the render-ready [ArrangeState] / [LayOnFaceState] from the plate and the session. */
object ArrangeRenderer {

    /** Tools grid columns (painting AC1: Move, Rotate, Scale, Lay on face / Paint, Copy, Cut, Delete). */
    const val TOOLS_PER_ROW = 4

    fun arrange(
        session: ArrangeSession,
        objects: List<ProjectObject>,
        selected: ProjectObject,
        hull: MeshHull?,
        arranging: Boolean = false,
        dotColor: Long = 0xFF808080,
        /** Filament tile (multi-plate AC33), worked out by the view model (slots, names, picker). */
        filament: ArrangeFilamentState,
        /** Pro badge text for Copy (pro.md AC5), null = none. */
        proBadge: String? = null,
        /** One more of the selected model fits (instances.md AC5); null = not worked out yet (tiles stay enabled). */
        room: Boolean? = null,
        /** How many more fit (the Fill bed plan; Copy panel hint and Fill bed label, AC3 / AC4); null = not worked out yet. */
        copyFit: Int? = null,
        /** AC6 note when the model does not fit the bed even alone ([FillPlanner.tooBig]). */
        tooBig: ToolNote? = null,
        /** "Link copies" in the Copy panel (instances.md AC2): on adds clones, off independent copies. */
        linkCopies: Boolean = true,
        /** "Arrange all afterwards" in the Copy panel (AC4). */
        arrangeAfterCopy: Boolean = false,
        /** Fill bed runs: spinner on its button (AC3). */
        filling: Boolean = false,
        /** Painting AC2: the Paint tile is enabled (one object selected, editing allowed). */
        paintEnabled: Boolean = true,
        /** Color painting AC16: the colours the selected object is painted with (its painted slots other than the part slot); null = none. */
        paintedColors: Int? = null,
    ): ArrangeState {
        val panel = session.panel
        val t = selected.transform
        val members = CloneGroups.members(objects, selected)
        val isClone = members.size > 1
        val index = members.indexOfFirst { it.id == selected.id } + 1
        // A full bed only shows the note (the user can still add copies beside the bed or arrange all afterwards);
        // a model too big for the bed even once blocks Copy.
        val multiply = tooBig == null && !arranging
        fun gated(tool: ArrangeTool, label: String) = ArrangeToolState(tool, label, enabled = multiply, badge = proBadge.takeIf { multiply })
        val tools = listOf(
            ArrangeToolState(ArrangeTool.Move, Strings.Arrange.TOOL_MOVE, enabled = true),
            ArrangeToolState(ArrangeTool.Rotate, Strings.Arrange.TOOL_ROTATE, enabled = true),
            ArrangeToolState(ArrangeTool.Scale, Strings.Arrange.TOOL_SCALE, enabled = true),
            ArrangeToolState(ArrangeTool.LayOnFace, Strings.Arrange.TOOL_LAY_ON_FACE, enabled = true),
            ArrangeToolState(
                ArrangeTool.Paint,
                Strings.Arrange.TOOL_PAINT,
                enabled = paintEnabled,
                dot = selected.hasPaint,
                dotLabel = Strings.Paint.TOOL_DOT_A11Y.takeIf { selected.hasPaint },
            ),
            gated(ArrangeTool.Copy, Strings.Arrange.TOOL_COPY),
            ArrangeToolState(ArrangeTool.Cut, Strings.Plates.CUT, enabled = !arranging),
            ArrangeToolState(ArrangeTool.Delete, Strings.Arrange.TOOL_DELETE, enabled = true, destructive = true),
        )
        return ArrangeState(
            title = selected.name,
            countLabel = when {
                isClone -> Strings.Arrange.cloneOf(index, members.size)
                paintedColors != null -> Strings.Paint.paintedWith(paintedColors)
                else -> Strings.MultiColor.partsCount(objects.sumOf { it.parts.size.coerceAtLeast(1) })
            },
            countAccent = isClone,
            settingsSummary = Strings.Arrange.overrides(selected.overrides.size).let { if (isClone) Strings.Arrange.sharedSettings(it, members.size) else it },
            filament = filament,
            panel = panel,
            tools = tools,
            toolRows = tools.chunked(TOOLS_PER_ROW),
            dotColor = dotColor,
            move = if (panel == ArrangePanel.Move && hull != null) {
                val (x, y) = PlateOps.centre(hull, t)
                MovePanelState(
                    xLabel = Strings.Arrange.number(x),
                    yLabel = Strings.Arrange.number(y),
                    stepLabel = Strings.Arrange.step(session.moveStepMm.toInt()),
                    centerLabel = Strings.Arrange.CENTER,
                    xField = ArrangeFieldState(ArrangeField.PositionX, Strings.Arrange.AXIS_X, Strings.Arrange.number(x), Strings.Arrange.POSITION_X),
                    yField = ArrangeFieldState(ArrangeField.PositionY, Strings.Arrange.AXIS_Y, Strings.Arrange.number(y), Strings.Arrange.POSITION_Y),
                )
            } else {
                null
            },
            rotate = if (panel == ArrangePanel.Rotate) {
                fun axis(axis: PlateAxis, label: String, hint: String) = RotateAxisState(
                    axis = axis,
                    label = label,
                    hint = hint,
                    angleLabel = Strings.Arrange.degrees(t.rotation[axis.index]),
                    accent = abs(t.rotation[axis.index]) > 1e-6,
                    active = session.axis == axis,
                )
                RotatePanelState(
                    axes = listOf(
                        axis(PlateAxis.Z, Strings.Arrange.AXIS_Z, Strings.Arrange.HINT_Z),
                        axis(PlateAxis.X, Strings.Arrange.AXIS_X, Strings.Arrange.HINT_X),
                        axis(PlateAxis.Y, Strings.Arrange.AXIS_Y, Strings.Arrange.HINT_Y),
                    ),
                    valueLabel = Strings.Arrange.degrees(t.rotation[session.axis.index]),
                    stepLabel = Strings.Arrange.stepDegrees(session.rotateStepDegrees.toInt()),
                    resetEnabled = t.rotation.any { abs(it) > 1e-6 },
                    resetLabel = Strings.Arrange.RESET_ROTATION,
                    valueField = ArrangeFieldState(ArrangeField.Angle, "", Strings.Arrange.degrees(t.rotation[session.axis.index]), Strings.Arrange.ANGLE),
                )
            } else {
                null
            },
            scale = if (panel == ArrangePanel.Scale && hull != null) {
                val size = PlateOps.size(hull, t)
                ScalePanelState(
                    locked = session.keepProportions,
                    lockLabel = Strings.Arrange.KEEP_PROPORTIONS,
                    uniformLabel = Strings.Arrange.percent(t.scale[0]),
                    axisLabels = t.scale.map { Strings.Arrange.percent(it) },
                    sizeLabels = listOf(size.first, size.second, size.third).map { Strings.Arrange.mm(it) },
                    stepLabel = Strings.Arrange.stepPercent(session.scaleStepPercent.toInt()),
                    resetEnabled = t.scale.any { abs(it - 1.0) > 1e-9 },
                    fitLabel = Strings.Arrange.SCALE_TO_FIT,
                    resetLabel = Strings.Arrange.RESET_SCALE,
                    uniformField = ArrangeFieldState(ArrangeField.Scale, "", Strings.Arrange.percent(t.scale[0]), Strings.Arrange.SCALE_PERCENT),
                    axisFields = listOf(
                        ArrangeFieldState(ArrangeField.ScaleX, Strings.Arrange.AXIS_X, Strings.Arrange.percent(t.scale[0]), Strings.Arrange.SCALE_X),
                        ArrangeFieldState(ArrangeField.ScaleY, Strings.Arrange.AXIS_Y, Strings.Arrange.percent(t.scale[1]), Strings.Arrange.SCALE_Y),
                        ArrangeFieldState(ArrangeField.ScaleZ, Strings.Arrange.AXIS_Z, Strings.Arrange.percent(t.scale[2]), Strings.Arrange.SCALE_Z),
                    ),
                    sizeFields = listOf(
                        ArrangeFieldState(ArrangeField.SizeX, Strings.Arrange.AXIS_X, Strings.Arrange.mm(size.first), Strings.Arrange.SIZE_X),
                        ArrangeFieldState(ArrangeField.SizeY, Strings.Arrange.AXIS_Y, Strings.Arrange.mm(size.second), Strings.Arrange.SIZE_Y),
                        ArrangeFieldState(ArrangeField.SizeZ, Strings.Arrange.AXIS_Z, Strings.Arrange.mm(size.third), Strings.Arrange.SIZE_Z),
                    ),
                )
            } else {
                null
            },
            copyPanel = if (panel == ArrangePanel.Copy) {
                copyPanel(session = session, fit = copyFit, arranging = arranging, clone = linkCopies, filling = filling, arrangeAfter = arrangeAfterCopy)
            } else {
                null
            },
            toolNote = tooBig ?: if (room == false) ToolNote(text = Strings.Arrange.NO_ROOM_NOTE, error = false) else null,
            cloneMenu = if (isClone) {
                CloneMenuState(
                    accessibilityLabel = Strings.Arrange.CLONE_OPTIONS_A11Y,
                    header = Strings.Arrange.cloneMenuHeader(selected.name, index, members.size),
                    makeIndependentLabel = Strings.Arrange.MAKE_INDEPENDENT,
                    makeIndependentSub = Strings.Arrange.MAKE_INDEPENDENT_SUB,
                    deleteAllLabel = Strings.Arrange.deleteAllClones(members.size),
                    deleteOthersLabel = Strings.Arrange.deleteOtherClones(members.size - 1),
                    deleteThisLabel = Strings.Arrange.DELETE_THIS_CLONE,
                )
            } else {
                null
            },
            doneLabel = Strings.Arrange.DONE,
            backToToolsLabel = Strings.Arrange.BACK_TO_TOOLS,
            panelTitle = when (panel) {
                ArrangePanel.Tools -> ""
                ArrangePanel.Move -> Strings.Arrange.TOOL_MOVE
                ArrangePanel.Rotate -> Strings.Arrange.TOOL_ROTATE
                ArrangePanel.Scale -> Strings.Arrange.TOOL_SCALE
                ArrangePanel.Copy -> Strings.Arrange.TOOL_COPY
            },
            labels = ArrangeLabels(
                menuA11y = Strings.Arrange.MODELS_MENU_A11Y,
                settingsLabel = Strings.Arrange.SETTINGS,
                nudgeUpA11y = Strings.Arrange.NUDGE_UP_A11Y,
                nudgeDownA11y = Strings.Arrange.NUDGE_DOWN_A11Y,
                nudgeLeftA11y = Strings.Arrange.NUDGE_LEFT_A11Y,
                nudgeRightA11y = Strings.Arrange.NUDGE_RIGHT_A11Y,
                rotateLeftA11y = Strings.Arrange.ROTATE_LEFT_A11Y,
                rotateRightA11y = Strings.Arrange.ROTATE_RIGHT_A11Y,
                scaleDownA11y = Strings.Arrange.SCALE_DOWN_A11Y,
                scaleUpA11y = Strings.Arrange.SCALE_UP_A11Y,
                copiesLabel = Strings.Arrange.COPIES,
                fewerCopiesA11y = Strings.Arrange.FEWER_COPIES_A11Y,
                moreCopiesA11y = Strings.Arrange.MORE_COPIES_A11Y,
            ),
            fieldDialog = session.editField?.let {
                FieldDialogState(
                    title = fieldTitle(it),
                    text = session.editText,
                    confirmLabel = Strings.Arrange.SET,
                    cancelLabel = Strings.Arrange.CANCEL,
                )
            },
        )
    }

    /** AC4: hint and button follow how many more fit ([fit] null = still being worked out). */
    private fun copyPanel(session: ArrangeSession, fit: Int?, arranging: Boolean, clone: Boolean, filling: Boolean, arrangeAfter: Boolean): CopyPanelState {
        val n = session.copies
        return CopyPanelState(
            copies = n,
            copiesLabel = n.toString(),
            hint = when {
                fit == null -> Strings.Arrange.CALCULATING_COPIES
                fit == 0 -> Strings.Arrange.NO_ROOM
                n > fit -> Strings.Arrange.onlyFit(fit)
                else -> Strings.Arrange.moreFit(fit)
            },
            hintError = fit != null && fit in 1 until n,
            hintBusy = fit == null,
            linkLabel = Strings.Arrange.LINK_COPIES,
            linkSub = if (clone) Strings.Arrange.LINK_ON_SUB else Strings.Arrange.LINK_OFF_SUB,
            linked = clone,
            arrangeLabel = Strings.Arrange.ARRANGE_AFTER_COPY,
            arrangeSub = Strings.Arrange.ARRANGE_AFTER_COPY_SUB,
            arrangeAfter = arrangeAfter,
            minusEnabled = n > 1,
            plusEnabled = n < ArrangeSession.MAX_COPIES,
            // The count follows the stepper 1:1; what does not fit goes beside the bed.
            addLabel = if (clone) Strings.Arrange.addClones(n) else Strings.Arrange.addCopies(n),
            addEnabled = !arranging,
            fillLabel = when {
                filling -> Strings.Arrange.FILLING
                else -> when (fit) {
                    null -> Strings.Arrange.TOOL_FILL_BED
                    0 -> Strings.Arrange.FILL_BED_FULL
                    else -> Strings.Arrange.fillBed(fit)
                }
            },
            fillEnabled = !arranging && fit != 0,
            fillBusy = filling,
        )
    }

    /** The number a field holds right now, as typed text without unit (start value of the field dialog). */
    fun rawValue(field: ArrangeField, session: ArrangeSession, selected: ProjectObject, hull: MeshHull?): String {
        val t = selected.transform
        if (hull == null) return ""
        val (x, y) = PlateOps.centre(hull, t)
        val size = PlateOps.size(hull, t)
        return Strings.Arrange.number(
            when (field) {
                ArrangeField.PositionX -> x
                ArrangeField.PositionY -> y
                ArrangeField.Angle -> t.rotation[session.axis.index]
                ArrangeField.Scale, ArrangeField.ScaleX -> t.scale[0] * 100
                ArrangeField.ScaleY -> t.scale[1] * 100
                ArrangeField.ScaleZ -> t.scale[2] * 100
                ArrangeField.SizeX -> size.first
                ArrangeField.SizeY -> size.second
                ArrangeField.SizeZ -> size.third
            },
        )
    }

    private fun fieldTitle(field: ArrangeField): String = when (field) {
        ArrangeField.PositionX -> Strings.Arrange.POSITION_X
        ArrangeField.PositionY -> Strings.Arrange.POSITION_Y
        ArrangeField.Angle -> Strings.Arrange.ANGLE
        ArrangeField.Scale -> Strings.Arrange.SCALE_PERCENT
        ArrangeField.ScaleX -> Strings.Arrange.SCALE_X
        ArrangeField.ScaleY -> Strings.Arrange.SCALE_Y
        ArrangeField.ScaleZ -> Strings.Arrange.SCALE_Z
        ArrangeField.SizeX -> Strings.Arrange.SIZE_X
        ArrangeField.SizeY -> Strings.Arrange.SIZE_Y
        ArrangeField.SizeZ -> Strings.Arrange.SIZE_Z
    }

    fun layOnFace(session: ArrangeSession): LayOnFaceState {
        val picked = session.faceNormal != null
        return LayOnFaceState(
            title = Strings.Arrange.LAY_TITLE,
            hint = Strings.Arrange.LAY_HINT,
            cardTitle = if (picked) Strings.Arrange.LAY_SELECTED_TITLE else Strings.Arrange.LAY_NONE_TITLE,
            cardText = if (picked) Strings.Arrange.LAY_SELECTED_TEXT else Strings.Arrange.LAY_NONE_TEXT,
            applyLabel = Strings.Arrange.LAY_APPLY,
            applyEnabled = picked,
            cancelLabel = Strings.Arrange.CANCEL,
            resetViewLabel = Strings.Arrange.LAY_RESET_VIEW,
        )
    }
}
