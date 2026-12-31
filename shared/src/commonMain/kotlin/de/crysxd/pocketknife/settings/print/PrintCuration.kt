package de.crysxd.pocketknife.settings.print

import de.crysxd.pocketknife.core.Strings.PrintEditor as T
import de.crysxd.pocketknife.settings.filament.FilamentSchema
import de.crysxd.pocketknife.settings.schema.Condition
import de.crysxd.pocketknife.settings.schema.InfoGroups
import de.crysxd.pocketknife.settings.schema.Placeholder
import de.crysxd.pocketknife.settings.schema.Rule
import de.crysxd.pocketknife.settings.schema.formatNumber

/**
 * Hand-written part of the print schema: the dependency rules ported from Orca (hidden rows for
 * `toggle_line`, greyed rows with a hint for `toggle_field`), the three warnings and the G-code chips. Keyed by Orca option key; [PrintGenerated] asks for every row.
 * Which rows look dependent follows Orca's `ConfigManipulation.cpp` (verified against 2.5.0).
 */
internal object PrintCuration {
    /** How a rule acts when its condition does not hold: Orca's `toggle_line` hides the row, `toggle_field` greys it (with a hint). */
    enum class Mode { Hide, Grey }

    /**
     * One Orca `toggle_line` / `toggle_field` call: the [keys] are shown (Hide) or enabled (Grey) only while [whenHolds] holds. Rules
     * are kept in Orca's call order; for one key and mode the later rule wins, as in Orca (the last call sets the state).
     */
    class Dependency(
        val name: String,
        val keys: List<String>,
        val whenHolds: Condition,
        val hint: String?,
        val mode: Mode,
        /** Rule (an off parent hides its rows, where Orca greys them): and-ed with the Orca rule instead of replacing it. */
        val offHides: Boolean = false,
    )

    private fun gt(key: String, n: Double = 0.0) = Condition.Gt(key = key, n = n)

    private fun lt(key: String, n: Double) = Condition.Lt(key = key, n = n)

    private fun eq(key: String, raw: String) = Condition.Eq(key = key, raw = raw)

    private fun oneOf(key: String, vararg raws: String) = Condition.OneOf(key = key, raws = raws.toSet())

    private fun not(c: Condition) = Condition.Not(c)

    private fun all(vararg c: Condition) = Condition.And(c.toList())

    private fun any(vararg c: Condition) = Condition.Or(c.toList())

    /** Never holds: Orca hides the row for every printer the app can slice for (belt printers, Bambu Lab only options). */
    private val never = Condition.Or(emptyList())

    /** A toggle whose default is on: a missing or nil key counts as on, so its dependent rows stay shown. */
    private fun onByDefault(key: String) = any(gt(key), not(Condition.Gt(key = key, n = -1.0)))

    // Orca's derived booleans (`toggle_print_fff_options`). Belt and Bambu Lab printers are not supported: their branches are off.
    private const val PATTERN = "sparse_infill_pattern"
    private val spiral = gt("spiral_mode")
    private val wallLoops = gt("wall_loops")
    private val infill = gt("sparse_infill_density")
    private val topShellLayers = any(gt("top_shell_layers"), all(spiral, gt("bottom_shell_layers", 1.0)))
    private val topShell = all(topShellLayers, gt("top_surface_density"))
    private val bottomShell = gt("bottom_shell_layers")
    private val solidInfill = any(topShellLayers, bottomShell)
    private val centeredSurface = arrayOf("archimedeanchords", "octagramspiral")
    private val centeredFill = arrayOf("concentric", "spiralinset", "archimedeanchords", "octagramspiral")
    private val adaptivePattern = all(infill, lt("sparse_infill_density", 100.0), oneOf(PATTERN, "gyroid", "tpmsd", "tpmsfk"))
    private val adaptiveInfill = all(adaptivePattern, not(eq("adaptive_infill_mode", "disabled")))
    private val skirt = gt("skirt_loops")
    private val brim = not(eq("brim_type", "no_brim"))
    private val raft = gt("raft_layers")

