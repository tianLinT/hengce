<template>
  <div class="analysis-page">
    <section class="analysis-hero">
      <div>
        <span class="hero-kicker">A股行情雷达</span>
        <h1>{{ keyword === '全市场' ? '市场热度与大事件分析' : `${keyword}行情分析` }}</h1>
        <p>聚合指数、板块涨跌、主力资金、代表标的和公开资讯，辅助判断当前题材是否值得继续跟踪。</p>
      </div>
      <div class="hero-metrics">
        <span>行情日 <strong>{{ analysis.tradeDate || tradeDate }}</strong></span>
        <span>板块 <strong>{{ sectorTypeName }}</strong></span>
        <span>数据 <strong>{{ analysis.realtimeFlag ? '实时快照' : '历史日线' }}</strong></span>
      </div>
    </section>
    <a-form class="smart-query-form analysis-query" layout="inline">
      <a-form-item label="交易日期">
        <a-date-picker v-model:value="tradeDate" value-format="YYYY-MM-DD" :disabled-date="disabledFutureDate" />
      </a-form-item>
      <a-form-item label="板块范围">
        <a-segmented v-model:value="sectorType" :options="sectorTypeOptions" @change="changeSectorType" />
      </a-form-item>
      <a-form-item label="行业/主题">
        <a-auto-complete
          v-model:value="keyword"
          :options="queryOptions"
          placeholder="选择行业，或输入自定义主题"
          style="width: 280px"
          @select="selectKeyword"
          @pressEnter="analyze()"
        />
      </a-form-item>
      <a-form-item>
        <a-button type="primary" :loading="loading" @click="analyze()"><SearchOutlined />分析行情</a-button>
        <a-button class="ml8" :loading="loading" @click="refresh"><ReloadOutlined />刷新</a-button>
        <a-button class="ml8" :disabled="loading" @click="resetAnalysis"><UndoOutlined />重置</a-button>
      </a-form-item>
    </a-form>

    <a-alert
      v-if="analysis.dataNote || cacheMeta.savedAt"
      class="data-note"
      :type="analysis.realtimeFlag ? 'info' : 'warning'"
      show-icon
      :message="analysisCacheTitle"
      :description="analysisCacheDescription"
    />
    <a-alert v-if="errorMessage" class="error-note" type="error" show-icon :message="errorMessage">
      <template #action><a-button size="small" @click="analyze(true)">重新加载</a-button></template>
    </a-alert>
    <a-alert v-for="warning in analysis.warnings" :key="warning" class="warning-note" type="warning" show-icon :message="warning" closable />

    <MajorIndexMarket />

    <FundFlowPanel @select-sector="drillDownSector" />

    <EtfCapitalPanel />

    <section class="market-summary">
      <div class="summary-item">
        <span class="summary-label">匹配板块</span>
        <strong>{{ filteredSectors.length }}<small v-if="sectorFilter"> / {{ analysis.relatedSectors.length }}</small></strong>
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
        <strong>{{ filteredEvents.length }}<small v-if="newsFilter || newsMedia !== 'ALL'"> / {{ analysis.events.length }}</small></strong>
      </div>
      <div class="summary-source">
        <span>公开行情</span>
        <span>更新于 {{ analysis.dataTime || '--' }}</span>
      </div>
    </section>

    <div class="analysis-grid">
      <section class="analysis-section">
        <div class="section-header">
          <div><FireOutlined /><h2>{{ analysisTitle }}</h2></div>
          <span>{{ analysis.tradeDate }}</span>
        </div>
        <div class="section-filter">
          <a-input v-model:value="sectorFilter" allow-clear placeholder="筛选板块名称或类型">
            <template #prefix><SearchOutlined /></template>
          </a-input>
          <span>显示 {{ filteredSectors.length }} / {{ analysis.relatedSectors.length }}</span>
          <a-button size="small" :disabled="loading" @click="resetAnalysis"><UndoOutlined />重置</a-button>
        </div>
        <a-table
          size="small"
          row-key="sectorCode"
          :columns="sectorColumns"
          :data-source="filteredSectors"
          :pagination="sectorPagination"
          :scroll="{ x: 720, y: 420 }"
        >
          <template #bodyCell="{ column, record }">
            <template v-if="column.dataIndex === 'sectorName'">
              <div class="sector-name">
                <button type="button" class="text-link" title="查看该板块分析" @click="drillDownSector(record)">{{ record.sectorName }}</button>
                <a-tag>{{ sectorTypeLabel(record.sectorType) }}</a-tag>
              </div>
            </template>
            <template v-else-if="column.dataIndex === 'changePct'">
              <span :class="priceClass(record.changePct)">{{ formatPercent(record.changePct) }}</span>
            </template>
            <template v-else-if="column.dataIndex === 'mainNetInflow'">{{ formatAmount(record.mainNetInflow) }}</template>
            <template v-else-if="column.dataIndex === 'breadth'">
              <span v-if="record.riseCount != null"><span class="price-up">{{ record.riseCount }}</span> / <span class="price-down">{{ record.fallCount }}</span></span>
              <span v-else>--</span>
            </template>
            <template v-else-if="column.dataIndex === 'action'">
              <div class="sector-actions">
                <a-button type="link" size="small" title="加载该板块关联股票" @click="showSectorSecurities(record)">关联股票</a-button>
                <a-button type="link" size="small" :href="sectorQuoteUrl(record)" target="_blank" title="打开板块行情">
                  第三方 <ExportOutlined />
                </a-button>
              </div>
            </template>
          </template>
          <template #emptyText><a-empty description="未匹配到相关行业或概念板块" /></template>
        </a-table>
      </section>

      <section class="analysis-section event-section">
        <div class="section-header">
          <div><NotificationOutlined /><h2>{{ newsTitle }}</h2></div>
          <span>公开资讯</span>
        </div>
        <div class="event-filter">
          <a-input v-model:value="newsFilter" allow-clear placeholder="筛选标题、摘要或媒体">
            <template #prefix><SearchOutlined /></template>
          </a-input>
          <a-select v-model:value="newsMedia" :options="newsMediaOptions" style="width: 150px" />
        </div>
        <a-spin :spinning="loading">
          <div v-if="filteredEvents.length" class="event-list">
            <article v-for="item in filteredEvents" :key="item.eventId || item.sourceUrl" class="event-item">
              <a v-if="item.sourceUrl" :href="item.sourceUrl" target="_blank" rel="noopener noreferrer" title="打开新闻原文">{{ item.title }} <ExportOutlined /></a>
              <strong v-else class="event-title">{{ item.title }}</strong>
              <p v-if="item.summary">{{ item.summary }}</p>
              <div class="event-meta">
                <a v-if="item.sourceUrl" :href="item.sourceUrl" target="_blank" rel="noopener noreferrer" title="查看来源">公开资讯 <ExportOutlined /></a>
                <span v-else>公开资讯</span>
                <time>{{ item.publishTime }}</time>
              </div>
            </article>
          </div>
          <a-empty v-else :description="analysis.events.length ? '没有符合筛选条件的资讯' : '所选日期暂无相关公开资讯'" />
        </a-spin>
      </section>
    </div>

    <section ref="securitySection" class="analysis-section security-section">
      <div class="section-header">
        <div><FundOutlined /><h2>{{ keyword === '全市场' ? '市场代表标的' : `${keyword}代表标的` }}</h2></div>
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
            <a :href="securityQuoteUrl(record)" class="security-name security-link" target="_blank" rel="noopener noreferrer" title="打开个股行情">
              <strong>{{ record.securityName }} <ExportOutlined /></strong><span>{{ record.symbol }}</span>
            </a>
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
        <span>{{ sectorTypeName }}涨幅排序</span>
      </div>
      <div class="hot-sector-list">
        <div v-for="(item, index) in analysis.hotSectors" :key="item.sectorCode" class="hot-sector-item">
          <span class="rank">{{ index + 1 }}</span>
          <button type="button" class="text-link hot-name" title="查看该板块分析" @click="drillDownSector(item)">{{ item.sectorName }}</button>
          <a-tag>{{ sectorTypeLabel(item.sectorType) }}</a-tag>
          <strong :class="priceClass(item.changePct)">{{ formatPercent(item.changePct) }}</strong>
        </div>
      </div>
    </section>

    <div class="risk-note">行情与资讯来自公开市场数据，仅用于研究参考；历史筛选不代表当日可成交价格，任何真实交易均需人工确认。</div>
  </div>
