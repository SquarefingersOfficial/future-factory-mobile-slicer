// Paint session: Orca's TriangleSelector on the meshes of one object, behind pk_paint_*.
#include "pocketknife.h"
#include "pk_paint.hpp"

#include "libslic3r/AABBTreeIndirect.hpp"
#include "libslic3r/Model.hpp"
#include "libslic3r/TriangleMesh.hpp"
#include "libslic3r/TriangleSelector.hpp"

#ifdef __ANDROID__
#include <android/log.h>
#endif
#include <nlohmann/json.hpp>

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <limits>
#include <cstring>
#include <fstream>
#include <map>
#include <memory>
#include <mutex>
#include <set>
#include <string>
#include <unordered_map>
#include <vector>

using namespace Slic3r;
using nlohmann::json;

namespace pocketknife {

StepTiming& last_step_timing()
{
    thread_local StepTiming timing;
    return timing;
}

namespace {

using Clock = std::chrono::steady_clock;
double micros(Clock::time_point from, Clock::time_point to) { return std::chrono::duration<double, std::micro>(to - from).count(); }

// Modes: 0 supports, 1 seam (states 1 enforcer / 2 blocker), 2 colour (state = filament slot 1..24, 0 = the part's own slot).
constexpr int kModes = 3;
constexpr int kColorMode = 2;
// Triangles per render chunk (a spatial cell of the mesh): a brush step resends only the chunks it touched.
size_t chunk_target()
{
    static const size_t value = [] {
        const char* env = std::getenv("PK_PAINT_CHUNK");
        const long parsed = env != nullptr ? std::atol(env) : 0;
        return parsed > 0 ? size_t(parsed) : size_t(400);
    }();
    return value;
}

// Largest render chunk edge in mesh units (mm). A low-poly mesh (big flat faces) has few triangles, so the triangle count alone would give it
// one huge chunk, and every step would resend all paint of the face. Leaves of a triangle that spans several chunks go to the chunk of
// their centroid, so a step resends only the cells it changed.
constexpr double kMaxChunkMm = 10.0;
constexpr int kMaxGrid = 32; // 32^3 cells fit the uint16 chunk id

struct PaintError : std::runtime_error {
    int code;
    PaintError(int c, const std::string& message) : std::runtime_error(message), code(c) {}
};

// TriangleSelector with access to its split trees (they are protected): leaf triangles of one original triangle.
class Selector : public TriangleSelector
{
public:
    explicit Selector(const TriangleMesh& mesh) : TriangleSelector(mesh) {}

    bool faces_away_from(int orig, const Vec3f& view_dir) const { return m_face_normals[orig].dot(view_dir) >= 0.f; }

    // A hash of one original triangle's split tree and leaf states: differs after a step changed it (also for a split that only
    // propagated from a neighbour, which is harmless: that chunk is resent).
    uint64_t fingerprint(int orig) const
    {
        uint64_t h = 1469598103934665603ull;
        const auto mix = [&h](uint64_t v) { h = (h ^ v) * 1099511628211ull; };
        // Fixed stack (no allocation per triangle: this runs for thousands of candidates per step); a tree deeper than that is cut off.
        int stack[192];
        int top = 0;
        stack[top++] = orig;
        while (top > 0) {
            const Triangle& tr = m_triangles[stack[--top]];
            if (tr.is_split()) {
                mix(uint64_t(16 + tr.number_of_split_sides() * 4 + tr.special_side()));
                for (int i = 0; i <= tr.number_of_split_sides() && top < 188; ++i) stack[top++] = tr.children[i];
            } else {
                mix(uint64_t(int(tr.get_state())) + 1);
            }
        }
        return h;
    }

    // Smart fill (Orca's GLGizmoPainterBase on a click): select the connected area around [hit] whose neighbouring facets differ by at most
    // [angle_deg], apply [state] to it, clear the selection. Returns the original triangles the fill touched (their chunks are resent).
    std::vector<int> smart_fill(const Vec3f& hit, int facet_start, const Transform3d& trafo_no_translate, float angle_deg, EnforcerBlockerType state)
    {
        const ClippingPlane no_clipping;
        seed_fill_select_triangles(hit, facet_start, trafo_no_translate, no_clipping, angle_deg, 0.f, Vec3f::UnitZ(), true);
        std::vector<int> touched;
        int last = -1;
        for (const Triangle& tr : m_triangles) {
            if (!tr.valid() || tr.is_split() || !tr.is_selected_by_seed_fill() || tr.source_triangle == last) continue;
            last = tr.source_triangle;
            touched.push_back(last);
        }
        seed_fill_apply_on_triangles(state);
        seed_fill_unselect_all_triangles();
        return touched;
    }

