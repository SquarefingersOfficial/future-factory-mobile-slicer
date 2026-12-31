#include "pocketknife.h"
#include "pk_flush.hpp"
#include "pk_paint.hpp"

#include "libslic3r/libslic3r.h"
#include "libslic3r/libslic3r_version.h"
#include "libslic3r/Model.hpp"
#include "libslic3r/Print.hpp"
#include "libslic3r/Layer.hpp"
#include "libslic3r/PrintConfig.hpp"
#include "libslic3r/TriangleMesh.hpp"
#include "libslic3r/TriangleSelector.hpp"
#include "libslic3r/Utils.hpp"
#include "libslic3r/GCode/GCodeProcessor.hpp"
#include "libslic3r/Format/STL.hpp"
#include "libslic3r/Format/bbs_3mf.hpp"
#include "libslic3r/Preset.hpp"
#include "libslic3r/ProjectTask.hpp"
#include "libslic3r/Arrange.hpp"
#include "libslic3r/ClipperUtils.hpp"
#include "libslic3r/Polygon.hpp"
#include "libslic3r/ExPolygon.hpp"
#include "libslic3r/PNGReadWrite.hpp"
#include "libslic3r/GCode/ThumbnailData.hpp"
#include "libslic3r/GCode/WipeTower.hpp"
#include "libslic3r/GCode/WipeTowerEstimate.hpp"
#include "libslic3r/FlushVolCalc.hpp"

#include <nlohmann/json.hpp>

#include <boost/algorithm/string.hpp>
#include <boost/filesystem.hpp>
#include <boost/log/core.hpp>
#include <boost/log/trivial.hpp>
#include <boost/log/attributes/value_extraction.hpp>
#include <boost/log/expressions.hpp>
#include <boost/log/sinks/basic_sink_backend.hpp>
#include <boost/log/sinks/sync_frontend.hpp>
#include <boost/make_shared.hpp>
#include <atomic>
#include <condition_variable>
#include <deque>
#include <thread>
#include <cstdio>
#include <cmath>
#include <cstring>
#include <fstream>
#include <iomanip>
#include <limits>
#include <functional>
#include <locale>
#include <mutex>
#include <map>
#include <set>
#include <sstream>
#include <string>

using namespace Slic3r;

namespace {


// The app never shows Orca's actual-speed view and the result's moves are not read, but those vertices roughly triple the move list of
// a long print (peak 1.9 GB instead of 1.2 GB at 1.7M moves) and got the app killed by the iOS memory limit while generating G-code.
[[maybe_unused]] const bool skip_actual_speed_moves = (GCodeProcessor::s_SkipActualSpeedMoves = true);

// ---- Log forwarding (pk_set_log_callback) ---------------------------------------------------------------------------------
// A boost.log sink (warning and above) and the slice stage lines go into a bounded queue; a worker thread hands them to the
// callback. When the queue is full the entry is dropped and counted, so a chatty slicer is never blocked by a slow logger.
class LogForwarder
{
public:
    static LogForwarder& instance()
    {
        static LogForwarder forwarder;
        return forwarder;
    }

    void set(pk_log_cb cb, void* user)
    {
        std::lock_guard<std::mutex> install(m_install_mutex);
        stop();
        if (cb == nullptr) return;
        {
            std::lock_guard<std::mutex> lock(m_mutex);
            m_cb = cb;
            m_user = user;
            m_stop = false;
            m_queue.clear();
            m_dropped = 0;
        }
        m_enabled.store(true);
        m_sink = boost::make_shared<Sink>(boost::make_shared<Backend>());
        m_sink->set_filter(boost::log::trivial::severity >= boost::log::trivial::warning);
        boost::log::core::get()->add_sink(m_sink);
        m_thread = std::thread([this] { run(); });
    }

    /// Queues one entry (any thread). Never blocks beyond a short mutex hold.
    void push(int level, std::string text)
    {
        if (!m_enabled.load(std::memory_order_relaxed)) return;
        if (text.size() > kMaxText) {
            text.resize(kMaxText);
            text += "...";
        }
        {
            std::lock_guard<std::mutex> lock(m_mutex);
            if (m_stop) return;
            if (m_queue.size() >= kCapacity) {
                ++m_dropped;
                return;
            }
            m_queue.push_back({level, std::move(text)});
        }
        m_wake.notify_one();
    }

private:
    struct Entry { int level; std::string text; };

    class Backend : public boost::log::sinks::basic_sink_backend<boost::log::sinks::synchronized_feeding>
    {
    public:
        void consume(const boost::log::record_view& rec)
        {
            auto severity = boost::log::extract<boost::log::trivial::severity_level>("Severity", rec);
            int level = PK_LOG_WARNING;
            if (severity && *severity >= boost::log::trivial::error) level = PK_LOG_ERROR;
            const auto message = boost::log::extract<std::string>("Message", rec);
            LogForwarder::instance().push(level, message ? *message : std::string());
        }
    };
    using Sink = boost::log::sinks::synchronous_sink<Backend>;

    static constexpr size_t kCapacity = 256;
    static constexpr size_t kMaxText = 2000;

    void stop()
    {
        if (m_sink) {
            boost::log::core::get()->remove_sink(m_sink);
            m_sink->flush();
            m_sink.reset();
        }
        m_enabled.store(false);
        {
            std::lock_guard<std::mutex> lock(m_mutex);
            m_stop = true;
        }
        m_wake.notify_all();
        if (m_thread.joinable()) m_thread.join();
    }

    void run()
    {
        for (;;) {
            std::deque<Entry> batch;
            size_t dropped = 0;
            pk_log_cb cb;
            void* user;
            bool last;
            {
                std::unique_lock<std::mutex> lock(m_mutex);
                m_wake.wait(lock, [this] { return m_stop || !m_queue.empty() || m_dropped > 0; });
                batch.swap(m_queue);
                dropped = m_dropped;
                m_dropped = 0;
                cb = m_cb;
                user = m_user;
                last = m_stop;
            }
            for (const Entry& e : batch) cb(e.level, e.text.c_str(), user);
            if (dropped > 0) {
                const std::string note = std::to_string(dropped) + " messages dropped";
                cb(PK_LOG_WARNING, note.c_str(), user);
            }
            if (last) return;
        }
    }

