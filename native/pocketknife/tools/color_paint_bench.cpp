// Dev tool (not shipped): colour painting benchmark. Run in the iOS simulator (xcrun simctl spawn <sim> ...):
//   pk_color_paint_bench --extract <in.3mf> <out dir> <bed x> <bed y>
//       Loads a colour-painted 3MF (Bambu / Orca `paint_color`, else Prusa `mmu_segmentation`), writes per object: the mesh as STL
//       (volume matrix baked in), the colour paint as PKP2 (checked against the mesh as the slicer reloads it), plate files
//       <name>-painted.json / <name>-plain.json (object centred on the bed), and prints paint stats: states, PKP2 size,
//       selector deserialize and per-state facet extraction times (what a paint session open + full render costs).
//   pk_color_paint_bench --slice <work dir> <plate.json> <config.json> <out.gcode>
//       pk_slice_plate with wall time per progress message and the process's peak memory (ru_maxrss).
//   pk_color_paint_bench --e2e <in.3mf> <out dir> <config.json> <overrides or ""> <bed x> <bed y>
//       Engine check: pk_load_3mf writes paint files; a paint session opens on them (colour mode), the render v2
//       parses and get returns the file bytes; plain vs painted slice (tool changes); a colour state above the filament count is rejected;
//       3MF export of the painted plate re-imports with identical paint; remap (swap 1<->2, merge 3 into 1) gives the expected per-state counts.
//       Prints PASS / FAIL lines; exit code 1 on any FAIL.
//   pk_color_paint_bench --tower <in.stl> <out dir>
//       pk_wipe_tower on a two-filament config with the prime tower on: the object on slot 1 alone gets no tower, with half its triangles painted
//       slot 2 it does (painted states count as used slots). PASS / FAIL lines; exit code 1 on any FAIL.
#include "../pocketknife.h"
#include "../pk_paint.hpp"

#include "libslic3r/Format/3mf.hpp"
#include "libslic3r/Format/STL.hpp"
#include "libslic3r/Model.hpp"
#include "libslic3r/PrintConfig.hpp"
#include "libslic3r/TriangleMesh.hpp"
#include "libslic3r/TriangleSelector.hpp"

#include <nlohmann/json.hpp>
#include <boost/filesystem.hpp>

#include <sys/resource.h>

#include <map>
#include <set>
#include <sstream>

#include <chrono>
#include <cmath>
#include <cstdio>
#include <fstream>
#include <string>
#include <vector>

using namespace Slic3r;
using Clock = std::chrono::steady_clock;
static double ms_since(Clock::time_point t) { return std::chrono::duration<double, std::milli>(Clock::now() - t).count(); }
static double peak_mb()
{
    rusage u{};
    getrusage(RUSAGE_SELF, &u);
    return double(u.ru_maxrss) / (1024.0 * 1024.0); // bytes on Darwin
}

static bool any_painted(const Model& m)
{
    for (const ModelObject* o : m.objects)
        if (o->is_mm_painted()) return true;
    return false;
}

