import { go, isTabPath, relaunch, replace, HOME_URL, LOGIN_URL, REGISTER_URL } from './navigation';

export const TOKEN_KEY = 'smart_admin_user_token';
export const USER_KEY = 'hengce_miniprogram_user';
export const SELECTED_SECURITY_KEY = 'hengce_miniprogram_security';
export const LOGIN_REDIRECT_KEY = 'hengce_miniprogram_login_redirect';


export function token() { return uni.getStorageSync(TOKEN_KEY) || ''; }
export function user() { return uni.getStorageSync(USER_KEY) || {}; }
export function displayName() {
  const current = user();
  return current.actualName || current.loginName || '用户';
}
export function setLogin(data = {}) {
  uni.setStorageSync(TOKEN_KEY, data.token || '');
  uni.setStorageSync(USER_KEY, data);
}
export function clearSession() {
  uni.removeStorageSync(TOKEN_KEY);
  uni.removeStorageSync(USER_KEY);
}

function buildCurrentPageUrl() {
  const pages = getCurrentPages?.() || [];
  const current = pages[pages.length - 1];
  if (!current?.route) return '';
  const path = `/${current.route}`;
  if (path === LOGIN_URL || path === REGISTER_URL) return '';
  const options = current.options || {};
  const query = Object.keys(options)
    .filter((key) => options[key] != null && options[key] !== '')
    .map((key) => `${encodeURIComponent(key)}=${encodeURIComponent(options[key])}`)
    .join('&');
  return query ? `${path}?${query}` : path;
}

export function saveLoginRedirect(url) {
  const target = url || buildCurrentPageUrl();
  if (!target || target === LOGIN_URL || target === REGISTER_URL) return;
  uni.setStorageSync(LOGIN_REDIRECT_KEY, target);
}

export function consumeLoginRedirect() {
  const target = uni.getStorageSync(LOGIN_REDIRECT_KEY) || '';
  uni.removeStorageSync(LOGIN_REDIRECT_KEY);
  return target;
}

export function redirectAfterLogin(fallback = HOME_URL) {
  const target = consumeLoginRedirect() || fallback;
  const path = String(target).split('?')[0];
  if (isTabPath(path)) return go(path, fallback);
  return replace(target, fallback);
}

export function requireAuth() {
  if (token()) return true;
  saveLoginRedirect();
  relaunch(LOGIN_URL);
  return false;
}