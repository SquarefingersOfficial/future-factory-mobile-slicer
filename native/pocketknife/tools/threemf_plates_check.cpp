// Dev tool (not shipped): multi-plate 3MF round trip through the real engine (multi-plate spec AC23 / AC24).
// Build: ninja -C build/ios-sim pk_threemf_plates_check
// Run:   xcrun simctl spawn <sim> build/ios-sim/mobile_extra/pk_threemf_plates_check.app/pk_threemf_plates_check <writable dir>
// Writes <dir>/plates.3mf (kept, inspect with unzip). Exit code 0 = all checks passed.
#include "../pocketknife.h"

#include <nlohmann/json.hpp>
#include <cmath>
#include <fstream>
#include <iostream>
#include <sstream>
#include <vector>

using nlohmann::json;

static int failures = 0;
#define CHECK(cond, msg) do { if (!(cond)) { ++failures; std::cout << "FAIL: " << msg << "\n"; } else std::cout << "ok:   " << msg << "\n"; } while (0)

// 20 mm cube centred on the origin (ASCII STL).
static void write_cube(const std::string& path)
{
    const double v[8][3] = {{-10,-10,-10},{10,-10,-10},{10,10,-10},{-10,10,-10},{-10,-10,10},{10,-10,10},{10,10,10},{-10,10,10}};
    const int f[12][3] = {{0,2,1},{0,3,2},{4,5,6},{4,6,7},{0,1,5},{0,5,4},{1,2,6},{1,6,5},{2,3,7},{2,7,6},{3,0,4},{3,4,7}};
    std::ofstream out(path);
    out << "solid cube\n";
    for (const auto& t : f) {
        out << "facet normal 0 0 0\nouter loop\n";
        for (int i : t) out << "vertex " << v[i][0] << " " << v[i][1] << " " << v[i][2] << "\n";
        out << "endloop\nendfacet\n";
    }
    out << "endsolid cube\n";
}

struct Line { std::string name; double pos[3]; int plate; };

static std::vector<Line> read_manifest(const std::string& path)
{
    std::vector<Line> lines;
    std::ifstream in(path);
    std::string text;
    while (std::getline(in, text)) {
        std::vector<std::string> cells;
        std::stringstream ss(text);
        std::string cell;
        while (std::getline(ss, cell, '\t')) cells.push_back(cell);
        if (cells.size() < 12) { std::cout << "short manifest line: " << text << "\n"; continue; }
        Line l{cells[0], {std::stod(cells[2]), std::stod(cells[3]), std::stod(cells[4])}, std::stoi(cells[11])};
        lines.push_back(l);
    }
    return lines;
}

static bool near(double a, double b) { return std::fabs(a - b) < 1e-3; }

