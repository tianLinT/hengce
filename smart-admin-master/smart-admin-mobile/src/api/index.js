import { download, get, post } from '@/lib/http';

export const authApi = {
  captcha: () => get('/login/getCaptcha'),
  login: (form) => post('/login', form),
  logout: () => get('/login/logout'),
};

export const quantApi = {
  overview: (forceRefresh = false) => get('/quant/decision/overview', { forceRefresh }),
  indexQuotes: () => get('/quant/analysis/index/quotes'),
  analysisOverview: (form) => post('/quant/analysis/overview', form),
  fundFlow: (sectorType = 'ALL', limit = 10) => get('/quant/analysis/fund-flow/overview', { sectorType, limit }),
  monitor: () => get('/quant/monitor/overview'),
  securities: (form) => post('/quant/security/query', form),
  syncKline: (form) => post('/quant/security/syncKlines', form),
  checkQuality: () => get('/quant/security/quality/check'),
  klines: (form) => post('/quant/security/klines', form),
  realtimeSnapshot: (securityId, period = '1', forceRefresh = false) =>
    get('/quant/security/realtime/' + securityId, { period, forceRefresh }),
  groups: () => get('/quant/watchlist/group/list'),
  saveGroup: (form) => post('/quant/watchlist/group/save', form),
  deleteGroup: (id) => get(`/quant/watchlist/group/delete/${id}`),
  watchQuotes: (id, forceRefresh = false) => get(`/quant/watchlist/quotes/${id}`, { forceRefresh }),
  addWatch: (form) => post('/quant/watchlist/item/add', form),
  deleteWatch: (id) => get(`/quant/watchlist/item/delete/${id}`),
  analyze: (form) => post('/quant/decision/analyze', form),
  savePosition: (form) => post('/quant/decision/position/save', form),
  deletePosition: (id) => get(`/quant/decision/position/delete/${id}`),
  candidates: (form) => post('/quant/decision/candidates/scan', form),
  strategyVersions: () => get('/quant/factor-config/version/list'),
  factorConfig: () => get('/quant/factor-config'),
  saveFactorConfig: (form) => post('/quant/factor-config', form),
  signals: (form) => post('/quant/signal/query', form),
  paperOverview: () => get('/quant/decision/paper/overview'),
  savePaperAccount: (form) => post('/quant/decision/paper/account/save', form),
  generatePaperPlans: (form) => post('/quant/decision/paper/plan/generate', form),
  matchPaperPlans: (form) => post('/quant/decision/paper/match', form),
  cancelPaperPlan: (id) => get(`/quant/decision/paper/plan/cancel/${id}`),
  exportPaper: () => download('/quant/decision/paper/export', '模拟盘台账.csv'),
  validation: () => get('/quant/live-validation/overview'),
};
