#include "voxel_tools.h"

#include <algorithm>
#include <cmath>
#include <cstdlib>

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

int brushOffsets(int size, bool sphere, int out[][3]) {
    const int clamped = std::clamp(size, kMinBrushSize, kMaxBrushSize);
    const int low = -(clamped / 2);
    const int high = low + clamped - 1;
    const float radius = static_cast<float>(clamped) * 0.5f;
    const float radiusSq = radius * radius;
    int count = 0;
    for (int y = low; y <= high; ++y) {
        for (int z = low; z <= high; ++z) {
            for (int x = low; x <= high; ++x) {
                if (sphere) {
                    const float distanceSq = static_cast<float>(x * x + y * y + z * z);
                    if (distanceSq > radiusSq) continue;
                }
                out[count][0] = x;
                out[count][1] = y;
                out[count][2] = z;
                ++count;
            }
        }
    }
    return count;
}

namespace {

// Writes one voxel plus the mirror planes and the brush footprint around it into
// an already-open undo entry, so a whole tool operation stays a single Undo step.
void stampVoxel(VoxelVolume& volume,
                VoxelUndoStack& undo,
                const VoxelToolOptions& options,
                int x,
                int y,
                int z,
                uint8_t slot,
                bool requireExisting,
                VoxelEditResult& result) {
    int offsets[kMaxBrushCells][3];
    const int brushCount = brushOffsets(options.brushSize, options.brushSphere, offsets);

    for (int b = 0; b < brushCount; ++b) {
        int cell[3] = {x + offsets[b][0], y + offsets[b][1], z + offsets[b][2]};
        if (options.ySliceLock) cell[1] = options.ySliceLevel;

        int mirrors[8][3];
        const int mirrorCount = symmetryCells(options, volume.width(), volume.height(),
                                              volume.depth(), cell[0], cell[1], cell[2], mirrors);
        for (int i = 0; i < mirrorCount; ++i) {
            const int cx = mirrors[i][0];
            const int cy = mirrors[i][1];
            const int cz = mirrors[i][2];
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
    }
}

// Single-voxel variant of the options: Box, Line, Extrude and Flood Fill are
// selections, so a freehand brush radius must not inflate them.
VoxelToolOptions singleVoxel(const VoxelToolOptions& options) {
    VoxelToolOptions single = options;
    single.brushSize = kMinBrushSize;
    single.brushSphere = false;
    return single;
}

} // namespace

VoxelEditResult attachVoxel(VoxelVolume& volume,
                            VoxelUndoStack& undo,
                            const VoxelToolOptions& options,
                            int x,
                            int y,
                            int z) {
    if (options.slot == kEmptySlot) return VoxelEditResult{};
    VoxelEditResult result;
    undo.beginEntry();
    stampVoxel(volume, undo, options, x, y, z, options.slot, false, result);
    undo.commitEntry();
    return result;
}

VoxelEditResult carveVoxel(VoxelVolume& volume,
                           VoxelUndoStack& undo,
                           const VoxelToolOptions& options,
                           int x,
                           int y,
                           int z) {
    VoxelEditResult result;
    undo.beginEntry();
    stampVoxel(volume, undo, options, x, y, z, kEmptySlot, false, result);
    undo.commitEntry();
    return result;
}

VoxelEditResult paintVoxel(VoxelVolume& volume,
                           VoxelUndoStack& undo,
                           const VoxelToolOptions& options,
                           int x,
                           int y,
                           int z) {
    if (options.slot == kEmptySlot) return VoxelEditResult{};
    VoxelEditResult result;
    undo.beginEntry();
    stampVoxel(volume, undo, options, x, y, z, options.slot, true, result);
    undo.commitEntry();
    return result;
}

int eyedropperSlot(const VoxelVolume& volume, int x, int y, int z) {
    if (!volume.inBounds(x, y, z)) return -1;
    const uint8_t value = volume.voxel(x, y, z);
    return value == kEmptySlot ? -1 : static_cast<int>(value);
}

VoxelEditResult boxVoxel(VoxelVolume& volume,
                         VoxelUndoStack& undo,
                         const VoxelToolOptions& options,
                         int x0,
                         int y0,
                         int z0,
                         int x1,
                         int y1,
                         int z1) {
    VoxelEditResult result;
    if (options.slot == kEmptySlot) return result;

    const int minX = std::min(x0, x1);
    const int maxX = std::max(x0, x1);
    const int minY = std::min(y0, y1);
    const int maxY = std::max(y0, y1);
    const int minZ = std::min(z0, z1);
    const int maxZ = std::max(z0, z1);
    const bool hollow = options.boxHollow;
    const VoxelToolOptions single = singleVoxel(options);

    undo.beginEntry();
    for (int y = minY; y <= maxY; ++y) {
        for (int z = minZ; z <= maxZ; ++z) {
            for (int x = minX; x <= maxX; ++x) {
                // Hollow keeps only the six boundary walls of the selection.
                if (hollow && x != minX && x != maxX && y != minY && y != maxY && z != minZ &&
                    z != maxZ) {
                    continue;
                }
                stampVoxel(volume, undo, single, x, y, z, options.slot, false, result);
            }
        }
    }
    undo.commitEntry();
    return result;
}

VoxelEditResult lineVoxel(VoxelVolume& volume,
                          VoxelUndoStack& undo,
                          const VoxelToolOptions& options,
                          int x0,
                          int y0,
                          int z0,
                          int x1,
                          int y1,
                          int z1) {
    VoxelEditResult result;
    if (options.slot == kEmptySlot) return result;

    const int dx = x1 - x0;
    const int dy = y1 - y0;
    const int dz = z1 - z0;
    // Integer Bresenham driven by the longest axis. Integer accumulators (rather
    // than a float lerp) keep the line identical to VoxelGeometry.lineCells on
    // the Kotlin side, which draws the live ghost.
    const int steps = std::max({std::abs(dx), std::abs(dy), std::abs(dz)});
    const int adx = std::abs(dx);
    const int ady = std::abs(dy);
    const int adz = std::abs(dz);
    const int sx = (dx > 0) - (dx < 0);
    const int sy = (dy > 0) - (dy < 0);
    const int sz = (dz > 0) - (dz < 0);
    const VoxelToolOptions single = singleVoxel(options);

    undo.beginEntry();
    if (steps == 0) {
        stampVoxel(volume, undo, single, x0, y0, z0, options.slot, false, result);
    } else {
        int x = x0;
        int y = y0;
        int z = z0;
        int ex = 0;
        int ey = 0;
        int ez = 0;
        for (int i = 0; i <= steps; ++i) {
            stampVoxel(volume, undo, single, x, y, z, options.slot, false, result);
            ex += adx;
            ey += ady;
            ez += adz;
            if (ex >= steps) {
                ex -= steps;
                x += sx;
            }
            if (ey >= steps) {
                ey -= steps;
                y += sy;
            }
            if (ez >= steps) {
                ez -= steps;
                z += sz;
            }
        }
    }
    undo.commitEntry();
    return result;
}

VoxelEditResult extrudeFaceVoxel(VoxelVolume& volume,
                                 VoxelUndoStack& undo,
                                 const VoxelToolOptions& options,
                                 int x,
                                 int y,
                                 int z) {
    VoxelEditResult result;
    if (options.slot == kEmptySlot) return result;
    if (!volume.inBounds(x, y, z)) return result;
    const uint8_t source = volume.voxel(x, y, z);
    if (source == kEmptySlot) return result;

    int normal[3] = {options.normalX, options.normalY, options.normalZ};
    int axis = 2;
    if (normal[0] != 0) {
        axis = 0;
    } else if (normal[1] != 0) {
        axis = 1;
    }
    if (normal[axis] == 0) {
        // A face normal is mandatory. Falling back to +Y beats extruding into an
        // arbitrary plane when a caller passes a zeroed direction.
        normal[0] = 0;
        normal[1] = 1;
        normal[2] = 0;
        axis = 1;
    }
    const int step = normal[axis] > 0 ? 1 : -1;
    normal[axis] = step;

    // The flood runs on the face plane, i.e. the two axes the normal does not touch.
    const int planeA = (axis + 1) % 3;
    const int planeB = (axis + 2) % 3;
    const int dims[3] = {volume.width(), volume.height(), volume.depth()};
    const int64_t planeSize = static_cast<int64_t>(dims[planeA]) * dims[planeB];
    std::vector<uint8_t> visited(static_cast<size_t>(planeSize), 0);

    // `visited` is indexed by the two in-plane coordinates only, so two voxels
    // stacked along the normal can never alias each other in the flood.
    auto planeKey = [planeA, planeB, dims](const int cell[3]) {
        return static_cast<int64_t>(cell[planeA]) * dims[planeB] + cell[planeB];
    };

    std::vector<int64_t> region;
    region.push_back(volume.flatIndex(x, y, z));
    const int seed[3] = {x, y, z};
    visited[static_cast<size_t>(planeKey(seed))] = 1;

    const VoxelToolOptions single = singleVoxel(options);
    undo.beginEntry();
    for (size_t head = 0; head < region.size(); ++head) {
        int cell[3];
        if (!volume.fromFlatIndex(region[head], cell[0], cell[1], cell[2])) continue;

        int target[3] = {cell[0], cell[1], cell[2]};
        target[axis] += step;
        stampVoxel(volume, undo, single, target[0], target[1], target[2], options.slot, false,
                   result);

        for (int variant = 0; variant < 2; ++variant) {
            const int planeAxis = variant == 0 ? planeA : planeB;
            for (int sign = -1; sign <= 1; sign += 2) {
                int next[3] = {cell[0], cell[1], cell[2]};
                next[planeAxis] += sign;
                if (!volume.inBounds(next[0], next[1], next[2])) continue;
                if (volume.voxel(next[0], next[1], next[2]) != source) continue;
                const int64_t key = planeKey(next);
                if (visited[static_cast<size_t>(key)] != 0) continue;
                visited[static_cast<size_t>(key)] = 1;
                region.push_back(volume.flatIndex(next[0], next[1], next[2]));
            }
        }
    }
    undo.commitEntry();
    return result;
}

VoxelEditResult floodFillVoxel(VoxelVolume& volume,
                               VoxelUndoStack& undo,
                               const VoxelToolOptions& options,
                               int x,
                               int y,
                               int z) {
    VoxelEditResult result;
    if (options.slot == kEmptySlot) return result;
    if (options.ySliceLock) y = options.ySliceLevel;
    if (!volume.inBounds(x, y, z)) return result;

    const uint8_t from = volume.voxel(x, y, z);
    if (from == options.slot) return result;

    const int64_t total =
        static_cast<int64_t>(volume.width()) * volume.height() * volume.depth();
    std::vector<uint8_t> visited(static_cast<size_t>(total), 0);
    std::vector<int64_t> region;
    const int64_t seedIndex = volume.flatIndex(x, y, z);
    region.push_back(seedIndex);
    visited[static_cast<size_t>(seedIndex)] = 1;

    // Six-connected growth; a Y-Slice lock confines the flood to that layer.
    constexpr int kNeighbors[6][3] = {{1, 0, 0},  {-1, 0, 0}, {0, 1, 0},
                                      {0, -1, 0}, {0, 0, 1},  {0, 0, -1}};
    for (size_t head = 0; head < region.size(); ++head) {
        int cell[3];
        if (!volume.fromFlatIndex(region[head], cell[0], cell[1], cell[2])) continue;
        for (const auto& offset : kNeighbors) {
            const int nx = cell[0] + offset[0];
            const int ny = cell[1] + offset[1];
            const int nz = cell[2] + offset[2];
            if (options.ySliceLock && ny != y) continue;
            if (!volume.inBounds(nx, ny, nz)) continue;
            if (volume.voxel(nx, ny, nz) != from) continue;
            const int64_t index = volume.flatIndex(nx, ny, nz);
            if (visited[static_cast<size_t>(index)] != 0) continue;
            visited[static_cast<size_t>(index)] = 1;
            region.push_back(index);
        }
    }

    const VoxelToolOptions single = singleVoxel(options);
    undo.beginEntry();
    for (const int64_t index : region) {
        int cell[3];
        if (!volume.fromFlatIndex(index, cell[0], cell[1], cell[2])) continue;
        stampVoxel(volume, undo, single, cell[0], cell[1], cell[2], options.slot, false, result);
    }
    undo.commitEntry();
    return result;
}

VoxelEditResult extrudeSprite2D(VoxelVolume& volume,
                                VoxelUndoStack& undo,
                                VoxelPalette& palette,
                                const VoxelToolOptions& options,
                                const uint32_t* pixels,
                                int srcWidth,
                                int srcHeight,
                                int frameCount,
                                int axis,
                                int mode,
                                int depth,
                                int sliceThickness) {
    VoxelEditResult result;
    if (pixels == nullptr || srcWidth <= 0 || srcHeight <= 0 || frameCount <= 0) return result;

    const bool stacked = mode == 1;
    const int runLength = std::clamp(depth, kMinSpriteDepth, kMaxSpriteDepth);
    const int thickness =
        std::clamp(sliceThickness, kMinSpriteSliceThickness, kMaxSpriteSliceThickness);
    const int slices = stacked ? frameCount : runLength;
    const int step = stacked ? thickness : 1;
    // Axis 1 lays the sprite flat and grows up in Y; anything else stands it up
    // along Z so it reads as a cardboard cut-out resting on the ground plane.
    const bool upright = axis != 1;

    const int offsetX = std::max(0, (volume.width() - srcWidth) / 2);
    const int offsetVertical = std::max(0, (volume.depth() - srcHeight) / 2);
    const VoxelToolOptions single = singleVoxel(options);
    // One palette lookup per distinct colour instead of one per pixel.
    std::unordered_map<uint32_t, uint8_t> quantized;

    undo.beginEntry();
    for (int slice = 0; slice < slices; ++slice) {
        const int frame = stacked ? slice : 0;
        if (frame < 0 || frame >= frameCount) continue;
        const uint32_t* framePixels =
            pixels + static_cast<size_t>(frame) * static_cast<size_t>(srcWidth) * srcHeight;
        for (int sy = 0; sy < srcHeight; ++sy) {
            for (int sx = 0; sx < srcWidth; ++sx) {
                const uint32_t rgba = framePixels[static_cast<size_t>(sy) * srcWidth + sx];
                if (paletteA(rgba) == 0) continue;
                uint8_t slot = kEmptySlot;
                const auto cached = quantized.find(rgba);
                if (cached != quantized.end()) {
                    slot = cached->second;
                } else {
                    slot = static_cast<uint8_t>(palette.ensureSlotForRgba(rgba));
                    quantized[rgba] = slot;
                }
                if (slot == kEmptySlot) continue;

                int cell[3];
                if (upright) {
                    cell[0] = offsetX + sx;
                    cell[1] = srcHeight - 1 - sy;
                    cell[2] = offsetVertical + slice * step;
                } else {
                    cell[0] = offsetX + sx;
                    cell[1] = slice * step;
                    cell[2] = offsetVertical + sy;
                }
                stampVoxel(volume, undo, single, cell[0], cell[1], cell[2], slot, false, result);
            }
        }
    }
    undo.commitEntry();
    return result;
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
