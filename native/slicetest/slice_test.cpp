// Minimal headless slice test for libslic3r on Android/iOS.
// Usage: slice_test <out.gcode> [model.stl] [config.json]
#include "libslic3r/libslic3r.h"
#include "libslic3r/Model.hpp"
#include "libslic3r/Print.hpp"
#include "libslic3r/PrintConfig.hpp"
#include "libslic3r/TriangleMesh.hpp"
#include "libslic3r/Utils.hpp"
#include "libslic3r/GCode/GCodeProcessor.hpp"

#include <boost/filesystem.hpp>
#include <chrono>
#include <cstdlib>
#include <cstdio>
#include <iostream>

using namespace Slic3r;

int main(int argc, char** argv)
{
    if (argc < 2) {
        std::cerr << "usage: slice_test <out.gcode> [model.stl] [config.json]\n";
        return 2;
    }
    const std::string out = argv[1];
    auto t0 = std::chrono::steady_clock::now();

    try {
        // App sandbox dirs (on device: app files/cache dir). Orca writes temp G-code here before moving it.
        const char* work = std::getenv("ORCA_WORK_DIR");
        const std::string work_dir = work ? work : "/data/local/tmp/orca";
        boost::filesystem::create_directories(work_dir + "/tmp");
        set_data_dir(work_dir);
        set_temporary_dir(work_dir + "/tmp");
        set_resources_dir(work_dir + "/resources");

        DynamicPrintConfig config;
        config.apply(FullPrintConfig::defaults());

        if (argc >= 4) {
            std::map<std::string, std::string> key_values;
            std::string reason;
            ConfigSubstitutionContext ctx(ForwardCompatibilitySubstitutionRule::Enable);
            if (config.load_from_json(argv[3], ctx, true, key_values, reason) != 0) {
                std::cerr << "config load failed: " << reason << "\n";
                return 3;
            }
        } else {
            config.set_deserialize_strict({
                {"printable_area", "0x0,220x0,220x220,0x220"},
                {"printable_height", "250"},
                {"nozzle_diameter", "0.4"},
                {"layer_height", "0.2"},
                {"initial_layer_print_height", "0.2"},
                {"sparse_infill_density", "15%"},
                {"wall_loops", "2"},
                {"gcode_flavor", "klipper"},
            });
        }
        config.option<ConfigOptionInts>("filament_map", true)->values = {1};
        config.normalize_fdm();

        Model model;
        if (argc >= 3) {
            model = Model::read_from_file(argv[2]);
        } else {
            ModelObject* obj = model.add_object();
            obj->name = "cube";
            obj->add_volume(TriangleMesh(its_make_cube(20., 20., 20.)));
            obj->add_instance();
        }
        for (ModelObject* o : model.objects) {
            if (o->instances.empty()) o->add_instance();
            o->ensure_on_bed();
        }
        model.center_instances_around_point(Vec2d(110., 110.));
        model.add_default_instances();

        Print print;
        print.set_status_callback([](const PrintBase::SlicingStatus& s) {
            if (s.percent >= 0) std::printf("progress %3d%% %s\n", s.percent, s.text.c_str());
        });
        print.apply(model, config);
        std::string err = print.validate().string;
        if (!err.empty()) {
            std::cerr << "validate: " << err << "\n";
            return 4;
        }
        print.process();
        GCodeProcessorResult result;
        std::string path = print.export_gcode(out, &result, nullptr);

        auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - t0).count();
        std::printf("OK exported %s in %lld ms, layers=%zu\n", path.c_str(), (long long) ms, print.objects().front()->layer_count());
        return 0;
    } catch (const std::exception& e) {
        std::cerr << "exception: " << e.what() << "\n";
        return 1;
    }
}
