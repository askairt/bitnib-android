#include "voxel_tools.h"

#include <algorithm>

namespace bv {

void VoxelUndoStack::clear() {
    undoStack_.clear();
    redoStack_.clear();
    pending_ = Entry{};
    pendingIndex_.clear();
    recording_ = false;
    totalBytes_ = 0;
}

void VoxelUndoStack::beginEntry() {
    pending_ = Entry{};
    pendingIndex_.clear();
    recording_ = true;
}

void VoxelUndoStack::record(int64_t index, uint8_t oldValue, uint8_t newValue) {
    if (!recording_ || index < 0) return;
    const auto existing = pendingIndex_.find(index);
    if (existing != pendingIndex_.end()) {
        pending_.deltas[existing->second].newValue = newValue;
        return;
    }
    pendingIndex_[index] = pending_.deltas.size();
    pending_.deltas.push_back(VoxelDelta{index, oldValue, newValue});
}

bool VoxelUndoStack::commitEntry() {
    if (!recording_) return false;
    recording_ = false;
    pendingIndex_.clear();
    pending_.deltas.erase(
        std::remove_if(pending_.deltas.begin(), pending_.deltas.end(),
                       [](const VoxelDelta& delta) { return delta.oldValue == delta.newValue; }),
        pending_.deltas.end());
    pending_.bytes = pending_.deltas.size() * sizeof(VoxelDelta);
    if (pending_.deltas.empty()) {
        pending_ = Entry{};
        return false;
    }
    redoStack_.clear();
    undoStack_.push_back(std::move(pending_));
    pending_ = Entry{};
    recountBytes();
    trimToBudget();
    return true;
}

void VoxelUndoStack::abortEntry() {
    pending_ = Entry{};
    pendingIndex_.clear();
    recording_ = false;
}

void VoxelUndoStack::recountBytes() {
    totalBytes_ = 0;
    for (const Entry& entry : undoStack_) totalBytes_ += entry.bytes;
    for (const Entry& entry : redoStack_) totalBytes_ += entry.bytes;
}

void VoxelUndoStack::trimToBudget() {
    while (!undoStack_.empty() &&
           (totalBytes_ > kMaxVoxelUndoBytes || undoStack_.size() > kMaxVoxelUndoEntries)) {
        totalBytes_ -= undoStack_.front().bytes;
        undoStack_.pop_front();
    }
    while (!redoStack_.empty() &&
           (totalBytes_ > kMaxVoxelUndoBytes || redoStack_.size() > kMaxVoxelUndoEntries)) {
        totalBytes_ -= redoStack_.front().bytes;
        redoStack_.pop_front();
    }
}

bool VoxelUndoStack::undo(VoxelVolume& volume) {
    if (undoStack_.empty()) return false;
    Entry entry = std::move(undoStack_.back());
    undoStack_.pop_back();
    for (auto it = entry.deltas.rbegin(); it != entry.deltas.rend(); ++it) {
        int x = 0, y = 0, z = 0;
        if (volume.fromFlatIndex(it->index, x, y, z)) {
            volume.setVoxel(x, y, z, it->oldValue);
        }
    }
    redoStack_.push_back(std::move(entry));
    recountBytes();
    trimToBudget();
    return true;
}

bool VoxelUndoStack::redo(VoxelVolume& volume) {
    if (redoStack_.empty()) return false;
    Entry entry = std::move(redoStack_.back());
    redoStack_.pop_back();
    for (const VoxelDelta& delta : entry.deltas) {
        int x = 0, y = 0, z = 0;
        if (volume.fromFlatIndex(delta.index, x, y, z)) {
            volume.setVoxel(x, y, z, delta.newValue);
        }
    }
    undoStack_.push_back(std::move(entry));
    recountBytes();
    trimToBudget();
    return true;
}

int symmetryCells(const VoxelToolOptions& options,
                  int width,
                  int height,
                  int depth,
                  int x,
                  int y,
                  int z,
                  int out[8][3]) {
    const int mirrorX = width - 1 - x;
    const int mirrorY = height - 1 - y;
    const int mirrorZ = depth - 1 - z;
    const int xs[2] = {x, mirrorX};
    const int ys[2] = {y, mirrorY};
    const int zs[2] = {z, mirrorZ};
    const int nx = options.symmetryX ? 2 : 1;
    const int ny = options.symmetryY ? 2 : 1;
    const int nz = options.symmetryZ ? 2 : 1;

    int count = 0;
    for (int i = 0; i < nx; ++i) {
        for (int j = 0; j < ny; ++j) {
            for (int k = 0; k < nz; ++k) {
                const int cell[3] = {xs[i], ys[j], zs[k]};
                bool duplicate = false;
                for (int e = 0; e < count; ++e) {
                    if (out[e][0] == cell[0] && out[e][1] == cell[1] && out[e][2] == cell[2]) {
                        duplicate = true;
                        break;
                    }
                }
                if (duplicate) continue;
                out[count][0] = cell[0];
                out[count][1] = cell[1];
                out[count][2] = cell[2];
                ++count;
            }
        }
    }
    return count;
}

namespace {

VoxelEditResult writeCells(VoxelVolume& volume,
                           VoxelUndoStack& undo,
                           const VoxelToolOptions& options,
                           int x,
                           int y,
                           int z,
                           uint8_t slot,
                           bool requireExisting) {
    VoxelEditResult result;
    if (options.ySliceLock) y = options.ySliceLevel;

    int cells[8][3];
    const int count =
        symmetryCells(options, volume.width(), volume.height(), volume.depth(), x, y, z, cells);

    undo.beginEntry();
    for (int i = 0; i < count; ++i) {
        const int cx = cells[i][0];
        const int cy = cells[i][1];
        const int cz = cells[i][2];
        if (!volume.inBounds(cx, cy, cz)) continue;
        ++result.considered;
        const uint8_t oldValue = volume.voxel(cx, cy, cz);
        if (requireExisting && oldValue == kEmptySlot) continue;
        if (oldValue == slot) continue;
        const int64_t index = volume.flatIndex(cx, cy, cz);
        if (volume.setVoxel(cx, cy, cz, slot)) {
            undo.record(index, oldValue, slot);
            ++result.changed;
        }
    }
    undo.commitEntry();
    return result;
}

} // namespace

VoxelEditResult attachVoxel(VoxelVolume& volume,
                            VoxelUndoStack& undo,
                            const VoxelToolOptions& options,
                            int x,
                            int y,
                            int z) {
    if (options.slot == kEmptySlot) return VoxelEditResult{};
    return writeCells(volume, undo, options, x, y, z, options.slot, false);
}

VoxelEditResult carveVoxel(VoxelVolume& volume,
                           VoxelUndoStack& undo,
                           const VoxelToolOptions& options,
                           int x,
                           int y,
                           int z) {
    return writeCells(volume, undo, options, x, y, z, kEmptySlot, false);
}

VoxelEditResult paintVoxel(VoxelVolume& volume,
                           VoxelUndoStack& undo,
                           const VoxelToolOptions& options,
                           int x,
                           int y,
                           int z) {
    if (options.slot == kEmptySlot) return VoxelEditResult{};
    return writeCells(volume, undo, options, x, y, z, options.slot, true);
}

int eyedropperSlot(const VoxelVolume& volume, int x, int y, int z) {
    if (!volume.inBounds(x, y, z)) return -1;
    const uint8_t value = volume.voxel(x, y, z);
    return value == kEmptySlot ? -1 : static_cast<int>(value);
}

void newVolume(VoxelVolume& volume, VoxelUndoStack& undo, int width, int height, int depth) {
    volume.reset(width, height, depth);
    volume.clearAll();
    undo.clear();
}

void clearVolume(VoxelVolume& volume, VoxelUndoStack& undo) {
    volume.clearAll();
    undo.clear();
}

void seedStarterObject(VoxelVolume& volume) {
    // Pedestal greys, Bitnib orange body, plus one metal, glass, water and
    // emissive accent so every material path shows up on first launch.
    constexpr uint8_t kPedestalDeep = 60;
    constexpr uint8_t kPedestalMid = 61;
    constexpr uint8_t kPedestalTop = 62;
    constexpr uint8_t kMetal = 73;
    constexpr uint8_t kGlass = 77;
    constexpr uint8_t kWater = 81;
    constexpr uint8_t kGlow = 84;
    constexpr uint8_t kDark = 58;
    constexpr uint8_t kBodyDark = 4;
    constexpr uint8_t kBody = 6;
    constexpr uint8_t kBodyLight = 7;
    constexpr uint8_t kBelly = 8;

    const int w = volume.width();
    const int h = volume.height();
    const int d = volume.depth();
    if (w < 16 || h < 16 || d < 16) return;

    const int centerX = w / 2;
    const int centerZ = d / 2;

    auto fillBox = [&](int x0, int x1, int y0, int y1, int z0, int z1, uint8_t slot) {
        for (int y = y0; y <= y1; ++y) {
            for (int z = z0; z <= z1; ++z) {
                for (int x = x0; x <= x1; ++x) {
                    volume.setVoxel(x, y, z, slot);
                }
            }
        }
    };

    // Stepped pedestal.
    fillBox(centerX - 8, centerX + 7, 0, 0, centerZ - 8, centerZ + 7, kPedestalDeep);
    fillBox(centerX - 7, centerX + 6, 1, 1, centerZ - 7, centerZ + 6, kPedestalMid);
    fillBox(centerX - 5, centerX + 4, 2, 2, centerZ - 5, centerZ + 4, kPedestalTop);
    // Metal corner studs on the top step.
    const int studX[2] = {centerX - 5, centerX + 4};
    const int studZ[2] = {centerZ - 5, centerZ + 4};
    for (int i = 0; i < 2; ++i) {
        for (int j = 0; j < 2; ++j) {
            volume.setVoxel(studX[i], 2, studZ[j], kMetal);
        }
    }

    const int bodyMinX = centerX - 4;
    const int bodyMaxX = centerX + 3;
    const int bodyMinZ = centerZ - 4;
    const int bodyMaxZ = centerZ + 3;
    const int bodyMinY = 3;
    const int bodyMaxY = 13;

    for (int y = bodyMinY; y <= bodyMaxY; ++y) {
        for (int z = bodyMinZ; z <= bodyMaxZ; ++z) {
            for (int x = bodyMinX; x <= bodyMaxX; ++x) {
                const bool cornerX = (x == bodyMinX || x == bodyMaxX);
                const bool cornerZ = (z == bodyMinZ || z == bodyMaxZ);
                // Clip the four vertical edges to round the silhouette.
                if (cornerX && cornerZ) continue;
                uint8_t slot = kBody;
                if (y <= bodyMinY + 2) {
                    slot = kBodyDark;
                } else if (y >= bodyMaxY - 2) {
                    slot = kBodyLight;
                }
                volume.setVoxel(x, y, z, slot);
            }
        }
    }

    // Visor and chest patch both live on the +Z face, which is the side the
    // Iso camera preset looks at.
    for (int y = 7; y <= 10; ++y) {
        for (int x = centerX - 2; x <= centerX + 1; ++x) {
            volume.setVoxel(x, y, bodyMaxZ, kGlass);
            volume.setVoxel(x, y, bodyMaxZ - 1, kDark);
        }
    }
    for (int y = 4; y <= 6; ++y) {
        for (int x = centerX - 2; x <= centerX + 1; ++x) {
            volume.setVoxel(x, y, bodyMaxZ, kBelly);
        }
    }

    // Antenna with an emissive tip.
    fillBox(centerX - 1, centerX, 14, 14, centerZ - 1, centerZ, kDark);
    fillBox(centerX - 1, centerX, 15, 15, centerZ - 1, centerZ, kGlow);

    // Small water pool beside the pedestal, one voxel deep.
    const int poolX = std::min(centerX + 9, w - 4);
    const int poolZ = std::min(centerZ + 9, d - 4);
    if (poolX >= 0 && poolZ >= 0) {
        fillBox(poolX, poolX + 3, 0, 0, poolZ, poolZ + 3, kWater);
    }

    volume.markAllChunksDirty();
}

} // namespace bv
