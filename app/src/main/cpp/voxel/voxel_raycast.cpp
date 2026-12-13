#include "voxel_raycast.h"

#include <algorithm>
#include <cmath>
#include <limits>

namespace bv {
namespace {

constexpr float kInfinity = std::numeric_limits<float>::max();
constexpr float kAxisEpsilon = 1e-8f;
constexpr float kAdvanceEpsilon = 1e-4f;

int dominantAxis(float x, float y, float z) {
    const float ax = std::fabs(x);
    const float ay = std::fabs(y);
    const float az = std::fabs(z);
    if (ax >= ay && ax >= az) return 0;
    return (ay >= az) ? 1 : 2;
}

} // namespace

VoxelRayHit raycastYSlicePlane(const VoxelVolume& volume,
                               float originX,
                               float originY,
                               float originZ,
                               float dirX,
                               float dirY,
                               float dirZ,
                               int ySliceLevel,
                               float maxDistance) {
    VoxelRayHit result;
    if (std::fabs(dirY) < kAxisEpsilon) return result;
    const int sliceY = ySliceLevel;
    if (sliceY < 0 || sliceY >= volume.height()) return result;

    const float t = (static_cast<float>(sliceY) - originY) / dirY;
    if (t <= 0.0f || t > maxDistance) return result;

    const float hitX = originX + dirX * t;
    const float hitZ = originZ + dirZ * t;
    // Right after Clear the volume is empty, so this plane is the only target
    // left. A ray aimed at the ground grid can cross it just outside the
    // footprint (the Iso framing lands the screen centre a fraction of a voxel
    // past the corner), and throwing that hit away made the very next tap do
    // nothing. Snap into the footprint instead, but only for rays that point at
    // the volume in the first place: a ray crossing more than one volume width
    // away is a genuine miss.
    if (hitX < -static_cast<float>(volume.width()) ||
        hitX > static_cast<float>(volume.width()) * 2.0f ||
        hitZ < -static_cast<float>(volume.depth()) ||
        hitZ > static_cast<float>(volume.depth()) * 2.0f) {
        return result;
    }
    const int cellX = std::clamp(static_cast<int>(std::floor(hitX)), 0, volume.width() - 1);
    const int cellZ = std::clamp(static_cast<int>(std::floor(hitZ)), 0, volume.depth() - 1);

    result.hit = true;
    result.isGroundPlane = true;
    result.voxelX = cellX;
    result.voxelY = sliceY;
    result.voxelZ = cellZ;
    result.normalX = 0;
    result.normalY = 1;
    result.normalZ = 0;
    result.placeX = cellX;
    result.placeY = sliceY;
    result.placeZ = cellZ;
    result.distance = t;
    return result;
}

VoxelRayHit raycastVoxels(const VoxelVolume& volume,
                          float originX,
                          float originY,
                          float originZ,
                          float dirX,
                          float dirY,
                          float dirZ,
                          float maxDistance,
                          bool ySliceEnabled,
                          int ySliceLevel) {
    VoxelRayHit miss;
    const float length = std::sqrt(dirX * dirX + dirY * dirY + dirZ * dirZ);
    if (length < kAxisEpsilon) {
        return ySliceEnabled ? raycastYSlicePlane(volume, originX, originY, originZ, dirX, dirY,
                                                  dirZ, ySliceLevel, maxDistance)
                             : miss;
    }

    const float o[3] = {originX, originY, originZ};
    const float d[3] = {dirX / length, dirY / length, dirZ / length};
    const int dim[3] = {volume.width(), volume.height(), volume.depth()};

    auto planeFallback = [&]() {
        return ySliceEnabled ? raycastYSlicePlane(volume, originX, originY, originZ, d[0], d[1],
                                                  d[2], ySliceLevel, maxDistance)
                             : miss;
    };

    // Camera inside geometry: report the voxel the cursor is buried in rather
    // than stepping out through the interior.
    if (volume.inBounds(static_cast<int>(std::floor(o[0])), static_cast<int>(std::floor(o[1])),
                        static_cast<int>(std::floor(o[2])))) {
        const int sx = static_cast<int>(std::floor(o[0]));
        const int sy = static_cast<int>(std::floor(o[1]));
        const int sz = static_cast<int>(std::floor(o[2]));
        if (volume.voxel(sx, sy, sz) != 0) {
            VoxelRayHit result;
            result.hit = true;
            result.voxelX = sx;
            result.voxelY = sy;
            result.voxelZ = sz;
            const int axis = dominantAxis(d[0], d[1], d[2]);
            const int sign = (d[axis] > 0.0f) ? -1 : 1;
            int normal[3] = {0, 0, 0};
            normal[axis] = sign;
            result.normalX = normal[0];
            result.normalY = normal[1];
            result.normalZ = normal[2];
            result.placeX = sx + normal[0];
            result.placeY = sy + normal[1];
            result.placeZ = sz + normal[2];
            result.distance = 0.0f;
            return result;
        }
    }

    float tEnter = 0.0f;
    float tExit = maxDistance;
    bool inside = true;
    for (int axis = 0; axis < 3; ++axis) {
        if (std::fabs(d[axis]) < kAxisEpsilon) {
            if (o[axis] < 0.0f || o[axis] > static_cast<float>(dim[axis])) inside = false;
            continue;
        }
        const float inverse = 1.0f / d[axis];
        float near = (0.0f - o[axis]) * inverse;
        float far = (static_cast<float>(dim[axis]) - o[axis]) * inverse;
        if (near > far) std::swap(near, far);
        tEnter = std::max(tEnter, near);
        tExit = std::min(tExit, far);
    }

    if (!inside || tEnter > tExit || tExit <= 0.0f || tEnter > maxDistance) {
        return planeFallback();
    }

    const float tStart = std::max(tEnter, 0.0f) + kAdvanceEpsilon;
    if (tStart > tExit) {
        return planeFallback();
    }

    int cell[3];
    int step[3];
    float tMax[3];
    float tDelta[3];
    for (int axis = 0; axis < 3; ++axis) {
        const float position = o[axis] + d[axis] * tStart;
        cell[axis] = std::clamp(static_cast<int>(std::floor(position)), 0, dim[axis] - 1);
        if (d[axis] > kAxisEpsilon) {
            step[axis] = 1;
            tDelta[axis] = 1.0f / d[axis];
            const float boundary = static_cast<float>(cell[axis] + 1);
            tMax[axis] = tStart + (boundary - position) / d[axis];
        } else if (d[axis] < -kAxisEpsilon) {
            step[axis] = -1;
            tDelta[axis] = -1.0f / d[axis];
            const float boundary = static_cast<float>(cell[axis]);
            tMax[axis] = tStart + (boundary - position) / d[axis];
        } else {
            step[axis] = 0;
            tDelta[axis] = kInfinity;
            tMax[axis] = kInfinity;
        }
    }

    float travelled = tStart;
    int lastAxis = -1;
    while (true) {
        const uint8_t value = volume.voxel(cell[0], cell[1], cell[2]);
        if (value != 0) {
            VoxelRayHit result;
            result.hit = true;
            result.voxelX = cell[0];
            result.voxelY = cell[1];
            result.voxelZ = cell[2];
            int normal[3] = {0, 0, 0};
            if (lastAxis < 0) {
                const int axis = dominantAxis(d[0], d[1], d[2]);
                normal[axis] = (d[axis] > 0.0f) ? -1 : 1;
            } else {
                normal[lastAxis] = -step[lastAxis];
            }
            result.normalX = normal[0];
            result.normalY = normal[1];
            result.normalZ = normal[2];
            result.placeX = cell[0] + normal[0];
            result.placeY = cell[1] + normal[1];
            result.placeZ = cell[2] + normal[2];
            result.distance = travelled;
            return result;
        }

        int axis = 0;
        if (tMax[1] < tMax[axis]) axis = 1;
        if (tMax[2] < tMax[axis]) axis = 2;
        if (step[axis] == 0 || tMax[axis] > maxDistance) break;

        travelled = tMax[axis];
        cell[axis] += step[axis];
        tMax[axis] += tDelta[axis];
        lastAxis = axis;
        if (cell[axis] < 0 || cell[axis] >= dim[axis]) break;
    }

    return planeFallback();
}

} // namespace bv