    // Painted leaves of [orig] per render chunk ([chunk_at] of the leaf's centroid): a hash of each chunk's painted leaves (state and corner
    // ids), sorted by chunk. For a triangle that spans several chunks: a step changed exactly the drawn geometry of the chunks whose hash
    // differs (or that appear / disappear). Unpainted leaves are not drawn, so splitting a long sliver far from the brush changes nothing.
    template<class ChunkAt> void cell_fingerprints(int orig, const ChunkAt& chunk_at, std::vector<std::pair<int, uint64_t>>& out) const
    {
        out.clear();
        size_t last = 0;
        int stack[192];
        int top = 0;
        stack[top++] = orig;
        while (top > 0) {
            const Triangle& tr = m_triangles[stack[--top]];
            if (tr.is_split()) {
                for (int i = 0; i <= tr.number_of_split_sides() && top < 188; ++i) stack[top++] = tr.children[i];
                continue;
            }
            if (int(tr.get_state()) <= 0) continue;
            const Vec3f& a = m_vertices[tr.verts_idxs[0]].v;
            const Vec3f& b = m_vertices[tr.verts_idxs[1]].v;
            const Vec3f& c = m_vertices[tr.verts_idxs[2]].v;
            const int chunk = chunk_at((a + b + c) / 3.f);
            // Leaves come in tree order, so neighbours mostly share the chunk of the one before.
            if (last >= out.size() || out[last].first != chunk) {
                last = 0;
                while (last < out.size() && out[last].first != chunk) ++last;
                if (last == out.size()) out.push_back({chunk, 1469598103934665603ull});
            }
            uint64_t& h = out[last].second;
            const auto mix = [&h](uint64_t v) { h = (h ^ v) * 1099511628211ull; };
            mix(uint64_t(int(tr.get_state())) + 1);
            mix((uint64_t(uint32_t(tr.verts_idxs[0])) << 32) | uint32_t(tr.verts_idxs[1]));
            mix(uint64_t(uint32_t(tr.verts_idxs[2])));
        }
        std::sort(out.begin(), out.end());
    }

    // Appends the leaves of [orig] to the soups of the chunk of their centroid ([soups_of] returns null for a chunk that is not wanted).
    template<class ChunkAt, class SoupsOf> void collect_cells(int orig, const Transform3f& to_file, const ChunkAt& chunk_at, const SoupsOf& soups_of) const
    {
        int stack[192];
        int top = 0;
        stack[top++] = orig;
        while (top > 0) {
            const Triangle& tr = m_triangles[stack[--top]];
            if (tr.is_split()) {
                for (int i = 0; i <= tr.number_of_split_sides() && top < 188; ++i) stack[top++] = tr.children[i];
                continue;
            }
            const int state = int(tr.get_state());
            if (state <= 0) continue;
            const Vec3f& a = m_vertices[tr.verts_idxs[0]].v;
            const Vec3f& b = m_vertices[tr.verts_idxs[1]].v;
            const Vec3f& c = m_vertices[tr.verts_idxs[2]].v;
            std::vector<std::vector<float>>* soups = soups_of(chunk_at((a + b + c) / 3.f));
            if (soups == nullptr || size_t(state) >= soups->size()) continue;
            std::vector<float>& out = (*soups)[size_t(state)];
            for (const Vec3f* v : {&a, &b, &c}) {
                const Vec3f p = to_file * *v;
                out.push_back(p.x());
                out.push_back(p.y());
                out.push_back(p.z());
            }
        }
    }

    // Appends the leaves of original triangle [orig] to the soup of their state in [soups] (index = state, 0 never; vertices transformed by [to_file]).
    void collect(int orig, const Transform3f& to_file, std::vector<std::vector<float>>& soups) const
    {
        int stack[192];
        int top = 0;
        stack[top++] = orig;
        while (top > 0) {
            const Triangle& tr = m_triangles[stack[--top]];
            if (tr.is_split()) {
                for (int i = 0; i <= tr.number_of_split_sides() && top < 188; ++i) stack[top++] = tr.children[i];
                continue;
            }
            const int state = int(tr.get_state());
            if (state <= 0 || size_t(state) >= soups.size()) continue;
            std::vector<float>& out = soups[size_t(state)];
            for (int k = 0; k < 3; ++k) {
                const Vec3f p = to_file * m_vertices[tr.verts_idxs[k]].v;
                out.push_back(p.x());
                out.push_back(p.y());
                out.push_back(p.z());
            }
        }
    }
};

struct PaintMesh {
    std::unique_ptr<Model> model;
    ModelVolume* volume = nullptr;
    const TriangleMesh* mesh = nullptr;
    Transform3d to_file = Transform3d::Identity();
    Transform3d from_file = Transform3d::Identity();
    Transform3f to_file_f = Transform3f::Identity();
    AABBTreeIndirect::Tree<3, float> tree;
    std::vector<uint16_t> chunk_of;                 // original triangle -> chunk (a spanning triangle: its first chunk)
    std::vector<std::vector<int>> chunks;           // chunk -> original triangles (a spanning triangle is in every chunk its box touches)
    std::vector<int> span_of;                       // original triangle -> index into spans, -1 = inside one chunk
    std::vector<std::vector<uint16_t>> spans;       // the chunks a spanning triangle's bounding box touches
    std::vector<int32_t> cell_chunk;                // grid cell -> chunk, -1 = none (at most kMaxGrid^3 cells)
    int grid = 1;
    BoundingBoxf3 grid_box;
    Vec3d grid_size = Vec3d::Ones();
    std::unique_ptr<Selector> selector[kModes];
    // Fingerprints after the running stroke's last step: the next step's "before" (consecutive steps share most candidates). Only steps
    // may change the paint while they are kept: a new stroke, a fill, set and clear drop them.
    std::unordered_map<int, uint64_t> stroke_prints[kModes];
    std::unordered_map<int, std::vector<std::pair<int, uint64_t>>> stroke_cells[kModes];
    PaintData pending[kModes];                      // paint loaded from a file, applied when the selector is created
    bool has_pending[kModes] = {false, false, false};

    uint32_t triangle_count() const { return uint32_t(mesh->its.indices.size()); }

