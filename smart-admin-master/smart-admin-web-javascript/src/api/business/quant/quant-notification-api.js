import { getRequest, postRequest } from '/@/lib/axios';

export const quantNotificationApi = {
  selfStatus: () => getRequest('/quant/notification/pushplus/self'),
  createSelfInvite: () => postRequest('/quant/notification/pushplus/self/invite'),
  cancelSelfInvite: () => postRequest('/quant/notification/pushplus/self/invite/cancel'),
  saveSelfManual: (data) => postRequest('/quant/notification/pushplus/self/manual', data),
  testSelf: () => postRequest('/quant/notification/pushplus/self/test'),
  toggleSelf: (enabled) => postRequest(`/quant/notification/pushplus/self/toggle?enabled=${enabled}`),
  unbindSelf: () => postRequest('/quant/notification/pushplus/self/unbind'),
  selfHistory: (limit = 20) => getRequest('/quant/notification/pushplus/self/history', { limit }),
  selfPreferences: () => getRequest('/quant/notification/pushplus/self/preference'),
  toggleSelfPreference: (data) => postRequest('/quant/notification/pushplus/self/preference/toggle', data),
  todaySilences: () => getRequest('/quant/notification/pushplus/self/silence/today'),
  silenceToday: (notificationId) => postRequest(`/quant/notification/pushplus/self/silence/today?notificationId=${notificationId}`),
  cancelTodaySilence: (securityId) => postRequest(`/quant/notification/pushplus/self/silence/today/cancel?securityId=${securityId}`),
  listBindings: () => getRequest('/quant/notification/pushplus/binding/list'),
  employeeOptions: () => getRequest('/quant/notification/pushplus/binding/employee-options'),
  saveBinding: (data) => postRequest('/quant/notification/pushplus/binding/save', data),
  toggleBinding: (data) => postRequest('/quant/notification/pushplus/binding/toggle', data),
  testBinding: (bindingId, profile = 'AUTO') =>
    postRequest(`/quant/notification/pushplus/binding/${bindingId}/test?profile=${encodeURIComponent(profile)}`),
  removeBinding: (bindingId) => postRequest(`/quant/notification/pushplus/binding/${bindingId}/delete`),
  status: () => getRequest('/quant/notification/pushplus/status'),
  opsOverview: (hours = 24) => getRequest('/quant/notification/pushplus/ops/overview', { hours }),
  scanCurrent: () => postRequest('/quant/notification/pushplus/scan'),
  history: (limit = 30) => getRequest('/quant/notification/pushplus/history', { limit }),
};
