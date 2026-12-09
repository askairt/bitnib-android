#pragma once

#include "document.h"
#include <deque>
#include <utility>
#include <vector>

namespace pf {

enum class ToolMode : int {
    PENCIL = 0,
    ERASER = 1,
    SHADING = 2,
    DITHER = 3
};

struct DrawOptions {
    int brushSize = 1;
    bool pixelPerfect = true;
    bool symmetryH = false;
    bool symmetryV = false;
    bool tiled = false;
    bool shadingLighten = true;
    int bayerSize = 4; // 2 or 4
};

class UndoManager {
public:
    static constexpr size_t kMaxStates = 64;
    static constexpr size_t kMaxUndoBytes = 128u * 1024u * 1024u;

    void clear();
    void pushSnapshot(const SpriteDocument& doc);
    void beginTransaction();
    void endTransaction();
    bool undo(SpriteDocument& doc);
    bool redo(SpriteDocument& doc);
    bool canUndo() const { return !undoStack_.empty(); }
    bool canRedo() const { return !redoStack_.empty(); }

private:
    struct Snapshot {
        int width;
        int height;
        ColorMode colorMode;
        uint8_t transparentIndex;
        std::vector<uint32_t> palette;
        std::vector<Layer> layers;
        std::vector<Frame> frames;
        std::vector<Tag> tags;
        int activeLayer;
        int activeFrame;
        size_t bytes = 0;
    };

    static Snapshot capture(const SpriteDocument& doc);
    static void restore(const Snapshot& snap, SpriteDocument& doc);
    void trimToBudget();