    /** Orca's `have_support_material`: support on, or a raft (a raft uses the support settings). */
    private val supportOn = any(gt("enable_support"), raft)
    private val supportAuto = oneOf("support_type", "normal(auto)", "tree(auto)")
    private val supportIsTree = all(gt("enable_support"), oneOf("support_type", "tree(auto)", "tree(manual)"))
    private val supportOrganic = all(supportIsTree, oneOf("support_style", "organic", "default"))
    private val supportNormalTree = all(supportIsTree, not(oneOf("support_style", "organic", "default")))
    private val supportInterface = any(gt("support_interface_top_layers"), gt("support_interface_bottom_layers"))
    private val supportIroningPossible = any(raft, all(supportOn, gt("support_interface_top_layers")))
    private val supportIroning = all(supportIroningPossible, gt("support_ironing"))
    private val ironing = not(eq("ironing_type", "no ironing"))
    private val arachne = eq("wall_generator", "arachne")
    private val fuzzy = not(eq("fuzzy_skin", "disabled_fuzzy"))
    private val ripple = eq("fuzzy_skin_noise_type", "ripple")
    private val klipper = Condition.ExtraEq(key = "gcode_flavor", raw = "klipper")
    private val marlin2 = Condition.ExtraEq(key = "gcode_flavor", raw = "marlin2")
    private val junctionDeviation = all(marlin2, Condition.ExtraGt(key = "machine_max_junction_deviation", n = 0.0))
    private val hasSeamSlope = all(not(spiral), not(eq("seam_slope_type", "none")))
    private val brimEars = eq("brim_type", "brim_ears")
    private val brimPainted = eq("brim_type", "painted")
    private val multilinePatterns = oneOf(
        PATTERN, "gyroid", "grid", "rectilinear", "tpmsd", "tpmsfk", "crosshatch", "honeycomb", "lateral-honeycomb", "lateral-lattice",
        "concentric", "cubic", "tri-hexagon", "alignedrectilinear", "lightning", "3dhoneycomb", "adaptivecubic", "supportcubic",
        "triangles", "quartercubic", "archimedeanchords", "hilbertcurve", "octagramspiral",
    )
    private val adaptiveCubic = oneOf(PATTERN, "adaptivecubic", "supportcubic")