    void build_index()
    {
        const auto& its = mesh->its;
        tree = AABBTreeIndirect::build_aabb_tree_over_indexed_triangle_set(its.vertices, its.indices);
        // Chunks: a g * g * g grid over the bounding box, g sized so a chunk holds about chunk_target() triangles of a surface mesh and no
        // cell edge is longer than kMaxChunkMm. A triangle up to two cell edges across belongs to the chunk of its centroid; a bigger one
        // ("spanning") is in every chunk its box touches, and each of its leaves is drawn in the chunk of the leaf's centroid.
        const size_t n = its.indices.size();
        const size_t cells = std::max<size_t>(1, n / chunk_target());
        grid_box = mesh->bounding_box();
        grid_size = grid_box.size().cwiseMax(Vec3d::Constant(1e-6));
        const int by_count = int(std::ceil(std::sqrt(double(cells) / 4.0)));
        const int by_size = int(std::ceil(grid_size.maxCoeff() / kMaxChunkMm));
        grid = std::clamp(std::max(by_count, by_size), 1, kMaxGrid);
        chunks.clear();
        cell_chunk.assign(size_t(grid) * grid * grid, -1);
        spans.clear();
        chunk_of.assign(n, 0);
        span_of.assign(n, -1);
        const auto chunk_of_cell = [this](int key) {
            if (cell_chunk[size_t(key)] < 0) {
                cell_chunk[size_t(key)] = int32_t(chunks.size());
                chunks.emplace_back();
            }
            return uint16_t(cell_chunk[size_t(key)]);
        };
        // Cells are boxes (a flat mesh has thin ones), so "big" is measured against the longest cell edge.
        const float span_limit = float(2.0 * grid_size.maxCoeff() / grid);
        for (size_t i = 0; i < n; ++i) {
            const auto& f = its.indices[i];
            const Vec3f& va = its.vertices[f(0)];
            const Vec3f& vb = its.vertices[f(1)];
            const Vec3f& vc = its.vertices[f(2)];
            if ((va.cwiseMax(vb).cwiseMax(vc) - va.cwiseMin(vb).cwiseMin(vc)).maxCoeff() <= span_limit) {
                // Not bigger than two cells: all of it goes to the chunk of its centroid (cheapest step bookkeeping).
                const Vec3f centre = (va + vb + vc) / 3.f;
                chunk_of[i] = chunk_of_cell(key(cell(centre)));
                chunks[chunk_of[i]].push_back(int(i));
                continue;
            }
            const Vec3i32 a = cell(va), b = cell(vb), c = cell(vc);
            const Vec3i32 lo = a.cwiseMin(b).cwiseMin(c), hi = a.cwiseMax(b).cwiseMax(c);
            // Only the cells the triangle's plane passes through (box / plane overlap, with slack): a sloped triangle does not fill its
            // whole box. Every leaf centroid lies on the plane, so its cell is always one of these.
            const Vec3d normal = (vb - va).cross(vc - va).cast<double>();
            const Vec3d step = grid_size / double(grid);
            const Vec3d half = step * 0.5;
            const double reach = std::abs(normal.x()) * half.x() + std::abs(normal.y()) * half.y() + std::abs(normal.z()) * half.z();
            const double slack = 1e-4 * (reach + normal.norm() * step.maxCoeff()) + 1e-9;
            std::vector<uint16_t> span;
            for (int x = lo.x(); x <= hi.x(); ++x)
                for (int y = lo.y(); y <= hi.y(); ++y)
                    for (int z = lo.z(); z <= hi.z(); ++z) {
                        const Vec3d centre = grid_box.min + Vec3d(x + 0.5, y + 0.5, z + 0.5).cwiseProduct(step);
                        if (std::abs(normal.dot(centre - va.cast<double>())) > reach + slack) continue;
                        const uint16_t chunk = chunk_of_cell(key(Vec3i32(x, y, z)));
                        chunks[chunk].push_back(int(i));
                        span.push_back(chunk);
                    }
            if (span.empty()) { // not reached for a real triangle (its centroid's cell overlaps the plane); keep it drawable anyway
                span.push_back(chunk_of_cell(key(cell((va + vb + vc) / 3.f))));
                chunks[span.front()].push_back(int(i));
            }
            chunk_of[i] = span.front();
            span_of[i] = int(spans.size());
            spans.push_back(std::move(span));
        }
    }

    Vec3i32 cell(const Vec3f& p) const
    {
        const Vec3d u = (p.cast<double>() - grid_box.min).cwiseQuotient(grid_size);
        return Vec3i32(std::clamp(int(u.x() * grid), 0, grid - 1), std::clamp(int(u.y() * grid), 0, grid - 1), std::clamp(int(u.z() * grid), 0, grid - 1));
    }

    int key(const Vec3i32& c) const { return (c.x() * grid + c.y()) * grid + c.z(); }

    // The chunk of a point of a spanning triangle (its cell is one of the triangle's chunks); -1 if the cell has no chunk.
    int chunk_at(const Vec3f& p) const
    {
        return cell_chunk[size_t(key(cell(p)))];
    }

    // The chunks a step that changed [orig] must resend, by its leaf hashes before ([before]) and after.
    void changed_chunks(const Selector& selector, int orig, const std::vector<std::pair<int, uint64_t>>& before, std::vector<std::pair<int, uint64_t>>& scratch, std::set<int>& dirty) const
    {
        selector.cell_fingerprints(orig, [this](const Vec3f& p) { return chunk_at(p); }, scratch);
        size_t i = 0, j = 0;
        while (i < before.size() || j < scratch.size()) {
            if (j == scratch.size() || (i < before.size() && before[i].first < scratch[j].first)) {
                dirty.insert(before[i++].first);
            } else if (i == before.size() || scratch[j].first < before[i].first) {
                dirty.insert(scratch[j++].first);
            } else {
                if (before[i].second != scratch[j].second) dirty.insert(before[i].first);
                ++i;
                ++j;
            }
        }
    }

