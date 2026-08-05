export const TOKEN_KEY = 'smart_admin_user_token';
export const USER_KEY = 'hengce_miniprogram_user';
export const SELECTED_SECURITY_KEY = 'hengce_miniprogram_security';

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
export function requireAuth() {
  if (token()) return true;
  uni.reLaunch({ url: '/pages/login/index' });
  return false;
}