    /** All rules in Orca's call order (`ConfigManipulation::toggle_print_fff_options`, 2.5.0). Keys without a row are listed in the spec. */
    val dependencies: List<Dependency> = buildList {
        fun hide(name: String, keys: List<String>, shownWhen: Condition) = add(Dependency(name, keys, shownWhen, null, Mode.Hide))
        fun hideOff(name: String, keys: List<String>, shownWhen: Condition) = add(Dependency(name, keys, shownWhen, null, Mode.Hide, offHides = true))
        fun grey(name: String, keys: List<String>, enabledWhen: Condition, hint: String) = add(Dependency(name, keys, enabledWhen, hint, Mode.Grey))

        grey("arc fitting", listOf("enable_arc_fitting"), not(gt("max_volumetric_extrusion_rate_slope")), T.HINT_ARC_FITTING)
        hide(
            "extrusion smoothing",
            listOf("max_volumetric_extrusion_rate_slope_segment_length", "extrusion_rate_smoothing_external_perimeter_only"),
            gt("max_volumetric_extrusion_rate_slope"),
        )
        grey(
            "walls",
            listOf(
                "extra_perimeters_on_overhangs", "ensure_vertical_shell_thickness", "detect_thin_wall", "detect_overhang_wall", "seam_position",
                "staggered_inner_seams", "wall_sequence", "outer_wall_line_width", "inner_wall_speed", "outer_wall_speed", "small_perimeter_speed",
                "small_perimeter_threshold", "gap_infill_speed",
            ),
            wallLoops,
            T.HINT_WALLS,
        )
        hide(
            "sparse infill",
            listOf(
                PATTERN, "infill_combination", "fill_multiline", "infill_direction", "infill_complete_top", "minimum_sparse_infill_area",
                "infill_shift_step", "sparse_infill_rotate_template", "symmetric_infill_y_axis",
            ),
            infill,
        )
        hide("infill anchor", listOf("infill_anchor", "infill_anchor_max"), all(infill, not(oneOf(PATTERN, "concentric", "spiralinset"))))
        hide("combined infill", listOf("infill_combination_max_layer_height"), all(gt("infill_combination"), infill))
        hide("adaptive infill", listOf("adaptive_infill_mode"), adaptivePattern)
        hide("adaptive density", listOf("adaptive_infill_interior_density", "adaptive_infill_gradient"), adaptiveInfill)
        hide("gyroid optimized", listOf("gyroid_optimized"), all(infill, eq(PATTERN, "gyroid"), not(adaptiveInfill)))
        grey("multiline", listOf("fill_multiline"), multilinePatterns, T.HINT_MULTILINE)
        grey("anchor max", listOf("infill_anchor_max"), not(eq(PATTERN, "line")), T.HINT_ANCHOR_MAX)
        grey("anchor", listOf("infill_anchor"), all(not(eq(PATTERN, "line")), gt("infill_anchor_max")), T.HINT_ANCHOR)
        hide("shift step", listOf("infill_shift_step"), oneOf(PATTERN, "crosszag", "lockedzag"))
        hide(
            "locked zag",
            listOf("skeleton_infill_density", "skin_infill_density", "infill_lock_depth", "skin_infill_depth", "skin_infill_line_width", "skeleton_infill_line_width"),
            eq(PATTERN, "lockedzag"),
        )
        hide("symmetric infill", listOf("symmetric_infill_y_axis"), oneOf(PATTERN, "zigzag", "crosszag", "lockedzag"))
        hide("complete top", listOf("infill_complete_top"), all(infill, eq(PATTERN, "3dhoneycomb")))
        hide("spiral vase", listOf("spiral_mode_smooth", "spiral_starting_flow_ratio", "spiral_finishing_flow_ratio"), spiral)
        hide("spiral smoothing", listOf("spiral_mode_max_xy_smoothing"), all(spiral, gt("spiral_mode_smooth")))
        hide(
            "infill smoothing",
            listOf("sparse_infill_smooth_factor"),
            all(
                infill,
                any(
                    oneOf(PATTERN, "hilbertcurve", "octagramspiral", "lightning", "honeycomb", "3dhoneycomb", "concentric", "crosshatch"),
                    all(oneOf(PATTERN, "grid", "triangles", "tri-hexagon", "cubic"), gt("fill_multiline", 1.0)),
                ),
            ),
        )
        grey("top shell", listOf("top_surface_pattern", "top_layer_direction", "top_surface_line_width", "top_surface_speed"), topShell, T.HINT_TOP_SHELL)
        grey("bottom shell", listOf("bottom_surface_pattern", "bottom_layer_direction", "bottom_surface_density"), bottomShell, T.HINT_BOTTOM_SHELL)
        grey("top density", listOf("top_surface_density"), topShellLayers, T.HINT_TOP_LAYERS)
        hide("top expansion", listOf("top_surface_expansion", "top_surface_expansion_margin", "top_surface_expansion_direction"), topShell)
        grey("top expansion value", listOf("top_surface_expansion_margin", "top_surface_expansion_direction"), gt("top_surface_expansion"), T.HINT_TOP_EXPANSION)
        hide(
            "surface center",
            listOf("center_of_surface_pattern"),
            any(all(topShell, oneOf("top_surface_pattern", *centeredSurface)), all(bottomShell, oneOf("bottom_surface_pattern", *centeredSurface))),
        )
        hide(
            "separated infills",
            listOf("separated_infills"),
            not(oneOf(PATTERN, "adaptivecubic", "supportcubic", "lightning", "concentric")),
        )
        hide("top fill order", listOf("top_surface_fill_order"), all(topShell, oneOf("top_surface_pattern", *centeredFill)))
        hide("bottom fill order", listOf("bottom_surface_fill_order"), all(bottomShell, oneOf("bottom_surface_pattern", *centeredFill)))
        grey(
            "infill or shell",
            listOf(
                "infill_direction", "sparse_infill_line_width", "gap_fill_target", "filter_out_gap_fill", "infill_wall_overlap", "bridge_angle",
                "internal_bridge_angle", "relative_bridge_angle", "solid_infill_direction", "solid_infill_rotate_template",
                "internal_solid_infill_pattern", "sparse_infill_speed", "bridge_speed", "internal_bridge_speed",
            ),
            any(infill, solidInfill),
            T.HINT_INFILL_OR_SHELL,
        )
        grey("top thickness", listOf("top_shell_thickness"), all(not(spiral), topShellLayers), T.HINT_SHELL_THICKNESS)
        grey("bottom thickness", listOf("bottom_shell_thickness"), bottomShell, T.HINT_BOTTOM_SHELL)
        grey(
            "acceleration",
            listOf(
                "outer_wall_acceleration", "inner_wall_acceleration", "initial_layer_acceleration", "initial_layer_travel_acceleration",
                "top_surface_acceleration", "travel_acceleration", "bridge_acceleration", "sparse_infill_acceleration",
                "internal_solid_infill_acceleration",
            ),
            gt("default_acceleration"),
            T.HINT_ACCELERATION,
        )
        val jerkKeys = listOf("outer_wall_jerk", "inner_wall_jerk", "initial_layer_jerk", "initial_layer_travel_jerk", "top_surface_jerk", "travel_jerk", "infill_jerk")
        hide("junction deviation row", listOf("default_junction_deviation"), marlin2)
        grey("junction deviation", listOf("default_junction_deviation"), junctionDeviation, T.HINT_JUNCTION_DEVIATION)
        grey("default jerk", listOf("default_jerk"), not(junctionDeviation), T.HINT_JERK_DEFAULT)
        hide("jerk rows", jerkKeys, not(junctionDeviation))
        grey("jerk", jerkKeys, gt("default_jerk"), T.HINT_JERK)
        hide("single loop draft shield", listOf("single_loop_draft_shield"), skirt)
        hideOff("skirt", listOf("skirt_type", "min_skirt_length", "skirt_distance", "skirt_start_angle", "skirt_speed", "draft_shield", "skirt_height"), skirt)
        grey("skirt height", listOf("skirt_height"), not(eq("draft_shield", "enabled")), T.HINT_SKIRT_HEIGHT)
        hideOff("brim", listOf("brim_object_gap", "brim_use_efc_outline", "combine_brims", "brim_flow_ratio", "brim_width"), brim)
        grey("brim width", listOf("brim_width"), not(oneOf("brim_type", "auto_brim", "painted")), T.HINT_BRIM_WIDTH)
        hide("belt brim", listOf("leading_brim_length", "extra_brim_width"), never)
        grey("brim ears", listOf("brim_ears_max_angle", "brim_ears_detection_length"), gt("brim_width"), T.HINT_BRIM_EARS)
        grey("brim ears outer", listOf("brim_ears_outer_only"), any(brimPainted, gt("brim_width")), T.HINT_BRIM_EARS)
        hide("brim ears row", listOf("brim_ears_max_angle", "brim_ears_detection_length"), brimEars)
        hide("brim ears outer row", listOf("brim_ears_outer_only"), any(brimEars, brimPainted))
        hide(
            "elephant foot layers",
            listOf("elefant_foot_compensation_layers"),
            any(gt("elefant_foot_compensation"), lt("elefant_foot_layers_density", 100.0)),
        )
        hideOff(
            "support",
            listOf(
                "support_style", "support_base_pattern", "support_base_pattern_spacing", "support_expansion", "support_angle",
                "support_interface_pattern", "support_interface_top_layers", "support_interface_bottom_layers", "bridge_no_support",
                "max_bridge_length", "support_top_z_distance", "support_bottom_z_distance", "support_type", "support_on_build_plate_only",
                "support_critical_regions_only", "support_object_xy_distance", "support_object_first_layer_gap", "independent_support_layer_height",
                "raft_first_layer_density",
            ),
            supportOn,
        )
        hideOff(
            "support children",
            listOf(
                "support_threshold_angle", "support_threshold_overlap", "support_bottom_interface_spacing", "support_ironing", "support_interface_spacing",
                "raft_first_layer_expansion", "support_remove_small_overhang", "tree_support_wall_count",
            ),
            supportOn,
        )
        hideOff("small support perimeter", listOf("small_support_perimeter_speed", "small_support_perimeter_threshold"), gt("enable_support"))
        grey("threshold angle", listOf("support_threshold_angle"), all(supportOn, supportAuto), T.HINT_THRESHOLD_ANGLE)
        grey(
            "threshold overlap",
            listOf("support_threshold_overlap"),
            all(not(Condition.Or(listOf(gt("support_threshold_angle"), lt("support_threshold_angle", 0.0)))), supportOn, supportAuto),
            T.HINT_THRESHOLD_OVERLAP,
        )
        hide("threshold overlap row", listOf("support_threshold_overlap"), not(supportIsTree))
        hide(
            "normal tree",
            listOf("tree_support_branch_angle", "tree_support_branch_distance", "tree_support_branch_diameter", "tree_support_auto_brim", "tree_support_brim_width"),
            supportNormalTree,
        )
        hide(
            "organic tree",
            listOf(
                "tree_support_branch_angle_organic", "tree_support_branch_distance_organic", "tree_support_branch_diameter_organic",
                "tree_support_angle_slow", "tree_support_tip_diameter", "tree_support_top_rate", "tree_support_branch_diameter_angle",
            ),
            supportOrganic,
        )
        hide("independent layer height", listOf("independent_support_layer_height"), all(supportOn, not(supportOrganic)))
        grey("tree brim", listOf("tree_support_brim_width"), all(supportIsTree, not(gt("tree_support_auto_brim"))), T.HINT_TREE_BRIM)
        hide("max bridge length", listOf("max_bridge_length"), supportIsTree)
        hide("bridge no support", listOf("bridge_no_support"), not(supportIsTree))
        hide("critical regions", listOf("support_critical_regions_only"), all(supportAuto, supportIsTree))
        grey("interface spacing bottom", listOf("support_bottom_interface_spacing"), all(supportOn, supportInterface), T.HINT_SUPPORT_INTERFACE)
        grey("support ironing", listOf("support_ironing"), supportIroningPossible, T.HINT_SUPPORT_IRONING_ON)
        hide("support ironing rows", listOf("support_ironing_pattern", "support_ironing_flow", "support_ironing_spacing"), supportIroning)
        grey("interface spacing", listOf("support_interface_spacing"), all(supportOn, supportInterface, not(supportIroning)), T.HINT_INTERFACE_SPACING)
        grey("small support perimeter", listOf("small_support_perimeter_speed", "small_support_perimeter_threshold"), gt("enable_support"), T.HINT_SUPPORT_ON)
        grey("inner wall width", listOf("inner_wall_line_width"), any(wallLoops, skirt, brim), T.HINT_INNER_WALL_WIDTH)
        hide(
            "raft contact",
            listOf("raft_contact_distance"),
            all(raft, not(all(supportOn, not(Condition.Or(listOf(gt("support_top_z_distance"), lt("support_top_z_distance", 0.0))))))),
        )
        hide("raft expansion row", listOf("raft_expansion"), raft)
        grey(
            "raft expansion",
            listOf("raft_expansion"),
            not(
                all(
                    oneOf("support_type", "tree(auto)", "tree(manual)"),
                    oneOf("support_style", "tree_slim", "tree_strong", "tree_hybrid"),
                ),
            ),
            T.HINT_RAFT_EXPANSION,
        )
        grey(
            "raft first layer expansion",
            listOf("raft_first_layer_expansion"),
            all(supportOn, any(not(supportNormalTree), eq("support_style", "tree_hybrid"), raft)),
            T.HINT_RAFT_FIRST_EXPANSION,
        )
        hide("ironing rows", listOf("ironing_pattern", "ironing_flow", "ironing_spacing", "ironing_angle", "ironing_inset", "ironing_angle_fixed"), ironing)
        grey("ironing angle", listOf("ironing_angle", "ironing_angle_fixed"), all(ironing, eq("ironing_pattern", "rectilinear")), T.HINT_ANGLE_RECTILINEAR)
        hide("ironing speed", listOf("ironing_speed"), any(ironing, supportIroning))
        hide("zaa", listOf("zaa_minimize_perimeter_height", "zaa_min_z", "zaa_dont_alternate_fill_direction"), gt("zaa_enabled"))
        grey("print order", listOf("print_order"), not(eq("print_sequence", "by object")), T.HINT_PRINT_ORDER)
        hide("travel detour", listOf("max_travel_detour_distance"), gt("reduce_crossing_wall"))
        hide(
            "other flow ratios",
            listOf(
                "first_layer_flow_ratio", "outer_wall_flow_ratio", "inner_wall_flow_ratio", "overhang_flow_ratio", "sparse_infill_flow_ratio",
                "internal_solid_infill_flow_ratio", "gap_fill_flow_ratio", "support_flow_ratio", "support_interface_flow_ratio",
            ),
            gt("set_other_flow_ratios"),
        )
        hide(
            "overhang speeds",
            listOf("overhang_1_4_speed", "overhang_2_4_speed", "overhang_3_4_speed", "overhang_4_4_speed", "slowdown_for_curled_perimeters"),
            onByDefault("enable_overhang_speed"),
        )
        hide(
            "fuzzy skin",
            listOf("fuzzy_skin_mode", "fuzzy_skin_noise_type", "fuzzy_skin_point_distance", "fuzzy_skin_thickness", "fuzzy_skin_first_layer"),
            fuzzy,
        )
        hide("fuzzy scale", listOf("fuzzy_skin_scale"), all(not(eq("fuzzy_skin_noise_type", "classic")), fuzzy, not(ripple)))
        hide("fuzzy octaves", listOf("fuzzy_skin_octaves"), all(not(oneOf("fuzzy_skin_noise_type", "classic", "voronoi")), fuzzy, not(ripple)))
        hide("fuzzy persistence", listOf("fuzzy_skin_persistence"), all(oneOf("fuzzy_skin_noise_type", "perlin", "billow"), fuzzy, not(ripple)))
        hide(
            "fuzzy ripple",
            listOf("fuzzy_skin_ripples_per_layer", "fuzzy_skin_ripple_offset", "fuzzy_skin_layers_between_ripple_offset"),
            all(ripple, fuzzy),
        )
        hide(
            "arachne",
            listOf(
                "wall_transition_length", "wall_transition_filter_deviation", "wall_transition_angle", "min_feature_size", "min_length_factor",
                "min_bead_width", "wall_distribution_count", "initial_layer_min_bead_width", "wall_maximum_resolution", "wall_maximum_deviation",
            ),
            arachne,
        )
        grey("thin wall", listOf("detect_thin_wall"), not(arachne), T.HINT_THIN_WALL)
        grey("wipe speed", listOf("wipe_speed"), not(gt("role_based_wipe_speed")), T.HINT_WIPE_SPEED)
        hide("wipe inward", listOf("wipe_inward_distance"), gt("wipe_inward"))
        hide("klipper accel", listOf("accel_to_decel_enable", "accel_to_decel_factor"), klipper)
        hideOff("accel to decel", listOf("accel_to_decel_factor"), gt("accel_to_decel_enable"))
        hide("exclude object", listOf("exclude_object_tolerance"), all(klipper, gt("exclude_object")))
        hide("printable overhang", listOf("make_overhang_printable_angle", "make_overhang_printable_hole_size"), gt("make_overhang_printable"))
        hide("one wall first layer", listOf("only_one_wall_first_layer"), bottomShell)
        hide("one wall top", listOf("only_one_wall_top"), topShellLayers)
        hide(
            "min width top surface",
            listOf("min_width_top_surface"),
            any(all(topShellLayers, gt("only_one_wall_top")), all(gt("min_length_factor", 0.5), arachne)),
        )
        hide("polyhole", listOf("hole_to_polyhole_threshold", "hole_to_polyhole_twisted", "hole_to_polyhole_max_edges"), gt("hole_to_polyhole"))
        hide("unsupported wall last", listOf("unsupported_wall_last"), gt("detect_overhang_wall"))
        hide("overhang reverse", listOf("overhang_reverse"), not(spiral))
        hide("overhang reverse internal", listOf("overhang_reverse_internal_only"), all(not(spiral), gt("overhang_reverse")))
        hide(
            "overhang reverse threshold",
            listOf("overhang_reverse_threshold"),
            all(gt("detect_overhang_wall"), not(spiral), gt("overhang_reverse"), not(gt("overhang_reverse_internal_only"))),
        )
        hide("bambu only", listOf("timelapse_type", "enable_wrapping_detection"), never)
        grey("scarf type", listOf("seam_slope_type"), not(spiral), T.HINT_SEAM_SLOPE)
        hide(
            "scarf joint",
            listOf(
                "seam_slope_conditional", "seam_slope_start_height", "seam_slope_entire_loop", "seam_slope_min_length", "seam_slope_steps",
                "seam_slope_inner_walls", "scarf_joint_speed", "scarf_joint_flow_ratio",
            ),
            hasSeamSlope,
        )
        grey("scarf length", listOf("seam_slope_min_length"), not(gt("seam_slope_entire_loop")), T.HINT_SCARF_LENGTH)
        hide("conditional scarf", listOf("scarf_angle_threshold", "scarf_overhang_threshold"), all(hasSeamSlope, gt("seam_slope_conditional")))
        hide("lateral lattice", listOf("lateral_lattice_angle_1", "lateral_lattice_angle_2"), eq(PATTERN, "lateral-lattice"))
        hide("lightning", listOf("lightning_overhang_angle", "lightning_prune_angle", "lightning_straightening_angle"), eq(PATTERN, "lightning"))
        grey("rotate template", listOf("sparse_infill_rotate_template"), not(adaptiveCubic), T.HINT_ROTATE_TEMPLATE)
        grey(
            "infill direction",
            listOf("infill_direction"),
            all(Condition.Blank("sparse_infill_rotate_template"), not(adaptiveCubic)),
            T.HINT_DIRECTION_TEMPLATE,
        )
        grey("solid direction", listOf("solid_infill_direction"), Condition.Blank("solid_infill_rotate_template"), T.HINT_DIRECTION_TEMPLATE)
        hide("lateral honeycomb", listOf("infill_overhang_angle"), eq(PATTERN, "lateral-honeycomb"))
    }

