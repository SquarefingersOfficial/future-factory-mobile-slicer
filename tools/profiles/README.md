# tools/profiles: Orca option metadata

Generates the complete option list the settings schemas (settings-editor, filaments, printers) are built on.

| Step | Tool | Output |
|---|---|---|
| 1 Definitions: key, type, label, tooltip, unit, min/max, enum values + labels, default, Orca mode, preset key lists | `native/pocketknife/tools/dump_options.cpp` (links libslic3r, runs in the iOS simulator) | `generated/options.json` |
| 2 Layout: page / group / order per Orca tab | `extract_layout.py` (reads `Tab.cpp`) | `generated/layout.json`, `generated/coverage.txt` |
| 2b Kotlin keys: option key -> `OrcaType`, `ratio_over`, preset key sets | `gen_kotlin.py` | `shared/.../settings/schema/OrcaKeys.kt` (committed) |
| 2c Printer rows: Advanced rows of Orca's printer pages + tooltips of all printer options (exclusions with reasons inside) | `gen_printer_rows.py` | `shared/.../settings/printer/PrinterGenerated.kt` (committed) |
| 2d Filament rows: every option of Orca's Filament / Cooling / Advanced pages in Orca's group order + tooltips (exclusions with reasons inside) | `gen_filament_rows.py` (+ `test_gen_filament_rows.py`) | `shared/.../settings/filament/FilamentGenerated.kt` (committed) |
| 3 Print schema: every option of Orca's Quality / Strength / Speed / Support / Others pages (Multimaterial is not shown) as Number / Toggle / Pick / Text / Gcode rows; Orca mode -> Simple / Advanced (develop -> hidden), curation `curation/print.toml` (view, label, min / max, help override, `reason` for hidden), variant vectors via `VectorItem(fill = true)`. Dependencies, warnings and G-code chips stay Kotlin (`settings/print/PrintCuration.kt`) | `gen_print_schema.py` (+ `test_gen_print_schema.py`) | `shared/.../settings/print/PrintGenerated.kt` (committed) |

```bash
cd <repo>/native
source ../tools/xcode_env.sh; export PATH=/opt/homebrew/bin:$PATH
ninja -C build/ios-sim pk_dump_options          # needs the ios-sim tree configured by ./build.sh ios-sim
xcrun simctl spawn 984721AA-37CF-4CD8-9A62-EC14BF66DE6F \
  build/ios-sim/mobile_extra/pk_dump_options.app/pk_dump_options /abs/path/options.json
cd .. && python3 -I tools/profiles/extract_layout.py native/OrcaSlicer/src/slic3r/GUI/Tab.cpp \
  tools/profiles/generated/options.json tools/profiles/generated
python3 -I tools/profiles/gen_kotlin.py     # OrcaKeys.kt; fails on an option type it does not know
python3 -I tools/profiles/gen_printer_rows.py   # PrinterGenerated.kt (needs the printer pages of layout.json)
python3 -I tools/profiles/gen_filament_rows.py  # FilamentGenerated.kt (filament pages of layout.json)
python3 -I tools/profiles/test_gen_filament_rows.py   # every filament page option is a row or excluded
python3 -I tools/profiles/gen_print_schema.py   # PrintGenerated.kt (options.json + layout.json + curation/print.toml); --check = CI style up-to-date test
python3 -I tools/profiles/test_gen_print_schema.py
git diff --stat tools/profiles/generated shared/src/commonMain/kotlin/de/crysxd/pocketknife/settings/schema/OrcaKeys.kt        # after an Orca update: new / changed options show up here
```
Orca modes (`mode` in options.json): simple, advanced, expert (Orca's third user level), develop (only with Orca's
developer mode). Mapping in our app: simple -> Simple, advanced + expert -> Advanced, develop -> not available (hidden).
Result (Orca 2.5.0): 881 definitions; print 394 preset keys (57 simple, 308 advanced, 21 expert, 8 develop),
378 of them placed on pages; filament 152 (60 / 84 / 0 / 8), printer 219 entries, 208 distinct keys (36 / 142 / 11 / 30 before removing the 11 duplicates). Filament and printer
layouts are partial (Setting Overrides, extruder and motion pages are built by other functions in `Tab.cpp`; extend
`BUILDERS` when needed). Dependencies (`ConfigManipulation.cpp`, 225
`toggle_field` calls) are not extracted.

