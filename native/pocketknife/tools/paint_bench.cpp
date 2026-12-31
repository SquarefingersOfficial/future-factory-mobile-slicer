// Dev tool (not shipped): paint session benchmark. Opens a mesh in a paint session and times scripted strokes
// (raycast, select_patch, candidate chunks, geometry, whole step) with light and heavy paint. Run in the iOS simulator:
//   xcrun simctl spawn <sim> .../pk_paint_bench.app/pk_paint_bench <a.stl> [<b.stl> ...]
// PK_PAINT_CHUNK=<n> (SIMCTL_CHILD_PK_PAINT_CHUNK) sets the triangles per render chunk, PK_BENCH_MODE=2 benches colour paint.
//   pk_paint_bench --consistency <a.stl> [...]: the chunks the steps resent add up to the full render (supports and colour).
#include "../pocketknife.h"
#include "../pk_paint.hpp"

#include "libslic3r/TriangleMesh.hpp"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <map>
#include <string>
#include <vector>

using Clock = std::chrono::steady_clock;
static double ms_since(Clock::time_point t) { return std::chrono::duration<double, std::milli>(Clock::now() - t).count(); }

struct Series {
    std::vector<double> v;
    void add(double x) { v.push_back(x); }
    double pct(double p) const
    {
        if (v.empty()) return 0;
        std::vector<double> s = v;
        std::sort(s.begin(), s.end());
        return s[std::min(s.size() - 1, size_t(p * double(s.size())))];
    }
};

struct Stats {
    Series total, raycast, select, candidates, geometry, chunks, triangles, bytes;
    int misses = 0;
    void print(const char* name) const
    {
        std::printf("%-34s n=%3zu miss=%d | step p50 %6.2f p95 %6.2f max %6.2f ms | ray %5.2f sel %6.2f cand %5.2f geo %6.2f (p50) | chunks %4.1f tris %6.0f KB %6.1f (p50)\n", name, total.v.size(), misses,
                    total.pct(.5), total.pct(.95), total.pct(1.), raycast.pct(.5) / 1000, select.pct(.5) / 1000, candidates.pct(.5) / 1000, geometry.pct(.5) / 1000, chunks.pct(.5), triangles.pct(.5), bytes.pct(.5) / 1024);
    }
};

struct View {
    Slic3r::Vec3d camera, centre, u, v; // plane through the bbox face: centre + a * u + b * v
    double ext_u, ext_v;
};

// Camera in front of the bbox face [axis] (0 x, 1 y, 2 z; sign -1 = min side): looks at the middle of the face.
static View make_view(const Slic3r::BoundingBoxf3& box, int axis, int sign)
{
    const Slic3r::Vec3d c = box.center();
    const Slic3r::Vec3d s = box.size();
    View view;
    view.centre = c;
    view.centre(axis) = sign < 0 ? box.min(axis) : box.max(axis);
    view.camera = view.centre;
    view.camera(axis) += sign * 3.0 * s.maxCoeff();
    const int a = (axis + 1) % 3, b = (axis + 2) % 3;
    view.u = Slic3r::Vec3d::Zero();
    view.v = Slic3r::Vec3d::Zero();
    view.u(a) = 1;
    view.v(b) = 1;
    view.ext_u = s(a);
    view.ext_v = s(b);
    return view;
}

// Brush radii are given for a 60 mm model (Benchy) and scaled to the mesh, so a model that is small in its file units (or huge)
// is painted with the same on-screen brush size.
static double g_radius_scale = 1.0;

static std::string step_json(const View& view, double a, double b, int mode, int state, double radius, bool first)
{
    const Slic3r::Vec3d target = view.centre + a * view.u + b * view.v;
    const Slic3r::Vec3d dir = (target - view.camera).normalized();
    char text[512];
    std::snprintf(text, sizeof text,
                  "{\"mode\":%d,\"state\":%d,\"radius\":%.3f,\"first\":%s,\"origin\":[%.4f,%.4f,%.4f],\"dir\":[%.6f,%.6f,%.6f],\"camera\":[%.4f,%.4f,%.4f]}", mode, state, radius * g_radius_scale,
                  first ? "true" : "false", view.camera.x(), view.camera.y(), view.camera.z(), dir.x(), dir.y(), dir.z(), view.camera.x(), view.camera.y(), view.camera.z());
    return text;
}

