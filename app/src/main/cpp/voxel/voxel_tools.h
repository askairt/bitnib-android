#pragma once

#include <array>
#include <cstdint>
#include <deque>
#include <unordered_map>
#include <vector>

#include "voxel_palette.h"
#include "voxel_volume.h"

namespace bv {

enum class VoxelToolKind : int {
    ATTACH = 0,
    CARVE = 1,
    PAINT = 2,
    EYEDROPPER = 3,
};

struct VoxelToolOptions {
    uint8_t slot = 1;
    bool symmetryX = false;
    bool symmetryY = false;
    bool symmetryZ = false;
    // Restricts every edit to the active Y-Slice layer.
    bool ySliceLock = false;
    int ySliceLevel = 0;
};

// A single voxel change, addressable by flat index so undo survives as long as
// the volume dimensions do. Creating or resizing a volume clears the stack.
struct VoxelDelta {
    int64_t index = -1;
    uint8_t oldValue = 0;
    uint8_t newValue = 0;
};

class VoxelUndoStack {
public:
    static constexpr size_t kMaxVoxelUndoBytes = 64u * 1024u * 1024u;
    static constexpr size_t kMaxVoxelUndoEntries = 256;

    void clear();
    void beginEntry();
    void record(int64_t index, uint8_t oldValue, uint8_t newValue);
    bool commitEntry();
    void abortEntry();

    bool undo(VoxelVolume& volume);
    bool redo(VoxelVolume& volume);
    bool canUndo() const { return !undoStack_.empty(); }
    bool canRedo() const { return !redoStack_.empty(); }

    size_t byteSize() const { return totalBytes_; }
    size_t entryCount() const { return undoStack_.size(); }

private:
    struct Entry {
        std::vector<VoxelDelta> deltas;
        size_t bytes = 0;
    };

    void recountBytes();
    void trimToBudget();

    std::deque<Entry> undoStack_;
    std::deque<Entry> redoStack_;
    Entry pending_;
    std::unordered_map<int64_t, size_t> pendingIndex_;
    bool recording_ = false;
    size_t totalBytes_ = 0;
};

// Mirrored cell positions for the enabled symmetry axes, de-duplicated when a
// mirror lands back on the source cell. Returns 1..8 entries.
int symmetryCells(const VoxelToolOptions& options,
                  int width,
                  int height,
                  int depth,
                  int x,
                  int y,
                  int z,
                  int out[8][3]);

struct VoxelEditResult {
    int changed = 0;
    int considered = 0;
};

VoxelEditResult attachVoxel(VoxelVolume& volume,
                            VoxelUndoStack& undo,
                            const VoxelToolOptions& options,
                            int x,
                            int y,
                            int z);

VoxelEditResult carveVoxel(VoxelVolume& volume,
                           VoxelUndoStack& undo,
                           const VoxelToolOptions& options,
                           int x,
                           int y,
                           int z);

// Recolours existing voxels only; air stays air so painting never adds geometry.
VoxelEditResult paintVoxel(VoxelVolume& volume,
                           VoxelUndoStack& undo,
                           const VoxelToolOptions& options,
                           int x,
                           int y,
                           int z);

// Palette slot under the cursor, or -1 when the cell is empty or out of bounds.
int eyedropperSlot(const VoxelVolume& volume, int x, int y, int z);

// Resizes to an empty volume and drops the undo history, which is bound to the
// old flat indices.
void newVolume(VoxelVolume& volume, VoxelUndoStack& undo, int width, int height, int depth);
void clearVolume(VoxelVolume& volume, VoxelUndoStack& undo);

// Bitnib mascot on a stepped pedestal plus a metal, glass, water and emissive
// accent, so a fresh 3D scene has something to orbit on first launch.
void seedStarterObject(VoxelVolume& volume);

} // namespace bv