    Selector& ensure(int mode)
    {
        if (selector[mode] == nullptr) {
            selector[mode] = std::make_unique<Selector>(*mesh);
            if (has_pending[mode]) {
                selector[mode]->deserialize(pending[mode].splitting);
                pending[mode] = PaintData();
                has_pending[mode] = false;
            }
        }
        return *selector[mode];
    }

    void forget_stroke(int mode)
    {
        stroke_prints[mode].clear();
        stroke_cells[mode].clear();
    }

    void set_paint(int mode, PaintData&& data)
    {
        forget_stroke(mode);
        if (data.triangles != triangle_count()) throw PaintError(PK_PAINT_MISMATCH, "paint has " + std::to_string(data.triangles) + " triangles, mesh has " + std::to_string(triangle_count()));
        if (data.splitting.triangles_to_split.empty()) {
            clear(mode);
            return;
        }
        if (selector[mode] != nullptr) {
            selector[mode]->deserialize(data.splitting);
        } else {
            pending[mode] = std::move(data);
            has_pending[mode] = true;
        }
    }

    void clear(int mode)
    {
        forget_stroke(mode);
        selector[mode].reset();
        pending[mode] = PaintData();
        has_pending[mode] = false;
    }

    std::vector<uint8_t> get_paint(int mode)
    {
        if (selector[mode] != nullptr) {
            const auto data = selector[mode]->serialize();
            if (data.triangles_to_split.empty()) return {};
            return encode(mode, data);
        }
        if (has_pending[mode]) return encode(mode, pending[mode].splitting);
        return {};
    }

    std::vector<uint8_t> encode(int mode, const TriangleSelector::TriangleSplittingData& data) const
    {
        return mode == kColorMode ? pkp3_encode(triangle_count(), data) : pkp2_encode(triangle_count(), data);
    }

    bool painted(int mode) const { return has_pending[mode] || selector[mode] != nullptr; }
};

// ---- render encoding ---------------------------------------------------------------------------------------------------------

struct Writer {
    std::vector<uint8_t> bytes;
    void u8(uint8_t v) { bytes.push_back(v); }
    void u16(uint16_t v) { u8(uint8_t(v)); u8(uint8_t(v >> 8)); }
    void u32(uint32_t v) { for (int i = 0; i < 4; ++i) u8(uint8_t(v >> (8 * i))); }
    void floats(const std::vector<float>& v)
    {
        const size_t base = bytes.size();
        bytes.resize(base + v.size() * 4);
        if (!v.empty()) std::memcpy(bytes.data() + base, v.data(), v.size() * 4);
    }
};

// One block (mesh, mode): the listed chunks (all when [only] is null; "full" then drops every chunk first). Render format v2 (pocketknife.h):
// per chunk uint16 id, uint8 groups, per group uint8 state + uint32 triangles, then the floats of the groups in order.
void write_block(Writer& w, int mesh_index, PaintMesh& mesh, int mode, const std::set<int>* only)
{
    w.u8(uint8_t(mesh_index));
    w.u8(uint8_t(mode));
    w.u8(only == nullptr ? 1 : 0);
    std::vector<int> ids;
    if (only != nullptr) ids.assign(only->begin(), only->end());
    else if (mesh.painted(mode)) {
        for (size_t c = 0; c < mesh.chunks.size(); ++c) ids.push_back(int(c));
    }
    // An unpainted mode has no selector: a full block with no chunks clears it on the canvas.
    const bool has_selector = mesh.painted(mode);
    if (has_selector) mesh.ensure(mode);
    const size_t states = mode == kColorMode ? size_t(kMaxColorState) + 1 : 3;
    std::vector<std::pair<int, std::vector<std::vector<float>>>> all;
    all.reserve(ids.size());
    if (has_selector) {
        const Selector& selector = *mesh.selector[mode];
        std::unordered_map<int, size_t> slot;
        std::vector<int> spanning;
        for (int c : ids) {
            slot[c] = all.size();
            all.push_back({c, std::vector<std::vector<float>>(states)});
            for (int orig : mesh.chunks[c]) {
                if (mesh.span_of[orig] < 0) selector.collect(orig, mesh.to_file_f, all.back().second);
                else spanning.push_back(orig);
            }
        }
        // A spanning triangle is listed in several of the chunks: walk its tree once and drop its leaves into the wanted chunks.
        std::sort(spanning.begin(), spanning.end());
        spanning.erase(std::unique(spanning.begin(), spanning.end()), spanning.end());
        const auto chunk_at = [&mesh](const Vec3f& p) { return mesh.chunk_at(p); };
        const auto soups_of = [&](int chunk) -> std::vector<std::vector<float>>* {
            const auto it = slot.find(chunk);
            return it == slot.end() ? nullptr : &all[it->second].second;
        };
        for (int orig : spanning) selector.collect_cells(orig, mesh.to_file_f, chunk_at, soups_of);
    } else {
        for (int c : ids) all.push_back({c, std::vector<std::vector<float>>(states)});
    }
    std::vector<std::pair<int, std::vector<std::vector<float>>>*> out;
    for (auto& entry : all) {
        bool any = false;
        for (const auto& soup : entry.second) any = any || !soup.empty();
        if (only == nullptr && !any) continue;
        out.push_back(&entry);
    }
    w.u32(uint32_t(out.size()));
    for (auto* entry : out) {
        const int c = entry->first;
        auto& soups = entry->second;
        w.u16(uint16_t(c));
        uint8_t groups = 0;
        for (const auto& soup : soups) groups += soup.empty() ? 0 : 1;
        w.u8(groups);
        for (size_t state = 0; state < soups.size(); ++state) {
            if (soups[state].empty()) continue;
            w.u8(uint8_t(state));
            w.u32(uint32_t(soups[state].size() / 9));
        }
        for (const auto& soup : soups) w.floats(soup);
    }
}

void fill_buffer(pk_buffer* buffer, const std::vector<uint8_t>& bytes)
{
    buffer->data = nullptr;
    buffer->size = 0;
    if (bytes.empty()) return;
    buffer->data = static_cast<unsigned char*>(std::malloc(bytes.size()));
    std::memcpy(buffer->data, bytes.data(), bytes.size());
    buffer->size = bytes.size();
}

void load_mesh(PaintMesh& mesh, const std::string& path, bool part)
{
    mesh.model = std::make_unique<Model>();
    ModelObject* object = mesh.model->add_object();
    mesh.volume = add_mesh_volume(*object, path, part);
    if (object->volumes.size() != 1) throw PaintError(PK_INVALID_ARGUMENT, "a painted mesh must be a single volume");
    mesh.mesh = &mesh.volume->mesh();
    if (mesh.mesh->its.indices.empty()) throw PaintError(PK_INVALID_ARGUMENT, "mesh has no triangles");
    mesh.to_file = mesh.volume->get_matrix();
    mesh.from_file = mesh.to_file.inverse();
    mesh.to_file_f = mesh.to_file.cast<float>();
    mesh.build_index();
}

class Session
{
public:
    std::vector<std::unique_ptr<PaintMesh>> meshes;
    std::mutex mutex;
    // The previous step's hit of the running stroke.
    int prev_mesh = -1;
    int prev_facet = -1;
    Vec3f prev_hit = Vec3f::Zero();

