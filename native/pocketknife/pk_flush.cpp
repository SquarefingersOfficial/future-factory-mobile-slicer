// Flush volume matrix from the filament colours, as desktop OrcaSlicer 2.5.2 computes it.
// Ported from Orca's GUI / CLI, which libslic3r does not contain:
// - RGB2HSV: src/slic3r/Utils/ColorSpaceConvert.cpp (the only function FlushVolCalc.cpp needs; the rest of that file uses wx).
// - min_flush_volumes: get_min_flush_volumes, src/slic3r/GUI/Plater.cpp ~1252.
// - the matrix loop: Sidebar::auto_calc_flushing_volumes_internal (Plater.cpp ~7033, GUI; per nozzle min flush + data set) and the CLI
//   (OrcaSlicer.cpp ~3950-4045, which uses nozzle 0's min flush for every nozzle: differs on the H2D's second nozzle, we follow the GUI).
// FlushVolPredictor reads <resources>/flush/flush_data_*.txt; the app writes them there (shared OrcaResources.kt).
#include "pk_flush.hpp"

#include "libslic3r/libslic3r.h"
#include "libslic3r/FlushVolCalc.hpp"
#include "libslic3r/PrintConfig.hpp"

#include <algorithm>
#include <cmath>
#include <string>
#include <vector>

void RGB2HSV(float r, float g, float b, float* h, float* s, float* v)
{
    float Cmax = std::max(std::max(r, g), b);
    float Cmin = std::min(std::min(r, g), b);
    float delta = Cmax - Cmin;

    if (std::abs(delta) < 0.001) {
        *h = 0.f;
    }
    else if (Cmax == r) {
        *h = 60.f * fmod((g - b) / delta, 6.f);
    }
    else if (Cmax == g) {
        *h = 60.f * ((b - r) / delta + 2);
    }
    else {
        *h = 60.f * ((r - g) / delta + 4);
    }

    if (std::abs(Cmax) < 0.001) {
        *s = 0.f;
    }
    else {
        *s = delta / Cmax;
    }

    *v = Cmax;
}

