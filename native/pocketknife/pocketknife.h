// PocketKnife: tiny C API over OrcaSlicer's libslic3r (AGPL-3.0).
#ifndef POCKETKNIFE_H
#define POCKETKNIFE_H

#include <stddef.h>

#ifdef __cplusplus
extern "C" {
#endif

#if defined(__GNUC__) || defined(__clang__)
#define PK_EXPORT __attribute__((visibility("default")))
#else
#define PK_EXPORT
#endif

/// Return codes of pk_slice.
#define PK_OK 0
#define PK_ERROR 1
#define PK_INVALID_ARGUMENT 2
#define PK_CONFIG_ERROR 3
#define PK_VALIDATION_ERROR 4
#define PK_CANCELLED 5
/// Custom G-code of the config failed to expand (placeholder syntax / unknown variable). error = "<config_key>\n<Orca message>".
#define PK_GCODE_ERROR 6
/// pk_slice_plate: an instance lies outside printable_area / above printable_height. error = comma separated
/// "<object index>:<instance index>" list, e.g. "0:0,2:1".
#define PK_OUTSIDE_BED 7
/// A paint file (PKP2 / PKP3) does not belong to its mesh (different triangle count): the caller drops the paint. error = "<object name>\n<message>".
#define PK_PAINT_MISMATCH 8

/// Progress callback. percent 0..100 (or -1 if unknown), message UTF-8 (Orca stage text), user = opaque pointer passed to pk_slice.
/// Called from libslic3r worker threads.
typedef void (*pk_progress_cb)(int percent, const char* message, void* user);

/// Statistics of a successful slice.
typedef struct pk_result {
    double print_time_s;   ///< estimated print time (normal mode), seconds
    double filament_g;     ///< total filament weight in grams (0 if filament_density unset)
    double filament_mm;    ///< total filament length in millimetres
} pk_result;

/// Slices a model and writes G-code. Only one slice runs at a time (calls are serialized).
///  work_dir:    writable app directory (data/temp dirs live below it), must exist or be creatable
///  model_path:  STL/3MF/OBJ path, or NULL to slice a built-in 20 mm cube
///  config_path: Orca flattened JSON config file, or NULL for built-in defaults (220x220 bed, 0.4 nozzle, 0.2 layer)
///  overrides:   "key = value" lines applied on top of the config (Orca option keys/serialization), or NULL.
///               The reserved line "pk_is_bbl_printer = 1" (not an Orca key) slices in Orca's Bambu Lab printer mode.
///               The reserved line "pk_thumbnail_dir = <folder>" adds G-code thumbnails read from <folder>/<W>x<H>.png
///               (RGBA PNG; one per size of the `thumbnails` option).
///               The reserved line "pk_stats_path = <file>" writes per-filament statistics as JSON after a successful slice:
///               {"filament_changes": n, "filaments": [{"slot" (1-based), "used_mm", "used_g", "model_g", "support_g", "tower_g",
///               "flush_g"}]} (used_* = everything, incl. tower and flush; multi-color spec AC25).
///               A config with more than one filament gets Orca's colour-based flush_volumes_matrix (any sent matrix is replaced).
///  out_path:    absolute output G-code path
///  result:      receives statistics on success (may be NULL)
///  error:       buffer receiving an error message on failure (may be NULL)
/// Returns PK_OK on success, PK_CANCELLED after pk_cancel(), another PK_* code on failure.
PK_EXPORT int pk_slice(const char* work_dir,
                       const char* model_path,
                       const char* config_path,
                       const char* overrides,
                       const char* out_path,
                       pk_progress_cb progress,
                       void* user,
                       pk_result* result,
                       char* error,
                       size_t error_len);

/// Requests cancellation of the running slice (no-op if none). Thread-safe; pk_slice returns PK_CANCELLED soon after.
PK_EXPORT void pk_cancel(void);

/// Reads a 3MF (any slicer's) and writes each object's mesh as binary STL (volumes merged, volume transforms applied,
/// instance transform NOT applied) to out_dir/object-<n>.stl. Writes a manifest to manifest_path, one object per line,
/// tab separated: name, stl path, then 9 numbers: position x y z (mm), rotation x y z (degrees), scale x y z, then the 0-based
/// plate index (multi-plate spec AC23). An object with several instances gets one line per instance (same name and stl path).
/// Plates: Orca / Bambu files carry their plates; the sidecar's "plates" lists the plate names in plate order ("" = unnamed; an
/// empty list = the file has no plate data, e.g. Prusa: one plate). Instance positions in such files are global (plate k is offset
/// by Orca's plate grid: col = k % cols, row = k / cols, cols = ceil(sqrt(count)), stride = (int)(bed size - 1.25) * 1.2); for a
/// file with more than one plate the manifest position is plate-local (the plate origin subtracted), x / y only. The plate of an
/// instance is the plate whose bed contains its position (else the nearest), as Orca re-assigns objects when it opens a file.
/// Also writes `<manifest_path>.json` (parts import, multi-color spec AC37 to AC41):
///   {"source": "prusa|bambu|orca|other", "application": "BambuStudio-...", "origin": "...", "painted": bool,
///    "skipped_volumes": n, "filaments": [{"color": "#RRGGBB", "name": preset name, "id": Orca filament id, "type": "PLA"}],
///    "objects": [{"name", "stl": <merged stl above>, "parts": [{"name", "stl": out_dir/object-<n>-part-<m>.stl, "extruder": 1-based}]}]}
/// Parts are the object's model-part volumes (modifiers, negative volumes and support blockers / enforcers are skipped and counted in
/// skipped_volumes) in object coordinates with the volume transform applied; "extruder" = volume config, else the object's, else 1.
/// Paint (color-painting spec AC24 / AC25): per part (and for an object of exactly one part, also on the object entry, same files) the
/// engine writes the file's paint next to the meshes, only when non-empty, and adds the file names (relative to out_dir) to the entry:
/// "colorPaint" (PKP3, `paint_color` / `slic3rpe:mmu_segmentation`: states = the file's 1-based filament numbers, 0 = the part's own filament),
/// "supportPaint" and "seamPaint" (PKP2), "paintFilaments" (sorted filament numbers 1..24 the colour paint uses). Top level: "paintFilaments"
/// (union over all parts), "paintClamped" (colour states above the file's filament count, or above 24, were set back to 0 as Orca's
/// set_enforcer_block_type_limit), "paintDropped" (parts whose paint was left out: it did not survive the STL round trip). Triangle i of a paint
/// file is triangle i of the part's STL as add_mesh_volume reads it back (checked). The file's filament list also covers the painted states
/// (a file without a filament list counts the highest painted state as its filament count). Prusa 3MFs read their paint through Orca's Prusa loader.
/// "objects" lines up with the manifest (instances of one object share one entry). "painted" = any part carries multi-material painting.
/// "filaments" come from the file's project config (filament_colour / filament_settings_id / filament_ids / filament_type), at least
/// as many as the highest extruder a part uses (missing fields are ""). Prusa 3MFs load through the same call.
/// "plate_settings" (multi-plate spec AC38): per plate, parallel to "plates", an object of the plate options the file sets, Orca key -> config
/// value: curr_bed_type, print_sequence, spiral_mode, skirt_start_angle, first_layer_print_sequence ("2,1"), other_layers_print_sequence
/// ("from,to,order..." per layer range) and other_layers_print_sequence_nums (number of ranges). Keys the file does not set are absent.
/// Returns PK_OK, PK_INVALID_ARGUMENT, or PK_ERROR (unreadable / no objects; message in error).
PK_EXPORT int pk_load_3mf(const char* work_dir,
                          const char* path,
                          const char* out_dir,
                          const char* manifest_path,
                          char* error,
                          size_t error_len);

/// Engine-owned byte buffer (paint API): free with pk_buffer_free. data == NULL, size == 0 = empty.
typedef struct pk_buffer {
    unsigned char* data;
    size_t size;
} pk_buffer;
PK_EXPORT void pk_buffer_free(pk_buffer* buffer);

/// Painting: a paint session runs Orca's TriangleSelector on the meshes of one object.
/// Meshes are read exactly like plate meshes for slicing (so triangle i is the same in the session, in slicing and in the 3MF export).
/// All coordinates in and out are the mesh files' coordinates (object coordinates), not the engine's re-centred ones. Calls on one
/// session must not overlap (the caller serialises them); different sessions are independent.
///
/// Modes: 0 supports, 1 seam (states 1 enforcer / 2 blocker, files PKP2), 2 colour (state = filament slot 1..24, 0 = erase = the part's own slot,
/// files PKP3: "PKP3", uint32 triangle count, uint32 mask of used states (bit n = state n), then the PKP2 splitting data).
///
/// pk_paint_open: [spec_json] = {"meshes":[{"mesh":"<path>","part":false,"support":"<PKP2 path or absent>","seam":"<...>","color":"<PKP3 path>"}]}.
/// [info] = {"meshes":[{"triangles":N,"supportDropped":bool,"seamDropped":bool,"colorDropped":bool}]} (a paint file that is unreadable, not
/// PKP2 / PKP3 as its mode needs or has another triangle count is dropped and reported). Returns PK_OK, PK_INVALID_ARGUMENT, PK_ERROR (unreadable mesh).
PK_EXPORT int pk_paint_open(const char* spec_json, long long* handle, pk_buffer* info, char* error, size_t error_len);

/// One brush step. [step_json] = {"mode":0|1|2 (supports | seam | color),"state":0 none|1 enforcer|2 blocker (modes 0, 1) or 0 erase|1..24 slot (mode 2; more: PK_INVALID_ARGUMENT),"radius":mm,"first":bool,
/// "origin":[x,y,z],"dir":[x,y,z] (ray of the touch point),"camera":[x,y,z]}. The ray is cast on every mesh, the nearest hit is painted
/// (a Capsule2D from the previous step's hit unless [first] or that step missed; else a Circle, as Orca's paint tool). [hit] = 1 when the ray
/// hit a mesh, [distance] then = how far along the (normalised) ray, in file units. [render] = the changed geometry (render format below), empty on a miss.
PK_EXPORT int pk_paint_step(long long handle, const char* step_json, int* hit, double* distance, pk_buffer* render, char* error, size_t error_len);

/// The paint of one mesh and mode as PKP2 bytes (PKP3 for mode 2; size 0 = no paint). mode as in the step.
PK_EXPORT int pk_paint_get(long long handle, int mesh, int mode, pk_buffer* paint, char* error, size_t error_len);
/// Replaces the paint of one mesh and mode by PKP2 bytes (PKP3 for mode 2; size 0 = clear); [render] = all geometry of that mesh and mode (full replace).
/// PK_PAINT_MISMATCH when the bytes belong to another mesh.
PK_EXPORT int pk_paint_set(long long handle, int mesh, int mode, const unsigned char* paint, size_t size, pk_buffer* render, char* error, size_t error_len);
/// Clears one mode on every mesh; [render] = full replace of that mode.
PK_EXPORT int pk_paint_clear(long long handle, int mode, pk_buffer* render, char* error, size_t error_len);
/// All painted geometry of the session (all three modes, every mesh), full replace.
PK_EXPORT int pk_paint_render(long long handle, pk_buffer* render, char* error, size_t error_len);
PK_EXPORT void pk_paint_close(long long handle);
/// Painted geometry of one mesh without a session (plate preview): [support] / [seam] PKP2 and [color] PKP3 paths (each may be NULL); full replace,
/// mesh index 0, three blocks (modes 0, 1, 2).
PK_EXPORT int pk_paint_preview(const char* mesh, int part, const char* support, const char* seam, const char* color, pk_buffer* render, char* error, size_t error_len);

/// Colour paint remap (spec AC22): rewrites the states of PKP3 files without touching the geometry (a pure bitstream rewrite: states are coded per
/// leaf, so no mesh is needed). [spec_json] = {"map":[new state for old state 0..24 (index = old state, 25 entries, values 0..24)],
/// "files":[{"in":"<PKP3 path>","out":"<PKP3 path>"}]}. Writes each out file (a new file; in is never touched) unless nothing is painted
/// afterwards. [result] = {"files":[{"empty":bool,"mask":uint32}]} parallel to the input (mask = used states of the result as in the PKP3 header; with
/// empty, no file was written). Triangles whose leaves all end at state 0 drop out. Returns PK_OK, PK_INVALID_ARGUMENT (bad map / file), PK_ERROR.
PK_EXPORT int pk_paint_remap(const char* spec_json, pk_buffer* result, char* error, size_t error_len);

/// Render format v2 (little endian; every mode): uint32 blocks; per block: uint8 mesh, uint8 mode, uint8 full (1 = drop every chunk of this mesh
/// and mode first), uint32 chunks; per chunk: uint16 id, uint8 group count, per group uint8 state + uint32 triangles, then float32 x y z * 3
/// per triangle, the groups in that order. State 0 (unpainted) is never sent. Supports / seam send state 1 (enforcer) and 2 (blocker) groups, colour
/// one group per painted state (1..24). A chunk with no groups removes that chunk. Chunks are spatial groups of the mesh's triangles, so a brush
/// step only resends the chunks it touched.

/// Slices a plate file (JSON). Instances keep their transforms exactly: the engine
/// only drops each instance onto the bed (Z), it never centres or arranges. Other arguments as pk_slice.
/// PK_OUTSIDE_BED: error = comma separated "<object index>:<instance index>" list, e.g. "0:0,2:1".
/// Per-object overrides that are not per-object Orca keys give PK_CONFIG_ERROR ("not a per-object option: <key>").
/// Multi-filament: an object's "filament" (1-based slot) or "parts": [{"mesh", "name", "filament"}] instead of "mesh"
/// (meshes in object coordinates); a slot outside 1..N (N = filament_diameter count) gives PK_INVALID_ARGUMENT.
PK_EXPORT int pk_slice_plate(const char* work_dir, const char* plate_path, const char* config_path,
                             const char* overrides, const char* out_path, pk_progress_cb progress, void* user,
                             pk_result* result, char* error, size_t error_len);

/// Writes an Orca-compatible 3MF from a plate file: one ModelObject per object (with its instances and its overrides
/// as Orca per-object settings). config / overrides as pk_slice (config NULL = built-in defaults).
/// Colour paint: "color_paint" (PKP3; PKP2 is accepted too) of an object or part becomes the volume's multi-material paint (Orca's mmu_segmentation_facets,
/// state = 1-based filament); a state above the plate's filament count gives PK_INVALID_ARGUMENT (AC20). It is written as `paint_color` per triangle
/// (with `paint_supports` / `paint_seam`) by pk_export_3mf_plate (AC21).
/// Plates (multi-plate spec AC24): an instance's optional "plate" (0-based, default 0) puts it on that plate, the plate file's
/// optional "plate_names": ["...", ...] names the plates in order (and keeps empty trailing plates; the plate count is the larger
/// of the names and highest plate + 1). The optional "plate_settings": [{key: value, ...}, ...] (parallel to "plate_names", values are
/// strings as in pk_load_3mf's "plate_settings") become each plate's Orca plate options (bed_type, print_sequence, ... in the plate metadata). Positions in the plate file are plate-local; the engine writes them global (plate origin
/// added, see pk_load_3mf) and one PlateData (index, name, instances) per plate, which is how Orca / Bambu Studio reopen the plates.
PK_EXPORT int pk_export_3mf_plate(const char* work_dir, const char* plate_path, const char* config_path,
                                  const char* overrides, const char* out_path, char* error, size_t error_len);

/// Writes a sliced plate file (`.gcode.3mf`) like Orca's "Export plate sliced file" (Plater::export_gcode_3mf): the
/// finished slice's G-code at `Metadata/plate_1.gcode` + `.md5`, `Metadata/slice_info.config` (printer model id, nozzle
/// diameters, prediction, weight, filament), the thumbnail as `Metadata/plate_1.png` and the project settings; no mesh
/// data (SaveStrategy SkipModel, as Orca). Bambu printers print only this format. plate_path / config_path / overrides
/// must be the ones the slice used (pk_slice_plate); gcode_path is its output. thumbnail_png_path may be NULL.
/// printer_model_id = the vendor `model_id` of the printer model (e.g. "N7" for Bambu Lab P2S; not in the printer
/// preset, the caller supplies it; NULL / "" writes an empty id). prediction_seconds, weight_grams and filament_mm are
/// the slice's pk_result values. One <filament> per used filament from the slice's pk_stats_path file (same overrides as the
/// slice); without it one filament with the totals above. Not written (Orca writes them from GUI-only render data): plate_1_small.png,
/// plate_no_light_1.png, top_1.png, pick_1.png, plate_1.json (first-layer bboxes), <warning> / <nozzle> grouping details.
PK_EXPORT int pk_export_gcode_3mf(const char* work_dir, const char* plate_path, const char* config_path,
                                  const char* overrides, const char* gcode_path, const char* thumbnail_png_path,
                                  const char* printer_model_id, int prediction_seconds, double weight_grams,
                                  double filament_mm, const char* out_path, char* error, size_t error_len);

/// Prime tower of a plate before slicing (multi-color spec AC15-AC18), as desktop Orca estimates it. plate / config /
/// overrides as pk_slice_plate (the config's wipe_tower_x / wipe_tower_y = the stored position, checked below). Writes JSON to
/// result_path: {"printed": bool (Orca prints a tower for this plate), "width", "depth", "height", "brim_width" (mm),
/// "auto_x", "auto_y" (Orca's automatic position = the anchor, min corner of the unrotated body), "x", "y" (the config's position),
/// "rotation" (degrees, wipe_tower_rotation_angle), "outline": [[x, y]...] (first-layer body outline relative to the anchor, rotated,
/// brim excluded; the automatic position ignores the rotation, as the GUI), "used_filaments": [1-based slots], "collides": [object
/// indices the tower + brim touches (object hull + 1 mm)], "outside": bool (tower + brim leaves the bed), "compacted": null or, when
/// "No sparse layers" keeps the tower low (print by layer, wipe_tower_sparse_layers_skipped), {"zone": [[x, y]...] (keep-out hull relative
/// to the anchor: outline + brim + padding + spiral Z-hop, Orca's compacted_wipe_tower_zone), "body_radius", "nozzle_height",
/// "rod_height", "rod_distance" (mm, extruder_clearance_radius / nozzle_height / extruder_clearance_height_to_rod / _dist_to_rod)},
/// the input of pk_arrange's "tower"}.
/// Sized for at least two filaments, like the GUI. Returns PK_OK, PK_INVALID_ARGUMENT, PK_CONFIG_ERROR or PK_ERROR.
PK_EXPORT int pk_wipe_tower(const char* work_dir, const char* plate_path, const char* config_path, const char* overrides,
                            const char* result_path, char* error, size_t error_len);

/// Colour-based flush volume matrix of an assembled config (multi-color spec AC47), what the engine uses for a slice unless
/// `pk_flush_auto = 0` is set. config / overrides as pk_slice (N-filament config: filament_colour, filament_diameter, ... have N
/// entries). Writes JSON to result_path: {"n": filaments, "nozzles": count, "matrix": [n*n*nozzles mm3, nozzle-major, row = from, column = to,
/// empty with n < 2], "multiplier": [one per nozzle, the config's flush_multiplier], "max_volume": largest value Orca accepts (mm3)}.
/// Reserved override `pk_flush_auto = 0` (default 1) for pk_slice / pk_slice_plate / pk_export_gcode_3mf / pk_wipe_tower: use the config's
/// `flush_volumes_matrix` instead of computing it from the colours (a matrix of the wrong size is computed and a warning logged);
/// `flush_multiplier` always comes from the config. Returns PK_OK, PK_CONFIG_ERROR or PK_ERROR.
PK_EXPORT int pk_flush_matrix(const char* work_dir, const char* config_path, const char* overrides, const char* result_path,
                              char* error, size_t error_len);

/// Packs 2D footprints on the bed with libslic3r's arrange. request / result JSON.
/// Does not use the global dirs; safe to call while a slice runs (own mutex).
PK_EXPORT int pk_arrange(const char* request_path, const char* result_path, char* error, size_t error_len);

/// Log levels of pk_log_cb.
#define PK_LOG_DEBUG 0
#define PK_LOG_INFO 1
#define PK_LOG_WARNING 2
#define PK_LOG_ERROR 3

/// Log callback. message UTF-8, may contain absolute paths (the caller masks them). Called from one engine-owned worker thread,
/// never from the slicing threads.
typedef void (*pk_log_cb)(int level, const char* message, void* user);

/// Forwards libslic3r's log (boost.log, warning and above) plus one info line per slice stage ("stage: <text>") to cb.
/// Entries pass a bounded queue (256) drained on a separate thread: when the callback is slower than the slicer, entries are
/// dropped and reported as one "<n> messages dropped" warning instead of blocking the slicer. cb = NULL removes the callback
/// (after the queue is drained). Replaces a previously installed callback. Not thread-safe against itself; call from one thread.
PK_EXPORT void pk_set_log_callback(pk_log_cb cb, void* user);

/// libslic3r / Orca version string.
PK_EXPORT const char* pk_version(void);

/// Crash-reporting test hook: dereferences a null pointer inside the engine (SIGSEGV / EXC_BAD_ACCESS) so the crash
/// pipeline can be verified end to end. Only the apps' gated debug entries call it; never reachable from the UI.
PK_EXPORT void pk_debug_crash(void);

#ifdef __cplusplus
}
#endif

#endif