    // Returns whether the ray hit; renders the touched chunks into [w].
    bool step(const json& s, Writer& w, double& distance)
    {
        const int mode = s.at("mode").get<int>();
        const int state = s.at("state").get<int>();
        if (mode < 0 || mode >= kModes || state < 0 || state > (mode == kColorMode ? kMaxColorState : 2)) throw PaintError(PK_INVALID_ARGUMENT, "invalid mode or state");
        const bool fill = s.value("fill", false);
        const float angle = s.value("angle", 30.f);
        const float radius = fill ? 0.f : s.at("radius").get<float>();
        const bool first = s.value("first", false);
        const Vec3d origin_file = vec3(s.at("origin")), dir_file = vec3(s.at("dir")), camera_file = vec3(s.at("camera"));

        StepTiming& timing = last_step_timing();
        timing = StepTiming();
        const auto t0 = Clock::now();
        int best_mesh = -1;
        igl::Hit<float> best;
        best.t = std::numeric_limits<float>::infinity();
        for (size_t m = 0; m < meshes.size(); ++m) {
            PaintMesh& mesh = *meshes[m];
            const Vec3d origin = mesh.from_file * origin_file;
            const Vec3d dir = (mesh.from_file.linear() * dir_file).normalized();
            igl::Hit<float> hit;
            if (AABBTreeIndirect::intersect_ray_first_hit(mesh.mesh->its.vertices, mesh.mesh->its.indices, mesh.tree, origin, dir, hit) && hit.t < best.t) {
                best = hit;
                best_mesh = int(m);
            }
        }
        if (first || best_mesh < 0) prev_mesh = -1;
        if (first || fill)
            for (auto& m : meshes) m->forget_stroke(mode);
        if (best_mesh < 0) return false;
        const auto t1 = Clock::now();
        timing.raycast = micros(t0, t1);

        distance = double(best.t);
        PaintMesh& mesh = *meshes[best_mesh];
        Selector& selector = mesh.ensure(mode);
        const Vec3d origin = mesh.from_file * origin_file;
        const Vec3d dir = (mesh.from_file.linear() * dir_file).normalized();
        const Vec3f hit_point = (origin + dir * double(best.t)).cast<float>();
        const Vec3f camera = (mesh.from_file * camera_file).cast<float>();
        const TriangleSelector::ClippingPlane no_clipping;
        const Transform3d trafo_no_translate = Transform3d(mesh.to_file.linear());

        if (fill) {
            // One tap = one fill: no stroke state, the next brush step starts a new stroke.
            prev_mesh = -1;
            const std::vector<int> touched = selector.smart_fill(hit_point, best.id, trafo_no_translate, std::clamp(angle, 0.f, 90.f), EnforcerBlockerType(state));
            const auto t2 = Clock::now();
            timing.select = micros(t1, t2);
            std::set<int> dirty;
            for (int orig : touched) {
                if (mesh.span_of[orig] < 0) dirty.insert(mesh.chunk_of[orig]);
                else for (uint16_t chunk : mesh.spans[size_t(mesh.span_of[orig])]) dirty.insert(chunk);
            }
            timing.chunks = dirty.size();
            write_block_header_and_chunks(w, best_mesh, mesh, mode, dirty);
            timing.geometry = micros(t2, Clock::now());
            timing.triangles = w.bytes.size() / 36;
            return true;
        }

        std::unique_ptr<TriangleSelector::Cursor> cursor;
        int facet_start = best.id;
        std::vector<Vec3f> path{hit_point};
        if (prev_mesh == best_mesh && prev_facet >= 0) {
            cursor = TriangleSelector::DoublePointCursor::cursor_factory(prev_hit, hit_point, camera, radius, TriangleSelector::CursorType::CIRCLE, mesh.to_file, no_clipping);
            facet_start = prev_facet;
            path.push_back(prev_hit);
        } else {
            cursor = TriangleSelector::SinglePointCursor::cursor_factory(hit_point, camera, radius, TriangleSelector::CursorType::CIRCLE, mesh.to_file, no_clipping);
        }
        // Triangles the step may change: those whose bounding box touches the cursor's tube (the view-direction extrusion of the capsule,
        // a conservative bounding-sphere test per tree node) and that face the camera (Orca's visibility test). Their split trees are
        // fingerprinted before and after the patch; the chunks of the ones that differ are resent.
        const Vec3f d = ((path.size() > 1 ? path.back() : path.front()) - camera).normalized();
        const Vec3f p0 = path.front(), p1 = path.back();
        Vec3f seg = p1 - p0;
        seg -= seg.dot(d) * d;
        const float seg_len2 = seg.squaredNorm();
        std::vector<int> candidates;
        const auto in_tube = [&](const AABBTreeIndirect::Tree<3, float>::Node& node) {
            const Vec3f centre = node.bbox.center();
            const float reach = radius + 0.5f * node.bbox.sizes().norm() + 1e-3f;
            Vec3f w = centre - p0;
            w -= w.dot(d) * d;
            const float t = seg_len2 > 1e-12f ? std::clamp(w.dot(seg) / seg_len2, 0.f, 1.f) : 0.f;
            return (w - t * seg).squaredNorm() <= reach * reach;
        };
        AABBTreeIndirect::traverse(mesh.tree, in_tube, [&](const AABBTreeIndirect::Tree<3, float>::Node& node) {
            if (!selector.faces_away_from(int(node.idx), d)) candidates.push_back(int(node.idx));
            return true;
        });
        // A spanning triangle (bigger than a chunk) gets a hash per chunk instead, so only the chunks the step changed are resent.
        const auto chunk_at = [&mesh](const Vec3f& p) { return mesh.chunk_at(p); };
        auto& prints = mesh.stroke_prints[mode];
        auto& cells = mesh.stroke_cells[mode];
        std::vector<uint64_t> before(candidates.size());
        std::vector<std::vector<std::pair<int, uint64_t>>> before_cells;
        std::vector<int> cells_index(candidates.size(), -1);
        for (size_t i = 0; i < candidates.size(); ++i) {
            const int orig = candidates[i];
            if (mesh.span_of[orig] < 0) {
                const auto it = prints.find(orig);
                before[i] = it != prints.end() ? it->second : selector.fingerprint(orig);
            } else {
                cells_index[i] = int(before_cells.size());
                const auto it = cells.find(orig);
                if (it != cells.end()) {
                    before_cells.push_back(std::move(it->second));
                } else {
                    before_cells.emplace_back();
                    selector.cell_fingerprints(orig, chunk_at, before_cells.back());
                }
            }
        }
        const auto t2 = Clock::now();
        timing.candidates = micros(t1, t2);

        selector.select_patch(facet_start, std::move(cursor), EnforcerBlockerType(state), trafo_no_translate, true);
        prev_mesh = best_mesh;
        prev_facet = best.id;
        prev_hit = hit_point;
        const auto t3 = Clock::now();
        timing.select = micros(t2, t3);

        std::set<int> dirty;
        std::vector<std::pair<int, uint64_t>> scratch;
        for (size_t i = 0; i < candidates.size(); ++i) {
            const int orig = candidates[i];
            if (cells_index[i] >= 0) {
                mesh.changed_chunks(selector, orig, before_cells[size_t(cells_index[i])], scratch, dirty);
                cells[orig] = scratch;
            } else {
                const uint64_t after = selector.fingerprint(orig);
                if (after != before[i]) dirty.insert(mesh.chunk_of[orig]);
                prints[orig] = after;
            }
        }
        const auto t4 = Clock::now();
        timing.candidates += micros(t3, t4);
        timing.chunks = dirty.size();
        write_block_header_and_chunks(w, best_mesh, mesh, mode, dirty);
        timing.geometry = micros(t4, Clock::now());
        timing.triangles = w.bytes.size() / 36;
#ifdef __ANDROID__
        if (timing.raycast + timing.select + timing.candidates + timing.geometry > 5000)
            __android_log_print(ANDROID_LOG_INFO, "PK_PAINT", "slow step: ray %.1f select %.1f candidates %.1f (%zu) geometry %.1f ms, %zu chunks, %zu triangles", timing.raycast / 1000, timing.select / 1000, timing.candidates / 1000, candidates.size(), timing.geometry / 1000, timing.chunks, timing.triangles);
#endif
        return true;
    }

