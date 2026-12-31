package de.crysxd.pocketknife.feature.models

import de.crysxd.pocketknife.core.Strings
import de.crysxd.pocketknife.feature.editor.AddModelItemState
import de.crysxd.pocketknife.feature.editor.AddModelSectionState

/** Names, sizes and origin of each [HandyModel] (built-in models spec AC1, AC4, AC5). */
internal object HandyModelCatalog {
    /** Name of the bundled, compressed file in the app's `models` folder; null = the shape is generated in code. */
    fun bundledFile(model: HandyModel): String? = when (model) {
        HandyModel.Benchy -> "benchy.stlgz"
        HandyModel.VoronCube -> "voron-cube.stlgz"
        HandyModel.FdmTest -> "fdm-test.stlgz"
        HandyModel.OrcaCube -> "orca-cube.stlgz"
        HandyModel.ToleranceTest -> "tolerance-test.stlgz"
        HandyModel.StringHell -> "string-hell.stlgz"
        HandyModel.Cube, HandyModel.Cylinder, HandyModel.Cone, HandyModel.Disc, HandyModel.Torus -> null
    }

    fun name(model: HandyModel): String = when (model) {
        HandyModel.Benchy -> Strings.AddModel.BENCHY
        HandyModel.VoronCube -> Strings.AddModel.VORON_CUBE
        HandyModel.FdmTest -> Strings.AddModel.FDM_TEST
        HandyModel.OrcaCube -> Strings.AddModel.ORCA_CUBE
        HandyModel.ToleranceTest -> Strings.AddModel.TOLERANCE_TEST
        HandyModel.StringHell -> Strings.AddModel.STRING_HELL
        HandyModel.Cube -> Strings.AddModel.CUBE
        HandyModel.Cylinder -> Strings.AddModel.CYLINDER
        HandyModel.Cone -> Strings.AddModel.CONE
        HandyModel.Disc -> Strings.AddModel.DISC
        HandyModel.Torus -> Strings.AddModel.TORUS
    }

    /** Shown on the shapes only. */
    private fun size(model: HandyModel): String? = when (model) {
        HandyModel.Benchy, HandyModel.VoronCube, HandyModel.FdmTest, HandyModel.OrcaCube, HandyModel.ToleranceTest, HandyModel.StringHell -> null
        HandyModel.Cube -> Strings.AddModel.boxSize(x = 20, y = 20, z = 20)
        HandyModel.Cylinder, HandyModel.Cone -> Strings.AddModel.roundSize(diameter = 20, height = 20)
        HandyModel.Disc -> Strings.AddModel.roundSize(diameter = 50, height = 3)
        HandyModel.Torus -> Strings.AddModel.roundSize(diameter = 40, height = 10)
    }

    private fun item(model: HandyModel) = AddModelItemState(
        model = model,
        label = name(model),
        size = size(model),
        accessibilityLabel = size(model)?.let { Strings.AddModel.tileLabel(name = name(model), size = it) } ?: name(model),
    )

    val sections = listOf(
        AddModelSectionState(
            title = Strings.AddModel.SECTION_TEST_MODELS,
            items = listOf(
                HandyModel.Benchy,
                HandyModel.VoronCube,
                HandyModel.FdmTest,
                HandyModel.OrcaCube,
                HandyModel.ToleranceTest,
                HandyModel.StringHell,
            ).map { item(it) },
        ),
        AddModelSectionState(
            title = Strings.AddModel.SECTION_SHAPES,
            items = listOf(HandyModel.Cube, HandyModel.Cylinder, HandyModel.Cone, HandyModel.Disc, HandyModel.Torus).map { item(it) },
        ),
    )
}
