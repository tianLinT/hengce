import { getRequest, postRequest } from '/@/lib/axios';

export const quantMonitorApi = {
  overview: () => getRequest('/quant/monitor/overview'),
  savePolicy: (param) => postRequest('/quant/monitor/policy/save', param),
  acknowledgeAlert: (param) => postRequest('/quant/monitor/alert/acknowledge', param),
  changeStrategyState: (param) => postRequest('/quant/monitor/strategy/state', param),
  generateReport: (param) => postRequest('/quant/monitor/report/generate', param),
};
