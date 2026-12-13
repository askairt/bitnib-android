#include "voxel_palette.h"

#include <algorithm>
#include <cmath>

namespace bv {
namespace {

uint32_t hsvToRgb(float h, float s, float v) {
    const float hh = (h - std::floor(h)) * 6.0f;
    const int sector = static_cast<int>(hh) % 6;
    const float f = hh - std::floor(hh);
    const float p = v * (1.0f - s);
    const float q = v * (1.0f - s * f);
    const float t = v * (1.0f - s * (1.0f - f));
    float rf = 0.0f, gf = 0.0f, bf = 0.0f;
    switch (sector) {
        case 0: rf = v; gf = t; bf = p; break;
        case 1: rf = q; gf = v; bf = p; break;
        case 2: rf = p; gf = v; bf = t; break;
        case 3: rf = p; gf = q; bf = v; break;
        case 4: rf = t; gf = p; bf = v; break;
        default: rf = v; gf = p; bf = q; break;
    }
    auto toByte = [](float value) {
        return static_cast<uint8_t>(std::lround(std::clamp(value, 0.0f, 1.0f) * 255.0f));
    };
    return palettePackRgba(toByte(rf), toByte(gf), toByte(bf), 255);
}

float colorDistanceSq(uint32_t a, uint32_t b) {
    const float dr = static_cast<float>(paletteR(a)) - static_cast<float>(paletteR(b));
    const float dg = static_cast<float>(paletteG(a)) - static_cast<float>(paletteG(b));
    const float db = static_cast<float>(paletteB(a)) - static_cast<float>(paletteB(b));
    return dr * dr + dg * dg + db * db;
}

// ~14/255 RMS per channel: below this an imported colour is indistinguishable
// from the ramp entry it matched, so the palette is not grown for it.
constexpr float kImportReuseDistanceSq = 3.0f * 14.0f * 14.0f;

} // namespace

VoxelPalette::VoxelPalette() : materials_(kPaletteSize) {
    resetToDefaults();
}

void VoxelPalette::resetToDefaults() {
    materials_.assign(kPaletteSize, VoxelMaterial{});
    activeSlot_ = 6;

    auto setSlot = [this](int slot, uint32_t rgb, MaterialType type, float roughness,
                          float metallic, float emission, float opacity, float ior) {
        if (slot <= 0 || slot >= kPaletteSize) return;
        VoxelMaterial& m = materials_[static_cast<size_t>(slot)];
        m.rgba = palettePackRgba(static_cast<uint8_t>((rgb >> 16) & 0xFFu),
                                 static_cast<uint8_t>((rgb >> 8) & 0xFFu),
                                 static_cast<uint8_t>(rgb & 0xFFu), 255);
        m.type = type;
        m.roughness = roughness;
        m.metallic = metallic;
        m.emission = emission;
        m.opacity = opacity;
        m.ior = ior;
    };

    // Slot 0 stays fully transparent: it is the "no voxel" value.
    materials_[0] = VoxelMaterial{0x00000000u, MaterialType::MATTE, 1.0f, 0.0f, 0.0f, 0.0f, 1.0f};

    // Bitnib orange ramp, anchored on the app accent #FF6B4A.
    const uint32_t orange[8] = {0x4A1A10, 0x6E2A18, 0x93381D, 0xB84A26,
                                0xD95C34, 0xFF6B4A, 0xFF9168, 0xFFC0A0};
    // Coral / red.
    const uint32_t coral[8] = {0x5C0F1B, 0x8A1526, 0xB31D33, 0xD92B44,
                               0xF2455E, 0xFF6E82, 0xFF9AA8, 0xFFC4CC};
    // Earth and wood.
    const uint32_t earth[8] = {0x3B2A1A, 0x55402A, 0x6F5539, 0x8C6B4A,
                               0xAA855F, 0xC7A177, 0xDFBE98, 0xF2DCC0};
    // Foliage.
    const uint32_t green[8] = {0x14301C, 0x1E4A28, 0x2A6636, 0x388447,
                               0x4AA35C, 0x6BC078, 0x97D89F, 0xC6EFC9};
    // Teal / cyan.
    const uint32_t teal[8] = {0x0B2E33, 0x104A52, 0x176771, 0x1F8691,
                              0x2AA5B0, 0x4EC4CE, 0x84DCE3, 0xBCEFF3};
    // Sky and denim blues.
    const uint32_t blue[8] = {0x111C3D, 0x1A2C5E, 0x244080, 0x2F57A3,
                              0x3E72C4, 0x6393DD, 0x96B7EC, 0xC9DAF7};
    // Violet / magenta.
    const uint32_t violet[8] = {0x2A1240, 0x401D60, 0x592B80, 0x733CA0,
                                0x8F55BE, 0xAC7AD6, 0xC9A4E8, 0xE3CDF5};
    // Neutral ramp from near-black to paper white.
    const uint32_t gray[8] = {0x101216, 0x1E222A, 0x2E3440, 0x424B5A,
                              0x5C6675, 0x7D8797, 0xA5AEBB, 0xD3D9E1};
    // Skin tones.
    const uint32_t skin[8] = {0x3A2418, 0x5A3826, 0x7C4E33, 0x9E6646,
                              0xBE835E, 0xD9A47C, 0xEDC09C, 0xFAE0C8};

    const uint32_t* ramps[9] = {orange, coral, earth, green, teal, blue, violet, gray, skin};
    int slot = 1;
    for (const uint32_t* ramp : ramps) {
        for (int i = 0; i < 8; ++i) {
            const float roughness = 0.72f + 0.05f * static_cast<float>(i % 3);
            setSlot(slot++, ramp[i], MaterialType::MATTE, roughness, 0.0f, 0.0f, 1.0f, 1.45f);
        }
    }

    // 73..76 metal: steel, gold, copper, dark iron.
    setSlot(73, 0xB8C0C8, MaterialType::METAL, 0.24f, 1.0f, 0.0f, 1.0f, 1.6f);
    setSlot(74, 0xE0B24A, MaterialType::METAL, 0.30f, 1.0f, 0.0f, 1.0f, 1.6f);
    setSlot(75, 0xC47444, MaterialType::METAL, 0.36f, 1.0f, 0.0f, 1.0f, 1.6f);
    setSlot(76, 0x4A4F57, MaterialType::METAL, 0.55f, 1.0f, 0.0f, 1.0f, 1.6f);

    // 77..80 glass: clear, blue tint, green tint, frosted.
    setSlot(77, 0xE8F6FF, MaterialType::GLASS, 0.05f, 0.0f, 0.0f, 0.22f, 1.50f);
    setSlot(78, 0x9AD8F5, MaterialType::GLASS, 0.06f, 0.0f, 0.0f, 0.34f, 1.52f);
    setSlot(79, 0xA8F0C8, MaterialType::GLASS, 0.06f, 0.0f, 0.0f, 0.32f, 1.52f);
    setSlot(80, 0xF0E2C0, MaterialType::GLASS, 0.62f, 0.0f, 0.0f, 0.58f, 1.44f);

    // 81..83 water: shallow, deep, tropical.
    setSlot(81, 0x4FA9E8, MaterialType::WATER, 0.08f, 0.0f, 0.0f, 0.52f, 1.33f);
    setSlot(82, 0x1E5FA8, MaterialType::WATER, 0.08f, 0.0f, 0.0f, 0.72f, 1.33f);
    setSlot(83, 0x38D6C8, MaterialType::WATER, 0.08f, 0.0f, 0.0f, 0.46f, 1.33f);

    // 84..87 emissive: lamp, cyan glow, neon magenta, lava.
    setSlot(84, 0xFFD98A, MaterialType::EMISSIVE, 0.4f, 0.0f, 1.0f, 1.0f, 1.45f);
    setSlot(85, 0x7FE9FF, MaterialType::EMISSIVE, 0.4f, 0.0f, 1.0f, 1.0f, 1.45f);
    setSlot(86, 0xFF5FD2, MaterialType::EMISSIVE, 0.4f, 0.0f, 0.9f, 1.0f, 1.45f);
    setSlot(87, 0xFF7A2A, MaterialType::EMISSIVE, 0.5f, 0.0f, 1.0f, 1.0f, 1.45f);

    // 88..255: 56 hues x 3 value steps so the tail of the strip stays pickable.
    for (int i = 0; i < 168; ++i) {
        const int hueIndex = i % 56;
        const int level = i / 56;
        const float value = (level == 0) ? 0.46f : (level == 1 ? 0.72f : 0.96f);
        setSlot(88 + i, hsvToRgb(static_cast<float>(hueIndex) / 56.0f, 0.62f, value),
                MaterialType::MATTE, 0.8f, 0.0f, 0.0f, 1.0f, 1.45f);
    }
}

const VoxelMaterial& VoxelPalette::material(int slot) const {
    static const VoxelMaterial kEmpty{0x00000000u, MaterialType::MATTE, 1.0f, 0.0f, 0.0f, 0.0f, 1.0f};
    if (slot < 0 || slot >= kPaletteSize) return kEmpty;
    return materials_[static_cast<size_t>(slot)];
}

void VoxelPalette::setMaterial(int slot, const VoxelMaterial& material) {
    if (slot <= 0 || slot >= kPaletteSize) return;
    materials_[static_cast<size_t>(slot)] = material;
}

void VoxelPalette::clearSlot(int slot) {
    if (slot <= 0 || slot >= kPaletteSize) return;
    materials_[static_cast<size_t>(slot)] = VoxelMaterial{};
}

MaterialType VoxelPalette::typeOf(int slot) const { return material(slot).type; }

bool VoxelPalette::isTranslucent(int slot) const { return isTranslucentMaterial(typeOf(slot)); }

uint8_t VoxelPalette::slotForRgba(uint32_t rgba) const {
    uint8_t best = 0;
    float bestDistance = colorDistanceSq(rgba, materials_[1].rgba);
    for (int slot = 1; slot < kPaletteSize; ++slot) {
        const float distance = colorDistanceSq(rgba, materials_[static_cast<size_t>(slot)].rgba);
        if (distance < bestDistance) {
            bestDistance = distance;
            best = static_cast<uint8_t>(slot);
        }
    }
    return best;
}

uint8_t VoxelPalette::ensureSlotForRgba(uint32_t rgba, bool* created) {
    if (created) *created = false;
    if (paletteA(rgba) == 0) return 0;

    uint8_t best = 1;
    float bestDistance = colorDistanceSq(rgba, materials_[1].rgba);
    for (int slot = 1; slot < kPaletteSize; ++slot) {
        const uint32_t candidate = materials_[static_cast<size_t>(slot)].rgba;
        if (candidate == rgba) return static_cast<uint8_t>(slot);
        const float distance = colorDistanceSq(rgba, candidate);
        if (distance < bestDistance) {
            bestDistance = distance;
            best = static_cast<uint8_t>(slot);
        }
    }
    if (bestDistance <= kImportReuseDistanceSq) return best;

    for (int slot = 1; slot < kPaletteSize; ++slot) {
        VoxelMaterial& material = materials_[static_cast<size_t>(slot)];
        if (paletteA(material.rgba) != 0) continue;
        material = VoxelMaterial{};
        material.rgba = rgba;
        material.type = MaterialType::MATTE;
        material.roughness = 0.8f;
        material.opacity = 1.0f;
        if (created) *created = true;
        return static_cast<uint8_t>(slot);
    }
    return best;
}

void VoxelPalette::setActiveSlot(int slot) {
    if (slot <= 0 || slot >= kPaletteSize) return;
    activeSlot_ = slot;
}

void VoxelPalette::buildLut(std::vector<uint8_t>& out) const {
    out.resize(static_cast<size_t>(kLutBytes));
    auto toByte = [](float value) {
        return static_cast<uint8_t>(std::lround(std::clamp(value, 0.0f, 1.0f) * 255.0f));
    };
    for (int slot = 0; slot < kPaletteSize; ++slot) {
        const VoxelMaterial& m = materials_[static_cast<size_t>(slot)];
        const size_t base = static_cast<size_t>(slot) * 4;
        out[base + 0] = paletteR(m.rgba);
        out[base + 1] = paletteG(m.rgba);
        out[base + 2] = paletteB(m.rgba);
        out[base + 3] = paletteA(m.rgba);

        const size_t params = static_cast<size_t>(kLutWidth * 4) + base;
        out[params + 0] = toByte(m.roughness);
        out[params + 1] = toByte(m.metallic);
        out[params + 2] = toByte(m.emission);
        out[params + 3] = toByte(m.opacity);

        const size_t type = static_cast<size_t>(2 * kLutWidth * 4) + base;
        out[type + 0] = static_cast<uint8_t>(m.type);
        out[type + 1] = 0;
        out[type + 2] = 0;
        out[type + 3] = 255;
    }
}

} // namespace bv
