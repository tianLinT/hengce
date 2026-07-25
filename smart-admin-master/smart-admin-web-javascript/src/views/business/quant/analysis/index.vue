<template>
  <div class="analysis-page">
    <a-form class="smart-query-form analysis-query" layout="inline">
      <a-form-item label="交易日期">
        <a-date-picker v-model:value="tradeDate" value-format="YYYY-MM-DD" :disabled-date="disabledFutureDate" />
      </a-form-item>
      <a-form-item label="行业主题">
        <a-auto-complete
          v-model:value="keyword"
          :options="themeOptions"
          placeholder="例如：科技芯片、人工智能"
          style="width: 260px"
          @pressEnter="analyze"
        />
      </a-form-item>
      <a-form-item>
        <a-button type="primary" :loading="loading" @click="analyze"><SearchOutlined />分析行情</a-button>
        <a-button class="ml8" :loading="loading" @click="refresh"><ReloadOutlined />刷新</a-button>
      </a-form-item>
    </a-form>

    <a-alert
      v-if="analysis.dataNote"
      class="data-note"
      :type="analysis.realtimeFlag ? 'info' : 'warning'"
      show-icon
      :message="`${analysis.tradeDate} · ${analysis.realtimeFlag ? '今日行情快照' : '历史日行情'}`"
      :description="analysis.dataNote"
    />
    <a-alert v-for="warning in analysis.warnings" :key="warning" class="warning-note" type="warning" show-icon :message="warning" closable />

    <MajorIndexMarket />

    <FundFlowPanel />

    <section class="market-summary">
      <div class="summary-item">
        <span class="summary-label">匹配板块</span>
        <strong>{{ analysis.relatedSectors.length }}</strong>
      </div>
      <div class="summary-item">
        <span class="summary-label">平均涨跌</span>
        <strong :class="priceClass(averageChange)">{{ formatPercent(averageChange) }}</strong>
      </div>
      <div class="summary-item">
        <span class="summary-label">上涨 / 下跌</span>
        <strong><span class="price-up">{{ upSectorCount }}</span> / <span class="price-down">{{ downSectorCount }}</span></strong>
      </div>
      <div class="summary-item">
        <span class="summary-label">相关事件</span>
        <strong>{{ analysis.events.length }}</strong>
      </div>
      <div class="summary-source">
        <span>{{ analysis.marketSource || '--' }}</span>
        <span>更新于 {{ analysis.dataTime || '--' }}</span>
      </div>
    </section>

    <div class="analysis-grid">
      <section class="analysis-section">
        <div class="section-header">
          <div><FireOutlined /><h2>{{ keyword || '全市场' }}板块表现</h2></div>
          <span>{{ analysis.tradeDate }}</span>
        </div>
        <a-table
          size="small"
          row-key="sectorCode"
          :columns="sectorColumns"
          :data-source="analysis.relatedSectors"
          :pagination="false"
          :scroll="{ y: 420 }"
        >
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'sectorName'">
              <div class="sector-name"><strong>{{ record.sectorName }}</strong><a-tag>{{ record.sectorType }}</a-tag></div>
            </template>
            <template v-else-if="column.dataIndex === 'changePct'">
              <span :class="priceClass(record.changePct)">{{ formatPercent(record.changePct) }}</span>
            </template>
            <template v-else-if="column.dataIndex === 'mainNetInflow'">{{ formatAmount(record.mainNetInflow) }}</template>
            <template v-else-if="column.dataIndex === 'breadth'">
              <span v-if="record.riseCount != null"><span class="price-up">{{ record.riseCount }}</span> / <span class="price-down">{{ record.fallCount }}</span></span>
              <span v-else>--</span>
            </template>
          </template>
          <template #emptyText><a-empty description="未匹配到相关行业或概念板块" /></template>
        </a-table>
      </section>

      <section class="analysis-section event-section">
        <div class="section-header">
          <div><NotificationOutlined /><h2>热点新闻与大事件</h2></div>
          <span>{{ analysis.newsSource || '--' }}</span>
        </div>
        <a-spin :spinning="loading">
          <div v-if="analysis.events.length" class="event-list">
            <article v-for="item in analysis.events" :key="item.eventId || item.sourceUrl" class="event-item">
              <a :href="item.sourceUrl" target="_blank" rel="noopener noreferrer">{{ item.title }}</a>
              <p v-if="item.summary">{{ item.summary }}</p>
              <div class="event-meta"><span>{{ item.mediaName || '公开资讯' }}</span><time>{{ item.publishTime }}</time></div>
            </article>
          </div>
          <a-empty v-else description="所选日期暂无相关公开资讯" />
        </a-spin>
      </section>
    </div>

    <section class="analysis-section security-section">
      <div class="section-header">
        <div><FundOutlined /><h2>主题代表标的</h2></div>
        <span>按相关板块成分股筛选</span>
      </div>
      <a-table
        size="small"
        row-key="code"
        :columns="securityColumns"
        :data-source="analysis.relatedSecurities"
        :pagination="false"
        :scroll="{ x: 1180 }"
      >
        <template #bodyCell="{ column, record }">
          <template v-if="column.dataIndex === 'security'">
            <div class="security-name"><strong>{{ record.securityName }}</strong><span>{{ record.symbol }}</span></div>
          </template>
          <template v-else-if="column.dataIndex === 'lastPrice'">{{ formatPrice(record.lastPrice) }}</template>
          <template v-else-if="column.dataIndex === 'changePct'">
            <span :class="priceClass(record.changePct)">{{ formatPercent(record.changePct) }}</span>
          </template>
          <template v-else-if="['openPrice', 'highPrice', 'lowPrice'].includes(column.dataIndex)">{{ formatPrice(record[column.dataIndex]) }}</template>
          <template v-else-if="column.dataIndex === 'amount'">{{ formatAmount(record.amount) }}</template>
          <template v-else-if="column.dataIndex === 'turnoverRate'">{{ formatPercent(record.turnoverRate) }}</template>
        </template>
        <template #emptyText><a-empty description="暂无主题代表标的行情" /></template>
      </a-table>
    </section>

    <section class="analysis-section hot-section">
      <div class="section-header">
        <div><RiseOutlined /><h2>今日市场热榜</h2></div>
        <span>当前行业与概念板块涨幅排序</span>
      </div>
      <div class="hot-sector-list">
        <div v-for="(item, index) in analysis.hotSectors" :key="item.sectorCode" class="hot-sector-item">
          <span class="rank">{{ index + 1 }}</span>
          <span class="hot-name">{{ item.sectorName }}</span>
          <a-tag>{{ item.sectorType }}</a-tag>
          <strong :class="priceClass(item.changePct)">{{ formatPercent(item.changePct) }}</strong>
        </div>
      </div>
    </section>

    <div class="risk-note">行情与资讯来自第三方公开数据源，仅用于研究参考；历史筛选不代表当日可成交价格，任何真实交易均需人工确认。</div>
  </div>