    private fun lastWins(mode: Mode): Map<String, Dependency> = HashMap<String, Dependency>().also { m ->
        for (d in dependencies) if (d.mode == mode && !d.offHides) for (k in d.keys) m[k] = d
    }

    private val hideByKey = lastWins(Mode.Hide)
    private val greyByKey = lastWins(Mode.Grey)
    private val offHidesByKey: Map<String, List<Condition>> =
        dependencies.filter { it.offHides }.flatMap { d -> d.keys.map { it to d.whenHolds } }.groupBy({ it.first }, { it.second })

    /** Keys that have a rule (the schema test checks each is a row of the schema). */
    val dependencyKeys: Set<String> get() = dependencies.flatMapTo(HashSet()) { it.keys }

    /** Row is shown only while this holds (Orca `toggle_line`); null = always shown. */
    fun visibleWhen(key: String): Condition? {
        val all = listOfNotNull(hideByKey[key]?.whenHolds) + offHidesByKey[key].orEmpty()
        return when (all.size) {
            0 -> null
            1 -> all.single()
            else -> Condition.And(all)
        }
    }

    /** Row is enabled only while this holds (Orca `toggle_field`); null = always enabled. */
    fun enabledWhen(key: String): Condition? = greyByKey[key]?.whenHolds

    fun hint(key: String): String? = greyByKey[key]?.hint