    std::deque<Snapshot> undoStack_;
    std::deque<Snapshot> redoStack_;
    size_t totalBytes_ = 0;
    int transactionDepth_ = 0;
    bool transactionPushed_ = false;
};

struct StrokeSession {
    bool active = false;
    int frameIdx = 0;
    int layerIdx = 0;
    ToolMode mode = ToolMode::PENCIL;
    uint32_t colorAbgr = 0xFFFFFFFFu;
    DrawOptions opts;
    bool hadCelBefore = false;
    Cel backupCel;
    std::vector<std::pair<int, int>> rawPoints;
};

// Interactive stroke API (supports live Pixel-Perfect L-corner filtering)
void beginStroke(SpriteDocument& doc,
                 UndoManager& undo,
                 StrokeSession& session,
                 int x,
                 int y,
                 ToolMode mode,
                 uint32_t colorAbgr,
                 const DrawOptions& opts);

void moveStroke(SpriteDocument& doc, StrokeSession& session, int x, int y);
void endStroke(SpriteDocument& doc, StrokeSession& session);

// Atomic edit commands (each pushes undo snapshot)
void drawPixelBatch(SpriteDocument& doc,
                    UndoManager& undo,
                    const std::vector<std::pair<int, int>>& points,
                    const std::vector<uint32_t>& colorsAbgr,
                    const DrawOptions& opts);

void drawLineCmd(SpriteDocument& doc,
                 UndoManager& undo,
                 int x0, int y0, int x1, int y1,
                 uint32_t colorAbgr,
                 bool erase,
                 const DrawOptions& opts);

void drawRectCmd(SpriteDocument& doc,
                 UndoManager& undo,
                 int x0, int y0, int x1, int y1,
                 uint32_t colorAbgr,
                 bool filled,
                 bool erase,
                 const DrawOptions& opts);

void drawEllipseCmd(SpriteDocument& doc,
                    UndoManager& undo,
                    int x0, int y0, int x1, int y1,
                    uint32_t colorAbgr,
                    bool filled,
                    bool erase,
                    const DrawOptions& opts);

void floodFillCmd(SpriteDocument& doc,
                  UndoManager& undo,
                  int x, int y,
                  uint32_t colorAbgr,
                  bool contiguous,
                  const DrawOptions& opts);

struct SelectionRect {
    int x = 0;
    int y = 0;
    int w = 0;
    int h = 0;
    bool active = false;
    std::vector<uint8_t> mask; // empty = full rect; size w*h = per-pixel mask
};

struct ClipboardBuffer {
    int w = 0;
    int h = 0;
    std::vector<uint32_t> rgba; // stored as engine 0xAABBGGRR
    bool empty() const { return w <= 0 || h <= 0 || rgba.empty(); }
};

void applyOutlineCmd(SpriteDocument& doc,
                     UndoManager& undo,
                     uint32_t outlineAbgr,
                     bool eightWay);

void rotSpriteCelCmd(SpriteDocument& doc,
                     UndoManager& undo,
                     float angleDegrees,
                     const SelectionRect& sel = SelectionRect{});

void moveSelectionCmd(SpriteDocument& doc,
                      UndoManager& undo,
                      SelectionRect& sel,
                      int dx,
                      int dy);

void flipSelectionCmd(SpriteDocument& doc,
                      UndoManager& undo,
                      SelectionRect& sel,
                      bool horizontal);

bool copySelectionCmd(const SpriteDocument& doc,
                      const SelectionRect& sel,
                      ClipboardBuffer& clip);

bool pasteClipboardCmd(SpriteDocument& doc,
                       UndoManager& undo,
                       const ClipboardBuffer& clip,
                       int dstX,
                       int dstY);

void deleteSelectionCmd(SpriteDocument& doc,
                        UndoManager& undo,
                        const SelectionRect& sel);

bool stampClipboardCmd(SpriteDocument& doc,
                       UndoManager& undo,
                       const ClipboardBuffer& clip,
                       int cx,
                       int cy,
                       const DrawOptions& opts);

void blitRgbaCmd(SpriteDocument& doc,
                 UndoManager& undo,
                 int dstX,
                 int dstY,
                 int w,
                 int h,
                 const std::vector<uint32_t>& abgrPixels);

bool magicWandSelectCmd(const SpriteDocument& doc,
                        SelectionRect& sel,
                        int x,
                        int y,
                        bool contiguous);

bool lassoSelectCmd(const SpriteDocument& doc,
                    SelectionRect& sel,
                    const std::vector<std::pair<int, int>>& polygon);

bool moveLayerCmd(SpriteDocument& doc, UndoManager& undo, int layerIndex, int delta);
int duplicateLayerCmd(SpriteDocument& doc, UndoManager& undo, int layerIndex);
bool mergeLayerDownCmd(SpriteDocument& doc, UndoManager& undo, int layerIndex);
bool resizeCanvasCmd(SpriteDocument& doc,
                     UndoManager& undo,
                     int newW,
                     int newH,
                     int anchorX = -1,
                     int anchorY = -1);
bool cropToSelectionCmd(SpriteDocument& doc, UndoManager& undo, SelectionRect& sel);
bool trimCanvasCmd(SpriteDocument& doc, UndoManager& undo);
bool upscale2xEpxCmd(SpriteDocument& doc, UndoManager& undo);

bool isActiveLayerLocked(const SpriteDocument& doc);
bool clearCelCmd(SpriteDocument& doc, UndoManager& undo, int frameIndex, int layerIndex);
bool unlinkCelCmd(SpriteDocument& doc, UndoManager& undo, int frameIndex, int layerIndex);
bool renameLayerCmd(SpriteDocument& doc, UndoManager& undo, int layerIndex, const std::string& newName);
bool setLayerLockedCmd(SpriteDocument& doc, UndoManager& undo, int layerIndex, bool locked);

bool convertColorModeCmd(SpriteDocument& doc, UndoManager& undo, ColorMode targetMode);
int replaceColorCmd(SpriteDocument& doc, UndoManager& undo,
                    uint32_t fromAbgr, uint32_t toAbgr,
                    bool allFrames, bool allLayers);
bool updatePaletteEntryCmd(SpriteDocument& doc, UndoManager& undo, int index, uint32_t newAbgr);

// Floating selection drag-to-move (non-destructive lift, live drag, single-undo commit)
bool isPointInSelection(const SelectionRect& sel, int x, int y);
bool beginSelectionDragCmd(const SpriteDocument& doc,
                           SelectionRect& sel,
                           FloatingSelection& floating);
void dragSelectionByCmd(SelectionRect& sel,
                        FloatingSelection& floating,
                        int dx,
                        int dy);
bool commitFloatingSelectionCmd(SpriteDocument& doc,
                                UndoManager& undo,
                                FloatingSelection& floating);
void deleteFloatingSelectionCmd(SpriteDocument& doc,
                                UndoManager& undo,
                                FloatingSelection& floating);
bool rotateFloatingSelectionCmd(const SpriteDocument& doc,
                                SelectionRect& sel,
                                FloatingSelection& floating,
                                float angleDegrees);
bool flipFloatingSelectionCmd(const SpriteDocument& doc,
                              SelectionRect& sel,
                              FloatingSelection& floating,
                              bool horizontal);
int promoteFloatingSelectionToNewLayerCmd(SpriteDocument& doc,
                                          UndoManager& undo,
                                          SelectionRect& sel,
                                          FloatingSelection& floating);

// Hierarchical layer groups (Aseprite 0x2004 folder/childLevel/collapsed semantics)
int layerSubtreeEnd(const SpriteDocument& doc, int layerIndex);
bool isLayerEffectivelyLocked(const SpriteDocument& doc, int layerIndex);
int addGroupLayerCmd(SpriteDocument& doc, UndoManager& undo, const std::string& name);
bool setLayerCollapsedCmd(SpriteDocument& doc, int layerIndex, bool collapsed);
bool setLayerParentCmd(SpriteDocument& doc,
                       UndoManager& undo,
                       int layerIndex,
                       int parentGroupIndex);

// Phase 3: Frame reorder & unlinked cel copy/paste
struct CelClipboard {
    bool hasData = false;
    ColorMode colorMode = ColorMode::RGBA;
    Cel cel;
    std::vector<uint32_t> resolvedRgba;
};

bool moveFrameCmd(SpriteDocument& doc, UndoManager& undo, int frameIndex, int delta);
bool copyCelCmd(const SpriteDocument& doc, int frameIndex, int layerIndex, CelClipboard& clip);
bool pasteCelCmd(SpriteDocument& doc,
                 UndoManager& undo,
                 int frameIndex,
                 int layerIndex,
                 const CelClipboard& clip);
bool copyCelToCmd(SpriteDocument& doc,
                  UndoManager& undo,
                  int srcFrame,
                  int srcLayer,
                  int dstFrame,
                  int dstLayer);

// Phase 4: Palette extraction from sprite
int extractPaletteFromSpriteCmd(SpriteDocument& doc, UndoManager& undo, int maxColors = 256);

// Option 1 Power Tools: Pixel Text, Dither Gradient Fill, and HSB Adjustment
int drawTextCmd(SpriteDocument& doc,
                UndoManager& undo,
                int x,
                int y,
                const std::string& text,
                uint32_t abgrColor,
                int scale = 1,
                int spacing = 1);

bool ditherGradientCmd(SpriteDocument& doc,
                       UndoManager& undo,
                       const SelectionRect& sel,
                       uint32_t colorA,
                       uint32_t colorB,
                       int direction,
                       int pattern);

int adjustHsbCmd(SpriteDocument& doc,
                 UndoManager& undo,
                 const SelectionRect& sel,
                 float hueShiftDeg,
                 float satDelta,
                 float valDelta,
                 bool allFrames,
                 bool allLayers);

} // namespace pf
