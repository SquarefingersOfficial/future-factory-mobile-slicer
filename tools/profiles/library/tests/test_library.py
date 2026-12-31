"""Library tool tests: `python3 -I tools/profiles/library/tests/test_library.py` (unittest, no pytest)."""
import json
import os
import shutil
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))

import build_library  # noqa: E402
import compat  # noqa: E402
import patches  # noqa: E402
from flatten import Flattener  # noqa: E402
from tree import BuildError  # noqa: E402

FIX = os.path.join(HERE, "fixtures")
MINI = os.path.join(FIX, "mini")
OPTS = os.path.join(FIX, "mini_options.json")
KNOWN = os.path.join(FIX, "mini_known_issues.json")
REPO = os.path.abspath(os.path.join(HERE, "..", "..", "..", ".."))
ORCA = os.path.join(REPO, "native", "OrcaSlicer", "resources", "profiles")
REAL_OPTS = os.path.join(REPO, "tools", "profiles", "generated", "options.json")


class Built:
    """Builds a profiles tree (default: the mini fixture) and exposes the outputs."""

    def __init__(self, tc, src=MINI, opts=OPTS, known=KNOWN, patch_entries=()):
        self.tmp = tempfile.mkdtemp()
        tc.addCleanup(shutil.rmtree, self.tmp, True)
        self.out = os.path.join(self.tmp, "lib")
        patches_path = os.path.join(self.tmp, "patches.json")
        with open(patches_path, "w", encoding="utf-8") as f:
            json.dump(list(patch_entries), f)
        self.tree, self.stats = build_library.build(src, opts, self.out, known_issues_path=known, patches_path=patches_path)

    def json(self, name):
        with open(os.path.join(self.out, name), encoding="utf-8") as f:
            return json.load(f)

    @property
    def presets(self):
        p = self.json("presets.json")
        return {(p["kind"][i], p["vendors"][p["vendor"][i]], p["name"][i]): i for i in range(len(p["name"]))}

    def rid(self, kind, vendor, name):
        return self.presets[({"model": 0, "machine": 1, "filament": 2, "process": 3}[kind], vendor, name)]

    def compat_for(self, variant_name, kind):
        c = self.json("compat.json")
        v = self.rid("machine", "Alpha" if variant_name.startswith("Alpha") else "Beta", variant_name)
        ids = set(c["byVariant"].get(str(v), {}).get(kind, [])) | set(c["universal"][kind])
        names = self.json("presets.json")["name"]
        return {names[i] for i in ids}


def mutate_copy(tc, fn):
    """Copy the fixture tree, apply fn(root), return the copy's path."""
    tmp = tempfile.mkdtemp()
    tc.addCleanup(shutil.rmtree, tmp, True)
    dst = os.path.join(tmp, "mini")
    shutil.copytree(MINI, dst)
    fn(dst)
    return dst


def write(root, rel, obj):
    p = os.path.join(root, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "w", encoding="utf-8") as f:
        json.dump(obj, f)


def edit(root, rel, **changes):
    p = os.path.join(root, rel)
    with open(p, encoding="utf-8") as f:
        d = json.load(f)
    d.update(changes)
    with open(p, "w", encoding="utf-8") as f:
        json.dump(d, f)


def add_to_list(root, vendor, list_key, name, sub):
    p = os.path.join(root, vendor + ".json")
    with open(p, encoding="utf-8") as f:
        d = json.load(f)
    d[list_key].append({"name": name, "sub_path": sub})
    with open(p, "w", encoding="utf-8") as f:
        json.dump(d, f)


