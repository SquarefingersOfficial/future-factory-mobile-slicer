#include "pk_paint.hpp"

#include <cstring>
#include <fstream>
#include <iterator>

using namespace Slic3r;

namespace pocketknife {

namespace {

void put_u32(std::vector<uint8_t>& out, uint32_t v)
{
    for (int i = 0; i < 4; ++i) out.push_back(uint8_t(v >> (8 * i)));
}

bool get_u32(const uint8_t* bytes, size_t size, size_t& pos, uint32_t& v)
{
    if (pos + 4 > size) return false;
    v = uint32_t(bytes[pos]) | (uint32_t(bytes[pos + 1]) << 8) | (uint32_t(bytes[pos + 2]) << 16) | (uint32_t(bytes[pos + 3]) << 24);
    pos += 4;
    return true;
}

} // namespace

static std::vector<uint8_t> pkp_encode(const char* magic, uint32_t triangles, const TriangleSelector::TriangleSplittingData& data)
{
    const bool v3 = magic[3] == '3';
    std::vector<uint8_t> out;
    out.reserve(kPkp3Header + 8 + data.triangles_to_split.size() * 8 + data.bitstream.size() / 8 + 1);
    out.insert(out.end(), magic, magic + 4);
    put_u32(out, triangles);
    if (v3) {
        uint32_t mask = 0;
        for (size_t i = 0; i <= size_t(kMaxColorState) && i < data.used_states.size(); ++i)
            if (data.used_states[i]) mask |= uint32_t(1) << i;
        put_u32(out, mask);
    } else {
        uint8_t mask = 0;
        for (size_t i = 0; i < 8 && i < data.used_states.size(); ++i)
            if (data.used_states[i]) mask |= uint8_t(1u << i);
        out.push_back(mask);
    }
    put_u32(out, uint32_t(data.triangles_to_split.size()));
    for (const auto& m : data.triangles_to_split) {
        put_u32(out, uint32_t(m.triangle_idx));
        put_u32(out, uint32_t(m.bitstream_start_idx));
    }
    put_u32(out, uint32_t(data.bitstream.size()));
    const size_t bytes = (data.bitstream.size() + 7) / 8;
    const size_t base = out.size();
    out.resize(base + bytes, 0);
    for (size_t i = 0; i < data.bitstream.size(); ++i)
        if (data.bitstream[i]) out[base + i / 8] |= uint8_t(1u << (i % 8));
    return out;
}

static bool pkp_decode(const char* magic, const uint8_t* bytes, size_t size, PaintData& out, std::string& error)
{
    const bool v3 = magic[3] == '3';
    if (size < (v3 ? kPkp3Header : kPkp2Header) || std::memcmp(bytes, magic, 4) != 0) {
        error = std::string("not a ") + magic + " paint file";
        return false;
    }
    size_t pos = 4;
    uint32_t triangles = 0;
    get_u32(bytes, size, pos, triangles);
    uint32_t mask = 0;
    if (v3) {
        get_u32(bytes, size, pos, mask);
        if ((mask >> (kMaxColorState + 1)) != 0) {
            error = "paint file uses a state above 24";
            return false;
        }
    } else {
        mask = bytes[pos++];
    }
    uint32_t n = 0;
    if (!get_u32(bytes, size, pos, n) || size_t(n) * 8 > size - pos) {
        error = "truncated paint file";
        return false;
    }
    TriangleSelector::TriangleSplittingData data;
    data.triangles_to_split.reserve(n);
    for (uint32_t i = 0; i < n; ++i) {
        uint32_t tri = 0, start = 0;
        get_u32(bytes, size, pos, tri);
        get_u32(bytes, size, pos, start);
        data.triangles_to_split.emplace_back(int(tri), int(start));
    }
    uint32_t bits = 0;
    if (!get_u32(bytes, size, pos, bits) || (size_t(bits) + 7) / 8 > size - pos) {
        error = "truncated paint file";
        return false;
    }
    data.bitstream.resize(bits);
    for (size_t i = 0; i < bits; ++i) data.bitstream[i] = (bytes[pos + i / 8] >> (i % 8)) & 1;
    data.reset_used_states();
    for (size_t i = 0; i < 32 && i < data.used_states.size(); ++i) data.used_states[i] = ((mask >> i) & 1) != 0;
    for (const auto& m : data.triangles_to_split)
        if (m.triangle_idx < 0 || uint32_t(m.triangle_idx) >= triangles || m.bitstream_start_idx < 0 || size_t(m.bitstream_start_idx) >= data.bitstream.size()) {
            error = "malformed paint file";
            return false;
        }
    out.triangles = triangles;
    out.splitting = std::move(data);
    return true;
}

namespace {

bool read_all(const std::string& path, std::vector<uint8_t>& bytes, std::string& error)
{
    std::ifstream in(path, std::ios::binary);
    if (!in) {
        error = "could not read paint file";
        return false;
    }
    bytes.assign(std::istreambuf_iterator<char>(in), std::istreambuf_iterator<char>());
    return true;
}

// Leaf code of [state] appended to [bits] (the encoding of TriangleSelector::serialize: 4-bit code, xx = state, yy = 0; 3..17 = "11" +
// nibble state-3; 18 and above = "11" + nibble 15 + nibble state-18). Bits are LSB first.
void push_leaf(std::vector<bool>& bits, int state)
{
    const auto nibble = [&bits](int v) {
        for (int b = 0; b < 4; ++b) bits.push_back(((v >> b) & 1) != 0);
    };
    bits.push_back(false);
    bits.push_back(false);
    if (state < 3) {
        bits.push_back((state & 1) != 0);
        bits.push_back((state & 2) != 0);
    } else {
        bits.push_back(true);
        bits.push_back(true);
        if (state <= 17) {
            nibble(state - 3);
        } else {
            nibble(15);
            nibble(state - 18);
        }
    }
}

bool read_nibble(const std::vector<bool>& bits, size_t& at, int& value)
{
    if (at + 4 > bits.size()) return false;
    value = 0;
    for (int b = 0; b < 4; ++b) value |= int(bits[at++]) << b;
    return true;
}

// Walks one triangle tree starting at [at]; calls [leaf](state) for each leaf and [node](code) for each split node, in stream order.
template<class Leaf, class Node> bool walk_tree(const std::vector<bool>& bits, size_t& at, Leaf&& leaf, Node&& node)
{
    for (int pending = 1; pending > 0; --pending) {
        int code = 0;
        if (!read_nibble(bits, at, code)) return false;
        if (const int sides = code & 3; sides != 0) {
            if ((code & 3) != 3 && (code >> 2) == 3) return false;
            node(code);
            pending += sides + 1;
            continue;
        }
        int state = code >> 2;
        if (state == 3) {
            int n = 0;
            if (!read_nibble(bits, at, n)) return false;
            state = n + 3;
            if (n == 15) {
                if (!read_nibble(bits, at, n)) return false;
                state = n + 18;
            }
        }
        leaf(state);
    }
    return true;
}

} // namespace

std::vector<uint8_t> pkp2_encode(uint32_t triangles, const TriangleSelector::TriangleSplittingData& data) { return pkp_encode("PKP2", triangles, data); }
std::vector<uint8_t> pkp3_encode(uint32_t triangles, const TriangleSelector::TriangleSplittingData& data) { return pkp_encode("PKP3", triangles, data); }

bool pkp2_decode(const uint8_t* bytes, size_t size, PaintData& out, std::string& error) { return pkp_decode("PKP2", bytes, size, out, error); }
bool pkp3_decode(const uint8_t* bytes, size_t size, PaintData& out, std::string& error) { return pkp_decode("PKP3", bytes, size, out, error); }

bool pkp2_read_file(const std::string& path, PaintData& out, std::string& error)
{
    std::vector<uint8_t> bytes;
    return read_all(path, bytes, error) && pkp2_decode(bytes.data(), bytes.size(), out, error);
}

bool pkp3_read_file(const std::string& path, PaintData& out, std::string& error)
{
    std::vector<uint8_t> bytes;
    return read_all(path, bytes, error) && pkp3_decode(bytes.data(), bytes.size(), out, error);
}

bool pkp_read_color_file(const std::string& path, PaintData& out, std::string& error)
{
    std::vector<uint8_t> bytes;
    if (!read_all(path, bytes, error)) return false;
    if (bytes.size() >= 4 && std::memcmp(bytes.data(), "PKP2", 4) == 0) return pkp2_decode(bytes.data(), bytes.size(), out, error);
    return pkp3_decode(bytes.data(), bytes.size(), out, error);
}

bool paint_state_mask(const TriangleSelector::TriangleSplittingData& data, uint64_t& mask)
{
    mask = 0;
    for (const auto& m : data.triangles_to_split) {
        size_t at = size_t(m.bitstream_start_idx);
        if (!walk_tree(data.bitstream, at, [&](int state) { mask |= uint64_t(1) << std::min(state, 63); }, [](int) {})) return false;
    }
    return true;
}

bool paint_remap_states(const PaintData& in, const std::vector<int>& map, PaintData& out, bool& empty, uint32_t& mask, std::string& error)
{
    TriangleSelector::TriangleSplittingData result;
    result.reset_used_states();
    const auto& src = in.splitting;
    std::vector<bool> tree;
    for (const auto& m : src.triangles_to_split) {
        tree.clear();
        size_t at = size_t(m.bitstream_start_idx);
        bool painted = false, bad_state = false;
        uint32_t tree_mask = 0;
        const bool ok = walk_tree(
            src.bitstream, at,
            [&](int state) {
                if (state < 0 || size_t(state) >= map.size()) {
                    bad_state = true;
                    return;
                }
                const int next = map[state];
                if (next < 0 || next > kMaxColorState) {
                    bad_state = true;
                    return;
                }
                if (next != 0) painted = true;
                tree_mask |= uint32_t(1) << next;
                push_leaf(tree, next);
            },
            [&](int code) {
                for (int b = 0; b < 4; ++b) tree.push_back(((code >> b) & 1) != 0);
            });
        if (!ok) {
            error = "malformed paint file";
            return false;
        }
        if (bad_state) {
            error = "paint uses a state outside the map";
            return false;
        }
        if (!painted) continue;
        result.triangles_to_split.emplace_back(m.triangle_idx, int(result.bitstream.size()));
        result.bitstream.insert(result.bitstream.end(), tree.begin(), tree.end());
        for (int s = 0; s <= kMaxColorState; ++s)
            if ((tree_mask >> s) & 1) result.used_states[s] = true;
    }
    empty = result.triangles_to_split.empty();
    mask = 0;
    for (int s = 0; s <= kMaxColorState; ++s)
        if (result.used_states[s]) mask |= uint32_t(1) << s;
    out.triangles = in.triangles;
    out.splitting = std::move(result);
    return true;
}

} // namespace pocketknife
