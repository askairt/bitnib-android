#pragma once

#include "document.h"
#include <cstdint>
#include <vector>

namespace pf {

// Parses .ase / .aseprite bytes into `doc`. Unknown chunks are preserved in `doc.rawChunks`.
bool loadAsepriteBytes(const uint8_t* data, size_t size, SpriteDocument& doc);

// Serializes `doc` (including preserved `rawChunks`) into valid .aseprite binary bytes.
std::vector<uint8_t> saveAsepriteBytes(const SpriteDocument& doc);

} // namespace pf
