#include "document.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <sstream>

namespace pf {

namespace {
// Endesga-32 palette in 0xRRGGBB
constexpr uint32_t kEndesga32[] = {
    0x000000, 0xbe4a2f, 0xd77643, 0xead4aa, 0xe4a672, 0xb86f50, 0x733e39, 0x3e2731,
    0xa22633, 0xe43b44, 0xf77622, 0xfeae34, 0xfee761, 0x63c74d, 0x3e8948, 0x265c42,
    0x193c3e, 0x124e89, 0x0099db, 0x2ce8f5, 0xffffff, 0xc0cbdc, 0x8b9bb4, 0x5a6988,
    0x3a4466, 0x262b44, 0x181425, 0xff0044, 0x68386c, 0xb55088, 0xf6757a, 0xe8b796
};
} // namespace

void SpriteDocument::initDefaultPalette() {
    palette.clear();
    palette.reserve(32);
    for (uint32_t rgb : kEndesga32) {
        uint8_t r = static_cast<uint8_t>((rgb >> 16) & 0xFF);
        uint8_t g = static_cast<uint8_t>((rgb >> 8) & 0xFF);
        uint8_t b = static_cast<uint8_t>(rgb & 0xFF);
        uint8_t a = (rgb == 0x000000 && colorMode == ColorMode::INDEXED) ? 0 : 255;
        palette.push_back(packRgba(r, g, b, a));
    }
}

void SpriteDocument::reset(int w, int h, ColorMode mode) {
    width = std::clamp(w, 1, 2048);
    height = std::clamp(h, 1, 2048);
    colorMode = mode;
    transparentIndex = 0;
    initDefaultPalette();

    layers.clear();
    Layer baseLayer;
    baseLayer.name = "Layer 1";
    baseLayer.visible = true;
    baseLayer.opacity = 255;
    baseLayer.blendMode = BlendMode::NORMAL;
    baseLayer.flags = 3;
    layers.push_back(baseLayer);

    frames.clear();
    Frame f0;
    f0.durationMs = 100;
    frames.push_back(std::move(f0));

    tags.clear();
    rawChunks.clear();
    activeLayer = 0;
    activeFrame = 0;
}

const Cel* SpriteDocument::resolveCel(int frameIdx, int layerIdx) const {
    if (frameIdx < 0 || frameIdx >= static_cast<int>(frames.size())) return nullptr;
    if (layerIdx < 0 || layerIdx >= static_cast<int>(layers.size())) return nullptr;

    int curFrame = frameIdx;
    for (int depth = 0; depth < 64; ++depth) {
        const auto& cels = frames[curFrame].cels;
        auto it = cels.find(layerIdx);
        if (it == cels.end()) return nullptr;
        if (it->second.linkedFrame >= 0 &&
            it->second.linkedFrame < static_cast<int>(frames.size()) &&
            it->second.linkedFrame != curFrame) {
            curFrame = it->second.linkedFrame;
            continue;
        }
        return &it->second;
    }
    return nullptr;
}

Cel& SpriteDocument::ensureEditableCel(int frameIdx, int layerIdx) {
    auto& cels = frames[frameIdx].cels;
    auto it = cels.find(layerIdx);
    if (it != cels.end() && it->second.linkedFrame >= 0) {
        const Cel* linked = resolveCel(it->second.linkedFrame, layerIdx);
        Cel copy;
        if (linked) {
            copy = *linked;
        }
        copy.linkedFrame = -1;
        it->second = std::move(copy);
    }

    Cel& cel = cels[layerIdx];
    cel.linkedFrame = -1;
    // Normalize cel to full canvas size for fast random-access painting.
    if (cel.x != 0 || cel.y != 0 || cel.w != width || cel.h != height) {
        if (colorMode == ColorMode::RGBA) {
            std::vector<uint32_t> full(static_cast<size_t>(width) * height, 0u);
            if (!cel.rgba.empty() && cel.w > 0 && cel.h > 0) {
                for (int sy = 0; sy < cel.h; ++sy) {
                    int dy = cel.y + sy;
                    if (dy < 0 || dy >= height) continue;
                    for (int sx = 0; sx < cel.w; ++sx) {
                        int dx = cel.x + sx;
                        if (dx < 0 || dx >= width) continue;
                        full[static_cast<size_t>(dy) * width + dx] =
                            cel.rgba[static_cast<size_t>(sy) * cel.w + sx];
                    }
                }
            }
            cel.rgba = std::move(full);
            cel.indexed.clear();
        } else {
            std::vector<uint8_t> full(static_cast<size_t>(width) * height, transparentIndex);
            if (!cel.indexed.empty() && cel.w > 0 && cel.h > 0) {
                for (int sy = 0; sy < cel.h; ++sy) {
                    int dy = cel.y + sy;
                    if (dy < 0 || dy >= height) continue;
                    for (int sx = 0; sx < cel.w; ++sx) {
                        int dx = cel.x + sx;
                        if (dx < 0 || dx >= width) continue;
                        full[static_cast<size_t>(dy) * width + dx] =
                            cel.indexed[static_cast<size_t>(sy) * cel.w + sx];
                    }
                }
            }
            cel.indexed = std::move(full);
            cel.rgba.clear();
        }
        cel.x = 0;
        cel.y = 0;
        cel.w = width;
        cel.h = height;
    } else {
        if (colorMode == ColorMode::RGBA && cel.rgba.size() != static_cast<size_t>(width) * height) {
            cel.rgba.assign(static_cast<size_t>(width) * height, 0u);
        }
        if (colorMode == ColorMode::INDEXED && cel.indexed.size() != static_cast<size_t>(width) * height) {
            cel.indexed.assign(static_cast<size_t>(width) * height, transparentIndex);
        }
    }
    return cel;
}

uint32_t SpriteDocument::getCelPixelRgba(const Cel& cel, int x, int y) const {
    if (x < cel.x || y < cel.y || x >= cel.x + cel.w || y >= cel.y + cel.h) {
        return 0u;
    }
    size_t idx = static_cast<size_t>(y - cel.y) * cel.w + (x - cel.x);
    if (colorMode == ColorMode::RGBA) {
        return idx < cel.rgba.size() ? cel.rgba[idx] : 0u;
    } else {
        if (idx >= cel.indexed.size()) return 0u;
        uint8_t pIdx = cel.indexed[idx];
        if (pIdx == transparentIndex) return 0u;
        return pIdx < palette.size() ? palette[pIdx] : 0u;
    }
}

void SpriteDocument::setCelPixelRgba(Cel& cel, int x, int y, uint32_t abgr) {
    if (x < 0 || y < 0 || x >= width || y >= height) return;
    if (x < cel.x || y < cel.y || x >= cel.x + cel.w || y >= cel.y + cel.h) return;
    size_t idx = static_cast<size_t>(y - cel.y) * cel.w + (x - cel.x);
    if (colorMode == ColorMode::RGBA) {
        if (idx < cel.rgba.size()) {
            cel.rgba[idx] = abgr;
        }
    } else {
        if (idx < cel.indexed.size()) {
            if (rgbaA(abgr) < 128) {
                cel.indexed[idx] = transparentIndex;
            } else {
                cel.indexed[idx] = findNearestPaletteIndex(abgr);
            }
        }
    }
}

int SpriteDocument::findPaletteIndexExact(uint32_t abgr) const {
    uint32_t targetRgb = abgr & 0x00FFFFFFu;
    for (size_t i = 0; i < palette.size(); ++i) {
        if ((palette[i] & 0x00FFFFFFu) == targetRgb && rgbaA(palette[i]) > 0) {
            return static_cast<int>(i);
        }
    }
    return -1;
}

uint8_t SpriteDocument::findNearestPaletteIndex(uint32_t abgr) const {
    if (palette.empty()) return 0;
    int bestIdx = 0;
    int bestDist = 1 << 30;
    int tr = rgbaR(abgr);
    int tg = rgbaG(abgr);
    int tb = rgbaB(abgr);

    for (size_t i = 0; i < palette.size(); ++i) {
        if (colorMode == ColorMode::INDEXED && static_cast<uint8_t>(i) == transparentIndex) {
            continue;
        }
        uint32_t p = palette[i];
        int dr = tr - rgbaR(p);
        int dg = tg - rgbaG(p);
        int db = tb - rgbaB(p);
        int dist = dr * dr + dg * dg + db * db;
        if (dist < bestDist) {
            bestDist = dist;
            bestIdx = static_cast<int>(i);
        }
    }
    return static_cast<uint8_t>(bestIdx);
}

namespace {
std::string escapeJson(const std::string& s) {
    std::string out;
    out.reserve(s.size() + 8);
    for (char c : s) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default: out += c; break;
        }
    }
    return out;
}

