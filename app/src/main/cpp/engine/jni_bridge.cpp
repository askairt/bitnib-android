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
    pf::SelectionRect selection;
    pf::FloatingSelection floating;
    pf::ClipboardBuffer clipboard;
    pf::CelClipboard celClipboard;
    std::atomic<int64_t> revision{1};

    void bumpRevision() {
        revision.fetch_add(1, std::memory_order_relaxed);
    }

    bool commitFloating() {
        return pf::commitFloatingSelectionCmd(doc, undo, floating);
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
Java_com_bitnib_studio_engine_NativeEngine_nativeGetRevision(JNIEnv*, jobject) {
    return static_cast<jlong>(engine().revision.load(std::memory_order_relaxed));
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeNewSprite(
        JNIEnv*, jobject, jint width, jint height, jint colorMode) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.undo.clear();
    e.selection = pf::SelectionRect{};
    e.floating = pf::FloatingSelection{};
    e.celClipboard = pf::CelClipboard{};
    e.doc.reset(width, height, colorMode == 1 ? pf::ColorMode::INDEXED : pf::ColorMode::RGBA);
    e.bumpRevision();
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeLoadAseprite(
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
    e.selection = pf::SelectionRect{};
    e.floating = pf::FloatingSelection{};
    e.celClipboard = pf::CelClipboard{};
    e.doc = std::move(loaded);
    e.bumpRevision();
    return JNI_TRUE;
}

JNIEXPORT jbyteArray JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeSaveAseprite(JNIEnv* env, jobject) {
    auto& e = engine();
    std::vector<uint8_t> out;
    {
        std::lock_guard<std::mutex> lock(e.mtx);
        if (e.commitFloating()) e.bumpRevision();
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
Java_com_bitnib_studio_engine_NativeEngine_nativeGetSpriteInfoJson(JNIEnv* env, jobject) {
    auto& e = engine();
    std::string json;
    {
        std::lock_guard<std::mutex> lock(e.mtx);
        json = e.doc.toInfoJson();
    }
    return env->NewStringUTF(json.c_str());
}

JNIEXPORT jintArray JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeGetCompositeRgba(
        JNIEnv* env, jobject, jint frameIndex, jint onionMode) {
    auto& e = engine();
    std::vector<uint32_t> pixels;
    {
        std::lock_guard<std::mutex> lock(e.mtx);
        int f = (frameIndex < 0) ? e.doc.activeFrame : frameIndex;
        pf::compositeFrame(e.doc, f, static_cast<int>(onionMode), pixels, &e.floating);
    }
    jintArray arr = env->NewIntArray(static_cast<jsize>(pixels.size()));
    if (arr && !pixels.empty()) {
        env->SetIntArrayRegion(arr, 0, static_cast<jsize>(pixels.size()),
                               reinterpret_cast<const jint*>(pixels.data()));
    }
    return arr;
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeGetPixelArgb(
        JNIEnv*, jobject, jint x, jint y) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    std::vector<uint32_t> pixels;
    pf::compositeFrame(e.doc, e.doc.activeFrame, 0, pixels, &e.floating);
    if (x < 0 || y < 0 || x >= e.doc.width || y >= e.doc.height) return 0;
    uint32_t abgr = pixels[static_cast<size_t>(y) * e.doc.width + x];
    return static_cast<jint>(pf::engineToArgb(abgr));
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeBeginStroke(
        JNIEnv*, jobject, jint x, jint y, jint toolMode, jint argbColor,
        jint brushSize, jboolean pixelPerfect, jboolean symH, jboolean symV, jboolean tiled) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    pf::beginStroke(e.doc, e.undo, e.stroke, x, y,
                    static_cast<pf::ToolMode>(toolMode),
                    pf::argbToEngine(static_cast<uint32_t>(argbColor)),
                    makeOpts(brushSize, pixelPerfect, symH, symV, tiled));
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeMoveStroke(
        JNIEnv*, jobject, jint x, jint y) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    pf::moveStroke(e.doc, e.stroke, x, y);
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeEndStroke(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    pf::endStroke(e.doc, e.stroke);
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeDrawPixels(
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
    e.commitFloating();
    pf::drawPixelBatch(e.doc, e.undo, pts, cols, makeOpts(1, JNI_FALSE, symH, symV, tiled));
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeDrawLine(
        JNIEnv*, jobject, jint x0, jint y0, jint x1, jint y1, jint argbColor, jboolean erase,
        jint brushSize, jboolean symH, jboolean symV, jboolean tiled) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    pf::drawLineCmd(e.doc, e.undo, x0, y0, x1, y1,
                    pf::argbToEngine(static_cast<uint32_t>(argbColor)),
                    erase == JNI_TRUE,
                    makeOpts(brushSize, JNI_FALSE, symH, symV, tiled));
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeDrawRect(
        JNIEnv*, jobject, jint x0, jint y0, jint x1, jint y1, jint argbColor,
        jboolean filled, jboolean erase, jint brushSize, jboolean symH, jboolean symV, jboolean tiled) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    pf::drawRectCmd(e.doc, e.undo, x0, y0, x1, y1,
                    pf::argbToEngine(static_cast<uint32_t>(argbColor)),
                    filled == JNI_TRUE, erase == JNI_TRUE,
                    makeOpts(brushSize, JNI_FALSE, symH, symV, tiled));
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeDrawEllipse(
        JNIEnv*, jobject, jint x0, jint y0, jint x1, jint y1, jint argbColor,
        jboolean filled, jboolean erase, jint brushSize, jboolean symH, jboolean symV, jboolean tiled) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    pf::drawEllipseCmd(e.doc, e.undo, x0, y0, x1, y1,
                       pf::argbToEngine(static_cast<uint32_t>(argbColor)),
                       filled == JNI_TRUE, erase == JNI_TRUE,
                       makeOpts(brushSize, JNI_FALSE, symH, symV, tiled));
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeFloodFill(
        JNIEnv*, jobject, jint x, jint y, jint argbColor, jboolean contiguous, jboolean tiled) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    pf::floodFillCmd(e.doc, e.undo, x, y,
                     pf::argbToEngine(static_cast<uint32_t>(argbColor)),
                     contiguous == JNI_TRUE,
                     makeOpts(1, JNI_FALSE, JNI_FALSE, JNI_FALSE, tiled));
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeApplyOutline(
        JNIEnv*, jobject, jint argbColor, jboolean eightWay) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    pf::applyOutlineCmd(e.doc, e.undo,
                        pf::argbToEngine(static_cast<uint32_t>(argbColor)),
                        eightWay == JNI_TRUE);
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeRotSpriteCel(
        JNIEnv*, jobject, jfloat angleDegrees) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    if (e.selection.active || e.floating.active) {
        pf::rotateFloatingSelectionCmd(e.doc, e.selection, e.floating, angleDegrees);
    } else {
        pf::rotSpriteCelCmd(e.doc, e.undo, angleDegrees, e.selection);
    }
    e.bumpRevision();
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeAddLayer(
        JNIEnv* env, jobject, jstring name) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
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
Java_com_bitnib_studio_engine_NativeEngine_nativeRemoveLayer(
        JNIEnv*, jobject, jint layerIndex) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    if (e.doc.layers.size() <= 1 || layerIndex < 0 ||
        layerIndex >= static_cast<int>(e.doc.layers.size())) {
        return JNI_FALSE;
    }
    e.undo.pushSnapshot(e.doc);
    int subEnd = pf::layerSubtreeEnd(e.doc, layerIndex);
    for (int i = layerIndex + 1; i < subEnd; ++i) {
        if (e.doc.layers[i].childLevel > 0) {
            e.doc.layers[i].childLevel -= 1;
        }
    }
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
Java_com_bitnib_studio_engine_NativeEngine_nativeSetLayerVisibility(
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
Java_com_bitnib_studio_engine_NativeEngine_nativeSetLayerOpacity(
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
Java_com_bitnib_studio_engine_NativeEngine_nativeAddFrame(
        JNIEnv*, jobject, jint durationMs, jboolean copyActive) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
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
Java_com_bitnib_studio_engine_NativeEngine_nativeDeleteFrame(
        JNIEnv*, jobject, jint frameIndex) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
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
Java_com_bitnib_studio_engine_NativeEngine_nativeSetActiveLayerFrame(
        JNIEnv*, jobject, jint layerIndex, jint frameIndex) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    if (layerIndex >= 0 && layerIndex < static_cast<int>(e.doc.layers.size())) {
        e.doc.activeLayer = layerIndex;
    }
    if (frameIndex >= 0 && frameIndex < static_cast<int>(e.doc.frames.size())) {
        e.doc.activeFrame = frameIndex;
    }
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeSetPalette(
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
Java_com_bitnib_studio_engine_NativeEngine_nativeUndo(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    if (e.floating.active) {
        if (e.selection.active) {
            e.selection.x = e.floating.origX;
            e.selection.y = e.floating.origY;
            e.selection.w = e.floating.origW;
            e.selection.h = e.floating.origH;
            e.selection.mask = e.floating.origMask;
        }
        e.floating = pf::FloatingSelection{};
        e.bumpRevision();
        return JNI_TRUE;
    }
    if (e.undo.undo(e.doc)) {
        e.bumpRevision();
        return JNI_TRUE;
    }
    return JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeRedo(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.floating = pf::FloatingSelection{};
    if (e.undo.redo(e.doc)) {
        e.bumpRevision();
        return JNI_TRUE;
    }
    return JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeCanUndo(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    return (e.floating.active || e.undo.canUndo()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeCanRedo(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    return e.undo.canRedo() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeSetLayerBlendMode(
        JNIEnv*, jobject, jint layerIndex, jint blendMode) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    if (layerIndex >= 0 && layerIndex < static_cast<int>(e.doc.layers.size())) {
        e.undo.pushSnapshot(e.doc);
        e.doc.layers[layerIndex].blendMode = static_cast<pf::BlendMode>(blendMode);
        e.bumpRevision();
    }
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeSetFrameDuration(
        JNIEnv*, jobject, jint frameIndex, jint durationMs) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    if (frameIndex >= 0 && frameIndex < static_cast<int>(e.doc.frames.size())) {
        e.undo.pushSnapshot(e.doc);
        e.doc.frames[frameIndex].durationMs = std::clamp(durationMs, 10, 60000);
        e.bumpRevision();
    }
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeAddTag(
        JNIEnv* env, jobject, jstring name, jint fromFrame, jint toFrame, jint direction) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    if (e.doc.frames.empty()) return -1;
    e.undo.pushSnapshot(e.doc);
    int maxF = static_cast<int>(e.doc.frames.size()) - 1;
    int f0 = std::clamp(fromFrame, 0, maxF);
    int f1 = std::clamp(toFrame, f0, maxF);
    pf::Tag t;
    t.name = jstringToStd(env, name);
    if (t.name.empty()) t.name = "Tag " + std::to_string(e.doc.tags.size() + 1);
    t.fromFrame = f0;
    t.toFrame = f1;
    t.direction = static_cast<uint8_t>(std::clamp(direction, 0, 2));
    e.doc.tags.push_back(std::move(t));
    e.bumpRevision();
    return static_cast<jint>(e.doc.tags.size()) - 1;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeDeleteTag(
        JNIEnv*, jobject, jint tagIndex) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    if (tagIndex < 0 || tagIndex >= static_cast<int>(e.doc.tags.size())) return JNI_FALSE;
    e.undo.pushSnapshot(e.doc);
    e.doc.tags.erase(e.doc.tags.begin() + tagIndex);
    e.bumpRevision();
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeLinkCel(
        JNIEnv*, jobject, jint srcFrame, jint dstFrame, jint layerIndex) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    int fc = static_cast<int>(e.doc.frames.size());
    int lc = static_cast<int>(e.doc.layers.size());
    if (srcFrame < 0 || srcFrame >= fc || dstFrame < 0 || dstFrame >= fc ||
        srcFrame == dstFrame || layerIndex < 0 || layerIndex >= lc) {
        return JNI_FALSE;
    }
    e.undo.pushSnapshot(e.doc);
    pf::Cel linked;
    linked.linkedFrame = srcFrame;
    e.doc.frames[dstFrame].cels[layerIndex] = std::move(linked);
    e.bumpRevision();
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeSetSelection(
        JNIEnv*, jobject, jint x, jint y, jint w, jint h) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    if (w <= 0 || h <= 0) {
        e.selection = pf::SelectionRect{};
    } else {
        int x0 = std::clamp(x, 0, e.doc.width);
        int y0 = std::clamp(y, 0, e.doc.height);
        int x1 = std::clamp(x + w, 0, e.doc.width);
        int y1 = std::clamp(y + h, 0, e.doc.height);
        e.selection = pf::SelectionRect{x0, y0, x1 - x0, y1 - y0, (x1 > x0 && y1 > y0)};
    }
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeClearSelection(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    e.selection = pf::SelectionRect{};
    e.bumpRevision();
}

JNIEXPORT jintArray JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeGetSelection(JNIEnv* env, jobject) {
    auto& e = engine();
    jint vals[5];
    {
        std::lock_guard<std::mutex> lock(e.mtx);
        vals[0] = e.selection.active ? 1 : 0;
        vals[1] = e.selection.x;
        vals[2] = e.selection.y;
        vals[3] = e.selection.w;
        vals[4] = e.selection.h;
    }
    jintArray arr = env->NewIntArray(5);
    if (arr) env->SetIntArrayRegion(arr, 0, 5, vals);
    return arr;
}

JNIEXPORT jbyteArray JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeGetSelectionMask(JNIEnv* env, jobject) {
    auto& e = engine();
    std::vector<uint8_t> copy;
    {
        std::lock_guard<std::mutex> lock(e.mtx);
        if (!e.selection.active || e.selection.mask.empty()) {
            return nullptr;
        }
        copy = e.selection.mask;
    }
    jsize len = static_cast<jsize>(copy.size());
    jbyteArray arr = env->NewByteArray(len);
    if (arr && len > 0) {
        env->SetByteArrayRegion(arr, 0, len, reinterpret_cast<const jbyte*>(copy.data()));
    }
    return arr;
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeMoveSelection(
        JNIEnv*, jobject, jint dx, jint dy) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    if (pf::beginSelectionDragCmd(e.doc, e.selection, e.floating)) {
        pf::dragSelectionByCmd(e.selection, e.floating, dx, dy);
    }
    e.bumpRevision();
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeIsPointInSelection(
        JNIEnv*, jobject, jint x, jint y) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    return pf::isPointInSelection(e.selection, x, y) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeBeginSelectionDrag(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    bool ok = pf::beginSelectionDragCmd(e.doc, e.selection, e.floating);
    if (ok) e.bumpRevision();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeDragSelectionBy(
        JNIEnv*, jobject, jint dx, jint dy) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    pf::dragSelectionByCmd(e.selection, e.floating, dx, dy);
    e.bumpRevision();
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeCommitFloatingSelection(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    bool committed = e.commitFloating();
    e.bumpRevision();
    return committed ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativePromoteSelectionToLayer(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    int idx = pf::promoteFloatingSelectionToNewLayerCmd(e.doc, e.undo, e.selection, e.floating);
    if (idx >= 0) e.bumpRevision();
    return idx;
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeFlipSelection(
        JNIEnv*, jobject, jboolean horizontal) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    if (e.selection.active || e.floating.active) {
        pf::flipFloatingSelectionCmd(e.doc, e.selection, e.floating, horizontal == JNI_TRUE);
    } else {
        pf::flipSelectionCmd(e.doc, e.undo, e.selection, horizontal == JNI_TRUE);
    }
    e.bumpRevision();
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeCopySelection(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    if (e.floating.active && e.floating.w > 0 && e.floating.h > 0) {
        e.clipboard.w = e.floating.w;
        e.clipboard.h = e.floating.h;
        e.clipboard.rgba = e.floating.pixels;
        return e.clipboard.empty() ? JNI_FALSE : JNI_TRUE;
    }
    return pf::copySelectionCmd(e.doc, e.selection, e.clipboard) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativePasteClipboard(
        JNIEnv*, jobject, jint dstX, jint dstY) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    bool ok = pf::pasteClipboardCmd(e.doc, e.undo, e.clipboard, dstX, dstY);
    if (ok) e.bumpRevision();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeDeleteSelection(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    if (e.floating.active) {
        pf::deleteFloatingSelectionCmd(e.doc, e.undo, e.floating);
    } else {
        pf::deleteSelectionCmd(e.doc, e.undo, e.selection);
    }
    e.bumpRevision();
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeStampClipboard(
        JNIEnv*, jobject, jint cx, jint cy, jboolean symH, jboolean symV, jboolean tiled) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    bool ok = pf::stampClipboardCmd(e.doc, e.undo, e.clipboard, cx, cy,
                                    makeOpts(1, JNI_FALSE, symH, symV, tiled));
    if (ok) e.bumpRevision();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeHasClipboard(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    return e.clipboard.empty() ? JNI_FALSE : JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeBlitRgba(
        JNIEnv* env, jobject, jint dstX, jint dstY, jint w, jint h, jintArray argbPixels) {
    if (!argbPixels || w <= 0 || h <= 0) return;
    jsize n = env->GetArrayLength(argbPixels);
    if (n <= 0) return;
    std::vector<jint> tmp(n);
    env->GetIntArrayRegion(argbPixels, 0, n, tmp.data());
    std::vector<uint32_t> abgr(n);
    for (jsize i = 0; i < n; ++i) {
        abgr[i] = pf::argbToEngine(static_cast<uint32_t>(tmp[i]));
    }
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    pf::blitRgbaCmd(e.doc, e.undo, dstX, dstY, w, h, abgr);
    e.bumpRevision();
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeMagicWandSelect(
        JNIEnv*, jobject, jint x, jint y, jboolean contiguous) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    bool ok = pf::magicWandSelectCmd(e.doc, e.selection, x, y, contiguous == JNI_TRUE);
    if (ok) e.bumpRevision();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeLassoSelect(
        JNIEnv* env, jobject, jintArray xs, jintArray ys) {
    if (!xs || !ys) return JNI_FALSE;
    jsize n = std::min(env->GetArrayLength(xs), env->GetArrayLength(ys));
    if (n < 3) return JNI_FALSE;
    std::vector<jint> vx(n), vy(n);
    env->GetIntArrayRegion(xs, 0, n, vx.data());
    env->GetIntArrayRegion(ys, 0, n, vy.data());
    std::vector<std::pair<int, int>> poly(n);
    for (jsize i = 0; i < n; ++i) poly[i] = {vx[i], vy[i]};

    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    bool ok = pf::lassoSelectCmd(e.doc, e.selection, poly);
    if (ok) e.bumpRevision();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeMoveLayer(
        JNIEnv*, jobject, jint layerIndex, jint delta) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    bool ok = pf::moveLayerCmd(e.doc, e.undo, layerIndex, delta);
    if (ok) e.bumpRevision();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeDuplicateLayer(
        JNIEnv*, jobject, jint layerIndex) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    int idx = pf::duplicateLayerCmd(e.doc, e.undo, layerIndex);
    if (idx >= 0) e.bumpRevision();
    return idx;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeMergeLayerDown(
        JNIEnv*, jobject, jint layerIndex) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    bool ok = pf::mergeLayerDownCmd(e.doc, e.undo, layerIndex);
    if (ok) e.bumpRevision();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeResizeCanvas(
        JNIEnv*, jobject, jint newW, jint newH, jint anchorX, jint anchorY) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    bool ok = pf::resizeCanvasCmd(e.doc, e.undo, newW, newH, anchorX, anchorY);
    if (ok) {
        e.selection = pf::SelectionRect{};
        e.bumpRevision();
    }
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeCropToSelection(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    bool ok = pf::cropToSelectionCmd(e.doc, e.undo, e.selection);
    if (ok) {
        e.bumpRevision();
    }
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeTrimCanvas(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    bool ok = pf::trimCanvasCmd(e.doc, e.undo);
    if (ok) {
        e.selection = pf::SelectionRect{};
        e.bumpRevision();
    }
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeUpscale2xEpx(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    bool ok = pf::upscale2xEpxCmd(e.doc, e.undo);
    if (ok) {
        e.selection = pf::SelectionRect{};
        e.bumpRevision();
    }
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeClearCel(
        JNIEnv*, jobject, jint frameIndex, jint layerIndex) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    bool ok = pf::clearCelCmd(e.doc, e.undo, frameIndex, layerIndex);
    if (ok) e.bumpRevision();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeMoveFrame(
        JNIEnv*, jobject, jint frameIndex, jint delta) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    bool ok = pf::moveFrameCmd(e.doc, e.undo, frameIndex, delta);
    if (ok) e.bumpRevision();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeCopyCel(
        JNIEnv*, jobject, jint frameIndex, jint layerIndex) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    return pf::copyCelCmd(e.doc, frameIndex, layerIndex, e.celClipboard) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativePasteCel(
        JNIEnv*, jobject, jint frameIndex, jint layerIndex) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    bool ok = pf::pasteCelCmd(e.doc, e.undo, frameIndex, layerIndex, e.celClipboard);
    if (ok) e.bumpRevision();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeHasCopiedCel(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    return e.celClipboard.hasData ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeCopyCelTo(
        JNIEnv*, jobject, jint srcFrame, jint srcLayer, jint dstFrame, jint dstLayer) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    bool ok = pf::copyCelToCmd(e.doc, e.undo, srcFrame, srcLayer, dstFrame, dstLayer);
    if (ok) e.bumpRevision();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeUnlinkCel(
        JNIEnv*, jobject, jint frameIndex, jint layerIndex) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    bool ok = pf::unlinkCelCmd(e.doc, e.undo, frameIndex, layerIndex);
    if (ok) e.bumpRevision();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeRenameLayer(
        JNIEnv* env, jobject, jint layerIndex, jstring name) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    bool ok = pf::renameLayerCmd(e.doc, e.undo, layerIndex, jstringToStd(env, name));
    if (ok) e.bumpRevision();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeSetLayerLocked(
        JNIEnv*, jobject, jint layerIndex, jboolean locked) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    bool ok = pf::setLayerLockedCmd(e.doc, e.undo, layerIndex, locked == JNI_TRUE);
    if (ok) e.bumpRevision();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeAddGroupLayer(
        JNIEnv* env, jobject, jstring name) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    int idx = pf::addGroupLayerCmd(e.doc, e.undo, jstringToStd(env, name));
    e.bumpRevision();
    return idx;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeSetLayerParent(
        JNIEnv*, jobject, jint layerIndex, jint parentGroupIndex) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    bool ok = pf::setLayerParentCmd(e.doc, e.undo, layerIndex, parentGroupIndex);
    if (ok) e.bumpRevision();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeSetLayerCollapsed(
        JNIEnv*, jobject, jint layerIndex, jboolean collapsed) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    bool ok = pf::setLayerCollapsedCmd(e.doc, layerIndex, collapsed == JNI_TRUE);
    if (ok) e.bumpRevision();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeConvertColorMode(
        JNIEnv*, jobject, jint colorMode) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    pf::ColorMode target = (colorMode == 1) ? pf::ColorMode::INDEXED : pf::ColorMode::RGBA;
    bool ok = pf::convertColorModeCmd(e.doc, e.undo, target);
    if (ok) e.bumpRevision();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeReplaceColor(
        JNIEnv*, jobject, jint fromArgb, jint toArgb, jboolean allFrames, jboolean allLayers) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    int count = pf::replaceColorCmd(
        e.doc, e.undo,
        pf::argbToEngine(static_cast<uint32_t>(fromArgb)),
        pf::argbToEngine(static_cast<uint32_t>(toArgb)),
        allFrames == JNI_TRUE,
        allLayers == JNI_TRUE
    );
    if (count > 0) e.bumpRevision();
    return static_cast<jint>(count);
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeUpdatePaletteEntry(
        JNIEnv*, jobject, jint index, jint argbColor) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    bool ok = pf::updatePaletteEntryCmd(
        e.doc, e.undo, index,
        pf::argbToEngine(static_cast<uint32_t>(argbColor))
    );
    if (ok) e.bumpRevision();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeExtractPaletteFromSprite(
        JNIEnv*, jobject, jint maxColors) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    int count = pf::extractPaletteFromSpriteCmd(e.doc, e.undo, maxColors);
    if (count > 0) e.bumpRevision();
    return static_cast<jint>(count);
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeDrawText(
        JNIEnv* env, jobject, jint x, jint y, jstring text, jint argbColor, jint scale, jint spacing) {
    if (!text) return 0;
    const char* chars = env->GetStringUTFChars(text, nullptr);
    std::string str = chars ? chars : "";
    if (chars) env->ReleaseStringUTFChars(text, chars);

    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    int count = pf::drawTextCmd(
        e.doc, e.undo, x, y, str,
        pf::argbToEngine(static_cast<uint32_t>(argbColor)),
        scale, spacing
    );
    if (count > 0) e.bumpRevision();
    return static_cast<jint>(count);
}

JNIEXPORT jboolean JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeDitherGradient(
        JNIEnv*, jobject, jint argbA, jint argbB, jint direction, jint pattern) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    bool ok = pf::ditherGradientCmd(
        e.doc, e.undo, e.selection,
        pf::argbToEngine(static_cast<uint32_t>(argbA)),
        pf::argbToEngine(static_cast<uint32_t>(argbB)),
        direction, pattern
    );
    if (ok) e.bumpRevision();
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeAdjustHsb(
        JNIEnv*, jobject, jfloat hueShiftDeg, jfloat satDelta, jfloat valDelta,
        jboolean allFrames, jboolean allLayers) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    int touched = pf::adjustHsbCmd(
        e.doc, e.undo, e.selection,
        hueShiftDeg, satDelta, valDelta,
        allFrames == JNI_TRUE, allLayers == JNI_TRUE
    );
    if (touched > 0) e.bumpRevision();
    return static_cast<jint>(touched);
}

JNIEXPORT jintArray JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeGetClipboardRgba(JNIEnv* env, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    if (e.clipboard.empty()) return nullptr;
    size_t n = e.clipboard.rgba.size();
    std::vector<jint> out(n + 2);
    out[0] = e.clipboard.w;
    out[1] = e.clipboard.h;
    for (size_t i = 0; i < n; ++i) {
        out[2 + i] = static_cast<jint>(pf::engineToArgb(e.clipboard.rgba[i]));
    }
    jintArray arr = env->NewIntArray(static_cast<jsize>(out.size()));
    if (arr) env->SetIntArrayRegion(arr, 0, static_cast<jsize>(out.size()), out.data());
    return arr;
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeSetClipboardRgba(
        JNIEnv* env, jobject, jint w, jint h, jintArray argbPixels) {
    if (w <= 0 || h <= 0 || !argbPixels) return;
    jsize len = env->GetArrayLength(argbPixels);
    jsize expected = static_cast<jsize>(w) * static_cast<jsize>(h);
    if (len < expected) return;
    std::vector<jint> tmp(expected);
    env->GetIntArrayRegion(argbPixels, 0, expected, tmp.data());

    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.clipboard.w = w;
    e.clipboard.h = h;
    e.clipboard.rgba.resize(static_cast<size_t>(expected));
    for (jsize i = 0; i < expected; ++i) {
        e.clipboard.rgba[static_cast<size_t>(i)] = pf::argbToEngine(static_cast<uint32_t>(tmp[i]));
    }
    e.bumpRevision();
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeBeginTransaction(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.commitFloating();
    e.undo.beginTransaction();
}

JNIEXPORT void JNICALL
Java_com_bitnib_studio_engine_NativeEngine_nativeEndTransaction(JNIEnv*, jobject) {
    auto& e = engine();
    std::lock_guard<std::mutex> lock(e.mtx);
    e.undo.endTransaction();
    e.bumpRevision();
}

} // extern "C"
