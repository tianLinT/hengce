export function isEmpty(value) {
  if (value == null) return true;
  if (typeof value === 'string' || Array.isArray(value)) return value.length === 0;
  if (value instanceof Map || value instanceof Set) return value.size === 0;
  if (typeof value === 'object') return Object.keys(value).length === 0;
  return true;
}

export function cloneDeep(value, seen = new WeakMap()) {
  if (value == null || typeof value !== 'object') return value;
  if (value instanceof Date) return new Date(value.getTime());
  if (seen.has(value)) return seen.get(value);
  const clone = Array.isArray(value) ? [] : {};
  seen.set(value, clone);
  Reflect.ownKeys(value).forEach((key) => {
    clone[key] = cloneDeep(value[key], seen);
  });
  return clone;
}

export function isNull(value) {
  return value === null;
}
