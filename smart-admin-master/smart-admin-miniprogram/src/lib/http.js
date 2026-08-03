import { decryptData } from './crypto';
import { clearSession, token } from './session';

const API_BASE_URL = String(import.meta.env.VITE_API_BASE_URL || 'https://hengce.cloud/api').replace(/\/$/, '');
const LOGIN_EXPIRED_CODES = [30007, 30008, 30012];

function fail(message) {
  uni.showToast({ title: message || '请求失败', icon: 'none', duration: 2500 });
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
        if (response.statusCode < 200 || response.statusCode >= 300) {
          fail(`网络请求失败（${response.statusCode}）`);
          reject(response);
          return;
        }
        const result = response.data || {};
        try {
          if (result.dataType === 10 && result.data) result.data = JSON.parse(decryptData(result.data));
        } catch (error) {
          fail('响应数据解析失败');
          reject(error);
          return;
        }
        if (result.code && result.code !== 1) {
          if (LOGIN_EXPIRED_CODES.includes(result.code)) {
            clearSession();
            uni.reLaunch({ url: '/pages/login/index' });
          }
          fail(result.msg || '请求失败');
          reject(result);
          return;
        }
        resolve(result);
      },
      fail(error) {
        fail(error.errMsg?.includes('timeout') ? '请求超时，请稍后重试' : '网络连接失败');
        reject(error);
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
          reject(response);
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
      fail(error) { fail('文件下载失败'); reject(error); },
    });
  });
}
