#include "voxel_volume.h"

#include <algorithm>

namespace bv {

VoxelVolume::VoxelVolume() {
    reset(kDefaultVolumeDim, kDefaultVolumeDim, kDefaultVolumeDim);
}

VoxelVolume::VoxelVolume(int width, int height, int depth) {
    reset(width, height, depth);
}

void VoxelVolume::reset(int width, int height, int depth) {
    width_ = std::clamp(width, 1, kMaxVolumeDim);
    height_ = std::clamp(height, 1, kMaxVolumeDim);
    depth_ = std::clamp(depth, 1, kMaxVolumeDim);
    chunksX_ = (width_ + kChunkSize - 1) / kChunkSize;
    chunksY_ = (height_ + kChunkSize - 1) / kChunkSize;
    chunksZ_ = (depth_ + kChunkSize - 1) / kChunkSize;
    chunks_.clear();
    chunks_.resize(static_cast<size_t>(chunkCount()));
    chunkDirty_.assign(static_cast<size_t>(chunkCount()), 0);
    dirtyList_.clear();
    filled_ = 0;
    ++geometryVersion_;
    markAllChunksDirty();
}

void VoxelVolume::clearAll() {
    for (auto& chunk : chunks_) {
        chunk.reset();
    }
    filled_ = 0;
    ++geometryVersion_;
    markAllChunksDirty();
}

bool VoxelVolume::chunkDirty(int chunkIndex) const {
    if (chunkIndex < 0 || chunkIndex >= chunkCount()) return false;
    return chunkDirty_[static_cast<size_t>(chunkIndex)] != 0;
}

void VoxelVolume::markChunkDirty(int chunkIndex) {
    if (chunkIndex < 0 || chunkIndex >= chunkCount()) return;
    auto& flag = chunkDirty_[static_cast<size_t>(chunkIndex)];
    if (flag == 0) {
        flag = 1;
        dirtyList_.push_back(chunkIndex);
    }
}

void VoxelVolume::markAllChunksDirty() {
    for (int i = 0; i < chunkCount(); ++i) {
        chunkDirty_[static_cast<size_t>(i)] = 1;
    }
    dirtyList_.resize(static_cast<size_t>(chunkCount()));
    for (int i = 0; i < chunkCount(); ++i) {
        dirtyList_[static_cast<size_t>(i)] = i;
    }
}

void VoxelVolume::clearDirty() {
    for (int index : dirtyList_) {
        chunkDirty_[static_cast<size_t>(index)] = 0;
    }
    dirtyList_.clear();
}

int64_t VoxelVolume::flatIndex(int x, int y, int z) const {
    if (!inBounds(x, y, z)) return -1;
    return static_cast<int64_t>(x) +
           static_cast<int64_t>(width_) * (static_cast<int64_t>(y) + static_cast<int64_t>(height_) * z);
}

bool VoxelVolume::fromFlatIndex(int64_t index, int& x, int& y, int& z) const {
    const int64_t total = static_cast<int64_t>(width_) * height_ * depth_;
    if (index < 0 || index >= total) return false;
    x = static_cast<int>(index % width_);
    const int64_t rest = index / width_;
    y = static_cast<int>(rest % height_);
    z = static_cast<int>(rest / height_);
    return true;
}

VoxelChunk* VoxelVolume::chunkAt(int chunkIndex) {
    if (chunkIndex < 0 || chunkIndex >= chunkCount()) return nullptr;
    return chunks_[static_cast<size_t>(chunkIndex)].get();
}

const VoxelChunk* VoxelVolume::chunkAt(int chunkIndex) const {
    if (chunkIndex < 0 || chunkIndex >= chunkCount()) return nullptr;
    return chunks_[static_cast<size_t>(chunkIndex)].get();
}

int VoxelVolume::chunkIndexAt(int x, int y, int z) const {
    if (!inBounds(x, y, z)) return -1;
    const int cx = x / kChunkSize;
    const int cy = y / kChunkSize;
    const int cz = z / kChunkSize;
    return cx + chunksX_ * (cy + chunksY_ * cz);
}

const uint8_t* VoxelVolume::chunkVoxels(int chunkIndex) const {
    const VoxelChunk* chunk = chunkAt(chunkIndex);
    return chunk ? chunk->voxels.data() : nullptr;
}

int VoxelVolume::chunkFilled(int chunkIndex) const {
    const VoxelChunk* chunk = chunkAt(chunkIndex);
    return chunk ? chunk->filled : 0;
}

uint8_t VoxelVolume::chunkVoxel(int chunkIndex, int lx, int ly, int lz) const {
    if (lx < 0 || ly < 0 || lz < 0 || lx >= kChunkSize || ly >= kChunkSize || lz >= kChunkSize) {
        return kEmptySlot;
    }
    const VoxelChunk* chunk = chunkAt(chunkIndex);
    if (!chunk) return kEmptySlot;
    return chunk->voxels[static_cast<size_t>(lx + kChunkSize * (ly + kChunkSize * lz))];
}

void VoxelVolume::buildPaddedNeighborhood(int cx, int cy, int cz, uint8_t* out) const {
    std::fill(out, out + kPaddedVolume, static_cast<uint8_t>(kEmptySlot));
    const int baseX = cx * kChunkSize - 1;
    const int baseY = cy * kChunkSize - 1;
    const int baseZ = cz * kChunkSize - 1;
    for (int z = 0; z < kPaddedSize; ++z) {
        const int wz = baseZ + z;
        if (wz < 0 || wz >= depth_) continue;
        for (int y = 0; y < kPaddedSize; ++y) {
            const int wy = baseY + y;
            if (wy < 0 || wy >= height_) continue;
            const int wzc = wz / kChunkSize;
            const int wyc = wy / kChunkSize;
            const int lz = wz % kChunkSize;
            const int ly = wy % kChunkSize;
            for (int x = 0; x < kPaddedSize; ++x) {
                const int wx = baseX + x;
                if (wx < 0 || wx >= width_) continue;
                const int wxc = wx / kChunkSize;
                const uint8_t value = chunkVoxel(wxc + chunksX_ * (wyc + chunksY_ * wzc),
                                                 wx % kChunkSize, ly, lz);
                out[paddedIndex(x, y, z)] = value;
            }
        }
    }
}

VoxelChunk* VoxelVolume::ensureChunk(int cx, int cy, int cz) {
    if (cx < 0 || cy < 0 || cz < 0 || cx >= chunksX_ || cy >= chunksY_ || cz >= chunksZ_) {
        return nullptr;
    }
    const int index = cx + chunksX_ * (cy + chunksY_ * cz);
    auto& slot = chunks_[static_cast<size_t>(index)];
    if (!slot) {
        slot = std::make_unique<VoxelChunk>();
    }
    return slot.get();
}

void VoxelVolume::releaseIfEmpty(int chunkIndex) {
    auto& slot = chunks_[static_cast<size_t>(chunkIndex)];
    if (slot && slot->filled == 0) {
        slot.reset();
    }
}

void VoxelVolume::markNeighborChunksDirty(int lx, int ly, int lz, int cx, int cy, int cz) {
    // Face, edge and corner neighbours sample this chunk's border voxels for AO,
    // so a write on any 0/15 boundary invalidates up to 26 adjacent pages.
    const int dx0 = (lx == 0) ? -1 : 0;
    const int dx1 = (lx == kChunkSize - 1) ? 1 : 0;
    const int dy0 = (ly == 0) ? -1 : 0;
    const int dy1 = (ly == kChunkSize - 1) ? 1 : 0;
    const int dz0 = (lz == 0) ? -1 : 0;
    const int dz1 = (lz == kChunkSize - 1) ? 1 : 0;
    for (int dz = dz0; dz <= dz1; ++dz) {
        for (int dy = dy0; dy <= dy1; ++dy) {
            for (int dx = dx0; dx <= dx1; ++dx) {
                if (dx == 0 && dy == 0 && dz == 0) continue;
                const int nx = cx + dx;
                const int ny = cy + dy;
                const int nz = cz + dz;
                if (nx < 0 || ny < 0 || nz < 0 || nx >= chunksX_ || ny >= chunksY_ || nz >= chunksZ_) {
                    continue;
                }
                markChunkDirty(nx + chunksX_ * (ny + chunksY_ * nz));
            }
        }
    }
}

uint8_t VoxelVolume::voxel(int x, int y, int z) const {
    if (!inBounds(x, y, z)) return kEmptySlot;
    const VoxelChunk* chunk = chunkAt(chunkIndexAt(x, y, z));
    if (!chunk) return kEmptySlot;
    const int lx = x % kChunkSize;
    const int ly = y % kChunkSize;
    const int lz = z % kChunkSize;
    return chunk->voxels[static_cast<size_t>(lx + kChunkSize * (ly + kChunkSize * lz))];
}

bool VoxelVolume::setVoxel(int x, int y, int z, uint8_t slot) {
    if (!inBounds(x, y, z)) return false;
    const int cx = x / kChunkSize;
    const int cy = y / kChunkSize;
    const int cz = z / kChunkSize;
    const int lx = x % kChunkSize;
    const int ly = y % kChunkSize;
    const int lz = z % kChunkSize;

    if (slot == kEmptySlot) {
        const int index = cx + chunksX_ * (cy + chunksY_ * cz);
        VoxelChunk* chunk = chunkAt(index);
        if (!chunk) return false;
        auto& cell = chunk->voxels[static_cast<size_t>(lx + kChunkSize * (ly + kChunkSize * lz))];
        if (cell == kEmptySlot) return false;
        cell = kEmptySlot;
        --chunk->filled;
        --filled_;
        markChunkDirty(index);
        markNeighborChunksDirty(lx, ly, lz, cx, cy, cz);
        releaseIfEmpty(index);
        ++geometryVersion_;
        return true;
    }

    VoxelChunk* chunk = ensureChunk(cx, cy, cz);
    if (!chunk) return false;
    auto& cell = chunk->voxels[static_cast<size_t>(lx + kChunkSize * (ly + kChunkSize * lz))];
    if (cell == slot) return false;
    if (cell == kEmptySlot) {
        ++chunk->filled;
        ++filled_;
    }
    cell = slot;
    markChunkDirty(cx + chunksX_ * (cy + chunksY_ * cz));
    markNeighborChunksDirty(lx, ly, lz, cx, cy, cz);
    ++geometryVersion_;
    return true;
}

int VoxelVolume::allocatedChunkCount() const {
    int count = 0;
    for (const auto& chunk : chunks_) {
        if (chunk) ++count;
    }
    return count;
}

} // namespace bv