    void write_block_header_and_chunks(Writer& w, int mesh_index, PaintMesh& mesh, int mode, const std::set<int>& dirty)
    {
        w.u32(1);
        write_block(w, mesh_index, mesh, mode, &dirty);
    }

    static Vec3d vec3(const json& j)
    {
        if (!j.is_array() || j.size() != 3) throw PaintError(PK_INVALID_ARGUMENT, "expected 3 numbers");
        return Vec3d(j[0].get<double>(), j[1].get<double>(), j[2].get<double>());
    }

    PaintMesh& mesh_at(int index)
    {
        if (index < 0 || size_t(index) >= meshes.size()) throw PaintError(PK_INVALID_ARGUMENT, "no such mesh");
        return *meshes[index];
    }

    static void check_mode(int mode)
    {
        if (mode < 0 || mode >= kModes) throw PaintError(PK_INVALID_ARGUMENT, "invalid mode");
    }

    void render_blocks(Writer& w, const std::vector<std::pair<int, int>>& blocks)
    {
        w.u32(uint32_t(blocks.size()));
        for (const auto& [m, mode] : blocks) write_block(w, m, *meshes[m], mode, nullptr);
    }
};

std::mutex g_registry_mutex;
std::map<long long, std::shared_ptr<Session>> g_sessions;
long long g_next_handle = 1;

std::shared_ptr<Session> find_session(long long handle)
{
    std::lock_guard<std::mutex> lock(g_registry_mutex);
    const auto it = g_sessions.find(handle);
    if (it == g_sessions.end()) throw PaintError(PK_INVALID_ARGUMENT, "unknown paint session");
    return it->second;
}

void set_error(char* error, size_t error_len, const std::string& message)
{
    if (error != nullptr && error_len > 0) std::snprintf(error, error_len, "%s", message.c_str());
}

template<class Fn> int guarded(char* error, size_t error_len, Fn&& fn)
{
    try {
        fn();
        return PK_OK;
    } catch (const PaintError& e) {
        set_error(error, error_len, e.what());
        return e.code;
    } catch (const json::exception& e) {
        set_error(error, error_len, std::string("bad paint request: ") + e.what());
        return PK_INVALID_ARGUMENT;
    } catch (const std::exception& e) {
        set_error(error, error_len, e.what());
        return PK_ERROR;
    } catch (...) {
        set_error(error, error_len, "unknown error");
        return PK_ERROR;
    }
}

// Reads a PKP2 file (PKP3 for the colour mode) for [mesh]; false when unreadable or for another mesh (the caller drops it).
bool load_paint_file(PaintMesh& mesh, int mode, const json& entry, const char* key)
{
    if (!entry.contains(key) || entry.at(key).is_null()) return false;
    PaintData data;
    std::string error;
    const std::string path = entry.at(key).get<std::string>();
    if (!(mode == kColorMode ? pkp3_read_file(path, data, error) : pkp2_read_file(path, data, error))) return true;
    if (data.triangles != mesh.triangle_count()) return true;
    mesh.set_paint(mode, std::move(data));
    return false;
}

} // namespace

} // namespace pocketknife

