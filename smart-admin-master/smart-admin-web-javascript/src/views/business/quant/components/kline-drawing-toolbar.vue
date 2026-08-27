<template>
  <div class="drawing-toolbar" @mousedown.stop>
    <div class="drawing-tool-group">
      <a-tooltip v-for="item in drawingTools" :key="item.value" :title="item.tip">
        <button type="button" :class="['drawing-tool-button', { active: state.tool === item.value }]" @click="$emit('tool-change', item.value)">
          <component :is="item.icon" />
          <span v-if="item.mark">{{ item.mark }}</span>
        </button>
      </a-tooltip>
    </div>

    <span class="drawing-divider"></span>

    <div class="drawing-style-group">
      <a-dropdown :trigger="['click']">
        <a-tooltip title="线条颜色">
          <button type="button" class="drawing-tool-button color-button"><i :style="{ background: state.style.color }"></i></button>
        </a-tooltip>
        <template #overlay>
          <div class="drawing-color-panel">
            <button
              v-for="color in drawingColors"
              :key="color"
              type="button"
              :class="{ active: color === state.style.color }"
              :style="{ background: color }"
              :aria-label="`选择颜色 ${color}`"
              @click="$emit('style-change', { color })"
            ></button>
          </div>
        </template>
      </a-dropdown>
      <a-select
        class="drawing-style-select width-select"
        size="small"
        :value="state.style.width"
        :options="widthOptions"
        title="线宽"
        @change="$emit('style-change', { width: $event })"
      />
      <a-select
        class="drawing-style-select type-select"
        size="small"
        :value="state.style.lineType"
        :options="lineTypeOptions"
        title="线型"
        @change="$emit('style-change', { lineType: $event })"
      />
    </div>

    <span class="drawing-divider"></span>

    <div class="drawing-tool-group command-group">
      <a-tooltip title="撤销 Ctrl+Z"><button type="button" class="drawing-tool-button" :disabled="!state.canUndo || state.locked" @click="$emit('command', 'undo')"><UndoOutlined /></button></a-tooltip>
      <a-tooltip title="重做 Ctrl+Y"><button type="button" class="drawing-tool-button" :disabled="!state.canRedo || state.locked" @click="$emit('command', 'redo')"><RedoOutlined /></button></a-tooltip>
      <a-tooltip :title="state.locked ? '解锁全部画线' : '锁定全部画线'"><button type="button" :class="['drawing-tool-button', { active: state.locked }]" @click="$emit('command', 'lock')"><LockOutlined v-if="state.locked" /><UnlockOutlined v-else /></button></a-tooltip>
      <a-tooltip :title="state.visible ? '隐藏全部画线' : '显示全部画线'"><button type="button" :class="['drawing-tool-button', { active: !state.visible }]" @click="$emit('command', 'visibility')"><EyeOutlined v-if="state.visible" /><EyeInvisibleOutlined v-else /></button></a-tooltip>
      <a-tooltip title="删除选中画线 Delete"><button type="button" class="drawing-tool-button danger" :disabled="!state.selectedId || state.locked" @click="$emit('command', 'delete')"><DeleteOutlined /></button></a-tooltip>
      <a-tooltip title="清空当前标的当前周期画线"><button type="button" class="drawing-tool-button danger" :disabled="!state.count || state.locked" @click="$emit('command', 'clear')"><ClearOutlined /></button></a-tooltip>
    </div>

    <div class="drawing-status">
      <span v-if="state.drawing" class="drawing-pulse"></span>
      {{ state.drawing ? '正在画线' : `${state.count} 个标注` }}
    </div>

    <a-tooltip title="关闭工具栏（已画内容仍保留）">
      <button type="button" class="drawing-tool-button close-button" @click="$emit('close')"><CloseOutlined /></button>
    </a-tooltip>
  </div>
</template>

