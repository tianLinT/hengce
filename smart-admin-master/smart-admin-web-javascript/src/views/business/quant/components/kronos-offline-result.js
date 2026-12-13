import CryptoJS from 'crypto-js';

const requireValue = (value, message) => { if (!value) throw new Error(message); };
const hash = (value) => CryptoJS.SHA256(value).toString();
const finite = (value, positive = false) => typeof value === 'number' && Number.isFinite(value) && (positive ? value > 0 : value >= 0);
const dateValid = (value) => typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value)
  && Number.isFinite(Date.parse(value)) && new Date(value).toISOString().slice(0, 10) === value;
const fingerprint = (value, length = 64) => typeof value === 'string' && new RegExp(`^[a-f0-9]{${length}}$`).test(value);

// JSON.parse validates grammar; this bounded second pass refuses silently overwritten keys.
export function parseResearchJson(text, members) {
  requireValue(typeof text === 'string' && text.length <= 8 * 1024 * 1024, '研究文件过大或内容无效');
  const parsed = JSON.parse(text);
  let offset = 0;
  const whitespace = () => { while (/\s/.test(text[offset] || '') && offset < text.length) offset += 1; };
  const string = () => {
    const start = offset++;
    while (offset < text.length) {
      if (text[offset] === '\\') offset += 2;
      else if (text[offset++] === '"') return JSON.parse(text.slice(start, offset));
    }
    throw new Error('JSON字符串无效');
  };
  function value(depth = 0) {
    requireValue(depth <= 64, 'JSON嵌套过深');
    whitespace();
    if (text[offset] === '{') {
      offset += 1; whitespace();
      const keys = new Set();
      if (text[offset] !== '}') do {
        whitespace(); const key = string();
        requireValue(!keys.has(key), 'JSON存在重复字段'); keys.add(key);
        whitespace(); offset += 1; whitespace(); const start = offset; value(depth + 1);
        if (depth === 0 && members) members[key] = text.slice(start, offset);
        whitespace();
      } while (text[offset] === ',' && ++offset);
      offset += 1;
    } else if (text[offset] === '[') {
      offset += 1; whitespace();
      if (text[offset] !== ']') do { value(depth + 1); whitespace(); } while (text[offset] === ',' && ++offset);
      offset += 1;
    } else if (text[offset] === '"') string();
    else { while (offset < text.length && !/[\s,}\]]/.test(text[offset])) offset += 1; }
  }
  value();
  return parsed;
}

const parseUnique = parseResearchJson;

function checkBar(row, expectedDate) {
  requireValue(row && dateValid(row.date) && (!expectedDate || row.date === expectedDate), '采样/行情日期无效或不在冻结日历');
  requireValue(['open', 'high', 'low', 'close'].every((key) => finite(row[key], true))
    && ['volume', 'amount'].every((key) => finite(row[key])), 'OHLCV/成交额无效，不能填零替代缺失');
  requireValue(row.low <= Math.min(row.open, row.close) && row.high >= Math.max(row.open, row.close), 'OHLC价格结构无效');
}

function sortedDates(dates) {
  return Array.isArray(dates) && dates.length > 0 && dates.every((date, index) => dateValid(date) && (!index || date > dates[index - 1]));
}

function quantile(values, p) {
  const sorted = [...values].sort((a, b) => a - b);
  const position = (sorted.length - 1) * p, left = Math.floor(position), right = Math.ceil(position);
  const weight = position - left;
  return sorted[left] * (1 - weight) + sorted[right] * weight;
}

