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
    BOX = 4,
    LINE = 5,
    EXTRUDE_FACE = 6,
    FLOOD_FILL = 7,
};

enum class BrushShape : int {
    CUBE = 0,
    SPHERE = 1,
};

inline constexpr int kMinBrushSize = 1;
inline constexpr int kMaxBrushSize = 5;
inline constexpr int kMaxBrushCells = kMaxBrushSize * kMaxBrushSize * kMaxBrushSize;

// 2D -> 3D import bounds. Depth is the extrude run; slice thickness is how many
// voxels each stacked 2D frame occupies.
inline constexpr int kMinSpriteDepth = 1;
inline constexpr int kMaxSpriteDepth = 16;
inline constexpr int kMinSpriteSliceThickness = 1;
inline constexpr int kMaxSpriteSliceThickness = 4;

struct VoxelToolOptions {
    uint8_t slot = 1;
    bool symmetryX = false;
    bool symmetryY = false;
    bool symmetryZ = false;
    // Restricts every edit to the active Y-Slice layer.
    bool ySliceLock = false;
    int ySliceLevel = 0;
    // Brush footprint centred on the target cell, used by the freehand tools.
    int brushSize = kMinBrushSize;
    bool brushSphere = false;
    // Filled or one-voxel shell for BOX.
    bool boxHollow = false;
    // Face direction EXTRUDE_FACE grows along.
    int normalX = 0;
    int normalY = 1;
    int normalZ = 0;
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

// Brush footprint offsets relative to the target cell: `size` drives a cube or
// sphere of side `size` clamped to kMinBrushSize..kMaxBrushSize. Writes up to
// kMaxBrushCells triples into `out` and returns how many were produced.
int brushOffsets(int size, bool sphere, int out[][3]);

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

// Inclusive two-corner box: filled or one-voxel hollow shell (`options.boxHollow`).
// The brush radius is ignored; Box is a single committed selection, not a stamp.
VoxelEditResult boxVoxel(VoxelVolume& volume,
                         VoxelUndoStack& undo,
                         const VoxelToolOptions& options,
                         int x0,
                         int y0,
                         int z0,
                         int x1,
                         int y1,
                         int z1);

// 3D Bresenham/DDA run between the two anchors, one voxel thick.
VoxelEditResult lineVoxel(VoxelVolume& volume,
                          VoxelUndoStack& undo,
                          const VoxelToolOptions& options,
                          int x0,
                          int y0,
                          int z0,
                          int x1,
                          int y1,
                          int z1);

// Coplanar 4-connected flood of every voxel matching the hit cell on the face
// plane, then one new layer along `options.normal*`.
VoxelEditResult extrudeFaceVoxel(VoxelVolume& volume,
                                 VoxelUndoStack& undo,
                                 const VoxelToolOptions& options,
                                 int x,
                                 int y,
                                 int z);

// 3D 6-connected region replace: every voxel connected to the seed that shares
// its palette slot becomes `options.slot`.
VoxelEditResult floodFillVoxel(VoxelVolume& volume,
                               VoxelUndoStack& undo,
                               const VoxelToolOptions& options,
                               int x,
                               int y,
                               int z);

// Stamps a Bitnib 2D sprite into the volume as voxels.
//
// `pixels` holds `frameCount` frames of `srcWidth * srcHeight` RGBA values using
// the same 0xAABBGGRR packing as the palette and the sprite engine. `axis` is
// 1 = Y (flat relief on y = 0) or 2 = Z (standing upright on y = 0). `mode` is
// 0 = extrude frame 0 by `depth` voxels, 1 = every frame becomes a
// `sliceThickness`-deep slice. Opaque pixels are quantized into the palette so a
// sprite with more colours than the strip can hold still imports losslessly.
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
                                int sliceThickness);

// Resizes to an empty volume and drops the undo history, which is bound to the
// old flat indices.
void newVolume(VoxelVolume& volume, VoxelUndoStack& undo, int width, int height, int depth);
void clearVolume(VoxelVolume& volume, VoxelUndoStack& undo);

// Bitnib mascot on a stepped pedestal plus a metal, glass, water and emissive
// accent, so a fresh 3D scene has something to orbit on first launch.
void seedStarterObject(VoxelVolume& volume);

} // namespace bv