using namespace pocketknife;

extern "C" void pk_buffer_free(pk_buffer* buffer)
{
    if (buffer == nullptr) return;
    std::free(buffer->data);
    buffer->data = nullptr;
    buffer->size = 0;
}

extern "C" int pk_paint_open(const char* spec_json, long long* handle, pk_buffer* info, char* error, size_t error_len)
{
    if (spec_json == nullptr || handle == nullptr) {
        set_error(error, error_len, "spec and handle are required");
        return PK_INVALID_ARGUMENT;
    }
    return guarded(error, error_len, [&] {
        const json spec = json::parse(spec_json);
        auto session = std::make_shared<Session>();
        json out = {{"meshes", json::array()}};
        for (const json& entry : spec.at("meshes")) {
            auto mesh = std::make_unique<PaintMesh>();
            load_mesh(*mesh, entry.at("mesh").get<std::string>(), entry.value("part", false));
            const bool support_dropped = load_paint_file(*mesh, 0, entry, "support");
            const bool seam_dropped = load_paint_file(*mesh, 1, entry, "seam");
            const bool color_dropped = load_paint_file(*mesh, kColorMode, entry, "color");
            out["meshes"].push_back({{"triangles", mesh->triangle_count()}, {"supportDropped", support_dropped}, {"seamDropped", seam_dropped}, {"colorDropped", color_dropped}});
            session->meshes.push_back(std::move(mesh));
        }
        if (session->meshes.empty()) throw PaintError(PK_INVALID_ARGUMENT, "no meshes");
        if (info != nullptr) {
            const std::string text = out.dump();
            fill_buffer(info, std::vector<uint8_t>(text.begin(), text.end()));
        }
        std::lock_guard<std::mutex> lock(g_registry_mutex);
        *handle = g_next_handle++;
        g_sessions[*handle] = std::move(session);
    });
}

extern "C" int pk_paint_step(long long handle, const char* step_json, int* hit, double* distance, pk_buffer* render, char* error, size_t error_len)
{
    if (step_json == nullptr || hit == nullptr || distance == nullptr || render == nullptr) return PK_INVALID_ARGUMENT;
    render->data = nullptr;
    render->size = 0;
    return guarded(error, error_len, [&] {
        const auto session = find_session(handle);
        const json step = json::parse(step_json);
        std::lock_guard<std::mutex> lock(session->mutex);
        Writer w;
        *distance = 0;
        *hit = session->step(step, w, *distance) ? 1 : 0;
        if (*hit != 0) fill_buffer(render, w.bytes);
    });
}

extern "C" int pk_paint_get(long long handle, int mesh, int mode, pk_buffer* paint, char* error, size_t error_len)
{
    if (paint == nullptr) return PK_INVALID_ARGUMENT;
    paint->data = nullptr;
    paint->size = 0;
    return guarded(error, error_len, [&] {
        const auto session = find_session(handle);
        std::lock_guard<std::mutex> lock(session->mutex);
        Session::check_mode(mode);
        fill_buffer(paint, session->mesh_at(mesh).get_paint(mode));
    });
}