    std::mutex m_install_mutex;
    std::mutex m_mutex;
    std::condition_variable m_wake;
    std::deque<Entry> m_queue;
    size_t m_dropped = 0;
    bool m_stop = true;
    pk_log_cb m_cb = nullptr;
    void* m_user = nullptr;
    std::atomic<bool> m_enabled{false};
    std::thread m_thread;
    boost::shared_ptr<Sink> m_sink;
};

// Slice stage lines at info level: Orca's status texts, except the per-layer G-code counter.
void log_stage(const std::string& text)
{
    if (text.empty() || text.rfind("Generating G-code: layer", 0) == 0) return;
    LogForwarder::instance().push(PK_LOG_INFO, "stage: " + text);
}

// Points and paths of the sliced extrusions, the base of the move-count estimate below.
struct ExtrusionCount { size_t points = 0; size_t paths = 0; };

void count_extrusions(const ExtrusionEntity* entity, ExtrusionCount& count)
{
    if (const auto* collection = dynamic_cast<const ExtrusionEntityCollection*>(entity)) {
        for (const ExtrusionEntity* child : collection->entities) count_extrusions(child, count);
        return;
    }
    const ExtrusionPaths* paths = nullptr;
    if (const auto* multi = dynamic_cast<const ExtrusionMultiPath*>(entity)) paths = &multi->paths;
    else if (const auto* loop = dynamic_cast<const ExtrusionLoop*>(entity)) paths = &loop->paths;
    if (paths != nullptr) {
        for (const ExtrusionPath& path : *paths) count.points += path.polyline.size();
    } else if (const auto* path = dynamic_cast<const ExtrusionPath*>(entity)) {
        count.points += path->polyline.size();
    }
    count.paths++;
}

// Upper estimate of the G-code processor's move count, reserved before export so the move list never grows by copying (a copy holds
// the old and the new buffer, and the freed one still counted against the iOS memory limit: peak 1.28 GB instead of 1.03 GB at 2.4M
// moves). Measured 0.88 to 1.14 moves per point (tree supports highest); the reserve beyond the real count is never touched, so it
// costs address space, not memory. Too low only means the list grows as before.
size_t estimate_moves(const Print& print)
{
    size_t points = 0, paths = 0;
    for (const PrintObject* object : print.objects()) {
        ExtrusionCount count;
        for (const Layer* layer : object->layers())
            for (const LayerRegion* region : layer->regions()) {
                count_extrusions(&region->perimeters, count);
                count_extrusions(&region->fills, count);
                count_extrusions(&region->thin_fills, count);
            }
        for (const SupportLayer* layer : object->support_layers()) count_extrusions(&layer->support_fills, count);
        points += count.points * object->instances().size();
        paths += count.paths * object->instances().size();
    }
    return points + points * 3 / 10 + paths * 4;
}


std::mutex g_slice_mutex;                 // libslic3r uses global dirs; serialize slices
std::mutex g_print_mutex;                 // guards g_print
Print* g_print = nullptr;                 // running slice, for pk_cancel
std::atomic<bool> g_cancel_requested{false};

void write_error(char* error, size_t error_len, const std::string& msg)
{
    if (error == nullptr || error_len == 0) return;
    std::snprintf(error, error_len, "%s", msg.c_str());
}

std::string trim(const std::string& s)
{
    const auto begin = s.find_first_not_of(" \t\r");
    if (begin == std::string::npos) return {};
    const auto end = s.find_last_not_of(" \t\r");
    return s.substr(begin, end - begin + 1);
}

// Reserved override lines (never Orca keys):
// - `pk_is_bbl_printer = 1` makes pk_slice behave like Orca's GUI does for a Bambu Lab printer (Print::is_BBL_printer: Bambu G-code
//   dialect, header and layer markers).
// - `pk_thumbnail_dir = <folder>`: G-code thumbnails are read from `<folder>/<W>x<H>.png`.
// - `pk_stats_path = <file>`: after a successful slice, per-filament statistics are written to <file> as JSON (write_stats_json).
// - `pk_allow_mix_temp = 1`: slice plates whose filaments' nozzle temperature ranges do not overlap (Orca's "Remove mixed temperature
//   restriction": Print::set_check_multi_filaments_compatibility(false)); without it Print::validate fails with Orca's message.
constexpr const char* kIsBblLine = "pk_is_bbl_printer";
constexpr const char* kThumbnailDirLine = "pk_thumbnail_dir";
constexpr const char* kStatsPathLine = "pk_stats_path";
constexpr const char* kAllowMixTempLine = "pk_allow_mix_temp";
// - `pk_flush_auto = 0` (default 1): do not compute the flush matrix from the colours, use the config's `flush_volumes_matrix` (the user
//   edited it, multi-color spec AC52). A matrix whose size is not n * n * nozzles is computed instead (and logged).
constexpr const char* kFlushAutoLine = "pk_flush_auto";

struct ReservedOverrides {
    bool is_bbl = false;
    std::string thumbnail_dir;
    std::string stats_path;
    bool allow_mix_temp = false;
    bool flush_auto = true;
};

ReservedOverrides apply_overrides(DynamicPrintConfig& config, const char* overrides)
{
    ReservedOverrides reserved;
    if (overrides == nullptr) return reserved;
    std::istringstream lines(overrides);
    std::string line;
    while (std::getline(lines, line)) {
        line = trim(line);
        if (line.empty() || line[0] == '#' || line[0] == ';') continue;
        const auto eq = line.find('=');
        if (eq == std::string::npos) throw std::runtime_error("invalid override line: " + line);
        const std::string key = trim(line.substr(0, eq));
        if (key == kIsBblLine) {
            reserved.is_bbl = trim(line.substr(eq + 1)) == "1";
            continue;
        }
        if (key == kThumbnailDirLine) {
            reserved.thumbnail_dir = trim(line.substr(eq + 1));
            continue;
        }
        if (key == kStatsPathLine) {
            reserved.stats_path = trim(line.substr(eq + 1));
            continue;
        }
        if (key == kAllowMixTempLine) {
            reserved.allow_mix_temp = trim(line.substr(eq + 1)) == "1";
            continue;
        }
        if (key == kFlushAutoLine) {
            reserved.flush_auto = trim(line.substr(eq + 1)) != "0";
            continue;
        }
        // Orca silently drops unknown keys; a typo must not slice with defaults.
        if (print_config_def.get(key) == nullptr) throw std::runtime_error("unknown option: " + key);
        config.set_deserialize_strict(key, trim(line.substr(eq + 1)));
    }
    return reserved;
}

// Thumbnail callback for Print::export_gcode: one RGBA picture per requested size, read from `<dir>/<W>x<H>.png` (rendered by the app's
// plate canvas). Orca's encoders expect OpenGL row order (bottom row first); png::decode_colored_png already returns the rows bottom up,
// so they are copied as they come (flipping them again made every thumbnail upside down). A missing or unusable file yields no picture
// for that size; the slice goes on.
ThumbnailsList read_thumbnails(const std::string& dir, const ThumbnailsParams& params)
{
    ThumbnailsList list;
    for (const Vec2d& size : params.sizes) {
        const unsigned w = unsigned(std::lround(size.x()));
        const unsigned h = unsigned(std::lround(size.y()));
        const std::string path = dir + "/" + std::to_string(w) + "x" + std::to_string(h) + ".png";
        std::ifstream file(path, std::ios::binary);
        if (!file) continue;
        const std::vector<std::uint8_t> bytes((std::istreambuf_iterator<char>(file)), std::istreambuf_iterator<char>());
        png::ImageColorscale img;
        if (!png::decode_colored_png(png::ReadBuf{bytes.data(), bytes.size()}, img)) continue;
        if (img.cols != w || img.rows != h || (img.bytes_per_pixel != 4 && img.bytes_per_pixel != 3)) continue;
        ThumbnailData data;
        data.set(w, h);
        const size_t bpp = size_t(img.bytes_per_pixel);
        for (unsigned y = 0; y < h; ++y) {
            const unsigned char* src = img.buf.data() + size_t(y) * w * bpp;
            unsigned char* dst = data.pixels.data() + size_t(y) * w * 4;
            for (unsigned x = 0; x < w; ++x) {
                dst[x * 4 + 0] = src[x * bpp + 0];
                dst[x * 4 + 1] = src[x * bpp + 1];
                dst[x * 4 + 2] = src[x * bpp + 2];
                dst[x * 4 + 3] = bpp == 4 ? src[x * bpp + 3] : 255;
            }
        }
        list.push_back(std::move(data));
    }
    return list;
}

struct ActivePrint {
    explicit ActivePrint(Print& print)
    {
        std::lock_guard<std::mutex> lock(g_print_mutex);
        g_print = &print;
        if (g_cancel_requested.load()) print.cancel();
    }
    ~ActivePrint()
    {
        std::lock_guard<std::mutex> lock(g_print_mutex);
        g_print = nullptr;
    }
};

void setup_dirs(const std::string& work)
{
    boost::filesystem::create_directories(work + "/tmp");
    boost::filesystem::create_directories(work + "/resources");
    set_data_dir(work);
    set_temporary_dir(work + "/tmp");
    set_resources_dir(work + "/resources");
}

// Orca's 3MF loader only reads geometry when LoadStrategy::LoadModel is set (STL/OBJ ignore it).
Model read_model(const std::string& path)
{
    return Model::read_from_file(path, nullptr, nullptr, LoadStrategy::AddDefaultInstances | LoadStrategy::LoadModel);
}

// Multi-plate layout of Orca / Bambu 3MFs (PartPlateList): plate k sits at column k % cols, row k / cols, cols =
// ceil(sqrt(count)); origin = (col * stride_x, -row * stride_y) with stride = width * 1.2 (LOGICAL_PART_PLATE_GAP 1/5) and
// width = (int)(bed bbox width - Bed3D::Axes::DefaultTipRadius 1.25). Instance offsets in a 3MF are global, so plate-local
// = global - origin. Plate 0 is at the origin (nothing is shifted for one-plate files).
struct PlateLayout {
    int count = 1;
    int cols = 1;
    double stride_x = 240., stride_y = 240.;
    BoundingBoxf bed;

    PlateLayout(int plate_count, const DynamicPrintConfig& config)
    {
        count = std::max(1, plate_count);
        const double sqrt_count = std::sqrt(static_cast<double>(count));
        cols = static_cast<int>(std::ceil(sqrt_count - 1e-9));
        const auto* area = config.option<ConfigOptionPoints>("printable_area");
        if (area != nullptr && !area->values.empty()) bed = BoundingBoxf(area->values);
        else bed = BoundingBoxf(Vec2d(0., 0.), Vec2d(200., 200.));
        stride_x = static_cast<int>(bed.size().x() - 1.25f) * 1.2;
        stride_y = static_cast<int>(bed.size().y() - 1.25f) * 1.2;
    }

    Vec2d origin(int plate) const
    {
        return Vec2d((plate % cols) * stride_x, -(plate / cols) * stride_y);
    }