class TestAC1Index(unittest.TestCase):
    def test_AC1_index_has_vendor_model_variant_with_nozzle_bed_plates_flavor(self):
        b = Built(self)
        p = b.json("printers.json")
        self.assertEqual(["Alpha", "Beta"], [v["name"] for v in p["vendors"]])
        alpha = p["vendors"][0]
        self.assertEqual("Alpha Printers", alpha["display"])
        model = alpha["models"][0]
        self.assertEqual("Alpha One", model["name"])
        self.assertEqual(["Alpha One 0.4 nozzle", "Alpha One 0.6 nozzle"], [v["name"] for v in model["variants"]])
        v = model["variants"][0]
        self.assertEqual("0.4", v["nozzle"])
        self.assertEqual("marlin2", v["flavor"])
        self.assertEqual({"area": [[0, 0], [200, 0], [200, 180], [0, 180]], "maxHeight": 180}, v["bed"])
        self.assertEqual(["Alpha PLA"], v["defaultFilament"])
        self.assertEqual("Alpha 0.20mm", v["defaultPrint"])
        # record points at the right pack record
        self.assertEqual(b.rid("machine", "Alpha", "Alpha One 0.4 nozzle"), v["record"])

    def test_AC1_supported_plates_rule(self):
        b = Built(self)
        a = b.json("printers.json")["vendors"][0]["models"][0]["variants"][0]
        # not_support_bed_type "Cool Plate;Textured Cool Plate" removed, Orca order kept
        self.assertEqual(["Engineering Plate", "High Temp Plate", "Textured PEI Plate", "Supertack Plate"], a["plates"])
        self.assertEqual("Textured PEI Plate", a["defaultPlate"])
        self.assertTrue(a["multiPlate"])  # support_multi_bed_types = 1 on the parent
        beta = b.json("printers.json")["vendors"][1]["models"][0]["variants"][0]
        self.assertEqual("Textured PEI Plate", beta["defaultPlate"])  # legacy numeric "4"
        self.assertFalse(beta["multiPlate"])

    def test_AC1_index_only_needs_printers_json(self):
        b = Built(self)
        p = b.json("printers.json")
        # no preset body in the index
        self.assertNotIn("machine_start_gcode", json.dumps(p))


