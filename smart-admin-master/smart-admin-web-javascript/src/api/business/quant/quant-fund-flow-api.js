import { getRequest } from '/@/lib/axios';

export const quantFundFlowApi = {
  getOverview: (sectorType = 'ALL', limit = 10) =>
    getRequest('/quant/analysis/fund-flow/overview', { sectorType, limit }),
};
