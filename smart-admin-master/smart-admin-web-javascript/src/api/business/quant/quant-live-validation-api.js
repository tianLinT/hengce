import { getDownload, getRequest, postRequest, request } from '/@/lib/axios';

export const quantLiveValidationApi = {
  overview: () => getRequest('/quant/live-validation/overview'),
  saveAccount: (param) => postRequest('/quant/live-validation/account/save', param),
  saveTrade: (param) => postRequest('/quant/live-validation/trade/save', param),
  voidTrade: (param) => postRequest('/quant/live-validation/trade/void', param),
  importTrades: (validationAccountId, file) => {
    const data = new FormData();
    data.append('validationAccountId', validationAccountId);
    data.append('file', file);
    return request({ url: '/quant/live-validation/trade/import', method: 'post', data });
  },
  downloadTemplate: () => getDownload('/quant/live-validation/trade/template', undefined, 'quant-live-trade-template.csv'),
  exportComparison: () => getDownload('/quant/live-validation/export', undefined, 'quant-live-validation.csv'),
};
