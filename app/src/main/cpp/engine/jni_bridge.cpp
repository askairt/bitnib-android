#include <jni.h>

#include <algorithm>
#include <atomic>
#include <mutex>
#include <string>
#include <vector>

#include "aseprite_io.h"
#include "compositor.h"
#include "document.h"
#include "tools.h"

namespace {

struct EngineState {
    std::mutex mtx;
    pf::SpriteDocument doc;
    pf::UndoManager undo;
    pf::StrokeSession stroke;
    std::atomic<int64_t> revision{1};

    void bumpRevision() {
        revision.fetch_add(1, std::memory_order_relaxed);
    }
};

EngineState& engine() {
    static EngineState instance;
    return instance;
}

pf::DrawOptions makeOpts(jint brushSize,
                         jboolean pixelPerfect,
                         jboolean symH,
                         jboolean symV,
                         jboolean tiled) {
    pf::DrawOptions opts;
    opts.brushSize = brushSize;
    opts.pixelPerfect = (pixelPerfect == JNI_TRUE);
    opts.symmetryH = (symH == JNI_TRUE);
    opts.symmetryV = (symV == JNI_TRUE);
    opts.tiled = (tiled == JNI_TRUE);
    return opts;
}

std::string jstringToStd(JNIEnv* env, jstring js) {
    if (!js) return {};
    const char* chars = env->GetStringUTFChars(js, nullptr);
    std::string out(chars ? chars : "");
    if (chars) env->ReleaseStringUTFChars(js, chars);
    return out;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeGetRevision(JNIEnv*, jobject) {
    return static_cast<jlong>(engine().revision.load(std::memory_order_relaxed));
}

JNIEXPORT void JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeNewSprite(
        JNIEnv*, jobject, jint width, jint height, jint colorMode) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.undo.clear();
    e.doc.reset(width, height, colorMode == 1 ? pf::ColorMode::INDEXED : pf::ColorMode::RGBA);
    e.bumpRevision();
}

JNIEXPORT jboolean JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeLoadAseprite(
        JNIEnv* env, jobject, jbyteArray bytes) {
    if (!bytes) return JNI_FALSE;
    jsize len = env->GetArrayLength(bytes);
    std::vector<uint8_t> buf(static_cast<size_t>(len));
    env->GetByteArrayRegion(bytes, 0, len, reinterpret_cast<jbyte*>(buf.data()));

    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    pf::SpriteDocument loaded;
    if (!pf::loadAsepriteBytes(buf.data(), buf.size(), loaded)) {
        return JNI_FALSE;
    }
    e.undo.clear();
    e.doc = std::move(loaded);
    e.bumpRevision();
    return JNI_TRUE;
}

JNIEXPORT jbyteArray JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeSaveAseprite(JNIEnv* env, jobject) {
    auto& e = engine();
    std::vector<uint8_t> out;
    {
        std::lock_guard<std::mutex> lock(e.mtx);
        out = pf::saveAsepriteBytes(e.doc);
    }
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(out.size()));
    if (arr && !out.empty()) {
        env->SetByteArrayRegion(arr, 0, static_cast<jsize>(out.size()),
                                reinterpret_cast<const jbyte*>(out.data()));
    }
    return arr;
}

JNIEXPORT jstring JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeGetSpriteInfoJson(JNIEnv* env, jobject) {
    auto& e = engine();
    std::string json;
    {
        std::lock_guard<std::mutex> lock(e.mtx);
        json = e.doc.toInfoJson();
    }
    return env->NewStringUTF(json.c_str());
}

JNIEXPORT jintArray JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeGetCompositeRgba(
        JNIEnv* env, jobject, jint frameIndex, jboolean onionSkin) {
    auto& e = engine();
    std::vector<uint32_t> pixels;
    {
        std::lock_guard<std::mutex> lock(e.mtx);
        int f = (frameIndex < 0) ? e.doc.activeFrame : frameIndex;
        pf::compositeFrame(e.doc, f, onionSkin == JNI_TRUE, pixels);
    }
    jintArray arr = env->NewIntArray(static_cast<jsize>(pixels.size()));
    if (arr && !pixels.empty()) {
        env->SetIntArrayRegion(arr, 0, static_cast<jsize>(pixels.size()),
                               reinterpret_cast<const jint*>(pixels.data()));
    }
    return arr;
}

JNIEXPORT jint JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeGetPixelArgb(
        JNIEnv*, jobject, jint x, jint y) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    std::vector<uint32_t> pixels;
    pf::compositeFrame(e.doc, e.doc.activeFrame, false, pixels);
    if (x < 0 || y < 0 || x >= e.doc.width || y >= e.doc.height) return 0;
    uint32_t abgr = pixels[static_cast<size_t>(y) * e.doc.width + x];
    return static_cast<jint>(pf::engineToArgb(abgr));
}

