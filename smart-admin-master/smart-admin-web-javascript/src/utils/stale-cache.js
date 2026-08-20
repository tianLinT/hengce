const CACHE_PREFIX = 'hengce_cache:';
const DEFAULT_MAX_AGE = 6 * 60 * 60 * 1000;

export function readCache(key, maxAge = DEFAULT_MAX_AGE) {
  try {
    const raw = window.localStorage.getItem(CACHE_PREFIX + key);
    if (!raw) return null;
    const wrapper = JSON.parse(raw);
    if (!wrapper?.data || !wrapper.savedAt) return null;
    return { data: wrapper.data, savedAt: wrapper.savedAt, stale: Date.now() - wrapper.savedAt > maxAge };
  } catch (error) {
    return null;
  }
}

export function writeCache(key, data) {
  try {
    window.localStorage.setItem(CACHE_PREFIX + key, JSON.stringify({ data, savedAt: Date.now() }));
  } catch (error) {}
}

export function hasRows(data, keys = ['sections', 'items', 'events']) {
  if (!data) return false;
  return keys.some((key) => Array.isArray(data[key]) && data[key].length > 0);
}

export function cacheTime(savedAt) {
  if (!savedAt) return '';
  const date = new Date(savedAt);
  const pad = (value) => String(value).padStart(2, '0');
  return pad(date.getMonth() + 1) + '-' + pad(date.getDate()) + ' ' + pad(date.getHours()) + ':' + pad(date.getMinutes());
}