// A smart fill tap at (a, b) on the view's plane.
static std::string fill_json(const View& view, double a, double b, int mode, int state, double angle)
{
    const Slic3r::Vec3d target = view.centre + a * view.u + b * view.v;
    const Slic3r::Vec3d dir = (target - view.camera).normalized();
    char text[512];
    std::snprintf(text, sizeof text,
                  "{\"mode\":%d,\"state\":%d,\"fill\":true,\"angle\":%.1f,\"first\":true,\"origin\":[%.4f,%.4f,%.4f],\"dir\":[%.6f,%.6f,%.6f],\"camera\":[%.4f,%.4f,%.4f]}", mode, state, angle,
                  view.camera.x(), view.camera.y(), view.camera.z(), dir.x(), dir.y(), dir.z(), view.camera.x(), view.camera.y(), view.camera.z());
    return text;
}

// --consistency: what the canvas would show, built from the renders of the steps (key: mode, chunk id -> the chunk's bytes).
static bool g_track = false;
static std::map<std::pair<int, int>, std::string> g_canvas;

// Applies a render (format v2, pocketknife.h) to [canvas] the way the page does: a full block drops the mode's chunks, a chunk without
// groups removes it.
static void apply_render(const unsigned char* data, size_t size, std::map<std::pair<int, int>, std::string>& canvas)
{
    size_t at = 0;
    const auto u8 = [&] { return uint32_t(data[at++]); };
    const auto u16 = [&] { const uint32_t v = data[at] | (data[at + 1] << 8); at += 2; return v; };
    const auto u32 = [&] { uint32_t v; std::memcpy(&v, data + at, 4); at += 4; return v; };
    if (size < 4) return;
    const uint32_t blocks = u32();
    for (uint32_t b = 0; b < blocks; ++b) {
        u8(); // mesh (the bench opens one)
        const int mode = int(u8());
        const bool full = u8() == 1;
        const uint32_t chunks = u32();
        if (full)
            for (auto it = canvas.begin(); it != canvas.end();) it = it->first.first == mode ? canvas.erase(it) : std::next(it);
        for (uint32_t c = 0; c < chunks; ++c) {
            const int id = int(u16());
            const size_t start = at;
            const uint32_t groups = u8();
            size_t floats = 0;
            for (uint32_t g = 0; g < groups; ++g) {
                u8();
                floats += size_t(u32()) * 9;
            }
            at += floats * 4;
            if (groups == 0) canvas.erase({mode, id});
            else canvas[{mode, id}] = std::string(reinterpret_cast<const char*>(data + start), at - start);
        }
    }
}

static void one_step(long long h, const std::string& json, Stats& stats)
{
    char error[512] = {0};
    int hit = 0;
    double distance = 0;
    pk_buffer render{nullptr, 0};
    const auto t = Clock::now();
    const int rc = pk_paint_step(h, json.c_str(), &hit, &distance, &render, error, sizeof error);
    const double ms = ms_since(t);
    if (rc != PK_OK) {
        std::printf("step failed %d: %s\n", rc, error);
        return;
    }
    if (hit == 0) {
        ++stats.misses;
        return;
    }
    if (g_track) apply_render(render.data, render.size, g_canvas);
    const auto& timing = pocketknife::last_step_timing();
    stats.total.add(ms);
    stats.raycast.add(timing.raycast);
    stats.select.add(timing.select);
    stats.candidates.add(timing.candidates);
    stats.geometry.add(timing.geometry);
    stats.chunks.add(double(timing.chunks));
    stats.triangles.add(double(timing.triangles));
    stats.bytes.add(double(render.size));
    pk_buffer_free(&render);
}

// A stroke of [steps] steps along the view's u axis at height [b] (fraction of the extent), from a to a1 (fractions).
static Stats line(long long h, const View& view, double b, double a0, double a1, int steps, int mode, int state, double radius)
{
    Stats stats;
    for (int i = 0; i < steps; ++i) {
        const double a = a0 + (a1 - a0) * double(i) / double(steps - 1);
        one_step(h, step_json(view, (a - 0.5) * view.ext_u, (b - 0.5) * view.ext_v, mode, state, radius, i == 0), stats);
    }
    return stats;
}

