const TAB_PATHS = new Set([
  '/pages/home/index',
  '/pages/watchlist/index',
  '/pages/decision/index',
  '/pages/analysis/index',
  '/pages/more/index',
]);

export function getCurrentPagePath() {
  const pages = getCurrentPages?.() || [];
  const current = pages[pages.length - 1];
  return current?.route ? `/${current.route}` : '';
}

export function isTabPage(path = getCurrentPagePath()) {
  return TAB_PATHS.has(String(path).split('?')[0]);
}

export function ensureTabBarVisible() {
  if (!isTabPage()) return;
  uni.showTabBar({ animation: false, fail: () => {} });
}

export function reportRuntimeError(error, title = '页面异常') {
  const rawError = error?.reason || error;
  console.error(`[${title}]`, rawError?.errMsg || rawError);
  ensureTabBarVisible();
  // 全局兜底只负责兜住页面和恢复 tabBar，不再前台 toast。
  // 具体接口错误已经在 http.js 里统一提示，并做了重复冷却。
}
export async function safeRun(task, title = '操作异常') {
  try {
    if (typeof task === 'function') return await task();
    return await task;
  } catch (error) {
    reportRuntimeError(error, title);
    return null;
  }
}

export function safeWrap(task, title = '操作异常') {
  return (...args) => safeRun(() => task(...args), title);
}