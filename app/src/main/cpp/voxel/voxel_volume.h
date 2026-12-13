#pragma once

#include <array>
#include <cstdint>
#include <memory>
#include <vector>

namespace bv {

inline constexpr int kChunkSize = 16;
inline constexpr int kChunkArea = kChunkSize * kChunkSize;
inline constexpr int kChunkVolume = kChunkSize * kChunkSize * kChunkSize;
inline constexpr int kMaxVolumeDim = 128;
inline constexpr int kDefaultVolumeDim = 32;
inline constexpr uint8_t kEmptySlot = 0;

// One 16^3 page. Pages are allocated on the first non-empty write, so an empty
// 128^3 volume costs the page table instead of 2 MB of zeroes.
struct VoxelChunk {
    std::array<uint8_t, kChunkVolume> voxels{};
    int filled = 0;
};

class VoxelVolume {
public:
    static constexpr int kPaddedSize = kChunkSize + 2;
    static constexpr int kPaddedVolume = kPaddedSize * kPaddedSize * kPaddedSize;

    VoxelVolume();
    VoxelVolume(int width, int height, int depth);

    void reset(int width, int height, int depth);
    void clearAll();

    int width() const { return width_; }
    int height() const { return height_; }
    int depth() const { return depth_; }

    int chunksX() const { return chunksX_; }
    int chunksY() const { return chunksY_; }
    int chunksZ() const { return chunksZ_; }
    int chunkCount() const { return chunksX_ * chunksY_ * chunksZ_; }

    bool inBounds(int x, int y, int z) const {
        return x >= 0 && y >= 0 && z >= 0 && x < width_ && y < height_ && z < depth_;
    }

    // Packed x + width * (y + height * z); -1 when out of bounds.
    int64_t flatIndex(int x, int y, int z) const;
    bool fromFlatIndex(int64_t index, int& x, int& y, int& z) const;

    uint8_t voxel(int x, int y, int z) const;
    bool setVoxel(int x, int y, int z, uint8_t slot);

    int chunkIndexAt(int x, int y, int z) const;
    const uint8_t* chunkVoxels(int chunkIndex) const;
    int chunkFilled(int chunkIndex) const;
    uint8_t chunkVoxel(int chunkIndex, int lx, int ly, int lz) const;

    // Copies the chunk plus a one-voxel border into `out` (kPaddedVolume bytes),
    // zero-filling everything outside the volume so face and AO sampling needs
    // no per-sample bounds checks.
    void buildPaddedNeighborhood(int cx, int cy, int cz, uint8_t* out) const;
    static int paddedIndex(int x, int y, int z) {
        return x + kPaddedSize * (y + kPaddedSize * z);
    }

    bool chunkDirty(int chunkIndex) const;
    void markChunkDirty(int chunkIndex);
    void markAllChunksDirty();
    const std::vector<int>& dirtyChunks() const { return dirtyList_; }
    void clearDirty();

    int filledVoxelCount() const { return filled_; }
    int allocatedChunkCount() const;

    // Bumped by every geometry change; the JNI layer mirrors it into the
    // Kotlin revision flow so views know to re-sync meshes and the HUD.
    uint64_t geometryVersion() const { return geometryVersion_; }

private:
    VoxelChunk* ensureChunk(int cx, int cy, int cz);
    VoxelChunk* chunkAt(int chunkIndex);
    const VoxelChunk* chunkAt(int chunkIndex) const;
    void releaseIfEmpty(int chunkIndex);
    void markNeighborChunksDirty(int lx, int ly, int lz, int cx, int cy, int cz);

    int width_ = kDefaultVolumeDim;
    int height_ = kDefaultVolumeDim;
    int depth_ = kDefaultVolumeDim;
    int chunksX_ = 2;
    int chunksY_ = 2;
    int chunksZ_ = 2;
    int filled_ = 0;
    uint64_t geometryVersion_ = 1;
    std::vector<std::unique_ptr<VoxelChunk>> chunks_;
    std::vector<uint8_t> chunkDirty_;
    std::vector<int> dirtyList_;
};

} // namespace bv
