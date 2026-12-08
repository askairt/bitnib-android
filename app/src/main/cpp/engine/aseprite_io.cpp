#include "aseprite_io.h"

#include <algorithm>
#include <cstring>
#include <zlib.h>

namespace pf {

namespace {

class ByteReader {
public:
    ByteReader(const uint8_t* data, size_t size) : data_(data), size_(size) {}

    bool canRead(size_t n) const { return pos_ + n <= size_; }
    size_t pos() const { return pos_; }
    void seek(size_t p) { pos_ = std::min(p, size_); }
    void skip(size_t n) { pos_ = std::min(pos_ + n, size_); }

    uint8_t u8() {
        if (!canRead(1)) return 0;
        return data_[pos_++];
    }
    uint16_t u16() {
        if (!canRead(2)) return 0;
        uint16_t v = static_cast<uint16_t>(data_[pos_]) |
                     (static_cast<uint16_t>(data_[pos_ + 1]) << 8);
        pos_ += 2;
        return v;
    }
    int16_t i16() { return static_cast<int16_t>(u16()); }
    uint32_t u32() {
        if (!canRead(4)) return 0;
        uint32_t v = static_cast<uint32_t>(data_[pos_]) |
                     (static_cast<uint32_t>(data_[pos_ + 1]) << 8) |
                     (static_cast<uint32_t>(data_[pos_ + 2]) << 16) |
                     (static_cast<uint32_t>(data_[pos_ + 3]) << 24);
        pos_ += 4;
        return v;
    }
    std::string str() {
        uint16_t len = u16();
        if (!canRead(len)) {
            pos_ = size_;
            return {};
        }
        std::string s(reinterpret_cast<const char*>(data_ + pos_), len);
        pos_ += len;
        return s;
    }

private:
    const uint8_t* data_;
    size_t size_;
    size_t pos_ = 0;
};

class ByteWriter {
public:
    std::vector<uint8_t> buf;