</template>

<script setup>
  import { computed, nextTick, onActivated, onMounted, reactive, ref } from 'vue';
  import dayjs from 'dayjs';
  import { message } from 'ant-design-vue';
  import { ExportOutlined, FireOutlined, FundOutlined, NotificationOutlined, ReloadOutlined, RiseOutlined, SearchOutlined, UndoOutlined } from '@ant-design/icons-vue';
  import { quantApi } from '/@/api/business/quant/quant-api';
  import { cacheTime, hasRows, readCache, writeCache } from '/@/utils/stale-cache';
  import { smartSentry } from '/@/lib/smart-sentry';
  import MajorIndexMarket from './components/major-index-market.vue';
  import FundFlowPanel from './components/fund-flow-panel.vue';
  import EtfCapitalPanel from './components/etf-capital-panel.vue';

  const themeNames = ['科技芯片', '人工智能', '新能源', '医药生物', '金融', '军工', '消费'];
  const sectorTypeOptions = [
    { label: '行业', value: 'INDUSTRY' },
    { label: '概念', value: 'CONCEPT' },
    { label: '全部', value: 'ALL' },
  ];
  const tradeDate = ref(dayjs().format('YYYY-MM-DD'));
  const sectorType = ref('INDUSTRY');
  const keyword = ref('全市场');
  const sectorFilter = ref('');
  const newsFilter = ref('');
  const newsMedia = ref('ALL');
  const loading = ref(false);
  const errorMessage = ref('');
  const cacheMeta = ref({ savedAt: 0, stale: false });
  const currentCacheKey = ref('');
  let analysisRequestVersion = 0;
  let analysisInFlight = false;
  let lastLoadAt = 0;
  const securitySection = ref();
  const emptyAnalysis = () => ({
    keyword: '', sectorType: 'INDUSTRY', tradeDate: '', realtimeFlag: true, dataTime: '', marketSource: '', newsSource: '', dataNote: '',
    matchedKeywords: [], industryOptions: [], conceptOptions: [], hotSectors: [], relatedSectors: [], relatedSecurities: [], events: [], warnings: [],
  });
  const analysis = reactive(emptyAnalysis());

  const sectorColumns = [
    { title: '板块', dataIndex: 'sectorName', width: 180 },
    { title: '涨跌幅', dataIndex: 'changePct', width: 90, align: 'right' },
    { title: '主力净流入', dataIndex: 'mainNetInflow', width: 120, align: 'right' },
    { title: '上涨 / 下跌', dataIndex: 'breadth', width: 105, align: 'center' },
    { title: '操作', dataIndex: 'action', width: 165, align: 'center', fixed: 'right' },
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

  const sectorPagination = { pageSize: 20, showSizeChanger: true, pageSizeOptions: ['20', '50', '100'], showTotal: (total) => `共 ${total} 个板块` };
  const queryOptions = computed(() => {
    const allLabel = sectorType.value === 'INDUSTRY' ? '全部行业' : sectorType.value === 'CONCEPT' ? '全部概念' : '全市场';
    const names = [];
    if (sectorType.value === 'ALL') {
      names.push(...themeNames);
    }
    if (sectorType.value !== 'CONCEPT') {
      names.push(...analysis.industryOptions);
    }
    if (sectorType.value !== 'INDUSTRY') {
      names.push(...analysis.conceptOptions);
    }
    return [{ label: allLabel, value: '全市场' }, ...Array.from(new Set(names)).map((value) => ({ label: value, value }))];
  });
  const filteredSectors = computed(() => {
    const filter = sectorFilter.value.trim().toLowerCase();
    if (!filter) return analysis.relatedSectors;
    return analysis.relatedSectors.filter((item) => `${item.sectorName || ''} ${item.sectorType || ''}`.toLowerCase().includes(filter));
  });
  const newsMediaOptions = computed(() => [
    { label: '全部资讯', value: 'ALL' },
    ...Array.from(new Set(analysis.events.map((item) => item.mediaName || '公开资讯')))
      .map((value, index) => ({ label: `资讯来源${index + 1}`, value })),
  ]);
  const filteredEvents = computed(() => {
    const filter = newsFilter.value.trim().toLowerCase();
    return analysis.events.filter((item) => {
      const media = item.mediaName || '公开资讯';
      const mediaMatched = newsMedia.value === 'ALL' || media === newsMedia.value;
      const textMatched = !filter || `${item.title || ''} ${item.summary || ''} ${media}`.toLowerCase().includes(filter);
      return mediaMatched && textMatched;
    });
  });
  const sectorTypeName = computed(() => ({ INDUSTRY: '行业板块', CONCEPT: '概念板块', ALL: '行业与概念板块' })[sectorType.value]);
  const analysisTitle = computed(() => keyword.value === '全市场' ? `${sectorTypeName.value}表现` : `${keyword.value}板块表现`);
  const newsTitle = computed(() => keyword.value === '全市场' ? '全市场热点新闻与大事件' : `${keyword.value}新闻与大事件`);
  const analysisCacheTitle = computed(() => (analysis.tradeDate || tradeDate.value) + ' · ' + (analysis.realtimeFlag ? '今日行情快照' : '历史日行情'));
  const analysisCacheDescription = computed(() => {
    const base = analysis.dataNote || '公开资讯与市场主题';
    return cacheMeta.value.savedAt ? base + ' · 先显示缓存 ' + cacheTime(cacheMeta.value.savedAt) + (cacheMeta.value.stale ? '，后台刷新中' : '') : base;
  });
  const validSectorChanges = computed(() => filteredSectors.value.map((item) => Number(item.changePct)).filter(Number.isFinite));
  const averageChange = computed(() => validSectorChanges.value.length
    ? validSectorChanges.value.reduce((total, value) => total + value, 0) / validSectorChanges.value.length
    : undefined);
  const upSectorCount = computed(() => validSectorChanges.value.filter((value) => value > 0).length);
  const downSectorCount = computed(() => validSectorChanges.value.filter((value) => value < 0).length);

  function disabledFutureDate(current) { return current && current.isAfter(dayjs(), 'day'); }
  function analysisCacheKey(query) {
    return ['pc:market-analysis', tradeDate.value, sectorType.value, query || '全市场'].join(':');
  }
  async function analyze(forceRefresh = false) {
    forceRefresh = forceRefresh === true;
    const query = keyword.value?.trim();
    if (!query) return message.warning('请输入行业主题');
    const requestVersion = ++analysisRequestVersion;
    analysisInFlight = true;
    keyword.value = query;
    const key = analysisCacheKey(query);
    const cached = !forceRefresh ? readCache(key) : null;
    if (cached?.data) {
      Object.assign(analysis, emptyAnalysis(), cached.data);
      cacheMeta.value = { savedAt: cached.savedAt, stale: cached.stale };
    }
    const keyChanged = currentCacheKey.value !== key;
    const showLoading = forceRefresh || (!cached && (keyChanged || !hasRows(analysis, ['hotSectors', 'relatedSectors', 'relatedSecurities', 'events'])));
    if (showLoading) loading.value = true;
    try {
      const result = await quantApi.getMarketAnalysis({ tradeDate: tradeDate.value, keyword: query, sectorType: sectorType.value, forceRefresh });
      if (requestVersion !== analysisRequestVersion) return;
      const data = result.data || {};
      Object.assign(analysis, emptyAnalysis(), data);
      currentCacheKey.value = key;
      cacheMeta.value = { savedAt: 0, stale: false };
      errorMessage.value = '';
      lastLoadAt = Date.now();
      newsMedia.value = 'ALL';
      if (hasRows(data, ['hotSectors', 'relatedSectors', 'relatedSecurities', 'events'])) writeCache(key, data);
    } catch (error) {
      if (requestVersion !== analysisRequestVersion) return;
      errorMessage.value = '行情分析加载失败，当前仍保留上一次可用结果。';
      smartSentry.captureError(error);
    } finally {
      if (requestVersion === analysisRequestVersion) {
        analysisInFlight = false;
        if (showLoading) loading.value = false;
      }
    }
  }
  function selectKeyword(value) { keyword.value = value; analyze(); }
  function changeSectorType() { keyword.value = '全市场'; sectorFilter.value = ''; newsFilter.value = ''; analyze(); }
  function refresh() { analyze(true); }
  async function resetAnalysis() {
    tradeDate.value = dayjs().format('YYYY-MM-DD');
    sectorType.value = 'INDUSTRY';
    keyword.value = '全市场';
    sectorFilter.value = '';
    newsFilter.value = '';
    newsMedia.value = 'ALL';
    await analyze();
  }
  async function drillDownSector(record, scrollTarget) {
    if (!record?.sectorName) return;
    sectorType.value = normalizeSectorType(record.sectorType);
    keyword.value = record.sectorName;
    sectorFilter.value = '';
    newsFilter.value = '';
    newsMedia.value = 'ALL';
    await analyze();
    if (scrollTarget === 'securities') {
      await nextTick();
      securitySection.value?.scrollIntoView({ behavior: 'smooth', block: 'start' });
    }
  }
  function showSectorSecurities(record) { drillDownSector(record, 'securities'); }
  function normalizeSectorType(value) { return `${value || ''}`.toUpperCase().includes('CONCEPT') || value === '概念' ? 'CONCEPT' : 'INDUSTRY'; }
  function sectorTypeLabel(value) { return normalizeSectorType(value) === 'CONCEPT' ? '概念' : '行业'; }
  function securityQuoteUrl(record) {
    const symbol = `${record?.code || record?.symbol || ''}`;
    const code = symbol.split('.')[0];
    const market = `${record?.market || symbol.split('.')[1] || ''}`.toUpperCase();
    const prefix = market.includes('BJ') || market.includes('BSE') || /^[48]/.test(code)
      ? 'bj'
      : market.includes('SH') || market.includes('SSE') || /^[69]/.test(code) ? 'sh' : 'sz';
    return `https://quote.eastmoney.com/${prefix}${code}.html`;
  }
  function sectorQuoteUrl(record) {
    const code = `${record?.sectorCode || ''}`.replace(/^90\./i, '');
    return code
      ? `https://quote.eastmoney.com/bk/90.${code}.html`
      : 'https://quote.eastmoney.com/center/boardlist.html';
  }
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
  onActivated(() => {
    if (loading.value || analysisInFlight) return;
    if (lastLoadAt && Date.now() - lastLoadAt < 60 * 1000) return;
    analyze();
  });
</script>

<style scoped lang="less">
  .analysis-page { min-width: 0; padding: 18px; background: #fff5f5; color: #182536; }
  .analysis-anchor { position: relative; top: -8px; }
  .analysis-hero {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 24px;
    min-height: 126px;
    border: 1px solid rgba(207, 19, 34, 0.16);
    border-radius: 8px;
    margin-bottom: 14px;
    padding: 24px 28px;
    background: linear-gradient(135deg, rgba(207, 19, 34, 0.97), rgba(130, 24, 26, 0.94));
    box-shadow: 0 12px 28px rgba(145, 32, 38, 0.18);
    color: #fff;
  }
  .hero-kicker { color: rgba(255, 255, 255, 0.74); font-size: 12px; letter-spacing: 1px; }
  .analysis-hero h1 { margin: 4px 0 8px; color: #fff; font-size: 26px; font-weight: 650; line-height: 1.2; }
  .analysis-hero p { max-width: 680px; margin: 0; color: rgba(255, 255, 255, 0.78); font-size: 13px; line-height: 1.7; }
  .hero-metrics { display: grid; grid-template-columns: repeat(3, minmax(88px, 1fr)); gap: 10px; min-width: 360px; }
  .hero-metrics span {
    display: flex;
    flex-direction: column;
    gap: 5px;
    border: 1px solid rgba(255, 255, 255, 0.16);
    border-radius: 8px;
    padding: 11px 13px;
    background: rgba(255, 255, 255, 0.09);
    color: rgba(255, 255, 255, 0.68);
    font-size: 12px;
  }
  .hero-metrics strong { color: #fff; font-size: 14px; font-weight: 650; }
  .analysis-query {
    display: flex;
    flex-wrap: wrap;
    border: 1px solid #e4eaf1;
    border-radius: 8px;
    margin-bottom: 12px;
    padding: 14px 16px 4px;
    background: #fff;
    box-shadow: 0 6px 18px rgba(21, 35, 52, 0.05);
  }
  .ml8 { margin-left: 8px; }
  .data-note, .warning-note, .error-note { margin-bottom: 10px; }
  .market-summary { display: grid; grid-template-columns: repeat(4, minmax(120px, 1fr)) minmax(220px, 1.4fr); align-items: stretch; overflow: hidden; border: 1px solid #e4eaf1; border-radius: 8px; margin-bottom: 18px; background: #fff; box-shadow: 0 8px 22px rgba(21, 35, 52, 0.06); }
  .summary-item { display: flex; flex-direction: column; justify-content: center; min-height: 76px; padding: 12px 18px; border-right: 1px solid #edf0f3; }
  .summary-label { color: #7a8089; font-size: 12px; }
  .summary-item strong { margin-top: 5px; color: #172b3a; font-size: 22px; line-height: 1; }
  .summary-item strong small { color: #87919b; font-size: 12px; font-weight: 400; }
  .summary-source { display: flex; flex-direction: column; justify-content: center; gap: 5px; padding: 12px 18px; color: #68727d; font-size: 12px; }
  .analysis-grid { display: grid; grid-template-columns: minmax(0, 1.15fr) minmax(340px, 0.85fr); gap: 20px; }
  .analysis-section { min-width: 0; border: 1px solid #e4eaf1; border-radius: 8px; margin-bottom: 22px; padding: 14px; background: #fff; box-shadow: 0 8px 22px rgba(21, 35, 52, 0.05); }
  .section-header { display: flex; align-items: center; justify-content: space-between; min-height: 38px; border-bottom: 1px solid #eef2f6; margin-bottom: 12px; }
  .section-header > div { display: flex; align-items: center; gap: 7px; color: #0f766e; }
  .section-header h2 { margin: 0; color: #172b3a; font-size: 16px; font-weight: 600; letter-spacing: 0; }
  .section-header > span { color: #87919b; font-size: 12px; }
  .section-filter, .event-filter { display: flex; align-items: center; gap: 10px; margin-bottom: 10px; }
  .section-filter .ant-input-affix-wrapper { max-width: 300px; }
  .section-filter > span { flex: none; color: #87919b; font-size: 12px; }
  .event-filter .ant-input-affix-wrapper { min-width: 0; }
  .sector-name { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
  .sector-actions { display: flex; align-items: center; justify-content: center; white-space: nowrap; }
  .sector-actions :deep(.ant-btn) { padding-inline: 5px; }
  .sector-actions :deep(.anticon) { font-size: 11px; }
  .text-link { min-width: 0; overflow: hidden; border: 0; padding: 0; background: transparent; color: #172b3a; font: inherit; font-weight: 600; text-align: left; text-overflow: ellipsis; white-space: nowrap; cursor: pointer; }
  .text-link:hover { color: #0f766e; text-decoration: underline; text-underline-offset: 3px; }
  .event-list { max-height: 470px; overflow-y: auto; padding-right: 4px; }
  .event-item { border: 1px solid #edf1f5; border-radius: 8px; margin-bottom: 10px; padding: 12px; background: #fbfcfe; transition: border-color 0.2s, box-shadow 0.2s, transform 0.2s; }
  .event-item:hover { border-color: rgba(15, 118, 110, 0.22); box-shadow: 0 8px 18px rgba(21, 35, 52, 0.06); transform: translateY(-1px); }
  .event-item:last-child { border-bottom: 0; }
  .event-item > a, .event-title { color: #172b3a; font-size: 14px; font-weight: 600; line-height: 1.5; }
  .event-item > a:hover { color: #0f766e; }
  .event-item :deep(.anticon-export) { margin-left: 3px; font-size: 11px; }
  .event-item p { display: -webkit-box; overflow: hidden; margin: 6px 0; color: #626c76; font-size: 12px; line-height: 1.55; -webkit-box-orient: vertical; -webkit-line-clamp: 2; }
  .event-meta { display: flex; justify-content: space-between; color: #98a0a8; font-size: 12px; }
  .event-meta a { color: #77828c; }
  .event-meta a:hover { color: #0f766e; }
  .security-name { display: flex; flex-direction: column; line-height: 1.45; }
  .security-name span { color: #818a93; font-size: 12px; }
  .security-link { color: #172b3a; }
  .security-link:hover strong { color: #0f766e; }
  .security-link :deep(.anticon) { margin-left: 3px; font-size: 11px; }
  .price-up { color: #cf1322 !important; font-weight: 600; }
  .price-down { color: #07885a !important; font-weight: 600; }
  .hot-sector-list { display: grid; grid-template-columns: repeat(4, minmax(180px, 1fr)); gap: 8px 14px; }
  .hot-sector-item { display: grid; grid-template-columns: 26px minmax(0, 1fr) auto auto; align-items: center; gap: 7px; min-height: 44px; border: 1px solid #edf1f5; border-radius: 8px; padding: 0 10px; background: #fbfcfe; }
  .rank { display: inline-flex; align-items: center; justify-content: center; width: 22px; height: 22px; background: #eff5f4; color: #0f766e; font-size: 12px; }
  .hot-name { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
  .risk-note { border-top: 1px solid #e7ebef; padding-top: 12px; color: #8a6262; font-size: 12px; line-height: 1.6; }
  @media (max-width: 1100px) {
    .analysis-hero { align-items: flex-start; flex-direction: column; }
    .hero-metrics { width: 100%; min-width: 0; }
    .market-summary { grid-template-columns: repeat(2, 1fr); }
    .summary-source { grid-column: 1 / -1; }
    .analysis-grid { grid-template-columns: 1fr; }
    .hot-sector-list { grid-template-columns: repeat(2, minmax(180px, 1fr)); }
  }
  @media (max-width: 680px) {
    .analysis-page { padding: 10px; }
    .analysis-hero { padding: 18px; }
    .analysis-hero h1 { font-size: 22px; }
    .hero-metrics { grid-template-columns: 1fr; }
    .market-summary, .hot-sector-list { grid-template-columns: 1fr; }
    .summary-item { border-right: 0; border-bottom: 1px solid #edf0f3; }
    .section-filter, .event-filter { align-items: stretch; flex-direction: column; }
    .section-filter .ant-input-affix-wrapper, .event-filter .ant-select { width: 100% !important; max-width: none; }
  }
</style>