export function readKronosSnapshot(text) {
  const envelope = parseUnique(text);
  requireValue(envelope?.schema_version === 'hengce.quant.kronos-snapshot.v1', '不是支持的Kronos研究快照');
  requireValue(fingerprint(envelope.payload_sha256) && typeof envelope.payload === 'string' && hash(envelope.payload) === envelope.payload_sha256, '快照checksum不一致');
  const body = parseUnique(envelope.payload);
  requireValue(body?.research_only === true && body.formal_allowed === false && body.buy_allowed === false
    && body.source_status === 'EXTERNAL_UNVERIFIED' && body.validation_status === 'STRUCTURAL_CHECK_ONLY'
    && body.model_training === 'PRETRAINED', '仅允许未认证的预训练研究快照，不能导入正式推荐声明');
  requireValue(typeof body.source_reference === 'string' && body.source_reference.trim() && body.source_reference.length <= 2000
    && fingerprint(body.exporter_sha256), '来源引用或导出器指纹缺失');
  requireValue(typeof body.generated_at === 'string' && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})$/.test(body.generated_at)
    && dateValid(body.generated_at.slice(0, 10)) && Number.isFinite(Date.parse(body.generated_at))
    && Date.parse(body.generated_at) <= Date.now() + 300000, '外部生成时间无效、无时区或在未来');
  requireValue(typeof body.request_json === 'string' && typeof body.response_json === 'string'
    && hash(body.request_json) === body.request_sha256 && hash(body.response_json) === body.response_sha256, '原始请求/响应checksum不一致');
  const request = parseUnique(body.request_json), response = parseUnique(body.response_json);
  requireValue(request?.schema_version === 'hengce.quant.kronos-request.v1' && request.research_only === true
    && Number.isSafeInteger(request.security_id) && request.security_id > 0, '研究请求身份无效');
  requireValue(request.model_name === 'NeoQuasar/Kronos-small' && fingerprint(request.revision, 40)
    && fingerprint(request.weights_sha256) && fingerprint(request.tokenizer_sha256), '模型/Tokenizer版本指纹无效');
  requireValue(request.volume_unit === 'SHARES' && request.amount_unit === 'CNY' && request.adjust_type === 'forward'
    && request.point_in_time_input_audited === true && request.pretraining_overlap_status === 'AUDITED_NO_OVERLAP', '量额/复权/预训练声明未满足契约；声明仍待独立审核');
  requireValue(Number.isSafeInteger(request.sample_count) && request.sample_count >= 1 && request.sample_count <= 64
    && Number.isSafeInteger(request.seed) && finite(request.temperature, true) && finite(request.top_p, true) && request.top_p <= 1, '采样参数无效');
  requireValue(Array.isArray(request.bars) && request.bars.length >= 60 && request.bars.length <= 512, '输入须为60～512根日线');
  request.bars.forEach((row) => checkBar(row));
  requireValue(sortedDates(request.bars.map((row) => row.date)) && request.bars.at(-1).date === request.data_cutoff, '输入日期重复/倒序或与截止日不符');
  requireValue(sortedDates(request.calendar_sessions), '交易日历无效');
  const calendar = new Set(request.calendar_sessions);
  requireValue(request.bars.every((row) => calendar.has(row.date)), '输入日线不在声明交易日历');
  const future = request.calendar_sessions.filter((date) => date > request.data_cutoff).slice(0, 20);
  requireValue(future.length === 20 && JSON.stringify(future) === JSON.stringify(request.prediction_dates), '未来日期不是声明日历的随后20个交易日');
  const generatedDay = new Date(Date.parse(body.generated_at) + 8 * 3600000).toISOString().slice(0, 10);
  requireValue(generatedDay >= request.data_cutoff, '外部生成时间早于行情截止日');
  requireValue(response?.research_only === true && response.request_sha256 === body.request_sha256
    && Array.isArray(response.paths) && response.paths.length === request.sample_count, '响应未绑定请求或缺少全部原始路径');
  response.paths.forEach((path) => {
    requireValue(Array.isArray(path) && path.length === 20, '采样路径长度不一致');
    path.forEach((row, index) => checkBar(row, future[index]));
  });
  const anchor = request.bars.at(-1).close;
  const projection = future.map((date, index) => {
    const prices = response.paths.map((path) => path[index].close);
    return { date, p05: quantile(prices, .05), median: quantile(prices, .5), p95: quantile(prices, .95) };
  });
  const summaries = [5, 10, 20].map((horizon) => {
    const values = response.paths.map((path) => (path[horizon - 1].close - anchor) / anchor * 100);
    requireValue(values.every(Number.isFinite), '收益计算溢出');
    return { horizon, medianPct: quantile(values, .5), p05Pct: quantile(values, .05), p95Pct: quantile(values, .95),
      sampleUpFraction: values.filter((value) => value > 0).length / values.length };
  });
  return { id: envelope.payload_sha256, body, request, response, projection, summaries,
    researchOnly: true, formalAllowed: false, buyAllowed: false };
}

export function bindKronosSnapshot(snapshot, { securityId, mode, period, adjustType, rows, loading, sourceMatches } = {}) {
  const reject = (reason) => ({ matched: false, reason });
  if (!snapshot) return reject('尚未导入离线结果');
  if (String(securityId) !== String(snapshot.request.security_id)) return reject('离线结果属于另一标的');
  if (mode !== 'history' || period !== 'day' || adjustType !== 'forward') return reject('请切换同一标的的前复权日线');
  if (loading || !sourceMatches) return reject('等待当前行情加载；旧口径不用于对照');
  const window = Array.isArray(rows) ? rows.slice(-snapshot.request.bars.length) : [];
  if (window.length !== snapshot.request.bars.length || window.at(-1)?.tradeDate !== snapshot.request.data_cutoff) return reject('数据截止日或窗口不同；该文件仅保留为历史研究结果');
  const columns = { openPrice: 'open', highPrice: 'high', lowPrice: 'low', closePrice: 'close', volume: 'volume', amount: 'amount' };
  const matches = window.every((row, index) => row.tradeDate === snapshot.request.bars[index].date && Object.entries(columns).every(([key, field]) => {
    const raw = row[key];
    return (typeof raw === 'number' || (typeof raw === 'string' && raw.trim() !== ''))
      && Number.isFinite(Number(raw)) && Number(raw) === snapshot.request.bars[index][field];
  }));
  return matches ? { matched: true, reason: '文件指纹及页面输入一致；来源与效果仍待核验' } : reject('原始OHLCV/量额与页面行情不一致，请核对复权、单位或数据修订');
}

export function kronosDirectionComparison(snapshot, analysis, matched) {
  if (!matched || !snapshot?.request || !analysis || analysis.latestTradeDate !== snapshot.request.data_cutoff || analysis.status === 'INSUFFICIENT_DATA') return null;
  const median = snapshot.summaries.find((item) => item.horizon === 20).medianPct;
  const direction = median > 0 ? 'BULLISH' : median < 0 ? 'BEARISH' : 'NEUTRAL';
  if (!['BULLISH', 'BEARISH'].includes(analysis.direction) || direction === 'NEUTRAL') return { label: '方向不明确', description: '形态或T+20模型路径中位收益没有明确方向，继续分别查看条件。' };
  return { label: direction === analysis.direction ? '方向一致 · 研究对照' : '方向存在分歧',
    description: '仅比较形态方向与T+20采样中位收益符号；不代表两份独立证据，不提高胜率或推荐评分。' };
}
