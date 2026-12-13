#include "voxel_mesher.h"

#include <algorithm>
#include <array>

namespace bv {

const int kVoxelFaceNormals[6][3] = {
    {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

void VoxelChunkMesh::clear() {
    opaqueVertices.clear();
    opaqueIndices.clear();
    translucentVertices.clear();
    translucentIndices.clear();
}

bool VoxelChunkMesh::empty() const {
    return opaqueVertices.empty() && translucentVertices.empty();
}

size_t VoxelChunkMesh::vertexCount() const {
    return opaqueVertices.size() + translucentVertices.size();
}

size_t VoxelChunkMesh::indexCount() const {
    return opaqueIndices.size() + translucentIndices.size();
}

size_t VoxelChunkMesh::byteSize() const {
    return vertexCount() * sizeof(PackedVoxelVertex) + indexCount() * sizeof(uint32_t);
}

namespace {

// uAxis x vAxis == nAxis * nSign, so corners 0,1,2,3 are counter-clockwise seen
// from outside the voxel and back-face culling works with the default GL winding.
struct FaceBasis {
    int nAxis;
    int nSign;
    int uAxis;
    int vAxis;
};

constexpr FaceBasis kBases[6] = {
    {0, 1, 1, 2},   // +X
    {0, -1, 2, 1},  // -X
    {1, 1, 2, 0},   // +Y
    {1, -1, 0, 2},  // -Y
    {2, 1, 0, 1},   // +Z
    {2, -1, 1, 0},  // -Z
};

struct MaskCell {
    bool visible = false;
    uint8_t slot = 0;
    uint8_t ao[4] = {3, 3, 3, 3};
    MaterialType type = MaterialType::MATTE;
};

inline bool sameCell(const MaskCell& a, const MaskCell& b) {
    return a.slot == b.slot && a.type == b.type && a.ao[0] == b.ao[0] && a.ao[1] == b.ao[1] &&
           a.ao[2] == b.ao[2] && a.ao[3] == b.ao[3];
}

// A face is emitted when the neighbour cell cannot stand in for it: an empty
// neighbour reveals the surface, and a translucent neighbour still lets an
// opaque surface show through. Everything else is interior and gets culled.
inline bool faceVisible(uint8_t self, uint8_t neighbour, const VoxelPalette& palette) {
    if (self == 0) return false;
    if (neighbour == 0) return true;
    return !palette.isTranslucent(self) && palette.isTranslucent(neighbour);
}

inline uint8_t samplePadded(const uint8_t* padded, int x, int y, int z) {
    if (x < 0 || y < 0 || z < 0 || x >= VoxelVolume::kPaddedSize || y >= VoxelVolume::kPaddedSize ||
        z >= VoxelVolume::kPaddedSize) {
        return 0;
    }
    return padded[VoxelVolume::paddedIndex(x, y, z)];
}

inline bool occludes(const uint8_t* padded, int x, int y, int z, const VoxelPalette& palette) {
    const uint8_t value = samplePadded(padded, x, y, z);
    return value != 0 && !palette.isTranslucent(value);
}

} // namespace

void VoxelMesher::buildChunk(const VoxelVolume& volume,
                             const VoxelPalette& palette,
                             int cx,
                             int cy,
                             int cz,
                             VoxelChunkMesh& out) const {
    out.clear();
    if (cx < 0 || cy < 0 || cz < 0 || cx >= volume.chunksX() || cy >= volume.chunksY() ||
        cz >= volume.chunksZ()) {
        return;
    }

    std::vector<uint8_t> padded(static_cast<size_t>(VoxelVolume::kPaddedVolume));
    volume.buildPaddedNeighborhood(cx, cy, cz, padded.data());

    const int origin[3] = {cx * kChunkSize, cy * kChunkSize, cz * kChunkSize};
    std::array<MaskCell, kChunkArea> mask{};
    std::array<uint8_t, kChunkArea> consumed{};

    for (int face = 0; face < 6; ++face) {
        const FaceBasis& basis = kBases[face];

        for (int slice = 0; slice < kChunkSize; ++slice) {
            mask.fill(MaskCell{});
            consumed.fill(0);

            for (int b = 0; b < kChunkSize; ++b) {
                for (int a = 0; a < kChunkSize; ++a) {
                    int p[3] = {0, 0, 0};
                    p[basis.nAxis] = slice;
                    p[basis.uAxis] = a;
                    p[basis.vAxis] = b;
                    const int px = p[0] + 1;
                    const int py = p[1] + 1;
                    const int pz = p[2] + 1;

                    const uint8_t self = samplePadded(padded.data(), px, py, pz);
                    if (self == 0) continue;
                    const int nx = px + (basis.nAxis == 0 ? basis.nSign : 0);
                    const int ny = py + (basis.nAxis == 1 ? basis.nSign : 0);
                    const int nz = pz + (basis.nAxis == 2 ? basis.nSign : 0);
                    if (!faceVisible(self, samplePadded(padded.data(), nx, ny, nz), palette)) continue;

                    MaskCell& cell = mask[static_cast<size_t>(a + kChunkSize * b)];
                    cell.visible = true;
                    cell.slot = self;
                    cell.type = palette.typeOf(self);

                    // Corner order 0..3 walks the quad perimeter: (0,0) (1,0) (1,1) (0,1).
                    constexpr int kCornerU[4] = {0, 1, 1, 0};
                    constexpr int kCornerV[4] = {0, 0, 1, 1};
                    for (int corner = 0; corner < 4; ++corner) {
                        const int su = (kCornerU[corner] == 1) ? 1 : -1;
                        const int sv = (kCornerV[corner] == 1) ? 1 : -1;
                        int o1[3] = {0, 0, 0};
                        int o2[3] = {0, 0, 0};
                        o1[basis.uAxis] = su;
                        o2[basis.vAxis] = sv;
                        const bool side1 =
                            occludes(padded.data(), nx + o1[0], ny + o1[1], nz + o1[2], palette);
                        const bool side2 =
                            occludes(padded.data(), nx + o2[0], ny + o2[1], nz + o2[2], palette);
                        const bool cornerSide = occludes(padded.data(), nx + o1[0] + o2[0],
                                                         ny + o1[1] + o2[1],
                                                         nz + o1[2] + o2[2], palette);
                        const int occlusion = (side1 && side2)
                                                  ? 0
                                                  : 3 - (side1 ? 1 : 0) - (side2 ? 1 : 0) -
                                                        (cornerSide ? 1 : 0);
                        cell.ao[corner] = static_cast<uint8_t>(occlusion);
                    }
                }
            }

            for (int translucentPass = 0; translucentPass < 2; ++translucentPass) {
                const bool wantTranslucent = translucentPass == 1;
                std::vector<PackedVoxelVertex>& vertices =
                    wantTranslucent ? out.translucentVertices : out.opaqueVertices;
                std::vector<uint32_t>& indices =
                    wantTranslucent ? out.translucentIndices : out.opaqueIndices;

                for (int b = 0; b < kChunkSize; ++b) {
                    for (int a = 0; a < kChunkSize; ++a) {
                        const size_t index = static_cast<size_t>(a + kChunkSize * b);
                        const MaskCell& cell = mask[index];
                        if (!cell.visible || consumed[index]) continue;
                        const bool isTranslucent = isTranslucentMaterial(cell.type);
                        if (isTranslucent != wantTranslucent) continue;

                        int width = 1;
                        while (a + width < kChunkSize &&
                               mask[static_cast<size_t>(a + width + kChunkSize * b)].visible &&
                               !consumed[static_cast<size_t>(a + width + kChunkSize * b)] &&
                               isTranslucentMaterial(
                                   mask[static_cast<size_t>(a + width + kChunkSize * b)].type) ==
                                   wantTranslucent &&
                               sameCell(mask[static_cast<size_t>(a + width + kChunkSize * b)], cell)) {
                            ++width;
                        }

                        int height = 1;
                        while (b + height < kChunkSize) {
                            bool rowFits = true;
                            for (int k = 0; k < width; ++k) {
                                const size_t probe = static_cast<size_t>(a + k + kChunkSize * (b + height));
                                if (!mask[probe].visible || consumed[probe] ||
                                    isTranslucentMaterial(mask[probe].type) != wantTranslucent ||
                                    !sameCell(mask[probe], cell)) {
                                    rowFits = false;
                                    break;
                                }
                            }
                            if (!rowFits) break;
                            ++height;
                        }

                        for (int bb = 0; bb < height; ++bb) {
                            for (int aa = 0; aa < width; ++aa) {
                                consumed[static_cast<size_t>(a + aa + kChunkSize * (b + bb))] = 1;
                            }
                        }

                        float base[3] = {static_cast<float>(origin[0]),
                                         static_cast<float>(origin[1]),
                                         static_cast<float>(origin[2])};
                        base[basis.nAxis] += static_cast<float>(slice + (basis.nSign > 0 ? 1 : 0));
                        base[basis.uAxis] += static_cast<float>(a);
                        base[basis.vAxis] += static_cast<float>(b);

                        float corners[4][3];
                        for (int c = 0; c < 4; ++c) {
                            corners[c][0] = base[0];
                            corners[c][1] = base[1];
                            corners[c][2] = base[2];
                        }
                        for (int c = 0; c < 4; ++c) {
                            const bool extendU = (c == 1 || c == 2);
                            const bool extendV = (c == 2 || c == 3);
                            if (extendU) corners[c][basis.uAxis] += static_cast<float>(width);
                            if (extendV) corners[c][basis.vAxis] += static_cast<float>(height);
                        }

                        const uint32_t baseIndex = static_cast<uint32_t>(vertices.size());
                        for (int c = 0; c < 4; ++c) {
                            PackedVoxelVertex vertex;
                            vertex.x = corners[c][0];
                            vertex.y = corners[c][1];
                            vertex.z = corners[c][2];
                            vertex.attr = packVoxelAttr(cell.slot, cell.ao[c],
                                                        static_cast<uint8_t>(face), cell.type);
                            vertices.push_back(vertex);
                        }

                        // Splitting along the brighter diagonal keeps AO from
                        // banding across the two triangles of an uneven quad.
                        if (cell.ao[0] + cell.ao[2] > cell.ao[1] + cell.ao[3]) {
                            indices.push_back(baseIndex + 0);
                            indices.push_back(baseIndex + 1);
                            indices.push_back(baseIndex + 3);
                            indices.push_back(baseIndex + 1);
                            indices.push_back(baseIndex + 2);
                            indices.push_back(baseIndex + 3);
                        } else {
                            indices.push_back(baseIndex + 0);
                            indices.push_back(baseIndex + 1);
                            indices.push_back(baseIndex + 2);
                            indices.push_back(baseIndex + 0);
                            indices.push_back(baseIndex + 2);
                            indices.push_back(baseIndex + 3);
                        }
                    }
                }
            }
        }
    }
}

} // namespace bv
