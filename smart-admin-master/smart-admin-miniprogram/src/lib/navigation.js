export const HOME_URL = '/pages/home/index';
export const LOGIN_URL = '/pages/login/index';
export const REGISTER_URL = '/pages/user/register';

export const TAB_PATHS = new Set([
  '/pages/home/index',
  '/pages/watchlist/index',
  '/pages/decision/index',
  '/pages/analysis/index',
  '/pages/more/index',
]);

export function urlPath(url = '') {
  return String(url || '').split('?')[0];
}

export function isTabPath(url = '') {
  return TAB_PATHS.has(urlPath(url));
}

function callRoute(method, options = {}) {
  return new Promise((resolve) => {
    const payload = {
      ...options,
      success: (result) => resolve({ success: true, result }),
      fail: (error) => {
        console.warn(`[mini-route] ${method} failed`, options.url, error?.errMsg || error);
        resolve({ success: false, error });
      },
    };
    try {
      uni[method](payload);
    } catch (error) {
      console.warn(`[mini-route] ${method} error`, options.url, error?.errMsg || error);
      resolve({ success: false, error });
    }
  });
}

export async function go(url, fallback = HOME_URL) {
  const target = String(url || fallback || HOME_URL);
  const path = urlPath(target);
  if (isTabPath(path)) return callRoute('switchTab', { url: path });
  const result = await callRoute('navigateTo', { url: target });
  if (result.success) return result;
  return replace(target, fallback);
}

export async function replace(url, fallback = HOME_URL) {
  const target = String(url || fallback || HOME_URL);
  const path = urlPath(target);
  if (isTabPath(path)) return callRoute('switchTab', { url: path });
  const result = await callRoute('redirectTo', { url: target });
  if (result.success) return result;
  return callRoute('switchTab', { url: urlPath(fallback || HOME_URL) });
}

export async function relaunch(url = HOME_URL, fallback = HOME_URL) {
  const target = String(url || fallback || HOME_URL);
  const result = await callRoute('reLaunch', { url: target });
  if (result.success) return result;
  return callRoute('switchTab', { url: urlPath(fallback || HOME_URL) });
}

export async function back(fallback = HOME_URL) {
  const pages = getCurrentPages?.() || [];
  if (pages.length > 1) {
    const result = await callRoute('navigateBack');
    if (result.success) return result;
  }
  return go(fallback);
}