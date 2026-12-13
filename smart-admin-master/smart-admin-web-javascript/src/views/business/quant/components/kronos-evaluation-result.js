import CryptoJS from 'crypto-js';
import { parseResearchJson } from './kronos-offline-result.js';

const requireValue = (value, message) => { if (!value) throw new Error(message); };
const hash = (value) => CryptoJS.SHA256(value).toString();
const fingerprint = (value) => typeof value === 'string' && /^[a-f0-9]{64}$/.test(value);
const dateValid = (value) => typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value)
  && Number.isFinite(Date.parse(value)) && new Date(value).toISOString().slice(0, 10) === value;
const same = (a, b) => {
  if (a === b) return true;
  if (a === null || b === null || typeof a !== 'object' || typeof b !== 'object' || Array.isArray(a) !== Array.isArray(b)) return false;
  const keys = Object.keys(a).sort();
  return keys.length === Object.keys(b).length && keys.every((key) => Object.hasOwn(b, key) && same(a[key], b[key]));
};
const finite = (value, positive = false) => typeof value === 'number' && Number.isFinite(value) && (positive ? value > 0 : value >= 0);
const close = (a, b) => typeof a === 'number' && Number.isFinite(a) && Math.abs(a - b) <= 1e-9 * Math.max(1, Math.abs(b));
function instant(value) {
  requireValue(typeof value === 'string' && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:\d{2})$/.test(value)
    && dateValid(value.slice(0, 10)) && Number.isFinite(Date.parse(value)), '回执时间无效或缺少时区');
  return Date.parse(value);
}
function quantile(values, p) {
  const sorted = [...values].sort((a, b) => a - b), position = (sorted.length - 1) * p;
  const lower = Math.floor(position), upper = Math.min(lower + 1, sorted.length - 1);
  return sorted[lower] + (sorted[upper] - sorted[lower]) * (position - lower);
}

export const evaluationStatus = {
  WAITING_CALENDAR_MATURITY: { label: '报告时日历尚未成熟', color: 'orange', action: '按报告日期尚未到原标签日；若现已到期，请生成最新评价，不顺延原日期。' },
  WAITING_ACTUAL_DATA: { label: '日期已到 · 行情待补齐', color: 'orange', action: '检查实际行情来源，再生成同一预测的评价报告。' },
  MISSING_ACTUAL_BARS: { label: '中间缺K · 暂不可评价', color: 'red', action: '核对缺失日期，不用后续K线顺延替代。' },
  MATURE_DESCRIPTIVE_ONLY: { label: '已成熟 · 仅描述', color: 'blue', action: '仅查看本次误差与覆盖，不据此提高推荐权重。' },
};

