#include <jni.h>

#include <atomic>
#include <bit>
#include <cstring>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>

#include "voxel_mesher.h"
#include "voxel_palette.h"
#include "voxel_raycast.h"
#include "voxel_tools.h"
#include "voxel_volume.h"

namespace {

struct VoxelEngineState {
    std::mutex mtx;
    bv::VoxelVolume volume;
    bv::VoxelPalette palette;
    bv::VoxelUndoStack undo;
    bv::VoxelMesher mesher;
    // Chunk meshes stay resident between syncs so the GL thread can pull the
    // opaque and translucent buffers without rebuilding them per call.
    std::unordered_map<int, bv::VoxelChunkMesh> chunkMeshes;
    std::atomic<int64_t> revision{1};

    VoxelEngineState() { bv::seedStarterObject(volume); }

    void bump() { revision.fetch_add(1, std::memory_order_relaxed); }

    void chunkCoords(int chunkIndex, int& cx, int& cy, int& cz) const {
        const int cxCount = volume.chunksX();
        const int cyCount = volume.chunksY();
        cx = chunkIndex % cxCount;
        cy = (chunkIndex / cxCount) % cyCount;
        cz = chunkIndex / (cxCount * cyCount);
    }
};

VoxelEngineState& voxelEngine() {
    static VoxelEngineState instance;
    return instance;
}

jintArray toIntArray(JNIEnv* env, const std::vector<jint>& values) {
    jintArray array = env->NewIntArray(static_cast<jsize>(values.size()));
    if (array && !values.empty()) {
        env->SetIntArrayRegion(array, 0, static_cast<jsize>(values.size()), values.data());
    }
    return array;
}

jfloatArray toFloatArray(JNIEnv* env, const std::vector<jfloat>& values) {
    jfloatArray array = env->NewFloatArray(static_cast<jsize>(values.size()));
    if (array && !values.empty()) {
        env->SetFloatArrayRegion(array, 0, static_cast<jsize>(values.size()), values.data());
    }
    return array;
}

jbyteArray toByteArray(JNIEnv* env, const std::vector<uint8_t>& values) {
    jbyteArray array = env->NewByteArray(static_cast<jsize>(values.size()));
    if (array && !values.empty()) {
        env->SetByteArrayRegion(array, 0, static_cast<jsize>(values.size()),
                                reinterpret_cast<const jbyte*>(values.data()));
    }
    return array;
}

std::vector<jfloat> encodeVertices(const std::vector<bv::PackedVoxelVertex>& vertices) {
    std::vector<jfloat> out(vertices.size() * 4);
    for (size_t i = 0; i < vertices.size(); ++i) {
        out[i * 4 + 0] = vertices[i].x;
        out[i * 4 + 1] = vertices[i].y;
        out[i * 4 + 2] = vertices[i].z;
        out[i * 4 + 3] = std::bit_cast<float>(vertices[i].attr);
    }
    return out;
}

std::vector<jint> encodeIndices(const std::vector<uint32_t>& indices) {
    std::vector<jint> out(indices.size());
    for (size_t i = 0; i < indices.size(); ++i) {
        out[i] = static_cast<jint>(indices[i]);
    }
    return out;
}

bv::VoxelToolOptions makeOptions(jint slot,
                                 jboolean symmetryX,
                                 jboolean symmetryY,
                                 jboolean symmetryZ,
                                 jboolean ySliceLock,
                                 jint ySliceLevel) {
    bv::VoxelToolOptions options;
    options.slot = static_cast<uint8_t>(slot < 0 ? 0 : (slot > 255 ? 255 : slot));
    options.symmetryX = symmetryX == JNI_TRUE;
    options.symmetryY = symmetryY == JNI_TRUE;
    options.symmetryZ = symmetryZ == JNI_TRUE;
    options.ySliceLock = ySliceLock == JNI_TRUE;
    options.ySliceLevel = ySliceLevel;
    return options;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeGetRevision(JNIEnv*, jobject) {
    return static_cast<jlong>(voxelEngine().revision.load(std::memory_order_relaxed));
}

JNIEXPORT jintArray JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeGetVolumeInfo(JNIEnv* env, jobject) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    std::vector<jint> info = {
        e.volume.width(),
        e.volume.height(),
        e.volume.depth(),
        e.volume.chunksX(),
        e.volume.chunksY(),
        e.volume.chunksZ(),
        e.volume.chunkCount(),
        e.volume.filledVoxelCount(),
        e.volume.allocatedChunkCount(),
    };
    return toIntArray(env, info);
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeNewVolume(
        JNIEnv*, jobject, jint width, jint height, jint depth) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.chunkMeshes.clear();
    bv::newVolume(e.volume, e.undo, width, height, depth);
    bv::seedStarterObject(e.volume);
    e.bump();
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeClearVolume(JNIEnv*, jobject) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    bv::clearVolume(e.volume, e.undo);
    e.bump();
    return JNI_TRUE;
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeGetVoxel(
        JNIEnv*, jobject, jint x, jint y, jint z) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    return static_cast<jint>(e.volume.voxel(x, y, z));
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeGetActiveSlot(JNIEnv*, jobject) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    return e.palette.activeSlot();
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeSetActiveSlot(
        JNIEnv*, jobject, jint slot) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.palette.setActiveSlot(slot);
}

JNIEXPORT jintArray JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeGetPaletteColors(JNIEnv* env, jobject) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    std::vector<jint> colors(static_cast<size_t>(bv::kPaletteSize));
    for (int slot = 0; slot < bv::kPaletteSize; ++slot) {
        colors[static_cast<size_t>(slot)] =
            static_cast<jint>(bv::paletteRgbaToArgb(e.palette.material(slot).rgba));
    }
    return toIntArray(env, colors);
}