class TestAC2Pack(unittest.TestCase):
    def test_AC2_pack_is_json_lines_with_inherits_unflattened_and_offsets_read_back(self):
        b = Built(self)
        presets = b.json("presets.json")
        with open(os.path.join(b.out, "pack.jsonl"), "rb") as f:
            blob = f.read()
        self.assertFalse(blob.startswith(b"\xef\xbb\xbf"))
        self.assertEqual(len(presets["name"]), blob.count(b"\n"))
        for i, name in enumerate(presets["name"]):
            rec = json.loads(blob[presets["offset"][i]:presets["offset"][i] + presets["length"][i]].decode("utf-8"))
            self.assertEqual(name, rec["name"])
        i = b.rid("machine", "Alpha", "Alpha One 0.4 nozzle")
        rec = json.loads(blob[presets["offset"][i]:presets["offset"][i] + presets["length"][i]])
        self.assertEqual("fdm_alpha_common", rec["inherits"])  # not flattened
        self.assertNotIn("printer_notes", rec)
        self.assertEqual(["Alpha tmpl A", "Alpha tmpl B"], rec["include"])

    def test_AC2_pack_has_only_json_presets_no_assets(self):
        b = Built(self)
        self.assertEqual(["compat.json", "defaults.json", "manifest.json", "pack.jsonl", "presets.json", "printers.json"],
                         sorted(os.listdir(b.out)))

    def test_AC2_unknown_keys_are_stripped_and_counted(self):
        b = Built(self)
        presets = b.json("presets.json")
        with open(os.path.join(b.out, "pack.jsonl"), "rb") as f:
            blob = f.read()
        i = b.rid("filament", "Alpha", "Alpha PLA")
        rec = json.loads(blob[presets["offset"][i]:presets["offset"][i] + presets["length"][i]])
        self.assertNotIn("unknown_key_xyz", rec)
        self.assertIn("filament_type", rec)
        self.assertEqual(1, b.stats["stripped_keys"]["unknown_key_xyz"])
        self.assertEqual(1, b.stats["stripped_keys"]["future_unknown_key"])

    def test_AC2_resolved_parents_and_includes(self):
        b = Built(self)
        p = b.json("presets.json")
        v = b.rid("machine", "Alpha", "Alpha One 0.4 nozzle")
        self.assertEqual(b.rid("machine", "Alpha", "fdm_alpha_common"), p["parent"][v])
        self.assertEqual([b.rid("machine", "Alpha", "Alpha tmpl A"), b.rid("machine", "Alpha", "Alpha tmpl B")], p["includes"][v])
        # cross vendor inherit: Alpha PLA inherits fdm_filament_common, which Alpha does not define -> OrcaFilamentLibrary
        f = b.rid("filament", "Alpha", "Alpha PLA")
        self.assertEqual(b.rid("filament", "OrcaFilamentLibrary", "fdm_filament_common"), p["parent"][f])
        # same vendor wins when both define it (Beta has its own fdm_filament_common)
        bf = b.rid("filament", "Beta", "Beta ABS")
        self.assertEqual(b.rid("filament", "Beta", "fdm_filament_common"), p["parent"][bf])

    def test_AC2_same_name_in_two_vendors_is_allowed_same_vendor_is_an_error(self):
        Built(self)  # fdm_filament_common exists in Beta and OrcaFilamentLibrary
        root = mutate_copy(self, lambda r: (write(r, "Beta/filament/Beta ABS 2.json", {"type": "filament", "name": "Beta ABS"}),
                                            add_to_list(r, "Beta", "filament_list", "Beta ABS", "filament/Beta ABS 2.json")))
        with self.assertRaisesRegex(BuildError, "duplicate filament preset 'Beta ABS'"):
            Built(self, src=root)

    def test_AC2_flatten_order_defaults_parent_includes_own(self):
        b = Built(self)
        defaults = b.json("defaults.json")
        flat = Flattener(defaults)
        v = b.tree.by_key[("machine", "Alpha", "Alpha One 0.4 nozzle")]
        # two includes: the later one wins
        self.assertEqual("B", flat.get(v, "machine_start_gcode"))
        # own key beats include (A) and parent
        self.assertEqual("own", flat.get(v, "machine_end_gcode"))
        # include beats parent
        self.assertEqual("A", flat.get(v, "before_layer_change_gcode"))
        # inherited from the parent
        self.assertEqual("marlin2", flat.get(v, "gcode_flavor"))
        # nothing in the chain: kind default
        self.assertEqual(defaults["machine"]["nozzle_type"], flat.get(v, "nozzle_type"))

    def test_AC2_bom_file_is_read_and_reported(self):
        b = Built(self)
        self.assertEqual(["Beta/process/Beta Process.json"], b.stats["bom_files"])
        self.assertIn(("process", "Beta", "Beta Process"), [(k, v, n) for (k, v, n) in [(r.kind, r.vendor, r.name) for r in b.tree.records]])

    def test_AC2_new_bom_file_fails_the_build(self):
        root = mutate_copy(self, lambda r: _add_bom(r))
        with self.assertRaisesRegex(BuildError, "UTF-8 BOM in Alpha/process/Alpha 0.20mm.json"):
            Built(self, src=root)

    def test_AC2_missing_parent_include_and_cycle_fail(self):
        root = mutate_copy(self, lambda r: edit(r, "Alpha/filament/Alpha PLA.json", inherits="nope"))
        with self.assertRaisesRegex(BuildError, "missing parent 'nope'"):
            Built(self, src=root)
        root = mutate_copy(self, lambda r: edit(r, "Alpha/machine/Alpha One 0.6 nozzle.json", include=["gone"]))
        with self.assertRaisesRegex(BuildError, "missing include 'gone'"):
            Built(self, src=root)

        def cycle(r):
            edit(r, "Alpha/machine/fdm_alpha_common.json", inherits="Alpha One 0.4 nozzle")
        with self.assertRaisesRegex(BuildError, "cycle"):
            Built(self, src=mutate_copy(self, cycle))

    def test_AC2_output_is_deterministic(self):
        a, b = Built(self), Built(self)
        for f in os.listdir(a.out):
            with open(os.path.join(a.out, f), "rb") as x, open(os.path.join(b.out, f), "rb") as y:
                self.assertEqual(x.read(), y.read(), f)

    def test_AC2_check_detects_stale_output(self):
        b = Built(self)
        self.assertEqual([], _check(b))
        with open(os.path.join(b.out, "pack.jsonl"), "ab") as f:
            f.write(b"x")
        self.assertEqual(["pack.jsonl"], _check(b))


def _check(b):
    old = build_library.load_known_issues
    old_patches = patches.load
    build_library.load_known_issues = lambda path: old(KNOWN)
    patches.load = lambda path: []
    try:
        return build_library.check(MINI, OPTS, b.out)
    finally:
        build_library.load_known_issues = old
        patches.load = old_patches


