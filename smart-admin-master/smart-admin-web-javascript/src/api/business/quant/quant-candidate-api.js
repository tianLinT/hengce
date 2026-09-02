import { getRequest, postRequest } from '/@/lib/axios';

export const quantCandidateApi = {
  scan: (param) => postRequest('/quant/decision/candidates/scan', param),
  forwardValidation: (param) => getRequest('/quant/decision/candidates/forward-validation', param),
};
