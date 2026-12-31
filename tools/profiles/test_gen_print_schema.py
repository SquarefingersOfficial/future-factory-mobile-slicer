"""Tool test of gen_print_schema.py: `python3 -I tools/profiles/test_gen_print_schema.py` (unittest, no pytest)."""
import importlib.util
import json
import os
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("gen_print_schema", os.path.join(HERE, "gen_print_schema.py"))
gen = importlib.util.module_from_spec(spec)
spec.loader.exec_module(gen)

OPTS = {"orca_version": "x", "options": {}}


spec2 = importlib.util.spec_from_file_location("extract_object_keys", os.path.join(HERE, "extract_object_keys.py"))
extract = importlib.util.module_from_spec(spec2)
spec2.loader.exec_module(extract)


def opt(type_="float", mode="advanced", label="Label", **kw):
    d = {"type": type_, "mode": mode, "label": label, "full_label": "", "tooltip": "Tip", "default": "1", "sidetext": "mm",
         "ratio_over": "", "multiline": False, "nullable": False}
    d.update(kw)
    return d


def run(options, curation_text="", pages=None, object_keys=()):
    pages = pages or [{"title": "Quality", "groups": [{"title": "G", "options": [{"key": k, "line": None} for k in options]}]}]
    data = dict(OPTS, options=options)
    return gen.generate(data, {"print": pages}, gen.load_curation(curation_text, text=True), object_keys)