JNIEXPORT jintArray JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeGetMaterialTypes(JNIEnv* env, jobject) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    std::vector<jint> types(static_cast<size_t>(bv::kPaletteSize));
    for (int slot = 0; slot < bv::kPaletteSize; ++slot) {
        types[static_cast<size_t>(slot)] = static_cast<jint>(e.palette.typeOf(slot));
    }
    return toIntArray(env, types);
}

JNIEXPORT jfloatArray JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeGetMaterialParams(
        JNIEnv* env, jobject, jint slot) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    const bv::VoxelMaterial& material = e.palette.material(slot);
    std::vector<jfloat> params = {
        static_cast<jfloat>(static_cast<int>(material.type)),
        material.roughness,
        material.metallic,
        material.emission,
        material.opacity,
        material.ior,
    };
    return toFloatArray(env, params);
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeSetMaterial(
        JNIEnv*, jobject, jint slot, jint argb, jint type, jfloat roughness, jfloat metallic,
        jfloat emission, jfloat opacity, jfloat ior) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    if (slot <= 0 || slot >= bv::kPaletteSize) return JNI_FALSE;

    bv::VoxelMaterial material = e.palette.material(slot);
    material.rgba = bv::argbToPaletteRgba(static_cast<uint32_t>(argb));
    material.type = static_cast<bv::MaterialType>(type);
    material.roughness = roughness;
    material.metallic = metallic;
    material.emission = emission;
    material.opacity = opacity;
    material.ior = ior;

    // Type drives which pass a face lands in, so it is baked into the mesh.
    // Colour and PBR scalars are LUT lookups and need no remesh.
    const bool typeChanged = material.type != e.palette.typeOf(slot);
    e.palette.setMaterial(slot, material);
    if (typeChanged) e.volume.markAllChunksDirty();
    e.bump();
    return JNI_TRUE;
}

JNIEXPORT jbyteArray JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeGetPaletteLut(JNIEnv* env, jobject) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    std::vector<uint8_t> lut;
    e.palette.buildLut(lut);
    return toByteArray(env, lut);
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeMarkAllChunksDirty(JNIEnv*, jobject) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.volume.markAllChunksDirty();
}

JNIEXPORT jintArray JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeMeshDirtyChunks(JNIEnv* env, jobject) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);

    std::vector<jint> summary;
    const std::vector<int> dirty = e.volume.dirtyChunks();
    for (int chunkIndex : dirty) {
        int cx = 0, cy = 0, cz = 0;
        e.chunkCoords(chunkIndex, cx, cy, cz);
        bv::VoxelChunkMesh& mesh = e.chunkMeshes[chunkIndex];
        e.mesher.buildChunk(e.volume, e.palette, cx, cy, cz, mesh);

        summary.push_back(cx);
        summary.push_back(cy);
        summary.push_back(cz);
        summary.push_back(static_cast<jint>(mesh.opaqueVertices.size()));
        summary.push_back(static_cast<jint>(mesh.opaqueIndices.size()));
        summary.push_back(static_cast<jint>(mesh.translucentVertices.size()));
        summary.push_back(static_cast<jint>(mesh.translucentIndices.size()));
    }
    e.volume.clearDirty();
    return toIntArray(env, summary);
}

