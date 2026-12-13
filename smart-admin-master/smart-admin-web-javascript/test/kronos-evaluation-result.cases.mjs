import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import CryptoJS from 'crypto-js';
import { readKronosSnapshot } from '../src/views/business/quant/components/kronos-offline-result.js';
import { readKronosEvaluation } from '../src/views/business/quant/components/kronos-evaluation-result.js';

const fixture = (name) => readFileSync(new URL(`./fixtures/${name}.synthetic.json`, import.meta.url), 'utf8');
const snapshot = readKronosSnapshot(fixture('kronos-snapshot'));
const partial = fixture('kronos-evaluation'), complete = fixture('kronos-evaluation-complete');
const hash = (value) => CryptoJS.SHA256(value).toString();
function reseal(mutate, original = partial) {
  const envelope = JSON.parse(original), body = JSON.parse(envelope.payload);
  mutate(body); envelope.payload = JSON.stringify(body); envelope.payload_sha256 = hash(envelope.payload);
  return JSON.stringify(envelope);
}
function changeActuals(body, mutate) {
  const actuals = JSON.parse(body.actuals_json);
  mutate(actuals); body.actual_bars_json = JSON.stringify(actuals.bars); actuals.bars_sha256 = hash(body.actual_bars_json);
  body.actuals_json = JSON.stringify(actuals); body.inputs.actuals_sha256 = hash(body.actuals_json);
}

test('Python v2评价在前端按原始行情重算，三种成熟状态与空值保持一致', () => {
  const result = readKronosEvaluation(partial, snapshot);
  assert.deepEqual(result.rows.map((row) => row.status), ['MATURE_DESCRIPTIVE_ONLY', 'MISSING_ACTUAL_BARS', 'WAITING_CALENDAR_MATURITY']);
  assert.equal(result.rows[0].actual_return_pct, 10);
  assert.equal(result.rows[0].direction_match, null);
  assert.equal(result.rows[1].median_error_pp, null);
  assert.equal(result.rows[2].expected_bars, 20);
  assert.equal(result.receiptTiming, 'POSTHOC_LOCAL_RECEIPT');
  assert.equal(result.forwardEvidenceAllowed, false);
  assert.equal(result.historicalReport, true);
  assert.match(result.rows[2].meta.label, /报告时/);
});

test('完整评价保留浮点原始字节指纹、持平基准和未认证边界', () => {
  const result = readKronosEvaluation(complete, snapshot);
  assert.ok(result.rows.every((row) => row.status === 'MATURE_DESCRIPTIVE_ONLY'));
  assert.ok(result.rows.every((row) => row.median_error_pp === 10 && row.flat_baseline_error_pp === 10));
  assert.equal(result.formalAllowed, false);
  assert.equal(result.buyAllowed, false);
  assert.equal(result.verification, 'CONTENT_AND_RECOMPUTATION_ONLY');
});

test('评价报告拒绝指纹损坏、错快照和旧版本', () => {
  const envelope = JSON.parse(partial); envelope.payload += ' ';
  assert.throws(() => readKronosEvaluation(JSON.stringify(envelope), snapshot), /checksum/);
  assert.throws(() => readKronosEvaluation(partial, { ...snapshot, id: '0'.repeat(64) }), /不属于所选/);
  assert.throws(() => readKronosEvaluation(reseal((body) => { body.schema_version = 'hengce.quant.kronos-local-evaluation.v1'; }), snapshot), /v2/);
});

test('重新封存也不能把缺K和未知结果手改成成熟或零误差', () => {
  assert.throws(() => readKronosEvaluation(reseal((body) => { body.result.horizons[1].status = 'MATURE_DESCRIPTIVE_ONLY'; }), snapshot), /成熟状态/);
  assert.throws(() => readKronosEvaluation(reseal((body) => { body.result.horizons[1].median_error_pp = 0; }), snapshot), /重算不一致/);
  assert.throws(() => readKronosEvaluation(reseal((body) => { body.result.horizons[0].actual_return_pct = 30; }), snapshot), /重算不一致/);
  assert.throws(() => readKronosEvaluation(reseal((body) => { body.result.horizons.pop(); }), snapshot), /完整保留/);
});

test('实际行情来源和锚点改写后即使重算hash也不能混用口径', () => {
  assert.throws(() => readKronosEvaluation(reseal((body) => changeActuals(body, (actuals) => { actuals.volume_unit = 'LOTS'; })), snapshot), /单位/);
  assert.throws(() => readKronosEvaluation(reseal((body) => changeActuals(body, (actuals) => { actuals.bars[0].amount += 1; })), snapshot), /锚点/);
  assert.throws(() => readKronosEvaluation(reseal((body) => changeActuals(body, (actuals) => { actuals.bars[2].date = actuals.bars[1].date; })), snapshot), /日期重复/);
  assert.throws(() => readKronosEvaluation(reseal((body) => { body.inputs.actuals_sha256 = '0'.repeat(64); }), snapshot), /实际行情正文checksum/);
});

test('本地报告和单份回执均不能提升真实前向资格，未来评价日期拒绝', () => {
  assert.throws(() => readKronosEvaluation(reseal((body) => { body.result.forward_evidence_allowed = true; }), snapshot), /真实前向/);
  assert.throws(() => readKronosEvaluation(reseal((body) => {
    const receipt = JSON.parse(body.receipt_json); receipt.record.forward_evidence_allowed = true;
    receipt.record_sha256 = hash(JSON.stringify(receipt.record)); body.receipt_json = JSON.stringify(receipt); body.inputs.receipt_sha256 = receipt.record_sha256;
  }), snapshot), /权限边界/);
  assert.throws(() => readKronosEvaluation(reseal((body) => { body.result.as_of_completed_local_day = '2099-01-01'; body.inputs.as_of_completed_local_day = '2099-01-01'; }), snapshot), /截止日/);
});

test('嵌套回执重复字段即使外层重封也拒绝', () => {
  assert.throws(() => readKronosEvaluation(reseal((body) => { body.receipt_json = body.receipt_json.replace('"record_sha256":', '"record_sha256":"other","record_sha256":'); }), snapshot), /重复字段/);
});
