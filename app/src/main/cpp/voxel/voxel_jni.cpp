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
#include "vox_io.h"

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
                                 jint ySliceLevel,
                                 jint brushSize = bv::kMinBrushSize,
                                 jboolean brushSphere = JNI_FALSE,
                                 jboolean boxHollow = JNI_FALSE,
                                 jint normalX = 0,
                                 jint normalY = 1,
                                 jint normalZ = 0) {
    bv::VoxelToolOptions options;
    options.slot = static_cast<uint8_t>(slot < 0 ? 0 : (slot > 255 ? 255 : slot));
    options.symmetryX = symmetryX == JNI_TRUE;
    options.symmetryY = symmetryY == JNI_TRUE;
    options.symmetryZ = symmetryZ == JNI_TRUE;
    options.ySliceLock = ySliceLock == JNI_TRUE;
    options.ySliceLevel = ySliceLevel;
    options.brushSize = brushSize;
    options.brushSphere = brushSphere == JNI_TRUE;
    options.boxHollow = boxHollow == JNI_TRUE;
    options.normalX = normalX;
    options.normalY = normalY;
    options.normalZ = normalZ;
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
        jboolean symmetryZ, jboolean ySliceLock, jint ySliceLevel, jint brushSize,
        jboolean brushSphere) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    const auto result = bv::attachVoxel(
        e.volume, e.undo,
        makeOptions(slot, symmetryX, symmetryY, symmetryZ, ySliceLock, ySliceLevel, brushSize,
                    brushSphere),
        x, y, z);
    if (result.changed > 0) e.bump();
    return result.changed;
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeCarve(
        JNIEnv*, jobject, jint x, jint y, jint z, jboolean symmetryX, jboolean symmetryY,
        jboolean symmetryZ, jboolean ySliceLock, jint ySliceLevel, jint brushSize,
        jboolean brushSphere) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    const auto result = bv::carveVoxel(
        e.volume, e.undo,
        makeOptions(0, symmetryX, symmetryY, symmetryZ, ySliceLock, ySliceLevel, brushSize,
                    brushSphere),
        x, y, z);
    if (result.changed > 0) e.bump();
    return result.changed;
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativePaint(
        JNIEnv*, jobject, jint x, jint y, jint z, jint slot, jboolean symmetryX, jboolean symmetryY,
        jboolean symmetryZ, jboolean ySliceLock, jint ySliceLevel, jint brushSize,
        jboolean brushSphere) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    const auto result = bv::paintVoxel(
        e.volume, e.undo,
        makeOptions(slot, symmetryX, symmetryY, symmetryZ, ySliceLock, ySliceLevel, brushSize,
                    brushSphere),
        x, y, z);
    if (result.changed > 0) e.bump();
    return result.changed;
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeBox(
        JNIEnv*, jobject, jint x0, jint y0, jint z0, jint x1, jint y1, jint z1, jint slot,
        jboolean hollow, jboolean symmetryX, jboolean symmetryY, jboolean symmetryZ,
        jboolean ySliceLock, jint ySliceLevel) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    const auto result = bv::boxVoxel(
        e.volume, e.undo,
        makeOptions(slot, symmetryX, symmetryY, symmetryZ, ySliceLock, ySliceLevel,
                    bv::kMinBrushSize, JNI_FALSE, hollow),
        x0, y0, z0, x1, y1, z1);
    if (result.changed > 0) e.bump();
    return result.changed;
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeLine(
        JNIEnv*, jobject, jint x0, jint y0, jint z0, jint x1, jint y1, jint z1, jint slot,
        jboolean symmetryX, jboolean symmetryY, jboolean symmetryZ, jboolean ySliceLock,
        jint ySliceLevel) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    const auto result = bv::lineVoxel(
        e.volume, e.undo,
        makeOptions(slot, symmetryX, symmetryY, symmetryZ, ySliceLock, ySliceLevel),
        x0, y0, z0, x1, y1, z1);
    if (result.changed > 0) e.bump();
    return result.changed;
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeExtrudeFace(
        JNIEnv*, jobject, jint x, jint y, jint z, jint normalX, jint normalY, jint normalZ,
        jint slot, jboolean symmetryX, jboolean symmetryY, jboolean symmetryZ, jboolean ySliceLock,
        jint ySliceLevel) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    const auto result = bv::extrudeFaceVoxel(
        e.volume, e.undo,
        makeOptions(slot, symmetryX, symmetryY, symmetryZ, ySliceLock, ySliceLevel,
                    bv::kMinBrushSize, JNI_FALSE, JNI_FALSE, normalX, normalY, normalZ),
        x, y, z);
    if (result.changed > 0) e.bump();
    return result.changed;
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeFloodFill(
        JNIEnv*, jobject, jint x, jint y, jint z, jint slot, jboolean symmetryX, jboolean symmetryY,
        jboolean symmetryZ, jboolean ySliceLock, jint ySliceLevel) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    const auto result = bv::floodFillVoxel(
        e.volume, e.undo,
        makeOptions(slot, symmetryX, symmetryY, symmetryZ, ySliceLock, ySliceLevel),
        x, y, z);
    if (result.changed > 0) e.bump();
    return result.changed;
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeExtrude2D(
        JNIEnv* env, jobject, jintArray rgbaFrames, jint srcWidth, jint srcHeight,
        jint frameCount, jint axis, jint mode, jint depth, jint sliceThickness, jboolean symmetryX,
        jboolean symmetryY, jboolean symmetryZ, jboolean ySliceLock, jint ySliceLevel) {
    if (rgbaFrames == nullptr || srcWidth <= 0 || srcHeight <= 0 || frameCount <= 0) return 0;
    const int64_t expected =
        static_cast<int64_t>(srcWidth) * srcHeight * frameCount;
    const jsize length = env->GetArrayLength(rgbaFrames);
    if (length < expected) return 0;

    std::vector<jint> raw(static_cast<size_t>(length));
    env->GetIntArrayRegion(rgbaFrames, 0, length, raw.data());
    std::vector<uint32_t> pixels(raw.size());
    for (size_t i = 0; i < raw.size(); ++i) {
        pixels[i] = static_cast<uint32_t>(raw[i]);
    }

    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    const auto result = bv::extrudeSprite2D(
        e.volume, e.undo, e.palette,
        makeOptions(1, symmetryX, symmetryY, symmetryZ, ySliceLock, ySliceLevel), pixels.data(),
        srcWidth, srcHeight, frameCount, axis, mode, depth, sliceThickness);
    // Always re-sync: the import may have taken palette entries even when every
    // sampled cell already held the right slot.
    e.bump();
    return result.changed;
}

