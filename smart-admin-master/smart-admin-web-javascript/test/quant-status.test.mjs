import test from 'node:test';
import assert from 'node:assert/strict';

import { decryptData, encryptData } from '../src/lib/encrypt.js';
import { cloneDeep, isEmpty, isNull } from '../src/utils/lodash-lite.js';

import {
  actionStatusText,
  buyBlockNextStep,
  backgroundTaskAlertType,
  backgroundTaskStatusText,
  backgroundTaskTagColor,
  canActivateStrategyVersion,
  closeConfirmationManualRunAllowed,
  factorAblationColor,
  factorDiagnosticLabel,
  factorDirectionConsistencyLabel,
  formalCandidateAllowed,
  formalCandidateSnapshotAllowed,
  buyGateDisplay,
  normalizePaginationChange,
  paperMatchAllowed,
  runPreservingRequest,
  validateReviewAttribution,
  validateReviewComment,
  validationGateLabel,
  validationLabel,
} from '../src/views/business/quant/shared/quant-status.js';

test('候选行动状态使用明确文案并安全降级', () => {
  assert.equal(actionStatusText('RESEARCH_READY'), '可重点研究');
  assert.equal(actionStatusText('RISK_BLOCKED'), '风险阻断');
  assert.equal(actionStatusText('UNKNOWN'), '待判断');
  assert.match(buyBlockNextStep('GATE_UNAVAILABLE'), /风险门禁/);
  assert.match(buyBlockNextStep('EVIDENCE_UNQUALIFIED'), /验证证据/);
  assert.match(buyBlockNextStep('NO_TRADE'), /可交易性/);
  assert.match(buyBlockNextStep('UNKNOWN'), /保持观察/);
});

test('策略版本只有完成模拟验证且后端允许时才能正式启用', () => {
  const ready = { activeFlag: false, activationAllowed: true, validationStatus: 'PAPER_VALIDATED' };
  assert.equal(canActivateStrategyVersion(ready), true);
  assert.equal(canActivateStrategyVersion({ ...ready, validationStatus: 'READY_FOR_PAPER' }), false);
  assert.equal(canActivateStrategyVersion({ ...ready, activationAllowed: false }), false);
  assert.equal(canActivateStrategyVersion({ ...ready, activeFlag: true }), false);
  assert.equal(canActivateStrategyVersion(null), false);
});

test('正式候选展示要求状态与后端许可同时满足', () => {
  assert.equal(formalCandidateAllowed({ status: 'FORMAL_READY', formalRecommendationAllowed: true }), true);
  assert.equal(formalCandidateAllowed({ status: 'WAITING_VALIDATION', formalRecommendationAllowed: true }), false);
  assert.equal(formalCandidateAllowed({ status: 'FORMAL_READY', formalRecommendationAllowed: false }), false);
});

test('正式候选列表必须绑定当前就绪的数据日和策略版本', () => {
  const readiness = { status: 'FORMAL_READY', formalRecommendationAllowed: true, dataDate: '2026-12-10', strategyVersionId: 213 };
  const pool = { generatedTime: '2026-12-11 09:00:00', quoteDate: '2026-12-10', strategyVersionId: 213 };
  assert.equal(formalCandidateSnapshotAllowed(readiness, pool), true);
  assert.equal(formalCandidateSnapshotAllowed(readiness, { ...pool, quoteDate: '2026-12-09' }), false);
  assert.equal(formalCandidateSnapshotAllowed(readiness, { ...pool, strategyVersionId: 212 }), false);
  assert.equal(formalCandidateSnapshotAllowed(readiness, { ...pool, strategyVersionId: null }), false);
  assert.equal(formalCandidateSnapshotAllowed(readiness, { ...pool, generatedTime: '' }), false);
  assert.equal(formalCandidateSnapshotAllowed({ ...readiness, dataDate: null }, pool), false);
  assert.equal(formalCandidateSnapshotAllowed({ ...readiness, status: 'WAITING_DATA' }, pool), false);
  assert.equal(buyGateDisplay(true, { hasResult: true, formalAllowed: formalCandidateSnapshotAllowed(readiness, { ...pool, quoteDate: '2026-12-09' }) }).label, '仅观察');
});

test('买入门禁在空值、加载和失败时不显示允许，研究结果仅观察', () => {
  const ready = { hasResult: true, formalAllowed: true };
  assert.equal(buyGateDisplay(null, ready).label, '待检查');
  assert.equal(buyGateDisplay(true, { ...ready, loading: true }).label, '待检查');
  assert.equal(buyGateDisplay(true, { ...ready, failed: true }).label, '待检查');
  assert.equal(buyGateDisplay(true, { ...ready, hasResult: false }).label, '待检查');
  assert.equal(buyGateDisplay(true, { ...ready, formalAllowed: false }).label, '仅观察');
  assert.equal(buyGateDisplay(true, { ...ready, parentAllowed: false }).label, '仅观察');
  assert.equal(buyGateDisplay(true, { ...ready, parentAllowed: null }).label, '待检查');
  assert.equal(buyGateDisplay(false, ready).label, '仅观察');
  assert.equal(buyGateDisplay(true, ready).label, '门禁通过');
});

test('收盘漏跑补跑入口只在预检明确允许时出现', () => {
  assert.equal(closeConfirmationManualRunAllowed({ status: 'MISSED_RUN', manualRunAllowed: true }), true);
  assert.equal(closeConfirmationManualRunAllowed({ status: 'CHECK_FAILED', manualRunAllowed: true }), false);
  assert.equal(closeConfirmationManualRunAllowed({ status: 'MISSED_RUN', manualRunAllowed: false }), false);
});

