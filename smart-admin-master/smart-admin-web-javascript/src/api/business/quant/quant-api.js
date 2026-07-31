import { getRequest, postRequest } from '/@/lib/axios';

export const quantApi = {
  querySecurities: (param) => postRequest('/quant/security/query', param),
  syncSecurities: () => getRequest('/quant/security/sync'),
  syncKlines: (param) => postRequest('/quant/security/syncKlines', param),
  startBatchKlineSync: () => getRequest('/quant/security/syncKlines/batch/start'),
  startFullBatchKlineSync: () => getRequest('/quant/security/syncKlines/batch/start/full'),
  retryIncompleteKlineSync: () => getRequest('/quant/security/syncKlines/batch/start/retry'),
  getBatchKlineSyncStatus: () => getRequest('/quant/security/syncKlines/batch/status'),
  getKlineSyncTasks: (limit = 20) => getRequest('/quant/security/syncKlines/tasks', { limit }),
  getKlineSyncTaskDetails: (taskId) => getRequest(`/quant/security/syncKlines/tasks/${taskId}/details`),
  checkKlineDataQuality: () => getRequest('/quant/security/quality/check'),
  getKlines: (param) => postRequest('/quant/security/klines', param),
  getRealtimeSnapshot: (securityId, period = '1', forceRefresh = false) =>
    getRequest('/quant/security/realtime/' + securityId, { period, forceRefresh }),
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
  getWatchlistQuotes: (groupId, forceRefresh = false) =>
    getRequest(`/quant/watchlist/quotes/${groupId}`, { forceRefresh }),

  queryStrategies: (param) => postRequest('/quant/strategy/query', param),
  saveStrategy: (param) => postRequest('/quant/strategy/save', param),
  deleteStrategy: (strategyId) => getRequest(`/quant/strategy/delete/${strategyId}`),
  executeStrategy: (param) => postRequest('/quant/strategy/execute', param),

  querySignals: (param) => postRequest('/quant/signal/query', param),

  getMarketInsight: (view, param) => getRequest(`/quant/insight/market/${view}`, param),
  getCompanyInsight: (symbol, param) => getRequest(`/quant/insight/company/${symbol}`, param),
  getInsightNews: (param) => getRequest('/quant/insight/news', param),
  getMarketAnalysis: (param) => postRequest('/quant/analysis/overview', param),
  getIndexQuotes: () => getRequest('/quant/analysis/index/quotes'),
  getIndexTrend: (code, period) => getRequest('/quant/analysis/index/trend', { code, period }),
};
