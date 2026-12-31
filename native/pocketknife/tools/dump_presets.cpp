// Dev tool (not shipped in the app): writes Orca's own fully flattened config (opt_serialize of every key)
// for a fixed list of system presets. Ground truth for the Kotlin flattener tests.
// Run: xcrun simctl spawn <sim-udid> .../pk_dump_presets <profiles dir> <out dir>   (see tools/profiles/README.md)
// Full mode: pk_dump_presets --all <profiles dir> <out dir> writes every system preset of every vendor as one JSONL file per
// vendor (`<vendor>.jsonl`, lines `{kind, vendor, name, config}`) for the full-library check (tools/profiles/full_check.sh),
// plus `_failures.txt` (vendor load errors). Output is a scratch dir, never committed.
//
// Loader: per vendor, like Orca's own dev tool (src/dev-utils/profile_include_dump.cpp): OrcaFilamentLibrary first as
// inheritance base, then the vendor with LoadSystem against it. allow_cache = false so no .opc files are read or written.
#include "libslic3r/Preset.hpp"
#include "libslic3r/PresetBundle.hpp"
#include "libslic3r/Utils.hpp"

#include <boost/filesystem.hpp>
#include <nlohmann/json.hpp>
#include <fstream>
#include <iostream>
#include <map>

using namespace Slic3r;
using nlohmann::json;
namespace fs = boost::filesystem;

struct Wanted { Preset::Type type; const char* kind; const char* vendor; const char* name; };

static const Wanted kWanted[] = {
    { Preset::TYPE_PRINTER,  "machine",  "BBL",      "Bambu Lab P2S 0.4 nozzle" },
    { Preset::TYPE_PRINTER,  "machine",  "Prusa",    "Prusa MK4 0.4 nozzle" },
    { Preset::TYPE_PRINTER,  "machine",  "Voron",    "Voron 2.4 350 0.4 nozzle" },
    { Preset::TYPE_PRINTER,  "machine",  "Creality", "Creality K1C 0.4 nozzle" },
    { Preset::TYPE_FILAMENT, "filament", "BBL",      "Bambu PLA Basic @BBL P2S" },
    { Preset::TYPE_FILAMENT, "filament", "BBL",      "Bambu ABS @BBL P2S 0.6 nozzle" },
    { Preset::TYPE_PRINT,    "process",  "BBL",      "0.20mm Standard @BBL P2S" },
    // Review fixtures: `%` values that handle_legacy erases (support_interface_speed 100% over parent 80,
    // support_object_xy_distance 60% over 0.35; initial_layer_speed 50% over 45; internal_solid_infill_speed 100% over 200),
    // all-nil non-override vector (filament_flush_temp), partially nil machine vectors (nozzle_type / nozzle_volume).
    { Preset::TYPE_PRINT,    "process",  "Anycubic", "0.08mm HighDetail @Anycubic Kobra 3 0.4 nozzle" },
    { Preset::TYPE_PRINT,    "process",  "Anycubic", "0.15mm Optimal @Anycubic Kobra2" },
    { Preset::TYPE_PRINT,    "process",  "Ratrig",   "0.20mm Quality @RatRig V-Core 4 0.4" },
    { Preset::TYPE_FILAMENT, "filament", "Anycubic", "Anycubic TPU for ACE @Anycubic Kobra S1 Max 0.8 nozzle" },
    { Preset::TYPE_PRINTER,  "machine",  "Goofoo",   "Goofoo Velo+ Tool 0.4" },
    // Full-library check classes (tools/profiles/full_check.sh): multi-extruder machine with single_extruder_multi_material 0,
    // its child (variant keys padded to the parent's variant count), `infill_anchor "2,5"`, is_infill_first from wall_infill_order, thumbnails with a
    // colour suffix, Points without `x` / with spaces, a backslash-n in a String, a printable_area that needs exact printf rounding.
    { Preset::TYPE_PRINTER,  "machine",  "Creality",   "Creality Sermoon D3 Pro 0.4 nozzle" },
    { Preset::TYPE_PRINTER,  "machine",  "WonderMaker", "WonderMaker ZR Ultra S 0.4 nozzle" },
    { Preset::TYPE_PRINT,    "process",  "Prusa",      "0.05mm Detail @MINIIS" },
    { Preset::TYPE_PRINT,    "process",  "Creality",   "0.16mm Optimal @Creality Sermoon V1" },
    { Preset::TYPE_PRINTER,  "machine",  "Elegoo",     "Elegoo Neptune 3 Max 0.4 nozzle" },
    { Preset::TYPE_PRINTER,  "machine",  "Flashforge", "Flashforge Guider 2s 0.4 nozzle" },
    { Preset::TYPE_PRINTER,  "machine",  "Qidi",       "Qidi X-Max 4 0.4 nozzle" },
    { Preset::TYPE_PRINTER,  "machine",  "Creality",   "Creality Ender-3 V3 SE 0.4 nozzle" },
    { Preset::TYPE_PRINTER,  "machine",  "SeeMeCNC",   "SeeMeCNC RostockMAX v3.2 0.4 nozzle" },
};