JNIEXPORT jfloatArray JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeGetChunkVertices(
        JNIEnv* env, jobject, jint cx, jint cy, jint cz, jboolean translucent) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    const int chunkIndex = cx + e.volume.chunksX() * (cy + e.volume.chunksY() * cz);
    const auto it = e.chunkMeshes.find(chunkIndex);
    if (it == e.chunkMeshes.end()) return toFloatArray(env, {});
    const std::vector<bv::PackedVoxelVertex>& vertices =
        (translucent == JNI_TRUE) ? it->second.translucentVertices : it->second.opaqueVertices;
    return toFloatArray(env, encodeVertices(vertices));
}

JNIEXPORT jintArray JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeGetChunkIndices(
        JNIEnv* env, jobject, jint cx, jint cy, jint cz, jboolean translucent) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    const int chunkIndex = cx + e.volume.chunksX() * (cy + e.volume.chunksY() * cz);
    const auto it = e.chunkMeshes.find(chunkIndex);
    if (it == e.chunkMeshes.end()) return toIntArray(env, {});
    const std::vector<uint32_t>& indices =
        (translucent == JNI_TRUE) ? it->second.translucentIndices : it->second.opaqueIndices;
    return toIntArray(env, encodeIndices(indices));
}

JNIEXPORT jintArray JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeRaycast(
        JNIEnv* env, jobject, jfloat originX, jfloat originY, jfloat originZ, jfloat dirX,
        jfloat dirY, jfloat dirZ, jfloat maxDistance, jboolean ySliceEnabled, jint ySliceLevel) {
    auto& e = voxelEngine();
    bv::VoxelRayHit hit;
    {
        std::lock_guard<std::mutex> lock(e.mtx);
        hit = bv::raycastVoxels(e.volume, originX, originY, originZ, dirX, dirY, dirZ, maxDistance,
                                ySliceEnabled == JNI_TRUE, ySliceLevel);
    }
    std::vector<jint> out = {
        hit.hit ? 1 : 0,
        hit.isGroundPlane ? 1 : 0,
        hit.voxelX,
        hit.voxelY,
        hit.voxelZ,
        hit.normalX,
        hit.normalY,
        hit.normalZ,
        hit.placeX,
        hit.placeY,
        hit.placeZ,
    };
    return toIntArray(env, out);
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeAttach(
        JNIEnv*, jobject, jint x, jint y, jint z, jint slot, jboolean symmetryX, jboolean symmetryY,
        jboolean symmetryZ, jboolean ySliceLock, jint ySliceLevel) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    const auto result = bv::attachVoxel(
        e.volume, e.undo,
        makeOptions(slot, symmetryX, symmetryY, symmetryZ, ySliceLock, ySliceLevel), x, y, z);
    if (result.changed > 0) e.bump();
    return result.changed;
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeCarve(
        JNIEnv*, jobject, jint x, jint y, jint z, jboolean symmetryX, jboolean symmetryY,
        jboolean symmetryZ, jboolean ySliceLock, jint ySliceLevel) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    const auto result = bv::carveVoxel(
        e.volume, e.undo,
        makeOptions(0, symmetryX, symmetryY, symmetryZ, ySliceLock, ySliceLevel), x, y, z);
    if (result.changed > 0) e.bump();
    return result.changed;
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativePaint(
        JNIEnv*, jobject, jint x, jint y, jint z, jint slot, jboolean symmetryX, jboolean symmetryY,
        jboolean symmetryZ, jboolean ySliceLock, jint ySliceLevel) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    const auto result = bv::paintVoxel(
        e.volume, e.undo,
        makeOptions(slot, symmetryX, symmetryY, symmetryZ, ySliceLock, ySliceLevel), x, y, z);
    if (result.changed > 0) e.bump();
    return result.changed;
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeEyedropper(
        JNIEnv*, jobject, jint x, jint y, jint z) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    return bv::eyedropperSlot(e.volume, x, y, z);
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeUndo(JNIEnv*, jobject) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    const bool ok = e.undo.undo(e.volume);
    if (ok) e.bump();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeRedo(JNIEnv*, jobject) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    const bool ok = e.undo.redo(e.volume);
    if (ok) e.bump();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeCanUndo(JNIEnv*, jobject) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    return e.undo.canUndo() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeCanRedo(JNIEnv*, jobject) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    return e.undo.canRedo() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeGetUndoBytes(JNIEnv*, jobject) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    return static_cast<jlong>(e.undo.byteSize());
}

} // extern "C"
