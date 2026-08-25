import * as echarts from 'echarts';

const TWO_POINT_TOOLS = new Set(['trend', 'ray', 'rectangle', 'fibonacci', 'measure']);
const SINGLE_POINT_TOOLS = new Set(['horizontal', 'vertical', 'text']);
const FIBONACCI_LEVELS = [0, 0.236, 0.382, 0.5, 0.618, 0.786, 1];
const MAX_HISTORY = 50;
const DEFAULT_STYLE = { color: '#f4c20d', width: 2, lineType: 'solid' };

function clone(value) {
  return JSON.parse(JSON.stringify(value));
}

function createId() {
  return `drawing-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
}

function lineDash(lineType) {
  if (lineType === 'dashed') return [8, 6];
  if (lineType === 'dotted') return [2, 5];
  return undefined;
}

function alphaColor(color, alpha) {
  const value = String(color || '').replace('#', '');
  if (!/^[0-9a-fA-F]{6}$/.test(value)) return `rgba(244,194,13,${alpha})`;
  const number = Number.parseInt(value, 16);
  return `rgba(${(number >> 16) & 255},${(number >> 8) & 255},${number & 255},${alpha})`;
}

function formatPrice(value) {
  const number = Number(value);
  if (!Number.isFinite(number)) return '--';
  return number.toFixed(Math.abs(number) < 10 ? 3 : 2);
}

function sameSnapshot(left, right) {
  return JSON.stringify(left) === JSON.stringify(right);
}

export function createKlineDrawingManager({ onStateChange, onSnapshotChange } = {}) {
  let chart;
  let zr;
  let overlay;
  let labels = [];
  let storageKey = '';
  let drawings = [];
  let undoStack = [];
  let redoStack = [];
  let selectedId;
  let activeTool = 'select';
  let currentStyle = { ...DEFAULT_STYLE };
  let locked = false;
  let hidden = false;
  let draft;
  let dragging;
  let renderFrame;

  function emitState() {
    onStateChange?.({
      tool: activeTool,
      style: { ...currentStyle },
      selectedId,
      count: drawings.length,
      canUndo: undoStack.length > 0,
      canRedo: redoStack.length > 0,
      locked,
      visible: !hidden,
      drawing: Boolean(draft),
    });
  }

  function loadSettings() {
    try {
      const saved = JSON.parse(localStorage.getItem('hengce:kline-drawing-settings:v1') || '{}');
      currentStyle = { ...DEFAULT_STYLE, ...(saved.style || {}) };
    } catch {
      currentStyle = { ...DEFAULT_STYLE };
    }
  }

  function saveSettings() {
    localStorage.setItem('hengce:kline-drawing-settings:v1', JSON.stringify({ style: currentStyle }));
  }

  function loadDrawings(nextStorageKey) {
    storageKey = nextStorageKey;
    drawings = [];
    undoStack = [];
    redoStack = [];
    selectedId = undefined;
    draft = undefined;
    locked = false;
    hidden = false;
    try {
      const saved = JSON.parse(localStorage.getItem(storageKey) || '{}');
      if (saved.version === 1 && Array.isArray(saved.drawings)) drawings = saved.drawings;
      locked = Boolean(saved.locked);
      hidden = Boolean(saved.hidden);
    } catch {
      drawings = [];
    }
    emitState();
  }

  function snapshot() {
    return { version: 1, drawings: clone(drawings), locked, hidden, updateTime: new Date().toISOString() };
  }

  function persistLocalSnapshot(nextSnapshot = snapshot()) {
    if (!storageKey) return;
    localStorage.setItem(storageKey, JSON.stringify(nextSnapshot));
  }

  function saveDrawings() {
    const current = snapshot();
    persistLocalSnapshot(current);
    onSnapshotChange?.(current);
  }

  function record(before) {
    undoStack.push(clone(before));
    if (undoStack.length > MAX_HISTORY) undoStack.shift();
    redoStack = [];
    saveDrawings();
    emitState();
  }

  function gridRect() {
    const coordinateSystem = chart?.getModel()?.getComponent('grid', 0)?.coordinateSystem;
    if (coordinateSystem?.getRect) return coordinateSystem.getRect();
    const width = chart?.getWidth?.() || 0;
    const height = chart?.getHeight?.() || 0;
    return { x: 64, y: 48, width: Math.max(0, width - 136), height: Math.max(0, height * 0.57) };
  }

  function isInsideGrid(pixel) {
    const rect = gridRect();
    return pixel[0] >= rect.x && pixel[0] <= rect.x + rect.width && pixel[1] >= rect.y && pixel[1] <= rect.y + rect.height;
  }

  function resolvePointIndex(point) {
    const keyIndex = point?.xKey == null ? -1 : labels.indexOf(point.xKey);
    const fallback = Number(point?.index);
    const value = keyIndex >= 0 ? keyIndex : Number.isFinite(fallback) ? fallback : 0;
    return Math.max(0, Math.min(labels.length - 1, Math.round(value)));
  }

  function pointToPixel(point) {
    if (!chart || !labels.length || !point) return undefined;
    const result = chart.convertToPixel({ xAxisIndex: 0, yAxisIndex: 0 }, [resolvePointIndex(point), Number(point.price)]);
    return Array.isArray(result) && result.every(Number.isFinite) ? result : undefined;
  }

  function pixelToPoint(pixel) {
    if (!chart || !labels.length || !isInsideGrid(pixel)) return undefined;
    const value = chart.convertFromPixel({ xAxisIndex: 0, yAxisIndex: 0 }, pixel);
    if (!Array.isArray(value) || !Number.isFinite(Number(value[0])) || !Number.isFinite(Number(value[1]))) return undefined;
    const index = Math.max(0, Math.min(labels.length - 1, Math.round(Number(value[0]))));
    return { index, xKey: labels[index], price: Number(Number(value[1]).toFixed(6)) };
  }

  function setMeta(element, drawingId, handleIndex) {
    element.__drawingId = drawingId;
    if (handleIndex != null) element.__handleIndex = handleIndex;
    element.cursor = locked ? 'default' : handleIndex != null ? 'move' : 'pointer';
    element.z = 10000;
    return element;
  }

  function addLine(group, drawing, start, end, style = {}, selectable = true) {
    if (!start || !end) return;
    const stroke = style.stroke || drawing.style.color;
    const visual = new echarts.graphic.Line({
      shape: { x1: start[0], y1: start[1], x2: end[0], y2: end[1] },
      style: {
        stroke,
        lineWidth: style.lineWidth || drawing.style.width,
        lineDash: style.lineDash ?? lineDash(drawing.style.lineType),
        opacity: style.opacity ?? 1,
      },
      silent: !selectable,
    });
    if (selectable) setMeta(visual, drawing.id);
    group.add(visual);
    if (selectable) {
      group.add(setMeta(new echarts.graphic.Line({
        shape: { x1: start[0], y1: start[1], x2: end[0], y2: end[1] },
        style: { stroke: 'rgba(255,255,255,0.002)', lineWidth: Math.max(12, drawing.style.width + 8) },
      }), drawing.id));
    }
  }

  function addText(group, drawing, position, text, style = {}, selectable = true) {
    if (!position) return;
    const element = new echarts.graphic.Text({
      x: position[0],
      y: position[1],
      style: {
        text,
        fill: style.fill || drawing.style.color,
        font: style.font || '12px Microsoft YaHei, sans-serif',
        backgroundColor: style.backgroundColor || 'rgba(22,24,29,.82)',
        borderColor: style.borderColor || alphaColor(drawing.style.color, 0.45),
        borderWidth: style.borderWidth ?? 1,
        borderRadius: 2,
        padding: style.padding || [3, 5],
        align: style.align || 'left',
        verticalAlign: style.verticalAlign || 'middle',
      },
      silent: !selectable,
    });
    if (selectable) setMeta(element, drawing.id);
    group.add(element);
  }

  function rayEndpoint(start, through, rect) {
    const dx = through[0] - start[0];
    const dy = through[1] - start[1];
    if (Math.abs(dx) < 0.01 && Math.abs(dy) < 0.01) return through;
    const candidates = [];
    if (dx > 0) candidates.push((rect.x + rect.width - start[0]) / dx);
    if (dx < 0) candidates.push((rect.x - start[0]) / dx);
    if (dy > 0) candidates.push((rect.y + rect.height - start[1]) / dy);
    if (dy < 0) candidates.push((rect.y - start[1]) / dy);
    const factor = Math.min(...candidates.filter((value) => value >= 1));
    return Number.isFinite(factor) ? [start[0] + dx * factor, start[1] + dy * factor] : through;
  }

  function renderDrawing(group, drawing, options = {}) {
    const points = drawing.points.map(pointToPixel).filter(Boolean);
    if (!points.length) return;
    const rect = gridRect();
    const preview = Boolean(options.preview);
    const previewDash = preview ? [5, 5] : undefined;

    if (drawing.type === 'horizontal') {
      addLine(group, drawing, [rect.x, points[0][1]], [rect.x + rect.width, points[0][1]], { lineDash: previewDash });
      addText(group, drawing, [rect.x + rect.width - 4, points[0][1]], formatPrice(drawing.points[0].price), { align: 'right' });
    } else if (drawing.type === 'vertical') {
      addLine(group, drawing, [points[0][0], rect.y], [points[0][0], rect.y + rect.height], { lineDash: previewDash });
      addText(group, drawing, [points[0][0], rect.y + rect.height - 12], String(drawing.points[0].xKey || ''), { align: 'center' });
    } else if (drawing.type === 'trend' && points.length >= 2) {
      addLine(group, drawing, points[0], points[1], { lineDash: previewDash });
    } else if (drawing.type === 'ray' && points.length >= 2) {
      addLine(group, drawing, points[0], rayEndpoint(points[0], points[1], rect), { lineDash: previewDash });
    } else if (drawing.type === 'polyline' && points.length >= 2) {
      const visual = new echarts.graphic.Polyline({
        shape: { points },
        style: { stroke: drawing.style.color, lineWidth: drawing.style.width, lineDash: previewDash || lineDash(drawing.style.lineType), fill: null },
      });
      group.add(setMeta(visual, drawing.id));
      group.add(setMeta(new echarts.graphic.Polyline({ shape: { points }, style: { stroke: 'rgba(255,255,255,.002)', lineWidth: 13, fill: null } }), drawing.id));
    } else if (drawing.type === 'rectangle' && points.length >= 2) {
      const x = Math.min(points[0][0], points[1][0]);
      const y = Math.min(points[0][1], points[1][1]);
      const width = Math.abs(points[1][0] - points[0][0]);
      const height = Math.abs(points[1][1] - points[0][1]);
      const element = new echarts.graphic.Rect({
        shape: { x, y, width, height },
        style: { stroke: drawing.style.color, lineWidth: drawing.style.width, lineDash: previewDash || lineDash(drawing.style.lineType), fill: alphaColor(drawing.style.color, 0.08) },
      });
      group.add(setMeta(element, drawing.id));
    } else if (drawing.type === 'fibonacci' && points.length >= 2) {
      const xStart = Math.min(points[0][0], points[1][0]);
      const xEnd = rect.x + rect.width;
      FIBONACCI_LEVELS.forEach((level) => {
        const price = Number(drawing.points[0].price) + (Number(drawing.points[1].price) - Number(drawing.points[0].price)) * level;
        const y = points[0][1] + (points[1][1] - points[0][1]) * level;
        addLine(group, drawing, [xStart, y], [xEnd, y], { lineWidth: level === 0 || level === 1 ? drawing.style.width : 1, lineDash: previewDash, opacity: level === 0 || level === 1 ? 1 : 0.8 });
        addText(group, drawing, [xStart + 4, y], `${(level * 100).toFixed(level === 0 || level === 1 ? 0 : 1)}%  ${formatPrice(price)}`, { borderWidth: 0, backgroundColor: 'rgba(22,24,29,.68)' });
      });
    } else if (drawing.type === 'measure' && points.length >= 2) {
      const x = Math.min(points[0][0], points[1][0]);
      const y = Math.min(points[0][1], points[1][1]);
      const width = Math.abs(points[1][0] - points[0][0]);
      const height = Math.abs(points[1][1] - points[0][1]);
      const element = new echarts.graphic.Rect({
        shape: { x, y, width, height },
        style: { stroke: drawing.style.color, lineWidth: 1, lineDash: [5, 4], fill: alphaColor(drawing.style.color, 0.08) },
      });
      group.add(setMeta(element, drawing.id));
      addLine(group, drawing, points[0], points[1], { lineDash: previewDash || [5, 4] });
      const startPrice = Number(drawing.points[0].price);
      const endPrice = Number(drawing.points[1].price);
      const percent = startPrice ? (endPrice / startPrice - 1) * 100 : 0;
      const bars = Math.abs(resolvePointIndex(drawing.points[1]) - resolvePointIndex(drawing.points[0]));
      addText(group, drawing, [(points[0][0] + points[1][0]) / 2, Math.min(points[0][1], points[1][1]) - 12], `${percent >= 0 ? '+' : ''}${percent.toFixed(2)}% · ${bars}根K线`, { align: 'center' });
    } else if (drawing.type === 'text') {
      addText(group, drawing, points[0], drawing.text || '标注', { font: 'bold 14px Microsoft YaHei, sans-serif' });
    }
  }

  function renderHandles(group, drawing) {
    if (!drawing || locked || hidden) return;
    drawing.points.forEach((point, index) => {
      const pixel = pointToPixel(point);
      if (!pixel) return;
      const handle = new echarts.graphic.Circle({
        shape: { cx: pixel[0], cy: pixel[1], r: 5 },
        style: { fill: '#16181d', stroke: drawing.style.color, lineWidth: 2 },
      });
      group.add(setMeta(handle, drawing.id, index));
    });
  }

  function render() {
    if (!overlay || !chart || chart.isDisposed?.()) return;
    overlay.removeAll();
    if (!hidden) {
      drawings.forEach((drawing) => renderDrawing(overlay, drawing));
      if (draft) {
        const points = draft.preview ? [...draft.points, draft.preview] : draft.points;
        renderDrawing(overlay, { ...draft, id: '__draft__', points }, { preview: true });
      }
      renderHandles(overlay, drawings.find((item) => item.id === selectedId));
    }
    zr?.refresh();
  }

  function scheduleRender() {
    if (renderFrame) cancelAnimationFrame(renderFrame);
    renderFrame = requestAnimationFrame(() => {
      renderFrame = undefined;
      render();
    });
  }

  function findMeta(target, key) {
    let current = target;
    while (current) {
      if (current[key] != null) return current[key];
      current = current.parent;
    }
    return undefined;
  }

  function finishDraft() {
    if (!draft) return;
    const minimum = draft.type === 'polyline' ? 2 : TWO_POINT_TOOLS.has(draft.type) ? 2 : 1;
    if (draft.points.length >= minimum) {
      const before = clone(drawings);
      drawings.push({ ...draft, preview: undefined, id: createId(), createTime: new Date().toISOString() });
      selectedId = drawings[drawings.length - 1].id;
      draft = undefined;
      activeTool = 'select';
      record(before);
    } else {
      draft = undefined;
      emitState();
    }
    render();
  }

  function cancelDraft() {
    draft = undefined;
    if (activeTool !== 'select') activeTool = 'select';
    emitState();
    render();
  }

  function createSinglePointDrawing(type, point) {
    const before = clone(drawings);
    let text;
    if (type === 'text') {
      text = window.prompt('请输入图表标注文字', '关注此处');
      if (!text?.trim()) return;
    }
    const drawing = { id: createId(), type, points: [point], style: { ...currentStyle }, text: text?.trim(), createTime: new Date().toISOString() };
    drawings.push(drawing);
    selectedId = drawing.id;
    activeTool = 'select';
    record(before);
    render();
  }

  function handleClick(event) {
    if (!chart || hidden) return;
    const drawingId = findMeta(event.target, '__drawingId');
    if (activeTool === 'select') {
      selectedId = drawingId && drawingId !== '__draft__' ? drawingId : undefined;
      emitState();
      render();
      return;
    }
    if (locked) return;
    const point = pixelToPoint([event.offsetX, event.offsetY]);
    if (!point) return;
    if (SINGLE_POINT_TOOLS.has(activeTool)) {
      createSinglePointDrawing(activeTool, point);
      return;
    }
    if (!draft || draft.type !== activeTool) {
      draft = { type: activeTool, points: [point], style: { ...currentStyle } };
      selectedId = undefined;
      emitState();
      render();
      return;
    }
    if (activeTool === 'polyline') {
      const last = draft.points[draft.points.length - 1];
      if (last.xKey !== point.xKey || Math.abs(last.price - point.price) > 1e-8) draft.points.push(point);
      draft.preview = undefined;
      render();
      return;
    }
    draft.points.push(point);
    finishDraft();
  }

  function handleDoubleClick(event) {
    if (activeTool !== 'polyline' || !draft) return;
    event.event?.preventDefault?.();
    if (draft.points.length > 2) {
      const last = draft.points[draft.points.length - 1];
      const previous = draft.points[draft.points.length - 2];
      if (last.xKey === previous.xKey && Math.abs(last.price - previous.price) < 1e-8) draft.points.pop();
    }
    finishDraft();
  }

  function handleMouseMove(event) {
    const pixel = [event.offsetX, event.offsetY];
    if (dragging) {
      const point = pixelToPoint(pixel);
      if (!point) return;
      const drawing = drawings.find((item) => item.id === dragging.drawingId);
      if (!drawing) return;
      if (dragging.kind === 'handle') {
        drawing.points[dragging.handleIndex] = point;
      } else {
        const startIndex = resolvePointIndex(dragging.startPoint);
        const indexDelta = point.index - startIndex;
        const priceDelta = point.price - dragging.startPoint.price;
        drawing.points = dragging.originalPoints.map((item) => {
          const index = Math.max(0, Math.min(labels.length - 1, resolvePointIndex(item) + indexDelta));
          return { index, xKey: labels[index], price: Number((Number(item.price) + priceDelta).toFixed(6)) };
        });
      }
      dragging.moved = true;
      render();
      return;
    }
    if (draft) {
      draft.preview = pixelToPoint(pixel);
      render();
    }
  }

  function handleMouseDown(event) {
    if (activeTool !== 'select' || locked || hidden) return;
    const drawingId = findMeta(event.target, '__drawingId');
    if (!drawingId || drawingId === '__draft__') return;
    const drawing = drawings.find((item) => item.id === drawingId);
    const startPoint = pixelToPoint([event.offsetX, event.offsetY]);
    if (!drawing || !startPoint) return;
    selectedId = drawingId;
    dragging = {
      drawingId,
      kind: findMeta(event.target, '__handleIndex') != null ? 'handle' : 'move',
      handleIndex: findMeta(event.target, '__handleIndex'),
      startPoint,
      originalPoints: clone(drawing.points),
      before: clone(drawings),
      moved: false,
    };
    emitState();
    render();
  }

  function handleMouseUp() {
    if (!dragging) return;
    const change = dragging;
    dragging = undefined;
    if (change.moved && !sameSnapshot(change.before, drawings)) record(change.before);
    render();
  }

  function handleContextMenu(event) {
    if (!draft) return;
    event.event?.preventDefault?.();
    activeTool === 'polyline' && draft.points.length >= 2 ? finishDraft() : cancelDraft();
  }

  function handleKeyDown(event) {
    const tagName = event.target?.tagName?.toLowerCase();
    if (['input', 'textarea', 'select'].includes(tagName) || event.target?.isContentEditable) return;
    if (event.key === 'Escape') cancelDraft();
    if ((event.key === 'Delete' || event.key === 'Backspace') && selectedId) deleteSelected();
    if (event.key === 'Enter' && activeTool === 'polyline' && draft?.points.length >= 2) finishDraft();
    if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'z') {
      event.preventDefault();
      event.shiftKey ? redo() : undo();
    }
    if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'y') {
      event.preventDefault();
      redo();
    }
  }

  function detachChart() {
    if (chart) chart.off('dataZoom', scheduleRender);
    if (zr) {
      zr.off('click', handleClick);
      zr.off('dblclick', handleDoubleClick);
      zr.off('mousemove', handleMouseMove);
      zr.off('mousedown', handleMouseDown);
      zr.off('mouseup', handleMouseUp);
      zr.off('contextmenu', handleContextMenu);
      if (overlay) zr.remove(overlay);
    }
    chart = undefined;
    zr = undefined;
    overlay = undefined;
  }

  function attach(nextChart, context) {
    if (!nextChart || nextChart.isDisposed?.()) return;
    if (chart !== nextChart) {
      detachChart();
      chart = nextChart;
      zr = chart.getZr();
      overlay = new echarts.graphic.Group();
      overlay.z = 10000;
      zr.add(overlay);
      zr.on('click', handleClick);
      zr.on('dblclick', handleDoubleClick);
      zr.on('mousemove', handleMouseMove);
      zr.on('mousedown', handleMouseDown);
      zr.on('mouseup', handleMouseUp);
      zr.on('contextmenu', handleContextMenu);
      chart.on('dataZoom', scheduleRender);
    }
    labels = [...(context?.labels || [])];
    if (storageKey !== context?.storageKey) loadDrawings(context?.storageKey || '');
    render();
  }

  function setTool(tool) {
    if (locked && tool !== 'select') return;
    draft = undefined;
    activeTool = tool || 'select';
    zr?.setCursorStyle(activeTool === 'select' ? 'default' : 'crosshair');
    selectedId = activeTool === 'select' ? selectedId : undefined;
    emitState();
    render();
  }

  function setStyle(patch) {
    currentStyle = { ...currentStyle, ...patch };
    saveSettings();
    const drawing = drawings.find((item) => item.id === selectedId);
    if (drawing && !locked) {
      const before = clone(drawings);
      drawing.style = { ...drawing.style, ...patch };
      record(before);
      render();
      return;
    }
    emitState();
  }

  function deleteSelected() {
    if (!selectedId || locked) return;
    const before = clone(drawings);
    drawings = drawings.filter((item) => item.id !== selectedId);
    selectedId = undefined;
    record(before);
    render();
  }

  function clear() {
    if (!drawings.length || locked) return;
    const before = clone(drawings);
    drawings = [];
    selectedId = undefined;
    record(before);
    render();
  }

  function undo() {
    if (!undoStack.length || locked) return;
    redoStack.push(clone(drawings));
    drawings = undoStack.pop();
    selectedId = undefined;
    saveDrawings();
    emitState();
    render();
  }

  function redo() {
    if (!redoStack.length || locked) return;
    undoStack.push(clone(drawings));
    drawings = redoStack.pop();
    selectedId = undefined;
    saveDrawings();
    emitState();
    render();
  }

  function toggleLock() {
    locked = !locked;
    if (locked) {
      activeTool = 'select';
      draft = undefined;
      dragging = undefined;
      zr?.setCursorStyle('default');
    }
    saveDrawings();
    emitState();
    render();
  }

  function toggleVisibility() {
    hidden = !hidden;
    saveDrawings();
    emitState();
    render();
  }

  function importDrawings(items) {
    if (locked || !Array.isArray(items) || !items.length) return 0;
    const before = clone(drawings);
    const imported = items.filter((item) => Array.isArray(item.points) && item.points.length).map((item) => ({
      ...item, id: createId(), style: { ...currentStyle, ...(item.style || {}) }, createTime: new Date().toISOString(),
    }));
    drawings.push(...imported);
    selectedId = imported.length ? imported[imported.length - 1].id : selectedId;
    record(before);
    render();
    return imported.length;
  }

  function replaceSnapshot(nextSnapshot) {
    const safeSnapshot = nextSnapshot && typeof nextSnapshot === 'object' ? nextSnapshot : {};
    drawings = Array.isArray(safeSnapshot.drawings) ? clone(safeSnapshot.drawings) : [];
    locked = Boolean(safeSnapshot.locked);
    hidden = Boolean(safeSnapshot.hidden);
    undoStack = [];
    redoStack = [];
    selectedId = undefined;
    draft = undefined;
    dragging = undefined;
    activeTool = 'select';
    persistLocalSnapshot({ version: 1, drawings, locked, hidden, updateTime: safeSnapshot.updateTime || new Date().toISOString() });
    emitState();
    render();
  }

  function destroy() {
    if (renderFrame) cancelAnimationFrame(renderFrame);
    detachChart();
    window.removeEventListener('keydown', handleKeyDown);
  }

  loadSettings();
  window.addEventListener('keydown', handleKeyDown);
  emitState();

  return {
    attach,
    render: scheduleRender,
    setTool,
    setStyle,
    deleteSelected,
    clear,
    undo,
    redo,
    toggleLock,
    toggleVisibility,
    importDrawings,
    replaceSnapshot,
    getSnapshot: snapshot,
    cancel: cancelDraft,
    destroy,
  };
}
