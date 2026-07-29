import { getRequest } from '/@/lib/axios';

export const quantEtfCapitalApi = {
  getOverview: (group) => getRequest('/quant/analysis/etf-capital/overview', group ? { group } : {}),
  getDetail: (code, days = 180) => getRequest('/quant/analysis/etf-capital/detail', { code, days }),
};