std::string toHexRgb(uint32_t abgr) {
    char buf[16];
    std::snprintf(buf, sizeof(buf), "#%02X%02X%02X%02X",
                  rgbaR(abgr), rgbaG(abgr), rgbaB(abgr), rgbaA(abgr));
    return std::string(buf);
}
} // namespace

std::string SpriteDocument::toInfoJson() const {
    std::ostringstream os;
    os << "{";
    os << "\"width\":" << width << ",";
    os << "\"height\":" << height << ",";
    os << "\"colorMode\":\"" << (colorMode == ColorMode::RGBA ? "rgba" : "indexed") << "\",";
    os << "\"activeLayer\":" << activeLayer << ",";
    os << "\"activeFrame\":" << activeFrame << ",";
    os << "\"frameCount\":" << frames.size() << ",";
    os << "\"layerCount\":" << layers.size() << ",";

    os << "\"layers\":[";
    for (size_t i = 0; i < layers.size(); ++i) {
        if (i > 0) os << ",";
        bool locked = (layers[i].flags & 2) == 0;
        bool collapsed = (layers[i].flags & 32) != 0;
        os << "{\"index\":" << i
           << ",\"name\":\"" << escapeJson(layers[i].name) << "\""
           << ",\"visible\":" << (layers[i].visible ? "true" : "false")
           << ",\"opacity\":" << static_cast<int>(layers[i].opacity)
           << ",\"blendMode\":" << static_cast<int>(layers[i].blendMode)
           << ",\"isGroup\":" << (layers[i].isGroup ? "true" : "false")
           << ",\"locked\":" << (locked ? "true" : "false")
           << ",\"collapsed\":" << (collapsed ? "true" : "false")
           << ",\"childLevel\":" << layers[i].childLevel
           << "}";
    }
    os << "],";

    os << "\"cels\":[";
    bool firstCel = true;
    for (size_t f = 0; f < frames.size(); ++f) {
        for (int li = 0; li < static_cast<int>(layers.size()); ++li) {
            auto it = frames[f].cels.find(li);
            if (it == frames[f].cels.end()) continue;
            const Cel& cel = it->second;
            bool hasPixels = false;
            if (cel.linkedFrame >= 0) {
                hasPixels = true;
            } else if (colorMode == ColorMode::RGBA) {
                for (uint32_t p : cel.rgba) {
                    if (rgbaA(p) > 0) {
                        hasPixels = true;
                        break;
                    }
                }
            } else {
                for (uint8_t idx : cel.indexed) {
                    if (idx != transparentIndex) {
                        hasPixels = true;
                        break;
                    }
                }
            }
            if (!firstCel) os << ",";
            firstCel = false;
            os << "{\"layer\":" << li
               << ",\"frame\":" << f
               << ",\"linkedFrame\":" << cel.linkedFrame
               << ",\"hasPixels\":" << (hasPixels ? "true" : "false")
               << "}";
        }
    }
    os << "],";

    os << "\"frames\":[";
    for (size_t i = 0; i < frames.size(); ++i) {
        if (i > 0) os << ",";
        os << "{\"index\":" << i << ",\"durationMs\":" << frames[i].durationMs << "}";
    }
    os << "],";

    os << "\"tags\":[";
    for (size_t i = 0; i < tags.size(); ++i) {
        if (i > 0) os << ",";
        os << "{\"name\":\"" << escapeJson(tags[i].name) << "\""
           << ",\"from\":" << tags[i].fromFrame
           << ",\"to\":" << tags[i].toFrame
           << ",\"direction\":" << static_cast<int>(tags[i].direction) << "}";
    }
    os << "],";

    os << "\"palette\":[";
    for (size_t i = 0; i < palette.size(); ++i) {
        if (i > 0) os << ",";
        os << "\"" << toHexRgb(palette[i]) << "\"";
    }
    os << "]";
    os << "}";
    return os.str();
}

} // namespace pf
