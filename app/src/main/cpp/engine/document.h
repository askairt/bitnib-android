#pragma once

#include <cstdint>
#include <string>
#include <unordered_map>
#include <vector>

namespace pf {

// Pixel representation in memory is little-endian 0xAABBGGRR (bytes: R, G, B, A),
// matching OpenGL GL_RGBA/GL_UNSIGNED_BYTE and Android Bitmap.copyPixelsFromBuffer.
inline constexpr uint32_t packRgba(uint8_t r, uint8_t g, uint8_t b, uint8_t a) {
    return (static_cast<uint32_t>(a) << 24) |
           (static_cast<uint32_t>(b) << 16) |
           (static_cast<uint32_t>(g) << 8) |
           static_cast<uint32_t>(r);
}

inline constexpr uint8_t rgbaR(uint32_t c) { return static_cast<uint8_t>(c & 0xFFu); }
inline constexpr uint8_t rgbaG(uint32_t c) { return static_cast<uint8_t>((c >> 8) & 0xFFu); }
inline constexpr uint8_t rgbaB(uint32_t c) { return static_cast<uint8_t>((c >> 16) & 0xFFu); }
inline constexpr uint8_t rgbaA(uint32_t c) { return static_cast<uint8_t>((c >> 24) & 0xFFu); }

// Convert between Android ARGB (0xAARRGGBB) and engine ABGR (0xAABBGGRR).
inline constexpr uint32_t argbToEngine(uint32_t argb) {
    return (argb & 0xFF00FF00u) |
           ((argb & 0x00FF0000u) >> 16) |
           ((argb & 0x000000FFu) << 16);
}

inline constexpr uint32_t engineToArgb(uint32_t abgr) {
    return argbToEngine(abgr);
}

enum class ColorMode : int {
    RGBA = 0,
    INDEXED = 1
};

enum class BlendMode : uint16_t {
    NORMAL = 0,
    MULTIPLY = 1,
    SCREEN = 2,
    OVERLAY = 3,
    DARKEN = 4,
    LIGHTEN = 5,
    ADDITION = 14
};

struct Cel {
    int x = 0;
    int y = 0;
    int w = 0;
    int h = 0;
    uint8_t opacity = 255;
    int linkedFrame = -1; // >= 0 if linked to another frame's cel on the same layer
    std::vector<uint32_t> rgba;
    std::vector<uint8_t> indexed;

    bool isEmpty() const { return w <= 0 || h <= 0; }
};

struct Layer {
    std::string name;
    bool visible = true;
    uint8_t opacity = 255;
    BlendMode blendMode = BlendMode::NORMAL;
    bool isGroup = false;
    uint16_t childLevel = 0;
    uint16_t flags = 3; // 1 = visible, 2 = editable
};

struct Frame {
    int durationMs = 100;
    // Keyed by layer index
    std::unordered_map<int, Cel> cels;
};

struct Tag {
    std::string name;
    int fromFrame = 0;
    int toFrame = 0;
    uint8_t direction = 0; // 0=Forward, 1=Reverse, 2=Ping-pong
    uint32_t color = 0xFFFFFFFFu;
};

struct RawChunk {
    uint16_t type = 0;
    int frameIndex = -1; // -1 if document/header level
    std::vector<uint8_t> data;
};

struct FloatingSelection {
    bool active = false;
    int frameIdx = 0;
    int layerIdx = 0;
    int origX = 0;
    int origY = 0;
    int origW = 0;
    int origH = 0;
    std::vector<uint8_t> origMask;   // origW * origH (1 = lifted from orig rect)
    int baseW = 0;
    int baseH = 0;
    std::vector<uint32_t> basePixels; // baseW * baseH (unrotated base for clean repeated rotation)
    int curX = 0;
    int curY = 0;
    int w = 0;
    int h = 0;
    float rotationDeg = 0.0f;
    bool transformed = false;
    std::vector<uint32_t> pixels;     // w * h (0xAABBGGRR)
};

class SpriteDocument {
public:
    int width = 32;
    int height = 32;
    ColorMode colorMode = ColorMode::RGBA;
    uint8_t transparentIndex = 0;

    std::vector<uint32_t> palette; // stored as 0xAABBGGRR
    std::vector<Layer> layers;
    std::vector<Frame> frames;
    std::vector<Tag> tags;
    std::vector<RawChunk> rawChunks;

    int activeLayer = 0;
    int activeFrame = 0;

    SpriteDocument() { reset(32, 32, ColorMode::RGBA); }

    void reset(int w, int h, ColorMode mode);
    void initDefaultPalette();

    // Resolves linked cels if present; returns nullptr if no cel exists at (frameIdx, layerIdx).
    const Cel* resolveCel(int frameIdx, int layerIdx) const;
    // Ensures an owned full-canvas cel exists at (frameIdx, layerIdx), detaching link if needed.
    Cel& ensureEditableCel(int frameIdx, int layerIdx);

    uint32_t getCelPixelRgba(const Cel& cel, int x, int y) const;
    void setCelPixelRgba(Cel& cel, int x, int y, uint32_t abgr);

    uint8_t findNearestPaletteIndex(uint32_t abgr) const;
    int findPaletteIndexExact(uint32_t abgr) const;

    std::string toInfoJson() const;
};

} // namespace pf
