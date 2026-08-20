import axios from 'axios';
import { message } from 'ant-design-vue';
import { decryptData } from './crypto';

export const TOKEN_KEY = 'smart_admin_user_token';
export const USER_KEY = 'hengce_mobile_user';

const API_ERROR_TOAST_STATE = new Map();
const TICKFLOW_RATE_LIMIT_REG = /TickFlow.*(免费额度|调用上限|每分钟|限流)/i;
const DATA_SOURCE_ERROR_REG = /^【数据源：([^】]+)】(.+)$/;
const DATA_SOURCE_ERROR_TEXT = {
  限流: '数据源限流，稍后刷新',
  超时: '数据源响应超时，稍后重试',
  空数据: '数据源返回空数据，可能暂无覆盖',
  字段变更: '上游字段疑似变化，请检查服务',
  无覆盖: '当前标的或周期暂未覆盖',
  服务不可用: '数据源服务不可用，请检查服务',
  配置未启用: '数据源配置未启用或缺配置',
  熔断中: '数据源熔断保护中，等待恢复',
  未知异常: '数据源异常',
};
const DATA_SOURCE_COOLDOWN = {
  限流: 60_000,
  字段变更: 60_000,
  配置未启用: 60_000,
  熔断中: 30_000,
  无覆盖: 30_000,
  超时: 10_000,
  空数据: 10_000,
  服务不可用: 10_000,
};

function parseDataSourceError(rawMessage) {
  const match = String(rawMessage || '').match(DATA_SOURCE_ERROR_REG);
  return match ? { category: match[1], detail: match[2] } : null;
}

function showApiErrorToast(rawMessage, fallback = '请求失败') {
  const text = rawMessage || fallback;
  const now = Date.now();
  const dataSourceError = parseDataSourceError(text);
  const isTickFlowRateLimit = TICKFLOW_RATE_LIMIT_REG.test(text);
  const isRateLimit = dataSourceError?.category === '限流' || isTickFlowRateLimit;
  const key = dataSourceError ? `data-source:${dataSourceError.category}:${dataSourceError.detail.slice(0, 80)}`
    : (isRateLimit ? 'tickflow-rate-limit' : `api-error:${text}`);
  const cooldown = dataSourceError ? (DATA_SOURCE_COOLDOWN[dataSourceError.category] || 10_000)
    : (isRateLimit ? 60_000 : 3_000);
  const lastTime = API_ERROR_TOAST_STATE.get(key) || 0;
  if (now - lastTime < cooldown) return;
  API_ERROR_TOAST_STATE.set(key, now);
  if (dataSourceError) {
    message.warning(`${DATA_SOURCE_ERROR_TEXT[dataSourceError.category] || DATA_SOURCE_ERROR_TEXT.未知异常}：${dataSourceError.detail}`);
    return;
  }
  message[isRateLimit ? 'warning' : 'error'](
    isRateLimit ? 'TickFlow 免费额度达到每分钟上限，已暂停重复提醒 60 秒；稍后刷新即可。' : text
  );
}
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
      showApiErrorToast(result.msg, '请求失败');
      return Promise.reject(result);
    }
    return result;
  },
  (error) => {
    showApiErrorToast(error.code === 'ECONNABORTED' ? '请求超时，请稍后重试' : '网络连接失败');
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