## Profile library (`library/`)
Builds the app's bundled profile library (all Orca vendors' machine / filament / process JSON as an offset-addressed pack, printer
index, compatibility index) from `native/OrcaSlicer/resources/profiles`.
```bash
python3 -I tools/profiles/library/build_library.py native/OrcaSlicer/resources/profiles tools/profiles/generated/options.json tools/profiles/dist/library [--check]
python3 -I tools/profiles/library/tests/test_library.py
```
Outputs `dist/library/*` (committed, bundled as Android assets / iOS folder `library`) and `dist/library-report.txt`.
`library/patches.json` fixes upstream presets that would make a printer fail (missing keys copied from sibling presets, `patches.py`). The build
fails when an entry goes stale. Every patched key that differs from Orca also needs an entry in `library/orca_known_diffs.json`.

## Ground-truth fixtures (`pk_dump_presets`)
Orca's own fully flattened config (`opt_serialize` of every key) for 7 system presets, the reference for the Kotlin flattener tests
(profiles AC3, key set and values). Source `native/pocketknife/tools/dump_presets.cpp`; loader: per vendor
`PresetBundle::load_vendor_configs_from_json(LoadSystem, base = OrcaFilamentLibrary bundle, allow_cache = false)`, the way Orca's own
`src/dev-utils/profile_include_dump.cpp` does it. Regenerate on every Orca bump.
```bash
cd <repo>/native
source ../tools/xcode_env.sh; export PATH=/opt/homebrew/bin:$PATH
ninja -C build/ios-sim pk_dump_presets
xcrun simctl spawn 984721AA-37CF-4CD8-9A62-EC14BF66DE6F \
  build/ios-sim/mobile_extra/pk_dump_presets.app/pk_dump_presets \
  $(cd OrcaSlicer/resources/profiles && pwd -P) $PWD/../shared/src/commonTest/resources/orca-flattened
```
Output `<kind>__<vendor>__<name>.json` = `{kind, vendor, name, config{key: serialized}}`. Presets: BBL P2S 0.4, Prusa MK4 0.4,
Voron 2.4 350 0.4, Creality K1C 0.4 (machine), Bambu PLA Basic @BBL P2S and Bambu ABS @BBL P2S 0.6 nozzle (filament; the ABS one has an
`include`, a parent chain of 3 and a nozzle-specific variant), 0.20mm Standard @BBL P2S (process), plus five review fixtures (percent speeds: Anycubic x2 + RatRig process presets; all-nil vector: Anycubic TPU filament; partly nil machine vectors: Goofoo Velo+ Tool). Edit `kWanted` to add presets.

`pk_dump_presets --all <profiles dir> <out dir>` dumps EVERY instantiable preset of every vendor (JSONL per vendor, scratch dir, never committed) for the
full-library check (`tools/profiles/full_check.sh`). Every difference class the full check found got a fixture in `kWanted`.

Orca behaviour seen in the fixtures (Orca 2.5.0), input for the allowlist:
- Key set = `defaults.json` of the kind **plus one key**: `printer_settings_id` / `filament_settings_id` / `print_settings_id`
  (not in `defaults.json`; value `""` for filament, empty for process, raw for machine when the preset sets it, e.g. Creality `Creality`).
- Bookkeeping keys are **not** in the resolved config: `name`, `type`, `from`, `instantiation`, `setting_id`, `include`, `description`,
  `filament_id` (Orca keeps them on the `Preset` object). `inherits` is present but **always empty** for system presets.
- Vectors of variant keys are padded to the variant count (3 for BBL: `['0']` becomes `0,0,0`), but keys that are not per-variant are
  reduced to **one** element (`slow_down_min_speed ['20','20','20']` becomes `20`; `filament_flush_temp_fast` too). Empty vector
  `extruder_printable_height []` becomes `0`.
- Number formatting: `90.0` becomes `90`, `0.10` becomes `0.1`, `1.0` becomes `1`; `Percent` gets `%` (`bottom_surface_density` `100` becomes `100%`).
- Strings types are quoted and `;`-joined (`"Bambu Lab"`), newlines become a literal `\n`; Points `0.5x0.5` becomes `0.5,0.5`, `0X0` becomes `0x0`;
  `thumbnails` `96x96` becomes `96x96/PNG, 300x300/PNG`.
- Enums / ints with values the build does not accept are **substituted**: `support_ironing_pattern` `zig-zag` becomes `rectilinear`,
  `enable_arc_fitting` `0` becomes `disabled`, `tree_support_wall_count` `-1` becomes `0`.