static std::string sanitize(const std::string& s)
{
    std::string r;
    for (char c : s) r += (isalnum((unsigned char) c) || c == '.' || c == '-' || c == '_') ? c : '_';
    return r;
}

// Every system preset of every vendor directory, compact JSONL per vendor. Load failures are recorded per vendor, never abort.
static int dump_all(const std::string& dir, const fs::path& out_dir, const ForwardCompatibilitySubstitutionRule rule)
{
    std::vector<std::string> vendors;
    for (fs::directory_iterator it(dir), end; it != end; ++it)
        if (fs::is_directory(it->path()) && fs::exists(fs::path(dir) / (it->path().filename().string() + ".json")))
            vendors.push_back(it->path().filename().string());
    std::sort(vendors.begin(), vendors.end());

    PresetBundle library;
    library.load_vendor_configs_from_json(dir, PresetBundle::ORCA_FILAMENT_LIBRARY, PresetBundle::LoadSystem, rule, nullptr, false);
    std::ofstream failures((out_dir / "_failures.txt").string());
    if (library.error_count() != 0) failures << PresetBundle::ORCA_FILAMENT_LIBRARY << ": load errors " << library.error_count() << "\n";

    size_t total = 0;
    for (const std::string& vendor : vendors) {
        try {
            PresetBundle own;
            PresetBundle* bundle = &library;
            if (vendor != PresetBundle::ORCA_FILAMENT_LIBRARY) {
                own.load_vendor_configs_from_json(dir, vendor, PresetBundle::LoadSystem, rule, &library, false);
                if (own.error_count() != 0) failures << vendor << ": load errors " << own.error_count() << "\n";
                bundle = &own;
            }
            std::ofstream file((out_dir / (sanitize(vendor) + ".jsonl")).string());
            size_t count = 0;
            const struct { const PresetCollection* coll; const char* kind; } colls[] = {
                { &bundle->printers, "machine" }, { &bundle->filaments, "filament" }, { &bundle->prints, "process" } };
            for (const auto& c : colls) {
                for (const Preset& p : c.coll->get_presets()) {
                    // a vendor bundle also holds the OrcaFilamentLibrary presets it was loaded against; the vendor's own name may differ from its directory
                    if (!p.is_system || p.is_default || !p.vendor) continue;
                    if (vendor != PresetBundle::ORCA_FILAMENT_LIBRARY && p.vendor->name == PresetBundle::ORCA_FILAMENT_LIBRARY) continue;
                    json cfg = json::object();
                    std::vector<std::string> keys = p.config.keys();
                    std::sort(keys.begin(), keys.end());
                    for (const std::string& k : keys) cfg[k] = p.config.opt_serialize(k);
                    json o;
                    o["kind"] = c.kind; o["vendor"] = vendor; o["name"] = p.name; o["config"] = cfg;
                    file << o.dump() << "\n";
                    ++count;
                }
            }
            total += count;
            std::cout << vendor << ": " << count << " presets\n";
        } catch (const std::exception& e) {
            failures << vendor << ": exception " << e.what() << "\n";
            std::cerr << vendor << ": exception " << e.what() << "\n";
        }
    }
    std::cout << "total " << total << " presets\n";
    return 0;
}