</template>

<script setup>
  import { computed, onMounted, reactive, ref } from 'vue';
  import dayjs from 'dayjs';
  import { message } from 'ant-design-vue';
  import { FireOutlined, FundOutlined, NotificationOutlined, ReloadOutlined, RiseOutlined, SearchOutlined } from '@ant-design/icons-vue';
  import { quantApi } from '/@/api/business/quant/quant-api';
  import { smartSentry } from '/@/lib/smart-sentry';
  import MajorIndexMarket from './components/major-index-market.vue';
  import FundFlowPanel from './components/fund-flow-panel.vue';

  const themeOptions = ['全市场', '科技芯片', '人工智能', '新能源', '医药生物', '金融', '军工', '消费'].map((value) => ({ value }));
  const tradeDate = ref(dayjs().format('YYYY-MM-DD'));
  const keyword = ref('科技芯片');
  const loading = ref(false);
  const emptyAnalysis = () => ({
    keyword: '', tradeDate: '', realtimeFlag: true, dataTime: '', marketSource: '', newsSource: '', dataNote: '',
    matchedKeywords: [], hotSectors: [], relatedSectors: [], relatedSecurities: [], events: [], warnings: [],
  });
  const analysis = reactive(emptyAnalysis());

  const sectorColumns = [
    { title: '板块', dataIndex: 'sectorName', width: 180 },
    { title: '涨跌幅', dataIndex: 'changePct', width: 90, align: 'right' },
    { title: '主力净流入', dataIndex: 'mainNetInflow', width: 120, align: 'right' },
    { title: '上涨 / 下跌', dataIndex: 'breadth', width: 105, align: 'center' },
  ];
  const securityColumns = [
    { title: '标的', dataIndex: 'security', width: 170, fixed: 'left' },
    { title: '相关板块', dataIndex: 'sectorNames', width: 220 },
    { title: '行情日期', dataIndex: 'quoteDate', width: 110 },
    { title: '收盘 / 现价', dataIndex: 'lastPrice', width: 105, align: 'right' },
    { title: '涨跌幅', dataIndex: 'changePct', width: 90, align: 'right' },
    { title: '开盘', dataIndex: 'openPrice', width: 90, align: 'right' },
    { title: '最高', dataIndex: 'highPrice', width: 90, align: 'right' },
    { title: '最低', dataIndex: 'lowPrice', width: 90, align: 'right' },
    { title: '成交额', dataIndex: 'amount', width: 110, align: 'right' },
    { title: '换手率', dataIndex: 'turnoverRate', width: 90, align: 'right' },
  ];

  const validSectorChanges = computed(() => analysis.relatedSectors.map((item) => Number(item.changePct)).filter(Number.isFinite));
  const averageChange = computed(() => validSectorChanges.value.length
    ? validSectorChanges.value.reduce((total, value) => total + value, 0) / validSectorChanges.value.length
    : undefined);
  const upSectorCount = computed(() => validSectorChanges.value.filter((value) => value > 0).length);
  const downSectorCount = computed(() => validSectorChanges.value.filter((value) => value < 0).length);

  function disabledFutureDate(current) { return current && current.isAfter(dayjs(), 'day'); }
  async function analyze() {
    if (!keyword.value?.trim()) return message.warning('请输入行业主题');
    loading.value = true;
    try {
      const result = await quantApi.getMarketAnalysis({ tradeDate: tradeDate.value, keyword: keyword.value.trim() });
      Object.assign(analysis, emptyAnalysis(), result.data || {});
    } catch (error) {
      smartSentry.captureError(error);
    } finally {
      loading.value = false;
    }
  }
  function refresh() { analyze(); }
  function formatPrice(value) { return value == null ? '--' : Number(value).toFixed(Number(value) < 10 ? 3 : 2); }
  function formatPercent(value) { return value == null || !Number.isFinite(Number(value)) ? '--' : `${Number(value) > 0 ? '+' : ''}${Number(value).toFixed(2)}%`; }
  function formatAmount(value) {
    if (value == null || !Number.isFinite(Number(value))) return '--';
    const number = Number(value);
    const sign = number < 0 ? '-' : '';
    const absolute = Math.abs(number);
    return absolute >= 1e8 ? `${sign}${(absolute / 1e8).toFixed(2)}亿` : `${sign}${(absolute / 1e4).toFixed(2)}万`;
  }
  function priceClass(value) { return Number(value) > 0 ? 'price-up' : Number(value) < 0 ? 'price-down' : ''; }

  onMounted(analyze);
