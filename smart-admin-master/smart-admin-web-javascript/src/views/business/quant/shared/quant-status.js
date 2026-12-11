const valueOf = (mapping, value, fallback) => mapping[value] || fallback;

const ACTION_TEXT = Object.freeze({
  RESEARCH_READY: '可重点研究', WATCH_WAIT: '观察等待', EVIDENCE_BLOCKED: '证据不足',
  RISK_BLOCKED: '风险阻断', DATA_BLOCKED: '数据待确认',
});
const ACTION_COLOR = Object.freeze({
  RESEARCH_READY: 'green', WATCH_WAIT: 'blue', EVIDENCE_BLOCKED: 'orange',
  RISK_BLOCKED: 'red', DATA_BLOCKED: 'default',
});
const CROSS_SECTION_TEXT = Object.freeze({
  AVAILABLE: '全市场有效', LOCAL_SAMPLE: '本地样本', SMALL_SAMPLE: '小样本回退',
  INDUSTRY_MISSING: '行业缺失', TYPE_FALLBACK: '同类不足',
});
const DRIFT_TEXT = Object.freeze({ STABLE: '稳定', WATCH: '观察', ALERT: '预警', INSUFFICIENT: '样本不足' });

const VALIDATION_TEXT = Object.freeze({
  UNVALIDATED: '未验证', VALIDATING: '滚动验证中', FAILED: '滚动验证失败（禁止启用）',
  READY_FOR_PAPER: '可进入模拟盘', PAPER_VALIDATED: '模拟验证通过',
  LEGACY_ACTIVE: '历史启用版本', DEMOTED: '已正式降级',
});
const VALIDATION_COLOR = Object.freeze({
  UNVALIDATED: 'default', VALIDATING: 'processing', FAILED: 'error', READY_FOR_PAPER: 'processing',
  PAPER_VALIDATED: 'success', LEGACY_ACTIVE: 'warning', DEMOTED: 'red',
});
const GOVERNANCE_COLOR = Object.freeze({
  DRAFT: 'default', HISTORICAL_VALIDATING: 'processing', HISTORICAL_FAILED: 'red', WAITING_FORWARD: 'gold',
  FORWARD_OBSERVING: 'blue', PENDING_REVIEW: 'purple', FORWARD_BLOCKED: 'red', EVIDENCE_INVALID: 'orange',
  REJECTED: 'red', LIMITED_TRIAL_APPROVED: 'cyan', READY_FOR_PROMOTION: 'green', PROMOTED: 'green', DEMOTED: 'red',
});
const FACTOR_DIAGNOSTIC_TEXT = Object.freeze({
  POSITIVE: '正向', INEFFECTIVE: '无效/不稳定', REVERSED: '反向', INSUFFICIENT: '样本不足',
  CONSISTENT_POSITIVE: '持续正向', MIXED: '方向混合', NEGATIVE: '持续负向',
});
const FACTOR_DIAGNOSTIC_COLOR = Object.freeze({
  POSITIVE: 'green', INEFFECTIVE: 'orange', REVERSED: 'red', INSUFFICIENT: 'default',
  CONSISTENT_POSITIVE: 'green', MIXED: 'orange', NEGATIVE: 'red',
});

export function actionStatusText(value) { return valueOf(ACTION_TEXT, value, '待判断'); }
export function actionStatusColor(value) { return valueOf(ACTION_COLOR, value, 'default'); }
export function buyBlockNextStep(code) {
  if (code === 'GATE_UNAVAILABLE') return '检查风险门禁服务状态，恢复后重新扫描';
  if (code === 'RESEARCH_CONFIG' || code === 'EVIDENCE_UNQUALIFIED') return '查看同版本验证证据，满足门槛后再复核';
  if (code === 'RISK_GATE_CLOSED') return '到运行监控查看风险门禁原因';
  if (code === 'CROSS_SECTION_UNAVAILABLE') return '核对本地行情覆盖与行业横截面';
  if (['NO_TRADE', 'LIMIT_UP_CLOSED', 'LIMIT_DOWN_CLOSED', 'PRICE_DEVIATED', 'CORPORATE_ACTION_RISK', 'POSITION_ONLY'].includes(code)) return '查看K线、可交易性与公司行为证据';
  return '阻断原因未识别，请核对完整证据并保持观察';
}
export function crossSectionStatusText(value) { return valueOf(CROSS_SECTION_TEXT, value, '待计算'); }
export function crossSectionStatusColor(value) {
  return value === 'AVAILABLE' ? 'green' : value === 'LOCAL_SAMPLE' ? 'blue' : value === 'SMALL_SAMPLE' ? 'orange' : 'default';
}
export function driftStatusText(value) { return valueOf(DRIFT_TEXT, value, '待判断'); }
export function driftStatusColor(value) { return valueOf({ STABLE: 'green', WATCH: 'orange', ALERT: 'red', INSUFFICIENT: 'default' }, value, 'default'); }

export function validationLabel(value) { return valueOf(VALIDATION_TEXT, value, '未验证'); }
export function validationColor(value) { return valueOf(VALIDATION_COLOR, value, 'default'); }
export function governanceColor(value) { return valueOf(GOVERNANCE_COLOR, value, 'default'); }
export function validationGateLabel(qualified, status) {
  if (qualified) return '通过';
  if (status === 'INSUFFICIENT_DATA') return '数据不足';
  return status === 'MISSING' || !status ? '缺少结果' : '未通过';
}
export function canActivateStrategyVersion(record) {
  return Boolean(record && !record.activeFlag && record.activationAllowed && record.validationStatus === 'PAPER_VALIDATED');
}

