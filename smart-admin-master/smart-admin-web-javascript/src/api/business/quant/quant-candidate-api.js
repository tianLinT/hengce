import { postRequest } from '/@/lib/axios';

export const quantCandidateApi = {
  scan: (param) => postRequest('/quant/decision/candidates/scan', param),
};
