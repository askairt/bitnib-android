#pragma once

#include "document.h"
#include <vector>

namespace pf {

// Composites all visible layers of `frameIdx` into `outRgba` (width * height, 0xAABBGGRR).
// onionMode: 0 = off, 1 = previous ghost frame only, 2 = previous + next onion skin.
void compositeFrame(const SpriteDocument& doc,
                    int frameIdx,
                    int onionMode,
                    std::vector<uint32_t>& outRgba);

// Alpha-composites a single source pixel over destination using the given BlendMode & opacity (0..255).
uint32_t blendPixel(uint32_t dst, uint32_t src, BlendMode mode, uint8_t opacity);

} // namespace pf
