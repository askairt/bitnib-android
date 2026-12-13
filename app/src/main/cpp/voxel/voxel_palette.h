#pragma once

#include <cstdint>
#include <vector>

namespace bv {

enum class MaterialType : uint8_t {
    MATTE = 0,
    METAL = 1,
    GLASS = 2,
    WATER = 3,
    EMISSIVE = 4,
};

inline constexpr int kMaterialTypeCount = 5;
inline constexpr int kPaletteSize = 256;   // slot 0 is the empty cell
inline constexpr int kPaletteSlots = 255;  // usable material slots 1..255

inline bool isTranslucentMaterial(MaterialType type) {
    return type == MaterialType::GLASS || type == MaterialType::WATER;
}

// Palette colours use the same little-endian 0xAABBGGRR packing as the sprite
// engine, which is the byte order GL_RGBA/GL_UNSIGNED_BYTE expects.
inline constexpr uint32_t palettePackRgba(uint8_t r, uint8_t g, uint8_t b, uint8_t a) {
    return (static_cast<uint32_t>(a) << 24) | (static_cast<uint32_t>(b) << 16) |
           (static_cast<uint32_t>(g) << 8) | static_cast<uint32_t>(r);
}

inline constexpr uint8_t paletteR(uint32_t c) { return static_cast<uint8_t>(c & 0xFFu); }
inline constexpr uint8_t paletteG(uint32_t c) { return static_cast<uint8_t>((c >> 8) & 0xFFu); }
inline constexpr uint8_t paletteB(uint32_t c) { return static_cast<uint8_t>((c >> 16) & 0xFFu); }
inline constexpr uint8_t paletteA(uint32_t c) { return static_cast<uint8_t>((c >> 24) & 0xFFu); }

inline constexpr uint32_t argbToPaletteRgba(uint32_t argb) {
    return (argb & 0xFF00FF00u) | ((argb & 0x00FF0000u) >> 16) | ((argb & 0x000000FFu) << 16);
}
inline constexpr uint32_t paletteRgbaToArgb(uint32_t rgba) { return argbToPaletteRgba(rgba); }

struct VoxelMaterial {
    uint32_t rgba = 0xFFFFFFFFu;
    MaterialType type = MaterialType::MATTE;
    float roughness = 0.85f;
    float metallic = 0.0f;
    float emission = 0.0f;
    float opacity = 1.0f;
    float ior = 1.45f;
};

class VoxelPalette {
public:
    static constexpr int kLutWidth = 256;
    // Three rows: 0 = straight RGBA colour, 1 = (roughness, metallic, emission,
    // opacity), 2 = material type in .r. The material type lets the Phase 3
    // shader branch glass against water without a second texture binding.
    static constexpr int kLutHeight = 3;
    static constexpr int kLutBytes = kLutWidth * kLutHeight * 4;

    VoxelPalette();

    void resetToDefaults();

    const VoxelMaterial& material(int slot) const;
    void setMaterial(int slot, const VoxelMaterial& material);
    void clearSlot(int slot);

    MaterialType typeOf(int slot) const;
    bool isTranslucent(int slot) const;

    // Nearest palette entry by RGB distance, ignoring slot 0.
    uint8_t slotForRgba(uint32_t rgba) const;

    // Import path for colours that arrive from outside the palette (sprites,
    // images). Prefers an exact match, then the nearest entry when it is already
    // close enough to be indistinguishable, then a free slot, and only reuses the
    // nearest entry as a last resort. Fully transparent colours return slot 0.
    // `created` reports whether a palette entry was written.
    uint8_t ensureSlotForRgba(uint32_t rgba, bool* created = nullptr);

    int activeSlot() const { return activeSlot_; }
    void setActiveSlot(int slot);

    // Uploaded once as a 256x3 GL_RGBA8 LUT; materials are then a vertex attribute.
    void buildLut(std::vector<uint8_t>& out) const;

private:
    std::vector<VoxelMaterial> materials_;
    int activeSlot_ = 6;
};

} // namespace bv