export function readKronosEvaluation(text, snapshot) {
  requireValue(snapshot?.id && snapshot.request && snapshot.response, '请先选择已导入的预测快照');
  const envelope = parseResearchJson(text);
  requireValue(typeof envelope?.payload === 'string' && fingerprint(envelope.payload_sha256)
    && hash(envelope.payload) === envelope.payload_sha256, '评价报告checksum不一致');
  const body = parseResearchJson(envelope.payload), inputs = body?.inputs, result = body?.result;
  requireValue(body?.schema_version === 'hengce.quant.kronos-local-evaluation.v2', '评价报告版本不支持，请用当前工具重新生成v2报告');
  requireValue(inputs?.snapshot_sha256 === snapshot.id && inputs.request_sha256 === snapshot.body.request_sha256, '评价报告不属于所选预测快照');
  requireValue(inputs.implementation && ['research_kronos_history.py', 'research_kronos_contract.py', 'research_calibration.py', 'register_research_protocol.py']
    .every((name) => fingerprint(inputs.implementation[name])), '评价实现身份缺失');
  requireValue(result?.trust_status === 'LOCAL_UNATTESTED' && result.actual_source_status === 'EXTERNAL_UNVERIFIED'
    && result.research_only === true && result.forward_evidence_allowed === false && result.formal_allowed === false && result.buy_allowed === false,
  '本地研究评价不得声明真实前向或正式买入资格');
  const receiptMembers = {}, receipt = parseResearchJson(body.receipt_json, receiptMembers), record = receipt?.record;
  requireValue(record && hash(receiptMembers.record || '') === receipt.record_sha256 && receipt.record_sha256 === inputs.receipt_sha256, '接收回执checksum不一致');
  requireValue(record.schema_version === 'hengce.quant.kronos-local-receipt.v1' && Number.isSafeInteger(record.sequence) && record.sequence > 0
    && fingerprint(record.previous_sha256) && (record.prior_same_request_sha256 === null || fingerprint(record.prior_same_request_sha256)), '接收回执序号/链身份无效');
  requireValue(record.snapshot_sha256 === snapshot.id && record.request_sha256 === inputs.request_sha256 && record.security_id === snapshot.request.security_id
    && record.data_cutoff === snapshot.request.data_cutoff && record.declared_generated_at === snapshot.body.generated_at, '接收回执与原始快照不一致');
  requireValue(record.trust_status === 'LOCAL_UNATTESTED' && record.research_only === true && record.forward_evidence_allowed === false && record.formal_allowed === false, '接收回执权限边界错误');
  const received = instant(record.received_at), deadline = Date.parse(snapshot.request.prediction_dates[0] + 'T09:30:00+08:00');
  requireValue(instant(record.first_session_open) === deadline && received <= Date.now() + 300000, '接收时点/首预测日开盘时间无效');
  requireValue(record.timing_status === (received < deadline ? 'LOCAL_RECEIPT_BEFORE_FIRST_SESSION' : 'POSTHOC_LOCAL_RECEIPT')
    && result.receipt_timing_status === record.timing_status, '接收时序标记不一致');
  requireValue(typeof body.actuals_json === 'string' && hash(body.actuals_json) === inputs.actuals_sha256, '实际行情正文checksum不一致');
  const actuals = parseResearchJson(body.actuals_json), bars = parseResearchJson(body.actual_bars_json);
  const requestMembers = {}; parseResearchJson(snapshot.body.request_json, requestMembers);
  requireValue(actuals?.schema_version === 'hengce.quant.kronos-actuals.v1' && actuals.security_id === snapshot.request.security_id
    && actuals.adjust_type === 'forward' && actuals.volume_unit === 'SHARES' && actuals.amount_unit === 'CNY', '实际行情标的/复权/单位不一致');
  requireValue(actuals.input_bars_sha256 === hash(requestMembers.bars) && actuals.calendar_sha256 === hash(requestMembers.calendar_sessions), '实际行情未绑定原始输入与日历');
  requireValue(Array.isArray(bars) && bars.length >= 1 && bars.length <= 21 && same(bars, actuals.bars)
    && hash(body.actual_bars_json) === actuals.bars_sha256, '实际行情bars与原始字节指纹不一致');
  requireValue(typeof actuals.source_reference === 'string' && actuals.source_reference.trim(), '实际行情来源引用缺失');
  const asOf = result.as_of_completed_local_day, cutoff = actuals.completed_through;
  const local = new Date(Date.now() + 8 * 3600000);
  const completedNow = new Date(local.getTime() - (local.getUTCHours() < 15 ? 86400000 : 0)).toISOString().slice(0, 10);
  requireValue(dateValid(asOf) && dateValid(cutoff) && inputs.as_of_completed_local_day === asOf
    && result.completed_through === cutoff && cutoff <= asOf && asOf <= completedNow, '评价/行情截止日无效或尚未收盘');
  const byDate = new Map(), allowed = new Set([snapshot.request.data_cutoff, ...snapshot.request.prediction_dates]);
  bars.forEach((bar, index) => {
    requireValue(bar && dateValid(bar.date) && allowed.has(bar.date) && bar.date <= cutoff && (!index || bar.date > bars[index - 1].date), '实际行情日期重复/越界');
    requireValue(['open', 'high', 'low', 'close'].every((key) => finite(bar[key], true)) && ['volume', 'amount'].every((key) => finite(bar[key]))
      && bar.low <= Math.min(bar.open, bar.close) && bar.high >= Math.max(bar.open, bar.close), '实际行情OHLCV无效');
    byDate.set(bar.date, bar);
  });
  requireValue(same(byDate.get(snapshot.request.data_cutoff), snapshot.request.bars.at(-1)), '实际行情锚点已修订，不能混合复权口径');
  requireValue(Array.isArray(result.horizons) && result.horizons.length === 3, '评价必须完整保留T+5/10/20');
  const anchor = snapshot.request.bars.at(-1).close;
  const rows = [5, 10, 20].map((horizon, index) => {
    const stored = result.horizons[index], expected = snapshot.request.prediction_dates.slice(0, horizon), labelDate = expected.at(-1);
    const missing = expected.filter((date) => date <= cutoff && !byDate.has(date));
    const unavailable = expected.filter((date) => date <= asOf && !byDate.has(date));
    let status = labelDate > asOf ? 'WAITING_CALENDAR_MATURITY' : 'WAITING_ACTUAL_DATA';
    const metrics = { actual_return_pct: null, median_error_pp: null, flat_baseline_error_pp: null, direction_match: null, p05_p95_contains_actual: null };
    if (labelDate <= cutoff) {
      status = missing.length ? 'MISSING_ACTUAL_BARS' : 'MATURE_DESCRIPTIVE_ONLY';
      if (!missing.length) {
        const actual = byDate.get(labelDate).close, prices = snapshot.response.paths.map((path) => path[horizon - 1].close);
        const actualReturn = (actual - anchor) / anchor * 100, predictedReturn = (quantile(prices, .5) - anchor) / anchor * 100;
        requireValue(Number.isFinite(actualReturn) && Number.isFinite(predictedReturn), '评价收益计算溢出');
        Object.assign(metrics, { actual_return_pct: actualReturn, median_error_pp: Math.abs(predictedReturn - actualReturn), flat_baseline_error_pp: Math.abs(actualReturn),
          direction_match: predictedReturn !== 0 && actualReturn !== 0 ? (predictedReturn > 0) === (actualReturn > 0) : null,
          p05_p95_contains_actual: quantile(prices, .05) <= actual && actual <= quantile(prices, .95) });
      }
    }
    requireValue(stored?.horizon === horizon && stored.label_date === labelDate && stored.expected_bars === horizon
      && stored.observed_bars === expected.filter((date) => byDate.has(date)).length && stored.calendar_mature === (labelDate <= asOf)
      && stored.status === status && same(stored.missing_completed_dates, missing) && same(stored.unavailable_mature_dates, unavailable), '评价日期、覆盖或成熟状态与原始来源不一致');
    for (const [key, value] of Object.entries(metrics)) requireValue(typeof value === 'number' ? close(stored[key], value) : stored[key] === value, '评价汇总与原始行情重算不一致');
    return { ...stored, ...metrics, meta: evaluationStatus[status] };
  });
  return { id: envelope.payload_sha256, snapshotId: snapshot.id, rows, asOf, historicalReport: asOf < completedNow, completedThrough: cutoff, receivedAt: record.received_at,
    receiptTiming: record.timing_status, sourceReference: actuals.source_reference, researchOnly: true, forwardEvidenceAllowed: false, formalAllowed: false, buyAllowed: false,
    verification: 'CONTENT_AND_RECOMPUTATION_ONLY' };
}