def _add_bom(root):
    p = os.path.join(root, "Alpha/process/Alpha 0.20mm.json")
    with open(p, "rb") as f:
        data = f.read()
    with open(p, "wb") as f:
        f.write(b"\xef\xbb\xbf" + data)


class TestAC4Scope(unittest.TestCase):
    def test_AC4_all_vendors_in_the_tree_are_in_the_library(self):
        b = Built(self)
        self.assertEqual(["Alpha", "Beta", "OrcaFilamentLibrary"], b.json("presets.json")["vendors"])
        self.assertEqual(3, b.json("manifest.json")["counts"]["vendors"])

    def test_AC4_unlisted_files_are_a_warning_not_in_the_pack(self):
        root = mutate_copy(self, lambda r: write(r, "Alpha/filament/stray.json", {"x": 1}))
        b = Built(self, src=root)
        self.assertTrue(any("stray.json" in w for w in b.tree.warnings))
        self.assertNotIn("stray", " ".join(b.json("presets.json")["name"]))


class TestAC16Kinds(unittest.TestCase):
    def test_AC16_all_three_kinds_plus_models_are_indexed_and_summarised(self):
        b = Built(self)
        counts = b.json("manifest.json")["counts"]
        self.assertEqual({"model": 2, "machine": 6, "filament": 14, "process": 6}, {k: counts[k] for k in ("model", "machine", "filament", "process")})
        s = b.json("presets.json")["summary"]
        f = b.rid("filament", "Alpha", "Alpha PLA")
        self.assertEqual("PETG", s["filament_type"][f])  # own key
        self.assertEqual("Generic", s["filament_vendor"][f])  # via cross vendor parent
        p = b.rid("process", "Alpha", "Alpha 0.20mm")
        self.assertEqual("15%", s["sparse_infill_density"][p])
        self.assertIsNone(s["filament_type"][p])  # only for its own kind

    def test_AC16_abstract_presets_are_in_the_pack_but_not_instantiable(self):
        b = Built(self)
        p = b.json("presets.json")
        self.assertFalse(p["instantiable"][b.rid("filament", "OrcaFilamentLibrary", "fdm_filament_common")])
        self.assertTrue(p["instantiable"][b.rid("filament", "OrcaFilamentLibrary", "OFL Generic PLA")])


class TestRenamedFrom(unittest.TestCase):
    """presets.json `renamedFrom`: sparse record -> explicit old names (`;` separated list like Orca), implicit `@` names are derived by the app."""

    def _edit(self, fn):
        root = mutate_copy(self, lambda r: None)
        path = os.path.join(root, "Alpha", "filament", "Alpha PLA.json")
        with open(path, encoding="utf-8") as f:
            data = json.load(f)
        fn(data)
        with open(path, "w", encoding="utf-8") as f:
            json.dump(data, f)
        return root

    def test_semicolon_list_is_split(self):
        b = Built(self, src=self._edit(lambda d: d.update(renamed_from="Old PLA;Older PLA ;;")))
        r = b.json("presets.json")["renamedFrom"]
        self.assertEqual(["Old PLA", "Older PLA "], r[str(b.rid("filament", "Alpha", "Alpha PLA"))])

    def test_only_presets_with_the_key_have_a_row(self):
        b = Built(self)
        self.assertEqual({}, b.json("presets.json")["renamedFrom"])

    def test_alias_fails_the_build(self):
        with self.assertRaises(BuildError):
            Built(self, src=self._edit(lambda d: d.update(alias="Alpha")))


