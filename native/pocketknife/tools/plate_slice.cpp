// Dev tool (not shipped): runs pk_slice_plate on a plate file + config JSON, prints the result. Used for the multi-colour feature.
// Run in the iOS simulator:
//   ... pk_plate_slice --export3mf <work dir> <plate.json> <config.json> <overrides file or -> <out.3mf>   (pk_export_3mf_plate)
//   ... pk_plate_slice --load3mf <work dir> <in.3mf> <out dir>   (pk_load_3mf, writes manifest.tsv + manifest.tsv.json)
//   xcrun simctl spawn <sim> .../pk_plate_slice <work dir> <plate.json> <config.json> <overrides file or -> <out.gcode>
//   ... pk_plate_slice --tower <work dir> <plate.json> <config.json> <overrides file or -> <result.json>   (pk_wipe_tower)
//   ... pk_plate_slice --gcode3mf <work dir> <plate.json> <config.json> <overrides file or -> <in.gcode> <out.gcode.3mf> (pk_export_gcode_3mf)
//   ... pk_plate_slice --flush <work dir> <config.json> <overrides file or -> <result.json>   (pk_flush_matrix)
#include "../pocketknife.h"

#include <cstdio>
#include <fstream>
#include <sstream>
#include <string>

static std::string read_overrides(const char* path)
{
    if (std::string(path) == "-") return {};
    std::ifstream in(path);
    std::stringstream ss;
    ss << in.rdbuf();
    return ss.str();
}

int main(int argc, char** argv)
{
    char error[4096] = {0};
    if (argc == 7 && std::string(argv[1]) == "--export3mf") { // <work dir> <plate.json> <config.json> <overrides file or -> <out.3mf> (pk_export_3mf_plate)
        const std::string overrides = read_overrides(argv[5]);
        const int rc = pk_export_3mf_plate(argv[2], argv[3], argv[4], overrides.empty() ? nullptr : overrides.c_str(), argv[6], error, sizeof(error));
        std::printf("rc=%d\n%s\n", rc, error);
        return rc;
    }
    if (argc == 5 && std::string(argv[1]) == "--load3mf") { // <work dir> <in.3mf> <out dir>: manifest in <out dir>/manifest.tsv (+ .json)
        const std::string manifest = std::string(argv[4]) + "/manifest.tsv";
        const int rc = pk_load_3mf(argv[2], argv[3], argv[4], manifest.c_str(), error, sizeof(error));
        std::printf("rc=%d\n%s\n", rc, error);
        return rc;
    }
    if (argc == 7 && std::string(argv[1]) == "--tower") {
        const std::string overrides = read_overrides(argv[5]);
        const int rc = pk_wipe_tower(argv[2], argv[3], argv[4], overrides.empty() ? nullptr : overrides.c_str(), argv[6], error, sizeof(error));
        std::printf("rc=%d\n%s\n", rc, error);
        return rc;
    }
    if (argc == 6 && std::string(argv[1]) == "--flush") {
        const std::string overrides = read_overrides(argv[4]);
        const int rc = pk_flush_matrix(argv[2], argv[3], overrides.empty() ? nullptr : overrides.c_str(), argv[5], error, sizeof(error));
        std::printf("rc=%d\n%s\n", rc, error);
        return rc;
    }
    if (argc == 8 && std::string(argv[1]) == "--gcode3mf") {
        const std::string overrides = read_overrides(argv[5]);
        const int rc = pk_export_gcode_3mf(argv[2], argv[3], argv[4], overrides.empty() ? nullptr : overrides.c_str(), argv[6], nullptr, "N7",
                                           1234, 12.5, 4000., argv[7], error, sizeof(error));
        std::printf("rc=%d\n%s\n", rc, error);
        return rc;
    }
    if (argc != 6) { std::fprintf(stderr, "usage: pk_plate_slice <work> <plate.json> <config.json> <overrides|-> <out.gcode>\n"); return 2; }
    const std::string overrides = read_overrides(argv[4]);
    pk_result result{};
    const int rc = pk_slice_plate(argv[1], argv[2], argv[3], overrides.empty() ? nullptr : overrides.c_str(), argv[5], nullptr, nullptr,
                                  &result, error, sizeof(error));
    std::printf("rc=%d time=%.0fs filament=%.2fg %.0fmm\n%s\n", rc, result.print_time_s, result.filament_g, result.filament_mm, error);
    return rc;
}
