// Painting: the engine paint session and the PKP2 / PKP3 paint file formats, shared by
// pocketknife.cpp (slicing reads the files, 3MF import writes them) and pk_paint.cpp (the session behind pk_paint_*).
#pragma once

#include "libslic3r/Model.hpp"
#include "libslic3r/TriangleSelector.hpp"

#include <cstdint>
#include <string>
#include <vector>

namespace pocketknife {

// Loads one mesh file exactly the way a plate mesh is loaded for slicing (Orca's import incl. repair), so triangle i is the same
// triangle in the paint session, in slicing and in the 3MF export. Single mesh (as_part = false): the file's volumes are copied into
// [object]; part: the volumes are merged (volume matrices applied) into one new volume. Returns the volume (the first of a single mesh).
// Throws std::runtime_error for an empty or unreadable mesh. Defined in pocketknife.cpp.
Slic3r::ModelVolume* add_mesh_volume(Slic3r::ModelObject& object, const std::string& path, bool as_part);

// PKP2: "PKP2", uint32 LE triangle count of the mesh as the engine reads it, uint8 mask of used states (bit n = state n, so bit 1 enforcer,
// bit 2 blocker, bit 0 "none leaf"), then Orca's TriangleSplittingData: uint32 n, n * (int32 triangle, int32 first bit), uint32 bit
// count, bit stream packed LSB first. Integers are little endian.
constexpr size_t kPkp2Header = 9;

// PKP3 (colour paint, mode 2): "PKP3", uint32 LE triangle count, uint32 LE mask of used states (bit n = state n, states 0..24; state = 1-based
// filament slot, 0 = the part's own slot), then the same TriangleSplittingData encoding as PKP2. Header 12 bytes. Colour paint is stored as
// PKP3 only (support / seam stay PKP2, no migration). The mask lets a reader know the used slots without the engine; bit 0 only says that
// some leaf of a split triangle is unpainted.
constexpr size_t kPkp3Header = 12;
constexpr int kMaxColorState = 24;

struct PaintData {
    uint32_t triangles = 0;
    Slic3r::TriangleSelector::TriangleSplittingData splitting;
};

std::vector<uint8_t> pkp2_encode(uint32_t triangles, const Slic3r::TriangleSelector::TriangleSplittingData& data);
// False with [error] set for a file that is not PKP2 or is truncated / malformed.
bool pkp2_decode(const uint8_t* bytes, size_t size, PaintData& out, std::string& error);
bool pkp2_read_file(const std::string& path, PaintData& out, std::string& error);

std::vector<uint8_t> pkp3_encode(uint32_t triangles, const Slic3r::TriangleSelector::TriangleSplittingData& data);
// False with [error] set for a file that is not PKP3 or is truncated / malformed (also a mask bit above state 24).
bool pkp3_decode(const uint8_t* bytes, size_t size, PaintData& out, std::string& error);
bool pkp3_read_file(const std::string& path, PaintData& out, std::string& error);
// PKP3, or PKP2 (slicing accepts both for colour paint).
bool pkp_read_color_file(const std::string& path, PaintData& out, std::string& error);

// Mask of the states used by [data] (bit n = state n; bit 0 = an unpainted leaf of a split triangle), read from the bitstream itself.
// False for a malformed bitstream.
bool paint_state_mask(const Slic3r::TriangleSelector::TriangleSplittingData& data, uint64_t& mask);

// Rewrites the leaf states of [in] by [map] (index = old state 0..kMaxColorState, value = new state 0..kMaxColorState; a state beyond the
// map keeps out of range = error) without touching the geometry: a pure bitstream rewrite, no mesh needed (states are coded per leaf, so
// triangles keep their trees). Trees left with no painted leaf are dropped. [empty] = nothing painted afterwards; [mask] = used states of
// the result (as the PKP3 header). False with [error] for a malformed bitstream or a state outside the map.
bool paint_remap_states(const PaintData& in, const std::vector<int>& map, PaintData& out, bool& empty, uint32_t& mask, std::string& error);

// Microseconds of the last pk_paint_step on this thread, per phase (dev tools and the PK_TIMING log).
struct StepTiming {
    double raycast = 0, select = 0, candidates = 0, geometry = 0;
    size_t chunks = 0, triangles = 0;
};
StepTiming& last_step_timing();

} // namespace pocketknife