JNIEXPORT void JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeBeginStroke(
        JNIEnv*, jobject, jint x, jint y, jint toolMode, jint argbColor,
        jint brushSize, jboolean pixelPerfect, jboolean symH, jboolean symV, jboolean tiled) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    pf::beginStroke(e.doc, e.undo, e.stroke, x, y,
                    static_cast<pf::ToolMode>(toolMode),
                    pf::argbToEngine(static_cast<uint32_t>(argbColor)),
                    makeOpts(brushSize, pixelPerfect, symH, symV, tiled));
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeMoveStroke(
        JNIEnv*, jobject, jint x, jint y) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    pf::moveStroke(e.doc, e.stroke, x, y);
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeEndStroke(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    pf::endStroke(e.doc, e.stroke);
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeDrawPixels(
        JNIEnv* env, jobject, jintArray xs, jintArray ys, jintArray argbColors,
        jboolean symH, jboolean symV, jboolean tiled) {
    if (!xs || !ys || !argbColors) return;
    jsize n = std::min({env->GetArrayLength(xs), env->GetArrayLength(ys), env->GetArrayLength(argbColors)});
    if (n <= 0) return;

    std::vector<jint> vx(n), vy(n), vc(n);
    env->GetIntArrayRegion(xs, 0, n, vx.data());
    env->GetIntArrayRegion(ys, 0, n, vy.data());
    env->GetIntArrayRegion(argbColors, 0, n, vc.data());

    std::vector<std::pair<int, int>> pts(n);
    std::vector<uint32_t> cols(n);
    for (jsize i = 0; i < n; ++i) {
        pts[i] = {vx[i], vy[i]};
        cols[i] = pf::argbToEngine(static_cast<uint32_t>(vc[i]));
    }

    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    pf::drawPixelBatch(e.doc, e.undo, pts, cols, makeOpts(1, JNI_FALSE, symH, symV, tiled));
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeDrawLine(
        JNIEnv*, jobject, jint x0, jint y0, jint x1, jint y1, jint argbColor, jboolean erase,
        jint brushSize, jboolean symH, jboolean symV, jboolean tiled) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    pf::drawLineCmd(e.doc, e.undo, x0, y0, x1, y1,
                    pf::argbToEngine(static_cast<uint32_t>(argbColor)),
                    erase == JNI_TRUE,
                    makeOpts(brushSize, JNI_FALSE, symH, symV, tiled));
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeDrawRect(
        JNIEnv*, jobject, jint x0, jint y0, jint x1, jint y1, jint argbColor,
        jboolean filled, jboolean erase, jint brushSize, jboolean symH, jboolean symV, jboolean tiled) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    pf::drawRectCmd(e.doc, e.undo, x0, y0, x1, y1,
                    pf::argbToEngine(static_cast<uint32_t>(argbColor)),
                    filled == JNI_TRUE, erase == JNI_TRUE,
                    makeOpts(brushSize, JNI_FALSE, symH, symV, tiled));
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeDrawEllipse(
        JNIEnv*, jobject, jint x0, jint y0, jint x1, jint y1, jint argbColor,
        jboolean filled, jboolean erase, jint brushSize, jboolean symH, jboolean symV, jboolean tiled) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    pf::drawEllipseCmd(e.doc, e.undo, x0, y0, x1, y1,
                       pf::argbToEngine(static_cast<uint32_t>(argbColor)),
                       filled == JNI_TRUE, erase == JNI_TRUE,
                       makeOpts(brushSize, JNI_FALSE, symH, symV, tiled));
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeFloodFill(
        JNIEnv*, jobject, jint x, jint y, jint argbColor, jboolean contiguous, jboolean tiled) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    pf::floodFillCmd(e.doc, e.undo, x, y,
                     pf::argbToEngine(static_cast<uint32_t>(argbColor)),
                     contiguous == JNI_TRUE,
                     makeOpts(1, JNI_FALSE, JNI_FALSE, JNI_FALSE, tiled));
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeApplyOutline(
        JNIEnv*, jobject, jint argbColor, jboolean eightWay) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    pf::applyOutlineCmd(e.doc, e.undo,
                        pf::argbToEngine(static_cast<uint32_t>(argbColor)),
                        eightWay == JNI_TRUE);
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeRotSpriteCel(
        JNIEnv*, jobject, jfloat angleDegrees) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    pf::rotSpriteCelCmd(e.doc, e.undo, angleDegrees);
    e.bumpRevision();
}

JNIEXPORT jint JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeAddLayer(
        JNIEnv* env, jobject, jstring name) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.undo.pushSnapshot(e.doc);
    pf::Layer l;
    l.name = jstringToStd(env, name);
    if (l.name.empty()) {
        l.name = "Layer " + std::to_string(e.doc.layers.size() + 1);
    }
    e.doc.layers.push_back(std::move(l));
    e.doc.activeLayer = static_cast<int>(e.doc.layers.size()) - 1;
    e.bumpRevision();
    return e.doc.activeLayer;
}