// Multi-filament ground truth: the config desktop Orca hands to Print::apply for one printer, one
// process and N filaments, i.e. Plater's `preset_bundle->full_config(false[, f_maps, f_volume_maps])` (Plater.cpp ~11435).
// Project state is set like the GUI does when filaments are added: filament_presets + filament_colour, then set_num_filaments
// (resizes the maps, colour arrays and flush matrix). Output: one JSON object {key: opt_serialize} of every key.
//   pk_dump_presets --full-config <profiles dir> <out.json> <vendor> <printer> <process> <#c1,#c2,...> <filament 1> [<filament 2> ...]
static int dump_full_config(const std::string& dir, const fs::path& out_file, int argc, char** argv,
                            const ForwardCompatibilitySubstitutionRule rule)
{
    const std::string vendor = argv[4], printer = argv[5], process = argv[6], colours_arg = argv[7];
    std::vector<std::string> filaments(argv + 8, argv + argc);
    std::vector<std::string> colours;
    for (size_t start = 0;;) {
        const size_t comma = colours_arg.find(',', start);
        colours.push_back(colours_arg.substr(start, comma == std::string::npos ? std::string::npos : comma - start));
        if (comma == std::string::npos) break;
        start = comma + 1;
    }
    if (colours.size() != filaments.size()) { std::cerr << "need one colour per filament\n"; return 2; }

    PresetBundle library;
    library.load_vendor_configs_from_json(dir, PresetBundle::ORCA_FILAMENT_LIBRARY, PresetBundle::LoadSystem, rule, nullptr, false);
    PresetBundle b;
    b.load_vendor_configs_from_json(dir, vendor, PresetBundle::LoadSystem, rule, &library, false);
    if (b.error_count() != 0) std::cerr << "warning: " << vendor << " load errors: " << b.error_count() << "\n";

    auto select = [](PresetCollection& coll, const std::string& name, const char* what) {
        if (coll.find_preset(name, false) == nullptr) { std::cerr << "NOT FOUND: " << what << " " << name << "\n"; return false; }
        coll.select_preset_by_name(name, true);
        return true;
    };
    if (!select(b.printers, printer, "printer") || !select(b.prints, process, "process")) return 1;
    for (const std::string& f : filaments)
        if (b.filaments.find_preset(f, false) == nullptr) { std::cerr << "NOT FOUND: filament " << f << "\n"; return 1; }
    b.filaments.select_preset_by_name(filaments.front(), true);

    const unsigned n = unsigned(filaments.size());
    b.filament_presets = filaments;
    b.project_config.option<ConfigOptionStrings>("filament_colour")->values = colours;
    b.set_num_filaments(n);   // same n: keeps presets and colours, resizes maps + flush matrix, update_multi_material_filament_presets()
    if (b.filament_presets.size() > n) {
        // Tool changer: update_multi_material_filament_presets() padded the presets to the tool count (copies of the last one). The GUI
        // shows that many slots; give the padded slots the last colour and resize the parallel arrays like adding filaments does.
        const unsigned padded = unsigned(b.filament_presets.size());
        b.project_config.option<ConfigOptionStrings>("filament_colour")->values.resize(padded, colours.back());
        b.set_num_filaments(padded);
    }

    DynamicPrintConfig out;
    if (b.get_printer_extruder_count() > 1) {
        // Plater: f_maps = PartPlate::get_real_filament_maps(project_config) (the project's filament_map for a fresh plate),
        // f_volume_maps = get_default_nozzle_volume_types_for_filaments(f_maps).
        std::vector<int> f_maps = b.project_config.option<ConfigOptionInts>("filament_map")->values;
        std::vector<int> f_volume_maps = b.get_default_nozzle_volume_types_for_filaments(f_maps);
        out = b.full_config(false, f_maps, f_volume_maps);
    } else {
        out = b.full_config(false);
    }
    json cfg = json::object();
    std::vector<std::string> keys = out.keys();
    std::sort(keys.begin(), keys.end());
    for (const std::string& k : keys) cfg[k] = out.opt_serialize(k);
    json o;
    o["vendor"] = vendor; o["printer"] = printer; o["process"] = process; o["filaments"] = filaments; o["colours"] = colours;
    o["filament_presets"] = b.filament_presets; o["config"] = cfg;
    std::ofstream(out_file.string()) << o.dump(1) << "\n";
    std::cout << out_file.filename().string() << ": " << keys.size() << " keys, " << b.filament_presets.size() << " filaments\n";
    return 0;
}

