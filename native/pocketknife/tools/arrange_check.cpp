// Dev tool (not shipped): runs pk_arrange scenarios in the iOS simulator (feasibility check).
// Build: ninja -C build/ios-sim pk_arrange_check; run: xcrun simctl spawn <sim> build/ios-sim/mobile_extra/pk_arrange_check.app/pk_arrange_check <tmp dir>
#include "../pocketknife.h"

#include "libslic3r/Utils.hpp"
#include <nlohmann/json.hpp>
#include <chrono>
#include <cmath>
#include <fstream>
#include <iostream>

using nlohmann::json;

static json square(double x, double y, double s) { return json::array({{x, y}, {x + s, y}, {x + s, y + s}, {x, y + s}}); }

static json run(const std::string& dir, const json& request, double* ms = nullptr)
{
    const std::string req = dir + "/req.json", res = dir + "/res.json";
    { std::ofstream(req) << request.dump(); }
    char err[512] = {0};
    const auto t0 = std::chrono::steady_clock::now();
    const int rc = pk_arrange(req.c_str(), res.c_str(), err, sizeof(err));
    if (ms) *ms = std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - t0).count();
    if (rc != 0) { std::cout << "rc=" << rc << " " << err << "\n"; return json(); }
    std::ifstream in(res);
    return json::parse(in);
}

static void dump(const char* name, const json& r) { std::cout << name << ": " << r.dump() << "\n"; }

int main(int argc, char** argv)
{
    const std::string dir = argc > 1 ? argv[1] : ".";
    if (getenv("PK_ARRANGE_DEBUG")) Slic3r::set_logging_level(5);
    const json bed = square(0, 0, 256);
    {   // 6 movable squares
        json items = json::array();
        for (int i = 0; i < 6; ++i) items.push_back({{"id", "m" + std::to_string(i)}, {"hull", square(0, 0, 20)}, {"fixed", false}});
        dump("six", run(dir, {{"bed", bed}, {"excluded", json::array()}, {"spacing", 6.0}, {"allow_rotation", false}, {"items", items}}));
    }
    {   // fixed item + excluded region + one movable
        json items = json::array();
        items.push_back({{"id", "f"}, {"hull", square(118, 118, 20)}, {"fixed", true}});
        for (int i = 0; i < 6; ++i) items.push_back({{"id", "m" + std::to_string(i)}, {"hull", square(0, 0, 20)}, {"fixed", false}});
        dump("fixed+excl", run(dir, {{"bed", bed}, {"excluded", json::array({square(0, 0, 40)})}, {"spacing", 6.0}, {"allow_rotation", false}, {"items", items}}));
    }
    {   // too large
        json items = json::array({{{"id", "big"}, {"hull", square(0, 0, 300)}, {"fixed", false}}, {{"id", "ok"}, {"hull", square(0, 0, 20)}, {"fixed", false}}});
        dump("big", run(dir, {{"bed", bed}, {"excluded", json::array()}, {"spacing", 6.0}, {"allow_rotation", false}, {"items", items}}));
    }
    {   // circular bed
        json circle = json::array();
        for (int i = 0; i < 64; ++i) circle.push_back({100 + 100 * std::cos(i * M_PI / 32), 100 + 100 * std::sin(i * M_PI / 32)});
        json items = json::array();
        for (int i = 0; i < 6; ++i) items.push_back({{"id", "m" + std::to_string(i)}, {"hull", square(0, 0, 30)}, {"fixed", false}});
        dump("circle", run(dir, {{"bed", circle}, {"excluded", json::array()}, {"spacing", 6.0}, {"allow_rotation", false}, {"items", items}}));
    }
    {   // timing 20 items
        json items = json::array();
        for (int i = 0; i < 20; ++i) items.push_back({{"id", "m" + std::to_string(i)}, {"hull", square(0, 0, 20)}, {"fixed", false}});
        double ms = 0;
        run(dir, {{"bed", bed}, {"excluded", json::array()}, {"spacing", 6.0}, {"allow_rotation", false}, {"items", items}}, &ms);
        std::cout << "twenty ms=" << ms << "\n";
    }
    return 0;
}
