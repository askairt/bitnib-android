#pragma once

#include <cstdint>
#include <cstddef>
#include <vector>

#include "voxel_palette.h"
#include "voxel_volume.h"

namespace bv {

// MagicaVoxel .vox binary codec (VOX format version 150).
//
// Axis mapping: MagicaVoxel is Z-up while Bitnib Voxel is Y-up, so a Bitnib
// cell (x, y, z) is stored as MagicaVoxel (x, z, y) and read back the same way.
// `SIZE` therefore carries (width, depth, height) in MagicaVoxel order.

// Serializes the whole volume and palette into a .vox byte stream: `VOX ` + 150,
// a `MAIN` container holding `SIZE`, `XYZI`, `RGBA` (256 entries) and one `MATL`
// chunk per used palette slot.
std::vector<uint8_t> saveVox(const VoxelVolume& volume, const VoxelPalette& palette);

// Parses a .vox byte stream into `volume` and `palette`, replacing both.
// Dimensions are clamped to kMaxVolumeDim; unknown chunks (`PACK`, `nTRN`,
// `nGRP`, `nSHP`, `LAYR`, `rOBJ`, `rCAM`, `NOTE`, `IMAP`) are skipped by their
// declared content + children sizes. Returns false on a malformed stream.
bool loadVox(const uint8_t* data, size_t size, VoxelVolume& volume, VoxelPalette& palette);

// MagicaVoxel's built-in default palette, 256 entries packed 0xRRGGBBAA, used
// when a file has no `RGBA` chunk.
const uint32_t* defaultVoxPalette();

} // namespace bv