// Raster rows covering the view with [rows] strokes of 30 steps (the heavy splitting case).
static Stats raster(long long h, const View& view, int rows, int steps, int mode, int state, double radius)
{
    Stats stats;
    for (int r = 0; r < rows; ++r) {
        const double b = 0.05 + 0.9 * double(r) / double(rows - 1);
        for (int i = 0; i < steps; ++i) {
            const double a = r % 2 == 0 ? double(i) / double(steps - 1) : 1.0 - double(i) / double(steps - 1);
            one_step(h, step_json(view, (0.05 + 0.9 * a - 0.5) * view.ext_u, (b - 0.5) * view.ext_v, mode, state, radius, i == 0), stats);
        }
    }
    return stats;
}

static void bench(const std::string& path)
{
    Slic3r::TriangleMesh raw;
    if (!raw.ReadSTLFile(path.c_str(), false)) {
        std::printf("cannot read %s\n", path.c_str());
        return;
    }
    const Slic3r::BoundingBoxf3 box = raw.bounding_box();
    const char* slash = std::strrchr(path.c_str(), '/');
    g_radius_scale = box.size().maxCoeff() / 60.0;
    if (const char* fixed = std::getenv("PK_BENCH_SCALE")) g_radius_scale = std::atof(fixed);
    std::printf("\n=== %s: %zu raw triangles, bbox %.1f x %.1f x %.1f mm, brush scale %.3f\n", slash ? slash + 1 : path.c_str(), raw.its.indices.size(), box.size().x(), box.size().y(), box.size().z(), g_radius_scale);

    char error[512] = {0};
    long long h = 0;
    pk_buffer info{nullptr, 0};
    const std::string spec = std::string("{\"meshes\":[{\"mesh\":\"") + path + "\"}]}";
    auto t = Clock::now();
    int rc = pk_paint_open(spec.c_str(), &h, &info, error, sizeof error);
    std::printf("open: %.0f ms rc=%d %s\n", ms_since(t), rc, rc ? error : std::string(reinterpret_cast<char*>(info.data), info.size).c_str());
    if (rc != PK_OK) return;
    pk_buffer_free(&info);

    const View front = make_view(box, 1, -1), back = make_view(box, 1, 1), left = make_view(box, 0, -1), right = make_view(box, 0, 1), top = make_view(box, 2, 1);

    // First step creates the selector (neighbours, normals): measure it apart.
    {
        Stats first;
        one_step(h, step_json(front, 0, 0, 0, 1, 2.0, true), first);
        std::printf("first step (creates selector): %.1f ms\n", first.total.v.empty() ? -1.0 : first.total.v[0]);
    }
    // PK_BENCH_MODE=2 (SIMCTL_CHILD_PK_BENCH_MODE) benches colour paint (states 1 / 2 = slots 1 / 2).
    const char* mode_env = std::getenv("PK_BENCH_MODE");
    const int mode = mode_env != nullptr ? std::atoi(mode_env) : 0;
    line(h, front, 0.5, 0.1, 0.9, 60, mode, 0, 2.0).print("(warm up, erase)");
    pk_buffer cleared{nullptr, 0};
    pk_paint_clear(h, mode, &cleared, error, sizeof error);
    pk_buffer_free(&cleared);

    line(h, front, 0.5, 0.1, 0.9, 60, mode, 1, 2.0).print("light, 4 mm brush, 60 steps");
    line(h, front, 0.3, 0.1, 0.9, 60, mode, 2, 10.0).print("light, 20 mm brush, 60 steps");

    t = Clock::now();
    pk_buffer snapshot{nullptr, 0};
    pk_paint_get(h, 0, mode, &snapshot, error, sizeof error);
    std::printf("light paint serialize (PKP2): %.1f ms, %.1f KB\n", ms_since(t), double(snapshot.size) / 1024);
    t = Clock::now();
    pk_buffer render{nullptr, 0};
    pk_paint_set(h, 0, mode, snapshot.data, snapshot.size, &render, error, sizeof error);
    std::printf("light paint set + full render: %.1f ms, %.1f KB\n", ms_since(t), double(render.size) / 1024);
    pk_buffer_free(&render);
    pk_buffer_free(&snapshot);

    raster(h, front, 14, 30, mode, 1, 2.0).print("raster 4 mm, 14 rows x 30 steps");

    // Heavy paint: a huge brush from five sides (every facing, connected triangle painted).
    t = Clock::now();
    Stats big;
    for (const View* v : {&front, &back, &left, &right, &top}) one_step(h, step_json(*v, 0, 0, mode, 2, 100000.0, true), big);
    std::printf("heavy paint (5 huge steps): %.0f ms total\n", ms_since(t));
    big.print("  huge steps");
    t = Clock::now();
    pk_paint_get(h, 0, mode, &snapshot, error, sizeof error);
    std::printf("heavy paint serialize: %.1f ms, %.1f KB\n", ms_since(t), double(snapshot.size) / 1024);
    pk_buffer_free(&snapshot);
    t = Clock::now();
    pk_paint_render(h, &render, error, sizeof error);
    std::printf("heavy paint full render: %.1f ms, %.2f MB\n", ms_since(t), double(render.size) / 1048576);
    pk_buffer_free(&render);

    line(h, front, 0.5, 0.1, 0.9, 60, mode, 1, 2.0).print("heavy, 4 mm brush, 60 steps");
    line(h, front, 0.3, 0.1, 0.9, 60, mode, 1, 10.0).print("heavy, 20 mm brush, 60 steps");
    line(h, front, 0.4, 0.1, 0.9, 60, mode, 0, 2.0).print("heavy, 4 mm erase, 60 steps");
    raster(h, front, 14, 30, mode, 1, 2.0).print("heavy raster 4 mm, 14 rows x 30");

    pk_paint_close(h);
}