JNIEXPORT jboolean JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeRemoveLayer(
        JNIEnv*, jobject, jint layerIndex) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    if (e.doc.layers.size() <= 1 || layerIndex < 0 ||
        layerIndex >= static_cast<int>(e.doc.layers.size())) {
        return JNI_FALSE;
    }
    e.undo.pushSnapshot(e.doc);
    e.doc.layers.erase(e.doc.layers.begin() + layerIndex);
    // Re-index cel keys in every frame
    for (auto& frame : e.doc.frames) {
        std::unordered_map<int, pf::Cel> updated;
        for (auto& kv : frame.cels) {
            if (kv.first < layerIndex) updated[kv.first] = std::move(kv.second);
            else if (kv.first > layerIndex) updated[kv.first - 1] = std::move(kv.second);
        }
        frame.cels = std::move(updated);
    }
    e.doc.activeLayer = std::clamp(e.doc.activeLayer, 0, static_cast<int>(e.doc.layers.size()) - 1);
    e.bumpRevision();
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeSetLayerVisibility(
        JNIEnv*, jobject, jint layerIndex, jboolean visible) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    if (layerIndex >= 0 && layerIndex < static_cast<int>(e.doc.layers.size())) {
        e.undo.pushSnapshot(e.doc);
        e.doc.layers[layerIndex].visible = (visible == JNI_TRUE);
        e.bumpRevision();
    }
}

JNIEXPORT void JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeSetLayerOpacity(
        JNIEnv*, jobject, jint layerIndex, jint opacity) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    if (layerIndex >= 0 && layerIndex < static_cast<int>(e.doc.layers.size())) {
        e.undo.pushSnapshot(e.doc);
        e.doc.layers[layerIndex].opacity = static_cast<uint8_t>(std::clamp(opacity, 0, 255));
        e.bumpRevision();
    }
}

JNIEXPORT jint JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeAddFrame(
        JNIEnv*, jobject, jint durationMs, jboolean copyActive) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.undo.pushSnapshot(e.doc);
    pf::Frame f;
    f.durationMs = std::max(10, durationMs);
    if (copyActive == JNI_TRUE && e.doc.activeFrame >= 0 &&
        e.doc.activeFrame < static_cast<int>(e.doc.frames.size())) {
        f.cels = e.doc.frames[e.doc.activeFrame].cels;
    }
    int insertIdx = std::clamp(e.doc.activeFrame + 1, 0, static_cast<int>(e.doc.frames.size()));
    e.doc.frames.insert(e.doc.frames.begin() + insertIdx, std::move(f));
    e.doc.activeFrame = insertIdx;
    e.bumpRevision();
    return insertIdx;
}

JNIEXPORT jboolean JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeDeleteFrame(
        JNIEnv*, jobject, jint frameIndex) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    if (e.doc.frames.size() <= 1 || frameIndex < 0 ||
        frameIndex >= static_cast<int>(e.doc.frames.size())) {
        return JNI_FALSE;
    }
    e.undo.pushSnapshot(e.doc);
    e.doc.frames.erase(e.doc.frames.begin() + frameIndex);
    e.doc.activeFrame = std::clamp(e.doc.activeFrame, 0, static_cast<int>(e.doc.frames.size()) - 1);
    e.bumpRevision();
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeSetActiveLayerFrame(
        JNIEnv*, jobject, jint layerIndex, jint frameIndex) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    if (layerIndex >= 0 && layerIndex < static_cast<int>(e.doc.layers.size())) {
        e.doc.activeLayer = layerIndex;
    }
    if (frameIndex >= 0 && frameIndex < static_cast<int>(e.doc.frames.size())) {
        e.doc.activeFrame = frameIndex;
    }
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeSetPalette(
        JNIEnv* env, jobject, jintArray argbColors) {
    if (!argbColors) return;
    jsize n = env->GetArrayLength(argbColors);
    if (n <= 0) return;
    std::vector<jint> tmp(n);
    env->GetIntArrayRegion(argbColors, 0, n, tmp.data());

    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.undo.pushSnapshot(e.doc);
    e.doc.palette.resize(n);
    for (jsize i = 0; i < n; ++i) {
        e.doc.palette[i] = pf::argbToEngine(static_cast<uint32_t>(tmp[i]));
    }
    e.bumpRevision();
}

JNIEXPORT jboolean JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeUndo(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    if (e.undo.undo(e.doc)) {
        e.bumpRevision();
        return JNI_TRUE;
    }
    return JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeRedo(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    if (e.undo.redo(e.doc)) {
        e.bumpRevision();
        return JNI_TRUE;
    }
    return JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeCanUndo(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    return e.undo.canUndo() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_pixelforge_studio_engine_NativeEngine_nativeCanRedo(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    return e.undo.canRedo() ? JNI_TRUE : JNI_FALSE;
}

} // extern "C"