int main(int argc, char** argv)
{
    const std::string dir = argc > 1 ? argv[1] : ".";
    const std::string stl = dir + "/cube.stl", plate_json = dir + "/plate.json", out_3mf = dir + "/plates.3mf";
    write_cube(stl);
    char err[1024] = {0};

    // Objects: A on plate 0, B on plate 1, C (two instances) on plates 2 and 1. Plate 3 stays empty but named.
    json plate = {
        {"plate_names", {"First", "Second", "", "Empty"}},
        // AC38: plate 0 sets every plate option, plate 3 only the spiral vase, the others none.
        {"plate_settings", {
            {{"curr_bed_type", "Textured PEI Plate"}, {"print_sequence", "by object"}, {"spiral_mode", "1"}, {"skirt_start_angle", "-90"},
             {"first_layer_print_sequence", "2,1"}, {"other_layers_print_sequence", "2,2147483646,1,2"}, {"other_layers_print_sequence_nums", "1"}},
            json::object(), json::object(), {{"spiral_mode", "1"}}}},
        {"objects", {
            {{"name", "A"}, {"mesh", stl}, {"instances", {{{"position", {100, 90, 10}}, {"rotation", {0, 0, 0}}, {"scale", {1, 1, 1}}}}}},
            {{"name", "B"}, {"mesh", stl}, {"instances", {{{"position", {50, 60, 10}}, {"rotation", {0, 0, 0}}, {"scale", {1, 1, 1}}, {"plate", 1}}}}},
            {{"name", "C"}, {"mesh", stl}, {"instances", {
                {{"position", {20, 30, 10}}, {"rotation", {0, 0, 0}}, {"scale", {1, 1, 1}}, {"plate", 2}},
                {{"position", {200, 210, 10}}, {"rotation", {0, 0, 0}}, {"scale", {1, 1, 1}}, {"plate", 1}}}}},
        }},
    };
    { std::ofstream(plate_json) << plate.dump(); }
    int rc = pk_export_3mf_plate(dir.c_str(), plate_json.c_str(), nullptr, nullptr, out_3mf.c_str(), err, sizeof(err));
    CHECK(rc == PK_OK, std::string("export rc=") + std::to_string(rc) + " " + err);

    const std::string manifest = dir + "/manifest.tsv", out_dir = dir + "/in";
    rc = pk_load_3mf(dir.c_str(), out_3mf.c_str(), out_dir.c_str(), manifest.c_str(), err, sizeof(err));
    CHECK(rc == PK_OK, std::string("import rc=") + std::to_string(rc) + " " + err);
    if (rc == PK_OK) {
        std::ifstream side(manifest + ".json");
        const json meta = json::parse(side);
        std::cout << "plates: " << meta["plates"].dump() << " source: " << meta["source"] << "\n";
        CHECK(meta["plates"] == json::array({"First", "Second", "", "Empty"}), "plate names in order (4 plates, empty one kept)");
        const json settings = meta["plate_settings"];
        std::cout << "plate_settings: " << settings.dump() << "\n";
        CHECK(settings.is_array() && settings.size() == 4, "plate settings for 4 plates");
        if (settings.is_array() && settings.size() == 4) {
            CHECK(settings[0].value("curr_bed_type", "") == "Textured PEI Plate", "plate 0 bed type");
            CHECK(settings[0].value("print_sequence", "") == "by object", "plate 0 print sequence");
            CHECK(settings[0].value("spiral_mode", "") == "1", "plate 0 spiral vase");
            CHECK(std::stod(settings[0].value("skirt_start_angle", "0")) == -90.0, "plate 0 skirt start angle");
            CHECK(settings[0].value("first_layer_print_sequence", "") == "2,1", "plate 0 first layer order");
            CHECK(settings[0].value("other_layers_print_sequence", "") == "2,2147483646,1,2", "plate 0 other layers order");
            CHECK(settings[0].value("other_layers_print_sequence_nums", "") == "1", "plate 0 other layers range count");
            CHECK(settings[1].empty() && settings[2].empty(), "plates without settings stay empty");
            CHECK(settings[3].size() == 1 && settings[3].value("spiral_mode", "") == "1", "plate 3 only the spiral vase");
        }
        const auto lines = read_manifest(manifest);
        CHECK(lines.size() == 4, "4 instances");
        for (const Line& l : lines) std::cout << "  " << l.name << " plate " << l.plate << " pos " << l.pos[0] << " " << l.pos[1] << " " << l.pos[2] << "\n";
        auto find = [&](const std::string& name, int plate_index, double x, double y) {
            for (const Line& l : lines)
                if (l.name == name && l.plate == plate_index && near(l.pos[0], x) && near(l.pos[1], y) && near(l.pos[2], 10)) return true;
            return false;
        };
        CHECK(find("A", 0, 100, 90), "A on plate 0, plate-local position unchanged");
        CHECK(find("B", 1, 50, 60), "B on plate 1, plate-local position restored");
        CHECK(find("C", 2, 20, 30), "C instance 1 on plate 2, plate-local position restored");
        CHECK(find("C", 1, 200, 210), "C instance 2 on plate 1, plate-local position restored");
    }

    // One-plate export (no plate keys): one plate, no shift.
    json single = {{"objects", {{{"name", "S"}, {"mesh", stl}, {"instances", {{{"position", {100, 90, 10}}, {"rotation", {0, 0, 0}}, {"scale", {1, 1, 1}}}}}}}}};
    { std::ofstream(plate_json) << single.dump(); }
    const std::string single_3mf = dir + "/single.3mf";
    rc = pk_export_3mf_plate(dir.c_str(), plate_json.c_str(), nullptr, nullptr, single_3mf.c_str(), err, sizeof(err));
    CHECK(rc == PK_OK, "single export");
    rc = pk_load_3mf(dir.c_str(), single_3mf.c_str(), out_dir.c_str(), manifest.c_str(), err, sizeof(err));
    CHECK(rc == PK_OK, "single import");
    if (rc == PK_OK) {
        std::ifstream side(manifest + ".json");
        const json meta = json::parse(side);
        const auto lines = read_manifest(manifest);
        CHECK(meta["plates"].size() == 1 && meta["plates"][0] == "", "single plate file reports one unnamed plate");
        CHECK(lines.size() == 1 && lines[0].plate == 0 && near(lines[0].pos[0], 100) && near(lines[0].pos[1], 90), "single plate position unchanged");
    }

    std::cout << (failures == 0 ? "ALL OK" : "FAILURES") << "\n";
    return failures == 0 ? 0 : 1;
}
