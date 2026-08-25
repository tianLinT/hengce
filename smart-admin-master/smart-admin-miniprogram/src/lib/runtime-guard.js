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

function normalizeErrorMessage(error) {
  const rawError = error?.reason || error;
  const message = rawError?.msg || rawError?.message || rawError?.errMsg || rawError;
  return String(message || '页面暂时不可用，请稍后重试。').replace(/\s+/g, ' ').slice(0, 120);
}

function currentPageUrl() {
  const pages = getCurrentPages?.() || [];
  const current = pages[pages.length - 1];
  if (!current?.route) return '/pages/home/index';
  const options = current.options || {};
  const query = Object.keys(options)
    .filter((key) => options[key] != null && options[key] !== '')
    .map((key) => `${encodeURIComponent(key)}=${encodeURIComponent(options[key])}`)
    .join('&');
  return query ? `/${current.route}?${query}` : `/${current.route}`;
}

let lastDialogTime = 0;

export function retryCurrentPage() {
  const target = currentPageUrl();
  const path = String(target).split('?')[0];
  if (isTabPage(path)) {
    uni.reLaunch({ url: path, fail: () => uni.switchTab({ url: path }) });
    return;
  }
  uni.redirectTo({ url: target, fail: () => uni.reLaunch({ url: target }) });
}

export function reportRuntimeError(error, title = '页面异常') {
  const rawError = error?.reason || error;
  console.error(`[${title}]`, rawError?.errMsg || rawError);
  ensureTabBarVisible();
  if (rawError?.__apiHandled) return;
  const now = Date.now();
  if (now - lastDialogTime < 2500) return;
  lastDialogTime = now;
  uni.showModal({
    title,
    content: normalizeErrorMessage(rawError),
    confirmText: '重试当前页',
    cancelText: '留在当前页',
    success: (result) => {
      ensureTabBarVisible();
      if (result.confirm) retryCurrentPage();
    },
    fail: () => ensureTabBarVisible(),
  });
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