class GenPrintSchemaTest(unittest.TestCase):
    def test_committed_output_is_up_to_date(self):
        self.assertEqual(0, gen.main(["--check"]))

    def test_enum_default_outside_the_list_is_an_error(self):
        with self.assertRaisesRegex(gen.GenError, "enum a: default"):
            run({"a": opt("enum", enum_values=["x", "y"], enum_labels=["X", "Y"], default="z")})

    def test_bool_default_other_than_0_or_1_is_an_error(self):
        with self.assertRaisesRegex(gen.GenError, "bool a: default"):
            run({"a": opt("bool", default="true")})
        run({"a": opt("bool", default="1"), "b": opt("bools", default="0")})

    def test_modes_map_to_views_and_develop_is_hidden(self):
        src, stats = run({"a": opt(mode="simple"), "b": opt(mode="expert"), "c": opt(mode="develop")})
        self.assertEqual({"quality": 2}, stats["fields"])
        self.assertEqual({"quality": 1}, stats["simple"])
        self.assertEqual(1, stats["hidden"])
        self.assertIn('"c" to "Orca mode develop"', src)

    def test_curation_overrides_view_label_help_range(self):
        src, _ = run({"a": opt(tooltip="Click the button")}, '[a]\nview = "simple"\nlabel = "Nice"\nhelp = "Better; text"\nmin = 2\nmax = 9\n')
        self.assertIn('num("a", "Nice", flt(1.0), "mm", 2.0, 9.0, 2, true)', src)
        self.assertIn('Help(text = "Better; text"', src)
        self.assertNotIn("Click the button", src)

    def test_type_rules(self):
        options = {
            "p": opt("percent", sidetext="%", default="15%"),
            "fp": opt("floatOrPercent", sidetext="mm or %", default="400%", ratio_over="nozzle_diameter"),
            "fv": opt("floats", sidetext="mm/s", default="30,30,30"),
            "bv": opt("bools", default="1,1,1"),
            "e": opt("enum", enum_values=["x", "y"], enum_labels=["X", "Y — odd"], default="y"),
            "b": opt("bool", default="1"),
            "i": opt("int", sidetext="layers", default="3"),
            "g": opt("string", multiline=True, default=""),
            "t": opt("string", default=""),
        }
        src, _ = run(options)
        self.assertIn('pct(15.0), "%"', src)
        self.assertIn('fop("nozzle_diameter", 400.0, true), "mm"', src)
        self.assertIn("vflt(30.0)", src)
        self.assertIn("vbln(true)", src)
        self.assertIn('enm(listOf("x", "y"), "y")', src)
        self.assertIn('"Y; odd"', src)  # no em dash in generated text
        self.assertIn("int(3.0)", src)
        self.assertIn('cod("g"', src)
        self.assertIn('txt("t"', src)
        self.assertNotIn("—", src)

    def test_deterministic(self):
        options = {"a": opt(), "b": opt("bool", default="0")}
        self.assertEqual(run(options)[0], run(options)[0])

    def test_failures(self):
        with self.assertRaisesRegex(gen.GenError, "cannot render"):
            run({"a": opt("points")})
        with self.assertRaisesRegex(gen.GenError, "not in options.json"):
            run({"a": opt()}, "[nope]\nview = \"simple\"\n")
        pages = [
            {"title": "Quality", "groups": [{"title": "G", "options": [{"key": "a", "line": None}]}]},
            {"title": "Multimaterial", "groups": [{"title": "M", "options": [{"key": "m", "line": None}]}]},
        ]
        with self.assertRaisesRegex(gen.GenError, "not on a print page"):
            run({"a": opt(), "m": opt()}, "[m]\nview = \"simple\"\n", pages=pages)
        with self.assertRaisesRegex(gen.GenError, "needs a reason"):
            run({"a": opt()}, '[a]\nview = "hidden"\n')
        with self.assertRaisesRegex(gen.GenError, "unknown field"):
            run({"a": opt()}, "[a]\nlable = \"x\"\n")
        with self.assertRaisesRegex(gen.GenError, "view"):
            run({"a": opt()}, '[a]\nview = "expert"\n')
        with self.assertRaisesRegex(gen.GenError, "no label"):
            run({"a": opt(label="")})
        with self.assertRaisesRegex(gen.GenError, "em dash"):
            run({"a": opt()}, '[a]\nhelp = "a — b"\n')
        with self.assertRaisesRegex(gen.GenError, "no values"):
            run({"a": opt("enum", enum_values=[])})
        with self.assertRaisesRegex(gen.GenError, "Orca mode"):
            run({"a": opt(mode="weird")})

    def test_real_inputs_generate_and_hidden_needs_reasons(self):
        opts = json.load(open(os.path.join(gen.GEN, "options.json")))
        layout = json.load(open(os.path.join(gen.GEN, "layout.json")))
        _, stats = gen.generate(opts, layout, gen.load_curation(gen.CURATION))
        self.assertEqual(9, stats["hidden"])
        self.assertEqual({"quality": 7, "strength": 16, "speed": 3, "support": 7, "others": 14}, stats["simple"])

    def test_per_object_keys_follow_the_engine_key_set(self):
        src, stats = run({"a": opt(), "b": opt(), "c": opt(mode="develop")}, object_keys=["a", "c", "zzz"])
        self.assertIn('val objectKeys: Set<String> = setOf("a", "c", "zzz")', src)
        self.assertIn('val perObjectKeys: Set<String> = setOf("a")', src)  # b is not per object, c is hidden
        self.assertEqual(1, stats["perObject"])

    def test_per_object_rows_are_what_orcas_object_tab_offers(self):
        # Orca (Tab.cpp TabPrintObject): m_keys = intersect(Preset::print_options(), PrintObjectConfig + PrintRegionConfig keys), shown where
        # TabPrint::build puts them on a page (Quality / Strength / Speed / Support / Multimaterial / Others), develop options only in
        # Orca's developer mode. Our rows must be exactly that set minus the pages / rows we deliberately do not show (Multimaterial page,
        # single-filament rows with a curation reason).
        opts = json.load(open(os.path.join(gen.GEN, "options.json")))
        layout = json.load(open(os.path.join(gen.GEN, "layout.json")))
        object_keys = json.load(open(gen.OBJECT_KEYS))["keys"]
        src, _ = gen.generate(opts, layout, gen.load_curation(gen.CURATION), object_keys)
        import re
        shown = set(re.findall(r'"(\w+)"', re.search(r"val perObjectKeys: Set<String> = setOf\((.*)\)", src).group(1)))
        placed = {o["key"] for p in layout["print"] for g in p["groups"] for o in g["options"]}
        offered = {k for k in object_keys if k in set(opts["print_keys"]) and k in placed and opts["options"][k]["mode"] != "develop"}
        self.assertEqual(set(), shown - offered, "a row Orca's object tab does not offer")
        missing = offered - shown
        multimaterial = set(re.findall(r'"(\w+)"', re.search(r"val multimaterialKeys[^=]*= listOf\((.*)\)", src).group(1)))
        hidden = set(re.findall(r'^\s+"(\w+)" to ', src[src.index("val hidden: Map"):], re.M))
        self.assertEqual(set(), missing - multimaterial - hidden, "an offered key that is neither a row nor deliberately left out")

    def test_object_keys_json_matches_orca_header(self):
        # Drift test: the committed key set equals the PrintObjectConfig + PrintRegionConfig options of the Orca checkout (skipped without one).
        if not os.path.exists(extract.DEFAULT_HPP):
            self.skipTest("no Orca checkout")
        self.assertEqual(0, extract.main(["--check"]))

    def test_object_keys_extraction(self):
        text = """
PRINT_CONFIG_CLASS_DEFINE(
    PrintObjectConfig,
    ((ConfigOptionFloat,               brim_width))
    // ((ConfigOptionFloat, commented_out))
    ((ConfigOptionEnum<BrimType>,      brim_type))
)
PRINT_CONFIG_CLASS_DEFINE(
    PrintRegionConfig,
    ((ConfigOptionInt, wall_loops)) // trailing
)
PRINT_CONFIG_CLASS_DEFINE(
    PrintConfig,
    ((ConfigOptionFloat, travel_speed))
)
"""
        self.assertEqual({"classes": ["PrintObjectConfig", "PrintRegionConfig"], "keys": ["brim_type", "brim_width", "wall_loops"]}, extract.extract(text))
        with self.assertRaises(extract.ExtractError):
            extract.extract("nothing")

    def test_every_key_of_the_committed_set_is_a_known_option(self):
        keys = json.load(open(os.path.join(gen.GEN, "object_keys.json")))["keys"]
        self.assertEqual(sorted(keys), keys)
        self.assertGreater(len(keys), 250)


if __name__ == "__main__":
    unittest.main()