extern "C" int pk_paint_set(long long handle, int mesh, int mode, const unsigned char* paint, size_t size, pk_buffer* render, char* error, size_t error_len)
{
    if (render == nullptr) return PK_INVALID_ARGUMENT;
    render->data = nullptr;
    render->size = 0;
    return guarded(error, error_len, [&] {
        const auto session = find_session(handle);
        std::lock_guard<std::mutex> lock(session->mutex);
        Session::check_mode(mode);
        PaintMesh& m = session->mesh_at(mesh);
        if (size == 0) {
            m.clear(mode);
        } else {
            PaintData data;
            std::string message;
            if (!(mode == kColorMode ? pkp3_decode(paint, size, data, message) : pkp2_decode(paint, size, data, message))) throw PaintError(PK_INVALID_ARGUMENT, message);
            m.set_paint(mode, std::move(data));
        }
        session->prev_mesh = -1;
        Writer w;
        session->render_blocks(w, {{mesh, mode}});
        fill_buffer(render, w.bytes);
    });
}

extern "C" int pk_paint_clear(long long handle, int mode, pk_buffer* render, char* error, size_t error_len)
{
    if (render == nullptr) return PK_INVALID_ARGUMENT;
    render->data = nullptr;
    render->size = 0;
    return guarded(error, error_len, [&] {
        const auto session = find_session(handle);
        std::lock_guard<std::mutex> lock(session->mutex);
        Session::check_mode(mode);
        std::vector<std::pair<int, int>> blocks;
        for (size_t m = 0; m < session->meshes.size(); ++m) {
            session->meshes[m]->clear(mode);
            blocks.push_back({int(m), mode});
        }
        session->prev_mesh = -1;
        Writer w;
        session->render_blocks(w, blocks);
        fill_buffer(render, w.bytes);
    });
}

extern "C" int pk_paint_render(long long handle, pk_buffer* render, char* error, size_t error_len)
{
    if (render == nullptr) return PK_INVALID_ARGUMENT;
    render->data = nullptr;
    render->size = 0;
    return guarded(error, error_len, [&] {
        const auto session = find_session(handle);
        std::lock_guard<std::mutex> lock(session->mutex);
        std::vector<std::pair<int, int>> blocks;
        for (size_t m = 0; m < session->meshes.size(); ++m)
            for (int mode = 0; mode < kModes; ++mode) blocks.push_back({int(m), mode});
        Writer w;
        session->render_blocks(w, blocks);
        fill_buffer(render, w.bytes);
    });
}

extern "C" void pk_paint_close(long long handle)
{
    std::lock_guard<std::mutex> lock(g_registry_mutex);
    g_sessions.erase(handle);
}

extern "C" int pk_paint_preview(const char* mesh_path, int part, const char* support, const char* seam, const char* color, pk_buffer* render, char* error, size_t error_len)
{
    if (mesh_path == nullptr || render == nullptr) return PK_INVALID_ARGUMENT;
    render->data = nullptr;
    render->size = 0;
    return guarded(error, error_len, [&] {
        PaintMesh mesh;
        load_mesh(mesh, mesh_path, part != 0);
        json entry = json::object();
        if (support != nullptr) entry["support"] = support;
        if (seam != nullptr) entry["seam"] = seam;
        if (color != nullptr) entry["color"] = color;
        load_paint_file(mesh, 0, entry, "support");
        load_paint_file(mesh, 1, entry, "seam");
        load_paint_file(mesh, kColorMode, entry, "color");
        Writer w;
        w.u32(kModes);
        for (int mode = 0; mode < kModes; ++mode) write_block(w, 0, mesh, mode, nullptr);
        fill_buffer(render, w.bytes);
    });
}

// Colour paint remap (color-painting spec AC22): a pure bitstream rewrite of PKP3 files (states are coded per leaf, so no mesh is needed).
extern "C" int pk_paint_remap(const char* spec_json, pk_buffer* result, char* error, size_t error_len)
{
    if (spec_json == nullptr || result == nullptr) return PK_INVALID_ARGUMENT;
    result->data = nullptr;
    result->size = 0;
    return guarded(error, error_len, [&] {
        const json spec = json::parse(spec_json);
        std::vector<int> map;
        for (const json& v : spec.at("map")) {
            const int state = v.get<int>();
            if (state < 0 || state > kMaxColorState) throw PaintError(PK_INVALID_ARGUMENT, "map value outside 0.." + std::to_string(kMaxColorState));
            map.push_back(state);
        }
        if (map.size() != size_t(kMaxColorState) + 1) throw PaintError(PK_INVALID_ARGUMENT, "map needs " + std::to_string(kMaxColorState + 1) + " entries (old state 0.." + std::to_string(kMaxColorState) + ")");
        json out = {{"files", json::array()}};
        for (const json& entry : spec.at("files")) {
            const std::string in_path = entry.at("in").get<std::string>(), out_path = entry.at("out").get<std::string>();
            PaintData in, remapped;
            std::string message;
            if (!pkp3_read_file(in_path, in, message)) throw PaintError(PK_INVALID_ARGUMENT, message);
            bool empty = false;
            uint32_t mask = 0;
            if (!paint_remap_states(in, map, remapped, empty, mask, message)) throw PaintError(PK_INVALID_ARGUMENT, message);
            if (!empty) {
                const std::vector<uint8_t> bytes = pkp3_encode(in.triangles, remapped.splitting);
                std::ofstream file(out_path, std::ios::binary | std::ios::trunc);
                file.write(reinterpret_cast<const char*>(bytes.data()), std::streamsize(bytes.size()));
                if (!file) throw PaintError(PK_ERROR, "could not write paint file");
            }
            out["files"].push_back({{"empty", empty}, {"mask", mask}});
        }
        const std::string text = out.dump();
        fill_buffer(result, std::vector<uint8_t>(text.begin(), text.end()));
    });
}
