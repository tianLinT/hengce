import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import CryptoJS from 'crypto-js';
import { readKronosSnapshot, bindKronosSnapshot, kronosDirectionComparison } from '../src/views/business/quant/components/kronos-offline-result.js';

const fixtureText = readFileSync(new URL('./fixtures/kronos-snapshot.synthetic.json', import.meta.url), 'utf8');
const hash = (value) => CryptoJS.SHA256(value).toString();
function reseal(mutate = () => {}, bodyMutate = () => {}) {
  const envelope = JSON.parse(fixtureText), body = JSON.parse(envelope.payload);
  const request = JSON.parse(body.request_json), response = JSON.parse(body.response_json);
  mutate(request, response);
  body.request_json = JSON.stringify(request);
  body.request_sha256 = hash(body.request_json);
  response.request_sha256 = body.request_sha256;
  body.response_json = JSON.stringify(response);
  body.response_sha256 = hash(body.response_json);
  bodyMutate(body);
  envelope.payload = JSON.stringify(body);
  envelope.payload_sha256 = hash(envelope.payload);
  return JSON.stringify(envelope);
}
function context(snapshot) {
  return { securityId: snapshot.request.security_id, mode: 'history', period: 'day', adjustType: 'forward', sourceMatches: true,
    rows: snapshot.request.bars.map((row) => ({ tradeDate: row.date, openPrice: row.open, highPrice: row.high, lowPrice: row.low, closePrice: row.close, volume: row.volume, amount: row.amount })) };
}

test('Python封存夹具可在前端校验，路径分位保留且零中位收益不变负', () => {
  const snapshot = readKronosSnapshot(fixtureText);
  assert.equal(snapshot.response.paths.length, 2);
  assert.equal(snapshot.projection.length, 20);
  assert.equal(snapshot.projection[0].median, 10);
  assert.equal(snapshot.summaries[2].medianPct, 0);
  assert.ok(snapshot.summaries[2].p05Pct < 0);
  assert.ok(snapshot.summaries[2].p95Pct > 0);
  assert.equal(snapshot.summaries[2].sampleUpFraction, .5);
  assert.equal(snapshot.formalAllowed, false);
  assert.equal(snapshot.body.source_status, 'EXTERNAL_UNVERIFIED');
});

test('离线快照拦截正文、请求响应指纹和重复JSON字段', () => {
  const envelope = JSON.parse(fixtureText);
  envelope.payload += ' ';
  assert.throws(() => readKronosSnapshot(JSON.stringify(envelope)), /checksum/);
  assert.throws(() => readKronosSnapshot(reseal(() => {}, (body) => { body.request_json += ' '; })), /checksum/);
  const duplicate = fixtureText.replace('"schema_version":', '"schema_version":"other","schema_version":');
  assert.throws(() => readKronosSnapshot(duplicate), /重复字段/);
});

test('离线快照重新封存后仍拒绝均值替代原路径和错误未来日历', () => {
  assert.throws(() => readKronosSnapshot(reseal((request, response) => { response.paths.pop(); })), /原始路径/);
  assert.throws(() => readKronosSnapshot(reseal((request) => { request.prediction_dates[0] = request.data_cutoff; })), /20个交易日/);
  assert.throws(() => readKronosSnapshot(reseal((request, response) => { response.paths[0][0].volume = null; })), /OHLCV/);
  assert.throws(() => readKronosSnapshot(reseal((request) => { request.bars[0].high = 1; })), /OHLC价格/);
});

test('离线来源声明、模型身份、时区和未认证边界不允许放宽', () => {
  assert.throws(() => readKronosSnapshot(reseal(() => {}, (body) => { body.formal_allowed = true; })), /仅允许/);
  assert.throws(() => readKronosSnapshot(reseal(() => {}, (body) => { body.model_training = 'FINETUNED'; })), /仅允许/);
  assert.throws(() => readKronosSnapshot(reseal(() => {}, (body) => { body.generated_at = '2024-04-01T18:00:00'; })), /生成时间/);
  assert.throws(() => readKronosSnapshot(reseal(() => {}, (body) => { body.generated_at = '2099-04-01T18:00:00Z'; })), /生成时间/);
  assert.throws(() => readKronosSnapshot(reseal((request) => { request.weights_sha256 = ''; })), /模型/);
});

test('图表绑定逐根页面OHLCV，切换标的周期复权或行情修订即失配', () => {
  const snapshot = readKronosSnapshot(fixtureText), current = context(snapshot);
  assert.equal(bindKronosSnapshot(snapshot, current).matched, true);
  for (const patch of [{ securityId: 2 }, { period: 'week' }, { mode: 'minute' }, { adjustType: 'none' }, { sourceMatches: false }, { loading: true }]) {
    assert.equal(bindKronosSnapshot(snapshot, { ...current, ...patch }).matched, false);
  }
  current.rows[5].amount += 1;
  assert.match(bindKronosSnapshot(snapshot, current).reason, /OHLCV/);
  current.rows.push({ ...current.rows.at(-1), tradeDate: '2099-01-01' });
  assert.match(bindKronosSnapshot(snapshot, current).reason, /截止日/);
});

test('仅同截止形态比较方向，不把一致或中性结论提升为概率', () => {
  const snapshot = readKronosSnapshot(reseal((request, response) => { response.paths[0] = structuredClone(response.paths[1]); }));
  const analysis = { latestTradeDate: snapshot.request.data_cutoff, direction: 'BULLISH' };
  assert.match(kronosDirectionComparison(snapshot, analysis, true).label, /方向一致/);
  assert.match(kronosDirectionComparison(snapshot, { ...analysis, direction: 'BEARISH' }, true).label, /分歧/);
  assert.equal(kronosDirectionComparison(snapshot, analysis, false), null);
  assert.equal(kronosDirectionComparison(snapshot, { ...analysis, latestTradeDate: '2020-01-01' }, true), null);
  assert.equal(kronosDirectionComparison(snapshot, { ...analysis, status: 'INSUFFICIENT_DATA' }, true), null);
  const balanced = readKronosSnapshot(fixtureText);
  assert.equal(kronosDirectionComparison(balanced, analysis, true).label, '方向不明确');
});