export function formalCandidateAllowed(readiness) {
  return Boolean(readiness
    && readiness.status === 'FORMAL_READY'
    && readiness.formalRecommendationAllowed === true);
}

export function formalCandidateSnapshotAllowed(readiness, pool) {
  const readinessVersion = Number(readiness?.strategyVersionId);
  const poolVersion = Number(pool?.strategyVersionId);
  return formalCandidateAllowed(readiness)
    && Boolean(pool?.generatedTime && readiness?.dataDate && pool?.quoteDate)
    && Number.isSafeInteger(readinessVersion) && readinessVersion > 0
    && Number.isSafeInteger(poolVersion) && poolVersion === readinessVersion
    && String(pool.quoteDate) === String(readiness.dataDate);
}

export function buyGateDisplay(allowed, { hasResult = false, loading = false, failed = false, formalAllowed = false, parentAllowed = true } = {}) {
  if (loading || failed || !hasResult || allowed == null || parentAllowed == null) {
    return { label: '待检查', color: 'default', tip: failed ? '本次扫描失败；保留的是上一次结果，请重新扫描' : '等待扫描及买入门禁结果' };
  }
  if (allowed !== true || parentAllowed !== true || !formalAllowed) {
    return { label: '仅观察', color: 'orange', tip: '当前结果仅供研究观察，不作为新增买入许可' };
  }
  return { label: '门禁通过', color: 'green', tip: '当前门禁通过；仍需核对单只标的可成交性与组合风险' };
}

export function closeConfirmationManualRunAllowed(startupCheck) {
  return Boolean(startupCheck
    && startupCheck.status === 'MISSED_RUN'
    && startupCheck.manualRunAllowed === true);
}

export function paperMatchAllowed(account, preflight) {
  return Boolean(account?.accountId && preflight?.matchAllowed === true);
}

export async function runPreservingRequest(loader, previousValue, errorMessage) {
  try {
    const response = await loader();
    return { ok: true, data: response?.data ?? {}, message: '', cause: null };
  } catch (cause) {
    return { ok: false, data: previousValue, message: errorMessage, cause };
  }
}

export function normalizePaginationChange(pagination, defaultPage = 1, defaultPageSize = 10) {
  const positiveInteger = (value, fallback) => {
    const number = Number(value);
    return Number.isInteger(number) && number > 0 ? number : fallback;
  };
  return {
    page: positiveInteger(pagination?.current, defaultPage),
    pageSize: positiveInteger(pagination?.pageSize, defaultPageSize),
  };
}

export function validateReviewAttribution(outcome, reasonCodes) {
  if (['INCORRECT', 'MISSED'].includes(outcome) && !(reasonCodes || []).length) {
    return '错误推荐或漏选至少选择一个主要原因';
  }
  return '';
}

export function validateReviewComment(value, minimumLength = 10) {
  const comment = String(value || '').trim();
  return comment.length >= minimumLength ? '' : `请填写至少${minimumLength}个字符的模拟验证结论`;
}

export function backgroundTaskAlertType(status) {
  return valueOf({ RUNNING: 'info', TIMEOUT: 'warning', PAUSED: 'warning', PARTIAL_SUCCESS: 'warning', FAILED: 'error', SUCCESS: 'success' }, status, 'info');
}

export function backgroundTaskStatusText(status) {
  return valueOf({
    IDLE: '任务未运行', RUNNING: '任务运行中', TIMEOUT: '任务运行超时',
    PAUSED: '任务已暂停', PARTIAL_SUCCESS: '任务部分完成', FAILED: '任务执行失败', SUCCESS: '任务已完成',
  }, status, '任务状态');
}

export function backgroundTaskTagColor(status) {
  return valueOf({
    RUNNING: 'processing', TIMEOUT: 'warning', PAUSED: 'warning', PARTIAL_SUCCESS: 'warning', FAILED: 'error', SUCCESS: 'success',
  }, status, 'default');
}

export function factorDiagnosticLabel(value) { return valueOf(FACTOR_DIAGNOSTIC_TEXT, value, '待确认'); }
export function factorDiagnosticColor(value) { return valueOf(FACTOR_DIAGNOSTIC_COLOR, value, 'default'); }
export function factorDirectionConsistencyLabel(value) {
  return valueOf({
    CONSISTENT_POSITIVE: '长短期同为正向', CONSISTENT_NEGATIVE: '长短期同为反向',
    DIVERGED: '长短期方向相反', WEAK: '至少一个窗口接近零', INSUFFICIENT: '窗口样本不足',
  }, value, '旧批次未计算');
}
export function factorAblationLabel(value) {
  return valueOf({ REMOVAL_HURTS: '移除后变差', REMOVAL_IMPROVES: '移除后改善', NEUTRAL: '近似中性', INSUFFICIENT: '样本不足' }, value, '待确认');
}
export function factorAblationColor(value) {
  return valueOf({ REMOVAL_HURTS: 'green', REMOVAL_IMPROVES: 'red', NEUTRAL: 'orange', INSUFFICIENT: 'default' }, value, 'default');
}