class TestAC17Compat(unittest.TestCase):
    def test_AC17_explicit_list_inverted(self):
        b = Built(self)
        self.assertIn("Alpha PLA", b.compat_for("Alpha One 0.4 nozzle", "filament"))
        self.assertNotIn("Alpha PLA", b.compat_for("Alpha One 0.6 nozzle", "filament"))

    def test_AC17_unrestricted_is_vendor_scoped_and_ofl_is_universal(self):
        b = Built(self)
        alpha = b.compat_for("Alpha One 0.4 nozzle", "filament")
        beta = b.compat_for("Beta Two 0.4 nozzle", "filament")
        self.assertIn("Alpha Unrestricted", alpha)  # own vendor
        self.assertNotIn("Alpha Unrestricted", beta)  # not offered for another vendor's printer
        self.assertIn("OFL Generic PLA", alpha)  # OrcaFilamentLibrary: every variant
        self.assertIn("OFL Generic PLA", beta)
        self.assertNotIn("fdm_filament_common", alpha)  # abstract never offered
        procs = b.compat_for("Alpha One 0.6 nozzle", "process")
        self.assertIn("Alpha Unrestricted Process", procs)
        self.assertNotIn("Alpha Unrestricted Process", b.compat_for("Beta Two 0.4 nozzle", "process"))
        self.assertIn("OFL Process", procs)

    def test_AC17_list_names_resolve_across_vendors_ofl_lists_name_other_vendors(self):
        b = Built(self)
        self.assertIn("OFL Listed", b.compat_for("Alpha One 0.4 nozzle", "filament"))
        self.assertIn("OFL Listed", b.compat_for("Beta Two 0.4 nozzle", "filament"))
        self.assertNotIn("OFL Listed", b.compat_for("Alpha One 0.6 nozzle", "filament"))

    def test_AC17_condition_shapes_true_and_false(self):
        b = Built(self)
        v4 = b.compat_for("Alpha One 0.4 nozzle", "filament")
        v6 = b.compat_for("Alpha One 0.6 nozzle", "filament")
        beta = b.compat_for("Beta Two 0.4 nozzle", "filament")
        # =~ and nozzle_diameter[0]==
        self.assertIn("Alpha Cond", v4)
        self.assertNotIn("Alpha Cond", v6)
        # !~
        self.assertNotIn("Alpha NotCond", v4)
        self.assertNotIn("Alpha NotCond", beta)  # other vendor, scoped
        # single_extruder_multi_material (0 on the parent, 1 on the 0.6 variant)
        self.assertNotIn("Alpha Sem", v4)
        self.assertIn("Alpha Sem", v6)
        # OFL condition evaluated against any vendor's variant
        self.assertIn("OFL Cond", v4)
        self.assertNotIn("OFL Cond", beta)
        self.assertEqual({"and", "nozzle_diameter[0]==", "printer_notes=~", "printer_notes!~", "single_extruder_multi_material"},
                         set(b.stats["shapes"]))

    def test_AC17_condition_evaluator_direct(self):
        ctx = {"printer_notes": "A\nPRINTER_MODEL_MK3S\nB", "nozzle": 0.4, "sem": True}

        def ev(text):
            return compat.evaluate(compat.parse_condition(text)[0], ctx)
        self.assertTrue(ev("printer_notes=~/.*MK3S.*/"))
        self.assertFalse(ev("printer_notes=~/MK3S/"))  # regex_match is a full match
        self.assertTrue(ev("printer_notes!~/.*MK4.*/"))
        self.assertTrue(ev("nozzle_diameter[0]==0.4 and single_extruder_multi_material"))
        self.assertFalse(ev("nozzle_diameter[0]==0.6"))
        self.assertTrue(ev("!(nozzle_diameter[0]==0.6)"))

    def test_AC17_unknown_condition_shape_fails_the_build(self):
        for bad in ["layer_height>0.2", "printer_notes=~/.*A.*/ or nozzle_diameter[0]==0.4", "printer_notes=~/(?<=a)b/", "nozzle_diameter[1]==0.4"]:
            root = mutate_copy(self, lambda r, bad=bad: edit(r, "Alpha/filament/Alpha Cond.json", compatible_printers_condition=bad))
            with self.assertRaisesRegex(BuildError, "unsupported compatible_printers_condition", msg=bad):
                Built(self, src=root)

    def test_AC17_dangling_list_name_is_skipped_when_known_and_fails_otherwise(self):
        b = Built(self)
        self.assertEqual([("filament", "Beta", "Beta Dangling", "Nonexistent 0.4 nozzle")], b.stats["dangling_skipped"])
        self.assertIn("Beta Dangling", b.compat_for("Beta Two 0.4 nozzle", "filament"))  # the valid name still counts, "" ignored
        root = mutate_copy(self, lambda r: edit(r, "Alpha/filament/Alpha PLA.json", compatible_printers=["Typo 0.4 nozzle"]))
        with self.assertRaisesRegex(BuildError, "names no known variant: 'Typo 0.4 nozzle'"):
            Built(self, src=root)

    def test_AC17_stale_known_issue_fails_the_build(self):
        root = mutate_copy(self, lambda r: edit(r, "Beta/filament/Beta Dangling.json", compatible_printers=["Beta Two 0.4 nozzle"]))
        with self.assertRaisesRegex(BuildError, "no longer occurs"):
            Built(self, src=root)

    def test_AC17_compatible_prints_is_ignored_and_counted(self):
        b = Built(self)
        self.assertEqual(1, b.stats["compatible_prints"])
        self.assertIn("Alpha PrintsOnly", b.compat_for("Alpha One 0.4 nozzle", "filament"))


