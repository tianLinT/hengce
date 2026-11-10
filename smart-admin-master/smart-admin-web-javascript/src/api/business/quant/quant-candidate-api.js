import { getRequest, postRequest, request } from '/@/lib/axios';

export const quantCandidateApi = {
  // 全市场扫描需要读取并计算数千只标的，单独放宽超时，不影响其他普通接口的60秒保护。
  scan: (param) => request({ url: '/quant/decision/candidates/scan', method: 'post', data: param, timeout: 180_000 }),
  forwardValidation: (param) => getRequest('/quant/decision/candidates/forward-validation', param),
  fillForwardOutcomes: (param) => request({ url: '/quant/decision/candidates/forward-validation/fill', method: 'post', params: param }),
  listManualReviews: (param) => getRequest('/quant/decision/candidates/manual-review/list', param),
  saveManualReview: (param) => postRequest('/quant/decision/candidates/manual-review/save', param),
};
