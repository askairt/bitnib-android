#include "vox_io.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <utility>

namespace bv {

namespace {

constexpr int kVoxVersion = 150;
constexpr int kRgbaEntries = 256;

// MagicaVoxel's built-in palette; entries are 0xRRGGBBAA. Entry i backs voxel
// colour index i + 1, so index 0 is never addressable.
const uint32_t kDefaultPalette[kRgbaEntries] = {
    0x00000000u, 0xffffffffu, 0xffccffffu, 0xff99ffffu, 0xff66ffffu, 0xff33ffffu, 0xff00ffffu,
    0xffffccffu, 0xffccccffu, 0xff99ccffu, 0xff66ccffu, 0xff33ccffu, 0xff00ccffu, 0xffff99ffu,
    0xffcc99ffu, 0xff9999ffu, 0xff6699ffu, 0xff3399ffu, 0xff0099ffu, 0xffff66ffu, 0xffcc66ffu,
    0xff9966ffu, 0xff6666ffu, 0xff3366ffu, 0xff0066ffu, 0xffff33ffu, 0xffcc33ffu, 0xff9933ffu,
    0xff6633ffu, 0xff3333ffu, 0xff0033ffu, 0xffff00ffu, 0xffcc00ffu, 0xff9900ffu, 0xff6600ffu,
    0xff3300ffu, 0xff0000ffu, 0xffffffccu, 0xffccffccu, 0xff99ffccu, 0xff66ffccu, 0xff33ffccu,
    0xff00ffccu, 0xffffccccu, 0xffccccccu, 0xff99ccccu, 0xff66ccccu, 0xff33ccccu, 0xff00ccccu,
    0xffff99ccu, 0xffcc99ccu, 0xff9999ccu, 0xff6699ccu, 0xff3399ccu, 0xff0099ccu, 0xffff66ccu,
    0xffcc66ccu, 0xff9966ccu, 0xff6666ccu, 0xff3366ccu, 0xff0066ccu, 0xffff33ccu, 0xffcc33ccu,
    0xff9933ccu, 0xff6633ccu, 0xff3333ccu, 0xff0033ccu, 0xffff00ccu, 0xffcc00ccu, 0xff9900ccu,
    0xff6600ccu, 0xff3300ccu, 0xff0000ccu, 0xffffff99u, 0xffccff99u, 0xff99ff99u, 0xff66ff99u,
    0xff33ff99u, 0xff00ff99u, 0xffffcc99u, 0xffcccc99u, 0xff99cc99u, 0xff66cc99u, 0xff33cc99u,
    0xff00cc99u, 0xffff9999u, 0xffcc9999u, 0xff999999u, 0xff669999u, 0xff339999u, 0xff009999u,
    0xffff6699u, 0xffcc6699u, 0xff996699u, 0xff666699u, 0xff336699u, 0xff006699u, 0xffff3399u,
    0xffcc3399u, 0xff993399u, 0xff663399u, 0xff333399u, 0xff003399u, 0xffff0099u, 0xffcc0099u,
    0xff990099u, 0xff660099u, 0xff330099u, 0xff000099u, 0xffffff66u, 0xffccff66u, 0xff99ff66u,
    0xff66ff66u, 0xff33ff66u, 0xff00ff66u, 0xffffcc66u, 0xffcccc66u, 0xff99cc66u, 0xff66cc66u,
    0xff33cc66u, 0xff00cc66u, 0xffff9966u, 0xffcc9966u, 0xff999966u, 0xff669966u, 0xff339966u,
    0xff009966u, 0xffff6666u, 0xffcc6666u, 0xff996666u, 0xff666666u, 0xff336666u, 0xff006666u,
    0xffff3366u, 0xffcc3366u, 0xff993366u, 0xff663366u, 0xff333366u, 0xff003366u, 0xffff0066u,
    0xffcc0066u, 0xff990066u, 0xff660066u, 0xff330066u, 0xff000066u, 0xffffff33u, 0xffccff33u,
    0xff99ff33u, 0xff66ff33u, 0xff33ff33u, 0xff00ff33u, 0xffffcc33u, 0xffcccc33u, 0xff99cc33u,
    0xff66cc33u, 0xff33cc33u, 0xff00cc33u, 0xffff9933u, 0xffcc9933u, 0xff999933u, 0xff669933u,
    0xff339933u, 0xff009933u, 0xffff6633u, 0xffcc6633u, 0xff996633u, 0xff666633u, 0xff336633u,
    0xff006633u, 0xffff3333u, 0xffcc3333u, 0xff993333u, 0xff663333u, 0xff333333u, 0xff003333u,
    0xffff0033u, 0xffcc0033u, 0xff990033u, 0xff660033u, 0xff330033u, 0xff000033u, 0xffffff00u,
    0xffccff00u, 0xff99ff00u, 0xff66ff00u, 0xff33ff00u, 0xff00ff00u, 0xffffcc00u, 0xffcccc00u,
    0xff99cc00u, 0xff66cc00u, 0xff33cc00u, 0xff00cc00u, 0xffff9900u, 0xffcc9900u, 0xff999900u,
    0xff669900u, 0xff339900u, 0xff009900u, 0xffff6600u, 0xffcc6600u, 0xff996600u, 0xff666600u,
    0xff336600u, 0xff006600u, 0xffff3300u, 0xffcc3300u, 0xff993300u, 0xff663300u, 0xff333300u,
    0xff003300u, 0xffff0000u, 0xffcc0000u, 0xff990000u, 0xff660000u, 0xff330000u, 0xff0000eeu,
    0xff0000ddu, 0xff0000bbu, 0xff0000aau, 0xff000088u, 0xff000077u, 0xff000055u, 0xff000044u,
    0xff000022u, 0xff000011u, 0xff00ee00u, 0xff00dd00u, 0xff00bb00u, 0xff00aa00u, 0xff008800u,
    0xff007700u, 0xff005500u, 0xff004400u, 0xff002200u, 0xff001100u, 0xffee0000u, 0xffdd0000u,
    0xffbb0000u, 0xffaa0000u, 0xff880000u, 0xff770000u, 0xff550000u, 0xff440000u, 0xff220000u,
    0xff110000u, 0xffeeeeeeu, 0xffddddddu, 0xffbbbbbbu, 0xffaaaaaau, 0xff888888u, 0xff777777u,
    0xff555555u, 0xff444444u, 0xff222222u, 0xff111111u};

void putI32(std::vector<uint8_t>& out, int32_t value) {
    const uint32_t v = static_cast<uint32_t>(value);
    out.push_back(static_cast<uint8_t>(v & 0xFFu));
    out.push_back(static_cast<uint8_t>((v >> 8) & 0xFFu));
    out.push_back(static_cast<uint8_t>((v >> 16) & 0xFFu));
    out.push_back(static_cast<uint8_t>((v >> 24) & 0xFFu));
}

int32_t readI32(const uint8_t* p) {
    return static_cast<int32_t>(static_cast<uint32_t>(p[0]) | (static_cast<uint32_t>(p[1]) << 8) |
                                (static_cast<uint32_t>(p[2]) << 16) |
                                (static_cast<uint32_t>(p[3]) << 24));
}

void putChunk(std::vector<uint8_t>& out,
              const char id[4],
              const std::vector<uint8_t>& content,
              const std::vector<uint8_t>& children) {
    out.insert(out.end(), id, id + 4);
    putI32(out, static_cast<int32_t>(content.size()));
    putI32(out, static_cast<int32_t>(children.size()));
    out.insert(out.end(), content.begin(), content.end());
    out.insert(out.end(), children.begin(), children.end());
}

std::string formatFloat(float value) {
    char buffer[32] = {0};
    std::snprintf(buffer, sizeof(buffer), "%.3f", static_cast<double>(value));
    return std::string(buffer);
}

// DICT: int32 pair count, then key/value STRINGs (int32 length + bytes).
void putDictString(std::vector<uint8_t>& out, const std::string& value) {
    putI32(out, static_cast<int32_t>(value.size()));
    out.insert(out.end(), value.begin(), value.end());
}

struct MatlPair {
    std::string key;
    std::string value;
};

void putMatl(std::vector<uint8_t>& out, int slot, const VoxelMaterial& material) {
    std::vector<MatlPair> pairs;
    switch (material.type) {
        case MaterialType::METAL:
            pairs.push_back({"_type", "_metal"});
            break;
        case MaterialType::GLASS:
            pairs.push_back({"_type", "_glass"});
            break;
        case MaterialType::WATER:
            // Water rides the glass path with a low roughness and an IOR of 1.33.
            pairs.push_back({"_type", "_glass"});
            break;
        case MaterialType::EMISSIVE:
            pairs.push_back({"_type", "_emit"});
            break;
        case MaterialType::MATTE:
            pairs.push_back({"_type", "_diffuse"});
            break;
    }
    pairs.push_back({"_weight", "1.000"});
    pairs.push_back({"_rough", formatFloat(material.type == MaterialType::WATER ? 0.06f
                                                                               : material.roughness)});
    pairs.push_back({"_metal", formatFloat(material.metallic)});
    pairs.push_back({"_emit", formatFloat(material.emission)});
    pairs.push_back({"_alpha", formatFloat(material.opacity)});
    pairs.push_back({"_ior", formatFloat(material.type == MaterialType::WATER ? 1.33f
                                                                              : material.ior)});

    std::vector<uint8_t> content;
    putI32(content, slot);
    putI32(content, static_cast<int32_t>(pairs.size()));
    for (const MatlPair& pair : pairs) {
        putDictString(content, pair.key);
        putDictString(content, pair.value);
    }
    putChunk(out, "MATL", content, {});
}

float parseFloatOr(const std::string& text, float fallback) {
    if (text.empty()) return fallback;
    char* end = nullptr;
    const float value = std::strtof(text.c_str(), &end);
    if (end == text.c_str()) return fallback;
    return value;
}

const std::string* findPair(const std::vector<MatlPair>& pairs, const char* key) {
    for (const MatlPair& pair : pairs) {
        if (pair.key == key) return &pair.value;
    }
    return nullptr;
}

bool readString(const uint8_t* data, size_t size, size_t& cursor, std::string& out) {
    if (cursor + 4 > size) return false;
    const int32_t length = readI32(data + cursor);
    cursor += 4;
    if (length < 0 || cursor + static_cast<size_t>(length) > size) return false;
    out.assign(reinterpret_cast<const char*>(data + cursor), static_cast<size_t>(length));
    cursor += static_cast<size_t>(length);
    return true;
}

} // namespace

const uint32_t* defaultVoxPalette() { return kDefaultPalette; }

std::vector<uint8_t> saveVox(const VoxelVolume& volume, const VoxelPalette& palette) {
    std::vector<uint8_t> out;
    out.insert(out.end(), {'V', 'O', 'X', ' '});
    putI32(out, kVoxVersion);

    // SIZE carries MagicaVoxel axes: x = width, y = depth, z = height.
    std::vector<uint8_t> sizeChunk;
    putI32(sizeChunk, volume.width());
    putI32(sizeChunk, volume.depth());
    putI32(sizeChunk, volume.height());

    // XYZI: every non-empty cell as (x, z, y, colorIndex).
    std::vector<uint8_t> voxels;
    std::vector<uint8_t> usedSlots(kPaletteSize, 0);
    for (int z = 0; z < volume.depth(); ++z) {
        for (int y = 0; y < volume.height(); ++y) {
            for (int x = 0; x < volume.width(); ++x) {
                const uint8_t slot = volume.voxel(x, y, z);
                if (slot == 0) continue;
                voxels.push_back(static_cast<uint8_t>(x));
                voxels.push_back(static_cast<uint8_t>(z));
                voxels.push_back(static_cast<uint8_t>(y));
                voxels.push_back(slot);
                usedSlots[slot] = 1;
            }
        }
    }
    std::vector<uint8_t> xyziChunk;
    putI32(xyziChunk, static_cast<int32_t>(voxels.size() / 4));
    xyziChunk.insert(xyziChunk.end(), voxels.begin(), voxels.end());

    // RGBA: 256 entries where entry slot-1 backs colour index slot.
    std::vector<uint8_t> rgbaChunk;
    rgbaChunk.reserve(kRgbaEntries * 4);
    for (int slot = 1; slot <= kPaletteSlots; ++slot) {
        const uint32_t color = palette.material(slot).rgba;
        rgbaChunk.push_back(paletteR(color));
        rgbaChunk.push_back(paletteG(color));
        rgbaChunk.push_back(paletteB(color));
        rgbaChunk.push_back(paletteA(color));
    }
    // Entry 255 is unreachable from XYZI but keeps the chunk exactly 1024 bytes.
    const uint32_t last = kDefaultPalette[kRgbaEntries - 1];
    rgbaChunk.push_back(static_cast<uint8_t>((last >> 24) & 0xFFu));
    rgbaChunk.push_back(static_cast<uint8_t>((last >> 16) & 0xFFu));
    rgbaChunk.push_back(static_cast<uint8_t>((last >> 8) & 0xFFu));
    rgbaChunk.push_back(static_cast<uint8_t>(last & 0xFFu));

    std::vector<uint8_t> children;
    putChunk(children, "SIZE", sizeChunk, {});
    putChunk(children, "XYZI", xyziChunk, {});
    putChunk(children, "RGBA", rgbaChunk, {});

    // One MATL per used slot so every voxel keeps its PBR family and scalars.
    for (int slot = 1; slot <= kPaletteSlots; ++slot) {
        if (!usedSlots[slot]) continue;
        putMatl(children, slot, palette.material(slot));
    }

    putChunk(out, "MAIN", {}, children);
    return out;
}

bool loadVox(const uint8_t* data, size_t size, VoxelVolume& volume, VoxelPalette& palette) {
    if (data == nullptr || size < 8) return false;
    if (std::memcmp(data, "VOX ", 4) != 0) return false;
    // Version 150 and the 200 variants share this container layout.
    const int32_t version = readI32(data + 4);
    if (version < 0) return false;

    struct RawVoxel {
        uint8_t x = 0;
        uint8_t y = 0;
        uint8_t z = 0;
        uint8_t colorIndex = 0;
    };
    struct RawMatl {
        int slot = 0;
        std::vector<MatlPair> pairs;
    };

    bool hasSize = false;
    int sizeX = 0;
    int sizeY = 0;
    int sizeZ = 0;
    bool hasRgba = false;
    uint32_t rgba[kRgbaEntries] = {0};
    std::vector<RawVoxel> voxels;
    std::vector<RawMatl> matls;

    bool foundMain = false;
    size_t offset = 8;
    while (offset + 12 <= size) {
        const uint8_t* header = data + offset;
        const int32_t contentSize = readI32(header + 4);
        const int32_t childrenSize = readI32(header + 8);
        if (contentSize < 0 || childrenSize < 0) return false;
        const size_t contentStart = offset + 12;
        const size_t contentEnd = contentStart + static_cast<size_t>(contentSize);
        const size_t chunkEnd = contentEnd + static_cast<size_t>(childrenSize);
        if (chunkEnd > size) return false;

        if (std::memcmp(header, "MAIN", 4) == 0) {
            foundMain = true;
            // MAIN carries no content: its children start right after it.
            size_t cursor = contentEnd;
            while (cursor + 12 <= chunkEnd) {
                const uint8_t* child = data + cursor;
                const int32_t cs = readI32(child + 4);
                const int32_t chs = readI32(child + 8);
                if (cs < 0 || chs < 0) return false;
                const size_t childContentStart = cursor + 12;
                const size_t childContentEnd = childContentStart + static_cast<size_t>(cs);
                const size_t childEnd = childContentEnd + static_cast<size_t>(chs);
                if (childEnd > chunkEnd) return false;

                if (std::memcmp(child, "SIZE", 4) == 0 && cs >= 12) {
                    sizeX = readI32(data + childContentStart);
                    sizeY = readI32(data + childContentStart + 4);
                    sizeZ = readI32(data + childContentStart + 8);
                    hasSize = true;
                } else if (std::memcmp(child, "XYZI", 4) == 0 && cs >= 4) {
                    const int32_t count = readI32(data + childContentStart);
                    const size_t available = (static_cast<size_t>(cs) - 4) / 4;
                    const size_t take =
                        static_cast<size_t>(std::max(0, count)) < available
                            ? static_cast<size_t>(std::max(0, count))
                            : available;
                    voxels.reserve(voxels.size() + take);
                    for (size_t i = 0; i < take; ++i) {
                        const uint8_t* p = data + childContentStart + 4 + i * 4;
                        RawVoxel voxel;
                        voxel.x = p[0];
                        voxel.y = p[1];
                        voxel.z = p[2];
                        voxel.colorIndex = p[3];
                        voxels.push_back(voxel);
                    }
                } else if (std::memcmp(child, "RGBA", 4) == 0 && cs >= 4) {
                    const size_t available = static_cast<size_t>(cs) / 4;
                    const size_t entries = std::min<size_t>(available, kRgbaEntries);
                    for (size_t i = 0; i < entries; ++i) {
                        const uint8_t* p = data + childContentStart + i * 4;
                        rgba[i] = palettePackRgba(p[0], p[1], p[2], p[3] == 0 ? 255 : p[3]);
                    }
                    hasRgba = true;
                } else if (std::memcmp(child, "MATL", 4) == 0 && cs >= 8) {
                    RawMatl matl;
                    size_t cursor2 = childContentStart;
                    matl.slot = readI32(data + cursor2);
                    cursor2 += 4;
                    const int32_t pairCount = readI32(data + cursor2);
                    cursor2 += 4;
                    bool ok = pairCount >= 0;
                    for (int32_t i = 0; ok && i < pairCount; ++i) {
                        MatlPair pair;
                        ok = readString(data, childContentEnd, cursor2, pair.key) &&
                             readString(data, childContentEnd, cursor2, pair.value);
                        if (ok) matl.pairs.push_back(std::move(pair));
                    }
                    if (matl.slot > 0 && matl.slot < kPaletteSize) matls.push_back(std::move(matl));
                }
                // Unknown chunks are skipped wholesale: content + children is
                // exactly the span the writer declared for them.
                cursor = childEnd;
            }
            break;
        }
        offset = chunkEnd;
    }

    if (!foundMain || !hasSize) return false;

    const int width = std::clamp(sizeX, 1, kMaxVolumeDim);
    const int height = std::clamp(sizeZ, 1, kMaxVolumeDim);  // MagicaVoxel z is up.
    const int depth = std::clamp(sizeY, 1, kMaxVolumeDim);   // MagicaVoxel y is depth.
    volume.reset(width, height, depth);
    palette.resetToDefaults();

    if (hasRgba) {
        for (int slot = 1; slot < kPaletteSize; ++slot) {
            VoxelMaterial material = palette.material(slot);
            material.rgba = rgba[slot - 1];
            palette.setMaterial(slot, material);
        }
    } else {
        for (int slot = 1; slot < kPaletteSize; ++slot) {
            const uint32_t packed = kDefaultPalette[slot - 1];
            VoxelMaterial material = palette.material(slot);
            material.rgba = palettePackRgba(static_cast<uint8_t>(packed >> 24),
                                            static_cast<uint8_t>(packed >> 16),
                                            static_cast<uint8_t>(packed >> 8),
                                            static_cast<uint8_t>(packed));
            palette.setMaterial(slot, material);
        }
    }

    for (const RawMatl& raw : matls) {
        VoxelMaterial material = palette.material(raw.slot);
        const std::string* type = findPair(raw.pairs, "_type");
        if (type != nullptr) {
            if (*type == "_metal") {
                material.type = MaterialType::METAL;
                material.metallic = 1.0f;
            } else if (*type == "_glass") {
                material.type = MaterialType::GLASS;
            } else if (*type == "_emit") {
                material.type = MaterialType::EMISSIVE;
                material.emission = 1.0f;
            } else {
                material.type = MaterialType::MATTE;
            }
        }
        if (const std::string* rough = findPair(raw.pairs, "_rough")) {
            material.roughness = std::clamp(parseFloatOr(*rough, material.roughness), 0.0f, 1.0f);
        }
        if (const std::string* metal = findPair(raw.pairs, "_metal")) {
            material.metallic = std::clamp(parseFloatOr(*metal, material.metallic), 0.0f, 1.0f);
        }
        if (const std::string* emit = findPair(raw.pairs, "_emit")) {
            material.emission = std::max(0.0f, parseFloatOr(*emit, material.emission));
        }
        if (const std::string* alpha = findPair(raw.pairs, "_alpha")) {
            material.opacity = std::clamp(parseFloatOr(*alpha, material.opacity), 0.0f, 1.0f);
        }
        if (const std::string* ior = findPair(raw.pairs, "_ior")) {
            material.ior = std::clamp(parseFloatOr(*ior, material.ior), 1.0f, 3.0f);
        }
        // Water was written as glass with a low roughness and a 1.33 IOR, so the
        // pair round-trips back into the water shader path.
        if (material.type == MaterialType::GLASS && material.roughness < 0.15f &&
            std::fabs(material.ior - 1.33f) < 0.06f) {
            material.type = MaterialType::WATER;
        }
        palette.setMaterial(raw.slot, material);
    }

    for (const RawVoxel& voxel : voxels) {
        if (voxel.colorIndex == 0) continue;
        // MagicaVoxel (x, y, z) -> Bitnib (x, z, y).
        volume.setVoxel(voxel.x, voxel.z, voxel.y, voxel.colorIndex);
    }
    return true;
}

} // namespace bv
