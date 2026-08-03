import { getRequest, postRequest } from '/@/lib/axios';

/** 注册申请审核接口。 */
export const registrationApi = {
  query: (params) => postRequest('/system/registration/query', params),
  statistics: () => getRequest('/system/registration/statistics'),
  detail: (registrationId) => getRequest(`/system/registration/detail/${registrationId}`),
  approve: (params) => postRequest('/system/registration/approve', params),
  reject: (params) => postRequest('/system/registration/reject', params),
};

