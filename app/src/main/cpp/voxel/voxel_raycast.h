#pragma once

#include "voxel_volume.h"

namespace bv {

struct VoxelRayHit {
    bool hit = false;
    // True when the ray missed every voxel and landed on the active Y-Slice plane.
    bool isGroundPlane = false;
    int voxelX = -1;
    int voxelY = -1;
    int voxelZ = -1;
    int normalX = 0;
    int normalY = 0;
    int normalZ = 0;
    int placeX = 0;
    int placeY = 0;
    int placeZ = 0;
    float distance = 0.0f;
};

// Amanatides-Woo 3D DDA. `place` is already offset along the hit normal so the
// callers can attach without re-deriving the empty neighbour cell. When no voxel
// is hit and `ySliceEnabled` is set, the ray is intersected against the world
// plane y = ySliceLevel so users can still sculpt on empty space.
VoxelRayHit raycastVoxels(const VoxelVolume& volume,
                          float originX,
                          float originY,
                          float originZ,
                          float dirX,
                          float dirY,
                          float dirZ,
                          float maxDistance = 512.0f,
                          bool ySliceEnabled = true,
                          int ySliceLevel = 0);

// Ray versus the slice plane, clamped to the volume footprint. On a plane hit
// `place` equals `voxel`, because the slice is a layer to sculpt into rather
// than a surface to build on.
VoxelRayHit raycastYSlicePlane(const VoxelVolume& volume,
                               float originX,
                               float originY,
                               float originZ,
                               float dirX,
                               float dirY,
                               float dirZ,
                               int ySliceLevel,
                               float maxDistance = 512.0f);

} // namespace bv
