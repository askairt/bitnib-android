#include "tools.h"
#include "compositor.h"

#include <algorithm>
#include <cmath>
#include <queue>
#include <unordered_map>
#include <unordered_set>

namespace pf {

// ---------------- UndoManager ----------------

UndoManager::Snapshot UndoManager::capture(const SpriteDocument& doc) {
    Snapshot s;
    s.width = doc.width;
    s.height = doc.height;
    s.colorMode = doc.colorMode;
    s.transparentIndex = doc.transparentIndex;
    s.palette = doc.palette;
    s.layers = doc.layers;
    s.frames = doc.frames;
    s.tags = doc.tags;
    s.activeLayer = doc.activeLayer;
    s.activeFrame = doc.activeFrame;
    size_t bytes = s.palette.size() * sizeof(uint32_t);
    for (const auto& f : s.frames) {
        for (const auto& kv : f.cels) {
            bytes += kv.second.rgba.size() * sizeof(uint32_t);
            bytes += kv.second.indexed.size();
        }
    }
    s.bytes = bytes;
    return s;
}

void UndoManager::restore(const Snapshot& snap, SpriteDocument& doc) {
    doc.width = snap.width;
    doc.height = snap.height;
    doc.colorMode = snap.colorMode;
    doc.transparentIndex = snap.transparentIndex;
    doc.palette = snap.palette;
    doc.layers = snap.layers;
    doc.frames = snap.frames;
    doc.tags = snap.tags;
    doc.activeLayer = snap.activeLayer;
    doc.activeFrame = snap.activeFrame;
}

void UndoManager::clear() {
    undoStack_.clear();
    redoStack_.clear();
    totalBytes_ = 0;
    transactionDepth_ = 0;
    transactionPushed_ = false;
}

void UndoManager::beginTransaction() {
    if (transactionDepth_ == 0) {
        transactionPushed_ = false;
    }
    ++transactionDepth_;
}

void UndoManager::endTransaction() {
    if (transactionDepth_ > 0) {
        --transactionDepth_;
        if (transactionDepth_ == 0) {
            transactionPushed_ = false;
        }
    }
}

void UndoManager::trimToBudget() {
    while (undoStack_.size() > kMaxStates ||
           (undoStack_.size() > 1 && totalBytes_ > kMaxUndoBytes)) {
        totalBytes_ -= undoStack_.front().bytes;
        undoStack_.pop_front();
    }
    while (redoStack_.size() > kMaxStates ||
           (!redoStack_.empty() && totalBytes_ > kMaxUndoBytes)) {
        totalBytes_ -= redoStack_.front().bytes;
        redoStack_.pop_front();
    }
}

void UndoManager::pushSnapshot(const SpriteDocument& doc) {
    if (transactionDepth_ > 0) {
        if (transactionPushed_) return;
        transactionPushed_ = true;
    }
    for (const auto& r : redoStack_) {
        totalBytes_ -= r.bytes;
    }
    redoStack_.clear();
    Snapshot snap = capture(doc);
    totalBytes_ += snap.bytes;
    undoStack_.push_back(std::move(snap));
    trimToBudget();
}

bool UndoManager::undo(SpriteDocument& doc) {
    if (undoStack_.empty()) return false;
    Snapshot cur = capture(doc);
    totalBytes_ += cur.bytes;
    redoStack_.push_back(std::move(cur));
    restore(undoStack_.back(), doc);
    totalBytes_ -= undoStack_.back().bytes;
    undoStack_.pop_back();
    trimToBudget();
    return true;
}

bool UndoManager::redo(SpriteDocument& doc) {
    if (redoStack_.empty()) return false;
    Snapshot cur = capture(doc);
    totalBytes_ += cur.bytes;
    undoStack_.push_back(std::move(cur));
    restore(redoStack_.back(), doc);
    totalBytes_ -= redoStack_.back().bytes;
    redoStack_.pop_back();
    trimToBudget();
    return true;
}

// ---------------- Helpers ----------------

namespace {

constexpr int kBayer4[4][4] = {
    { 0,  8,  2, 10},
    {12,  4, 14,  6},
    { 3, 11,  1,  9},
    {15,  7, 13,  5}
};

constexpr int kBayer2[2][2] = {
    {0, 2},
    {3, 1}
};

bool ditherPass(int x, int y, int bayerSize) {
    int mx = ((x % bayerSize) + bayerSize) % bayerSize;
    int my = ((y % bayerSize) + bayerSize) % bayerSize;
    if (bayerSize == 2) {
        return kBayer2[my][mx] < 2;
    }
    return kBayer4[my][mx] < 8;
}

uint32_t shiftShade(const SpriteDocument& doc, uint32_t existingAbgr, bool lighten) {
    if (rgbaA(existingAbgr) == 0) return existingAbgr;
    if (!doc.palette.empty()) {
        int idx = doc.findPaletteIndexExact(existingAbgr);
        if (idx >= 0) {
            int nextIdx = lighten ? std::min<int>(static_cast<int>(doc.palette.size()) - 1, idx + 1)
                                  : std::max(0, idx - 1);
            if (!(doc.colorMode == ColorMode::INDEXED && nextIdx == doc.transparentIndex)) {
                return doc.palette[nextIdx];
            }
        }
    }
    int delta = lighten ? 22 : -22;
    auto clamp8 = [](int v) -> uint8_t { return static_cast<uint8_t>(std::clamp(v, 0, 255)); };
    return packRgba(
        clamp8(rgbaR(existingAbgr) + delta),
        clamp8(rgbaG(existingAbgr) + delta),
        clamp8(rgbaB(existingAbgr) + delta),
        rgbaA(existingAbgr)
    );
}

void bresenham(int x0, int y0, int x1, int y1, std::vector<std::pair<int, int>>& out) {
    int dx = std::abs(x1 - x0);
    int sx = x0 < x1 ? 1 : -1;
    int dy = -std::abs(y1 - y0);
    int sy = y0 < y1 ? 1 : -1;
    int err = dx + dy;
    int cx = x0;
    int cy = y0;
    while (true) {
        if (out.empty() || out.back().first != cx || out.back().second != cy) {
            out.emplace_back(cx, cy);
        }
        if (cx == x1 && cy == y1) break;
        int e2 = 2 * err;
        if (e2 >= dy) {
            err += dy;
            cx += sx;
        }
        if (e2 <= dx) {
            err += dx;
            cy += sy;
        }
    }
}

// Aseprite-style pixel-perfect filter: removes L-shaped corners from a 4/8-connected path.
std::vector<std::pair<int, int>> filterPixelPerfect(const std::vector<std::pair<int, int>>& pts) {
    if (pts.size() < 3) return pts;
    std::vector<std::pair<int, int>> res;
    res.reserve(pts.size());
    res.push_back(pts[0]);

    for (size_t i = 1; i + 1 < pts.size(); ++i) {
        const auto& prev = res.back();
        const auto& curr = pts[i];
        const auto& next = pts[i + 1];

        bool c1 = (std::abs(curr.first - prev.first) + std::abs(curr.second - prev.second)) == 1;
        bool c2 = (std::abs(next.first - curr.first) + std::abs(next.second - curr.second)) == 1;
        bool diag = (std::abs(next.first - prev.first) == 1) && (std::abs(next.second - prev.second) == 1);

        if (c1 && c2 && diag) {
            // Skip the L-corner pixel
            continue;
        }
        res.push_back(curr);
    }
    res.push_back(pts.back());
    return res;
}

inline int wrapCoord(int v, int maxV) {
    int m = v % maxV;
    return m < 0 ? m + maxV : m;
}

void stampSinglePixel(const SpriteDocument& doc,
                      Cel& cel,
                      int x,
                      int y,
                      ToolMode mode,
                      uint32_t colorAbgr,
                      const DrawOptions& opts) {
    int px = x;
    int py = y;
    if (opts.tiled) {
        px = wrapCoord(px, doc.width);
        py = wrapCoord(py, doc.height);
    } else if (px < 0 || py < 0 || px >= doc.width || py >= doc.height) {
        return;
    }

    switch (mode) {
        case ToolMode::ERASER:
            const_cast<SpriteDocument&>(doc).setCelPixelRgba(cel, px, py, 0u);
            break;
        case ToolMode::SHADING: {
            uint32_t cur = doc.getCelPixelRgba(cel, px, py);
            uint32_t shaded = shiftShade(doc, cur, opts.shadingLighten);
            const_cast<SpriteDocument&>(doc).setCelPixelRgba(cel, px, py, shaded);
            break;
        }
        case ToolMode::DITHER:
            if (ditherPass(px, py, opts.bayerSize)) {
                const_cast<SpriteDocument&>(doc).setCelPixelRgba(cel, px, py, colorAbgr);
            }
            break;
        case ToolMode::PENCIL:
        default:
            const_cast<SpriteDocument&>(doc).setCelPixelRgba(cel, px, py, colorAbgr);
            break;
    }
}

void stampBrushWithSymmetry(SpriteDocument& doc,
                            Cel& cel,
                            int cx,
                            int cy,
                            ToolMode mode,
                            uint32_t colorAbgr,
                            const DrawOptions& opts) {
    int size = std::clamp(opts.brushSize, 1, 16);
    int r0 = -(size - 1) / 2;
    int r1 = size / 2;

    auto emitAt = [&](int bx, int by) {
        for (int dy = r0; dy <= r1; ++dy) {
            for (int dx = r0; dx <= r1; ++dx) {
                stampSinglePixel(doc, cel, bx + dx, by + dy, mode, colorAbgr, opts);
            }
        }
    };

    emitAt(cx, cy);
    if (opts.symmetryH) {
        emitAt(doc.width - 1 - cx, cy);
    }
    if (opts.symmetryV) {
        emitAt(cx, doc.height - 1 - cy);
    }
    if (opts.symmetryH && opts.symmetryV) {
        emitAt(doc.width - 1 - cx, doc.height - 1 - cy);
    }
}

bool validActiveTarget(const SpriteDocument& doc) {
    return doc.activeFrame >= 0 && doc.activeFrame < static_cast<int>(doc.frames.size()) &&
           doc.activeLayer >= 0 && doc.activeLayer < static_cast<int>(doc.layers.size()) &&
           !doc.layers[doc.activeLayer].isGroup;
}

} // namespace

// ---------------- Interactive Stroke ----------------

void beginStroke(SpriteDocument& doc,
                 UndoManager& undo,
                 StrokeSession& session,
                 int x,
                 int y,
                 ToolMode mode,
                 uint32_t colorAbgr,
                 const DrawOptions& opts) {
    if (!validActiveTarget(doc) || isActiveLayerLocked(doc)) return;

    undo.pushSnapshot(doc);
    session.active = true;
    session.frameIdx = doc.activeFrame;
    session.layerIdx = doc.activeLayer;
    session.mode = mode;
    session.colorAbgr = colorAbgr;
    session.opts = opts;
    session.rawPoints.clear();
    session.rawPoints.emplace_back(x, y);

    Cel& cel = doc.ensureEditableCel(session.frameIdx, session.layerIdx);
    session.backupCel = cel;

    stampBrushWithSymmetry(doc, cel, x, y, mode, colorAbgr, opts);
}

void moveStroke(SpriteDocument& doc, StrokeSession& session, int x, int y) {
    if (!session.active) return;
    if (session.rawPoints.empty()) {
        session.rawPoints.emplace_back(x, y);
        return;
    }

    auto last = session.rawPoints.back();
    if (last.first == x && last.second == y) return;

    bresenham(last.first, last.second, x, y, session.rawPoints);

    Cel& cel = doc.ensureEditableCel(session.frameIdx, session.layerIdx);

    if (session.opts.pixelPerfect && session.opts.brushSize == 1 && session.mode != ToolMode::SHADING) {
        cel = session.backupCel;
        auto cleaned = filterPixelPerfect(session.rawPoints);
        for (const auto& pt : cleaned) {
            stampBrushWithSymmetry(doc, cel, pt.first, pt.second,
                                   session.mode, session.colorAbgr, session.opts);
        }
    } else {
        std::vector<std::pair<int, int>> seg;
        bresenham(last.first, last.second, x, y, seg);
        for (const auto& pt : seg) {
            stampBrushWithSymmetry(doc, cel, pt.first, pt.second,
                                   session.mode, session.colorAbgr, session.opts);
        }
    }
}

void endStroke(SpriteDocument& /*doc*/, StrokeSession& session) {
    session.active = false;
    session.rawPoints.clear();
    session.backupCel = Cel{};
}

// ---------------- Atomic Commands ----------------

void drawPixelBatch(SpriteDocument& doc,
                    UndoManager& undo,
                    const std::vector<std::pair<int, int>>& points,
                    const std::vector<uint32_t>& colorsAbgr,
                    const DrawOptions& opts) {
    if (!validActiveTarget(doc) || isActiveLayerLocked(doc) || points.empty()) return;
    undo.pushSnapshot(doc);
    Cel& cel = doc.ensureEditableCel(doc.activeFrame, doc.activeLayer);
    for (size_t i = 0; i < points.size(); ++i) {
        uint32_t c = i < colorsAbgr.size() ? colorsAbgr[i] : colorsAbgr.back();
        ToolMode m = (rgbaA(c) == 0) ? ToolMode::ERASER : ToolMode::PENCIL;
        stampBrushWithSymmetry(doc, cel, points[i].first, points[i].second, m, c, opts);
    }
}

void drawLineCmd(SpriteDocument& doc,
                 UndoManager& undo,
                 int x0, int y0, int x1, int y1,
                 uint32_t colorAbgr,
                 bool erase,
                 const DrawOptions& opts) {
    if (!validActiveTarget(doc) || isActiveLayerLocked(doc)) return;
    undo.pushSnapshot(doc);
    Cel& cel = doc.ensureEditableCel(doc.activeFrame, doc.activeLayer);
    std::vector<std::pair<int, int>> pts;
    bresenham(x0, y0, x1, y1, pts);
    ToolMode m = erase ? ToolMode::ERASER : ToolMode::PENCIL;
    for (const auto& pt : pts) {
        stampBrushWithSymmetry(doc, cel, pt.first, pt.second, m, colorAbgr, opts);
    }
}

void drawRectCmd(SpriteDocument& doc,
                 UndoManager& undo,
                 int x0, int y0, int x1, int y1,
                 uint32_t colorAbgr,
                 bool filled,
                 bool erase,
                 const DrawOptions& opts) {
    if (!validActiveTarget(doc) || isActiveLayerLocked(doc)) return;
    undo.pushSnapshot(doc);
    Cel& cel = doc.ensureEditableCel(doc.activeFrame, doc.activeLayer);
    int minX = std::min(x0, x1);
    int maxX = std::max(x0, x1);
    int minY = std::min(y0, y1);
    int maxY = std::max(y0, y1);
    ToolMode m = erase ? ToolMode::ERASER : ToolMode::PENCIL;

    for (int y = minY; y <= maxY; ++y) {
        for (int x = minX; x <= maxX; ++x) {
            if (filled || x == minX || x == maxX || y == minY || y == maxY) {
                stampBrushWithSymmetry(doc, cel, x, y, m, colorAbgr, opts);
            }
        }
    }
}

void drawEllipseCmd(SpriteDocument& doc,
                    UndoManager& undo,
                    int x0, int y0, int x1, int y1,
                    uint32_t colorAbgr,
                    bool filled,
                    bool erase,
                    const DrawOptions& opts) {
    if (!validActiveTarget(doc) || isActiveLayerLocked(doc)) return;
    undo.pushSnapshot(doc);
    Cel& cel = doc.ensureEditableCel(doc.activeFrame, doc.activeLayer);

    int minX = std::min(x0, x1);
    int maxX = std::max(x0, x1);
    int minY = std::min(y0, y1);
    int maxY = std::max(y0, y1);
    double cx = (minX + maxX) * 0.5;
    double cy = (minY + maxY) * 0.5;
    double rx = std::max(0.5, (maxX - minX) * 0.5 + 0.5);
    double ry = std::max(0.5, (maxY - minY) * 0.5 + 0.5);
    ToolMode m = erase ? ToolMode::ERASER : ToolMode::PENCIL;

    for (int y = minY; y <= maxY; ++y) {
        for (int x = minX; x <= maxX; ++x) {
            double nx = (x - cx) / rx;
            double ny = (y - cy) / ry;
            double d = nx * nx + ny * ny;
            if (filled) {
                if (d <= 1.0) {
                    stampBrushWithSymmetry(doc, cel, x, y, m, colorAbgr, opts);
                }
            } else {
                // Outline check against 4-neighbors
                if (d <= 1.0) {
                    auto inside = [&](int tx, int ty) {
                        double tnx = (tx - cx) / rx;
                        double tny = (ty - cy) / ry;
                        return tnx * tnx + tny * tny <= 1.0;
                    };
                    if (!inside(x - 1, y) || !inside(x + 1, y) || !inside(x, y - 1) || !inside(x, y + 1)) {
                        stampBrushWithSymmetry(doc, cel, x, y, m, colorAbgr, opts);
                    }
                }
            }
        }
    }
}

void floodFillCmd(SpriteDocument& doc,
                  UndoManager& undo,
                  int x, int y,
                  uint32_t colorAbgr,
                  bool contiguous,
                  const DrawOptions& opts) {
    if (!validActiveTarget(doc) || isActiveLayerLocked(doc)) return;
    if (x < 0 || y < 0 || x >= doc.width || y >= doc.height) return;

    undo.pushSnapshot(doc);
    Cel& cel = doc.ensureEditableCel(doc.activeFrame, doc.activeLayer);
    uint32_t target = doc.getCelPixelRgba(cel, x, y);
    if (target == colorAbgr) return;

    if (!contiguous) {
        for (int py = 0; py < doc.height; ++py) {
            for (int px = 0; px < doc.width; ++px) {
                if (doc.getCelPixelRgba(cel, px, py) == target) {
                    doc.setCelPixelRgba(cel, px, py, colorAbgr);
                }
            }
        }
        return;
    }

    std::vector<uint8_t> visited(static_cast<size_t>(doc.width) * doc.height, 0);
    std::queue<std::pair<int, int>> q;
    q.emplace(x, y);
    visited[static_cast<size_t>(y) * doc.width + x] = 1;

    const int dx4[4] = {1, -1, 0, 0};
    const int dy4[4] = {0, 0, 1, -1};

    while (!q.empty()) {
        auto [cx, cy] = q.front();
        q.pop();
        doc.setCelPixelRgba(cel, cx, cy, colorAbgr);

        for (int i = 0; i < 4; ++i) {
            int nx = cx + dx4[i];
            int ny = cy + dy4[i];
            if (opts.tiled) {
                nx = wrapCoord(nx, doc.width);
                ny = wrapCoord(ny, doc.height);
            } else if (nx < 0 || ny < 0 || nx >= doc.width || ny >= doc.height) {
                continue;
            }
            size_t idx = static_cast<size_t>(ny) * doc.width + nx;
            if (!visited[idx] && doc.getCelPixelRgba(cel, nx, ny) == target) {
                visited[idx] = 1;
                q.emplace(nx, ny);
            }
        }
    }
}

void applyOutlineCmd(SpriteDocument& doc,
                     UndoManager& undo,
                     uint32_t outlineAbgr,
                     bool eightWay) {
    if (!validActiveTarget(doc) || isActiveLayerLocked(doc)) return;
    undo.pushSnapshot(doc);
    Cel& cel = doc.ensureEditableCel(doc.activeFrame, doc.activeLayer);
    Cel copy = cel;

    const int dx8[8] = {1, -1, 0, 0, 1, -1, 1, -1};
    const int dy8[8] = {0, 0, 1, -1, 1, 1, -1, -1};
    int count = eightWay ? 8 : 4;

    for (int y = 0; y < doc.height; ++y) {
        for (int x = 0; x < doc.width; ++x) {
            if (rgbaA(doc.getCelPixelRgba(copy, x, y)) > 0) continue;
            bool touchesOpaque = false;
            for (int k = 0; k < count; ++k) {
                int nx = x + dx8[k];
                int ny = y + dy8[k];
                if (nx >= 0 && ny >= 0 && nx < doc.width && ny < doc.height) {
                    if (rgbaA(doc.getCelPixelRgba(copy, nx, ny)) > 0) {
                        touchesOpaque = true;
                        break;
                    }
                }
            }
            if (touchesOpaque) {
                doc.setCelPixelRgba(cel, x, y, outlineAbgr);
            }
        }
    }
}

namespace {

SelectionRect clampSelection(const SpriteDocument& doc, const SelectionRect& sel) {
    if (!sel.active || sel.w <= 0 || sel.h <= 0) {
        return SelectionRect{0, 0, doc.width, doc.height, false, {}};
    }
    int x0 = std::clamp(sel.x, 0, doc.width);
    int y0 = std::clamp(sel.y, 0, doc.height);
    int x1 = std::clamp(sel.x + sel.w, 0, doc.width);
    int y1 = std::clamp(sel.y + sel.h, 0, doc.height);
    if (x1 <= x0 || y1 <= y0) {
        return SelectionRect{0, 0, 0, 0, false, {}};
    }
    return SelectionRect{x0, y0, x1 - x0, y1 - y0, true, {}};
}

bool inSelMask(const SelectionRect& sel, int wx, int wy) {
    if (!sel.active || sel.mask.empty()) return true;
    int lx = wx - sel.x;
    int ly = wy - sel.y;
    if (lx < 0 || ly < 0 || lx >= sel.w || ly >= sel.h) return false;
    size_t idx = static_cast<size_t>(ly) * sel.w + lx;
    return idx < sel.mask.size() && sel.mask[idx] != 0;
}

void rotSpriteBuffer(const std::vector<uint32_t>& src,
                     int srcW,
                     int srcH,
                     double angleDegrees,
                     int outW,
                     int outH,
                     std::vector<uint32_t>& outBuf) {
    outBuf.assign(static_cast<size_t>(outW) * outH, 0u);
    if (srcW <= 0 || srcH <= 0 || outW <= 0 || outH <= 0) return;

    const int sw = srcW * 3;
    const int sh = srcH * 3;
    std::vector<uint32_t> up(static_cast<size_t>(sw) * sh, 0u);
    auto at = [&](int x, int y) -> uint32_t {
        int cx = std::clamp(x, 0, srcW - 1);
        int cy = std::clamp(y, 0, srcH - 1);
        return src[static_cast<size_t>(cy) * srcW + cx];
    };

    for (int y = 0; y < srcH; ++y) {
        for (int x = 0; x < srcW; ++x) {
            uint32_t A = at(x - 1, y - 1), B = at(x, y - 1), C = at(x + 1, y - 1);
            uint32_t D = at(x - 1, y),     E = at(x, y),     F = at(x + 1, y);
            uint32_t G = at(x - 1, y + 1), H = at(x, y + 1), I = at(x + 1, y + 1);

            uint32_t e0 = E, e1 = E, e2 = E, e3 = E, e4 = E, e5 = E, e6 = E, e7 = E, e8 = E;
            if (B != H && D != F) {
                e0 = (D == B) ? D : E;
                e1 = ((D == B && E != C) || (B == F && E != A)) ? B : E;
                e2 = (B == F) ? F : E;
                e3 = ((D == B && E != G) || (D == H && E != A)) ? D : E;
                e5 = ((B == F && E != I) || (H == F && E != C)) ? F : E;
                e6 = (D == H) ? D : E;
                e7 = ((D == H && E != I) || (H == F && E != G)) ? H : E;
                e8 = (H == F) ? F : E;
            }
            size_t base = static_cast<size_t>(y * 3) * sw + (x * 3);
            up[base] = e0; up[base + 1] = e1; up[base + 2] = e2;
            up[base + sw] = e3; up[base + sw + 1] = e4; up[base + sw + 2] = e5;
            up[base + 2 * sw] = e6; up[base + 2 * sw + 1] = e7; up[base + 2 * sw + 2] = e8;
        }
    }

    const double rad = -angleDegrees * 3.14159265358979323846 / 180.0;
    const double cs = std::cos(rad);
    const double sn = std::sin(rad);
    const double srcCx = (srcW - 1) * 0.5;
    const double srcCy = (srcH - 1) * 0.5;
    const double dstCx = (outW - 1) * 0.5;
    const double dstCy = (outH - 1) * 0.5;

    for (int y = 0; y < outH; ++y) {
        for (int x = 0; x < outW; ++x) {
            double dx = x - dstCx;
            double dy = y - dstCy;
            double sx = dx * cs - dy * sn + srcCx;
            double sy = dx * sn + dy * cs + srcCy;
            int ux = static_cast<int>(std::lround(sx * 3.0 + 1.0));
            int uy = static_cast<int>(std::lround(sy * 3.0 + 1.0));
            if (ux >= 0 && uy >= 0 && ux < sw && uy < sh) {
                outBuf[static_cast<size_t>(y) * outW + x] = up[static_cast<size_t>(uy) * sw + ux];
            }
        }
    }
}

} // namespace

void rotSpriteCelCmd(SpriteDocument& doc,
                     UndoManager& undo,
                     float angleDegrees,
                     const SelectionRect& sel) {
    if (!validActiveTarget(doc) || isActiveLayerLocked(doc)) return;
    SelectionRect region = sel.active ? clampSelection(doc, sel)
                                      : SelectionRect{0, 0, doc.width, doc.height, true};
    if (region.w <= 0 || region.h <= 0) return;

    undo.pushSnapshot(doc);
    Cel& cel = doc.ensureEditableCel(doc.activeFrame, doc.activeLayer);

    const int w = region.w;
    const int h = region.h;
    std::vector<uint32_t> src(static_cast<size_t>(w) * h, 0u);
    for (int y = 0; y < h; ++y) {
        for (int x = 0; x < w; ++x) {
            if (sel.active && !inSelMask(sel, region.x + x, region.y + y)) {
                src[static_cast<size_t>(y) * w + x] = 0u;
            } else {
                src[static_cast<size_t>(y) * w + x] = doc.getCelPixelRgba(cel, region.x + x, region.y + y);
            }
        }
    }

    std::vector<uint32_t> outBuf;
    rotSpriteBuffer(src, w, h, static_cast<double>(angleDegrees), w, h, outBuf);
    for (int y = 0; y < h; ++y) {
        for (int x = 0; x < w; ++x) {
            if (sel.active && !inSelMask(sel, region.x + x, region.y + y)) continue;
            doc.setCelPixelRgba(cel, region.x + x, region.y + y, outBuf[static_cast<size_t>(y) * w + x]);
        }
    }
}

void moveSelectionCmd(SpriteDocument& doc,
                      UndoManager& undo,
                      SelectionRect& sel,
                      int dx,
                      int dy) {
    if (!validActiveTarget(doc) || isActiveLayerLocked(doc) || !sel.active || (dx == 0 && dy == 0)) return;
    SelectionRect region = clampSelection(doc, sel);
    if (region.w <= 0 || region.h <= 0) return;

    undo.pushSnapshot(doc);
    Cel& cel = doc.ensureEditableCel(doc.activeFrame, doc.activeLayer);
    std::vector<uint32_t> buf(static_cast<size_t>(region.w) * region.h, 0u);
    for (int y = 0; y < region.h; ++y) {
        for (int x = 0; x < region.w; ++x) {
            if (!inSelMask(sel, region.x + x, region.y + y)) continue;
            buf[static_cast<size_t>(y) * region.w + x] =
                doc.getCelPixelRgba(cel, region.x + x, region.y + y);
            doc.setCelPixelRgba(cel, region.x + x, region.y + y, 0u);
        }
    }
    int nx = region.x + dx;
    int ny = region.y + dy;
    for (int y = 0; y < region.h; ++y) {
        for (int x = 0; x < region.w; ++x) {
            uint32_t p = buf[static_cast<size_t>(y) * region.w + x];
            if (rgbaA(p) > 0) {
                doc.setCelPixelRgba(cel, nx + x, ny + y, p);
            }
        }
    }
    sel.x += dx;
    sel.y += dy;
}

bool isPointInSelection(const SelectionRect& sel, int x, int y) {
    if (!sel.active || sel.w <= 0 || sel.h <= 0) return false;
    if (x < sel.x || y < sel.y || x >= sel.x + sel.w || y >= sel.y + sel.h) return false;
    return inSelMask(sel, x, y);
}

bool beginSelectionDragCmd(const SpriteDocument& doc,
                           SelectionRect& sel,
                           FloatingSelection& floating) {
    if (!validActiveTarget(doc) || isActiveLayerLocked(doc) || !sel.active) return false;
    if (floating.active) {
        return floating.frameIdx == doc.activeFrame && floating.layerIdx == doc.activeLayer;
    }

    SelectionRect region = clampSelection(doc, sel);
    if (region.w <= 0 || region.h <= 0) return false;

    const Cel* cel = doc.resolveCel(doc.activeFrame, doc.activeLayer);
    floating = FloatingSelection{};
    floating.active = true;
    floating.frameIdx = doc.activeFrame;
    floating.layerIdx = doc.activeLayer;
    floating.origX = region.x;
    floating.origY = region.y;
    floating.origW = region.w;
    floating.origH = region.h;
    floating.origMask.assign(static_cast<size_t>(region.w) * region.h, 0);
    floating.baseW = region.w;
    floating.baseH = region.h;
    floating.curX = region.x;
    floating.curY = region.y;
    floating.w = region.w;
    floating.h = region.h;
    floating.rotationDeg = 0.0f;
    floating.transformed = false;
    floating.pixels.assign(static_cast<size_t>(region.w) * region.h, 0u);

    bool anyMasked = false;
    for (int y = 0; y < region.h; ++y) {
        for (int x = 0; x < region.w; ++x) {
            if (!inSelMask(sel, region.x + x, region.y + y)) continue;
            size_t idx = static_cast<size_t>(y) * region.w + x;
            floating.origMask[idx] = 1;
            anyMasked = true;
            if (cel) {
                floating.pixels[idx] = doc.getCelPixelRgba(*cel, region.x + x, region.y + y);
            }
        }
    }
    if (!anyMasked) {
        floating = FloatingSelection{};
        return false;
    }
    floating.basePixels = floating.pixels;

    if (!sel.mask.empty()) {
        sel.mask = floating.origMask;
    }
    sel.x = region.x;
    sel.y = region.y;
    sel.w = region.w;
    sel.h = region.h;
    return true;
}

void dragSelectionByCmd(SelectionRect& sel,
                        FloatingSelection& floating,
                        int dx,
                        int dy) {
    if (!floating.active || (dx == 0 && dy == 0)) return;
    floating.curX += dx;
    floating.curY += dy;
    if (sel.active) {
        sel.x += dx;
        sel.y += dy;
    }
}

bool commitFloatingSelectionCmd(SpriteDocument& doc,
                                UndoManager& undo,
                                FloatingSelection& floating) {
    if (!floating.active) return false;
    const bool changed = floating.transformed ||
                         (floating.curX != floating.origX || floating.curY != floating.origY);
    if (changed &&
        floating.frameIdx >= 0 && floating.frameIdx < static_cast<int>(doc.frames.size()) &&
        floating.layerIdx >= 0 && floating.layerIdx < static_cast<int>(doc.layers.size()) &&
        (doc.layers[floating.layerIdx].flags & 2) != 0) {
        undo.pushSnapshot(doc);
        Cel& cel = doc.ensureEditableCel(floating.frameIdx, floating.layerIdx);
        for (int y = 0; y < floating.origH; ++y) {
            for (int x = 0; x < floating.origW; ++x) {
                size_t idx = static_cast<size_t>(y) * floating.origW + x;
                if (idx < floating.origMask.size() && floating.origMask[idx] != 0) {
                    doc.setCelPixelRgba(cel, floating.origX + x, floating.origY + y, 0u);
                }
            }
        }
        for (int y = 0; y < floating.h; ++y) {
            for (int x = 0; x < floating.w; ++x) {
                size_t idx = static_cast<size_t>(y) * floating.w + x;
                if (idx >= floating.pixels.size()) continue;
                uint32_t p = floating.pixels[idx];
                if (rgbaA(p) > 0) {
                    doc.setCelPixelRgba(cel, floating.curX + x, floating.curY + y, p);
                }
            }
        }
    }
    floating = FloatingSelection{};
    return changed;
}

void deleteFloatingSelectionCmd(SpriteDocument& doc,
                                UndoManager& undo,
                                FloatingSelection& floating) {
    if (!floating.active) return;
    if (floating.frameIdx >= 0 && floating.frameIdx < static_cast<int>(doc.frames.size()) &&
        floating.layerIdx >= 0 && floating.layerIdx < static_cast<int>(doc.layers.size()) &&
        (doc.layers[floating.layerIdx].flags & 2) != 0) {
        undo.pushSnapshot(doc);
        Cel& cel = doc.ensureEditableCel(floating.frameIdx, floating.layerIdx);
        for (int y = 0; y < floating.origH; ++y) {
            for (int x = 0; x < floating.origW; ++x) {
                size_t idx = static_cast<size_t>(y) * floating.origW + x;
                if (idx < floating.origMask.size() && floating.origMask[idx] != 0) {
                    doc.setCelPixelRgba(cel, floating.origX + x, floating.origY + y, 0u);
                }
            }
        }
    }
    floating = FloatingSelection{};
}

bool rotateFloatingSelectionCmd(const SpriteDocument& doc,
                                SelectionRect& sel,
                                FloatingSelection& floating,
                                float angleDegrees) {
    if (!beginSelectionDragCmd(doc, sel, floating)) return false;

    floating.rotationDeg = std::fmod(floating.rotationDeg + angleDegrees, 360.0f);
    floating.transformed = true;

    const double centerX = floating.curX + floating.w * 0.5;
    const double centerY = floating.curY + floating.h * 0.5;
    const double rad = static_cast<double>(floating.rotationDeg) * 3.14159265358979323846 / 180.0;
    const int outW = std::max(1, static_cast<int>(std::ceil(
        std::abs(floating.baseW * std::cos(rad)) + std::abs(floating.baseH * std::sin(rad)))));
    const int outH = std::max(1, static_cast<int>(std::ceil(
        std::abs(floating.baseW * std::sin(rad)) + std::abs(floating.baseH * std::cos(rad)))));

    std::vector<uint32_t> outBuf;
    rotSpriteBuffer(floating.basePixels, floating.baseW, floating.baseH,
                    static_cast<double>(floating.rotationDeg), outW, outH, outBuf);

    floating.w = outW;
    floating.h = outH;
    floating.pixels = std::move(outBuf);
    floating.curX = static_cast<int>(std::lround(centerX - outW * 0.5));
    floating.curY = static_cast<int>(std::lround(centerY - outH * 0.5));

    sel.x = floating.curX;
    sel.y = floating.curY;
    sel.w = outW;
    sel.h = outH;
    sel.mask.clear();
    return true;
}

bool flipFloatingSelectionCmd(const SpriteDocument& doc,
                              SelectionRect& sel,
                              FloatingSelection& floating,
                              bool horizontal) {
    if (!beginSelectionDragCmd(doc, sel, floating)) return false;

    if (floating.rotationDeg != 0.0f) {
        floating.basePixels = floating.pixels;
        floating.baseW = floating.w;
        floating.baseH = floating.h;
        floating.rotationDeg = 0.0f;
    }

    auto flipBuf = [horizontal](std::vector<uint32_t>& buf, int bw, int bh) {
        if (static_cast<int>(buf.size()) < bw * bh) return;
        for (int y = 0; y < bh; ++y) {
            for (int x = 0; x < bw; ++x) {
                int sx = horizontal ? (bw - 1 - x) : x;
                int sy = horizontal ? y : (bh - 1 - y);
                if (sy * bw + sx <= y * bw + x) continue;
                std::swap(buf[static_cast<size_t>(y) * bw + x],
                          buf[static_cast<size_t>(sy) * bw + sx]);
            }
        }
    };

    flipBuf(floating.pixels, floating.w, floating.h);
    flipBuf(floating.basePixels, floating.baseW, floating.baseH);

    if (!sel.mask.empty() && sel.mask.size() == static_cast<size_t>(floating.w) * floating.h) {
        for (int y = 0; y < floating.h; ++y) {
            for (int x = 0; x < floating.w; ++x) {
                int sx = horizontal ? (floating.w - 1 - x) : x;
                int sy = horizontal ? y : (floating.h - 1 - y);
                if (sy * floating.w + sx <= y * floating.w + x) continue;
                std::swap(sel.mask[static_cast<size_t>(y) * floating.w + x],
                          sel.mask[static_cast<size_t>(sy) * floating.w + sx]);
            }
        }
    }

    floating.transformed = true;
    return true;
}

int promoteFloatingSelectionToNewLayerCmd(SpriteDocument& doc,
                                          UndoManager& undo,
                                          SelectionRect& sel,
                                          FloatingSelection& floating) {
    if (!floating.active) {
        if (!beginSelectionDragCmd(doc, sel, floating)) return -1;
    }
    if (!floating.active ||
        floating.frameIdx < 0 || floating.frameIdx >= static_cast<int>(doc.frames.size()) ||
        floating.layerIdx < 0 || floating.layerIdx >= static_cast<int>(doc.layers.size()) ||
        (doc.layers[floating.layerIdx].flags & 2) == 0) {
        return -1;
    }

    undo.pushSnapshot(doc);
    Cel& srcCel = doc.ensureEditableCel(floating.frameIdx, floating.layerIdx);
    for (int y = 0; y < floating.origH; ++y) {
        for (int x = 0; x < floating.origW; ++x) {
            size_t idx = static_cast<size_t>(y) * floating.origW + x;
            if (idx < floating.origMask.size() && floating.origMask[idx] != 0) {
                doc.setCelPixelRgba(srcCel, floating.origX + x, floating.origY + y, 0u);
            }
        }
    }

    Layer newLayer;
    newLayer.name = "Selection " + std::to_string(doc.layers.size() + 1);
    newLayer.visible = true;
    newLayer.opacity = 255;
    newLayer.flags = 3;
    newLayer.childLevel = doc.layers[floating.layerIdx].childLevel;

    int insertIdx = floating.layerIdx + 1;
    doc.layers.insert(doc.layers.begin() + insertIdx, std::move(newLayer));

    for (auto& frame : doc.frames) {
        std::unordered_map<int, Cel> updated;
        for (auto& kv : frame.cels) {
            if (kv.first < insertIdx) {
                updated[kv.first] = std::move(kv.second);
            } else {
                updated[kv.first + 1] = std::move(kv.second);
            }
        }
        frame.cels = std::move(updated);
    }

    Cel& dstCel = doc.ensureEditableCel(floating.frameIdx, insertIdx);
    for (int y = 0; y < floating.h; ++y) {
        for (int x = 0; x < floating.w; ++x) {
            size_t idx = static_cast<size_t>(y) * floating.w + x;
            if (idx >= floating.pixels.size()) continue;
            uint32_t p = floating.pixels[idx];
            if (rgbaA(p) > 0) {
                doc.setCelPixelRgba(dstCel, floating.curX + x, floating.curY + y, p);
            }
        }
    }

    doc.activeLayer = insertIdx;
    floating = FloatingSelection{};
    sel = SelectionRect{};
    return insertIdx;
}

void flipSelectionCmd(SpriteDocument& doc,
                      UndoManager& undo,
                      SelectionRect& sel,
                      bool horizontal) {
    if (!validActiveTarget(doc) || isActiveLayerLocked(doc)) return;
    SelectionRect region = sel.active ? clampSelection(doc, sel)
                                      : SelectionRect{0, 0, doc.width, doc.height, true, {}};
    if (region.w <= 0 || region.h <= 0) return;

    undo.pushSnapshot(doc);
    Cel& cel = doc.ensureEditableCel(doc.activeFrame, doc.activeLayer);
    std::vector<uint32_t> copy(static_cast<size_t>(region.w) * region.h, 0u);
    for (int y = 0; y < region.h; ++y) {
        for (int x = 0; x < region.w; ++x) {
            if (!sel.active || inSelMask(sel, region.x + x, region.y + y)) {
                copy[static_cast<size_t>(y) * region.w + x] =
                    doc.getCelPixelRgba(cel, region.x + x, region.y + y);
                if (sel.active && !sel.mask.empty()) {
                    doc.setCelPixelRgba(cel, region.x + x, region.y + y, 0u);
                }
            }
        }
    }
    std::vector<uint8_t> newMask;
    if (sel.active && !sel.mask.empty() && sel.mask.size() == static_cast<size_t>(sel.w) * sel.h) {
        newMask.assign(sel.mask.size(), 0);
    }
    for (int y = 0; y < region.h; ++y) {
        for (int x = 0; x < region.w; ++x) {
            int sx = horizontal ? (region.w - 1 - x) : x;
            int sy = horizontal ? y : (region.h - 1 - y);
            uint32_t p = copy[static_cast<size_t>(sy) * region.w + sx];
            if (!sel.active || sel.mask.empty()) {
                doc.setCelPixelRgba(cel, region.x + x, region.y + y, p);
            } else {
                int slx = region.x + sx - sel.x;
                int sly = region.y + sy - sel.y;
                if (slx >= 0 && sly >= 0 && slx < sel.w && sly < sel.h &&
                    sel.mask[static_cast<size_t>(sly) * sel.w + slx] != 0) {
                    doc.setCelPixelRgba(cel, region.x + x, region.y + y, p);
                    int dlx = region.x + x - sel.x;
                    int dly = region.y + y - sel.y;
                    if (!newMask.empty() && dlx >= 0 && dly >= 0 && dlx < sel.w && dly < sel.h) {
                        newMask[static_cast<size_t>(dly) * sel.w + dlx] = 1;
                    }
                }
            }
        }
    }
    if (!newMask.empty()) {
        sel.mask = std::move(newMask);
    }
}

bool copySelectionCmd(const SpriteDocument& doc,
                      const SelectionRect& sel,
                      ClipboardBuffer& clip) {
    if (!validActiveTarget(doc)) return false;
    SelectionRect region = sel.active ? clampSelection(doc, sel)
                                      : SelectionRect{0, 0, doc.width, doc.height, true, {}};
    if (region.w <= 0 || region.h <= 0) return false;

    const Cel* cel = doc.resolveCel(doc.activeFrame, doc.activeLayer);
    clip.w = region.w;
    clip.h = region.h;
    clip.rgba.assign(static_cast<size_t>(region.w) * region.h, 0u);
    if (!cel) return true;

    for (int y = 0; y < region.h; ++y) {
        for (int x = 0; x < region.w; ++x) {
            if (sel.active && !inSelMask(sel, region.x + x, region.y + y)) continue;
            clip.rgba[static_cast<size_t>(y) * region.w + x] =
                doc.getCelPixelRgba(*cel, region.x + x, region.y + y);
        }
    }
    return true;
}

bool pasteClipboardCmd(SpriteDocument& doc,
                       UndoManager& undo,
                       const ClipboardBuffer& clip,
                       int dstX,
                       int dstY) {
    if (!validActiveTarget(doc) || isActiveLayerLocked(doc) || clip.empty()) return false;
    undo.pushSnapshot(doc);
    Cel& cel = doc.ensureEditableCel(doc.activeFrame, doc.activeLayer);
    for (int y = 0; y < clip.h; ++y) {
        for (int x = 0; x < clip.w; ++x) {
            uint32_t p = clip.rgba[static_cast<size_t>(y) * clip.w + x];
            if (rgbaA(p) > 0) {
                doc.setCelPixelRgba(cel, dstX + x, dstY + y, p);
            }
        }
    }
    return true;
}

void deleteSelectionCmd(SpriteDocument& doc,
                        UndoManager& undo,
                        const SelectionRect& sel) {
    if (!validActiveTarget(doc) || isActiveLayerLocked(doc)) return;
    SelectionRect region = sel.active ? clampSelection(doc, sel)
                                      : SelectionRect{0, 0, doc.width, doc.height, true, {}};
    if (region.w <= 0 || region.h <= 0) return;

    undo.pushSnapshot(doc);
    Cel& cel = doc.ensureEditableCel(doc.activeFrame, doc.activeLayer);
    for (int y = 0; y < region.h; ++y) {
        for (int x = 0; x < region.w; ++x) {
            if (sel.active && !inSelMask(sel, region.x + x, region.y + y)) continue;
            doc.setCelPixelRgba(cel, region.x + x, region.y + y, 0u);
        }
    }
}

bool stampClipboardCmd(SpriteDocument& doc,
                       UndoManager& undo,
                       const ClipboardBuffer& clip,
                       int cx,
                       int cy,
                       const DrawOptions& opts) {
    if (!validActiveTarget(doc) || isActiveLayerLocked(doc) || clip.empty()) return false;
    undo.pushSnapshot(doc);
    Cel& cel = doc.ensureEditableCel(doc.activeFrame, doc.activeLayer);
    int ox = cx - clip.w / 2;
    int oy = cy - clip.h / 2;
    for (int y = 0; y < clip.h; ++y) {
        for (int x = 0; x < clip.w; ++x) {
            uint32_t p = clip.rgba[static_cast<size_t>(y) * clip.w + x];
            if (rgbaA(p) == 0) continue;
            auto stampOne = [&](int tx, int ty) {
                if (opts.tiled) {
                    tx = wrapCoord(tx, doc.width);
                    ty = wrapCoord(ty, doc.height);
                }
                doc.setCelPixelRgba(cel, tx, ty, p);
            };
            int px = ox + x;
            int py = oy + y;
            stampOne(px, py);
            if (opts.symmetryH) stampOne(doc.width - 1 - px, py);
            if (opts.symmetryV) stampOne(px, doc.height - 1 - py);
            if (opts.symmetryH && opts.symmetryV) stampOne(doc.width - 1 - px, doc.height - 1 - py);
        }
    }
    return true;
}

void blitRgbaCmd(SpriteDocument& doc,
                 UndoManager& undo,
                 int dstX,
                 int dstY,
                 int w,
                 int h,
                 const std::vector<uint32_t>& abgrPixels) {
    if (!validActiveTarget(doc) || isActiveLayerLocked(doc) || w <= 0 || h <= 0) return;
    undo.pushSnapshot(doc);
    Cel& cel = doc.ensureEditableCel(doc.activeFrame, doc.activeLayer);
    for (int y = 0; y < h; ++y) {
        for (int x = 0; x < w; ++x) {
            size_t idx = static_cast<size_t>(y) * w + x;
            if (idx >= abgrPixels.size()) break;
            uint32_t p = abgrPixels[idx];
            if (rgbaA(p) > 0) {
                doc.setCelPixelRgba(cel, dstX + x, dstY + y, p);
            }
        }
    }
}

bool magicWandSelectCmd(const SpriteDocument& doc,
                        SelectionRect& sel,
                        int x,
                        int y,
                        bool contiguous) {
    if (!validActiveTarget(doc)) return false;
    if (x < 0 || y < 0 || x >= doc.width || y >= doc.height) return false;
    const Cel* cel = doc.resolveCel(doc.activeFrame, doc.activeLayer);
    auto getPx = [&](int px, int py) -> uint32_t {
        return cel ? doc.getCelPixelRgba(*cel, px, py) : 0u;
    };

    uint32_t target = getPx(x, y);
    std::vector<uint8_t> hit(static_cast<size_t>(doc.width) * doc.height, 0);
    int minX = doc.width, minY = doc.height, maxX = -1, maxY = -1;

    if (!contiguous) {
        for (int py = 0; py < doc.height; ++py) {
            for (int px = 0; px < doc.width; ++px) {
                if (getPx(px, py) == target) {
                    hit[static_cast<size_t>(py) * doc.width + px] = 1;
                    minX = std::min(minX, px); maxX = std::max(maxX, px);
                    minY = std::min(minY, py); maxY = std::max(maxY, py);
                }
            }
        }
    } else {
        std::queue<std::pair<int, int>> q;
        q.emplace(x, y);
        hit[static_cast<size_t>(y) * doc.width + x] = 1;
        const int dx4[4] = {1, -1, 0, 0};
        const int dy4[4] = {0, 0, 1, -1};
        while (!q.empty()) {
            auto [cx, cy] = q.front();
            q.pop();
            minX = std::min(minX, cx); maxX = std::max(maxX, cx);
            minY = std::min(minY, cy); maxY = std::max(maxY, cy);
            for (int k = 0; k < 4; ++k) {
                int nx = cx + dx4[k];
                int ny = cy + dy4[k];
                if (nx < 0 || ny < 0 || nx >= doc.width || ny >= doc.height) continue;
                size_t idx = static_cast<size_t>(ny) * doc.width + nx;
                if (!hit[idx] && getPx(nx, ny) == target) {
                    hit[idx] = 1;
                    q.emplace(nx, ny);
                }
            }
        }
    }

    if (maxX < minX || maxY < minY) return false;
    sel.x = minX;
    sel.y = minY;
    sel.w = maxX - minX + 1;
    sel.h = maxY - minY + 1;
    sel.active = true;
    sel.mask.assign(static_cast<size_t>(sel.w) * sel.h, 0);
    for (int py = minY; py <= maxY; ++py) {
        for (int px = minX; px <= maxX; ++px) {
            if (hit[static_cast<size_t>(py) * doc.width + px]) {
                sel.mask[static_cast<size_t>(py - minY) * sel.w + (px - minX)] = 1;
            }
        }
    }
    return true;
}

bool lassoSelectCmd(const SpriteDocument& doc,
                    SelectionRect& sel,
                    const std::vector<std::pair<int, int>>& polygon) {
    if (polygon.size() < 3 || doc.width <= 0 || doc.height <= 0) return false;
    std::vector<std::pair<int, int>> clipped;
    clipped.reserve(polygon.size());
    int minX = doc.width, minY = doc.height, maxX = -1, maxY = -1;
    for (const auto& p : polygon) {
        int cx = std::clamp(p.first, 0, doc.width - 1);
        int cy = std::clamp(p.second, 0, doc.height - 1);
        clipped.emplace_back(cx, cy);
        minX = std::min(minX, cx);
        maxX = std::max(maxX, cx);
        minY = std::min(minY, cy);
        maxY = std::max(maxY, cy);
    }
    if (maxX < minX || maxY < minY) return false;

    int w = maxX - minX + 1;
    int h = maxY - minY + 1;
    std::vector<uint8_t> mask(static_cast<size_t>(w) * h, 0);
    size_t count = 0;
    auto mark = [&](int px, int py) {
        if (px < minX || px > maxX || py < minY || py > maxY) return;
        size_t idx = static_cast<size_t>(py - minY) * w + (px - minX);
        if (mask[idx] == 0) {
            mask[idx] = 1;
            ++count;
        }
    };

    // Rasterize polygon edges with Bresenham so boundary pixels are always selected
    for (size_t i = 0, j = clipped.size() - 1; i < clipped.size(); j = i++) {
        int x0 = clipped[j].first;
        int y0 = clipped[j].second;
        int x1 = clipped[i].first;
        int y1 = clipped[i].second;
        int dx = std::abs(x1 - x0);
        int sx = x0 < x1 ? 1 : -1;
        int dy = -std::abs(y1 - y0);
        int sy = y0 < y1 ? 1 : -1;
        int err = dx + dy;
        while (true) {
            mark(x0, y0);
            if (x0 == x1 && y0 == y1) break;
            int e2 = 2 * err;
            if (e2 >= dy) { err += dy; x0 += sx; }
            if (e2 <= dx) { err += dx; y0 += sy; }
        }
    }

    // Even-odd interior fill
    for (int py = minY; py <= maxY; ++py) {
        double fy = py + 0.5;
        for (int px = minX; px <= maxX; ++px) {
            double fx = px + 0.5;
            bool inside = false;
            for (size_t i = 0, j = clipped.size() - 1; i < clipped.size(); j = i++) {
                double xi = clipped[i].first + 0.5;
                double yi = clipped[i].second + 0.5;
                double xj = clipped[j].first + 0.5;
                double yj = clipped[j].second + 0.5;
                bool intersect = ((yi > fy) != (yj > fy)) &&
                    (fx < (xj - xi) * (fy - yi) / ((yj - yi) == 0.0 ? 1e-9 : (yj - yi)) + xi);
                if (intersect) inside = !inside;
            }
            if (inside) mark(px, py);
        }
    }
    if (count == 0) return false;
    sel.x = minX;
    sel.y = minY;
    sel.w = w;
    sel.h = h;
    sel.active = true;
    sel.mask = std::move(mask);
    return true;
}

bool moveLayerCmd(SpriteDocument& doc, UndoManager& undo, int layerIndex, int delta) {
    int lc = static_cast<int>(doc.layers.size());
    int target = layerIndex + delta;
    if (layerIndex < 0 || layerIndex >= lc || target < 0 || target >= lc || delta == 0) {
        return false;
    }
    undo.pushSnapshot(doc);
    std::swap(doc.layers[layerIndex], doc.layers[target]);
    for (auto& frame : doc.frames) {
        auto itA = frame.cels.find(layerIndex);
        auto itB = frame.cels.find(target);
        bool hasA = (itA != frame.cels.end());
        bool hasB = (itB != frame.cels.end());
        Cel celA = hasA ? std::move(itA->second) : Cel{};
        Cel celB = hasB ? std::move(itB->second) : Cel{};
        if (hasA) frame.cels.erase(layerIndex);
        if (hasB) frame.cels.erase(target);
        if (hasA) frame.cels[target] = std::move(celA);
        if (hasB) frame.cels[layerIndex] = std::move(celB);
    }
    doc.activeLayer = target;
    return true;
}

int duplicateLayerCmd(SpriteDocument& doc, UndoManager& undo, int layerIndex) {
    int lc = static_cast<int>(doc.layers.size());
    if (layerIndex < 0 || layerIndex >= lc) return -1;
    undo.pushSnapshot(doc);
    Layer copy = doc.layers[layerIndex];
    copy.name += " Copy";
    int insertIdx = layerIndex + 1;
    doc.layers.insert(doc.layers.begin() + insertIdx, std::move(copy));

    for (auto& frame : doc.frames) {
        std::unordered_map<int, Cel> updated;
        for (auto& kv : frame.cels) {
            if (kv.first < insertIdx) {
                updated[kv.first] = kv.second;
            } else {
                updated[kv.first + 1] = kv.second;
            }
        }
        auto srcIt = frame.cels.find(layerIndex);
        if (srcIt != frame.cels.end()) {
            updated[insertIdx] = srcIt->second;
        }
        frame.cels = std::move(updated);
    }
    doc.activeLayer = insertIdx;
    return insertIdx;
}

bool mergeLayerDownCmd(SpriteDocument& doc, UndoManager& undo, int layerIndex) {
    int lc = static_cast<int>(doc.layers.size());
    if (layerIndex <= 0 || layerIndex >= lc) return false;
    int belowIdx = layerIndex - 1;
    if (doc.layers[layerIndex].isGroup || doc.layers[belowIdx].isGroup) return false;

    undo.pushSnapshot(doc);
    const Layer topLayer = doc.layers[layerIndex];

    for (size_t fi = 0; fi < doc.frames.size(); ++fi) {
        const Cel* topResolved = doc.resolveCel(static_cast<int>(fi), layerIndex);
        if (!topResolved || topResolved->isEmpty()) continue;

        Cel topCopy = *topResolved;
        Cel& dstCel = doc.ensureEditableCel(static_cast<int>(fi), belowIdx);
        uint8_t combinedOpacity = static_cast<uint8_t>(
            (static_cast<int>(topLayer.opacity) * static_cast<int>(topCopy.opacity) + 127) / 255);

        for (int y = 0; y < doc.height; ++y) {
            for (int x = 0; x < doc.width; ++x) {
                uint32_t sp = doc.getCelPixelRgba(topCopy, x, y);
                if (rgbaA(sp) == 0) continue;
                uint32_t dp = doc.getCelPixelRgba(dstCel, x, y);
                uint32_t merged = blendPixel(dp, sp, topLayer.blendMode, combinedOpacity);
                doc.setCelPixelRgba(dstCel, x, y, merged);
            }
        }
    }

    doc.layers.erase(doc.layers.begin() + layerIndex);
    for (auto& frame : doc.frames) {
        std::unordered_map<int, Cel> updated;
        for (auto& kv : frame.cels) {
            if (kv.first < layerIndex) updated[kv.first] = std::move(kv.second);
            else if (kv.first > layerIndex) updated[kv.first - 1] = std::move(kv.second);
        }
        frame.cels = std::move(updated);
    }
    doc.activeLayer = belowIdx;
    return true;
}

namespace {

bool cropOrResizeCanvas(SpriteDocument& doc,
                        UndoManager& undo,
                        int cw,
                        int ch,
                        int offX,
                        int offY) {
    undo.pushSnapshot(doc);
    int oldW = doc.width;
    int oldH = doc.height;
    for (size_t fi = 0; fi < doc.frames.size(); ++fi) {
        for (int li = 0; li < static_cast<int>(doc.layers.size()); ++li) {
            auto it = doc.frames[fi].cels.find(li);
            if (it == doc.frames[fi].cels.end() || it->second.linkedFrame >= 0) continue;
            Cel& oldCel = it->second;
            Cel newCel;
            newCel.x = 0;
            newCel.y = 0;
            newCel.w = cw;
            newCel.h = ch;
            newCel.opacity = oldCel.opacity;
            if (doc.colorMode == ColorMode::RGBA) {
                newCel.rgba.assign(static_cast<size_t>(cw) * ch, 0u);
                for (int y = 0; y < ch; ++y) {
                    int wy = y - offY;
                    if (wy < 0 || wy >= oldH) continue;
                    for (int x = 0; x < cw; ++x) {
                        int wx = x - offX;
                        if (wx < 0 || wx >= oldW) continue;
                        newCel.rgba[static_cast<size_t>(y) * cw + x] =
                            doc.getCelPixelRgba(oldCel, wx, wy);
                    }
                }
            } else {
                newCel.indexed.assign(static_cast<size_t>(cw) * ch, doc.transparentIndex);
                for (int y = 0; y < ch; ++y) {
                    int wy = y - offY;
                    if (wy < 0 || wy >= oldH) continue;
                    int sy = wy - oldCel.y;
                    if (sy < 0 || sy >= oldCel.h) continue;
                    for (int x = 0; x < cw; ++x) {
                        int wx = x - offX;
                        if (wx < 0 || wx >= oldW) continue;
                        int sx = wx - oldCel.x;
                        if (sx >= 0 && sx < oldCel.w) {
                            size_t sIdx = static_cast<size_t>(sy) * oldCel.w + sx;
                            if (sIdx < oldCel.indexed.size()) {
                                newCel.indexed[static_cast<size_t>(y) * cw + x] = oldCel.indexed[sIdx];
                            }
                        }
                    }
                }
            }
            oldCel = std::move(newCel);
        }
    }
    doc.width = cw;
    doc.height = ch;
    return true;
}

} // namespace

bool resizeCanvasCmd(SpriteDocument& doc,
                     UndoManager& undo,
                     int newW,
                     int newH,
                     int anchorX,
                     int anchorY) {
    int cw = std::clamp(newW, 1, 2048);
    int ch = std::clamp(newH, 1, 2048);
    if (cw == doc.width && ch == doc.height) return false;
    int offX = (anchorX < 0) ? 0 : (anchorX > 0 ? (cw - doc.width) : (cw - doc.width) / 2);
    int offY = (anchorY < 0) ? 0 : (anchorY > 0 ? (ch - doc.height) : (ch - doc.height) / 2);
    return cropOrResizeCanvas(doc, undo, cw, ch, offX, offY);
}

bool cropToSelectionCmd(SpriteDocument& doc, UndoManager& undo, SelectionRect& sel) {
    if (!sel.active) return false;
    SelectionRect region = clampSelection(doc, sel);
    if (region.w <= 0 || region.h <= 0) return false;
    if (region.x == 0 && region.y == 0 && region.w == doc.width && region.h == doc.height) {
        return false;
    }
    bool ok = cropOrResizeCanvas(doc, undo, region.w, region.h, -region.x, -region.y);
    if (ok) {
        sel = SelectionRect{};
    }
    return ok;
}

bool trimCanvasCmd(SpriteDocument& doc, UndoManager& undo) {
    int minX = doc.width;
    int minY = doc.height;
    int maxX = -1;
    int maxY = -1;
    for (int fi = 0; fi < static_cast<int>(doc.frames.size()); ++fi) {
        for (int li = 0; li < static_cast<int>(doc.layers.size()); ++li) {
            if (doc.layers[li].isGroup) continue;
            const Cel* cel = doc.resolveCel(fi, li);
            if (!cel || cel->isEmpty()) continue;
            int x0 = std::max(0, cel->x);
            int y0 = std::max(0, cel->y);
            int x1 = std::min(doc.width, cel->x + cel->w);
            int y1 = std::min(doc.height, cel->y + cel->h);
            for (int y = y0; y < y1; ++y) {
                for (int x = x0; x < x1; ++x) {
                    if (rgbaA(doc.getCelPixelRgba(*cel, x, y)) > 0) {
                        minX = std::min(minX, x);
                        minY = std::min(minY, y);
                        maxX = std::max(maxX, x);
                        maxY = std::max(maxY, y);
                    }
                }
            }
        }
    }
    if (maxX < minX || maxY < minY) return false;
    if (minX == 0 && minY == 0 && maxX == doc.width - 1 && maxY == doc.height - 1) return false;
    return cropOrResizeCanvas(doc, undo, maxX - minX + 1, maxY - minY + 1, -minX, -minY);
}

bool upscale2xEpxCmd(SpriteDocument& doc, UndoManager& undo) {
    if (doc.width * 2 > 2048 || doc.height * 2 > 2048) return false;
    undo.pushSnapshot(doc);
    int w = doc.width;
    int h = doc.height;
    int nw = w * 2;
    int nh = h * 2;

    for (size_t fi = 0; fi < doc.frames.size(); ++fi) {
        for (int li = 0; li < static_cast<int>(doc.layers.size()); ++li) {
            auto it = doc.frames[fi].cels.find(li);
            if (it == doc.frames[fi].cels.end() || it->second.linkedFrame >= 0) continue;
            Cel oldCel = it->second;
            std::vector<uint32_t> src(static_cast<size_t>(w) * h, 0u);
            for (int y = 0; y < h; ++y) {
                for (int x = 0; x < w; ++x) {
                    src[static_cast<size_t>(y) * w + x] = doc.getCelPixelRgba(oldCel, x, y);
                }
            }
            auto at = [&](int px, int py) -> uint32_t {
                return src[static_cast<size_t>(std::clamp(py, 0, h - 1)) * w +
                           std::clamp(px, 0, w - 1)];
            };

            Cel& dst = it->second;
            dst.x = 0;
            dst.y = 0;
            dst.w = nw;
            dst.h = nh;
            if (doc.colorMode == ColorMode::RGBA) {
                dst.rgba.assign(static_cast<size_t>(nw) * nh, 0u);
                dst.indexed.clear();
            } else {
                dst.indexed.assign(static_cast<size_t>(nw) * nh, doc.transparentIndex);
                dst.rgba.clear();
            }

            doc.width = nw;
            doc.height = nh;
            for (int y = 0; y < h; ++y) {
                for (int x = 0; x < w; ++x) {
                    uint32_t P = at(x, y);
                    uint32_t A = at(x, y - 1);
                    uint32_t B = at(x + 1, y);
                    uint32_t C = at(x - 1, y);
                    uint32_t D = at(x, y + 1);
                    uint32_t p1 = P, p2 = P, p3 = P, p4 = P;
                    if (C == A && C != D && A != B) p1 = A;
                    if (A == B && A != C && B != D) p2 = B;
                    if (D == C && D != B && C != A) p3 = C;
                    if (B == D && B != A && D != C) p4 = D;
                    doc.setCelPixelRgba(dst, x * 2, y * 2, p1);
                    doc.setCelPixelRgba(dst, x * 2 + 1, y * 2, p2);
                    doc.setCelPixelRgba(dst, x * 2, y * 2 + 1, p3);
                    doc.setCelPixelRgba(dst, x * 2 + 1, y * 2 + 1, p4);
                }
            }
            doc.width = w;
            doc.height = h;
        }
    }
    doc.width = nw;
    doc.height = nh;
    return true;
}

bool isLayerEffectivelyLocked(const SpriteDocument& doc, int layerIndex) {
    int lc = static_cast<int>(doc.layers.size());
    if (layerIndex < 0 || layerIndex >= lc) return true;
    const Layer& target = doc.layers[layerIndex];
    if (target.isGroup || (target.flags & 2) == 0) return true;

    uint16_t curLevel = target.childLevel;
    for (int p = layerIndex - 1; p >= 0 && curLevel > 0; --p) {
        if (doc.layers[p].childLevel < curLevel) {
            if (doc.layers[p].isGroup && (doc.layers[p].flags & 2) == 0) {
                return true;
            }
            curLevel = doc.layers[p].childLevel;
        }
    }
    return false;
}

bool isActiveLayerLocked(const SpriteDocument& doc) {
    if (doc.activeLayer < 0 || doc.activeLayer >= static_cast<int>(doc.layers.size())) {
        return false;
    }
    return isLayerEffectivelyLocked(doc, doc.activeLayer);
}

int layerSubtreeEnd(const SpriteDocument& doc, int layerIndex) {
    int lc = static_cast<int>(doc.layers.size());
    if (layerIndex < 0 || layerIndex >= lc) return layerIndex;
    if (!doc.layers[layerIndex].isGroup) return layerIndex + 1;
    uint16_t baseLevel = doc.layers[layerIndex].childLevel;
    int end = layerIndex + 1;
    while (end < lc && doc.layers[end].childLevel > baseLevel) {
        ++end;
    }
    return end;
}

int addGroupLayerCmd(SpriteDocument& doc, UndoManager& undo, const std::string& name) {
    undo.pushSnapshot(doc);
    Layer g;
    size_t start = name.find_first_not_of(" \t\r\n");
    if (start != std::string::npos) {
        size_t end = name.find_last_not_of(" \t\r\n");
        g.name = name.substr(start, end - start + 1);
    }
    if (g.name.empty()) {
        g.name = "Group " + std::to_string(doc.layers.size() + 1);
    }
    g.visible = true;
    g.opacity = 255;
    g.blendMode = BlendMode::NORMAL;
    g.isGroup = true;
    g.childLevel = 0;
    g.flags = 3;
    doc.layers.push_back(std::move(g));
    doc.activeLayer = static_cast<int>(doc.layers.size()) - 1;
    return doc.activeLayer;
}

bool setLayerCollapsedCmd(SpriteDocument& doc, int layerIndex, bool collapsed) {
    if (layerIndex < 0 || layerIndex >= static_cast<int>(doc.layers.size())) return false;
    if (!doc.layers[layerIndex].isGroup) return false;
    uint16_t cur = doc.layers[layerIndex].flags;
    doc.layers[layerIndex].flags = collapsed
        ? static_cast<uint16_t>(cur | 32u)
        : static_cast<uint16_t>(cur & ~32u);
    return true;
}

bool setLayerParentCmd(SpriteDocument& doc,
                       UndoManager& undo,
                       int layerIndex,
                       int parentGroupIndex) {
    int lc = static_cast<int>(doc.layers.size());
    if (layerIndex < 0 || layerIndex >= lc) return false;

    int subStart = layerIndex;
    int subEnd = layerSubtreeEnd(doc, layerIndex);
    int subCount = subEnd - subStart;

    int newBaseLevel = 0;
    int rawInsert = lc;
    if (parentGroupIndex >= 0) {
        if (parentGroupIndex >= lc || !doc.layers[parentGroupIndex].isGroup) return false;
        if (parentGroupIndex >= subStart && parentGroupIndex < subEnd) return false;
        newBaseLevel = static_cast<int>(doc.layers[parentGroupIndex].childLevel) + 1;
        rawInsert = layerSubtreeEnd(doc, parentGroupIndex);
    } else {
        if (doc.layers[layerIndex].childLevel == 0) return false;
        newBaseLevel = 0;
        int rootIdx = layerIndex;
        for (int p = layerIndex - 1; p >= 0; --p) {
            if (doc.layers[p].childLevel == 0) {
                rootIdx = p;
                break;
            }
        }
        rawInsert = layerSubtreeEnd(doc, rootIdx);
    }

    int oldBaseLevel = static_cast<int>(doc.layers[layerIndex].childLevel);
    int levelDelta = newBaseLevel - oldBaseLevel;

    undo.pushSnapshot(doc);

    std::vector<int> remaining;
    remaining.reserve(static_cast<size_t>(lc));
    std::vector<int> moved;
    moved.reserve(static_cast<size_t>(subCount));
    for (int i = 0; i < lc; ++i) {
        if (i >= subStart && i < subEnd) {
            moved.push_back(i);
        } else {
            remaining.push_back(i);
        }
    }

    int insertPos = rawInsert;
    if (insertPos > subStart) {
        insertPos -= subCount;
    }
    insertPos = std::clamp(insertPos, 0, static_cast<int>(remaining.size()));
    remaining.insert(remaining.begin() + insertPos, moved.begin(), moved.end());

    std::vector<int> oldToNew(static_cast<size_t>(lc), 0);
    std::vector<Layer> newLayers;
    newLayers.reserve(static_cast<size_t>(lc));
    for (int newIdx = 0; newIdx < lc; ++newIdx) {
        int oldIdx = remaining[newIdx];
        oldToNew[oldIdx] = newIdx;
        Layer l = doc.layers[oldIdx];
        if (oldIdx >= subStart && oldIdx < subEnd) {
            int updatedLevel = std::max(0, static_cast<int>(l.childLevel) + levelDelta);
            l.childLevel = static_cast<uint16_t>(updatedLevel);
        }
        newLayers.push_back(std::move(l));
    }

    for (auto& frame : doc.frames) {
        std::unordered_map<int, Cel> updated;
        for (auto& kv : frame.cels) {
            if (kv.first >= 0 && kv.first < lc) {
                updated[oldToNew[kv.first]] = std::move(kv.second);
            }
        }
        frame.cels = std::move(updated);
    }

    doc.layers = std::move(newLayers);
    doc.activeLayer = oldToNew[layerIndex];
    return true;
}

bool clearCelCmd(SpriteDocument& doc, UndoManager& undo, int frameIndex, int layerIndex) {
    if (frameIndex < 0 || frameIndex >= static_cast<int>(doc.frames.size())) return false;
    if (layerIndex < 0 || layerIndex >= static_cast<int>(doc.layers.size())) return false;
    if (isLayerEffectivelyLocked(doc, layerIndex)) return false;
    auto& cels = doc.frames[frameIndex].cels;
    if (cels.find(layerIndex) == cels.end()) return false;
    undo.pushSnapshot(doc);
    cels.erase(layerIndex);
    return true;
}

bool unlinkCelCmd(SpriteDocument& doc, UndoManager& undo, int frameIndex, int layerIndex) {
    if (frameIndex < 0 || frameIndex >= static_cast<int>(doc.frames.size())) return false;
    if (layerIndex < 0 || layerIndex >= static_cast<int>(doc.layers.size())) return false;
    if (isLayerEffectivelyLocked(doc, layerIndex)) return false;
    auto& cels = doc.frames[frameIndex].cels;
    auto it = cels.find(layerIndex);
    if (it == cels.end() || it->second.linkedFrame < 0) return false;

    const Cel* resolved = doc.resolveCel(frameIndex, layerIndex);
    undo.pushSnapshot(doc);
    Cel copy = resolved ? *resolved : Cel{};
    copy.linkedFrame = -1;
    doc.frames[frameIndex].cels[layerIndex] = std::move(copy);
    return true;
}

bool renameLayerCmd(SpriteDocument& doc, UndoManager& undo, int layerIndex, const std::string& newName) {
    if (layerIndex < 0 || layerIndex >= static_cast<int>(doc.layers.size())) return false;
    size_t start = newName.find_first_not_of(" \t\r\n");
    if (start == std::string::npos) return false;
    size_t end = newName.find_last_not_of(" \t\r\n");
    std::string trimmed = newName.substr(start, end - start + 1);
    if (trimmed.empty() || trimmed == doc.layers[layerIndex].name) return false;
    undo.pushSnapshot(doc);
    doc.layers[layerIndex].name = std::move(trimmed);
    return true;
}

bool setLayerLockedCmd(SpriteDocument& doc, UndoManager& undo, int layerIndex, bool locked) {
    if (layerIndex < 0 || layerIndex >= static_cast<int>(doc.layers.size())) return false;
    uint16_t curFlags = doc.layers[layerIndex].flags;
    uint16_t nextFlags = locked ? static_cast<uint16_t>(curFlags & ~2u) : static_cast<uint16_t>(curFlags | 2u);
    if (nextFlags == curFlags) return true;
    undo.pushSnapshot(doc);
    doc.layers[layerIndex].flags = nextFlags;
    return true;
}

bool convertColorModeCmd(SpriteDocument& doc, UndoManager& undo, ColorMode targetMode) {
    if (doc.colorMode == targetMode) return false;
    undo.pushSnapshot(doc);

    if (targetMode == ColorMode::INDEXED) {
        if (doc.palette.empty()) {
            doc.initDefaultPalette();
        }
        doc.transparentIndex = 0;
        if (!doc.palette.empty() && rgbaA(doc.palette[0]) > 0 && doc.palette.size() < 256) {
            doc.palette.insert(doc.palette.begin(), 0x00000000u);
        }
        // Switch colorMode before calling findNearestPaletteIndex so transparentIndex is skipped.
        doc.colorMode = ColorMode::INDEXED;
        for (auto& frame : doc.frames) {
            for (auto& kv : frame.cels) {
                Cel& cel = kv.second;
                if (cel.linkedFrame >= 0 || cel.isEmpty()) continue;
                size_t pxCount = static_cast<size_t>(cel.w) * cel.h;
                std::vector<uint8_t> idxBuf(pxCount, doc.transparentIndex);
                for (size_t i = 0; i < pxCount && i < cel.rgba.size(); ++i) {
                    uint32_t p = cel.rgba[i];
                    if (rgbaA(p) >= 128) {
                        idxBuf[i] = doc.findNearestPaletteIndex(p);
                    }
                }
                cel.indexed = std::move(idxBuf);
                cel.rgba.clear();
            }
        }
    } else {
        for (auto& frame : doc.frames) {
            for (auto& kv : frame.cels) {
                Cel& cel = kv.second;
                if (cel.linkedFrame >= 0 || cel.isEmpty()) continue;
                size_t pxCount = static_cast<size_t>(cel.w) * cel.h;
                std::vector<uint32_t> rgbaBuf(pxCount, 0u);
                for (int y = 0; y < cel.h; ++y) {
                    for (int x = 0; x < cel.w; ++x) {
                        rgbaBuf[static_cast<size_t>(y) * cel.w + x] =
                            doc.getCelPixelRgba(cel, cel.x + x, cel.y + y);
                    }
                }
                cel.rgba = std::move(rgbaBuf);
                cel.indexed.clear();
            }
        }
        doc.colorMode = ColorMode::RGBA;
    }
    return true;
}

int replaceColorCmd(SpriteDocument& doc, UndoManager& undo,
                    uint32_t fromAbgr, uint32_t toAbgr,
                    bool allFrames, bool allLayers) {
    if (fromAbgr == toAbgr) return 0;
    if (!allLayers && (!validActiveTarget(doc) || isActiveLayerLocked(doc))) return 0;
    if (doc.frames.empty() || doc.layers.empty()) return 0;

    int fStart = allFrames ? 0 : std::clamp(doc.activeFrame, 0, static_cast<int>(doc.frames.size()) - 1);
    int fEnd = allFrames ? static_cast<int>(doc.frames.size()) - 1 : fStart;
    int lStart = allLayers ? 0 : std::clamp(doc.activeLayer, 0, static_cast<int>(doc.layers.size()) - 1);
    int lEnd = allLayers ? static_cast<int>(doc.layers.size()) - 1 : lStart;

    bool pushedUndo = false;
    int replaced = 0;

    for (int fi = fStart; fi <= fEnd; ++fi) {
        for (int li = lStart; li <= lEnd; ++li) {
            if (isLayerEffectivelyLocked(doc, li)) continue;
            auto it = doc.frames[fi].cels.find(li);
            if (it == doc.frames[fi].cels.end()) continue;
            if (it->second.linkedFrame >= 0 || it->second.isEmpty()) continue;

            Cel& cel = it->second;
            for (int y = cel.y; y < cel.y + cel.h; ++y) {
                for (int x = cel.x; x < cel.x + cel.w; ++x) {
                    uint32_t cur = doc.getCelPixelRgba(cel, x, y);
                    bool match = (cur == fromAbgr) || (rgbaA(cur) == 0 && rgbaA(fromAbgr) == 0);
                    if (match) {
                        if (!pushedUndo) {
                            undo.pushSnapshot(doc);
                            pushedUndo = true;
                        }
                        doc.setCelPixelRgba(cel, x, y, toAbgr);
                        ++replaced;
                    }
                }
            }
        }
    }
    return replaced;
}

bool updatePaletteEntryCmd(SpriteDocument& doc, UndoManager& undo, int index, uint32_t newAbgr) {
    if (index < 0 || index >= static_cast<int>(doc.palette.size())) return false;
    undo.pushSnapshot(doc);
    doc.palette[index] = newAbgr;
    return true;
}

bool moveFrameCmd(SpriteDocument& doc, UndoManager& undo, int frameIndex, int delta) {
    int fc = static_cast<int>(doc.frames.size());
    if (fc <= 1 || frameIndex < 0 || frameIndex >= fc || delta == 0) return false;
    int targetIdx = std::clamp(frameIndex + delta, 0, fc - 1);
    if (targetIdx == frameIndex) return false;

    undo.pushSnapshot(doc);

    std::vector<int> order;
    order.reserve(static_cast<size_t>(fc));
    for (int i = 0; i < fc; ++i) {
        if (i != frameIndex) order.push_back(i);
    }
    order.insert(order.begin() + targetIdx, frameIndex);

    std::vector<int> oldToNew(static_cast<size_t>(fc), 0);
    for (int newIdx = 0; newIdx < fc; ++newIdx) {
        oldToNew[order[newIdx]] = newIdx;
    }

    int lc = static_cast<int>(doc.layers.size());
    // Resolve link equivalence roots per layer before reordering so earliest frame owns concrete cel.
    std::vector<Frame> newFrames(static_cast<size_t>(fc));
    for (int newIdx = 0; newIdx < fc; ++newIdx) {
        newFrames[newIdx].durationMs = doc.frames[order[newIdx]].durationMs;
        newFrames[newIdx].cels = std::move(doc.frames[order[newIdx]].cels);
    }

    for (int li = 0; li < lc; ++li) {
        // Re-map old link indices inside the moved frames first
        for (int newIdx = 0; newIdx < fc; ++newIdx) {
            auto it = newFrames[newIdx].cels.find(li);
            if (it == newFrames[newIdx].cels.end()) continue;
            if (it->second.linkedFrame >= 0 && it->second.linkedFrame < fc) {
                it->second.linkedFrame = oldToNew[it->second.linkedFrame];
            }
        }
        // Normalize link components so the earliest frame index holds concrete pixel data
        std::vector<bool> visited(static_cast<size_t>(fc), false);
        for (int newIdx = 0; newIdx < fc; ++newIdx) {
            if (visited[newIdx] || newFrames[newIdx].cels.find(li) == newFrames[newIdx].cels.end()) continue;
            // Trace link root inside newFrames
            int root = newIdx;
            for (int d = 0; d < 64; ++d) {
                auto it = newFrames[root].cels.find(li);
                if (it == newFrames[root].cels.end() || it->second.linkedFrame < 0 ||
                    it->second.linkedFrame >= fc || it->second.linkedFrame == root) {
                    break;
                }
                root = it->second.linkedFrame;
            }
            // Collect all frames referencing `root`
            std::vector<int> group;
            for (int f = 0; f < fc; ++f) {
                auto it = newFrames[f].cels.find(li);
                if (it == newFrames[f].cels.end()) continue;
                int r = f;
                for (int d = 0; d < 64; ++d) {
                    auto rit = newFrames[r].cels.find(li);
                    if (rit == newFrames[r].cels.end() || rit->second.linkedFrame < 0 ||
                        rit->second.linkedFrame >= fc || rit->second.linkedFrame == r) {
                        break;
                    }
                    r = rit->second.linkedFrame;
                }
                if (r == root) {
                    group.push_back(f);
                    visited[f] = true;
                }
            }
            if (group.size() > 1) {
                int owner = group[0]; // lowest newIdx
                if (owner != root) {
                    Cel ownerCel = std::move(newFrames[root].cels[li]);
                    ownerCel.linkedFrame = -1;
                    newFrames[owner].cels[li] = std::move(ownerCel);
                    for (size_t k = 1; k < group.size(); ++k) {
                        Cel link;
                        link.linkedFrame = owner;
                        newFrames[group[k]].cels[li] = std::move(link);
                    }
                }
            }
        }
    }

    doc.frames = std::move(newFrames);
    doc.activeFrame = targetIdx;
    return true;
}

bool copyCelCmd(const SpriteDocument& doc, int frameIndex, int layerIndex, CelClipboard& clip) {
    if (frameIndex < 0 || frameIndex >= static_cast<int>(doc.frames.size())) return false;
    if (layerIndex < 0 || layerIndex >= static_cast<int>(doc.layers.size())) return false;
    if (doc.layers[layerIndex].isGroup) return false;

    const Cel* src = doc.resolveCel(frameIndex, layerIndex);
    if (!src || src->isEmpty()) return false;

    clip.hasData = true;
    clip.colorMode = doc.colorMode;
    clip.cel = *src;
    clip.cel.linkedFrame = -1;
    clip.resolvedRgba.assign(static_cast<size_t>(std::max(0, src->w)) * std::max(0, src->h), 0u);
    for (int y = 0; y < src->h; ++y) {
        for (int x = 0; x < src->w; ++x) {
            clip.resolvedRgba[static_cast<size_t>(y) * src->w + x] =
                doc.getCelPixelRgba(*src, src->x + x, src->y + y);
        }
    }
    return true;
}

bool pasteCelCmd(SpriteDocument& doc,
                 UndoManager& undo,
                 int frameIndex,
                 int layerIndex,
                 const CelClipboard& clip) {
    if (!clip.hasData || clip.cel.isEmpty()) return false;
    if (frameIndex < 0 || frameIndex >= static_cast<int>(doc.frames.size())) return false;
    if (layerIndex < 0 || layerIndex >= static_cast<int>(doc.layers.size())) return false;
    if (isLayerEffectivelyLocked(doc, layerIndex)) return false;

    undo.pushSnapshot(doc);
    if (clip.colorMode == doc.colorMode) {
        Cel copy = clip.cel;
        copy.linkedFrame = -1;
        doc.frames[frameIndex].cels[layerIndex] = std::move(copy);
    } else {
        Cel& dst = doc.ensureEditableCel(frameIndex, layerIndex);
        if (doc.colorMode == ColorMode::RGBA) {
            dst.rgba.assign(static_cast<size_t>(doc.width) * doc.height, 0u);
        } else {
            dst.indexed.assign(static_cast<size_t>(doc.width) * doc.height, doc.transparentIndex);
        }
        for (int y = 0; y < clip.cel.h; ++y) {
            for (int x = 0; x < clip.cel.w; ++x) {
                size_t idx = static_cast<size_t>(y) * clip.cel.w + x;
                if (idx >= clip.resolvedRgba.size()) continue;
                uint32_t p = clip.resolvedRgba[idx];
                if (rgbaA(p) > 0) {
                    doc.setCelPixelRgba(dst, clip.cel.x + x, clip.cel.y + y, p);
                }
            }
        }
        dst.opacity = clip.cel.opacity;
    }
    return true;
}

bool copyCelToCmd(SpriteDocument& doc,
                  UndoManager& undo,
                  int srcFrame,
                  int srcLayer,
                  int dstFrame,
                  int dstLayer) {
    CelClipboard tmp;
    if (!copyCelCmd(doc, srcFrame, srcLayer, tmp)) return false;
    return pasteCelCmd(doc, undo, dstFrame, dstLayer, tmp);
}

int extractPaletteFromSpriteCmd(SpriteDocument& doc, UndoManager& undo, int maxColors) {
    int limit = std::clamp(maxColors, 1, 256);
    std::unordered_map<uint32_t, int> freq;
    for (int fi = 0; fi < static_cast<int>(doc.frames.size()); ++fi) {
        for (int li = 0; li < static_cast<int>(doc.layers.size()); ++li) {
            if (doc.layers[li].isGroup) continue;
            const Cel* cel = doc.resolveCel(fi, li);
            if (!cel || cel->isEmpty()) continue;
            int x0 = std::max(0, cel->x);
            int y0 = std::max(0, cel->y);
            int x1 = std::min(doc.width, cel->x + cel->w);
            int y1 = std::min(doc.height, cel->y + cel->h);
            for (int y = y0; y < y1; ++y) {
                for (int x = x0; x < x1; ++x) {
                    uint32_t p = doc.getCelPixelRgba(*cel, x, y);
                    if (rgbaA(p) > 0) {
                        freq[p]++;
                    }
                }
            }
        }
    }
    if (freq.empty()) return 0;

    std::vector<std::pair<uint32_t, int>> sorted(freq.begin(), freq.end());
    std::sort(sorted.begin(), sorted.end(), [](const auto& a, const auto& b) {
        if (a.second != b.second) return a.second > b.second;
        return a.first < b.first;
    });
    if (static_cast<int>(sorted.size()) > limit) {
        sorted.resize(static_cast<size_t>(limit));
    }

    undo.pushSnapshot(doc);
    if (doc.colorMode == ColorMode::INDEXED) {
        // Snapshot RGBA colors of every editable indexed cel before replacing palette indices.
        struct SnapCel { int fi; int li; int w; int h; int x; int y; std::vector<uint32_t> rgba; };
        std::vector<SnapCel> snaps;
        for (int fi = 0; fi < static_cast<int>(doc.frames.size()); ++fi) {
            for (int li = 0; li < static_cast<int>(doc.layers.size()); ++li) {
                auto it = doc.frames[fi].cels.find(li);
                if (it == doc.frames[fi].cels.end() || it->second.linkedFrame >= 0 || it->second.isEmpty()) continue;
                const Cel& cel = it->second;
                SnapCel s{fi, li, cel.w, cel.h, cel.x, cel.y,
                          std::vector<uint32_t>(static_cast<size_t>(cel.w) * cel.h, 0u)};
                for (int y = 0; y < cel.h; ++y) {
                    for (int x = 0; x < cel.w; ++x) {
                        s.rgba[static_cast<size_t>(y) * cel.w + x] =
                            doc.getCelPixelRgba(cel, cel.x + x, cel.y + y);
                    }
                }
                snaps.push_back(std::move(s));
            }
        }
        int idxLimit = std::min(limit, 255);
        std::vector<uint32_t> newPal;
        newPal.reserve(static_cast<size_t>(idxLimit) + 1);
        newPal.push_back(0x00000000u);
        for (int i = 0; i < idxLimit && i < static_cast<int>(sorted.size()); ++i) {
            newPal.push_back(sorted[i].first);
        }
        doc.transparentIndex = 0;
        doc.palette = std::move(newPal);
        for (const auto& s : snaps) {
            Cel& cel = doc.frames[s.fi].cels[s.li];
            cel.indexed.assign(static_cast<size_t>(s.w) * s.h, doc.transparentIndex);
            for (size_t i = 0; i < s.rgba.size(); ++i) {
                uint32_t p = s.rgba[i];
                if (rgbaA(p) > 0) {
                    cel.indexed[i] = doc.findNearestPaletteIndex(p);
                }
            }
        }
        return static_cast<int>(doc.palette.size()) - 1;
    } else {
        doc.palette.clear();
        doc.palette.reserve(sorted.size());
        for (const auto& kv : sorted) {
            doc.palette.push_back(kv.first);
        }
        return static_cast<int>(doc.palette.size());
    }
}

namespace {

// 5x7 monochrome bitmap font for ASCII 0x20 (' ') .. 0x7E ('~')
static const uint8_t kFont5x7[95][7] = {
    {0x00,0x00,0x00,0x00,0x00,0x00,0x00}, // ' '
    {0x04,0x04,0x04,0x04,0x00,0x00,0x04}, // '!'
    {0x0A,0x0A,0x0A,0x00,0x00,0x00,0x00}, // '"'
    {0x0A,0x0A,0x1F,0x0A,0x1F,0x0A,0x0A}, // '#'
    {0x04,0x0F,0x14,0x0E,0x05,0x1E,0x04}, // '$'
    {0x18,0x19,0x02,0x04,0x08,0x13,0x03}, // '%'
    {0x0C,0x12,0x14,0x08,0x15,0x12,0x0D}, // '&'
    {0x0C,0x04,0x08,0x00,0x00,0x00,0x00}, // '''
    {0x02,0x04,0x08,0x08,0x08,0x04,0x02}, // '('
    {0x08,0x04,0x02,0x02,0x02,0x04,0x08}, // ')'
    {0x00,0x04,0x15,0x0E,0x15,0x04,0x00}, // '*'
    {0x00,0x04,0x04,0x1F,0x04,0x04,0x00}, // '+'
    {0x00,0x00,0x00,0x00,0x0C,0x04,0x08}, // ','
    {0x00,0x00,0x00,0x1F,0x00,0x00,0x00}, // '-'
    {0x00,0x00,0x00,0x00,0x00,0x0C,0x0C}, // '.'
    {0x00,0x01,0x02,0x04,0x08,0x10,0x00}, // '/'
    {0x0E,0x11,0x13,0x15,0x19,0x11,0x0E}, // '0'
    {0x04,0x0C,0x04,0x04,0x04,0x04,0x0E}, // '1'
    {0x0E,0x11,0x01,0x02,0x04,0x08,0x1F}, // '2'
    {0x1F,0x02,0x04,0x02,0x01,0x11,0x0E}, // '3'
    {0x02,0x06,0x0A,0x12,0x1F,0x02,0x02}, // '4'
    {0x1F,0x10,0x1E,0x01,0x01,0x11,0x0E}, // '5'
    {0x06,0x08,0x10,0x1E,0x11,0x11,0x0E}, // '6'
    {0x1F,0x01,0x02,0x04,0x08,0x08,0x08}, // '7'
    {0x0E,0x11,0x11,0x0E,0x11,0x11,0x0E}, // '8'
    {0x0E,0x11,0x11,0x0F,0x01,0x02,0x0C}, // '9'
    {0x00,0x0C,0x0C,0x00,0x0C,0x0C,0x00}, // ':'
    {0x00,0x0C,0x0C,0x00,0x0C,0x04,0x08}, // ';'
    {0x02,0x04,0x08,0x10,0x08,0x04,0x02}, // '<'
    {0x00,0x00,0x1F,0x00,0x1F,0x00,0x00}, // '='
    {0x08,0x04,0x02,0x01,0x02,0x04,0x08}, // '>'
    {0x0E,0x11,0x01,0x02,0x04,0x00,0x04}, // '?'
    {0x0E,0x11,0x01,0x0D,0x15,0x15,0x0E}, // '@'
    {0x0E,0x11,0x11,0x1F,0x11,0x11,0x11}, // 'A'
    {0x1E,0x11,0x11,0x1E,0x11,0x11,0x1E}, // 'B'
    {0x0E,0x11,0x10,0x10,0x10,0x11,0x0E}, // 'C'
    {0x1C,0x12,0x11,0x11,0x11,0x12,0x1C}, // 'D'
    {0x1F,0x10,0x10,0x1E,0x10,0x10,0x1F}, // 'E'
    {0x1F,0x10,0x10,0x1E,0x10,0x10,0x10}, // 'F'
    {0x0E,0x11,0x10,0x17,0x11,0x11,0x0F}, // 'G'
    {0x11,0x11,0x11,0x1F,0x11,0x11,0x11}, // 'H'
    {0x0E,0x04,0x04,0x04,0x04,0x04,0x0E}, // 'I'
    {0x07,0x02,0x02,0x02,0x02,0x12,0x0C}, // 'J'
    {0x11,0x12,0x14,0x18,0x14,0x12,0x11}, // 'K'
    {0x10,0x10,0x10,0x10,0x10,0x10,0x1F}, // 'L'
    {0x11,0x1B,0x15,0x15,0x11,0x11,0x11}, // 'M'
    {0x11,0x11,0x19,0x15,0x13,0x11,0x11}, // 'N'
    {0x0E,0x11,0x11,0x11,0x11,0x11,0x0E}, // 'O'
    {0x1E,0x11,0x11,0x1E,0x10,0x10,0x10}, // 'P'
    {0x0E,0x11,0x11,0x11,0x15,0x12,0x0D}, // 'Q'
    {0x1E,0x11,0x11,0x1E,0x14,0x12,0x11}, // 'R'
    {0x0F,0x10,0x10,0x0E,0x01,0x01,0x1E}, // 'S'
    {0x1F,0x04,0x04,0x04,0x04,0x04,0x04}, // 'T'
    {0x11,0x11,0x11,0x11,0x11,0x11,0x0E}, // 'U'
    {0x11,0x11,0x11,0x11,0x11,0x0A,0x04}, // 'V'
    {0x11,0x11,0x11,0x15,0x15,0x15,0x0A}, // 'W'
    {0x11,0x11,0x0A,0x04,0x0A,0x11,0x11}, // 'X'
    {0x11,0x11,0x11,0x0A,0x04,0x04,0x04}, // 'Y'
    {0x1F,0x01,0x02,0x04,0x08,0x10,0x1F}, // 'Z'
    {0x0E,0x08,0x08,0x08,0x08,0x08,0x0E}, // '['
    {0x00,0x10,0x08,0x04,0x02,0x01,0x00}, // '\'
    {0x0E,0x02,0x02,0x02,0x02,0x02,0x0E}, // ']'
    {0x04,0x0A,0x11,0x00,0x00,0x00,0x00}, // '^'
    {0x00,0x00,0x00,0x00,0x00,0x00,0x1F}, // '_'
    {0x08,0x04,0x02,0x00,0x00,0x00,0x00}, // '`'
    {0x00,0x00,0x0E,0x01,0x0F,0x11,0x0F}, // 'a'
    {0x10,0x10,0x16,0x19,0x11,0x11,0x1E}, // 'b'
    {0x00,0x00,0x0E,0x10,0x10,0x11,0x0E}, // 'c'
    {0x01,0x01,0x0D,0x13,0x11,0x11,0x0F}, // 'd'
    {0x00,0x00,0x0E,0x11,0x1F,0x10,0x0E}, // 'e'
    {0x06,0x09,0x08,0x1C,0x08,0x08,0x08}, // 'f'
    {0x00,0x0F,0x11,0x11,0x0F,0x01,0x0E}, // 'g'
    {0x10,0x10,0x16,0x19,0x11,0x11,0x11}, // 'h'
    {0x04,0x00,0x0C,0x04,0x04,0x04,0x0E}, // 'i'
    {0x02,0x00,0x06,0x02,0x02,0x12,0x0C}, // 'j'
    {0x10,0x10,0x12,0x14,0x18,0x14,0x12}, // 'k'
    {0x0C,0x04,0x04,0x04,0x04,0x04,0x0E}, // 'l'
    {0x00,0x00,0x1A,0x15,0x15,0x11,0x11}, // 'm'
    {0x00,0x00,0x16,0x19,0x11,0x11,0x11}, // 'n'
    {0x00,0x00,0x0E,0x11,0x11,0x11,0x0E}, // 'o'
    {0x00,0x00,0x1E,0x11,0x1E,0x10,0x10}, // 'p'
    {0x00,0x00,0x0D,0x13,0x0F,0x01,0x01}, // 'q'
    {0x00,0x00,0x16,0x19,0x10,0x10,0x10}, // 'r'
    {0x00,0x00,0x0E,0x10,0x0E,0x01,0x1E}, // 's'
    {0x08,0x08,0x1C,0x08,0x08,0x09,0x06}, // 't'
    {0x00,0x00,0x11,0x11,0x11,0x13,0x0D}, // 'u'
    {0x00,0x00,0x11,0x11,0x11,0x0A,0x04}, // 'v'
    {0x00,0x00,0x11,0x11,0x15,0x15,0x0A}, // 'w'
    {0x00,0x00,0x11,0x0A,0x04,0x0A,0x11}, // 'x'
    {0x00,0x00,0x11,0x11,0x0F,0x01,0x0E}, // 'y'
    {0x00,0x00,0x1F,0x02,0x04,0x08,0x1F}, // 'z'
    {0x02,0x04,0x04,0x08,0x04,0x04,0x02}, // '{'
    {0x04,0x04,0x04,0x04,0x04,0x04,0x04}, // '|'
    {0x08,0x04,0x04,0x02,0x04,0x04,0x08}, // '}'
    {0x00,0x00,0x08,0x15,0x02,0x00,0x00}  // '~'
};

uint32_t shiftPixelHsb(uint32_t abgr, float hueShiftDeg, float satDelta, float valDelta) {
    uint8_t a = rgbaA(abgr);
    if (a == 0) return abgr;
    float r = rgbaR(abgr) / 255.0f;
    float g = rgbaG(abgr) / 255.0f;
    float b = rgbaB(abgr) / 255.0f;

    float cmax = std::max(r, std::max(g, b));
    float cmin = std::min(r, std::min(g, b));
    float delta = cmax - cmin;

    float h = 0.0f;
    if (delta > 1e-6f) {
        if (cmax == r) {
            h = 60.0f * std::fmod((g - b) / delta, 6.0f);
        } else if (cmax == g) {
            h = 60.0f * ((b - r) / delta + 2.0f);
        } else {
            h = 60.0f * ((r - g) / delta + 4.0f);
        }
        if (h < 0.0f) h += 360.0f;
    }
    float s = (cmax > 1e-6f) ? (delta / cmax) : 0.0f;
    float v = cmax;

    h = std::fmod(h + hueShiftDeg, 360.0f);
    if (h < 0.0f) h += 360.0f;
    s = std::clamp(s + satDelta, 0.0f, 1.0f);
    v = std::clamp(v + valDelta, 0.0f, 1.0f);

    float c = v * s;
    float x = c * (1.0f - std::fabs(std::fmod(h / 60.0f, 2.0f) - 1.0f));
    float m = v - c;
    float nr = 0.0f, ng = 0.0f, nb = 0.0f;
    if (h < 60.0f) { nr = c; ng = x; }
    else if (h < 120.0f) { nr = x; ng = c; }
    else if (h < 180.0f) { ng = c; nb = x; }
    else if (h < 240.0f) { ng = x; nb = c; }
    else if (h < 300.0f) { nr = x; nb = c; }
    else { nr = c; nb = x; }

    auto toByte = [](float f) -> uint8_t {
        return static_cast<uint8_t>(std::clamp(std::lround(f * 255.0f), 0L, 255L));
    };
    return packRgba(toByte(nr + m), toByte(ng + m), toByte(nb + m), a);
}

} // namespace

int drawTextCmd(SpriteDocument& doc,
                UndoManager& undo,
                int x,
                int y,
                const std::string& text,
                uint32_t abgrColor,
                int scale,
                int spacing) {
    if (!validActiveTarget(doc) || isActiveLayerLocked(doc) || text.empty()) return 0;
    int sc = std::clamp(scale, 1, 8);
    int sp = std::clamp(spacing, 0, 8);

    undo.pushSnapshot(doc);
    Cel& cel = doc.ensureEditableCel(doc.activeFrame, doc.activeLayer);

    int cx = x;
    int cy = y;
    int drawn = 0;
    for (unsigned char ch : text) {
        if (ch == '\r') continue;
        if (ch == '\n') {
            cx = x;
            cy += 7 * sc + sp + 1;
            continue;
        }
        int idx = (ch >= 0x20 && ch <= 0x7E) ? static_cast<int>(ch - 0x20) : ('?' - 0x20);
        const uint8_t* glyph = kFont5x7[idx];
        for (int row = 0; row < 7; ++row) {
            uint8_t bits = glyph[row];
            for (int col = 0; col < 5; ++col) {
                if ((bits & (0x10u >> col)) == 0) continue;
                for (int sy = 0; sy < sc; ++sy) {
                    for (int sx = 0; sx < sc; ++sx) {
                        int px = cx + col * sc + sx;
                        int py = cy + row * sc + sy;
                        if (px >= 0 && py >= 0 && px < doc.width && py < doc.height) {
                            doc.setCelPixelRgba(cel, px, py, abgrColor);
                            ++drawn;
                        }
                    }
                }
            }
        }
        cx += 5 * sc + sp;
    }
    return drawn;
}

bool ditherGradientCmd(SpriteDocument& doc,
                       UndoManager& undo,
                       const SelectionRect& sel,
                       uint32_t colorA,
                       uint32_t colorB,
                       int direction,
                       int pattern) {
    if (!validActiveTarget(doc) || isActiveLayerLocked(doc)) return false;
    SelectionRect region = sel.active ? clampSelection(doc, sel)
                                      : SelectionRect{0, 0, doc.width, doc.height, true, {}};
    if (region.w <= 0 || region.h <= 0) return false;

    static constexpr float kBayer2[2][2] = {
        {0.0f / 4.0f, 2.0f / 4.0f},
        {3.0f / 4.0f, 1.0f / 4.0f}
    };
    static constexpr float kBayer4[4][4] = {
        { 0.0f / 16.0f,  8.0f / 16.0f,  2.0f / 16.0f, 10.0f / 16.0f},
        {12.0f / 16.0f,  4.0f / 16.0f, 14.0f / 16.0f,  6.0f / 16.0f},
        { 3.0f / 16.0f, 11.0f / 16.0f,  1.0f / 16.0f,  9.0f / 16.0f},
        {15.0f / 16.0f,  7.0f / 16.0f, 13.0f / 16.0f,  5.0f / 16.0f}
    };

    undo.pushSnapshot(doc);
    Cel& cel = doc.ensureEditableCel(doc.activeFrame, doc.activeLayer);

    float cx = (region.w - 1) * 0.5f;
    float cy = (region.h - 1) * 0.5f;
    float maxDist = std::hypot(cx, cy);
    if (maxDist < 1e-4f) maxDist = 1.0f;

    for (int ly = 0; ly < region.h; ++ly) {
        int wy = region.y + ly;
        float ty = (region.h > 1) ? static_cast<float>(ly) / static_cast<float>(region.h - 1) : 0.0f;
        for (int lx = 0; lx < region.w; ++lx) {
            int wx = region.x + lx;
            if (sel.active && !inSelMask(sel, wx, wy)) continue;
            float tx = (region.w > 1) ? static_cast<float>(lx) / static_cast<float>(region.w - 1) : 0.0f;

            float t = 0.0f;
            switch (direction) {
                case 1: t = tx; break;                        // Horizontal
                case 2: t = 0.5f * (tx + ty); break;          // Diagonal
                case 3: {                                     // Radial
                    float dx = static_cast<float>(lx) - cx;
                    float dy = static_cast<float>(ly) - cy;
                    t = std::clamp(std::hypot(dx, dy) / maxDist, 0.0f, 1.0f);
                    break;
                }
                default: t = ty; break;                       // Vertical
            }

            uint32_t out = colorA;
            if (pattern == 2) {
                auto lerpU8 = [&](uint8_t a, uint8_t b) -> uint8_t {
                    return static_cast<uint8_t>(std::clamp(
                        std::lround(a + (b - a) * t), 0L, 255L));
                };
                out = packRgba(
                    lerpU8(rgbaR(colorA), rgbaR(colorB)),
                    lerpU8(rgbaG(colorA), rgbaG(colorB)),
                    lerpU8(rgbaB(colorA), rgbaB(colorB)),
                    lerpU8(rgbaA(colorA), rgbaA(colorB))
                );
            } else {
                float thr = (pattern == 0) ? kBayer2[wy & 1][wx & 1] : kBayer4[wy & 3][wx & 3];
                out = (t > thr + 0.001f) ? colorB : colorA;
            }
            doc.setCelPixelRgba(cel, wx, wy, out);
        }
    }
    return true;
}

int adjustHsbCmd(SpriteDocument& doc,
                 UndoManager& undo,
                 const SelectionRect& sel,
                 float hueShiftDeg,
                 float satDelta,
                 float valDelta,
                 bool allFrames,
                 bool allLayers) {
    if (std::fabs(hueShiftDeg) < 0.01f && std::fabs(satDelta) < 0.001f && std::fabs(valDelta) < 0.001f) {
        return 0;
    }
    if (!allLayers && (!validActiveTarget(doc) || isActiveLayerLocked(doc))) return 0;
    if (doc.frames.empty() || doc.layers.empty()) return 0;

    int fStart = allFrames ? 0 : std::clamp(doc.activeFrame, 0, static_cast<int>(doc.frames.size()) - 1);
    int fEnd = allFrames ? static_cast<int>(doc.frames.size()) - 1 : fStart;
    int lStart = allLayers ? 0 : std::clamp(doc.activeLayer, 0, static_cast<int>(doc.layers.size()) - 1);
    int lEnd = allLayers ? static_cast<int>(doc.layers.size()) - 1 : lStart;

    bool useSelectionMask = (!allFrames && !allLayers && sel.active);
    SelectionRect region = useSelectionMask ? clampSelection(doc, sel)
                                            : SelectionRect{0, 0, doc.width, doc.height, false, {}};
    if (useSelectionMask && (region.w <= 0 || region.h <= 0)) return 0;

    bool pushedUndo = false;
    int touched = 0;

    for (int fi = fStart; fi <= fEnd; ++fi) {
        for (int li = lStart; li <= lEnd; ++li) {
            if (isLayerEffectivelyLocked(doc, li)) continue;
            auto it = doc.frames[fi].cels.find(li);
            if (it == doc.frames[fi].cels.end()) continue;
            if (it->second.linkedFrame >= 0 || it->second.isEmpty()) continue;

            Cel& cel = it->second;
            int x0 = useSelectionMask ? std::max(region.x, cel.x) : cel.x;
            int y0 = useSelectionMask ? std::max(region.y, cel.y) : cel.y;
            int x1 = useSelectionMask ? std::min(region.x + region.w, cel.x + cel.w) : (cel.x + cel.w);
            int y1 = useSelectionMask ? std::min(region.y + region.h, cel.y + cel.h) : (cel.y + cel.h);

            for (int y = y0; y < y1; ++y) {
                for (int x = x0; x < x1; ++x) {
                    if (useSelectionMask && !inSelMask(sel, x, y)) continue;
                    uint32_t cur = doc.getCelPixelRgba(cel, x, y);
                    if (rgbaA(cur) == 0) continue;
                    uint32_t next = shiftPixelHsb(cur, hueShiftDeg, satDelta, valDelta);
                    if (next != cur) {
                        if (!pushedUndo) {
                            undo.pushSnapshot(doc);
                            pushedUndo = true;
                        }
                        doc.setCelPixelRgba(cel, x, y, next);
                        ++touched;
                    }
                }
            }
        }
    }
    return touched;
}

} // namespace pf