</script>

<style scoped lang="less">
  .analysis-page { min-width: 0; padding: 14px 18px 24px; background: #fff; }
  .analysis-query { margin-bottom: 12px; }
  .ml8 { margin-left: 8px; }
  .data-note, .warning-note { margin-bottom: 10px; }
  .market-summary { display: grid; grid-template-columns: repeat(4, minmax(120px, 1fr)) minmax(220px, 1.4fr); align-items: stretch; border: 1px solid #e7ebef; border-radius: 6px; margin-bottom: 18px; }
  .summary-item { display: flex; flex-direction: column; justify-content: center; min-height: 76px; padding: 12px 18px; border-right: 1px solid #edf0f3; }
  .summary-label { color: #7a8089; font-size: 12px; }
  .summary-item strong { margin-top: 5px; color: #172b3a; font-size: 22px; line-height: 1; }
  .summary-source { display: flex; flex-direction: column; justify-content: center; gap: 5px; padding: 12px 18px; color: #68727d; font-size: 12px; }
  .analysis-grid { display: grid; grid-template-columns: minmax(0, 1.15fr) minmax(340px, 0.85fr); gap: 20px; }
  .analysis-section { min-width: 0; margin-bottom: 22px; }
  .section-header { display: flex; align-items: center; justify-content: space-between; min-height: 38px; border-bottom: 1px solid #e7ebef; margin-bottom: 10px; }
  .section-header > div { display: flex; align-items: center; gap: 7px; color: #0f766e; }
  .section-header h2 { margin: 0; color: #172b3a; font-size: 16px; font-weight: 600; letter-spacing: 0; }
  .section-header > span { color: #87919b; font-size: 12px; }
  .sector-name { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
  .event-list { max-height: 470px; overflow-y: auto; padding-right: 4px; }
  .event-item { padding: 2px 0 13px; border-bottom: 1px solid #edf0f3; margin-bottom: 12px; }
  .event-item:last-child { border-bottom: 0; }
  .event-item > a { color: #172b3a; font-size: 14px; font-weight: 600; line-height: 1.5; }
  .event-item > a:hover { color: #0f766e; }
  .event-item p { display: -webkit-box; overflow: hidden; margin: 6px 0; color: #626c76; font-size: 12px; line-height: 1.55; -webkit-box-orient: vertical; -webkit-line-clamp: 2; }
  .event-meta { display: flex; justify-content: space-between; color: #98a0a8; font-size: 12px; }
  .security-name { display: flex; flex-direction: column; line-height: 1.45; }
  .security-name span { color: #818a93; font-size: 12px; }
  .price-up { color: #cf1322 !important; font-weight: 600; }
  .price-down { color: #07885a !important; font-weight: 600; }
  .hot-sector-list { display: grid; grid-template-columns: repeat(4, minmax(180px, 1fr)); gap: 8px 14px; }
  .hot-sector-item { display: grid; grid-template-columns: 26px minmax(0, 1fr) auto auto; align-items: center; gap: 7px; min-height: 38px; border-bottom: 1px solid #edf0f3; }
  .rank { display: inline-flex; align-items: center; justify-content: center; width: 22px; height: 22px; background: #eff5f4; color: #0f766e; font-size: 12px; }
  .hot-name { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .risk-note { border-top: 1px solid #e7ebef; padding-top: 12px; color: #8a6262; font-size: 12px; line-height: 1.6; }
  @media (max-width: 1100px) {
    .market-summary { grid-template-columns: repeat(2, 1fr); }
    .summary-source { grid-column: 1 / -1; }
    .analysis-grid { grid-template-columns: 1fr; }
    .hot-sector-list { grid-template-columns: repeat(2, minmax(180px, 1fr)); }
  }
  @media (max-width: 680px) {
    .analysis-page { padding: 10px; }
    .market-summary, .hot-sector-list { grid-template-columns: 1fr; }
    .summary-item { border-right: 0; border-bottom: 1px solid #edf0f3; }
  }
</style>