JNIEXPORT jintArray JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeQuantizeColors(
        JNIEnv* env, jobject, jintArray rgbaColors) {
    if (rgbaColors == nullptr) return toIntArray(env, {});
    const jsize length = env->GetArrayLength(rgbaColors);
    if (length <= 0) return toIntArray(env, {});
    std::vector<jint> raw(static_cast<size_t>(length));
    env->GetIntArrayRegion(rgbaColors, 0, length, raw.data());

    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    std::vector<jint> slots(static_cast<size_t>(length));
    for (jsize i = 0; i < length; ++i) {
        const uint32_t rgba = static_cast<uint32_t>(raw[static_cast<size_t>(i)]);
        slots[static_cast<size_t>(i)] = static_cast<jint>(e.palette.ensureSlotForRgba(rgba));
    }
    e.bump();
    return toIntArray(env, slots);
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

JNIEXPORT jbyteArray JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeSaveVox(JNIEnv* env, jobject) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    const std::vector<uint8_t> bytes = bv::saveVox(e.volume, e.palette);
    return toByteArray(env, bytes);
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeLoadVox(
        JNIEnv* env, jobject, jbyteArray bytes) {
    if (bytes == nullptr) return JNI_FALSE;
    const jsize length = env->GetArrayLength(bytes);
    if (length <= 0) return JNI_FALSE;
    std::vector<uint8_t> raw(static_cast<size_t>(length));
    env->GetByteArrayRegion(bytes, 0, length, reinterpret_cast<jbyte*>(raw.data()));

    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    if (!bv::loadVox(raw.data(), raw.size(), e.volume, e.palette)) return JNI_FALSE;
    // Stale page meshes are keyed by the old chunk grid, and the imported file is
    // a clean document: no history, everything queued for a remesh.
    e.chunkMeshes.clear();
    e.undo.clear();
    e.volume.markAllChunksDirty();
    e.bump();
    return JNI_TRUE;
}

JNIEXPORT jintArray JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeUsedSlots(JNIEnv* env, jobject) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    std::vector<uint8_t> seen(static_cast<size_t>(bv::kPaletteSize), 0);
    for (int chunkIndex = 0; chunkIndex < e.volume.chunkCount(); ++chunkIndex) {
        const uint8_t* voxels = e.volume.chunkVoxels(chunkIndex);
        if (voxels == nullptr) continue;
        for (int i = 0; i < bv::kChunkVolume; ++i) {
            if (voxels[i] != 0) seen[voxels[i]] = 1;
        }
    }
    std::vector<jint> slots;
    for (int slot = 1; slot < bv::kPaletteSize; ++slot) {
        if (seen[static_cast<size_t>(slot)]) slots.push_back(slot);
    }
    return toIntArray(env, slots);
}