static int extract(const std::string& in, const std::string& out_dir, double bed_x, double bed_y)
{
    auto t = Clock::now();
    Model model;
    const char* loader = "bambu";
    try {
        model = Model::read_from_file(in, nullptr, nullptr, LoadStrategy::LoadModel);
    } catch (const std::exception& e) {
        std::printf("bambu loader failed: %s\n", e.what());
    }
    if (!any_painted(model)) {
        loader = "prusa";
        model = Model();
        DynamicPrintConfig config;
        ConfigSubstitutionContext subs(ForwardCompatibilitySubstitutionRule::Enable);
        if (!load_3mf(in.c_str(), config, subs, &model, false)) { std::printf("prusa loader failed\n"); return 1; }
    }
    std::printf("load (%s loader): %.0f ms, %zu objects, painted %d, peak %.0f MB\n", loader, ms_since(t), model.objects.size(), int(any_painted(model)), peak_mb());

    int index = 0;
    for (ModelObject* object : model.objects) {
        for (ModelVolume* volume : object->volumes) {
            if (!volume->is_model_part()) continue;
            const std::string name = "obj" + std::to_string(index++);
            TriangleMesh mesh = volume->mesh();
            mesh.transform(volume->get_matrix());
            const std::string stl = out_dir + "/" + name + ".stl";
            if (!store_stl(stl.c_str(), &mesh, true)) { std::printf("%s: store_stl failed\n", name.c_str()); return 1; }

            // Reload the way slicing does; triangle i must stay triangle i.
            Model check_model;
            ModelObject* check_object = check_model.add_object();
            ModelVolume* reloaded = pocketknife::add_mesh_volume(*check_object, stl, false);
            const auto& a = mesh.its;
            const auto& b = reloaded->mesh().its;
            size_t order_errors = 0;
            if (a.indices.size() == b.indices.size()) {
                const Transform3d m = reloaded->get_matrix();
                for (size_t i = 0; i < a.indices.size(); i += std::max<size_t>(1, a.indices.size() / 2000)) {
                    Vec3d ca = Vec3d::Zero(), cb = Vec3d::Zero();
                    for (int k = 0; k < 3; ++k) {
                        ca += a.vertices[a.indices[i][k]].cast<double>();
                        cb += m * b.vertices[b.indices[i][k]].cast<double>();
                    }
                    if ((ca - cb).norm() > 1e-3) ++order_errors;
                }
            }
            std::printf("%s: %zu triangles (reloaded %zu, sampled order mismatches %zu), volume extruder %d, object extruder %d\n", name.c_str(),
                        a.indices.size(), b.indices.size(), order_errors, volume->extruder_id(),
                        object->config.has("extruder") ? object->config.opt_int("extruder") : 0);

            const TriangleSelector::TriangleSplittingData& data = volume->mmu_segmentation_facets.get_data();
            std::printf("  paint: %zu split triangles, %zu bits, states:", data.triangles_to_split.size(), data.bitstream.size());
            for (size_t s = 0; s < data.used_states.size(); ++s)
                if (data.used_states[s]) std::printf(" %zu", s);
            std::printf("\n");

            const std::vector<uint8_t> pkp = pocketknife::pkp3_encode(uint32_t(b.indices.size()), data);
            const std::string pkp_path = out_dir + "/" + name + ".color.pkp";
            std::ofstream(pkp_path, std::ios::binary).write(reinterpret_cast<const char*>(pkp.data()), std::streamsize(pkp.size()));
            std::printf("  PKP3 %.1f KB\n", double(pkp.size()) / 1024.0);

            // Session open + full render cost: selector on the slicer's mesh, deserialize, facets per state, serialize.
            for (int round = 0; round < 3; ++round) {
                auto t0 = Clock::now();
                TriangleSelector selector(reloaded->mesh());
                const double construct = ms_since(t0);
                t0 = Clock::now();
                selector.deserialize(data);
                const double deser = ms_since(t0);
                t0 = Clock::now();
                size_t total = 0;
                std::string per_state;
                for (size_t s = 0; s < data.used_states.size(); ++s) {
                    if (!data.used_states[s]) continue;
                    const indexed_triangle_set its = selector.get_facets(EnforcerBlockerType(s));
                    total += its.indices.size();
                    per_state += " s" + std::to_string(s) + "=" + std::to_string(its.indices.size());
                }
                const double facets = ms_since(t0);
                t0 = Clock::now();
                const auto again = selector.serialize();
                const double ser = ms_since(t0);
                std::printf("  round %d: construct %.0f ms, deserialize %.0f ms, facets of all states %.0f ms (%zu triangles =%.1f MB as float soups:%s), serialize %.0f ms, identical %d\n",
                            round, construct, deser, facets, total, double(total) * 36.0 / 1048576.0, per_state.c_str(), ser, int(again == data));
            }

            // Plate files, object centred on the bed (plate position = mesh origin).
            const BoundingBoxf3 bb = reloaded->mesh().bounding_box();
            const double px = bed_x / 2 - (bb.min.x() + bb.max.x()) / 2, py = bed_y / 2 - (bb.min.y() + bb.max.y()) / 2;
            for (const bool painted : {true, false}) {
                nlohmann::json o = {{"name", name}, {"mesh", stl}, {"instances", {{{"position", {px, py, 0}}, {"rotation", {0, 0, 0}}, {"scale", {1, 1, 1}}}}}};
                if (painted) o["color_paint"] = pkp_path;
                const std::string plate = out_dir + "/" + name + (painted ? "-painted" : "-plain") + ".json";
                std::ofstream(plate) << nlohmann::json{{"objects", {o}}}.dump(1);
            }
        }
    }
    std::printf("peak %.0f MB\n", peak_mb());
    return 0;
}

// ---- --e2e (engine check) -----------------------------------------------------------------------------------------------------------

static int g_fail = 0;
static void check(bool ok, const std::string& what)
{
    std::printf("%s %s\n", ok ? "PASS" : "FAIL", what.c_str());
    if (!ok) ++g_fail;
}

