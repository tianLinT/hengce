import { decryptData } from './crypto';
import { clearSession, saveLoginRedirect, token } from './session';
import { LOGIN_URL, relaunch } from './navigation';

const API_BASE_URL = String(import.meta.env.VITE_API_BASE_URL || 'https://hengce.cloud/api').replace(/\/$/, '');
const LOGIN_EXPIRED_CODES = [30007, 30008, 30012];
let loginRedirecting = false;
const API_ERROR_TOAST_STATE = new Map();
const TICKFLOW_RATE_LIMIT_REG = /TickFlow.*(免费额度|调用上限|每分钟|限流)/i;
const DATA_SOURCE_ERROR_REG = /^【数据源：([^】]+)】(.+)$/;
const DATA_SOURCE_ERROR_TEXT = {
  限流: '行情服务繁忙，稍后刷新',
  超时: '行情服务响应超时，稍后重试',
  空数据: '暂无可用行情数据，可能暂未覆盖',
  字段变更: '行情服务返回变化，请稍后重试',
  无覆盖: '当前标的/周期暂未覆盖',
  服务不可用: '行情服务暂时不可用',
  配置未启用: '服务配置暂不可用',
  熔断中: '行情服务保护中，等待恢复',
  未知异常: '行情服务异常',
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

function fail(message) {
  const text = message || '请求失败';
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
  uni.showToast({
    title: dataSourceError ? (DATA_SOURCE_ERROR_TEXT[dataSourceError.category] || DATA_SOURCE_ERROR_TEXT.未知异常)
      : (isRateLimit ? '行情服务繁忙，60秒内不再重复提示' : text),
    icon: 'none',
    duration: isRateLimit || dataSourceError ? 3500 : 2500,
  });
}
function markApiHandled(error) {
  if (error && typeof error === 'object') error.__apiHandled = true;
  return error;
}

function redirectToLogin() {
  if (loginRedirecting) return;
  loginRedirecting = true;
  saveLoginRedirect();
  clearSession();
  relaunch(LOGIN_URL).finally(() => {
    setTimeout(() => { loginRedirecting = false; }, 500);
  });
}

export function request(method, url, data) {
  return new Promise((resolve, reject) => {
    uni.request({
      url: API_BASE_URL + url,
      method,
      data,
      timeout: 60000,
      header: {
        'content-type': 'application/json',
        ...(token() ? { 'x-access-token': token() } : {}),
      },
      success(response) {
        if (response.statusCode === 401) {
          redirectToLogin();
          reject(markApiHandled(response));
          return;
        }
        if (response.statusCode < 200 || response.statusCode >= 300) {
          fail(`网络请求失败（${response.statusCode}）`);
          reject(markApiHandled(response));
          return;
        }
        const result = response.data || {};
        try {
          if (result.dataType === 10 && result.data) result.data = JSON.parse(decryptData(result.data));
        } catch (error) {
          fail('响应数据解析失败');
          reject(markApiHandled(error));
          return;
        }
        if (result.code && result.code !== 1) {
          if (LOGIN_EXPIRED_CODES.includes(result.code)) {
            redirectToLogin();
            reject(markApiHandled(result));
            return;
          }
          fail(result.msg || '请求失败');
          reject(markApiHandled(result));
          return;
        }
        resolve(result);
      },
      fail(error) {
        console.error('[API request failed]', API_BASE_URL + url, error?.errMsg || error);
        const message = error?.errMsg || '';
        fail(message.includes('timeout') ? '请求超时，请稍后重试' : message.includes('domain list') ? '当前接口未通过微信域名校验' : '网络连接失败');
        reject(markApiHandled(error));
      },
    });
  });
}

export const get = (url, params) => request('GET', url, params);
export const post = (url, data) => request('POST', url, data);

export function download(url, filename) {
  return new Promise((resolve, reject) => {
    uni.downloadFile({
      url: API_BASE_URL + url,
      header: token() ? { 'x-access-token': token() } : {},
      success(response) {
        if (response.statusCode !== 200) {
          fail('文件下载失败');
          reject(markApiHandled(response));
          return;
        }
        uni.saveFile({
          tempFilePath: response.tempFilePath,
          success(saved) {
            uni.showModal({ title: '下载完成', content: `${filename}\n文件已保存到小程序本地。`, showCancel: false });
            resolve(saved.savedFilePath);
          },
          fail: reject,
        });
      },
      fail(error) { fail('文件下载失败'); reject(markApiHandled(error)); },
    });
  });
}