    // ---- options that exist in Orca but cannot be used yet ----

    /**
     * Option values shown greyed with a "Coming soon" subtitle: in Orca they only do something with painted data, which the app cannot
     * create yet (a profile that already stores one keeps it). Orca checks: Brim.cpp (`brim_type == btPainted` = brim ears painted by hand),
     * PrintApply `has_painted_fuzzy_skin` (fuzzy_skin `none` is labelled
     * "Painted only": fuzz only on painted facets, so without paint it equals Disabled).
     */
    val comingSoon: Map<String, Set<String>> = mapOf(
        "brim_type" to setOf("painted"),
        "fuzzy_skin" to setOf("none"),
    )

    /** Subtitle of option [optionId] of Pick row [key] when it cannot be chosen yet (the option is disabled), else null. */
    /** Painting AC29: the manual support types work with painted enforcers; they are enabled and say so in their subtitle. */
    private val manualSupportTypes = setOf("normal(manual)", "tree(manual)")

    /** Subtitle of option [optionId] of Pick row [key]: "Coming soon" (disabled), "Support only where you painted it" (manual support types), else null. */
    fun optionNote(key: String, optionId: String): String? = when {
        optionId in comingSoon[key].orEmpty() -> T.COMING_SOON
        key == "support_type" && optionId in manualSupportTypes -> de.crysxd.pocketknife.core.Strings.Paint.MANUAL_SUPPORT_SUBTITLE
        else -> null
    }