// Smart fill (Fill): taps on a grid of points of the front, left and top views at 15 / 30 / 60 degrees, on unpainted
// paint, over a painted + split area (4 mm brush raster, then a fill of the other state) and over a heavy-paint model.
static void bench_fill(const std::string& path)
{
    Slic3r::TriangleMesh raw;
    if (!raw.ReadSTLFile(path.c_str(), false)) return;
    const Slic3r::BoundingBoxf3 box = raw.bounding_box();
    g_radius_scale = box.size().maxCoeff() / 60.0;
    std::printf("\n=== FILL %s: %zu raw triangles\n", path.c_str(), raw.its.indices.size());
    char error[512] = {0};
    long long h = 0;
    pk_buffer info{nullptr, 0};
    const std::string spec = std::string("{\"meshes\":[{\"mesh\":\"") + path + "\"}]}";
    if (pk_paint_open(spec.c_str(), &h, &info, error, sizeof error) != PK_OK) return;
    pk_buffer_free(&info);
    const View views[3] = {make_view(box, 1, -1), make_view(box, 0, -1), make_view(box, 2, 1)};
    const double points[6][2] = {{0, 0}, {-0.2, 0.1}, {0.25, -0.1}, {0.1, 0.25}, {-0.3, -0.2}, {0.35, 0.3}};
    // Every tap starts from the same paint ([base] = PKP2 of the starting state, empty = unpainted), so the taps are independent fills.
    pk_buffer base{nullptr, 0};
    const auto run = [&](const char* name, double angle, int state) {
        Stats stats;
        for (const View& v : views)
            for (const auto& pt : points) {
                pk_buffer render{nullptr, 0};
                pk_paint_set(h, 0, 0, base.data, base.size, &render, error, sizeof error);
                pk_buffer_free(&render);
                one_step(h, fill_json(v, pt[0] * v.ext_u, pt[1] * v.ext_v, 0, state, angle), stats);
            }
        stats.print(name);
        std::printf("   triangles painted per tap (min p25 p50 p75 max): %.0f %.0f %.0f %.0f %.0f | step ms min %.1f max %.1f\n", stats.triangles.pct(0), stats.triangles.pct(.25), stats.triangles.pct(.5), stats.triangles.pct(.75), stats.triangles.pct(1), stats.total.pct(0), stats.total.pct(1));
    };
    const auto clear = [&] {
        pk_buffer cleared{nullptr, 0};
        pk_paint_clear(h, 0, &cleared, error, sizeof error);
        pk_buffer_free(&cleared);
    };
    Stats first;
    one_step(h, fill_json(views[0], 0.1 * views[0].ext_u, 0.1 * views[0].ext_v, 0, 1, 30), first);
    std::printf("first fill (creates selector): %.1f ms\n", first.total.v.empty() ? -1.0 : first.total.v[0]);
    for (double angle : {5.0, 15.0, 30.0, 60.0}) {
        clear();
        pk_buffer_free(&base);
        char name[64];
        std::snprintf(name, sizeof name, "fill %2.0f deg, unpainted, 18 taps", angle);
        run(name, angle, 1);
    }
    // A painted, split area: a 4 mm brush raster over the front, then fills of the other state on top.
    for (double angle : {5.0, 15.0, 30.0, 60.0}) {
        clear();
        raster(h, views[0], 14, 30, 0, 1, 2.0);
        pk_buffer_free(&base);
        pk_paint_get(h, 0, 0, &base, error, sizeof error);
        char name[64];
        std::snprintf(name, sizeof name, "fill %2.0f deg over split paint", angle);
        run(name, angle, 2);
    }
    pk_buffer_free(&base);
    pk_buffer snapshot{nullptr, 0};
    pk_paint_get(h, 0, 0, &snapshot, error, sizeof error);
    std::printf("after fills: PKP2 %.1f KB\n", double(snapshot.size) / 1024);
    pk_buffer_free(&snapshot);
    pk_paint_close(h);
}