test('模拟撮合在预检未返回或明确阻断时失败关闭', () => {
  assert.equal(paperMatchAllowed({ accountId: 1 }, { matchAllowed: true }), true);
  assert.equal(paperMatchAllowed({ accountId: 1 }, null), false);
  assert.equal(paperMatchAllowed({ accountId: 1 }, { matchAllowed: false }), false);
  assert.equal(paperMatchAllowed(null, { matchAllowed: true }), false);
});

test('验证门禁区分通过、数据不足、缺少结果和验证失败', () => {
  assert.equal(validationGateLabel(true, 'MISSING'), '通过');
  assert.equal(validationGateLabel(false, 'INSUFFICIENT_DATA'), '数据不足');
  assert.equal(validationGateLabel(false, 'MISSING'), '缺少结果');
  assert.equal(validationGateLabel(false, 'FAILED'), '未通过');
  assert.equal(validationLabel('FAILED'), '滚动验证失败（禁止启用）');
});

test('因子诊断与消融状态不把风险结果包装成正向', () => {
  assert.equal(factorDiagnosticLabel('REVERSED'), '反向');
  assert.equal(factorDirectionConsistencyLabel('DIVERGED'), '长短期方向相反');
  assert.equal(factorAblationColor('REMOVAL_IMPROVES'), 'red');
  assert.equal(factorDiagnosticLabel('UNKNOWN'), '待确认');
});

test('接口失败时保留上一次有效数据并返回可展示错误', async () => {
  const previous = [{ versionId: 7, versionName: '当前列表' }];
  const result = await runPreservingRequest(
    async () => { throw new Error('network timeout'); },
    previous,
    '加载失败，已保留当前列表',
  );
  assert.equal(result.ok, false);
  assert.equal(result.data, previous);
  assert.equal(result.message, '加载失败，已保留当前列表');
  assert.match(result.cause.message, /timeout/);
});

test('接口成功时使用新数据且兼容空响应体', async () => {
  const loaded = await runPreservingRequest(async () => ({ data: [1, 2] }), [9], '失败');
  const empty = await runPreservingRequest(async () => ({}), [9], '失败');
  assert.deepEqual(loaded.data, [1, 2]);
  assert.deepEqual(empty.data, {});
});

test('分页变化只接受正整数并对异常值安全回退', () => {
  assert.deepEqual(normalizePaginationChange({ current: 3, pageSize: 20 }, 1, 5), { page: 3, pageSize: 20 });
  assert.deepEqual(normalizePaginationChange({ current: 0, pageSize: 'bad' }, 1, 5), { page: 1, pageSize: 5 });
  assert.deepEqual(normalizePaginationChange(null, 2, 10), { page: 2, pageSize: 10 });
});

test('复盘归因要求错误推荐和漏选必须选择原因', () => {
  assert.equal(validateReviewAttribution('INCORRECT', []), '错误推荐或漏选至少选择一个主要原因');
  assert.equal(validateReviewAttribution('MISSED', null), '错误推荐或漏选至少选择一个主要原因');
  assert.equal(validateReviewAttribution('INCORRECT', ['DATA_QUALITY']), '');
  assert.equal(validateReviewAttribution('CORRECT', []), '');
});

test('策略模拟验证结论去除空格后至少十个字符', () => {
  assert.equal(validateReviewComment('  太短  '), '请填写至少10个字符的模拟验证结论');
  assert.equal(validateReviewComment('模拟验证结论符合预期，可以继续观察'), '');
});

test('SM4 依赖升级后仍能保持现有加解密协议往返一致', () => {
  const text = 'hengce-login-payload-20261029';
  const object = { username: 'admin', nonce: 1024 };
  assert.equal(decryptData(encryptData(text)), text);
  assert.deepEqual(JSON.parse(decryptData(encryptData(object))), object);
});

test('后台长任务状态明确区分运行、超时、暂停和失败', () => {
  assert.equal(backgroundTaskAlertType('RUNNING'), 'info');
  assert.equal(backgroundTaskAlertType('TIMEOUT'), 'warning');
  assert.equal(backgroundTaskAlertType('PAUSED'), 'warning');
  assert.equal(backgroundTaskAlertType('FAILED'), 'error');
  assert.equal(backgroundTaskStatusText('TIMEOUT'), '任务运行超时');
  assert.equal(backgroundTaskStatusText('SUCCESS'), '任务已完成');
  assert.equal(backgroundTaskTagColor('RUNNING'), 'processing');
  assert.equal(backgroundTaskTagColor('PAUSED'), 'warning');
  assert.equal(backgroundTaskStatusText('UNKNOWN'), '任务状态');
});

test('首屏轻量工具保持菜单与页签所需的 Lodash 兼容行为', () => {
  assert.equal(isEmpty(null), true);
  assert.equal(isEmpty([]), true);
  assert.equal(isEmpty({ menuId: 1 }), false);
  assert.equal(isNull(null), true);
  const source = { route: { name: 'home' }, children: [{ id: 1 }] };
  const cloned = cloneDeep(source);
  cloned.route.name = 'decision';
  cloned.children[0].id = 2;
  assert.equal(source.route.name, 'home');
  assert.equal(source.children[0].id, 1);
});