JNIEXPORT jintArray JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeBuildAllChunkMeshes(JNIEnv* env, jobject) {
    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    std::vector<jint> summary;
    summary.reserve(static_cast<size_t>(e.volume.chunkCount()) * 7);
    for (int chunkIndex = 0; chunkIndex < e.volume.chunkCount(); ++chunkIndex) {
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
    return toIntArray(env, summary);
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeSetVoxels(
        JNIEnv* env, jobject, jintArray xs, jintArray ys, jintArray zs, jintArray slots) {
    if (xs == nullptr || ys == nullptr || zs == nullptr || slots == nullptr) return 0;
    const jsize count = env->GetArrayLength(xs);
    if (count <= 0 || env->GetArrayLength(ys) < count || env->GetArrayLength(zs) < count ||
        env->GetArrayLength(slots) < count) {
        return 0;
    }
    std::vector<jint> rawX(static_cast<size_t>(count));
    std::vector<jint> rawY(static_cast<size_t>(count));
    std::vector<jint> rawZ(static_cast<size_t>(count));
    std::vector<jint> rawSlot(static_cast<size_t>(count));
    env->GetIntArrayRegion(xs, 0, count, rawX.data());
    env->GetIntArrayRegion(ys, 0, count, rawY.data());
    env->GetIntArrayRegion(zs, 0, count, rawZ.data());
    env->GetIntArrayRegion(slots, 0, count, rawSlot.data());

    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.undo.beginEntry();
    int changed = 0;
    for (jsize i = 0; i < count; ++i) {
        const int x = rawX[static_cast<size_t>(i)];
        const int y = rawY[static_cast<size_t>(i)];
        const int z = rawZ[static_cast<size_t>(i)];
        if (!e.volume.inBounds(x, y, z)) continue;
        const int value = rawSlot[static_cast<size_t>(i)];
        const uint8_t slot = static_cast<uint8_t>(value < 0 ? 0 : (value > 255 ? 255 : value));
        const int64_t index = e.volume.flatIndex(x, y, z);
        if (index < 0) continue;
        const uint8_t old = e.volume.voxel(x, y, z);
        if (old == slot) continue;
        if (e.volume.setVoxel(x, y, z, slot)) {
            e.undo.record(index, old, slot);
            ++changed;
        }
    }
    e.undo.commitEntry();
    if (changed > 0) e.bump();
    return changed;
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_voxel_engine_VoxelNativeEngine_nativeCarveVoxels(
        JNIEnv* env, jobject, jintArray xs, jintArray ys, jintArray zs) {
    if (xs == nullptr || ys == nullptr || zs == nullptr) return 0;
    const jsize count = env->GetArrayLength(xs);
    if (count <= 0 || env->GetArrayLength(ys) < count || env->GetArrayLength(zs) < count) return 0;
    std::vector<jint> rawX(static_cast<size_t>(count));
    std::vector<jint> rawY(static_cast<size_t>(count));
    std::vector<jint> rawZ(static_cast<size_t>(count));
    env->GetIntArrayRegion(xs, 0, count, rawX.data());
    env->GetIntArrayRegion(ys, 0, count, rawY.data());
    env->GetIntArrayRegion(zs, 0, count, rawZ.data());

    auto& e = voxelEngine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.undo.beginEntry();
    int changed = 0;
    for (jsize i = 0; i < count; ++i) {
        const int x = rawX[static_cast<size_t>(i)];
        const int y = rawY[static_cast<size_t>(i)];
        const int z = rawZ[static_cast<size_t>(i)];
        if (!e.volume.inBounds(x, y, z)) continue;
        const int64_t index = e.volume.flatIndex(x, y, z);
        if (index < 0) continue;
        const uint8_t old = e.volume.voxel(x, y, z);
        if (old == 0) continue;
        if (e.volume.setVoxel(x, y, z, 0)) {
            e.undo.record(index, old, 0);
            ++changed;
        }
    }
    e.undo.commitEntry();
    if (changed > 0) e.bump();
    return changed;
}

} // extern "C"