// Session round trip: paint, get PKP2, close, open with the file, get again (bytes equal); a file of another mesh is dropped.
static int check(const std::string& path, const std::string& other, const std::string& work)
{
    char error[512] = {0};
    long long h = 0;
    pk_buffer info{nullptr, 0};
    const std::string spec = std::string("{\"meshes\":[{\"mesh\":\"") + path + "\"}]}";
    if (pk_paint_open(spec.c_str(), &h, &info, error, sizeof error) != PK_OK) return std::printf("open failed %s\n", error), 1;
    pk_buffer_free(&info);
    Slic3r::TriangleMesh raw;
    raw.ReadSTLFile(path.c_str(), false);
    const View front = make_view(raw.bounding_box(), 1, -1);
    g_radius_scale = raw.bounding_box().size().maxCoeff() / 60.0;
    Stats stats;
    for (int i = 0; i < 40; ++i) one_step(h, step_json(front, (-0.4 + 0.8 * i / 39.0) * front.ext_u, 0, 0, 1, 3.0, i == 0), stats);
    pk_buffer a{nullptr, 0}, b{nullptr, 0}, render{nullptr, 0};
    pk_paint_get(h, 0, 0, &a, error, sizeof error);
    pk_paint_get(h, 0, 1, &b, error, sizeof error);
    std::printf("check: supports PKP2 %zu bytes, seam PKP2 %zu bytes (expect 0), steps %zu\n", a.size, b.size, stats.total.v.size());
    const std::string file = work + "/check.pkp";
    std::ofstream(file, std::ios::binary).write(reinterpret_cast<const char*>(a.data), std::streamsize(a.size));
    pk_paint_close(h);
    const std::string spec2 = std::string("{\"meshes\":[{\"mesh\":\"") + path + "\",\"support\":\"" + file + "\"}]}";
    if (pk_paint_open(spec2.c_str(), &h, &info, error, sizeof error) != PK_OK) return std::printf("reopen failed %s\n", error), 1;
    std::printf("reopen info: %.*s\n", int(info.size), reinterpret_cast<char*>(info.data));
    pk_buffer_free(&info);
    pk_buffer again{nullptr, 0};
    pk_paint_get(h, 0, 0, &again, error, sizeof error);
    std::printf("round trip bytes %s (%zu vs %zu)\n", a.size == again.size && std::memcmp(a.data, again.data, a.size) == 0 ? "EQUAL" : "DIFFERENT", a.size, again.size);
    int rc = pk_paint_set(h, 0, 1, a.data, a.size, &render, error, sizeof error);
    std::printf("set supports file into seam: rc %d, render %zu bytes\n", rc, render.size);
    pk_buffer_free(&render);
    rc = pk_paint_clear(h, 1, &render, error, sizeof error);
    std::printf("clear seam: rc %d, render %zu bytes\n", rc, render.size);
    pk_buffer_free(&render);
    pk_paint_close(h);
    rc = pk_paint_preview(path.c_str(), 0, file.c_str(), nullptr, nullptr, &render, error, sizeof error);
    std::printf("preview: rc %d, %zu bytes\n", rc, render.size);
    pk_buffer_free(&render);
    // Mismatch: the file belongs to [path], not [other].
    const std::string spec3 = std::string("{\"meshes\":[{\"mesh\":\"") + other + "\",\"support\":\"" + file + "\"}]}";
    if (pk_paint_open(spec3.c_str(), &h, &info, error, sizeof error) != PK_OK) return std::printf("open other failed %s\n", error), 1;
    std::printf("mismatch info: %.*s\n", int(info.size), reinterpret_cast<char*>(info.data));
    pk_buffer_free(&info);
    pk_paint_close(h);
    pk_buffer_free(&a);
    pk_buffer_free(&b);
    pk_buffer_free(&again);
    return 0;
}