static std::vector<uint8_t> read_bytes(const std::string& path)
{
    std::ifstream in(path, std::ios::binary);
    return std::vector<uint8_t>((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
}

// Leaf triangles per state of a PKP3 file on its mesh (what a session render would draw), keyed by state.
static std::map<int, size_t> state_counts(const std::string& stl, const std::string& pkp, bool part, uint32_t* mask_out = nullptr)
{
    std::map<int, size_t> counts;
    pocketknife::PaintData data;
    std::string error;
    if (!pocketknife::pkp3_read_file(pkp, data, error)) { std::printf("  read %s: %s\n", pkp.c_str(), error.c_str()); return counts; }
    Model m;
    ModelObject* o = m.add_object();
    ModelVolume* v = pocketknife::add_mesh_volume(*o, stl, part);
    TriangleSelector selector(v->mesh());
    selector.deserialize(data.splitting);
    for (int st = 1; st <= 24; ++st) {
        const size_t n = selector.get_facets(EnforcerBlockerType(st)).indices.size();
        if (n > 0) counts[st] = n;
    }
    uint64_t mask = 0;
    pocketknife::paint_state_mask(data.splitting, mask);
    if (mask_out) *mask_out = uint32_t(mask);
    return counts;
}

static std::string counts_text(const std::map<int, size_t>& c)
{
    std::string t;
    for (const auto& [s, n] : c) t += " s" + std::to_string(s) + "=" + std::to_string(n);
    return t.empty() ? " (none)" : t;
}

// Render format v2: blocks -> chunks -> groups. Returns triangles per (mode, state) and whether the layout parsed to the end.
static bool parse_render_v2(const unsigned char* d, size_t n, std::map<std::pair<int, int>, size_t>& tris, size_t& chunks_out)
{
    size_t at = 0;
    auto need = [&](size_t k) { return at + k <= n; };
    auto u8 = [&]() { return d[at++]; };
    auto u16 = [&]() { uint16_t v = d[at] | (d[at + 1] << 8); at += 2; return v; };
    auto u32 = [&]() { uint32_t v = d[at] | (d[at + 1] << 8) | (d[at + 2] << 16) | (uint32_t(d[at + 3]) << 24); at += 4; return v; };
    if (!need(4)) return false;
    const uint32_t blocks = u32();
    for (uint32_t b = 0; b < blocks; ++b) {
        if (!need(7)) return false;
        u8(); const int mode = u8(); u8();
        const uint32_t chunks = u32();
        for (uint32_t c = 0; c < chunks; ++c) {
            if (!need(3)) return false;
            u16();
            const int groups = u8();
            std::vector<std::pair<int, uint32_t>> g;
            for (int i = 0; i < groups; ++i) {
                if (!need(5)) return false;
                const int state = u8();
                g.push_back({state, u32()});
            }
            for (auto& [state, count] : g) {
                if (!need(size_t(count) * 36)) return false;
                at += size_t(count) * 36;
                tris[{mode, state}] += count;
            }
            ++chunks_out;
        }
    }
    return at == n;
}

static std::string slurp(const std::string& path)
{
    std::ifstream in(path, std::ios::binary);
    return std::string((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
}

static int tool_changes(const std::string& gcode)
{
    int n = 0;
    std::istringstream in(slurp(gcode));
    std::string line;
    while (std::getline(in, line))
        if (line.size() >= 2 && line[0] == 'T' && std::isdigit(static_cast<unsigned char>(line[1]))) ++n;
    return n;
}

struct Part {
    std::string name, stl, color, support, seam;
    int extruder = 1;
};

static std::vector<Part> parts_of(const nlohmann::json& object, const std::string& dir)
{
    std::vector<Part> parts;
    for (const auto& p : object.at("parts")) {
        Part part;
        part.name = p.value("name", "part");
        part.stl = p.at("stl").get<std::string>();
        part.extruder = p.value("extruder", 1);
        if (p.contains("colorPaint")) part.color = dir + "/" + p["colorPaint"].get<std::string>();
        if (p.contains("supportPaint")) part.support = dir + "/" + p["supportPaint"].get<std::string>();
        if (p.contains("seamPaint")) part.seam = dir + "/" + p["seamPaint"].get<std::string>();
        parts.push_back(std::move(part));
    }
    return parts;
}

static nlohmann::json plate_json(const std::string& name, const std::vector<Part>& parts, const std::vector<std::string>& color_files, bool painted,
                                 double px, double py, bool with_support_seam, bool with_filament = true)
{
    nlohmann::json plate_parts = nlohmann::json::array();
    for (size_t i = 0; i < parts.size(); ++i) {
        nlohmann::json jp = {{"mesh", parts[i].stl}, {"name", parts[i].name}};
        if (with_filament) jp["filament"] = parts[i].extruder;
        if (painted && !color_files[i].empty()) jp["color_paint"] = color_files[i];
        if (with_support_seam && !parts[i].support.empty()) jp["support_paint"] = parts[i].support;
        if (with_support_seam && !parts[i].seam.empty()) jp["seam_paint"] = parts[i].seam;
        plate_parts.push_back(std::move(jp));
    }
    nlohmann::json object = {{"name", name}, {"parts", plate_parts}, {"instances", {{{"position", {px, py, 0}}, {"rotation", {0, 0, 0}}, {"scale", {1, 1, 1}}}}}};
    return {{"objects", {object}}};
}

static int slice_to(const std::string& work, const std::string& plate, const std::string& config, const char* overrides, const std::string& gcode, std::string& message)
{
    char error[4096] = {0};
    pk_result result{};
    const int rc = pk_slice_plate(work.c_str(), plate.c_str(), config.c_str(), overrides, gcode.c_str(), nullptr, nullptr, &result, error, sizeof(error));
    message = error;
    return rc;
}

static int e2e(const std::string& in, const std::string& out, const std::string& config, const std::string& overrides_text, double bed_x, double bed_y)
{
    using nlohmann::json;
    char error[4096] = {0};
    const std::string imp = out + "/imp", work = out + "/work", manifest = imp + "/manifest.txt";
    boost::filesystem::create_directories(imp);
    boost::filesystem::create_directories(work);
    const char* overrides = overrides_text.empty() ? nullptr : overrides_text.c_str();

    // 1. import
    auto t = Clock::now();
    int rc = pk_load_3mf(work.c_str(), in.c_str(), imp.c_str(), manifest.c_str(), error, sizeof(error));
    check(rc == 0, "pk_load_3mf rc=" + std::to_string(rc) + " " + error + " (" + std::to_string(int(ms_since(t))) + " ms)");
    if (rc != 0) return 1;
    const json side = json::parse(slurp(manifest + ".json"));
    std::printf("source=%s painted=%d paintFilaments=%s paintClamped=%d paintDropped=%d filaments=%zu objects=%zu\n", side["source"].get<std::string>().c_str(), int(side["painted"].get<bool>()),
                side["paintFilaments"].dump().c_str(), int(side["paintClamped"].get<bool>()), side["paintDropped"].get<int>(), side["filaments"].size(), side["objects"].size());
    const json& object = side["objects"].at(0);
    const std::vector<Part> parts = parts_of(object, imp);
    size_t painted_parts = 0;
    for (const Part& p : parts) painted_parts += p.color.empty() ? 0 : 1;
    for (const Part& p : parts) {
        uint32_t mask = 0;
        const auto counts = p.color.empty() ? std::map<int, size_t>() : state_counts(p.stl, p.color, true, &mask);
        std::printf("  part %s extruder %d color=%s (%zu B) support=%d seam=%d mask=0x%x:%s\n", p.name.c_str(), p.extruder, p.color.empty() ? "-" : p.color.substr(p.color.rfind('/') + 1).c_str(),
                    p.color.empty() ? size_t(0) : read_bytes(p.color).size(), int(!p.support.empty()), int(!p.seam.empty()), mask, counts_text(counts).c_str());
    }
    size_t any_paint = painted_parts;
    for (const Part& p : parts) any_paint += (p.support.empty() ? 0 : 1) + (p.seam.empty() ? 0 : 1);
    std::printf("import wrote colour paint for %zu of %zu parts (%zu paint files in all)\n", painted_parts, parts.size(), any_paint);
    if (any_paint == 0) { check(false, "the file has no paint"); return 1; }
    check(side["paintDropped"].get<int>() == 0, "no paint dropped on import");

    // 2. paint session on the parts, colour mode
    json spec = {{"meshes", json::array()}};
    for (const Part& p : parts) {
        json m = {{"mesh", p.stl}, {"part", true}};
        if (!p.color.empty()) m["color"] = p.color;
        if (!p.support.empty()) m["support"] = p.support;
        if (!p.seam.empty()) m["seam"] = p.seam;
        spec["meshes"].push_back(m);
    }
    long long handle = 0;
    pk_buffer info{nullptr, 0};
    t = Clock::now();
    rc = pk_paint_open(spec.dump().c_str(), &handle, &info, error, sizeof(error));
    const double open_ms = ms_since(t);
    check(rc == 0, "pk_paint_open (colour) rc=" + std::to_string(rc) + " " + error + " " + std::to_string(int(open_ms)) + " ms");
    if (rc != 0) return 1;
    const json info_json = json::parse(std::string(reinterpret_cast<char*>(info.data), info.size));
    pk_buffer_free(&info);
    bool dropped = false;
    for (const auto& m : info_json["meshes"]) dropped = dropped || m["colorDropped"].get<bool>() || m["supportDropped"].get<bool>() || m["seamDropped"].get<bool>();
    check(!dropped, "session dropped no paint file (info: " + info_json.dump() + ")");
    pk_buffer render{nullptr, 0};
    t = Clock::now();
    rc = pk_paint_render(handle, &render, error, sizeof(error));
    std::map<std::pair<int, int>, size_t> tris;
    size_t chunks = 0;
    const bool parsed = rc == 0 && parse_render_v2(render.data, render.size, tris, chunks);
    std::string tri_text;
    for (const auto& [k, n] : tris) tri_text += " m" + std::to_string(k.first) + "s" + std::to_string(k.second) + "=" + std::to_string(n);
    check(parsed, "render v2 parses to the end: " + std::to_string(render.size) + " B, " + std::to_string(chunks) + " chunks, " + std::to_string(int(ms_since(t))) + " ms,{" + tri_text + " }");
    pk_buffer_free(&render);
    // session leaf counts per colour state == file counts
    {
        std::map<int, size_t> expected;
        for (const Part& p : parts)
            if (!p.color.empty())
                for (const auto& [s, n] : state_counts(p.stl, p.color, true)) expected[s] += n;
        bool same = true;
        for (const auto& [s, n] : expected) same = same && tris[{2, s}] == n;
        for (const auto& [k, n] : tris) same = same && (k.first != 2 || expected.count(k.second));
        check(same, "render colour groups match the file's per-state leaf counts");
    }
    for (size_t i = 0; i < parts.size(); ++i) {
        pk_buffer got{nullptr, 0};
        rc = pk_paint_get(handle, int(i), 2, &got, error, sizeof(error));
        const std::vector<uint8_t> file = parts[i].color.empty() ? std::vector<uint8_t>() : read_bytes(parts[i].color);
        const bool same = rc == 0 && got.size == file.size() && (got.size == 0 || std::memcmp(got.data, file.data(), got.size) == 0);
        check(same, "pk_paint_get colour of part " + std::to_string(i) + " is byte identical to the file (" + std::to_string(got.size) + " B)");
        pk_buffer_free(&got);
    }
    // step with a state above 24 and state 24 are checked on the first mesh; erase + set back
    {
        const std::string bad = R"({"mode":2,"state":25,"radius":1,"first":true,"origin":[0,0,100],"dir":[0,0,-1],"camera":[0,0,200]})";
        int hit = 0;
        double dist = 0;
        pk_buffer r{nullptr, 0};
        rc = pk_paint_step(handle, bad.c_str(), &hit, &dist, &r, error, sizeof(error));
        check(rc == PK_INVALID_ARGUMENT, "step with colour state 25 rejected (rc " + std::to_string(rc) + ")");
        pk_buffer_free(&r);
        const std::string ok = R"({"mode":2,"state":3,"radius":2,"first":true,"origin":[0,0,100],"dir":[0,0,-1],"camera":[0,0,200]})";
        rc = pk_paint_step(handle, ok.c_str(), &hit, &dist, &r, error, sizeof(error));
        std::map<std::pair<int, int>, size_t> step_tris;
        size_t step_chunks = 0;
        check(rc == 0 && (hit == 0 || parse_render_v2(r.data, r.size, step_tris, step_chunks)), "colour brush step state 3 hit=" + std::to_string(hit) + " renders v2 (" + std::to_string(r.size) + " B)");
        pk_buffer_free(&r);
        const std::string fill = R"({"mode":2,"state":5,"fill":true,"angle":2,"first":true,"origin":[0,0,100],"dir":[0,0,-1],"camera":[0,0,200]})";
        rc = pk_paint_step(handle, fill.c_str(), &hit, &dist, &r, error, sizeof(error));
        check(rc == 0 && (hit == 0 || parse_render_v2(r.data, r.size, step_tris, step_chunks)), "colour fill step state 5 hit=" + std::to_string(hit) + " renders v2 (" + std::to_string(r.size) + " B)");
        pk_buffer_free(&r);
        pk_buffer before{nullptr, 0}, after{nullptr, 0}, cleared{nullptr, 0};
        pk_paint_get(handle, 0, 2, &before, error, sizeof(error));
        rc = pk_paint_clear(handle, 2, &r, error, sizeof(error));
        std::map<std::pair<int, int>, size_t> clear_tris;
        size_t clear_chunks = 0;
        check(rc == 0 && parse_render_v2(r.data, r.size, clear_tris, clear_chunks) && clear_tris.empty(), "clear colour: render v2 without geometry");
        pk_buffer_free(&r);
        pk_paint_get(handle, 0, 2, &cleared, error, sizeof(error));
        check(cleared.size == 0, "get after clear is empty");
        rc = pk_paint_set(handle, 0, 2, before.data, before.size, &r, error, sizeof(error));
        pk_paint_get(handle, 0, 2, &after, error, sizeof(error));
        check(rc == 0 && after.size == before.size && (after.size == 0 || std::memcmp(after.data, before.data, after.size) == 0), "set PKP3 back, get identical (" + std::to_string(after.size) + " B)");
        // mode 0 file given to the colour mode is rejected
        if (!parts[0].support.empty()) {
            const std::vector<uint8_t> pkp2 = read_bytes(parts[0].support);
            rc = pk_paint_set(handle, 0, 2, pkp2.data(), pkp2.size(), &r, error, sizeof(error));
            check(rc == PK_INVALID_ARGUMENT, "PKP2 bytes in the colour mode rejected");
        }
        pk_buffer_free(&r);
        pk_buffer_free(&before);
        pk_buffer_free(&after);
        pk_buffer_free(&cleared);
    }
    pk_paint_close(handle);
    // preview with colour
    {
        pk_buffer r{nullptr, 0};
        rc = pk_paint_preview(parts[0].stl.c_str(), 1, parts[0].support.empty() ? nullptr : parts[0].support.c_str(), parts[0].seam.empty() ? nullptr : parts[0].seam.c_str(),
                              parts[0].color.empty() ? nullptr : parts[0].color.c_str(), &r, error, sizeof(error));
        std::map<std::pair<int, int>, size_t> pv;
        size_t pc = 0;
        check(rc == 0 && parse_render_v2(r.data, r.size, pv, pc), "pk_paint_preview with colour renders v2 (" + std::to_string(r.size) + " B)");
        pk_buffer_free(&r);
    }

    // 3. slice plain vs painted
    Model merged_model;
    ModelObject* mo = merged_model.add_object();
    ModelVolume* mv = pocketknife::add_mesh_volume(*mo, object["stl"].get<std::string>(), false);
    const BoundingBoxf3 bb = mv->mesh().bounding_box();
    const double px = bed_x / 2 - (bb.min.x() + bb.max.x()) / 2, py = bed_y / 2 - (bb.min.y() + bb.max.y()) / 2;
    std::vector<std::string> color_files;
    for (const Part& p : parts) color_files.push_back(p.color);
    const std::string painted_plate = out + "/plate-painted.json", plain_plate = out + "/plate-plain.json";
    std::ofstream(painted_plate) << plate_json("obj", parts, color_files, true, px, py, true).dump(1);
    std::ofstream(plain_plate) << plate_json("obj", parts, color_files, false, px, py, true).dump(1);
    std::string message;
    t = Clock::now();
    rc = slice_to(work, plain_plate, config, overrides, out + "/plain.gcode", message);
    const double plain_ms = ms_since(t);
    check(rc == 0, "plain slice rc=" + std::to_string(rc) + " " + message + " " + std::to_string(int(plain_ms)) + " ms");
    t = Clock::now();
    rc = slice_to(work, painted_plate, config, overrides, out + "/painted.gcode", message);
    const double painted_ms = ms_since(t);
    check(rc == 0, "painted slice rc=" + std::to_string(rc) + " " + message + " " + std::to_string(int(painted_ms)) + " ms (peak " + std::to_string(int(peak_mb())) + " MB)");
    if (rc == 0 && painted_parts > 0) {
        const int a = tool_changes(out + "/plain.gcode"), b = tool_changes(out + "/painted.gcode");
        check(b > a, "tool changes plain " + std::to_string(a) + " -> painted " + std::to_string(b));
    }

    // 3b. supports / seam of the session: a brush step in each mode renders v2 (groups of state 1 / 2 only)
    {
        long long h = 0;
        pk_buffer i2{nullptr, 0};
        rc = pk_paint_open(spec.dump().c_str(), &h, &i2, error, sizeof(error));
        pk_buffer_free(&i2);
        for (int mode = 0; mode < 2 && rc == 0; ++mode)
            for (int state = 1; state <= 2; ++state) {
                const std::string step = "{\"mode\":" + std::to_string(mode) + ",\"state\":" + std::to_string(state) + R"(,"radius":2,"first":true,"origin":[0,0,100],"dir":[0,0,-1],"camera":[0,0,200]})";
                int hit = 0;
                double dist = 0;
                pk_buffer r{nullptr, 0};
                const int src = pk_paint_step(h, step.c_str(), &hit, &dist, &r, error, sizeof(error));
                std::map<std::pair<int, int>, size_t> t2;
                size_t c2 = 0;
                bool only_ok = true;
                const bool parsed2 = src == 0 && (hit == 0 || parse_render_v2(r.data, r.size, t2, c2));
                for (const auto& [k, n] : t2) only_ok = only_ok && k.first == mode && (k.second == 1 || k.second == 2);
                check(parsed2 && only_ok, "mode " + std::to_string(mode) + " state " + std::to_string(state) + " step renders v2 with state 1 / 2 groups only (hit " + std::to_string(hit) + ", " + std::to_string(r.size) + " B)");
                pk_buffer_free(&r);
            }
        if (rc == 0) pk_paint_close(h);
    }

    // 4. a state above the plate's filament count: a one-filament config (needs paint above state 1; step 6 covers the other files)
    int highest_file_state = 0;
    for (const auto& f : side["paintFilaments"]) highest_file_state = std::max(highest_file_state, f.get<int>());
    if (highest_file_state > 1) {
        const std::string small = out + "/one-filament.json";
        std::ofstream(small) << R"({"filament_diameter": ["1.75"], "layer_change_gcode": "G92 E0", "printable_area": ["0x0", "400x0", "400x400", "0x400"], "printable_height": "256"})";
        // Parts without a filament of their own (slot 1), so only the colour paint can be above the plate's one filament.
        const std::string one_plate = out + "/plate-one.json";
        std::ofstream(one_plate) << plate_json("obj", parts, color_files, true, px, py, true, false).dump(1);
        rc = slice_to(work, one_plate, small, nullptr, out + "/one.gcode", message);
        check(rc == PK_INVALID_ARGUMENT && message.find("color paint") != std::string::npos, "colour state above the filament count: rc=" + std::to_string(rc) + " \"" + message + "\"");
    }

    // 5. 3MF export of the painted plate, re-import
    const std::string exported = out + "/export.3mf";
    rc = pk_export_3mf_plate(work.c_str(), painted_plate.c_str(), config.c_str(), overrides, exported.c_str(), error, sizeof(error));
    check(rc == 0, "pk_export_3mf_plate rc=" + std::to_string(rc) + " " + error);
    if (rc == 0) {
        const std::string imp2 = out + "/imp2";
        boost::filesystem::create_directories(imp2);
        rc = pk_load_3mf(work.c_str(), exported.c_str(), imp2.c_str(), (imp2 + "/manifest.txt").c_str(), error, sizeof(error));
        check(rc == 0, "re-import of the export rc=" + std::to_string(rc) + " " + error);
        if (rc == 0) {
            const json side2 = json::parse(slurp(imp2 + "/manifest.txt.json"));
            const std::vector<Part> parts2 = parts_of(side2["objects"].at(0), imp2);
            check(parts2.size() == parts.size(), "re-import has " + std::to_string(parts2.size()) + " parts (original " + std::to_string(parts.size()) + ")");
            bool all = parts2.size() == parts.size();
            for (size_t i = 0; i < parts.size() && i < parts2.size(); ++i) {
                uint32_t m1 = 0, m2 = 0;
                const auto c1 = parts[i].color.empty() ? std::map<int, size_t>() : state_counts(parts[i].stl, parts[i].color, true, &m1);
                const auto c2 = parts2[i].color.empty() ? std::map<int, size_t>() : state_counts(parts2[i].stl, parts2[i].color, true, &m2);
                const bool same = c1 == c2 && m1 == m2;
                std::printf("  part %zu: export %s | import %s (mask 0x%x / 0x%x)\n", i, counts_text(c1).c_str(), counts_text(c2).c_str(), m1, m2);
                all = all && same;
            }
            check(all, "export -> import: same mask and per-state leaf counts for every part");
            bool sup_same = true;
            size_t sup_files = 0;
            for (size_t i = 0; i < parts.size() && i < parts2.size(); ++i) {
                for (const auto& [a, b] : {std::make_pair(parts[i].support, parts2[i].support), std::make_pair(parts[i].seam, parts2[i].seam)}) {
                    sup_files += a.empty() ? 0 : 1;
                    sup_same = sup_same && (a.empty() == b.empty()) && (a.empty() || read_bytes(a) == read_bytes(b));
                }
            }
            check(sup_same, "export -> import: support / seam paint files byte identical (" + std::to_string(sup_files) + " files)");
            check(side2["paintFilaments"] == side["paintFilaments"], "export -> import: paintFilaments " + side2["paintFilaments"].dump() + " vs " + side["paintFilaments"].dump());
        }
    }

    // 6. remap: swap 1 <-> 2, merge 3 into 1
    if (painted_parts > 0) {
        std::vector<int> map(25);
        for (int i = 0; i < 25; ++i) map[i] = i;
        map[1] = 2; map[2] = 1; map[3] = 1;
        json remap = {{"map", map}, {"files", json::array()}};
        std::vector<size_t> with_color;
        for (size_t i = 0; i < parts.size(); ++i)
            if (!parts[i].color.empty()) {
                with_color.push_back(i);
                remap["files"].push_back({{"in", parts[i].color}, {"out", out + "/remap-" + std::to_string(i) + ".pkp"}});
            }
        pk_buffer result{nullptr, 0};
        t = Clock::now();
        rc = pk_paint_remap(remap.dump().c_str(), &result, error, sizeof(error));
        check(rc == 0, "pk_paint_remap rc=" + std::to_string(rc) + " " + error + " (" + std::to_string(int(ms_since(t))) + " ms)");
        if (rc == 0) {
            const json res = json::parse(std::string(reinterpret_cast<char*>(result.data), result.size));
            pk_buffer_free(&result);
            check(res["files"].size() == with_color.size(), "remap result parallel to the input: " + res.dump());
            bool all = true;
            std::vector<std::string> remapped_files(parts.size());
            for (size_t k = 0; k < with_color.size(); ++k) {
                const size_t i = with_color[k];
                const auto before = state_counts(parts[i].stl, parts[i].color, true);
                std::map<int, size_t> expected;
                for (const auto& [s, n] : before) expected[map[s]] += n;
                const bool empty = res["files"][k]["empty"].get<bool>();
                std::map<int, size_t> after;
                uint32_t mask = 0;
                if (!empty) {
                    remapped_files[i] = out + "/remap-" + std::to_string(i) + ".pkp";
                    after = state_counts(parts[i].stl, remapped_files[i], true, &mask);
                }
                uint32_t want_mask = 0;
                for (const auto& [s, n] : expected) want_mask |= 1u << s;
                const bool header_ok = empty || ((res["files"][k]["mask"].get<uint32_t>() & ~1u) == want_mask && (mask & ~1u) == want_mask);
                const bool same = (after == expected) && header_ok;
                std::printf("  part %zu remap: %s -> %s (expected %s) mask result 0x%x\n", i, counts_text(before).c_str(), counts_text(after).c_str(), counts_text(expected).c_str(), res["files"][k]["mask"].get<uint32_t>());
                all = all && same;
            }
            check(all, "remap swap 1<->2, 3->1: per-state leaf counts as expected, masks match");
            // a slice with the remapped files still works
            const std::string plate = out + "/plate-remapped.json";
            std::ofstream(plate) << plate_json("obj", parts, remapped_files, true, px, py, true).dump(1);
            rc = slice_to(work, plate, config, overrides, out + "/remapped.gcode", message);
            check(rc == 0, "slice with remapped paint rc=" + std::to_string(rc) + " " + message + ", tool changes " + std::to_string(rc == 0 ? tool_changes(out + "/remapped.gcode") : -1));
        }
        // a remap to state 3 on a one-filament plate: AC20 rejection with the real files of this model
        {
            std::vector<int> to3(25, 3);
            to3[0] = 0;
            const size_t i = with_color[0];
            json spec3 = {{"map", to3}, {"files", {{{"in", parts[i].color}, {"out", out + "/to3.pkp"}}}}};
            pk_buffer r3{nullptr, 0};
            rc = pk_paint_remap(spec3.dump().c_str(), &r3, error, sizeof(error));
            pk_buffer_free(&r3);
            const std::string small = out + "/one-filament.json";
            std::ofstream(small) << R"({"filament_diameter": ["1.75"], "layer_change_gcode": "G92 E0", "printable_area": ["0x0", "400x0", "400x400", "0x400"], "printable_height": "256"})";
            std::vector<std::string> files3(parts.size());
            files3[i] = out + "/to3.pkp";
            const std::string plate3 = out + "/plate-to3.json";
            std::ofstream(plate3) << plate_json("obj", parts, files3, true, px, py, true, false).dump(1);
            rc = slice_to(work, plate3, small, nullptr, out + "/to3.gcode", message);
            check(rc == PK_INVALID_ARGUMENT && message.find("color paint") != std::string::npos, "state 3 on a one-filament plate rejected: rc=" + std::to_string(rc) + " \"" + message + "\"");
        }
        // bad map is rejected
        std::vector<int> bad_map(25, 0);
        bad_map[1] = 30;
        json bad = {{"map", bad_map}, {"files", json::array()}};
        pk_buffer r{nullptr, 0};
        rc = pk_paint_remap(bad.dump().c_str(), &r, error, sizeof(error));
        check(rc == PK_INVALID_ARGUMENT, "remap with a value above 24 rejected");
        pk_buffer_free(&r);
        // all to 0 = empty, no file
        std::vector<int> zero(25, 0);
        json clear = {{"map", zero}, {"files", {{{"in", parts[with_color[0]].color}, {"out", out + "/remap-empty.pkp"}}}}};
        rc = pk_paint_remap(clear.dump().c_str(), &r, error, sizeof(error));
        const json cres = rc == 0 ? json::parse(std::string(reinterpret_cast<char*>(r.data), r.size)) : json();
        check(rc == 0 && cres["files"][0]["empty"].get<bool>() && !boost::filesystem::exists(out + "/remap-empty.pkp"), "remap everything to 0: empty, no file written");
        pk_buffer_free(&r);
    }
    std::printf("%s (%d failures), peak %.0f MB\n", g_fail == 0 ? "ALL PASS" : "FAILED", g_fail, peak_mb());
    return g_fail == 0 ? 0 : 1;
}

struct Progress {
    Clock::time_point start = Clock::now(), last = Clock::now();
    std::string message;
    int percent = 0;
};

static void on_progress(int percent, const char* message, void* user)
{
    auto* p = static_cast<Progress*>(user);
    const std::string m = message ? message : "";
    if (m == p->message) { p->percent = percent; return; }
    if (!p->message.empty()) std::printf("  %3d%% %-50s %8.0f ms (peak %.0f MB)\n", p->percent, p->message.c_str(), ms_since(p->last), peak_mb());
    p->message = m;
    p->percent = percent;
    p->last = Clock::now();
}

static int tower(const std::string& stl, const std::string& out)
{
    boost::filesystem::create_directories(out + "/work");
    Model m;
    ModelObject* o = m.add_object();
    ModelVolume* v = pocketknife::add_mesh_volume(*o, stl, false);
    TriangleSelector selector(v->mesh());
    const int triangles = int(v->mesh().its.indices.size());
    for (int i = 0; i < triangles / 2; ++i) selector.set_facet(i, EnforcerBlockerType(2));
    const std::vector<uint8_t> bytes = pocketknife::pkp3_encode(uint32_t(triangles), selector.serialize());
    const std::string paint = out + "/tower.pkp3", config = out + "/two-filaments.json";
    std::ofstream(paint, std::ios::binary).write(reinterpret_cast<const char*>(bytes.data()), std::streamsize(bytes.size()));
    std::ofstream(config) << R"({"filament_diameter": ["1.75", "1.75"], "enable_prime_tower": "1", "layer_change_gcode": "G92 E0", "printable_area": ["0x0", "250x0", "250x250", "0x250"], "printable_height": "256"})";
    for (const bool painted : {false, true}) {
        nlohmann::json object = {{"name", "obj"}, {"mesh", stl}, {"filament", 1}, {"instances", {{{"position", {100, 100, 0}}, {"rotation", {0, 0, 0}}, {"scale", {1, 1, 1}}}}}};
        if (painted) object["color_paint"] = paint;
        const std::string plate = out + (painted ? "/plate-painted.json" : "/plate-plain.json"), result = plate + ".result.json";
        std::ofstream(plate) << nlohmann::json{{"objects", {object}}}.dump(1);
        char error[4096] = {0};
        const int rc = pk_wipe_tower((out + "/work").c_str(), plate.c_str(), config.c_str(), nullptr, result.c_str(), error, sizeof(error));
        const bool printed = rc == 0 && nlohmann::json::parse(slurp(result)).value("printed", false);
        check(rc == 0 && printed == painted, std::string(painted ? "slot 2 painted: tower" : "slot 1 only: no tower") + " (rc=" + std::to_string(rc) + " printed=" + std::to_string(printed) + " " + error + ")");
    }
    return g_fail == 0 ? 0 : 1;
}

int main(int argc, char** argv)
{
    if (argc == 4 && std::string(argv[1]) == "--tower") return tower(argv[2], argv[3]);
    if (argc == 6 && std::string(argv[1]) == "--extract") return extract(argv[2], argv[3], std::atof(argv[4]), std::atof(argv[5]));
    if (argc == 8 && std::string(argv[1]) == "--e2e") return e2e(argv[2], argv[3], argv[4], argv[5], std::atof(argv[6]), std::atof(argv[7]));
    if (argc == 6 && std::string(argv[1]) == "--slice") {
        char error[4096] = {0};
        Progress progress;
        pk_result result{};
        const int rc = pk_slice_plate(argv[2], argv[3], argv[4], nullptr, argv[5], on_progress, &progress, &result, error, sizeof(error));
        on_progress(100, "(end)", &progress);
        std::printf("rc=%d wall %.0f ms, peak %.0f MB, print time %.0f s, filament %.2f g\n%s\n", rc, ms_since(progress.start), peak_mb(),
                    result.print_time_s, result.filament_g, error);
        return rc;
    }
    std::fprintf(stderr, "usage: pk_color_paint_bench --extract <in.3mf> <out dir> <bed x> <bed y> | --slice <work> <plate.json> <config.json> <out.gcode>\n");
    return 2;
}
