// Dev tool (not shipped in the app): dumps Orca's option definitions + preset key lists as JSON.
// Run: xcrun simctl spawn <sim-udid> .../pk_dump_options <out.json>   (see tools/profiles/README.md)
#include "libslic3r/PrintConfig.hpp"
#include "libslic3r/Preset.hpp"
#include "libslic3r/libslic3r_version.h"

#include <nlohmann/json.hpp>
#include <cfloat>
#include <fstream>
#include <iostream>

using namespace Slic3r;
using nlohmann::json;

static const char* type_name(ConfigOptionType t)
{
    switch (t) {
    case coFloat: return "float";            case coFloats: return "floats";
    case coInt: return "int";                case coInts: return "ints";
    case coString: return "string";          case coStrings: return "strings";
    case coPercent: return "percent";        case coPercents: return "percents";
    case coFloatOrPercent: return "floatOrPercent"; case coFloatsOrPercents: return "floatsOrPercents";
    case coPoint: return "point";            case coPoints: return "points";
    case coPoint3: return "point3";
    case coBool: return "bool";              case coBools: return "bools";
    case coEnum: return "enum";              case coEnums: return "enums";
    case coPointsGroups: return "pointsGroups"; case coIntsGroups: return "intsGroups";
    default: return "none";
    }
}

static const char* mode_name(ConfigOptionMode m)
{
    switch (m) {
    case comSimple: return "simple";   case comAdvanced: return "advanced";
    case comExpert: return "expert";   case comDevelop: return "develop";
    }
    return "?";
}

int main(int argc, char** argv)
{
    if (argc < 2) { std::cerr << "usage: pk_dump_options <out.json>\n"; return 2; }
    json out;
    out["orca_version"] = SoftFever_VERSION;
    json opts = json::object();
    for (const auto& kv : print_config_def.options) {
        const ConfigOptionDef& d = kv.second;
        json o;
        o["type"] = type_name(d.type);
        o["label"] = d.label;
        o["full_label"] = d.full_label;
        o["category"] = d.category;
        o["tooltip"] = d.tooltip;
        o["sidetext"] = d.sidetext;
        o["mode"] = mode_name(d.mode);
        o["nullable"] = d.default_value && d.default_value->nullable();
        o["readonly"] = d.readonly;
        o["multiline"] = d.multiline;
        o["gui_flags"] = d.gui_flags;
        o["ratio_over"] = d.ratio_over;
        o["cli"] = d.cli;
        if (d.min > -FLT_MAX) o["min"] = d.min;
        if (d.max < FLT_MAX) o["max"] = d.max;
        if (!d.enum_values.empty()) { o["enum_values"] = d.enum_values; o["enum_labels"] = d.enum_labels; }
        if (d.default_value) o["default"] = std::unique_ptr<Slic3r::ConfigOption>(d.create_default_option())->serialize();  // keys_map attached, like Orca
        opts[kv.first] = o;
    }
    out["options"] = opts;
    out["print_keys"] = Preset::print_options();
    out["filament_keys"] = Preset::filament_options();
    out["printer_keys"] = Preset::printer_options();
    std::ofstream f(argv[1]);
    f << out.dump(1);
    std::cout << "options: " << opts.size() << " print: " << Preset::print_options().size()
              << " filament: " << Preset::filament_options().size() << " printer: " << Preset::printer_options().size() << "\n";
    return 0;
}
