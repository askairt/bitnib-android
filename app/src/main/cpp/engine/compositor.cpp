#include "compositor.h"

#include <algorithm>
#include <cmath>

namespace pf {

namespace {

inline uint8_t mul255(uint8_t a, uint8_t b) {
    int t = static_cast<int>(a) * static_cast<int>(b) + 128;
    return static_cast<uint8_t>((t + (t >> 8)) >> 8);
}

uint8_t blendChannel(uint8_t d, uint8_t s, BlendMode mode) {
    switch (mode) {
        case BlendMode::MULTIPLY:
            return mul255(d, s);
        case BlendMode::SCREEN:
            return static_cast<uint8_t>(255 - mul255(255 - d, 255 - s));
        case BlendMode::OVERLAY:
            if (d < 128) return static_cast<uint8_t>(std::min(255, 2 * mul255(d, s)));
            return static_cast<uint8_t>(255 - std::min(255, 2 * mul255(255 - d, 255 - s)));
        case BlendMode::DARKEN:
            return std::min(d, s);
        case BlendMode::LIGHTEN:
            return std::max(d, s);
        case BlendMode::ADDITION:
            return static_cast<uint8_t>(std::min(255, static_cast<int>(d) + static_cast<int>(s)));
        case BlendMode::NORMAL:
        default:
            return s;
    }
}

void compositeLayersOnly(const SpriteDocument& doc,
                         int frameIdx,
                         std::vector<uint32_t>& outRgba,
                         const FloatingSelection* floating = nullptr) {
    const int w = doc.width;
    const int h = doc.height;
    outRgba.assign(static_cast<size_t>(w) * h, 0u);
    if (frameIdx < 0 || frameIdx >= static_cast<int>(doc.frames.size())) return;

    // Track group visibility hierarchy via childLevel
    bool hiddenGroupActive = false;
    uint16_t hiddenGroupLevel = 0;

    for (int li = 0; li < static_cast<int>(doc.layers.size()); ++li) {
        const Layer& layer = doc.layers[li];
        if (hiddenGroupActive) {
            if (layer.childLevel > hiddenGroupLevel) {
                continue;
            }
            hiddenGroupActive = false;
        }
        if (!layer.visible) {
            if (layer.isGroup) {
                hiddenGroupActive = true;
                hiddenGroupLevel = layer.childLevel;
            }
            continue;
        }
        if (layer.isGroup) continue;

        const Cel* cel = doc.resolveCel(frameIdx, li);
        const bool hasFloating = (floating && floating->active &&
                                  floating->frameIdx == frameIdx &&
                                  floating->layerIdx == li &&
                                  floating->w > 0 && floating->h > 0);
        if ((!cel || cel->isEmpty()) && !hasFloating) continue;

        uint8_t combinedOpacity = mul255(layer.opacity, cel ? cel->opacity : 255);
        if (combinedOpacity == 0) continue;

        if (cel && !cel->isEmpty()) {
            const int x0 = std::max(0, cel->x);
            const int y0 = std::max(0, cel->y);
            const int x1 = std::min(w, cel->x + cel->w);
            const int y1 = std::min(h, cel->y + cel->h);

            for (int y = y0; y < y1; ++y) {
                size_t rowOffset = static_cast<size_t>(y) * w;
                for (int x = x0; x < x1; ++x) {
                    if (hasFloating) {
                        int fx = x - floating->origX;
                        int fy = y - floating->origY;
                        if (fx >= 0 && fy >= 0 && fx < floating->origW && fy < floating->origH) {
                            size_t fIdx = static_cast<size_t>(fy) * floating->origW + fx;
                            if (fIdx < floating->origMask.size() && floating->origMask[fIdx] != 0) {
                                continue;
                            }
                        }
                    }
                    uint32_t src = doc.getCelPixelRgba(*cel, x, y);
                    if (rgbaA(src) == 0) continue;
                    outRgba[rowOffset + x] =
                        blendPixel(outRgba[rowOffset + x], src, layer.blendMode, combinedOpacity);
                }
            }
        }

        if (hasFloating) {
            const int fx0 = std::max(0, floating->curX);
            const int fy0 = std::max(0, floating->curY);
            const int fx1 = std::min(w, floating->curX + floating->w);
            const int fy1 = std::min(h, floating->curY + floating->h);

            for (int y = fy0; y < fy1; ++y) {
                size_t rowOffset = static_cast<size_t>(y) * w;
                int ly = y - floating->curY;
                for (int x = fx0; x < fx1; ++x) {
                    int lx = x - floating->curX;
                    size_t pIdx = static_cast<size_t>(ly) * floating->w + lx;
                    if (pIdx >= floating->pixels.size()) continue;
                    uint32_t src = floating->pixels[pIdx];
                    if (rgbaA(src) == 0) continue;
                    outRgba[rowOffset + x] =
                        blendPixel(outRgba[rowOffset + x], src, layer.blendMode, combinedOpacity);
                }
            }
        }
    }
}

void blendTintedBuffer(std::vector<uint32_t>& dst,
                       const std::vector<uint32_t>& src,
                       uint8_t tintR,
                       uint8_t tintG,
                       uint8_t tintB,
                       uint8_t alphaScale) {
    for (size_t i = 0; i < dst.size() && i < src.size(); ++i) {
        uint32_t sp = src[i];
        uint8_t sa = rgbaA(sp);
        if (sa == 0) continue;
        uint8_t r = static_cast<uint8_t>((rgbaR(sp) + tintR) / 2);
        uint8_t g = static_cast<uint8_t>((rgbaG(sp) + tintG) / 2);
        uint8_t b = static_cast<uint8_t>((rgbaB(sp) + tintB) / 2);
        uint32_t tinted = packRgba(r, g, b, sa);
        dst[i] = blendPixel(dst[i], tinted, BlendMode::NORMAL, alphaScale);
    }
}

} // namespace

uint32_t blendPixel(uint32_t dst, uint32_t src, BlendMode mode, uint8_t opacity) {
    uint8_t sa = mul255(rgbaA(src), opacity);
    if (sa == 0) return dst;

    uint8_t da = rgbaA(dst);
    uint8_t sr = rgbaR(src);
    uint8_t sg = rgbaG(src);
    uint8_t sb = rgbaB(src);

    if (da == 0) {
        return packRgba(sr, sg, sb, sa);
    }

    uint8_t dr = rgbaR(dst);
    uint8_t dg = rgbaG(dst);
    uint8_t db = rgbaB(dst);

    uint8_t br = blendChannel(dr, sr, mode);
    uint8_t bg = blendChannel(dg, sg, mode);
    uint8_t bb = blendChannel(db, sb, mode);

    // Porter-Duff SrcOver with premultiplied math
    float sf = sa / 255.0f;
    float df = da / 255.0f;
    float outA = sf + df * (1.0f - sf);
    if (outA <= 0.0001f) return 0u;

    float invOutA = 1.0f / outA;
    auto mix = [&](uint8_t bVal, uint8_t dVal) -> uint8_t {
        float c = (sf * (bVal / 255.0f) + (1.0f - sf) * df * (dVal / 255.0f)) * invOutA;
        return static_cast<uint8_t>(std::clamp(std::lround(c * 255.0f), 0L, 255L));
    };

    return packRgba(mix(br, dr), mix(bg, dg), mix(bb, db),
                    static_cast<uint8_t>(std::clamp(std::lround(outA * 255.0f), 0L, 255L)));
}

void compositeFrame(const SpriteDocument& doc,
                    int frameIdx,
                    int onionMode,
                    std::vector<uint32_t>& outRgba,
                    const FloatingSelection* floating) {
    if (onionMode <= 0 || doc.frames.size() <= 1) {
        compositeLayersOnly(doc, frameIdx, outRgba, floating);
        return;
    }

    std::vector<uint32_t> scratch;
    outRgba.assign(static_cast<size_t>(doc.width) * doc.height, 0u);

    if (frameIdx > 0) {
        compositeLayersOnly(doc, frameIdx - 1, scratch);
        blendTintedBuffer(outRgba, scratch, 56, 189, 248, onionMode == 1 ? 92 : 72); // cool cyan-blue previous ghost
    }
    if (onionMode >= 2 && frameIdx + 1 < static_cast<int>(doc.frames.size())) {
        compositeLayersOnly(doc, frameIdx + 1, scratch);
        blendTintedBuffer(outRgba, scratch, 255, 107, 74, 58); // warm coral next
    }

    compositeLayersOnly(doc, frameIdx, scratch, floating);
    for (size_t i = 0; i < outRgba.size(); ++i) {
        if (rgbaA(scratch[i]) > 0) {
            outRgba[i] = blendPixel(outRgba[i], scratch[i], BlendMode::NORMAL, 255);
        }
    }
}

} // namespace pf