namespace pocketknife {

using namespace Slic3r;

namespace {

int hex_digit(char c)
{
    if (c >= '0' && c <= '9') return c - '0';
    if (c >= 'A' && c <= 'F') return c - 'A' + 10;
    if (c >= 'a' && c <= 'f') return c - 'a' + 10;
    return -1;
}

// BitmapCache::parse_color4: "#RRGGBB" or "#RRGGBBAA"; anything else is opaque black.
void parse_color4(const std::string& s, unsigned char* rgba)
{
    rgba[0] = rgba[1] = rgba[2] = 0;
    rgba[3] = 255;
    if ((s.size() != 7 && s.size() != 9) || s.front() != '#') return;
    const char* c = s.data() + 1;
    for (size_t i = 0; i < s.size() / 2; ++i) {
        const int d1 = hex_digit(*c++), d2 = hex_digit(*c++);
        if (d1 == -1 || d2 == -1) return;
        rgba[i] = (unsigned char)(d1 * 16 + d2);
    }
}

// get_min_flush_volumes (Plater.cpp ~1252), unchanged apart from logging.
std::vector<int> min_flush_volumes(const DynamicPrintConfig& config, size_t nozzle_id)
{
    std::vector<int> extra_flush_volumes;
    const auto* nozzle_volume_opt = config.option<ConfigOptionFloatsNullable>("nozzle_volume");
    const int nozzle_volume_val = nozzle_volume_opt ? (int)nozzle_volume_opt->get_at(nozzle_id) : 0;

    const auto* level_opt = config.option<ConfigOptionInt>("enable_long_retraction_when_cut");
    const int machine_enabled_level = level_opt ? level_opt->value : 0;
    const auto* activated_opt = config.option<ConfigOptionBools>("long_retractions_when_cut");
    const bool machine_activated = activated_opt && nozzle_id < activated_opt->values.size() && activated_opt->values[nozzle_id] == 1;

    const size_t filament_size = config.option<ConfigOptionFloats>("filament_diameter")->values.size();
    std::vector<double> filament_cut(filament_size, 18.0f), printer_cut(filament_size, 18.0f);
    std::vector<unsigned char> filament_long(filament_size, 0);
    if (const auto* o = config.option<ConfigOptionFloats>("filament_retraction_distances_when_cut")) filament_cut = o->values;
    if (const auto* o = config.option<ConfigOptionFloats>("retraction_distances_when_cut")) printer_cut = o->values;
    if (const auto* o = config.option<ConfigOptionBools>("filament_long_retractions_when_cut")) filament_long = o->values;
    filament_cut.resize(filament_size, filament_cut.empty() ? 18.0 : filament_cut.front());
    filament_long.resize(filament_size, filament_long.empty() ? 0 : filament_long.front());
    if (printer_cut.size() <= nozzle_id) printer_cut.resize(nozzle_id + 1, printer_cut.empty() ? 18.0 : printer_cut.back());

    for (size_t idx = 0; idx < filament_size; ++idx) {
        int extra_flush_volume = nozzle_volume_val;
        int retract_length = machine_enabled_level && machine_activated ? printer_cut[nozzle_id] : 0;
        const unsigned char filament_activated = filament_long[idx];
        const double filament_retract_length = filament_cut[idx];
        if (filament_activated == 0)
            retract_length = 0;
        else if (filament_activated == 1 && machine_enabled_level == LongRectrationLevel::EnableFilament) {
            if (!std::isnan(filament_retract_length))
                retract_length = (int)filament_cut[idx];
            else
                retract_length = printer_cut[nozzle_id];
        }
        extra_flush_volume -= PI * 1.75 * 1.75 / 4 * retract_length;
        extra_flush_volumes.emplace_back(extra_flush_volume);
    }
    return extra_flush_volumes;
}

} // namespace

void compute_flush_matrix(DynamicPrintConfig& config)
{
    const size_t n = config.option<ConfigOptionFloats>("filament_diameter")->values.size();
    const auto* nozzle_diameter = config.option<ConfigOptionFloats>("nozzle_diameter");
    const size_t nozzles = nozzle_diameter != nullptr && !nozzle_diameter->values.empty() ? nozzle_diameter->values.size() : 1;
    if (n < 2) return;

    std::vector<std::string> colours = config.option<ConfigOptionStrings>("filament_colour", true)->values;
    colours.resize(n, colours.empty() ? std::string("#FFFFFF") : colours.back());
    auto* is_support = config.option<ConfigOptionBools>("filament_is_support", true);
    if (is_support->values.size() < n) is_support->values.resize(n, false);
    const auto* is_mixed = config.option<ConfigOptionBools>("filament_is_mixed");
    auto mixed = [is_mixed](size_t i) { return is_mixed && i < is_mixed->values.size() && is_mixed->values[i]; };

    // The GUI computes from PresetBundle::full_config() (apply_extruder = true): the printer's variant arrays (nozzle_volume,
    // nozzle_flush_dataset, ...) resolved to one value per extruder, then indexed by extruder id. The engine config is the unresolved
    // full_config(false), so resolve a copy the same way (PresetBundle::full_fff_config ~5601).
    DynamicPrintConfig resolved = config;
    {
        int extruder_count = 1;
        const bool different_extruder = resolved.support_different_extruders(extruder_count);
        std::vector<std::vector<NozzleVolumeType>> nozzle_volume_types;
        const int volume_type_count = resolved.get_extruder_nozzle_volume_count(extruder_count, nozzle_volume_types);
        if (extruder_count > 1 || different_extruder) {
            resolved.update_values_to_printer_extruders(resolved, extruder_count, volume_type_count, nozzle_volume_types,
                                                        printer_options_with_variant_1, "printer_extruder_id", "printer_extruder_variant");
            resolved.update_values_to_printer_extruders(resolved, extruder_count, volume_type_count, nozzle_volume_types,
                                                        printer_options_with_variant_2, "printer_extruder_id", "printer_extruder_variant", 2);
        }
    }
    std::vector<int> dataset(nozzles, 0);
    if (const auto* o = resolved.option<ConfigOptionIntsNullable>("nozzle_flush_dataset"))
        for (size_t e = 0; e < nozzles; ++e) dataset[e] = o->values.empty() ? 0 : o->get_at(e);

    auto* matrix = config.option<ConfigOptionFloats>("flush_volumes_matrix", true);
    matrix->values.assign(n * n * nozzles, 0.);
    auto* multipliers = config.option<ConfigOptionFloats>("flush_multiplier", true);
    multipliers->values.resize(nozzles, 1.);

    for (size_t nozzle = 0; nozzle < nozzles; ++nozzle) {
        const std::vector<int> min_flush = min_flush_volumes(resolved, nozzle);
        for (size_t from = 0; from < n; ++from) {
            unsigned char from_rgba[4];
            parse_color4(colours[from], from_rgba);
            const bool from_support = is_support->get_at(from);
            for (size_t to = 0; to < n; ++to) {
                double volume = 0.;
                if (from != to && !mixed(from) && !mixed(to)) {
                    if (is_support->get_at(to)) {
                        volume = g_flush_volume_to_support;
                    } else {
                        unsigned char to_rgba[4];
                        parse_color4(colours[to], to_rgba);
                        FlushVolCalculator calculator(min_flush[from], g_max_flush_volume, dataset[nozzle]);
                        int v = calculator.calc_flush_vol(from_rgba[3], from_rgba[0], from_rgba[1], from_rgba[2], to_rgba[3], to_rgba[0],
                                                          to_rgba[1], to_rgba[2]);
                        if (from_support) v = std::max(g_min_flush_volume_from_support, v);
                        volume = v;
                    }
                }
                matrix->values[nozzle * n * n + from * n + to] = volume;
            }
        }
    }
}

} // namespace pocketknife
