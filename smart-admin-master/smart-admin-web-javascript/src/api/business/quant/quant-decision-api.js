import { getRequest, postRequest } from '/@/lib/axios';

export const quantDecisionApi = {
  getOverview: (forceRefresh = false) => getRequest('/quant/decision/overview', { forceRefresh }),
  savePosition: (param) => postRequest('/quant/decision/position/save', param),
  deletePosition: (positionId) => getRequest(`/quant/decision/position/delete/${positionId}`),
  getSetting: () => getRequest('/quant/decision/setting'),
  saveSetting: (param) => postRequest('/quant/decision/setting/save', param),
  analyze: (param) => postRequest('/quant/decision/analyze', param),
  backtest: (param) => postRequest('/quant/decision/backtest', param),
};