// The chunks the steps resent add up to the full render: strokes of all sizes, states and erase from three sides plus fills, then
// the canvas built from the step renders is compared chunk by chunk with pk_paint_render.
static int consistency(const std::string& path, int mode)
{
    Slic3r::TriangleMesh raw;
    if (!raw.ReadSTLFile(path.c_str(), false)) return std::printf("cannot read %s\n", path.c_str()), 1;
    const Slic3r::BoundingBoxf3 box = raw.bounding_box();
    g_radius_scale = box.size().maxCoeff() / 60.0;
    char error[512] = {0};
    long long h = 0;
    pk_buffer info{nullptr, 0};
    const std::string spec = std::string("{\"meshes\":[{\"mesh\":\"") + path + "\"}]}";
    if (pk_paint_open(spec.c_str(), &h, &info, error, sizeof error) != PK_OK) return std::printf("open failed %s\n", error), 1;
    pk_buffer_free(&info);
    g_track = true;
    g_canvas.clear();
    const View front = make_view(box, 1, -1), left = make_view(box, 0, -1), top = make_view(box, 2, 1);
    const int a = 1, b = 2; // two states (colour: slots 1 and 2; supports: enforcer / blocker)
    for (const View* v : {&front, &left, &top}) {
        raster(h, *v, 8, 20, mode, a, 2.0);
        raster(h, *v, 5, 15, mode, b, 8.0);
        raster(h, *v, 4, 15, mode, 0, 1.5);
    }
    Stats fills;
    for (int i = 0; i < 6; ++i) one_step(h, fill_json(front, (-0.3 + 0.12 * i) * front.ext_u, 0.1 * front.ext_v, mode, i % 2 ? a : b, 20.0), fills);
    line(h, front, 0.5, 0.1, 0.9, 40, mode, 0, 3.0);
    g_track = false;
    pk_buffer full{nullptr, 0};
    if (pk_paint_render(h, &full, error, sizeof error) != PK_OK) return std::printf("render failed %s\n", error), 1;
    std::map<std::pair<int, int>, std::string> expected;
    apply_render(full.data, full.size, expected);
    pk_buffer_free(&full);
    pk_paint_close(h);
    size_t same = 0, differ = 0, missing = 0, extra = 0;
    for (const auto& [k, v] : expected) {
        const auto it = g_canvas.find(k);
        if (k.first != mode) continue;
        if (it == g_canvas.end()) ++missing;
        else if (it->second == v) ++same;
        else ++differ;
    }
    for (const auto& [k, v] : g_canvas) if (k.first == mode && !expected.count(k)) ++extra;
    const bool ok = differ == 0 && missing == 0 && extra == 0;
    std::printf("consistency %s mode %d: %s (%zu chunks equal, %zu differ, %zu missing, %zu extra)\n", path.substr(path.rfind('/') + 1).c_str(), mode, ok ? "OK" : "MISMATCH", same, differ, missing, extra);
    return ok ? 0 : 1;
}

int main(int argc, char** argv)
{
    if (argc >= 3 && std::string(argv[1]) == "--consistency") {
        int failed = 0;
        for (int i = 2; i < argc; ++i)
            for (int mode : {0, 2}) failed += consistency(argv[i], mode);
        return failed;
    }
    if (argc == 5 && std::string(argv[1]) == "--check") return check(argv[2], argv[3], argv[4]);
    if (argc >= 3 && std::string(argv[1]) == "--fill") {
        for (int i = 2; i < argc; ++i) bench_fill(argv[i]);
        return 0;
    }
    for (int i = 1; i < argc; ++i) bench(argv[i]);
    return 0;
}