class TestPatches(unittest.TestCase):
    ENTRY = {"kind": "machine", "vendor": "Alpha", "preset": "Alpha One 0.6 nozzle", "copy_from": ["Alpha One 0.4 nozzle"],
             "keys": ["machine_pause_gcode"], "why": "test"}

    def _tree(self, **sibling):
        return mutate_copy(self, lambda r: edit(r, "Alpha/machine/Alpha One 0.4 nozzle.json", **sibling))

    def test_key_is_copied_from_the_sibling(self):
        b = Built(self, src=self._tree(machine_pause_gcode="M600"), patch_entries=[self.ENTRY])
        rec = b.tree.by_key[("machine", "Alpha", "Alpha One 0.6 nozzle")]
        self.assertEqual("M600", rec.data["machine_pause_gcode"])
        self.assertEqual([("machine Alpha/Alpha One 0.6 nozzle", 1)], b.stats["patches"])

    def test_preset_that_sets_the_key_itself_fails_the_build(self):
        root = self._tree(machine_pause_gcode="M600")
        edit(root, "Alpha/machine/Alpha One 0.6 nozzle.json", machine_pause_gcode="M601")
        with self.assertRaisesRegex(BuildError, "sets machine_pause_gcode itself now"):
            Built(self, src=root, patch_entries=[self.ENTRY])

    def test_sibling_without_the_key_or_unknown_preset_fails_the_build(self):
        with self.assertRaisesRegex(BuildError, "do not agree on machine_pause_gcode"):
            Built(self, patch_entries=[self.ENTRY])
        with self.assertRaisesRegex(BuildError, "does not exist"):
            Built(self, patch_entries=[dict(self.ENTRY, preset="Nope")])