<script setup>
  import {
    AimOutlined,
    BorderOutlined,
    ClearOutlined,
    CloseOutlined,
    DeleteOutlined,
    DragOutlined,
    EyeInvisibleOutlined,
    EyeOutlined,
    FontSizeOutlined,
    LineOutlined,
    LockOutlined,
    NodeIndexOutlined,
    RedoOutlined,
    UndoOutlined,
    UnlockOutlined,
  } from '@ant-design/icons-vue';

  defineProps({
    state: {
      type: Object,
      required: true,
    },
  });

  defineEmits(['tool-change', 'style-change', 'command', 'close']);

  const drawingTools = [
    { value: 'select', tip: '选择/拖动画线', icon: DragOutlined },
    { value: 'horizontal', tip: '水平支撑/压力线', icon: LineOutlined },
    { value: 'vertical', tip: '垂直时间线', icon: LineOutlined, mark: '|' },
    { value: 'trend', tip: '趋势线：依次点击两个位置', icon: LineOutlined },
    { value: 'ray', tip: '射线：从第二点方向延伸', icon: AimOutlined },
    { value: 'polyline', tip: '折线推演：逐点点击，双击/回车结束', icon: NodeIndexOutlined },
    { value: 'rectangle', tip: '矩形区间', icon: BorderOutlined },
    { value: 'fibonacci', tip: '斐波那契回撤', icon: LineOutlined, mark: 'F' },
    { value: 'measure', tip: '涨跌幅与K线数量测量', icon: AimOutlined, mark: '%' },
    { value: 'text', tip: '文字标注', icon: FontSizeOutlined },
  ];

  const drawingColors = ['#f4c20d', '#29b6f6', '#ff4d4f', '#00d16f', '#f044a8', '#a78bfa', '#f97316', '#e5e7eb'];
  const widthOptions = [1, 2, 3, 4].map((value) => ({ value, label: `${value}px` }));
  const lineTypeOptions = [
    { value: 'solid', label: '实线' },
    { value: 'dashed', label: '虚线' },
    { value: 'dotted', label: '点线' },
  ];
</script>

<style scoped lang="less">
  .drawing-toolbar {
    position: relative;
    z-index: 5;
    display: flex;
    align-items: center;
    min-height: 42px;
    padding: 5px 12px;
    border-bottom: 1px solid #343a43;
    background: #20242a;
    box-shadow: 0 8px 18px rgba(0, 0, 0, .16), inset 0 -1px rgba(0, 0, 0, .18);
  }
  .drawing-tool-group, .drawing-style-group { display: flex; align-items: center; gap: 3px; }
  .drawing-tool-button {
    position: relative;
    display: inline-flex;
    align-items: center;
    justify-content: center;
    width: 30px;
    height: 29px;
    padding: 0;
    border: 1px solid transparent;
    border-radius: 2px;
    outline: 0;
    color: #aeb7c2;
    background: transparent;
    cursor: pointer;
  }
  .drawing-tool-button:hover:not(:disabled) { border-color: #46515e; color: #fff; background: #2c333b; }
  .drawing-tool-button.active { border-color: #168cc5; color: #fff; background: #126b98; }
  .drawing-tool-button:disabled { color: #515965; cursor: not-allowed; }
  .drawing-tool-button.danger:hover:not(:disabled) { border-color: #754046; color: #ff6b6b; background: #39262a; }
  .drawing-tool-button > span { position: absolute; right: 2px; bottom: 0; font-size: 8px; font-weight: 700; line-height: 10px; }
  .drawing-tool-button:nth-child(3) :deep(.anticon) { transform: rotate(90deg); }
  .drawing-divider { width: 1px; height: 22px; margin: 0 8px; background: #3a414a; }
  .color-button i { width: 17px; height: 4px; border-radius: 2px; box-shadow: 0 0 0 1px rgba(255,255,255,.14); }
  .drawing-style-select { margin-left: 3px; }
  .width-select { width: 66px; }
  .type-select { width: 76px; }
  .drawing-style-select :deep(.ant-select-selector) { border-color: #3d454f !important; color: #cbd2dc !important; background: #292e35 !important; }
  .drawing-style-select :deep(.ant-select-arrow) { color: #7e8996; }
  .drawing-status { display: flex; align-items: center; gap: 6px; margin-left: auto; color: #77828f; font-size: 11px; white-space: nowrap; }
  .drawing-pulse { width: 6px; height: 6px; border-radius: 50%; background: #29b6f6; box-shadow: 0 0 0 3px rgba(41,182,246,.14); }
  .close-button { margin-left: 8px; }
  :global(.drawing-color-panel) { display: grid; grid-template-columns: repeat(4, 24px); gap: 8px; padding: 10px; border: 1px solid #3a414b; border-radius: 3px; background: #20242a; box-shadow: 0 10px 28px rgba(0,0,0,.4); }
  :global(.drawing-color-panel button) { width: 24px; height: 24px; border: 2px solid transparent; border-radius: 3px; cursor: pointer; }
  :global(.drawing-color-panel button.active) { border-color: #fff; box-shadow: 0 0 0 2px #168cc5; }
  @media (max-width: 1100px) {
    .drawing-toolbar { overflow-x: auto; }
    .drawing-status { margin-left: 12px; }
  }
</style>
