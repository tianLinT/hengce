import { getRequest, postRequest, request } from '/@/lib/axios';

export const quantCandidateApi = {
  scan: (param) => postRequest('/quant/decision/candidates/scan', param),
  forwardValidation: (param) => getRequest('/quant/decision/candidates/forward-validation', param),
  fillForwardOutcomes: (param) => request({ url: '/quant/decision/candidates/forward-validation/fill', method: 'post', params: param }),
  listManualReviews: (param) => getRequest('/quant/decision/candidates/manual-review/list', param),
  saveManualReview: (param) => postRequest('/quant/decision/candidates/manual-review/save', param),
};
