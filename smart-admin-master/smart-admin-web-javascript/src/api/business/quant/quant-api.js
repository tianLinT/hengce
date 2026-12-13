import { getRequest, postRequest, request } from '/@/lib/axios';

const insightDelay = (millis) => new Promise((resolve) => setTimeout(resolve, millis));
const hasSections = (data) => (data?.sections || []).some((section) => (section?.rows || []).length > 0);
const hasNews = (data) => (data?.items || []).length > 0;
const hasList = (data) => Array.isArray(data) && data.length > 0;
const hasRealtime = (data) => (data?.minuteBars || []).length > 0 || data?.quote?.lastPrice != null;
const hasAnalysis = (data) => ['hotSectors', 'relatedSectors', 'relatedSecurities', 'events']
  .some((key) => (data?.[key] || []).length > 0);
const NON_RETRYABLE_DATA_SOURCE_ERROR_REG = /【数据源：(限流|熔断中|配置未启用|字段变更|无覆盖)】/;
function apiErrorMessage(error) {
  return error?.msg || error?.message || error?.data?.msg || error?.response?.data?.msg || '';
}
function shouldRetryInsight(error) {
  return !NON_RETRYABLE_DATA_SOURCE_ERROR_REG.test(apiErrorMessage(error));
}

async function requestInsightWithRetry(request, hasContent) {
  let response;
  let lastError;
  for (let attempt = 0; attempt < 2; attempt += 1) {
    try {
      response = await request(attempt);
      if (hasContent(response?.data) || attempt === 1) return response;
    } catch (error) {
      lastError = error;
      if (!shouldRetryInsight(error) || attempt === 1) throw error;
    }
    await insightDelay(800);
  }
  if (lastError) throw lastError;
  return response;
}

