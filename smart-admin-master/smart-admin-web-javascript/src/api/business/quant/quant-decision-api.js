import { getRequest, postRequest } from '/@/lib/axios';

export const quantDecisionApi = {
  getOverview: (forceRefresh = false) => getRequest('/quant/decision/overview', { forceRefresh }),
  savePosition: (param) => postRequest('/quant/decision/position/save', param),
  deletePosition: (positionId) => getRequest(`/quant/decision/position/delete/${positionId}`),
  getSetting: () => getRequest('/quant/decision/setting'),
  saveSetting: (param) => postRequest('/quant/decision/setting/save', param),
  analyze: (param) => postRequest('/quant/decision/analyze', param),
  backtest: (param) => postRequest('/quant/decision/backtest', param),
  batchBacktest: (param) => postRequest('/quant/decision/backtest/batch', param),
  getFactorConfig: () => getRequest('/quant/factor-config'),
  saveFactorConfig: (param) => postRequest('/quant/factor-config', param),
  listStrategyVersions: () => getRequest('/quant/factor-config/version/list'),
  saveStrategyVersion: (param) => postRequest('/quant/factor-config/version/save', param),
  copyStrategyVersion: (versionId) => getRequest(`/quant/factor-config/version/copy/${versionId}`),
  activateStrategyVersion: (versionId) => getRequest(`/quant/factor-config/version/activate/${versionId}`),
  deleteStrategyVersion: (versionId) => getRequest(`/quant/factor-config/version/delete/${versionId}`),
  segmentedBacktest: (param) => postRequest('/quant/decision/backtest/segmented', param),
};