    /** False for the options of [comingSoon]. */
    fun optionEnabled(key: String, optionId: String): Boolean = optionId !in comingSoon[key].orEmpty()

    // ---- G-code rows ----

    /** Chips of a print G-code row (same placeholders as the filament extrusion role G-code). */
    fun placeholders(key: String): List<Placeholder> = if (key == ROLE_GCODE) FilamentSchema.roleChips else emptyList()

    fun infoGroups(key: String): String? = if (key == ROLE_GCODE) InfoGroups.FILAMENT_ROLE else null

    private const val ROLE_GCODE = "process_change_extrusion_role_gcode"

    // ---- warnings (amber note above the first group of the section, never blocks Done) ----

    /** Layer height above 75 % of the nozzle (Quality). The nozzle is the `ratio_over` base of the line width: draft, printer facts. */
    val layerHeightRule = Rule { r ->
        val height = r.number("layer_height") ?: return@Rule null
        val nozzle = r.ratioBase("line_width") ?: return@Rule null
        if (height > nozzle * 0.75) T.warnLayerHeight(height = formatNumber(height), nozzle = formatNumber(nozzle)) else null
    }

    /** Fewer than 3 top shell layers (Strength). */
    val topShellRule = Rule { r ->
        val layers = r.number("top_shell_layers") ?: return@Rule null
        if (layers < 3.0) T.warnTopShell(formatNumber(layers)) else null
    }

    /** Travel speed below the outer wall speed (Speed). */
    val travelSpeedRule = Rule { r ->
        val travel = r.number("travel_speed") ?: return@Rule null
        val wall = r.number("outer_wall_speed") ?: return@Rule null
        if (travel < wall) T.warnTravelSpeed(travel = formatNumber(travel), wall = formatNumber(wall)) else null
    }
}
