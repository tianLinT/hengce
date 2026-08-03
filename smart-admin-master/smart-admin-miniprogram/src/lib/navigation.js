const TAB_PATHS = new Set([
  '/pages/home/index', '/pages/watchlist/index', '/pages/decision/index',
  '/pages/analysis/index', '/pages/more/index',
]);

export function go(url) {
  const path = String(url).split('?')[0];
  if (TAB_PATHS.has(path)) uni.switchTab({ url: path });
  else uni.navigateTo({ url });
}

export function back() {
  const pages = getCurrentPages();
  if (pages.length > 1) uni.navigateBack();
  else uni.switchTab({ url: '/pages/home/index' });
}