int main(int argc, char** argv)
{
    if (argc >= 2 && std::string(argv[1]) == "--full-config") {
        if (argc < 9) {
            std::cerr << "usage: pk_dump_presets --full-config <profiles dir> <out.json> <vendor> <printer> <process> <#c1,#c2,...> <filament>...\n";
            return 2;
        }
        const std::string dir = argv[2];
        const fs::path out_file = argv[3];
        if (out_file.has_parent_path()) fs::create_directories(out_file.parent_path());
        set_data_dir(dir);
        set_resources_dir(fs::path(dir).parent_path().string());
        return dump_full_config(dir, out_file, argc, argv, ForwardCompatibilitySubstitutionRule::EnableSilent);
    }
    const bool all = argc >= 2 && std::string(argv[1]) == "--all";
    if (argc < (all ? 4 : 3)) { std::cerr << "usage: pk_dump_presets [--all] <profiles dir> <out dir>\n"; return 2; }
    const std::string dir = argv[all ? 2 : 1];
    const fs::path out_dir = argv[all ? 3 : 2];
    fs::create_directories(out_dir);
    set_data_dir(dir);
    set_resources_dir(fs::path(dir).parent_path().string());

    const auto rule = ForwardCompatibilitySubstitutionRule::EnableSilent;
    if (all) return dump_all(dir, out_dir, rule);
    PresetBundle library;
    library.load_vendor_configs_from_json(dir, PresetBundle::ORCA_FILAMENT_LIBRARY, PresetBundle::LoadSystem, rule, nullptr, false);
    if (library.error_count() != 0) { std::cerr << "OrcaFilamentLibrary load errors\n"; return 1; }

    std::map<std::string, PresetBundle> bundles;
    int failures = 0;
    for (const Wanted& w : kWanted) {
        auto it = bundles.find(w.vendor);
        if (it == bundles.end()) {
            it = bundles.emplace(std::piecewise_construct, std::forward_as_tuple(w.vendor), std::forward_as_tuple()).first;
            it->second.load_vendor_configs_from_json(dir, w.vendor, PresetBundle::LoadSystem, rule, &library, false);
            if (it->second.error_count() != 0) std::cerr << "warning: " << w.vendor << " load errors: " << it->second.error_count() << "\n";
        }
        PresetBundle& b = it->second;
        const PresetCollection& coll = w.type == Preset::TYPE_PRINTER ? static_cast<const PresetCollection&>(b.printers)
                                     : w.type == Preset::TYPE_FILAMENT ? b.filaments : b.prints;
        const Preset* found = nullptr;
        for (const Preset& p : coll.get_presets())
            if (p.is_system && p.name == w.name) { found = &p; break; }
        if (!found) { std::cerr << "NOT FOUND: " << w.kind << " " << w.vendor << " / " << w.name << "\n"; ++failures; continue; }
        json cfg = json::object();
        std::vector<std::string> keys = found->config.keys();
        std::sort(keys.begin(), keys.end());
        for (const std::string& k : keys) cfg[k] = found->config.opt_serialize(k);
        json o;
        o["kind"] = w.kind; o["vendor"] = w.vendor; o["name"] = w.name; o["config"] = cfg;
        const fs::path file = out_dir / (std::string(w.kind) + "__" + sanitize(w.vendor) + "__" + sanitize(w.name) + ".json");
        std::ofstream(file.string()) << o.dump(2) << "\n";
        std::cout << file.filename().string() << ": " << keys.size() << " keys\n";
    }
    return failures ? 1 : 0;
}
