import axios from 'axios';
import { message } from 'ant-design-vue';
import { decryptData } from './crypto';

export const TOKEN_KEY = 'smart_admin_user_token';
export const USER_KEY = 'hengce_mobile_user';

const client = axios.create({
  baseURL: import.meta.env.VITE_APP_API_URL,
  timeout: 60000,
});

client.interceptors.request.use((config) => {
  const token = localStorage.getItem(TOKEN_KEY);
  if (token) config.headers['x-access-token'] = token;
  return config;
});

client.interceptors.response.use(
  (response) => {
    if (response.config.responseType === 'blob') return response;
    const result = response.data;
    if (result?.dataType === 10 && result.data) result.data = JSON.parse(decryptData(result.data));
    if (result?.code && result.code !== 1) {
      if ([30007, 30008, 30012].includes(result.code)) {
        localStorage.removeItem(TOKEN_KEY);
        localStorage.removeItem(USER_KEY);
        if (location.hash !== '#/login') location.hash = '#/login';
      }
      message.error(result.msg || '请求失败');
      return Promise.reject(result);
    }
    return result;
  },
  (error) => {
    message.error(error.code === 'ECONNABORTED' ? '请求超时，请稍后重试' : '网络连接失败');
    return Promise.reject(error);
  }
);

export const get = (url, params) => client.get(url, { params });
export const post = (url, data) => client.post(url, data);
export const download = (url, filename) => client.get(url, { responseType: 'blob' }).then((response) => {
  const link = document.createElement('a');
  link.href = URL.createObjectURL(response.data);
  link.download = filename;
  link.click();
  URL.revokeObjectURL(link.href);
});