    // The plate a global xy position belongs to: the one whose bed contains it, else the nearest bed centre.
    int plate_of(const Vec2d& xy) const
    {
        int best = 0;
        double best_distance = std::numeric_limits<double>::max();
        for (int k = 0; k < count; ++k) {
            const Vec2d local = xy - origin(k);
            if (local.x() >= bed.min.x() && local.x() <= bed.max.x() && local.y() >= bed.min.y() && local.y() <= bed.max.y()) return k;
            const double distance = (local - bed.center()).squaredNorm();
            if (distance < best_distance) { best_distance = distance; best = k; }
        }
        return best;
    }
};

std::string clean_name(std::string s)
{
    for (char& ch : s) if (ch == '\t' || ch == '\n' || ch == '\r') ch = ' ';
    return s;
}

DynamicPrintConfig export_config(const char* config_path, const char* overrides, ReservedOverrides* reserved = nullptr)
{
    DynamicPrintConfig config;
    config.apply(FullPrintConfig::defaults());
    if (config_path != nullptr && *config_path != '\0') {
        std::map<std::string, std::string> key_values;
        std::string reason;
        ConfigSubstitutionContext ctx(ForwardCompatibilitySubstitutionRule::Enable);
        if (config.load_from_json(config_path, ctx, true, key_values, reason) != 0)
            throw std::runtime_error("config load failed: " + reason);
    }
    const ReservedOverrides r = apply_overrides(config, overrides);
    if (reserved != nullptr) *reserved = r;
    return config;
}

using nlohmann::json;

// An error with a PK_* code, thrown by model builders and mapped to a return code by the entry points.
struct PkError : std::runtime_error {
    int code;
    PkError(int c, const std::string& msg) : std::runtime_error(msg), code(c) {}
};

Vec3d json_vec3(const json& j, const char* what)
{
    if (!j.is_array() || j.size() != 3) throw PkError(PK_INVALID_ARGUMENT, std::string("plate: ") + what + " must have 3 numbers");
    return Vec3d(j[0].get<double>(), j[1].get<double>(), j[2].get<double>());
}

bool is_per_object_key(const std::string& key)
{
    static const PrintObjectConfig object_defaults;
    static const PrintRegionConfig region_defaults;
    return object_defaults.has(key) || region_defaults.has(key);
}

// Number of filament slots of an assembled config (N-filament config: every filament_* vector has N entries).
size_t filament_count(const DynamicPrintConfig& config)
{
    const auto* diameters = config.option<ConfigOptionFloats>("filament_diameter");
    return diameters != nullptr && !diameters->values.empty() ? diameters->values.size() : 1;
}

// filament_map must have one entry per filament (Orca resolves filament variants per slot from it). The GUI always sends N
// entries; a config without them (single filament, older callers) gets 1 per slot, i.e. {1} for one filament as before.
// A multi-filament config also needs a flush matrix of N * N * nozzles values: Orca reads past the end of a short one. The matrix is
// Orca's colour-based one (desktop default "auto calculate flushing volumes") unless `flush_auto` is false (pk_flush_auto = 0) and the
// caller's matrix has the right size; then it is used as sent. flush_multiplier always comes from the config.
void normalize_filament_maps(DynamicPrintConfig& config, bool flush_auto = true)
{
    const size_t n = filament_count(config);
    auto* map = config.option<ConfigOptionInts>("filament_map", true);
    if (map->values.size() != n) map->values.assign(n, 1);
    if (n > 1) {
        const auto* given_nozzles = config.option<ConfigOptionFloats>("nozzle_diameter");
        const size_t given_count = given_nozzles != nullptr && !given_nozzles->values.empty() ? given_nozzles->values.size() : 1;
        const auto* given = config.option<ConfigOptionFloats>("flush_volumes_matrix");
        const bool usable = given != nullptr && given->values.size() == n * n * given_count;
        if (flush_auto || !usable) {
            if (!flush_auto)
                BOOST_LOG_TRIVIAL(warning) << "pk_flush_auto = 0 but flush_volumes_matrix has " << (given == nullptr ? 0 : given->values.size())
                                           << " values, needs " << n * n * given_count << ": computed from the colours instead";
            pocketknife::compute_flush_matrix(config);
        }
        const auto* nozzles = config.option<ConfigOptionFloats>("nozzle_diameter");
        const size_t nozzle_count = nozzles != nullptr && !nozzles->values.empty() ? nozzles->values.size() : 1;
        const auto* matrix = config.option<ConfigOptionFloats>("flush_volumes_matrix");
        const size_t want = n * n * nozzle_count;
        if (matrix == nullptr || matrix->values.size() != want)
            throw PkError(PK_CONFIG_ERROR, "flush_volumes_matrix needs " + std::to_string(want) + " values (" + std::to_string(n) +
                                               " filaments, " + std::to_string(nozzle_count) + " nozzles), has " +
                                               std::to_string(matrix == nullptr ? 0 : matrix->values.size()));
    }
}

// The plate options of Orca's plate settings that 3MF files carry per plate (bbs_3mf.cpp `_add_plate_data`); multi-plate spec AC38.
const char* const kPlateSettingKeys[] = {"curr_bed_type", "print_sequence", "spiral_mode", "skirt_start_angle", "first_layer_print_sequence",
                                         "other_layers_print_sequence", "other_layers_print_sequence_nums"};

// Builds a Model from a plate file: one ModelObject per object with its instances and
// overrides. Instance transforms are kept exactly; only Z is set so each instance sits on the bed.
// An object's optional "filament" (1-based slot, 1..filaments) becomes its Orca `extruder`. Instead of "mesh" an object may list
// "parts": [{"mesh", "name", "filament"}] (meshes in object coordinates); each part becomes a ModelVolume with its own `extruder`.
// Throws PkError (PK_INVALID_ARGUMENT for a malformed plate, PK_CONFIG_ERROR for a bad per-object override).
bool has_paint(const json& j) { return j.contains("support_paint") || j.contains("seam_paint") || j.contains("color_paint"); }

// Applies "support_paint" / "seam_paint" (PKP2) and "color_paint" (PKP3, PKP2 accepted; states = 1-based filament slot, at most [filaments]:
// PK_INVALID_ARGUMENT otherwise, color-painting spec AC20) of plate entry [j] (object or part) to [volume]: files (pk_paint.hpp) written by the paint
// session. The volume's triangles are the ones the session had (same loader), so a different triangle count means the mesh changed
// since: PK_PAINT_MISMATCH (error = "<object name>\n<message>"), never paint the wrong triangles.
void apply_paint(const json& j, ModelVolume* volume, const std::string& what, const std::string& object_name, size_t filaments)
{
    const auto paint = [&](const char* key, FacetsAnnotation& target, bool color) {
        if (!j.contains(key)) return;
        pocketknife::PaintData data;
        std::string error;
        const std::string path = j.at(key).get<std::string>();
        if (!(color ? pocketknife::pkp_read_color_file(path, data, error) : pocketknife::pkp2_read_file(path, data, error))) throw PkError(PK_INVALID_ARGUMENT, error + ": " + what);
        const size_t triangles = volume->mesh().its.indices.size();
        if (data.triangles != triangles)
            throw PkError(PK_PAINT_MISMATCH, object_name + "\npaint of " + what + " has " + std::to_string(data.triangles) + " triangles, mesh has " + std::to_string(triangles));
        if (color) {
            uint64_t mask = 0;
            if (!pocketknife::paint_state_mask(data.splitting, mask)) throw PkError(PK_INVALID_ARGUMENT, "malformed color paint: " + what);
            if ((mask >> (filaments + 1)) != 0) {
                int highest = 0;
                for (int s = 0; s < 64; ++s)
                    if ((mask >> s) & 1) highest = s;
                throw PkError(PK_INVALID_ARGUMENT, "color paint of " + what + " uses filament " + std::to_string(highest) + ", the plate has " + std::to_string(filaments));
            }
        }
        target.set_data(std::move(data.splitting));
    };
    paint("support_paint", volume->supported_facets, false);
    paint("seam_paint", volume->seam_facets, false);
    paint("color_paint", volume->mmu_segmentation_facets, true);
}

Model build_plate_model(const std::string& plate_path, size_t filaments = 1,
                        std::vector<std::vector<int>>* instance_plates = nullptr, std::vector<std::string>* plate_names = nullptr,
                        std::vector<std::map<std::string, std::string>>* plate_settings = nullptr)
{
    json plate;
    try {
        std::ifstream in(plate_path, std::ios::binary);
        if (!in) throw PkError(PK_INVALID_ARGUMENT, "could not read plate file " + plate_path);
        plate = json::parse(in);
    } catch (const json::exception& e) {
        throw PkError(PK_INVALID_ARGUMENT, std::string("plate is not valid JSON: ") + e.what());
    }
    Model model;
    try {
        if (!plate.contains("objects") || !plate["objects"].is_array() || plate["objects"].empty())
            throw PkError(PK_INVALID_ARGUMENT, "plate has no objects");
        auto check_slot = [filaments](const json& j, const std::string& what) {
            const int slot = j.get<int>();
            if (slot < 1 || slot > static_cast<int>(filaments))
                throw PkError(PK_INVALID_ARGUMENT, what + ": filament " + std::to_string(slot) + " not in 1.." + std::to_string(filaments));
            return slot;
        };
        for (const json& jo : plate["objects"]) {
            const bool has_parts = jo.contains("parts");
            const std::string label = jo.value("name", has_parts ? std::string("object") : jo.at("mesh").get<std::string>());
            if (!jo.contains("instances") || !jo["instances"].is_array() || jo["instances"].empty())
                throw PkError(PK_INVALID_ARGUMENT, "object without instances: " + label);
            ModelObject* object = model.add_object();
            object->name = jo.value("name", std::string("object"));
            if (has_parts) {
                // Parts (multi-color spec, project v3): each part = one mesh in object coordinates + its own filament slot.
                if (!jo["parts"].is_array() || jo["parts"].empty()) throw PkError(PK_INVALID_ARGUMENT, "object without parts: " + label);
                for (const json& jp : jo["parts"]) {
                    const std::string part_mesh = jp.at("mesh").get<std::string>();
                    ModelVolume* volume = pocketknife::add_mesh_volume(*object, part_mesh, true);
                    volume->name = jp.value("name", std::string("part"));
                    if (jp.contains("filament"))
                        volume->config.set_key_value("extruder", new ConfigOptionInt(check_slot(jp["filament"], label + " / " + volume->name)));
                    apply_paint(jp, volume, label + " / " + volume->name, label, filaments);
                }
            } else {
                const std::string mesh_path = jo.at("mesh").get<std::string>();
                pocketknife::add_mesh_volume(*object, mesh_path, false);
                if (has_paint(jo)) {
                    if (object->volumes.size() != 1) throw PkError(PK_INVALID_ARGUMENT, "paint needs a single-volume mesh: " + label);
                    apply_paint(jo, object->volumes.front(), label, label, filaments);
                }
            }
            if (jo.contains("overrides")) {
                DynamicPrintConfig per_object;
                for (const auto& [key, value] : jo["overrides"].items()) {
                    if (print_config_def.get(key) == nullptr || !is_per_object_key(key))
                        throw PkError(PK_CONFIG_ERROR, "not a per-object option: " + key);
                    try {
                        per_object.set_deserialize_strict(key, value.get<std::string>());
                    } catch (const std::exception& e) {
                        throw PkError(PK_CONFIG_ERROR, "invalid value for " + key + ": " + e.what());
                    }
                }
                object->config.apply(per_object);
            }
            if (jo.contains("filament"))
                object->config.set_key_value("extruder", new ConfigOptionInt(check_slot(jo["filament"], "object " + object->name)));
            std::vector<int> plates_of_object;
            for (const json& ji : jo["instances"]) {
                const int plate_index = ji.value("plate", 0);
                if (plate_index < 0) throw PkError(PK_INVALID_ARGUMENT, "negative plate index: " + label);
                plates_of_object.push_back(plate_index);
                ModelInstance* instance = object->add_instance();
                instance->set_offset(json_vec3(ji.at("position"), "position"));
                instance->set_rotation(json_vec3(ji.at("rotation"), "rotation") * (M_PI / 180.));
                instance->set_scaling_factor(json_vec3(ji.at("scale"), "scale"));
            }
            if (instance_plates != nullptr) instance_plates->push_back(std::move(plates_of_object));
        }
        // "plate_names": names of the plates in order (3MF export); the list also fixes the plate count.
        if (plate_names != nullptr && plate.contains("plate_names") && plate["plate_names"].is_array())
            for (const json& name : plate["plate_names"]) plate_names->push_back(name.is_string() ? name.get<std::string>() : std::string());
        // "plate_settings": per plate (parallel to plate_names) an object of Orca plate options, key -> config value (3MF export, AC38).
        if (plate_settings != nullptr && plate.contains("plate_settings") && plate["plate_settings"].is_array())
            for (const json& entry : plate["plate_settings"]) {
                std::map<std::string, std::string> values;
                if (entry.is_object())
                    for (auto it = entry.begin(); it != entry.end(); ++it)
                        if (it.value().is_string()) values[it.key()] = it.value().get<std::string>();
                plate_settings->push_back(std::move(values));
            }
        // Per-layer items (multi-color spec AC30 to AC35): "layer_items": [{"print_z", "type": pause|tool_change|custom, "extruder" (1-based,
        // tool_change), "gcode" (custom)}] become the plate's CustomGCode::Info. Mode as Orca's GUI sets it: one filament = SingleExtruder, every
        // object / part on one slot = MultiAsSingle (the only mode that applies tool changes), else MultiExtruder.
        if (plate.contains("layer_items") && plate["layer_items"].is_array() && !plate["layer_items"].empty()) {
            std::set<int> slots;
            for (const ModelObject* object : model.objects) {
                const int object_slot = object->config.has("extruder") ? object->config.opt_int("extruder") : 1;
                bool any_volume = false;
                for (const ModelVolume* v : object->volumes) {
                    any_volume = true;
                    slots.insert(v->config.has("extruder") ? v->config.opt_int("extruder") : object_slot);
                }
                if (!any_volume) slots.insert(object_slot);
            }
            CustomGCode::Info info;
            info.mode = filaments <= 1 ? CustomGCode::SingleExtruder : (slots.size() <= 1 ? CustomGCode::MultiAsSingle : CustomGCode::MultiExtruder);
            for (const json& ji : plate["layer_items"]) {
                const std::string type = ji.at("type").get<std::string>();
                CustomGCode::Item item;
                item.print_z = ji.at("print_z").get<double>();
                item.extruder = ji.value("extruder", 1);
                if (type == "pause") {
                    item.type = CustomGCode::PausePrint;
                } else if (type == "custom") {
                    item.type = CustomGCode::Custom;
                    item.extra = ji.value("gcode", std::string());
                } else if (type == "tool_change") {
                    if (item.extruder < 1 || item.extruder > static_cast<int>(filaments))
                        throw PkError(PK_INVALID_ARGUMENT, "layer item: filament " + std::to_string(item.extruder) + " not in 1.." + std::to_string(filaments));
                    item.type = CustomGCode::ToolChange;
                } else {
                    throw PkError(PK_INVALID_ARGUMENT, "layer item: unknown type " + type);
                }
                info.gcodes.push_back(item);
            }
            std::stable_sort(info.gcodes.begin(), info.gcodes.end());
            model.plates_custom_gcodes[0] = info;
        }
    } catch (const json::exception& e) {
        throw PkError(PK_INVALID_ARGUMENT, std::string("plate: ") + e.what());
    }
    return model;
}

// Moves each instance in Z so its lowest point rests on Z = 0 (X / Y / rotation / scale untouched; any starting Z works).
void drop_instances_onto_bed(Model& model)
{
    for (ModelObject* object : model.objects) {
        for (size_t i = 0; i < object->instances.size(); ++i) {
            const double min_z = object->get_instance_min_z(i);
            Vec3d offset = object->instances[i]->get_offset();
            offset.z() -= min_z;  // get_instance_min_z already includes the instance offset
            object->instances[i]->set_offset(offset);
        }
        object->invalidate_bounding_box();
    }
}

// Every instance must lie inside printable_area (0.01 mm tolerance) and below printable_height.
// Returns "<object>:<instance>,..." or an empty string.
std::string find_outside_bed(const Model& model, const DynamicPrintConfig& config)
{
    Polygon bed;
    for (const Vec2d& p : config.opt<ConfigOptionPoints>("printable_area")->values) bed.points.emplace_back(scaled(p.x()), scaled(p.y()));
    const Polygons grown_bed = offset(bed, float(scaled(0.01)), jtMiter, 3.);
    const double height = config.opt_float("printable_height");
    std::string out;
    for (size_t oi = 0; oi < model.objects.size(); ++oi) {
        const ModelObject* object = model.objects[oi];
        for (size_t ii = 0; ii < object->instances.size(); ++ii) {
            const Polygon hull = object->convex_hull_2d(object->instances[ii]->get_transformation().get_matrix());
            bool outside = hull.empty() || !diff(Polygons{hull}, grown_bed).empty();
            if (!outside && height > 0 && object->instance_bounding_box(ii).max.z() > height + 0.01) outside = true;
            if (outside) out += (out.empty() ? "" : ",") + std::to_string(oi) + ":" + std::to_string(ii);
        }
    }
    return out;
}

// Per-filament statistics of a finished slice (multi-color spec AC25), from the G-code processor like Orca's sliced info:
// {"filament_changes": n, "filaments": [{"slot": 1-based, "used_mm", "used_g" (all of it), "model_g", "support_g", "tower_g", "flush_g"}]}
// for every filament with any use. Grams = volume (mm3) x filament_density / 1000; length = volume / filament cross section.
void write_stats_json(const std::string& path, const GCodeProcessorResult& processed, const Print& print)
{
    const PrintConfig& config = print.config();
    const PrintEstimatedStatistics& ps = processed.print_statistics;
    auto at = [](const std::map<size_t, double>& m, size_t i) { const auto it = m.find(i); return it == m.end() ? 0. : it->second; };
    std::set<size_t> ids;
    for (const auto* m : {&ps.total_volumes_per_extruder, &ps.model_volumes_per_extruder, &ps.support_volumes_per_extruder,
                          &ps.wipe_tower_volumes_per_extruder, &ps.flush_per_filament})
        for (const auto& [id, volume] : *m)
            if (volume > 0) ids.insert(id);
    json filaments = json::array();
    for (size_t id : ids) {
        const double density = config.filament_density.values.empty() ? 0. : config.filament_density.get_at(id);
        const double diameter = config.filament_diameter.values.empty() ? 1.75 : config.filament_diameter.get_at(id);
        const double area = M_PI * diameter * diameter / 4.;
        auto grams = [density](double volume) { return volume * density / 1000.; };
        // total_volumes_per_extruder already holds model + support + tower + flush (== the header's "filament used").
        const double flush = at(ps.flush_per_filament, id);
        const double total = at(ps.total_volumes_per_extruder, id);
        filaments.push_back({{"slot", id + 1},
                             {"used_mm", area > 0 ? total / area : 0.},
                             {"used_g", grams(total)},
                             {"model_g", grams(at(ps.model_volumes_per_extruder, id))},
                             {"support_g", grams(at(ps.support_volumes_per_extruder, id))},
                             {"tower_g", grams(at(ps.wipe_tower_volumes_per_extruder, id))},
                             {"flush_g", grams(flush)}});
    }
    // PrintStatistics::total_toolchanges counts every filament change (AMS / MMU swaps and tool changer tool changes alike); the
    // processor's total_filament_changes stays 0 on tool changers.
    json out = {{"filament_changes", print.print_statistics().total_toolchanges}, {"filaments", filaments}};
    std::ofstream file(path, std::ios::binary | std::ios::trunc);
    if (!file) throw PkError(PK_ERROR, "could not write stats file " + path);
    file << out.dump(1);
}

// Builds the model of a slice (called after the config is assembled). Throws PkError.
using ModelBuilder = std::function<Model(const DynamicPrintConfig& config)>;

int slice_model(const char* work_dir, const char* config_path, const char* overrides, const char* out_path,
                pk_progress_cb progress, void* user, pk_result* result, char* error, size_t error_len,
                const ModelBuilder& build_model)
{
    try {
        const std::string work(work_dir);
        setup_dirs(work);

        DynamicPrintConfig config;
        config.apply(FullPrintConfig::defaults());

        if (config_path != nullptr && *config_path != '\0') {
            std::map<std::string, std::string> key_values;
            std::string reason;
            ConfigSubstitutionContext ctx(ForwardCompatibilitySubstitutionRule::Enable);
            if (config.load_from_json(config_path, ctx, true, key_values, reason) != 0) {
                write_error(error, error_len, "config load failed: " + reason);
                return PK_CONFIG_ERROR;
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
        ReservedOverrides reserved;
        try {
            reserved = apply_overrides(config, overrides);
        } catch (const std::exception& e) {
            write_error(error, error_len, std::string("config override failed: ") + e.what());
            return PK_CONFIG_ERROR;
        }
        normalize_filament_maps(config, reserved.flush_auto);
        config.normalize_fdm();

        Model model = build_model(config);

        Print print;
        print.is_BBL_printer() = reserved.is_bbl;
        print.set_check_multi_filaments_compatibility(!reserved.allow_mix_temp);
        ActivePrint active(print);
        std::string last_stage;
        print.set_status_callback([progress, user, &last_stage](const PrintBase::SlicingStatus& s) {
            if (s.text != last_stage) {
                last_stage = s.text;
                log_stage(s.text);
            }
            if (progress != nullptr) progress(s.percent, s.text.c_str(), user);
        });
        print.apply(model, config);
        const std::string validation = print.validate().string;
        if (!validation.empty()) {
            write_error(error, error_len, validation);
            return PK_VALIDATION_ERROR;
        }
        print.process();
        GCodeProcessorResult processed;
        ThumbnailsGeneratorCallback thumbnails = nullptr;
        if (!reserved.thumbnail_dir.empty()) {
            const std::string dir = reserved.thumbnail_dir;
            thumbnails = [dir](const ThumbnailsParams& params) { return read_thumbnails(dir, params); };
        }
        GCodeProcessor::s_ReserveMoves = estimate_moves(print);
        try {
            print.export_gcode(out_path, &processed, thumbnails);
        } catch (...) {
            GCodeProcessor::s_ReserveMoves = 0;
            throw;
        }
        LogForwarder::instance().push(PK_LOG_INFO, "G-code moves: " + std::to_string(processed.moves.size()) + " of "
            + std::to_string(GCodeProcessor::s_ReserveMoves) + " reserved");
        GCodeProcessor::s_ReserveMoves = 0;
        if (print.canceled()) {
            write_error(error, error_len, "cancelled");
            return PK_CANCELLED;
        }
        if (result != nullptr) {
            const PrintStatistics& stats = print.print_statistics();
            const auto normal = static_cast<size_t>(PrintEstimatedStatistics::ETimeMode::Normal);
            result->print_time_s = processed.print_statistics.modes[normal].time;
            result->filament_g = stats.total_weight;
            result->filament_mm = stats.total_used_filament;
        }
        if (!reserved.stats_path.empty()) write_stats_json(reserved.stats_path, processed, print);
        if (progress != nullptr) progress(100, "Done", user);
        return PK_OK;
    } catch (const PkError& e) {
        write_error(error, error_len, e.what());
        return e.code;
    } catch (const CanceledException&) {
        write_error(error, error_len, "cancelled");
        return PK_CANCELLED;
    } catch (const PlaceholderParserError& e) {
        if (g_cancel_requested.load()) {
            write_error(error, error_len, "cancelled");
            return PK_CANCELLED;
        }
        // Orca's text: "...\n\n<config_key> <error>\n...". Report "<config_key>\n<full message>" when a key is found.
        const std::string what = e.what();
        std::string key;
        std::istringstream lines(what);
        std::string line;
        while (key.empty() && std::getline(lines, line)) {
            const auto space = line.find(' ');
            if (space == std::string::npos) continue;
            const std::string first = line.substr(0, space);
            if (print_config_def.get(first) != nullptr) key = first;
        }
        if (key.empty()) {
            write_error(error, error_len, what);
            return PK_ERROR;
        }
        write_error(error, error_len, key + "\n" + what);
        return PK_GCODE_ERROR;
    } catch (const std::exception& e) {
        if (g_cancel_requested.load()) {
            write_error(error, error_len, "cancelled");
            return PK_CANCELLED;
        }
        write_error(error, error_len, e.what());
        return PK_ERROR;
    } catch (...) {
        write_error(error, error_len, "unknown error");
        return PK_ERROR;
    }
}

} // namespace

namespace {

// Project config strings of a 3MF (per filament); empty when the key is missing.
std::vector<std::string> config_strings(const DynamicPrintConfig& config, const char* key)
{
    const auto* option = config.option<ConfigOptionStrings>(key);
    return option != nullptr ? option->values : std::vector<std::string>();
}

} // namespace

namespace pocketknife {

ModelVolume* add_mesh_volume(ModelObject& object, const std::string& path, bool as_part)
{
    Model loaded = read_model(path);
    if (loaded.objects.empty()) throw PkError(PK_INVALID_ARGUMENT, "empty mesh " + path);
    if (as_part) {
        TriangleMesh mesh;
        for (const ModelObject* src : loaded.objects)
            for (const ModelVolume* v : src->volumes) {
                TriangleMesh m = v->mesh();
                m.transform(v->get_matrix());
                mesh.merge(m);
            }
        if (mesh.its.indices.empty()) throw PkError(PK_INVALID_ARGUMENT, "empty mesh " + path);
        return object.add_volume(std::move(mesh));
    }
    ModelVolume* first = nullptr;
    for (const ModelObject* src : loaded.objects)
        for (const ModelVolume* v : src->volumes) {
            ModelVolume* added = object.add_volume(*v);
            if (first == nullptr) first = added;
        }
    if (first == nullptr) throw PkError(PK_INVALID_ARGUMENT, "empty mesh " + path);
    return first;
}

} // namespace pocketknife

extern "C" int pk_load_3mf(const char* work_dir, const char* path, const char* out_dir, const char* manifest_path,
                           char* error, size_t error_len)
{
    std::lock_guard<std::mutex> lock(g_slice_mutex);
    if (work_dir == nullptr || path == nullptr || out_dir == nullptr || manifest_path == nullptr) {
        write_error(error, error_len, "work_dir, path, out_dir and manifest_path are required");
        return PK_INVALID_ARGUMENT;
    }
    try {
        setup_dirs(work_dir);
        boost::filesystem::create_directories(out_dir);
        // read_from_archive (as the desktop's Plater) also reads Prusa 3MFs and gives the project config + the file's origin.
        DynamicPrintConfig project_config;
        ConfigSubstitutionContext substitutions(ForwardCompatibilitySubstitutionRule::EnableSilent);
        En3mfType file_type = En3mfType::From_Other;
        const std::string path_text = path;
        const bool is_3mf = path_text.size() >= 4 && boost::iequals(path_text.substr(path_text.size() - 4), ".3mf");
        // The loaders write to plate data / presets / version unconditionally: give them somewhere (as read_from_file does).
        PlateDataPtrs plate_data;
        std::vector<Preset*> project_presets;
        Semver file_version;
        Model model = is_3mf ? Model::read_from_archive(path_text, &project_config, &substitutions, file_type,
                                                        LoadStrategy::AddDefaultInstances | LoadStrategy::LoadModel | LoadStrategy::LoadConfig,
                                                        &plate_data, &project_presets, &file_version)
                             : read_model(path_text);
        // Orca / Bambu 3MFs: one PlateData per plate, in plate order (Prusa / generic files have none = one plate).
        std::vector<std::string> plate_names;
        // Plate settings (AC38): Orca's per plate options as config values, only the ones the file sets.
        json plate_settings_json = json::array();
        for (const PlateData* plate : plate_data) {
            plate_names.push_back(clean_name(plate->plate_name));
            json values = json::object();
            for (const char* key : kPlateSettingKeys)
                if (plate->config.has(key)) values[key] = plate->config.opt_serialize(key);
            plate_settings_json.push_back(std::move(values));
        }
        release_PlateData_list(plate_data);
        for (Preset* preset : project_presets) delete preset;
        const PlateLayout layout(static_cast<int>(plate_names.size()), project_config);
        // Colour paint files (color-painting spec AC24 / AC25): states of the file's filaments; above its filament count they are
        // dropped to 0 (Orca's set_enforcer_block_type_limit), above the PKP3 limit of 24 as well. Without a filament list in the file
        // (no colours, no names) the painted states themselves count as filaments.
        const auto file_colours = config_strings(project_config, "filament_colour");
        const auto file_names = config_strings(project_config, "filament_settings_id");
        int max_extruder = 1;
        int highest_state = 0;
        for (const ModelObject* object : model.objects)
            for (const ModelVolume* volume : object->volumes) {
                if (!volume->is_model_part() || volume->mesh().empty()) continue;
                max_extruder = std::max(max_extruder, std::max(1, volume->extruder_id()));
                uint64_t mask = 0;
                pocketknife::paint_state_mask(volume->mmu_segmentation_facets.get_data(), mask);
                for (int s = 1; s < 64; ++s)
                    if ((mask >> s) & 1) highest_state = std::max(highest_state, s);
            }
        const bool has_filament_list = !file_colours.empty() || !file_names.empty();
        const int state_limit = std::min<int>(pocketknife::kMaxColorState, has_filament_list ? int(std::max<size_t>({file_colours.size(), file_names.size(), size_t(max_extruder)})) : std::max(max_extruder, highest_state));
        bool paint_clamped = false;
        int paint_dropped = 0;
        std::set<int> paint_filaments;
        std::ostringstream manifest;
        json objects_json = json::array();
        bool painted = false;
        int skipped_volumes = 0;
        int index = 0;
        // Writes one paint file next to the meshes; returns its name (relative to out_dir) or "" when there is nothing to write.
        // Triangle i of the paint is triangle i of the part's STL as the app reloads it (checked against add_mesh_volume).
        const auto write_paint = [&](const FacetsAnnotation& facets, const std::string& stl_path, const std::string& base, const char* kind,
                                     size_t triangles, std::set<int>* states) -> std::string {
            const auto& data = facets.get_data();
            if (data.triangles_to_split.empty()) return std::string();
            const bool color = std::string(kind) == "color";
            pocketknife::PaintData paint;
            paint.triangles = uint32_t(triangles);
            paint.splitting = data;
            if (color) {
                std::vector<int> map(size_t(EnforcerBlockerType::ExtruderMax) + 1, 0);
                for (int s = 0; s < int(map.size()); ++s) map[s] = s <= state_limit ? s : 0;
                uint64_t before = 0;
                pocketknife::paint_state_mask(data, before);
                if ((before >> (state_limit + 1)) != 0) paint_clamped = true;
                pocketknife::PaintData remapped;
                bool empty = false;
                uint32_t mask = 0;
                std::string message;
                if (!pocketknife::paint_remap_states(paint, map, remapped, empty, mask, message)) {
                    BOOST_LOG_TRIVIAL(warning) << "colour paint of " << base << " dropped: " << message;
                    ++paint_dropped;
                    return std::string();
                }
                if (empty) return std::string();
                paint = std::move(remapped);
                for (int st = 1; st <= pocketknife::kMaxColorState; ++st)
                    if ((mask >> st) & 1) states->insert(st);
            }
            // Same loader as slicing and the paint session: a different triangle count would paint the wrong triangles.
            {
                Model check;
                ModelObject* check_object = check.add_object();
                ModelVolume* reloaded = pocketknife::add_mesh_volume(*check_object, stl_path, true);
                if (reloaded->mesh().its.indices.size() != triangles) {
                    BOOST_LOG_TRIVIAL(warning) << "paint of " << base << " dropped: the mesh reloads with " << reloaded->mesh().its.indices.size() << " triangles, not " << triangles;
                    ++paint_dropped;
                    if (color) states->clear();
                    return std::string();
                }
            }
            const std::vector<uint8_t> bytes = color ? pocketknife::pkp3_encode(paint.triangles, paint.splitting) : pocketknife::pkp2_encode(paint.triangles, paint.splitting);
            const std::string name = base + "." + kind + ".pkp";
            std::ofstream file(std::string(out_dir) + "/" + name, std::ios::binary | std::ios::trunc);
            file.write(reinterpret_cast<const char*>(bytes.data()), std::streamsize(bytes.size()));
            if (!file) throw std::runtime_error("could not write " + name);
            return name;
        };
        for (ModelObject* object : model.objects) {
            TriangleMesh merged;
            json parts_json = json::array();
            int part_index = 0;
            for (const ModelVolume* volume : object->volumes) {
                // Modifiers, negative volumes, support blockers / enforcers are not printed parts: left out (parts import, AC37).
                if (!volume->is_model_part()) { ++skipped_volumes; continue; }
                TriangleMesh mesh = volume->mesh();
                mesh.transform(volume->get_matrix());
                if (mesh.empty()) continue;
                if (volume->is_mm_painted()) painted = true;
                const int extruder = std::max(1, volume->extruder_id());
                const std::string part_base = "object-" + std::to_string(index) + "-part-" + std::to_string(part_index++);
                const std::string part_stl = std::string(out_dir) + "/" + part_base + ".stl";
                if (!store_stl(part_stl.c_str(), &mesh, true)) throw std::runtime_error("could not write " + part_stl);
                json part = {{"name", clean_name(volume->name)}, {"stl", part_stl}, {"extruder", extruder}};
                std::set<int> part_states;
                const size_t triangles = mesh.its.indices.size();
                if (const std::string f = write_paint(volume->mmu_segmentation_facets, part_stl, part_base, "color", triangles, &part_states); !f.empty()) {
                    part["colorPaint"] = f;
                    part["paintFilaments"] = part_states;
                    paint_filaments.insert(part_states.begin(), part_states.end());
                }
                if (const std::string f = write_paint(volume->supported_facets, part_stl, part_base, "support", triangles, nullptr); !f.empty()) part["supportPaint"] = f;
                if (const std::string f = write_paint(volume->seam_facets, part_stl, part_base, "seam", triangles, nullptr); !f.empty()) part["seamPaint"] = f;
                parts_json.push_back(std::move(part));
                merged.merge(mesh);
            }
            if (merged.empty()) continue;
            const std::string stl = std::string(out_dir) + "/object-" + std::to_string(index) + ".stl";
            ++index;
            if (!store_stl(stl.c_str(), &merged, true)) throw std::runtime_error("could not write " + stl);
            json object_json = {{"name", clean_name(object->name)}, {"stl", stl}, {"parts", parts_json}};
            // An object of one part is that part's mesh: it shares the part's paint files (an object of several parts has no merged paint).
            if (parts_json.size() == 1)
                for (const char* key : {"colorPaint", "supportPaint", "seamPaint", "paintFilaments"})
                    if (parts_json[0].contains(key)) object_json[key] = parts_json[0][key];
            objects_json.push_back(std::move(object_json));
            std::vector<const ModelInstance*> instances(object->instances.begin(), object->instances.end());
            if (instances.empty()) instances.push_back(nullptr);
            for (const ModelInstance* instance : instances) {
                Vec3d position = Vec3d::Zero(), rotation = Vec3d::Zero(), scale = Vec3d::Ones();
                int plate_index = 0;
                if (instance != nullptr) {
                    position = instance->get_offset();
                    // Global -> plate-local (multi-plate files only: a one-plate file keeps its positions).
                    if (plate_names.size() > 1) {
                        plate_index = layout.plate_of(position.head<2>());
                        position.head<2>() -= layout.origin(plate_index);
                    }
                    rotation = instance->get_rotation() * (180. / M_PI);
                    scale = instance->get_scaling_factor();
                }
                manifest << clean_name(object->name) << '\t' << stl;
                for (int i = 0; i < 3; ++i) manifest << '\t' << position[i];
                for (int i = 0; i < 3; ++i) manifest << '\t' << rotation[i];
                for (int i = 0; i < 3; ++i) manifest << '\t' << scale[i];
                manifest << '\t' << plate_index << '\n';
            }
        }
        if (index == 0) {
            write_error(error, error_len, "no printable objects in 3MF");
            return PK_ERROR;
        }
        // Filaments of the file: as many as its project config lists, at least as many as the highest extruder a part uses.
        const auto& colours = file_colours;
        const auto& names = file_names;
        const auto ids = config_strings(project_config, "filament_ids");
        const auto types = config_strings(project_config, "filament_type");
        const size_t count = std::max<size_t>({colours.size(), names.size(), static_cast<size_t>(max_extruder), static_cast<size_t>(state_limit)});
        json filaments_json = json::array();
        for (size_t i = 0; i < count; ++i) {
            filaments_json.push_back({{"color", i < colours.size() ? colours[i] : std::string()},
                                      {"name", i < names.size() ? names[i] : std::string()},
                                      {"id", i < ids.size() ? ids[i] : std::string()},
                                      {"type", i < types.size() ? types[i] : std::string()}});
        }
        const char* source = file_type == En3mfType::From_Prusa ? "prusa" : file_type == En3mfType::From_BBS ? "bambu"
                           : file_type == En3mfType::From_Orca  ? "orca"  : "other";
        json meta = {{"source", source}, {"application", ""}, {"origin", ""}, {"painted", painted},
                     {"skipped_volumes", skipped_volumes}, {"filaments", filaments_json}, {"objects", objects_json},
                     {"plates", plate_names}, {"plate_settings", plate_settings_json},
                     {"paintFilaments", paint_filaments}, {"paintClamped", paint_clamped}, {"paintDropped", paint_dropped}};
        if (model.model_info != nullptr) {
            meta["origin"] = model.model_info->origin;
            const auto app = model.model_info->metadata_items.find("Application");
            if (app != model.model_info->metadata_items.end()) meta["application"] = app->second;
        }
        std::ofstream out(manifest_path, std::ios::binary | std::ios::trunc);
        out << manifest.str();
        if (!out) throw std::runtime_error("could not write manifest");
        out.close();
        std::ofstream side(std::string(manifest_path) + ".json", std::ios::binary | std::ios::trunc);
        side << meta.dump();
        if (!side) throw std::runtime_error("could not write manifest sidecar");
        return PK_OK;
    } catch (const std::exception& e) {
        write_error(error, error_len, e.what());
        return PK_ERROR;
    } catch (...) {
        write_error(error, error_len, "unknown error");
        return PK_ERROR;
    }
}

namespace {

// Everything a plate 3MF needs: config, model and the one plate (all instances on plate 0).
struct PlateExport {
    DynamicPrintConfig config;
    ReservedOverrides reserved;
    Model model;
    StoreParams params;
    PlateExport() = default;
    PlateExport(const PlateExport&) = delete;
    ~PlateExport() { release_PlateData_list(params.plate_data_list); }
};

// Throws PkError (config problems: PK_CONFIG_ERROR, plate problems: as build_plate_model).
void prepare_plate_export(PlateExport& out, const char* plate_path, const char* config_path, const char* overrides,
                          const char* out_path)
{
    try {
        out.config = export_config(config_path, overrides, &out.reserved);
    } catch (const std::exception& e) {
        throw PkError(PK_CONFIG_ERROR, e.what());
    }
    std::vector<std::vector<int>> instance_plates;
    std::vector<std::string> plate_names;
    std::vector<std::map<std::string, std::string>> plate_settings;
    out.model = build_plate_model(plate_path, filament_count(out.config), &instance_plates, &plate_names, &plate_settings);
    // Orca/Bambu loaders only keep objects that belong to a plate: one PlateData per plate (named), every instance on its plate.
    int plate_count = std::max<int>(1, static_cast<int>(plate_names.size()));
    for (const auto& plates : instance_plates)
        for (const int plate : plates) plate_count = std::max(plate_count, plate + 1);
    const PlateLayout layout(plate_count, out.config);
    std::vector<std::set<std::pair<int, int>>> on_plate(plate_count);
    for (int i = 0; i < static_cast<int>(out.model.objects.size()); ++i)
        for (int j = 0; j < static_cast<int>(out.model.objects[i]->instances.size()); ++j) {
            const int plate = instance_plates[i][j];
            on_plate[plate].insert({i, j});
            // Instance offsets in the file are global: plate k sits at its grid origin (plate 0 at 0, 0).
            if (plate > 0) {
                ModelInstance* instance = out.model.objects[i]->instances[j];
                Vec3d offset = instance->get_offset();
                offset.head<2>() += layout.origin(plate);
                instance->set_offset(offset);
            }
        }
    for (int plate = 0; plate < plate_count; ++plate) {
        auto* data = new PlateData(plate, on_plate[plate], false);
        if (plate < static_cast<int>(plate_names.size())) data->plate_name = plate_names[plate];
        // AC38: the plate's options go into PlateData::config, which _add_plate_data writes as the plate's metadata (bed_type, print_sequence, ...).
        if (plate < static_cast<int>(plate_settings.size())) {
            ConfigSubstitutionContext substitutions(ForwardCompatibilitySubstitutionRule::EnableSilent);
            for (const auto& [key, value] : plate_settings[plate])
                if (!data->config.set_deserialize_nothrow(key, value, substitutions))
                    BOOST_LOG_TRIVIAL(warning) << "plate setting " << key << " ignored: bad value";
        }
        out.params.plate_data_list.push_back(data);
    }
    out.params.path = out_path;
    out.params.model = &out.model;
    out.params.config = &out.config;
    out.params.strategy = SaveStrategy::Zip64;
}

} // namespace

extern "C" int pk_export_3mf_plate(const char* work_dir, const char* plate_path, const char* config_path,
                                   const char* overrides, const char* out_path, char* error, size_t error_len)
{
    std::lock_guard<std::mutex> lock(g_slice_mutex);
    if (work_dir == nullptr || plate_path == nullptr || out_path == nullptr) {
        write_error(error, error_len, "work_dir, plate_path and out_path are required");
        return PK_INVALID_ARGUMENT;
    }
    try {
        setup_dirs(work_dir);
        PlateExport plate;
        prepare_plate_export(plate, plate_path, config_path, overrides, out_path);
        if (!store_bbs_3mf(plate.params)) {
            write_error(error, error_len, "3MF export failed");
            return PK_ERROR;
        }
        return PK_OK;
    } catch (const PkError& e) {
        write_error(error, error_len, e.what());
        return e.code;
    } catch (const std::exception& e) {
        write_error(error, error_len, e.what());
        return PK_ERROR;
    } catch (...) {
        write_error(error, error_len, "unknown error");
        return PK_ERROR;
    }
}

// Mirrors Plater::export_gcode_3mf ("Export plate sliced file"): strategy Silence | SplitModel | WithGcode | SkipModel
// (Plater.cpp ~19676), plate fields as PartPlateList::store_to_3mf_structure (PartPlate.cpp ~8470) and the printer /
// nozzle / filament fields as Plater::export_3mf (Plater.cpp ~20660). See pocketknife.h for what is not carried over.
extern "C" int pk_export_gcode_3mf(const char* work_dir, const char* plate_path, const char* config_path,
                                   const char* overrides, const char* gcode_path, const char* thumbnail_png_path,
                                   const char* printer_model_id, int prediction_seconds, double weight_grams,
                                   double filament_mm, const char* out_path, char* error, size_t error_len)
{
    std::lock_guard<std::mutex> lock(g_slice_mutex);
    if (work_dir == nullptr || plate_path == nullptr || gcode_path == nullptr || out_path == nullptr) {
        write_error(error, error_len, "work_dir, plate_path, gcode_path and out_path are required");
        return PK_INVALID_ARGUMENT;
    }
    try {
        if (!boost::filesystem::is_regular_file(gcode_path)) {
            write_error(error, error_len, std::string("G-code file not found: ") + gcode_path);
            return PK_INVALID_ARGUMENT;
        }
        setup_dirs(work_dir);
        PlateExport plate;
        prepare_plate_export(plate, plate_path, config_path, overrides, out_path);
        // Same defaults pk_slice applies before slicing, so slice_info sees the same filament map.
        normalize_filament_maps(plate.config, plate.reserved.flush_auto);
        plate.config.normalize_fdm();

        PlateData& data = *plate.params.plate_data_list.front();
        data.gcode_file = gcode_path;
        data.is_sliced_valid = true;
        data.gcode_prediction = std::to_string(prediction_seconds);
        if (weight_grams != 0.0) {
            std::ostringstream weight;
            weight.imbue(std::locale::classic());
            weight << std::fixed << std::setprecision(2) << weight_grams;
            data.gcode_weight = weight.str();
        }
        data.printer_model_id = printer_model_id != nullptr ? printer_model_id : "";
        if (const auto* nozzles = plate.config.option<ConfigOptionFloats>("nozzle_diameter")) data.nozzle_diameters = nozzles->serialize();
        data.filament_maps = plate.config.option<ConfigOptionInts>("filament_map", true)->values;
        // One <filament> per used filament, as PlateData::parse_filament_info (bbs_3mf.cpp ~732) + the GUI's type / colour / id.
        // Per-filament use comes from the slice's statistics file (pk_stats_path, the same overrides as the slice); without it
        // the plate counts as one filament (id 0) with the slice totals.
        const auto string_at = [&plate](const char* key, size_t i, const std::string& fallback) {
            const auto* opt = plate.config.option<ConfigOptionStrings>(key);
            // get_at() on an empty vector option is undefined behaviour (filament_ids is often empty): guard it.
            return opt != nullptr && i < opt->values.size() ? opt->values[i] : fallback;
        };
        const auto add_filament = [&](int id, double used_g, double used_mm, bool for_object, bool for_support) {
            FilamentInfo filament;
            filament.id = id;
            filament.used_g = static_cast<float>(used_g);
            filament.used_m = static_cast<float>(used_mm / 1000.0);
            std::string display_type;
            filament.type = plate.config.get_filament_type(display_type, id);
            filament.filament_id = string_at("filament_ids", size_t(id), "");
            filament.color = string_at("filament_colour", size_t(id), "#FFFFFF");
            filament.used_for_object = for_object;
            filament.used_for_support = for_support;
            data.slice_filaments_info.push_back(filament);
        };
        bool from_stats = false;
        if (!plate.reserved.stats_path.empty() && boost::filesystem::is_regular_file(plate.reserved.stats_path)) {
            std::ifstream in(plate.reserved.stats_path, std::ios::binary);
            const json stats = json::parse(in, nullptr, false);
            if (!stats.is_discarded() && stats.contains("filaments")) {
                for (const json& f : stats["filaments"]) {
                    add_filament(f.at("slot").get<int>() - 1, f.value("used_g", 0.), f.value("used_mm", 0.), f.value("model_g", 0.) > 0,
                                 f.value("support_g", 0.) > 0);
                }
                from_stats = !data.slice_filaments_info.empty();
            }
        }
        if (!from_stats) add_filament(0, weight_grams, filament_mm, true, false);

        if (thumbnail_png_path != nullptr && *thumbnail_png_path != '\0') {
            if (!boost::filesystem::is_regular_file(thumbnail_png_path)) {
                write_error(error, error_len, std::string("thumbnail not found: ") + thumbnail_png_path);
                return PK_INVALID_ARGUMENT;
            }
            data.thumbnail_file = thumbnail_png_path;  // copied to Metadata/plate_1.png (bbs_3mf.cpp ~6583)
        }
        plate.params.strategy = SaveStrategy::Silence | SaveStrategy::SplitModel | SaveStrategy::WithGcode | SaveStrategy::SkipModel |
                                SaveStrategy::Zip64;
        if (!store_bbs_3mf(plate.params)) {
            write_error(error, error_len, "sliced 3MF export failed");
            return PK_ERROR;
        }
        return PK_OK;
    } catch (const PkError& e) {
        write_error(error, error_len, e.what());
        return e.code;
    } catch (const std::exception& e) {
        write_error(error, error_len, e.what());
        return PK_ERROR;
    } catch (...) {
        write_error(error, error_len, "unknown error");
        return PK_ERROR;
    }
}

namespace {

// Filament slots (1-based) the plate's parts print with: volume `extruder`, else the object's, else 1.
std::set<int> used_filaments(const Model& model)
{
    std::set<int> used;
    for (const ModelObject* object : model.objects) {
        const ConfigOption* object_extruder = object->config.option("extruder");
        const int object_slot = object_extruder != nullptr && object_extruder->getInt() > 0 ? object_extruder->getInt() : 1;
        for (const ModelVolume* volume : object->volumes) {
            if (!volume->is_model_part()) continue;
            const ConfigOption* e = volume->config.option("extruder");
            used.insert(e != nullptr && e->getInt() > 0 ? e->getInt() : object_slot);
            // Colour paint states are 1-based slots too (as ModelVolume::get_extruders), so a painted one-part object needs the tower.
            uint64_t mask = 0;
            if (!volume->mmu_segmentation_facets.empty() && pocketknife::paint_state_mask(volume->mmu_segmentation_facets.get_data(), mask))
                for (int s = 1; s < 64; ++s)
                    if ((mask >> s) & 1) used.insert(s);
        }
    }
    return used;
}

json polygon_json(const Polygon& polygon)
{
    json out = json::array();
    for (const Point& p : polygon.points) out.push_back({unscaled(p.x()), unscaled(p.y())});
    return out;
}

} // namespace

// Colour-based flush matrix for display (multi-color spec AC47). See pocketknife.h. Always computed from the colours, whatever
// pk_flush_auto says; the multiplier is the config's.
extern "C" int pk_flush_matrix(const char* work_dir, const char* config_path, const char* overrides, const char* result_path,
                               char* error, size_t error_len)
{
    std::lock_guard<std::mutex> lock(g_slice_mutex);
    if (work_dir == nullptr || result_path == nullptr) {
        write_error(error, error_len, "work_dir and result_path are required");
        return PK_INVALID_ARGUMENT;
    }
    try {
        setup_dirs(work_dir);
        DynamicPrintConfig config;
        try {
            config = export_config(config_path, overrides);
        } catch (const std::exception& e) {
            throw PkError(PK_CONFIG_ERROR, e.what());
        }
        const size_t n = filament_count(config);
        const auto* nozzle_diameter = config.option<ConfigOptionFloats>("nozzle_diameter");
        const size_t nozzles = nozzle_diameter != nullptr && !nozzle_diameter->values.empty() ? nozzle_diameter->values.size() : 1;
        json out;
        out["n"] = n;
        out["nozzles"] = nozzles;
        json matrix = json::array();
        if (n > 1) {
            pocketknife::compute_flush_matrix(config);
            for (double v : config.option<ConfigOptionFloats>("flush_volumes_matrix")->values) matrix.push_back(v);
        }
        out["matrix"] = matrix;
        json multiplier = json::array();
        const auto* m = config.option<ConfigOptionFloats>("flush_multiplier");
        for (size_t i = 0; i < nozzles; ++i)
            multiplier.push_back(m != nullptr && !m->values.empty() ? m->values[std::min(i, m->values.size() - 1)] : 1.);
        out["multiplier"] = multiplier;
        out["max_volume"] = g_max_flush_volume;
        std::ofstream file(result_path, std::ios::binary | std::ios::trunc);
        file << out.dump();
        if (!file) throw std::runtime_error("could not write result");
        return PK_OK;
    } catch (const PkError& e) {
        write_error(error, error_len, e.what());
        return e.code;
    } catch (const std::exception& e) {
        write_error(error, error_len, e.what());
        return PK_ERROR;
    } catch (...) {
        write_error(error, error_len, "unknown error");
        return PK_ERROR;
    }
}

// Prime tower before slicing (multi-color spec AC15-AC18). See pocketknife.h. Mirrors the GUI: footprint as
// PartPlate::estimate_wipe_tower_footprint, automatic position as PartPlateList::set_default_wipe_tower_pos_for_plate
// (PartPlate.cpp ~6332; plate origin 0, one plate), collision / bed checks as PartPlate::wipe_tower_obstacles + Print::validate.
extern "C" int pk_wipe_tower(const char* work_dir, const char* plate_path, const char* config_path, const char* overrides,
                             const char* result_path, char* error, size_t error_len)
{
    std::lock_guard<std::mutex> lock(g_slice_mutex);
    if (work_dir == nullptr || plate_path == nullptr || result_path == nullptr) {
        write_error(error, error_len, "work_dir, plate_path and result_path are required");
        return PK_INVALID_ARGUMENT;
    }
    try {
        setup_dirs(work_dir);
        DynamicPrintConfig config;
        try {
            ReservedOverrides reserved;
            config = export_config(config_path, overrides, &reserved);
            normalize_filament_maps(config, reserved.flush_auto);
        } catch (const PkError&) {
            throw;
        } catch (const std::exception& e) {
            throw PkError(PK_CONFIG_ERROR, e.what());
        }
        Model model = build_plate_model(plate_path, filament_count(config));
        drop_instances_onto_bed(model);

        const std::set<int> used = used_filaments(model);
        const double global_layer_height = config.opt_float("layer_height");
        double layer_height = std::numeric_limits<double>::max(), max_height = 0.;
        for (const ModelObject* object : model.objects) {
            for (size_t i = 0; i < object->instances.size(); ++i)
                max_height = std::max(max_height, object->instance_convex_hull_bounding_box(i, true).size().z());
            const ConfigOption* lh = object->config.option("layer_height");
            layer_height = std::min(layer_height, lh != nullptr ? lh->getFloat() : global_layer_height);
        }
        if (layer_height == std::numeric_limits<double>::max()) layer_height = global_layer_height;

        // The GUI sizes the tower for at least two filaments (init_pos), so a one-colour plate gets the size it will have.
        std::vector<unsigned int> ids;
        for (int slot : used) ids.push_back(static_cast<unsigned int>(slot - 1));
        for (unsigned int id = 0; ids.size() < 2 && id < 64; ++id)
            if (std::find(ids.begin(), ids.end(), id) == ids.end()) ids.push_back(id);
        const WipeTowerType type = resolve_wipe_tower_type(config);
        const WipeTowerFootprint fp = estimate_wipe_tower_footprint(config, type, ids, layer_height, max_height);
        // As PartPlate::get_wipe_tower_polygon (Orca 2.5.3): the plate's print sequence and its printable instances.
        const ConfigOption* sequence_opt = config.option("print_sequence");
        const PrintSequence sequence = sequence_opt != nullptr ? PrintSequence(sequence_opt->getInt()) : PrintSequence::ByLayer;
        int printable_instances = 0;
        for (const ModelObject* object : model.objects)
            for (const ModelInstance* instance : object->instances)
                if (instance->printable) ++printable_instances;
        const bool printed = prime_tower_is_printed(config, sequence, int(used.size()), printable_instances, false);
        // Tower-local first-layer outline, rotated about the anchor by wipe_tower_rotation_angle (Print::validate; Prusa XL uses 90).
        Polygon outline = estimate_wipe_tower_first_layer_outline(config, type, fp.width, fp.depth, fp.height);
        const double rotation = config.opt_float("wipe_tower_rotation_angle");
        if (std::abs(rotation) > 1e-6) outline.rotate(Geometry::deg2rad(rotation));

        // Bed: printable_area; with per-extruder areas (H2D) the area every extruder reaches.
        Polygon bed_polygon;
        for (const Vec2d& p : config.opt<ConfigOptionPoints>("printable_area")->values) bed_polygon.points.emplace_back(scaled(p.x()), scaled(p.y()));
        Polygons bed{bed_polygon};
        BoundingBoxf plate_box(config.opt<ConfigOptionPoints>("printable_area")->values);
        if (const auto* areas = config.option<ConfigOptionPointsGroups>("extruder_printable_area")) {
            for (const Pointfs& area : areas->values) {
                if (area.size() < 3) continue;
                Polygon a;
                for (const Vec2d& p : area) a.points.emplace_back(scaled(p.x()), scaled(p.y()));
                bed = intersection(bed, Polygons{a});
                const BoundingBoxf box(area);  // GUI quirk kept: compares x only (PartPlate.cpp ~6366)
                plate_box.min = plate_box.min.x() >= box.min.x() ? plate_box.min : box.min;
                plate_box.max = plate_box.max.x() <= box.max.x() ? plate_box.max : box.max;
            }
            if (bed.empty()) bed = Polygons{bed_polygon};
        }

        float x = 165.f, y = 250.f;  // WIPE_TOWER_DEFAULT_X/Y_POS
        const auto* structure = config.option<ConfigOptionEnum<PrinterStructure>>("printer_structure");
        if (structure != nullptr && structure->value == PrinterStructure::psI3) x = 0.f;
        const float margin = float(WIPE_TOWER_AUTO_MARGIN + fp.brim_width);
        if (x + margin + fp.width > plate_box.max.x()) x = float(plate_box.max.x() - fp.width - margin);
        else if (x < margin + plate_box.min.x()) x = float(margin + plate_box.min.x());
        if (y + margin + fp.depth > plate_box.max.y()) y = float(plate_box.max.y() - fp.depth - margin);
        else if (y < margin) y = margin;
        {
            const BoundingBox tower(Point::new_scale(x, y), Point::new_scale(x + fp.width, y + fp.depth));
            const Vec2f move = WipeTower::move_box_inside_polygon(tower, bed, scaled<coord_t>(margin));
            x += move.x();
            y += move.y();
        }

        // The stored position (wipe_tower_x / wipe_tower_y of the config, plate 1) against the objects and the bed.
        const double cur_x = config.opt<ConfigOptionFloats>("wipe_tower_x")->get_at(0);
        const double cur_y = config.opt<ConfigOptionFloats>("wipe_tower_y")->get_at(0);
        Polygons footprint = offset(Polygons{outline}, float(scaled(fp.brim_width)));
        for (Polygon& p : footprint) p.translate(Point::new_scale(cur_x, cur_y));
        json collides = json::array();
        for (size_t oi = 0; oi < model.objects.size(); ++oi) {
            const ModelObject* object = model.objects[oi];
            for (size_t ii = 0; ii < object->instances.size(); ++ii) {
                const Polygon hull = object->convex_hull_2d(object->instances[ii]->get_transformation().get_matrix());
                // Object hull + 1 mm, as PartPlate::wipe_tower_obstacles (object brims are not known here).
                if (!intersection(footprint, offset(Polygons{hull}, float(scaled(1.)))).empty()) {
                    collides.push_back(oi);
                    break;
                }
            }
        }
        const bool outside = !diff(footprint, offset(bed, float(scaled(0.01)))).empty();

        // Orca 2.5.3: a tower that "No sparse layers" keeps low (printing by layer) has a keep-out zone the arrange has to respect
        // (ArrangeJob::grow_compacted_wipe_tower). Condition as init_arrange_params; zone as Print's pre-slice check: the bare outline
        // padded by brim + a line width per side (compacted_tower_footprint_padding), then compacted_wipe_tower_zone. The zone only grows
        // the outline, so it is reported relative to the anchor like the outline.
        json compacted = nullptr;
        {
            PrintConfig print_config;
            print_config.apply(config, true);
            if (sequence != PrintSequence::ByObject && wipe_tower_sparse_layers_skipped(print_config)) {
                const Polygons padded = offset(outline, float(scale_(compacted_tower_footprint_padding(print_config, fp.brim_width))));
                const CompactedTowerZone zone = padded.empty() ? CompactedTowerZone{} : compacted_wipe_tower_zone(print_config, padded.front());
                if (!zone.empty())
                    compacted = {
                        {"zone", polygon_json(zone.hull)},
                        {"body_radius", zone.body_radius},
                        {"nozzle_height", print_config.nozzle_height.value},
                        {"rod_height", print_config.extruder_clearance_height_to_rod.value},
                        {"rod_distance", print_config.extruder_clearance_dist_to_rod.value},
                    };
            }
        }

        json out = {
            {"printed", printed},
            {"width", fp.width}, {"depth", fp.depth}, {"height", fp.height}, {"brim_width", fp.brim_width},
            {"auto_x", x}, {"auto_y", y},
            {"x", cur_x}, {"y", cur_y},
            {"rotation", rotation},
            {"outline", polygon_json(outline)},
            {"used_filaments", json(std::vector<int>(used.begin(), used.end()))},
            {"collides", collides}, {"outside", outside},
            {"compacted", compacted},
        };
        std::ofstream file(result_path, std::ios::binary | std::ios::trunc);
        if (!file) throw PkError(PK_ERROR, std::string("could not write ") + result_path);
        file << out.dump(1);
        return PK_OK;
    } catch (const PkError& e) {
        write_error(error, error_len, e.what());
        return e.code;
    } catch (const std::exception& e) {
        write_error(error, error_len, e.what());
        return PK_ERROR;
    } catch (...) {
        write_error(error, error_len, "unknown error");
        return PK_ERROR;
    }
}

extern "C" int pk_slice(const char* work_dir,
                        const char* model_path,
                        const char* config_path,
                        const char* overrides,
                        const char* out_path,
                        pk_progress_cb progress,
                        void* user,
                        pk_result* result,
                        char* error,
                        size_t error_len)
{
    std::lock_guard<std::mutex> lock(g_slice_mutex);
    g_cancel_requested = false;
    if (work_dir == nullptr || out_path == nullptr) {
        write_error(error, error_len, "work_dir and out_path are required");
        return PK_INVALID_ARGUMENT;
    }
    return slice_model(work_dir, config_path, overrides, out_path, progress, user, result, error, error_len,
                       [model_path](const DynamicPrintConfig& config) {
        Model model;
        if (model_path != nullptr && *model_path != '\0') {
            model = read_model(model_path);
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
        const BoundingBoxf bed = BoundingBoxf(config.opt<ConfigOptionPoints>("printable_area")->values);
        model.center_instances_around_point(bed.center());
        model.add_default_instances();
        return model;
    });
}

extern "C" int pk_slice_plate(const char* work_dir, const char* plate_path, const char* config_path,
                              const char* overrides, const char* out_path, pk_progress_cb progress, void* user,
                              pk_result* result, char* error, size_t error_len)
{
    std::lock_guard<std::mutex> lock(g_slice_mutex);
    g_cancel_requested = false;
    if (work_dir == nullptr || plate_path == nullptr || out_path == nullptr) {
        write_error(error, error_len, "work_dir, plate_path and out_path are required");
        return PK_INVALID_ARGUMENT;
    }
    const std::string plate(plate_path);
    return slice_model(work_dir, config_path, overrides, out_path, progress, user, result, error, error_len,
                       [&plate](const DynamicPrintConfig& config) {
        Model model = build_plate_model(plate, filament_count(config));
        drop_instances_onto_bed(model);
        const std::string outside = find_outside_bed(model, config);
        if (!outside.empty()) throw PkError(PK_OUTSIDE_BED, outside);
        return model;
    });
}

namespace {

std::mutex g_arrange_mutex;

Polygon json_polygon(const json& j, const char* what)
{
    if (!j.is_array() || j.size() < 3) throw PkError(PK_INVALID_ARGUMENT, std::string("arrange: ") + what + " needs at least 3 points");
    Polygon poly;
    for (const json& p : j) {
        if (!p.is_array() || p.size() != 2) throw PkError(PK_INVALID_ARGUMENT, std::string("arrange: bad point in ") + what);
        poly.points.emplace_back(scaled(p[0].get<double>()), scaled(p[1].get<double>()));
    }
    return poly;
}

} // namespace

extern "C" int pk_arrange(const char* request_path, const char* result_path, char* error, size_t error_len)
{
    std::lock_guard<std::mutex> lock(g_arrange_mutex);
    if (request_path == nullptr || result_path == nullptr) {
        write_error(error, error_len, "request_path and result_path are required");
        return PK_INVALID_ARGUMENT;
    }
    try {
        json request;
        try {
            std::ifstream in(request_path, std::ios::binary);
            if (!in) throw PkError(PK_INVALID_ARGUMENT, std::string("could not read ") + request_path);
            request = json::parse(in);
        } catch (const json::exception& e) {
            throw PkError(PK_INVALID_ARGUMENT, std::string("arrange request is not valid JSON: ") + e.what());
        }
        try {
            const double spacing = std::max(0., request.value("spacing", 0.));
            const coord_t min_distance = scaled(spacing);
            const coord_t half = min_distance / 2;

            // Items are inflated by half the spacing, so the bed grows by the same amount: an item may touch the edge.
            Polygon bed_polygon = json_polygon(request.at("bed"), "bed");
            if (bed_polygon.is_clockwise()) bed_polygon.reverse();
            Points bed = bed_polygon.points;
            if (half > 0) {
                const Polygons grown = offset(bed_polygon, float(half), jtMiter, 3.);
                if (!grown.empty()) bed = grown.front().points;
            }

            arrangement::ArrangeParams params(min_distance);
            params.allow_rotations = request.value("allow_rotation", false);
            params.parallel = true;
            params.progressind = [](unsigned, std::string) {};

            arrangement::ArrangePolygons movable, obstacles;
            std::vector<std::string> ids;
            std::vector<Vec2crd> origins;
            if (request.contains("excluded")) {
                for (const json& region : request["excluded"]) {
                    arrangement::ArrangePolygon ap;
                    ap.poly = ExPolygon(json_polygon(region, "excluded region"));
                    ap.inflation = half;
                    ap.bed_idx = 0;
                    ap.extrude_ids = {0};
                    obstacles.push_back(std::move(ap));
                }
            }
            // Orca 2.5.3 compacted prime tower (ArrangeJob::grow_compacted_wipe_tower + init_arrange_params): object heights only count
            // with it, so a plate without one arranges exactly as before.
            const json* tower = request.contains("tower") && request["tower"].is_object() ? &request["tower"] : nullptr;
            bool any_fixed = false;
            for (const json& item : request.at("items")) {
                Polygon hull = json_polygon(item.at("hull"), "hull");
                arrangement::ArrangePolygon ap;
                ap.inflation = half;
                ap.extrude_ids = {0};
                if (tower != nullptr) ap.height = float(std::max(0., item.value("height", 0.)));
                if (item.value("fixed", false)) {
                    any_fixed = true;
                    ap.poly = ExPolygon(hull);
                    ap.bed_idx = 0;
                    obstacles.push_back(std::move(ap));
                } else {
                    // Reference point = centre of the hull's bounding box; rotation is about it.
                    const Point centre = hull.bounding_box().center();
                    hull.translate(-centre);
                    ap.poly = ExPolygon(hull);
                    ap.translation = centre;
                    // libnest2d's BIN_ID_UNSET and BIN_ID_UNFIT are both -1 in this Orca tree: an item that starts at -1 (UNARRANGED)
                    // is skipped as "unfit". Start at -2; the result is placed iff bed_idx == 0.
                    ap.bed_idx = -2;
                    movable.push_back(std::move(ap));
                    ids.push_back(item.at("id").get<std::string>());
                    origins.push_back(centre);
                }
            }
            if (tower != nullptr) {
                // The tower grown by the clearance the movable objects have to keep (the full toolhead radius unless all of them stay
                // below nozzle_height), less the gap arrange keeps around them anyway (their inflation, half the spacing). Arrange then
                // keeps objects taller than the rod clearance out of the tower's Y span and skips the final align (Arrange.cpp).
                const Polygon zone = json_polygon(tower->at("hull"), "tower hull");
                params.compacted_tower = true;
                params.nozzle_height = float(tower->at("nozzle_height").get<double>());
                params.clearance_height_to_rod = float(tower->at("rod_height").get<double>());
                params.clearance_dist_to_rod = float(tower->at("rod_distance").get<double>());
                const double clearance = arrangement::compacted_tower_arrange_clearance(movable, params, tower->at("body_radius").get<double>());
                const coord_t growth = scaled(std::max(0., clearance - unscaled<double>(half)));
                const Polygons grown = offset(zone, float(growth), jtRound, scale_(0.1));
                if (!grown.empty()) {
                    arrangement::ArrangePolygon ap;
                    ap.poly = ExPolygon(grown.front());
                    ap.inflation = half;
                    ap.bed_idx = 0;
                    ap.extrude_ids = {0};
                    ap.is_virt_object = true;
                    ap.is_wipe_tower = true;
                    obstacles.push_back(std::move(ap));
                    params.compacted_tower_growth = growth;
                }
            }
            params.do_final_align = !any_fixed && obstacles.empty();

            if (!movable.empty()) arrangement::arrange(movable, obstacles, bed, params);

            json out_items = json::array();
            for (size_t i = 0; i < movable.size(); ++i) {
                const arrangement::ArrangePolygon& ap = movable[i];
                const bool placed = ap.bed_idx == 0;
                out_items.push_back({
                    {"id", ids[i]},
                    {"placed", placed},
                    {"dx", placed ? unscaled<double>(ap.translation.x() - origins[i].x()) : 0.},
                    {"dy", placed ? unscaled<double>(ap.translation.y() - origins[i].y()) : 0.},
                    {"rotation", placed ? ap.rotation * 180. / M_PI : 0.},
                });
            }
            std::ofstream out(result_path, std::ios::binary | std::ios::trunc);
            out << json{{"items", out_items}}.dump();
            if (!out) throw std::runtime_error("could not write arrange result");
        } catch (const json::exception& e) {
            throw PkError(PK_INVALID_ARGUMENT, std::string("arrange request: ") + e.what());
        }
        return PK_OK;
    } catch (const PkError& e) {
        write_error(error, error_len, e.what());
        return e.code;
    } catch (const std::exception& e) {
        write_error(error, error_len, e.what());
        return PK_ERROR;
    } catch (...) {
        write_error(error, error_len, "unknown error");
        return PK_ERROR;
    }
}

extern "C" void pk_cancel(void)
{
    g_cancel_requested = true;
    std::lock_guard<std::mutex> lock(g_print_mutex);
    if (g_print != nullptr) g_print->cancel();
}

extern "C" const char* pk_version(void)
{
    return SLIC3R_APP_NAME " " SoftFever_VERSION;
}

// Not exported on purpose: shows up in a crash report only when the symbol table was uploaded (Sentry symbolication check).
static __attribute__((noinline)) void pk_crash_in_engine_internals(volatile int* target)
{
    *target = 42;
}

extern "C" void pk_debug_crash(void)
{
    pk_crash_in_engine_internals(nullptr);
}

extern "C" void pk_set_log_callback(pk_log_cb cb, void* user)
{
    LogForwarder::instance().set(cb, user);
}