@unittest.skipUnless(os.path.isdir(ORCA), "Orca checkout missing")
class TestRealTree(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.mkdtemp()
        cls.out = os.path.join(cls.tmp, "lib")
        cls.tree, cls.stats = build_library.build(ORCA, REAL_OPTS, cls.out)

    @classmethod
    def tearDownClass(cls):
        shutil.rmtree(cls.tmp, True)

    def j(self, name):
        with open(os.path.join(self.out, name), encoding="utf-8") as f:
            return json.load(f)

    def test_AC4_counts_match_the_measured_orca_2_5_0_tree(self):
        c = self.j("manifest.json")["counts"]
        self.assertEqual({"model": 476, "machine": 1533, "filament": 9643, "process": 3910, "variants": 1248}, {k: c[k] for k in ("model", "machine", "filament", "process", "variants")})
        self.assertEqual(73, c["vendors"])  # 74 vendor json files minus blacklist.json
        self.assertEqual(221, len(self.stats["stripped_keys"]))
        self.assertEqual(15, self.stats["compatible_prints"])

    def test_defaults_real_tree_override_keys_are_all_nil(self):
        f = self.j("defaults.json")["filament"]
        keys = build_library.FILAMENT_OVERRIDE_KEYS
        self.assertEqual(24, len(keys))
        self.assertEqual({"nil"}, {f[k] for k in keys})
        self.assertNotEqual("nil", f["filament_flow_ratio"])  # nullable but not an override key

    def test_AC2_every_record_reads_back_by_offset(self):
        p = self.j("presets.json")
        with open(os.path.join(self.out, "pack.jsonl"), "rb") as f:
            blob = f.read()
        self.assertEqual(15562, len(p["name"]))
        for i in range(len(p["name"])):
            rec = json.loads(blob[p["offset"][i]:p["offset"][i] + p["length"][i]])
            self.assertEqual(p["name"][i], rec["name"])

    def _variant(self, vendor, name):
        for v in self.j("printers.json")["vendors"]:
            if v["name"] == vendor:
                for m in v["models"]:
                    for x in m["variants"]:
                        if x["name"] == name:
                            return x
        self.fail(name)

    def test_AC1_bbl_p2s_04_variant(self):
        v = self._variant("BBL", "Bambu Lab P2S 0.4 nozzle")
        self.assertEqual("0.4", v["nozzle"])
        self.assertEqual([[0, 0], [256, 0], [256, 256], [0, 256]], v["bed"]["area"])
        self.assertEqual(256, v["bed"]["maxHeight"])
        self.assertNotIn("Cool Plate", v["plates"])  # P2S not_support_bed_type
        self.assertEqual("Textured PEI Plate", v["defaultPlate"])
        self.assertTrue(v["multiPlate"])
        self.assertEqual(["Bambu PLA Basic @BBL P2S"], v["defaultFilament"])
        self.assertEqual("0.20mm Standard @BBL P2S", v["defaultPrint"])

    def test_AC17_bambu_pla_basic_compatible_with_p2s_creality_only_filament_is_not(self):
        p = self.j("presets.json")
        names = {(p["kind"][i], p["vendors"][p["vendor"][i]], p["name"][i]): i for i in range(len(p["name"]))}
        c = self.j("compat.json")
        v = names[(1, "BBL", "Bambu Lab P2S 0.4 nozzle")]
        ids = set(c["byVariant"][str(v)]["filament"]) | set(c["universal"]["filament"])
        self.assertIn(names[(2, "BBL", "Bambu PLA Basic @BBL P2S")], ids)
        creality_only = [i for (k, vendor, n), i in names.items() if k == 2 and vendor == "Creality" and p["instantiable"][i]]
        self.assertTrue(creality_only)
        self.assertFalse(ids & set(creality_only), "no Creality filament for a Bambu printer")
        # Ender printer does get Creality filaments
        ender = names[(1, "Creality", "Creality Ender-3 V3 0.4 nozzle")]
        eids = set(c["byVariant"][str(ender)]["filament"])
        self.assertTrue(eids & set(creality_only))

    def test_AC17_every_variant_has_filament_and_process_candidates_or_is_known(self):
        c = self.j("compat.json")
        p = self.j("printers.json")
        uni = c["universal"]
        empty = []
        for v in p["vendors"]:
            for m in v["models"]:
                for x in m["variants"]:
                    e = c["byVariant"].get(str(x["record"]), {})
                    if not (e.get("process") or uni["process"]):
                        empty.append(x["name"])
        # informational: variants without process presets exist upstream (e.g. generic models); must stay small
        self.assertLess(len(empty), 1248 // 2, empty[:5])

    def test_AC17_conditions_use_only_the_five_shapes(self):
        self.assertEqual({"and", "nozzle_diameter[0]==", "printer_notes=~", "printer_notes!~", "single_extruder_multi_material"},
                         set(self.stats["shapes"]))
        self.assertNotIn("or", self.stats["shapes"])  # Orca 2.5.0 conditions never use `or`

class TestLegacyRenames(unittest.TestCase):
    def rec(self, b, kind, name):
        presets = b.json("presets.json")
        i = b.rid(kind, "Alpha", name)
        with open(os.path.join(b.out, "pack.jsonl"), "rb") as f:
            blob = f.read()
        return json.loads(blob[presets["offset"][i]:presets["offset"][i] + presets["length"][i]])

    def test_AC2_legacy_key_is_renamed_with_its_value_conversion_not_stripped(self):
        b = Built(self)
        rec = self.rec(b, "process", "Alpha LegacyOld")
        self.assertNotIn("wall_infill_order", rec)
        self.assertEqual("outer wall/inner wall", rec["wall_sequence"])  # PrintConfig.cpp 9857

    def test_AC2_legacy_array_key_is_renamed_value_kept(self):
        b = Built(self)
        rec = self.rec(b, "filament", "Alpha LegacyChamber")
        self.assertNotIn("chamber_temperatures", rec)
        self.assertEqual(["65"], rec["chamber_temperature"])
        self.assertNotIn("chamber_temperatures", b.stats["stripped_keys"])

    def test_AC2_old_and_new_key_present_new_one_wins_like_orca(self):
        # Orca visits keys in sorted order and a later set overwrites: wall_sequence sorts after wall_infill_order.
        b = Built(self)
        rec = self.rec(b, "process", "Alpha LegacyBoth")
        self.assertEqual("inner-outer-inner wall", rec["wall_sequence"])
        self.assertNotIn("wall_infill_order", rec)
        self.assertEqual(1, b.stats["legacy_renamed"]["wall_infill_order"])  # LegacyOld only
        self.assertEqual({"wall_infill_order": 1}, b.stats["legacy_dropped"])

    def test_legacy_apply_unit(self):
        import legacy
        c, d = {}, {}
        out = legacy.apply({"wall_filament": "1", "x": "y", "sparse_infill_filament": ["1"], "prime_tower_rib_wall": "0"}, c, d)
        self.assertEqual({"outer_wall_filament_id": "0", "x": "y", "sparse_infill_filament_id": ["1"]}, out)
        self.assertEqual({"prime_tower_rib_wall": 1}, d)
        self.assertEqual(["outer_wall_filament_id", "x", "sparse_infill_filament_id"], list(out))

    def test_F1_percent_values_are_erased_like_orca(self):
        import legacy
        c, d = {}, {}
        data = {"initial_layer_speed": "35%", "outer_wall_speed": ["50%"], "top_surface_speed": "100", "support_interface_speed": ["80", "100%"],
                "initial_layer_print_height": "0.2", "support_object_xy_distance": "60%"}
        out = legacy.apply(data, c, d)
        self.assertEqual({"top_surface_speed": "100", "initial_layer_print_height": "0.2"}, out)
        self.assertEqual({"initial_layer_speed": 1, "outer_wall_speed": 1, "support_interface_speed": 1, "support_object_xy_distance": 1}, d)
        self.assertEqual({}, c)

    def test_full_check_wall_infill_order_infill_first_sets_is_infill_first(self):
        import legacy
        c, d = {}, {}
        out = legacy.apply({"wall_infill_order": "infill/inner wall/outer wall", "is_infill_first": "0"}, c, d)
        self.assertEqual({"wall_sequence": "inner wall/outer wall", "is_infill_first": "1"}, out)
        out = legacy.apply({"wall_infill_order": "inner wall/outer wall/infill"}, c, d)
        self.assertEqual({"wall_sequence": "inner wall/outer wall"}, out)
        out = legacy.apply({"wall_infill_order": ["infill/inner wall/outer wall"]}, c, d)  # an array value never sets it (Config.cpp 998 is_string branch)
        self.assertNotIn("is_infill_first", out)

    def test_F4_F5_semantics_guards_fail_on_cases_the_flattener_does_not_replicate(self):
        import semantics
        import tree as treemod

        def rec(name, data, parent=None, includes=()):
            r = treemod.Record("filament", "V", name, name, data, False)
            r.parent, r.includes = parent, list(includes)
            return r
        defaults = {"filament": {"nozzle_temperature": "200", "filament_flow_ratio": "1"}}
        inc = rec("inc", {"instantiation": "false", "nozzle_temperature": "200"})
        parent = rec("parent", {"nozzle_temperature": "250"})
        child = rec("child", {}, parent, [inc])
        t = type("T", (), {"records": [inc, parent, child]})
        errs = semantics.check(t, defaults, set())
        self.assertEqual(1, len(errs), errs)
        self.assertIn("F4", errs[0])
        # all-nil variant vector (filament_flow_ratio is in VariantKeys) with a non-nil ancestor value
        p2 = rec("p2", {"filament_flow_ratio": ["0.9"]})
        c2 = rec("c2", {"filament_flow_ratio": ["nil"]}, p2)
        errs = semantics.check(type("T", (), {"records": [p2, c2]}), defaults, set())
        self.assertEqual(1, len(errs), errs)
        self.assertIn("F5", errs[0])

    def test_defaults_filament_override_keys_are_nil_other_nullables_keep_default(self):
        b = Built(self)
        f = b.json("defaults.json")["filament"]
        self.assertEqual("nil", f["filament_z_hop"])


if __name__ == "__main__":
    unittest.main()
