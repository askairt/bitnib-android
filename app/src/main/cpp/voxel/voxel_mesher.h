#pragma once

#include <cstdint>
#include <vector>

#include "voxel_palette.h"
#include "voxel_volume.h"

namespace bv {

// 16 bytes per vertex: position plus one packed attribute word
//   bits  0..7  palette slot
//   bits  8..9  voxel AO (0 darkest .. 3 unoccluded)
//   bits 10..12 face index (0:+X 1:-X 2:+Y 3:-Y 4:+Z 5:-Z)
//   bits 13..15 material type, so the shader picks the PBR path without a second LUT read
struct PackedVoxelVertex {
    float x = 0.0f;
    float y = 0.0f;
    float z = 0.0f;
    uint32_t attr = 0;
};

static_assert(sizeof(PackedVoxelVertex) == 16, "vertex must stay 16 bytes for GLES 3.0 VBOs");
static_assert(sizeof(float) == 4, "vertex layout assumes 32-bit floats");

inline constexpr uint32_t kVoxelAttrSlotMask = 0xFFu;
inline constexpr int kVoxelAttrAoShift = 8;
inline constexpr int kVoxelAttrFaceShift = 10;
inline constexpr int kVoxelAttrTypeShift = 13;

inline uint32_t packVoxelAttr(uint8_t slot, uint8_t ao, uint8_t faceIndex, MaterialType type) {
    return static_cast<uint32_t>(slot) |
           (static_cast<uint32_t>(ao & 0x3u) << kVoxelAttrAoShift) |
           (static_cast<uint32_t>(faceIndex & 0x7u) << kVoxelAttrFaceShift) |
           (static_cast<uint32_t>(static_cast<uint8_t>(type) & 0x7u) << kVoxelAttrTypeShift);
}

inline uint8_t unpackVoxelSlot(uint32_t attr) { return static_cast<uint8_t>(attr & kVoxelAttrSlotMask); }
inline uint8_t unpackVoxelAo(uint32_t attr) {
    return static_cast<uint8_t>((attr >> kVoxelAttrAoShift) & 0x3u);
}
inline uint8_t unpackVoxelFace(uint32_t attr) {
    return static_cast<uint8_t>((attr >> kVoxelAttrFaceShift) & 0x7u);
}
inline MaterialType unpackVoxelMaterialType(uint32_t attr) {
    return static_cast<MaterialType>((attr >> kVoxelAttrTypeShift) & 0x7u);
}

// Face index -> outward unit normal, indexed by the packed attribute face code.
extern const int kVoxelFaceNormals[6][3];

struct VoxelChunkMesh {
    std::vector<PackedVoxelVertex> opaqueVertices;
    std::vector<uint32_t> opaqueIndices;
    std::vector<PackedVoxelVertex> translucentVertices;
    std::vector<uint32_t> translucentIndices;

    void clear();
    bool empty() const;
    size_t vertexCount() const;
    size_t indexCount() const;
    size_t byteSize() const;
};

class VoxelMesher {
public:
    // Rebuilds one chunk from scratch. Only visible faces are emitted, and only
    // quads whose four AO corners match are merged, so the result stays seamless.
    void buildChunk(const VoxelVolume& volume,
                    const VoxelPalette& palette,
                    int cx,
                    int cy,
                    int cz,
                    VoxelChunkMesh& out) const;
};

} // namespace bv
