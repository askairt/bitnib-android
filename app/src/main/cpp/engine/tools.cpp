#include "tools.h"

#include <algorithm>
#include <cmath>
#include <queue>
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
}

void UndoManager::pushSnapshot(const SpriteDocument& doc) {
    undoStack_.push_back(capture(doc));
    if (undoStack_.size() > kMaxStates) {
        undoStack_.pop_front();
    }
    redoStack_.clear();
}

bool UndoManager::undo(SpriteDocument& doc) {
    if (undoStack_.empty()) return false;
    redoStack_.push_back(capture(doc));
    restore(undoStack_.back(), doc);
    undoStack_.pop_back();
    return true;
}

bool UndoManager::redo(SpriteDocument& doc) {
    if (redoStack_.empty()) return false;
    undoStack_.push_back(capture(doc));
    restore(redoStack_.back(), doc);
    redoStack_.pop_back();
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
    if (!validActiveTarget(doc)) return;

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
    if (!validActiveTarget(doc) || points.empty()) return;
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
    if (!validActiveTarget(doc)) return;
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
    if (!validActiveTarget(doc)) return;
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
    if (!validActiveTarget(doc)) return;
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
    if (!validActiveTarget(doc)) return;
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
    if (!validActiveTarget(doc)) return;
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
        return SelectionRect{0, 0, doc.width, doc.height, false};
    }
    int x0 = std::clamp(sel.x, 0, doc.width);
    int y0 = std::clamp(sel.y, 0, doc.height);
    int x1 = std::clamp(sel.x + sel.w, 0, doc.width);
    int y1 = std::clamp(sel.y + sel.h, 0, doc.height);
    if (x1 <= x0 || y1 <= y0) {
        return SelectionRect{0, 0, 0, 0, false};
    }
    return SelectionRect{x0, y0, x1 - x0, y1 - y0, true};
}

} // namespace

void rotSpriteCelCmd(SpriteDocument& doc,
                     UndoManager& undo,
                     float angleDegrees,
                     const SelectionRect& sel) {
    if (!validActiveTarget(doc)) return;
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
            src[static_cast<size_t>(y) * w + x] = doc.getCelPixelRgba(cel, region.x + x, region.y + y);
        }
    }

    // Step 1: 3x EPX (Scale3x) upscale
    const int sw = w * 3;
    const int sh = h * 3;
    std::vector<uint32_t> up(static_cast<size_t>(sw) * sh, 0u);
    auto at = [&](int x, int y) -> uint32_t {
        int cx = std::clamp(x, 0, w - 1);
        int cy = std::clamp(y, 0, h - 1);
        return src[static_cast<size_t>(cy) * w + cx];
    };

    for (int y = 0; y < h; ++y) {
        for (int x = 0; x < w; ++x) {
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

    // Step 2: Inverse rotate around region center and downsample back
    double rad = -static_cast<double>(angleDegrees) * 3.14159265358979323846 / 180.0;
    double cs = std::cos(rad);
    double sn = std::sin(rad);
    double cx = (w - 1) * 0.5;
    double cy = (h - 1) * 0.5;

    for (int y = 0; y < h; ++y) {
        for (int x = 0; x < w; ++x) {
            double dx = x - cx;
            double dy = y - cy;
            double sx = dx * cs - dy * sn + cx;
            double sy = dx * sn + dy * cs + cy;
            int ux = static_cast<int>(std::lround(sx * 3.0 + 1.0));
            int uy = static_cast<int>(std::lround(sy * 3.0 + 1.0));
            uint32_t out = 0u;
            if (ux >= 0 && uy >= 0 && ux < sw && uy < sh) {
                out = up[static_cast<size_t>(uy) * sw + ux];
            }
            doc.setCelPixelRgba(cel, region.x + x, region.y + y, out);
        }
    }
}

void moveSelectionCmd(SpriteDocument& doc,
                      UndoManager& undo,
                      SelectionRect& sel,
                      int dx,
                      int dy) {
    if (!validActiveTarget(doc) || !sel.active || (dx == 0 && dy == 0)) return;
    SelectionRect region = clampSelection(doc, sel);
    if (region.w <= 0 || region.h <= 0) return;

    undo.pushSnapshot(doc);
    Cel& cel = doc.ensureEditableCel(doc.activeFrame, doc.activeLayer);
    std::vector<uint32_t> buf(static_cast<size_t>(region.w) * region.h, 0u);
    for (int y = 0; y < region.h; ++y) {
        for (int x = 0; x < region.w; ++x) {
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
    sel.x = std::clamp(nx, 0, std::max(0, doc.width - 1));
    sel.y = std::clamp(ny, 0, std::max(0, doc.height - 1));
}

void flipSelectionCmd(SpriteDocument& doc,
                      UndoManager& undo,
                      const SelectionRect& sel,
                      bool horizontal) {
    if (!validActiveTarget(doc)) return;
    SelectionRect region = sel.active ? clampSelection(doc, sel)
                                      : SelectionRect{0, 0, doc.width, doc.height, true};
    if (region.w <= 0 || region.h <= 0) return;

    undo.pushSnapshot(doc);
    Cel& cel = doc.ensureEditableCel(doc.activeFrame, doc.activeLayer);
    std::vector<uint32_t> copy(static_cast<size_t>(region.w) * region.h, 0u);
    for (int y = 0; y < region.h; ++y) {
        for (int x = 0; x < region.w; ++x) {
            copy[static_cast<size_t>(y) * region.w + x] =
                doc.getCelPixelRgba(cel, region.x + x, region.y + y);
        }
    }
    for (int y = 0; y < region.h; ++y) {
        for (int x = 0; x < region.w; ++x) {
            int sx = horizontal ? (region.w - 1 - x) : x;
            int sy = horizontal ? y : (region.h - 1 - y);
            doc.setCelPixelRgba(
                cel, region.x + x, region.y + y,
                copy[static_cast<size_t>(sy) * region.w + sx]
            );
        }
    }
}

bool copySelectionCmd(const SpriteDocument& doc,
                      const SelectionRect& sel,
                      ClipboardBuffer& clip) {
    if (!validActiveTarget(doc)) return false;
    SelectionRect region = sel.active ? clampSelection(doc, sel)
                                      : SelectionRect{0, 0, doc.width, doc.height, true};
    if (region.w <= 0 || region.h <= 0) return false;

    const Cel* cel = doc.resolveCel(doc.activeFrame, doc.activeLayer);
    clip.w = region.w;
    clip.h = region.h;
    clip.rgba.assign(static_cast<size_t>(region.w) * region.h, 0u);
    if (!cel) return true;

    for (int y = 0; y < region.h; ++y) {
        for (int x = 0; x < region.w; ++x) {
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
    if (!validActiveTarget(doc) || clip.empty()) return false;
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
    if (!validActiveTarget(doc)) return;
    SelectionRect region = sel.active ? clampSelection(doc, sel)
                                      : SelectionRect{0, 0, doc.width, doc.height, true};
    if (region.w <= 0 || region.h <= 0) return;

    undo.pushSnapshot(doc);
    Cel& cel = doc.ensureEditableCel(doc.activeFrame, doc.activeLayer);
    for (int y = 0; y < region.h; ++y) {
        for (int x = 0; x < region.w; ++x) {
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
    if (!validActiveTarget(doc) || clip.empty()) return false;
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
    if (!validActiveTarget(doc) || w <= 0 || h <= 0) return;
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

} // namespace pf
