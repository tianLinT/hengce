<template>
  <view class="page stack">
    <PageCard title="策略版本" note="查看版本验证和生效状态" flush>
      <view v-for="item in versions" :key="item.versionId" class="row">
        <view class="row-main">
          <text class="name">{{ item.versionName }}</text>
          <text class="muted">{{ item.validationStatusLabel || item.validationStatus || '未验证' }} · {{ item.createTime || '' }}</text>
        </view>
        <text class="status" :class="item.activeFlag ? 'red' : ''">{{ item.activeFlag ? '当前生效' : '历史版本' }}</text>
      </view>
      <view v-if="!versions.length" class="empty">暂无策略版本</view>
    </PageCard>

    <PageCard title="盘中策略" :note="intraday ? `当前：${intraday.versionName || '启用版本'}` : '等待配置'">
      <view v-if="intraday" class="intraday-grid">
        <view><text>主周期</text><text>{{ intraday.mainPeriod || 5 }}分钟</text></view>
        <view><text>确认K线</text><text>{{ intraday.confirmBars ?? '--' }}根</text></view>
        <view><text>行情宽限</text><text>{{ intraday.freshnessSeconds ?? '--' }}秒</text></view>
        <view><text>运行模式</text><text>{{ intraday.shadowModeFlag ? '影子' : '正式' }}</text></view>
      </view>
      <view class="term"><text>影子模式</text><text>只计算并保存信号，新参数应先观察后转正式。</text></view>
      <view class="term"><text>连续确认K线</text><text>连续位于VWAP上方的已完成分钟K数量，越大越稳健但越滞后。</text></view>
      <view class="term"><text>VWAP</text><text>分时成交量加权均价，9:45前默认暂不参与核心评分。</text></view>
    </PageCard>

    <PageCard title="当前因子权重" note="修改后需保存为新版本，并经过验证/人工确认后启用">
      <view v-for="item in factors" :key="item.key" class="factor">
        <view><text>{{ item.name }}</text><text>{{ form[item.key] || 0 }}</text></view>
        <slider :value="Number(form[item.key] || 0)" min="0" max="100" activeColor="#b42330" @change="form[item.key] = $event.detail.value" />
      </view>
    </PageCard>

    <PageCard title="研判阈值" note="关注分 > 观察分 > 退出观察分">
      <view class="thresholds">
        <view v-for="item in thresholds" :key="item.key">
          <text class="form-label">{{ item.name }}</text>
          <input v-model="form[item.key]" class="input" type="number" />
        </view>
      </view>
    </PageCard>

    <PageCard title="保存为策略版本" note="不会直接覆盖当前启用配置">
      <view class="version-form">
        <text class="form-label">版本名称</text>
        <input v-model="versionForm.versionName" class="input" placeholder="例如：趋势增强V1" />
        <text class="form-label">变更原因</text>
        <textarea v-model="versionForm.remark" class="textarea" maxlength="255" placeholder="必填：说明本次调参目标、适用范围和后续验证方式" />
      </view>
    </PageCard>

    <view class="button-row">
      <button class="secondary-button" @tap="load">重置</button>
      <button class="primary-button" :loading="saving" @tap="save">保存为新版本</button>
    </view>
  </view>
</template>

<script setup>
import { reactive, ref } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import PageCard from '@/components/PageCard.vue';
import { quantApi } from '@/api';
import { requireAuth } from '@/lib/session';

const versions = ref([]);
const saving = ref(false);
const form = reactive({});
const versionForm = reactive({ versionName: '', remark: '' });
const intraday = ref(null);
const factors = [
  { key: 'trendWeight', name: '趋势' },
  { key: 'momentumWeight', name: '动量' },
  { key: 'volumeWeight', name: '量价' },
  { key: 'riskWeight', name: '波动风险' },
  { key: 'stabilityWeight', name: '稳定性' },
  { key: 'fundamentalWeight', name: '基本面' },
];
const thresholds = [
  { key: 'buyScore', name: '关注分' },
  { key: 'holdScore', name: '持有分' },
  { key: 'sellScore', name: '退出观察分' },
  { key: 'reducePositionPct', name: '降风险比例（%）' },
];

async function load() {
  const [versionResult, factorResult, intradayResult] = await Promise.allSettled([
    quantApi.strategyVersions(), quantApi.factorConfig(), quantApi.intradayConfig(),
  ]);
  if (versionResult.status === 'fulfilled') versions.value = versionResult.value.data || [];
  if (factorResult.status === 'fulfilled') Object.assign(form, factorResult.value.data || {});
  if (intradayResult.status === 'fulfilled') intraday.value = intradayResult.value.data || null;
}
function buildDefaultVersionName() {
  const now = new Date();
  const pad = (value) => String(value).padStart(2, '0');
  return `策略版本-${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}-${pad(now.getHours())}${pad(now.getMinutes())}`;
}
async function save() {
  const sum = factors.reduce((total, item) => total + Number(form[item.key] || 0), 0);
  if (sum !== 100) return uni.showToast({ title: `权重合计${sum}，必须为100`, icon: 'none' });
  if (!(Number(form.buyScore) > Number(form.holdScore) && Number(form.holdScore) > Number(form.sellScore))) {
    return uni.showToast({ title: '阈值顺序不正确', icon: 'none' });
  }
  if (!versionForm.versionName.trim()) versionForm.versionName = buildDefaultVersionName();
  if (!versionForm.remark.trim()) return uni.showToast({ title: '请填写本次参数调整原因', icon: 'none' });
  saving.value = true;
  try {
    await quantApi.saveStrategyVersion({ ...form, ...versionForm });
    uni.showToast({ title: '策略版本已保存', icon: 'success' });
    Object.assign(versionForm, { versionName: '', remark: '' });
    await load();
  } finally {
    saving.value = false;
  }
}

onLoad(() => {
  if (requireAuth()) load();
});
</script>

<style scoped>
.intraday-grid,
.thresholds {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 12rpx;
}
.intraday-grid view {
  padding: 18rpx;
  border: 1rpx solid #e2e5e9;
  border-radius: 8rpx;
  display: flex;
  flex-direction: column;
}
.intraday-grid text:first-child { color: #858d96; font-size: 21rpx; }
.intraday-grid text:last-child { margin-top: 5rpx; font-weight: 700; }
.term { padding: 18rpx 0; border-bottom: 1rpx solid #edf0f2; display: flex; flex-direction: column; }
.term text:first-child { font-weight: 700; }
.term text:last-child { margin-top: 6rpx; color: #747d87; font-size: 22rpx; line-height: 1.55; }
.factor { padding: 14rpx 0; border-bottom: 1rpx solid #edf0f2; }
.factor > view { display: flex; justify-content: space-between; }
.factor > view text:last-child { color: #b42330; font-weight: 700; }
.thresholds view { min-width: 0; }
.version-form { display: flex; flex-direction: column; gap: 12rpx; }
.textarea { width: 100%; min-height: 150rpx; box-sizing: border-box; padding: 16rpx 18rpx; border: 1rpx solid #e4e7ed; border-radius: 12rpx; background: #fff; font-size: 26rpx; }
</style>