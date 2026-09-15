import { download, get, post } from '@/lib/http';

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

export const authApi = {
  captcha: () => get('/login/getCaptcha'),
  login: (form) => post('/login', form),
  logout: () => get('/login/logout'),
  registerApply: (form) => post('/auth/register/apply', form),
  registerStatus: (form) => post('/auth/register/status', form),
  registerResubmit: (form) => post('/auth/register/resubmit', form),
};

export const quantApi = {
  overview: (forceRefresh = false) => get('/quant/decision/overview', { forceRefresh }),
  indexQuotes: () => requestInsightWithRetry(
    () => get('/quant/analysis/index/quotes'), hasList,
  ),
  analysisOverview: (form) => requestInsightWithRetry(
    () => post('/quant/analysis/overview', form), hasAnalysis,
  ),
  fundFlow: (sectorType = 'ALL', limit = 10) => get('/quant/analysis/fund-flow/overview', { sectorType, limit }),
  marketInsight: (view, params) => requestInsightWithRetry(
    () => get(`/quant/insight/market/${view}`, params), hasSections,
  ),
  companyInsight: (symbol, params) => requestInsightWithRetry(
    () => get(`/quant/insight/company/${symbol}`, params), hasSections,
  ),
  insightNews: (params) => requestInsightWithRetry(
    () => get('/quant/insight/news', params), hasNews,
  ),
  monitor: () => get('/quant/monitor/overview'),
  securities: (form) => post('/quant/security/query', form),
  securityCoverage: () => get('/quant/security/coverage'),
  securityStatusHistoryCoverage: (params) => get('/quant/security/masterData/status/history/coverage', params),
  securityStatusHistoryBackfillStart: (params) => post('/quant/security/masterData/status/history/backfill/start', null, { params }),
  securityStatusHistoryBackfillPause: () => post('/quant/security/masterData/status/history/backfill/pause'),
  securityStatusHistoryBackfillStatus: () => get('/quant/security/masterData/status/history/backfill/status'),
  financialCoverageBackfillStart: () => post('/quant/security/masterData/financial/backfill/start'),
  financialCoverageBackfillStop: () => post('/quant/security/masterData/financial/backfill/stop'),
  financialCoverageBackfillStatus: () => get('/quant/security/masterData/financial/backfill/status'),
  industryHistoryBackfillStart: (params) => post('/quant/security/masterData/industry/history/backfill/start', null, { params }),
  industryHistoryBackfillStop: () => post('/quant/security/masterData/industry/history/backfill/stop'),
  industryHistoryBackfillStatus: () => get('/quant/security/masterData/industry/history/backfill/status'),
  syncKline: (form) => post('/quant/security/syncKlines', form),
  checkQuality: () => get('/quant/security/quality/check'),
  klines: (form) => post('/quant/security/klines', form),
  realtimeSnapshot: (securityId, period = '1', forceRefresh = false) => requestInsightWithRetry(
    (attempt) => get('/quant/security/realtime/' + securityId, {
      period, forceRefresh: forceRefresh || attempt > 0,
    }), hasRealtime,
  ),
  groups: () => get('/quant/watchlist/group/list'),
  watchSecurities: () => get('/quant/watchlist/security/list'),
  saveGroup: (form) => post('/quant/watchlist/group/save', form),
  deleteGroup: (id) => get(`/quant/watchlist/group/delete/${id}`),
  watchQuotes: (id, forceRefresh = false) => requestInsightWithRetry(
    (attempt) => get(`/quant/watchlist/quotes/${id}`, {
      forceRefresh: forceRefresh || attempt > 0,
    }), hasList,
  ),
  addWatch: (form) => post('/quant/watchlist/item/add', form),
  deleteWatch: (id) => get(`/quant/watchlist/item/delete/${id}`),
  analyze: (form) => post('/quant/decision/analyze', form),
  intradayDecision: (securityId, forceRefresh = false) => get(`/quant/intraday/decision/${securityId}`, { forceRefresh }),
  intradayDecisionHistory: (securityId, limit = 30) => get(`/quant/intraday/decision/history/${securityId}`, { limit }),
  intradayConfig: () => get('/quant/intraday/strategy/config'),
  intradayConfigs: () => get('/quant/intraday/strategy/config/list'),
  intradayReplay: (form) => post('/quant/intraday/replay/start', form),
  intradayReplayBatch: (form) => post('/quant/intraday/replay/batch/start', form),
  intradayReplayStats: (limit = 200) => get('/quant/intraday/replay/stats', { limit }),
  intradayReplayHistory: (limit = 20) => get('/quant/intraday/replay/history', { limit }),
  intradayReplayDetail: (runId, offset = 0, limit = 2000) => get(`/quant/intraday/replay/${runId}/detail`, { offset, limit }),
  savePosition: (form) => post('/quant/decision/position/save', form),
  deletePosition: (id) => get(`/quant/decision/position/delete/${id}`),
  candidates: (form) => post('/quant/decision/candidates/scan', form),
  candidateForwardValidation: (securityType = 'STOCK', lookbackDays = 180) => get('/quant/decision/candidates/forward-validation', { securityType, lookbackDays }),
  strategyVersions: () => get('/quant/factor-config/version/list'),
  factorConfig: () => get('/quant/factor-config'),
  saveStrategyVersion: (form) => post('/quant/factor-config/version/save', form),
  saveFactorConfig: (form) => post('/quant/factor-config', form),
  signals: (form) => post('/quant/signal/query', form),
  paperOverview: () => get('/quant/decision/paper/overview'),
  savePaperAccount: (form) => post('/quant/decision/paper/account/save', form),
  generatePaperPlans: (form) => post('/quant/decision/paper/plan/generate', form),
  matchPaperPlans: (form) => post('/quant/decision/paper/match', form),
  cancelPaperPlan: (id) => get(`/quant/decision/paper/plan/cancel/${id}`),
  exportPaper: () => download('/quant/decision/paper/export', '模拟盘台账.csv'),
  validation: () => get('/quant/live-validation/overview'),
  notificationSelf: () => get('/quant/notification/pushplus/self'),
  notificationInvite: () => post('/quant/notification/pushplus/self/invite'),
  notificationCancelInvite: () => post('/quant/notification/pushplus/self/invite/cancel'),
  notificationManual: (form) => post('/quant/notification/pushplus/self/manual', form),
  notificationTest: () => post('/quant/notification/pushplus/self/test'),
  notificationToggle: (enabled) => post(`/quant/notification/pushplus/self/toggle?enabled=${enabled}`),
  notificationUnbind: () => post('/quant/notification/pushplus/self/unbind'),
  notificationHistory: (limit = 20) => get('/quant/notification/pushplus/self/history', { limit }),
  notificationPreferences: () => get('/quant/notification/pushplus/self/preference'),
  notificationTogglePreference: (form) => post('/quant/notification/pushplus/self/preference/toggle', form),
  notificationTodaySilences: () => get('/quant/notification/pushplus/self/silence/today'),
  notificationSilenceToday: (notificationId) => post(`/quant/notification/pushplus/self/silence/today?notificationId=${notificationId}`),
  notificationCancelTodaySilence: (securityId) => post(`/quant/notification/pushplus/self/silence/today/cancel?securityId=${securityId}`),
};