export const quantApi = {
  querySecurities: (param) => postRequest('/quant/security/query', param),
  getSecurityCoverage: () => getRequest('/quant/security/coverage'),
  startMarketCapBackfill: (count = 2000) => postRequest(`/quant/security/masterData/market-cap/history/backfill/start?count=${count}`),
  pauseMarketCapBackfill: () => postRequest('/quant/security/masterData/market-cap/history/backfill/pause'),
  resumeMarketCapBackfill: () => postRequest('/quant/security/masterData/market-cap/history/backfill/resume'),
  retryMarketCapBackfill: () => postRequest('/quant/security/masterData/market-cap/history/backfill/retry'),
  getMarketCapBackfillStatus: () => getRequest('/quant/security/masterData/market-cap/history/backfill/status'),
  getMarketCapCoverage: (params = {}) => getRequest('/quant/security/masterData/market-cap/history/coverage', params),
  getSecurityStatusHistoryCoverage: (params) => getRequest('/quant/security/masterData/status/history/coverage', params),
  startSecurityStatusHistoryBackfill: ({ startDate, endDate, retryFailedOnly = false }) => postRequest(
    `/quant/security/masterData/status/history/backfill/start?startDate=${encodeURIComponent(startDate)}&endDate=${encodeURIComponent(endDate)}&retryFailedOnly=${retryFailedOnly}`,
  ),
  pauseSecurityStatusHistoryBackfill: () => postRequest('/quant/security/masterData/status/history/backfill/pause'),
  getSecurityStatusHistoryBackfillStatus: () => getRequest('/quant/security/masterData/status/history/backfill/status'),
  syncSecurities: () => getRequest('/quant/security/sync'),
  refreshSecurityMasterData: () => postRequest('/quant/security/masterData/refresh'),
  startSecurityEnrichment: () => postRequest('/quant/security/masterData/enrichment/start'),
  pauseSecurityEnrichment: () => postRequest('/quant/security/masterData/enrichment/pause'),
  resumeSecurityEnrichment: () => postRequest('/quant/security/masterData/enrichment/resume'),
  retrySecurityEnrichment: () => postRequest('/quant/security/masterData/enrichment/retry'),
  getSecurityEnrichmentStatus: () => getRequest('/quant/security/masterData/enrichment/status'),
  startConceptSync: () => postRequest('/quant/security/masterData/concept/sync/start'),
  pauseConceptSync: () => postRequest('/quant/security/masterData/concept/sync/pause'),
  resumeConceptSync: () => postRequest('/quant/security/masterData/concept/sync/resume'),
  retryConceptSync: () => postRequest('/quant/security/masterData/concept/sync/retry'),
  getConceptSyncStatus: () => getRequest('/quant/security/masterData/concept/sync/status'),
  startFinancialCoverageBackfill: () => postRequest('/quant/security/masterData/financial/backfill/start'),
  startFinancialReportPeriodBackfill: (reportDate) => postRequest(
    `/quant/security/masterData/financial/report-period/backfill/start?reportDate=${encodeURIComponent(reportDate)}`,
  ),
  stopFinancialCoverageBackfill: () => postRequest('/quant/security/masterData/financial/backfill/stop'),
  getFinancialCoverageBackfillStatus: () => getRequest('/quant/security/masterData/financial/backfill/status'),
  startCurrentIndustrySync: () => postRequest('/quant/security/masterData/industry/sync'),
  getCurrentIndustrySyncStatus: () => getRequest('/quant/security/masterData/industry/sync/status'),
  startIndustryHistoryBackfill: ({ startDate, endDate, stepMonths }) => postRequest(
    `/quant/security/masterData/industry/history/backfill/start?startDate=${encodeURIComponent(startDate)}&endDate=${encodeURIComponent(endDate)}&stepMonths=${stepMonths}`,
  ),
  stopIndustryHistoryBackfill: () => postRequest('/quant/security/masterData/industry/history/backfill/stop'),
  getIndustryHistoryBackfillStatus: () => getRequest('/quant/security/masterData/industry/history/backfill/status'),
  syncKlines: (param) => postRequest('/quant/security/syncKlines', param),
  startBatchKlineSync: () => getRequest('/quant/security/syncKlines/batch/start'),
  startFullBatchKlineSync: () => getRequest('/quant/security/syncKlines/batch/start/full'),
  retryIncompleteKlineSync: () => getRequest('/quant/security/syncKlines/batch/start/retry'),
  stopBatchKlineSync: () => postRequest('/quant/security/syncKlines/batch/stop'),
  getBatchKlineSyncStatus: () => getRequest('/quant/security/syncKlines/batch/status'),
  getKlineSyncTasks: (limit = 20) => getRequest('/quant/security/syncKlines/tasks', { limit }),
  getKlineSyncTaskDetails: (taskId) => getRequest(`/quant/security/syncKlines/tasks/${taskId}/details`),
  getSecuritySyncTasks: (limit = 20) => getRequest('/quant/security/sync/tasks', { limit }),
  getSecuritySyncTaskDetails: (taskId) => getRequest(`/quant/security/sync/tasks/${taskId}/details`),
  checkKlineDataQuality: () => getRequest('/quant/security/quality/check'),
  getKlineDataQualityStatus: () => getRequest('/quant/security/quality/status'),
  getKlines: (param) => postRequest('/quant/security/klines', param),
  getKlineDrawing: (param) => postRequest('/quant/security/drawing/get', param),
  saveKlineDrawing: (param) => postRequest('/quant/security/drawing/save', param),
  deleteKlineDrawing: (param) => postRequest('/quant/security/drawing/delete', param),
  analyzeKlinePattern: (param, config = {}) => request({
    url: '/quant/security/pattern/analyze',
    method: 'post',
    data: param,
    timeout: 20_000,
    ...config,
  }),
  saveKlinePatternManualReview: (param) => postRequest('/quant/security/pattern/manual-review/save', param),
  backfillKlinePatternManualReview: (limit = 100) => postRequest(`/quant/security/pattern/manual-review/backfill?limit=${limit}`),
  getKlinePatternManualReviewSummary: (param = {}) => {
    const query = typeof param === 'number' ? { limit: param } : { limit: 500, ...param };
    return getRequest('/quant/security/pattern/manual-review/summary', query);
  },
  backtestKlinePattern: (param) => postRequest('/quant/security/pattern/backtest', param),
  getKlinePatternForwardSummary: (param) => getRequest('/quant/security/pattern/forward/summary', param),
  previewPatternSample: (param = {}) => getRequest('/quant/security/pattern/sample/preview', param),
  startPatternSample: (param = {}) => postRequest(`/quant/security/pattern/sample/start?sampleDate=${encodeURIComponent(param.sampleDate || '')}&targetCount=${param.targetCount || 30}&ruleVersion=${encodeURIComponent(param.ruleVersion || '')}`),
  pausePatternSample: () => postRequest('/quant/security/pattern/sample/pause'),
  resumePatternSample: () => postRequest('/quant/security/pattern/sample/resume'),
  retryPatternSample: () => postRequest('/quant/security/pattern/sample/retry'),
  getPatternSampleStatus: () => getRequest('/quant/security/pattern/sample/status'),
  getPatternSampleTasks: (limit = 20) => getRequest('/quant/security/pattern/sample/tasks', { limit }),
  getPatternSampleMembers: (taskId) => getRequest(`/quant/security/pattern/sample/tasks/${taskId}/members`),
  getActivePatternConfig: () => getRequest('/quant/security/pattern/config/active'),
  listPatternConfigVersions: () => getRequest('/quant/security/pattern/config/version/list'),
  savePatternConfigDraft: (param) => postRequest('/quant/security/pattern/config/version/save', param),
  copyPatternConfigVersion: (versionId) => postRequest('/quant/security/pattern/config/version/' + versionId + '/copy'),
  backtestPatternConfigVersion: (versionId, param) => postRequest('/quant/security/pattern/config/version/' + versionId + '/backtest', param),
  publishPatternConfigVersion: (versionId) => postRequest('/quant/security/pattern/config/version/' + versionId + '/publish'),
  rollbackPatternConfigVersion: (versionId, param) => postRequest('/quant/security/pattern/config/version/' + versionId + '/rollback', param),
  deletePatternConfigDraft: (versionId) => postRequest('/quant/security/pattern/config/version/' + versionId + '/delete'),
  getRealtimeSnapshot: (securityId, period = '1', forceRefresh = false) => requestInsightWithRetry(
    (attempt) => getRequest('/quant/security/realtime/' + securityId, {
      period, forceRefresh: forceRefresh || attempt > 0,
    }), hasRealtime,
  ),
  getZhituStockData: (securityId) => getRequest(`/quant/security/zhitu/${securityId}`),
  refreshZhituStockData: (securityId) => postRequest(`/quant/security/zhitu/${securityId}/refresh`),
  refreshZhituIntradayDailyK: (securityId) => postRequest(`/quant/security/zhitu/${securityId}/intradayDailyK/refresh`),
  syncZhituSecurities: () => postRequest('/quant/security/zhitu/syncSecurities'),
  startZhituBatchRefresh: () => postRequest('/quant/security/zhitu/batch/start'),
  getZhituBatchRefreshStatus: () => getRequest('/quant/security/zhitu/batch/status'),

  listWatchlistGroups: () => getRequest('/quant/watchlist/group/list'),
  listWatchlistSecurities: () => getRequest('/quant/watchlist/security/list'),
  saveWatchlistGroup: (param) => postRequest('/quant/watchlist/group/save', param),
  deleteWatchlistGroup: (groupId) => getRequest(`/quant/watchlist/group/delete/${groupId}`),
  addWatchlistItem: (param) => postRequest('/quant/watchlist/item/add', param),
  deleteWatchlistItem: (itemId) => getRequest(`/quant/watchlist/item/delete/${itemId}`),
  getWatchlistQuotes: (groupId, forceRefresh = false) => requestInsightWithRetry(
    (attempt) => getRequest(`/quant/watchlist/quotes/${groupId}`, {
      forceRefresh: forceRefresh || attempt > 0,
    }), hasList,
  ),

  queryStrategies: (param) => postRequest('/quant/strategy/query', param),
  saveStrategy: (param) => postRequest('/quant/strategy/save', param),
  deleteStrategy: (strategyId) => getRequest(`/quant/strategy/delete/${strategyId}`),
  executeStrategy: (param) => postRequest('/quant/strategy/execute', param),

  querySignals: (param) => postRequest('/quant/signal/query', param),

  getMarketInsight: (view, param) => requestInsightWithRetry(
    () => getRequest(`/quant/insight/market/${view}`, param), hasSections,
  ),
  getCompanyInsight: (symbol, param) => requestInsightWithRetry(
    () => getRequest(`/quant/insight/company/${symbol}`, param), hasSections,
  ),
  getInsightNews: (param) => requestInsightWithRetry(
    () => getRequest('/quant/insight/news', param), hasNews,
  ),
  getMarketAnalysis: (param) => requestInsightWithRetry(
    () => postRequest('/quant/analysis/overview', param), hasAnalysis,
  ),
  getIndexQuotes: () => requestInsightWithRetry(
    () => getRequest('/quant/analysis/index/quotes'), hasList,
  ),
  getIndexTrend: (code, period) => getRequest('/quant/analysis/index/trend', { code, period }),
};