    void u8(uint8_t v) { buf.push_back(v); }
    void u16(uint16_t v) {
        buf.push_back(static_cast<uint8_t>(v & 0xFF));
        buf.push_back(static_cast<uint8_t>((v >> 8) & 0xFF));
    }
    void i16(int16_t v) { u16(static_cast<uint16_t>(v)); }
    void u32(uint32_t v) {
        buf.push_back(static_cast<uint8_t>(v & 0xFF));
        buf.push_back(static_cast<uint8_t>((v >> 8) & 0xFF));
        buf.push_back(static_cast<uint8_t>((v >> 16) & 0xFF));
        buf.push_back(static_cast<uint8_t>((v >> 24) & 0xFF));
    }
    void zeros(size_t n) { buf.insert(buf.end(), n, 0); }
    void bytes(const uint8_t* p, size_t n) { buf.insert(buf.end(), p, p + n); }
    void str(const std::string& s) {
        uint16_t len = static_cast<uint16_t>(std::min<size_t>(s.size(), 65535));
        u16(len);
        bytes(reinterpret_cast<const uint8_t*>(s.data()), len);
    }
    void patchU32(size_t offset, uint32_t v) {
        buf[offset] = static_cast<uint8_t>(v & 0xFF);
        buf[offset + 1] = static_cast<uint8_t>((v >> 8) & 0xFF);
        buf[offset + 2] = static_cast<uint8_t>((v >> 16) & 0xFF);
        buf[offset + 3] = static_cast<uint8_t>((v >> 24) & 0xFF);
    }
};

bool inflateZlib(const uint8_t* src, size_t srcLen, size_t expectedOutLen, std::vector<uint8_t>& out) {
    out.assign(expectedOutLen, 0);
    uLongf destLen = static_cast<uLongf>(expectedOutLen);
    int res = uncompress(out.data(), &destLen, src, static_cast<uLong>(srcLen));
    if (res == Z_OK) {
        out.resize(destLen);
        return true;
    }
    return false;
}

std::vector<uint8_t> deflateZlib(const uint8_t* src, size_t srcLen) {
    uLong bound = compressBound(static_cast<uLong>(srcLen));
    std::vector<uint8_t> out(bound);
    uLongf destLen = bound;
    if (compress2(out.data(), &destLen, src, static_cast<uLong>(srcLen), Z_DEFAULT_COMPRESSION) == Z_OK) {
        out.resize(destLen);
        return out;
    }
    return {};
}

} // namespace

bool loadAsepriteBytes(const uint8_t* data, size_t size, SpriteDocument& doc) {
    if (!data || size < 128) return false;
    ByteReader r(data, size);

    /* uint32_t fileSize = */ r.u32();
    uint16_t magic = r.u16();
    if (magic != 0xA5E0) return false;

    uint16_t numFrames = r.u16();
    uint16_t width = r.u16();
    uint16_t height = r.u16();
    uint16_t colorDepth = r.u16(); // 32=RGBA, 16=Grayscale, 8=Indexed
    /* uint32_t flags = */ r.u32();
    uint16_t speed = r.u16();
    r.skip(8); // 2x uint32 0
    uint8_t transparentIdx = r.u8();
    r.skip(3);
    uint16_t numColors = r.u16();
    r.skip(94); // pixel ratio, grid, reserved (total header = 128 bytes)

    ColorMode mode = (colorDepth == 8) ? ColorMode::INDEXED : ColorMode::RGBA;
    doc.reset(width, height, mode);
    doc.transparentIndex = transparentIdx;
    doc.layers.clear();
    doc.frames.clear();
    doc.tags.clear();
    doc.rawChunks.clear();
    if (numColors > 0) {
        doc.palette.assign(numColors, 0xFF000000u);
    }

    bool hasNewPalette = false;

    for (uint16_t fi = 0; fi < numFrames; ++fi) {
        if (!r.canRead(16)) break;
        size_t frameStart = r.pos();
        uint32_t frameBytes = r.u32();
        uint16_t frameMagic = r.u16();
        if (frameMagic != 0xF1FA || frameBytes < 16) break;
        uint16_t oldChunks = r.u16();
        uint16_t duration = r.u16();
        r.skip(2);
        uint32_t newChunks = r.u32();
        uint32_t chunkCount = (newChunks != 0) ? newChunks : oldChunks;

        Frame frame;
        frame.durationMs = (duration > 0) ? duration : (speed > 0 ? speed : 100);

        for (uint32_t ci = 0; ci < chunkCount; ++ci) {
            if (!r.canRead(6)) break;
            size_t chunkStart = r.pos();
            uint32_t chunkSize = r.u32();
            uint16_t chunkType = r.u16();
            if (chunkSize < 6 || chunkStart + chunkSize > size) break;

            size_t payloadLen = chunkSize - 6;
            size_t payloadStart = r.pos();

            if (chunkType == 0x2004) { // Layer chunk
                Layer layer;
                layer.flags = r.u16();
                layer.visible = (layer.flags & 1) != 0;
                uint16_t layerType = r.u16();
                layer.isGroup = (layerType == 1);
                layer.childLevel = r.u16();
                r.skip(4); // default width/height
                uint16_t bm = r.u16();
                layer.blendMode = static_cast<BlendMode>(bm);
                layer.opacity = r.u8();
                r.skip(3);
                layer.name = r.str();
                doc.layers.push_back(std::move(layer));
            } else if (chunkType == 0x2005) { // Cel chunk
                uint16_t layerIdx = r.u16();
                int16_t cx = r.i16();
                int16_t cy = r.i16();
                uint8_t opacity = r.u8();
                uint16_t celType = r.u16();
                int16_t zIndex = r.i16();
                (void)zIndex;
                r.skip(5);

                Cel cel;
                cel.x = cx;
                cel.y = cy;
                cel.opacity = opacity;

                if (celType == 1) { // Linked cel
                    cel.linkedFrame = r.u16();
                } else if (celType == 0 || celType == 2) {
                    cel.w = r.u16();
                    cel.h = r.u16();
                    size_t headerBytes = r.pos() - payloadStart;
                    size_t dataBytes = payloadLen > headerBytes ? (payloadLen - headerBytes) : 0;

                    size_t bpp = (colorDepth == 32) ? 4 : (colorDepth == 16 ? 2 : 1);
                    size_t expected = static_cast<size_t>(cel.w) * cel.h * bpp;
                    std::vector<uint8_t> raw;
                    if (celType == 0) {
                        raw.assign(data + r.pos(), data + r.pos() + std::min(dataBytes, expected));
                    } else if (expected > 0 && dataBytes > 0) {
                        inflateZlib(data + r.pos(), dataBytes, expected, raw);
                    }

                    size_t pxCount = static_cast<size_t>(cel.w) * cel.h;
                    if (mode == ColorMode::INDEXED) {
                        cel.indexed.assign(pxCount, doc.transparentIndex);
                        for (size_t p = 0; p < pxCount && p < raw.size(); ++p) {
                            cel.indexed[p] = raw[p];
                        }
                    } else {
                        cel.rgba.assign(pxCount, 0u);
                        if (colorDepth == 32) {
                            for (size_t p = 0; p < pxCount && (p * 4 + 3) < raw.size(); ++p) {
                                cel.rgba[p] = packRgba(raw[p * 4], raw[p * 4 + 1],
                                                       raw[p * 4 + 2], raw[p * 4 + 3]);
                            }
                        } else if (colorDepth == 16) {
                            for (size_t p = 0; p < pxCount && (p * 2 + 1) < raw.size(); ++p) {
                                uint8_t v = raw[p * 2];
                                uint8_t a = raw[p * 2 + 1];
                                cel.rgba[p] = packRgba(v, v, v, a);
                            }
                        }
                    }
                }
                frame.cels[layerIdx] = std::move(cel);
            } else if (chunkType == 0x2019) { // Palette chunk
                hasNewPalette = true;
                uint32_t palSize = r.u32();
                uint32_t firstIdx = r.u32();
                uint32_t lastIdx = r.u32();
                r.skip(8);
                if (palSize > doc.palette.size()) {
                    doc.palette.resize(palSize, 0xFF000000u);
                }
                for (uint32_t idx = firstIdx; idx <= lastIdx && idx < palSize; ++idx) {
                    uint16_t eFlags = r.u16();
                    uint8_t pr = r.u8();
                    uint8_t pg = r.u8();
                    uint8_t pb = r.u8();
                    uint8_t pa = r.u8();
                    doc.palette[idx] = packRgba(pr, pg, pb, pa);
                    if (eFlags & 1) {
                        (void)r.str();
                    }
                }
            } else if (chunkType == 0x0004 && !hasNewPalette) { // Old palette chunk
                uint16_t packets = r.u16();
                size_t idx = 0;
                for (uint16_t p = 0; p < packets; ++p) {
                    idx += r.u8();
                    uint16_t count = r.u8();
                    if (count == 0) count = 256;
                    if (idx + count > doc.palette.size()) {
                        doc.palette.resize(idx + count, 0xFF000000u);
                    }
                    for (uint16_t k = 0; k < count; ++k) {
                        uint8_t pr = r.u8();
                        uint8_t pg = r.u8();
                        uint8_t pb = r.u8();
                        doc.palette[idx++] = packRgba(pr, pg, pb, 255);
                    }
                }
            } else if (chunkType == 0x2018) { // Tags chunk
                uint16_t numTags = r.u16();
                r.skip(8);
                for (uint16_t t = 0; t < numTags; ++t) {
                    Tag tag;
                    tag.fromFrame = r.u16();
                    tag.toFrame = r.u16();
                    tag.direction = r.u8();
                    r.skip(8);
                    uint8_t tr = r.u8(), tg = r.u8(), tb = r.u8();
                    r.skip(1);
                    tag.color = packRgba(tr, tg, tb, 255);
                    tag.name = r.str();
                    doc.tags.push_back(std::move(tag));
                }
            } else if (chunkType != 0x2007) {
                // Preserve unknown chunks (tilemaps 0x2023, tilesets, slices 0x2022, user data 0x2020, etc.)
                RawChunk raw;
                raw.type = chunkType;
                raw.frameIndex = fi;
                raw.data.assign(data + payloadStart, data + payloadStart + payloadLen);
                doc.rawChunks.push_back(std::move(raw));
            }

            r.seek(chunkStart + chunkSize);
        }

        doc.frames.push_back(std::move(frame));
        r.seek(frameStart + frameBytes);
    }

    if (doc.layers.empty()) {
        Layer l;
        l.name = "Layer 1";
        doc.layers.push_back(l);
    }
    if (doc.frames.empty()) {
        doc.frames.push_back(Frame{});
    }
    doc.activeLayer = 0;
    doc.activeFrame = 0;
    return true;
}

std::vector<uint8_t> saveAsepriteBytes(const SpriteDocument& doc) {
    ByteWriter w;

    // 128-byte header placeholder
    w.u32(0); // fileSize patched at end
    w.u16(0xA5E0);
    w.u16(static_cast<uint16_t>(doc.frames.size()));
    w.u16(static_cast<uint16_t>(doc.width));
    w.u16(static_cast<uint16_t>(doc.height));
    w.u16(doc.colorMode == ColorMode::INDEXED ? 8 : 32);
    w.u32(1); // layer opacity valid
    w.u16(doc.frames.empty() ? 100 : static_cast<uint16_t>(doc.frames[0].durationMs));
    w.u32(0);
    w.u32(0);
    w.u8(doc.transparentIndex);
    w.zeros(3);
    w.u16(static_cast<uint16_t>(std::min<size_t>(doc.palette.size(), 65535)));
    w.u8(1); // pixel width
    w.u8(1); // pixel height
    w.i16(0);
    w.i16(0);
    w.u16(16);
    w.u16(16);
    w.zeros(84);

    auto writeChunk = [&](ByteWriter& fw, uint16_t type, auto&& emitPayload) {
        size_t start = fw.buf.size();
        fw.u32(0);
        fw.u16(type);
        emitPayload(fw);
        fw.patchU32(start, static_cast<uint32_t>(fw.buf.size() - start));
    };

    for (size_t fi = 0; fi < doc.frames.size(); ++fi) {
        ByteWriter fw;
        uint32_t chunkCount = 0;

        if (fi == 0) {
            // Palette chunk (0x2019)
            if (!doc.palette.empty()) {
                writeChunk(fw, 0x2019, [&](ByteWriter& cw) {
                    uint32_t n = static_cast<uint32_t>(doc.palette.size());
                    cw.u32(n);
                    cw.u32(0);
                    cw.u32(n - 1);
                    cw.zeros(8);
                    for (uint32_t c : doc.palette) {
                        cw.u16(0);
                        cw.u8(rgbaR(c));
                        cw.u8(rgbaG(c));
                        cw.u8(rgbaB(c));
                        cw.u8(rgbaA(c));
                    }
                });
                ++chunkCount;
            }

            // Layers (0x2004)
            for (const Layer& layer : doc.layers) {
                writeChunk(fw, 0x2004, [&](ByteWriter& cw) {
                    uint16_t flags = (layer.visible ? 1 : 0) | (layer.flags & ~1u);
                    cw.u16(flags);
                    cw.u16(layer.isGroup ? 1 : 0);
                    cw.u16(layer.childLevel);
                    cw.u16(0);
                    cw.u16(0);
                    cw.u16(static_cast<uint16_t>(layer.blendMode));
                    cw.u8(layer.opacity);
                    cw.zeros(3);
                    cw.str(layer.name);
                });
                ++chunkCount;
            }

            // Tags (0x2018)
            if (!doc.tags.empty()) {
                writeChunk(fw, 0x2018, [&](ByteWriter& cw) {
                    cw.u16(static_cast<uint16_t>(doc.tags.size()));
                    cw.zeros(8);
                    for (const Tag& t : doc.tags) {
                        cw.u16(static_cast<uint16_t>(t.fromFrame));
                        cw.u16(static_cast<uint16_t>(t.toFrame));
                        cw.u8(t.direction);
                        cw.zeros(8);
                        cw.u8(rgbaR(t.color));
                        cw.u8(rgbaG(t.color));
                        cw.u8(rgbaB(t.color));
                        cw.u8(0);
                        cw.str(t.name);
                    }
                });
                ++chunkCount;
            }
        }

        // Cels (0x2005)
        const Frame& frame = doc.frames[fi];
        for (int li = 0; li < static_cast<int>(doc.layers.size()); ++li) {
            auto it = frame.cels.find(li);
            if (it == frame.cels.end()) continue;
            const Cel& cel = it->second;

            if (cel.linkedFrame >= 0) {
                writeChunk(fw, 0x2005, [&](ByteWriter& cw) {
                    cw.u16(static_cast<uint16_t>(li));
                    cw.i16(static_cast<int16_t>(cel.x));
                    cw.i16(static_cast<int16_t>(cel.y));
                    cw.u8(cel.opacity);
                    cw.u16(1); // Linked cel
                    cw.i16(0);
                    cw.zeros(5);
                    cw.u16(static_cast<uint16_t>(cel.linkedFrame));
                });
                ++chunkCount;
            } else if (!cel.isEmpty()) {
                std::vector<uint8_t> raw;
                size_t pxCount = static_cast<size_t>(cel.w) * cel.h;
                if (doc.colorMode == ColorMode::INDEXED) {
                    raw.assign(pxCount, doc.transparentIndex);
                    for (size_t p = 0; p < pxCount && p < cel.indexed.size(); ++p) {
                        raw[p] = cel.indexed[p];
                    }
                } else {
                    raw.resize(pxCount * 4, 0);
                    for (size_t p = 0; p < pxCount && p < cel.rgba.size(); ++p) {
                        uint32_t c = cel.rgba[p];
                        raw[p * 4] = rgbaR(c);
                        raw[p * 4 + 1] = rgbaG(c);
                        raw[p * 4 + 2] = rgbaB(c);
                        raw[p * 4 + 3] = rgbaA(c);
                    }
                }
                auto compressed = deflateZlib(raw.data(), raw.size());
                bool useCompressed = !compressed.empty();

                writeChunk(fw, 0x2005, [&](ByteWriter& cw) {
                    cw.u16(static_cast<uint16_t>(li));
                    cw.i16(static_cast<int16_t>(cel.x));
                    cw.i16(static_cast<int16_t>(cel.y));
                    cw.u8(cel.opacity);
                    cw.u16(useCompressed ? 2 : 0);
                    cw.i16(0);
                    cw.zeros(5);
                    cw.u16(static_cast<uint16_t>(cel.w));
                    cw.u16(static_cast<uint16_t>(cel.h));
                    if (useCompressed) {
                        cw.bytes(compressed.data(), compressed.size());
                    } else {
                        cw.bytes(raw.data(), raw.size());
                    }
                });
                ++chunkCount;
            }
        }

        // Lossless passthrough of preserved unknown chunks belonging to this frame
        for (const RawChunk& rc : doc.rawChunks) {
            if (rc.frameIndex == static_cast<int>(fi)) {
                writeChunk(fw, rc.type, [&](ByteWriter& cw) {
                    if (!rc.data.empty()) {
                        cw.bytes(rc.data.data(), rc.data.size());
                    }
                });
                ++chunkCount;
            }
        }

        uint32_t frameBytes = static_cast<uint32_t>(16 + fw.buf.size());
        w.u32(frameBytes);
        w.u16(0xF1FA);
        w.u16(static_cast<uint16_t>(std::min<uint32_t>(chunkCount, 0xFFFFu)));
        w.u16(static_cast<uint16_t>(frame.durationMs));
        w.zeros(2);
        w.u32(chunkCount);
        if (!fw.buf.empty()) {
            w.bytes(fw.buf.data(), fw.buf.size());
        }
    }

    w.patchU32(0, static_cast<uint32_t>(w.buf.size()));
    return w.buf;
}

} // namespace pf
