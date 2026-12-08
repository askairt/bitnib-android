#pragma once

#include "document.h"
#include <vector>

namespace pf {

// Composites all visible layers of `frameIdx` into `outRgba` (width * height, 0xAABBGGRR).
// When `onionSkin` is true, tints frameIdx-1 (cool blue) and frameIdx+1 (warm coral) underneath.
void compositeFrame(const SpriteDocument& doc,
                    int frameIdx,
                    bool onionSkin,
                    std::vector<uint32_t>& outRgba);

// Alpha-composites a single source pixel over destination using the given BlendMode & opacity (0..255).
uint32_t blendPixel(uint32_t dst, uint32_t src, BlendMode mode, uint8_t opacity);

} // namespace pf
