package net.lab1024.sa.admin.module.business.quant.monitor.service;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantStrategyVersionDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.CandidateForwardValidationVO;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantCandidateForwardValidationService;
import net.lab1024.sa.admin.module.business.quant.decision.service.QuantStrategyVersionService;
import net.lab1024.sa.admin.module.business.quant.market.client.AkshareMarketDataClient;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataSourceHealthService;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantDataSourceRepresentativeProbeService;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantStrategyVersionEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.dao.QuantAlertEventDao;
import net.lab1024.sa.admin.module.business.quant.monitor.dao.QuantMonitorAuditDao;
import net.lab1024.sa.admin.module.business.quant.monitor.dao.QuantMonitorPolicyDao;
import net.lab1024.sa.admin.module.business.quant.monitor.dao.QuantMonitorReportDao;
import net.lab1024.sa.admin.module.business.quant.monitor.dao.QuantStrategyLifecycleDao;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantAlertEventEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantMonitorAuditEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantMonitorPolicyEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantMonitorReportEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.entity.QuantStrategyLifecycleEntity;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.form.AlertAcknowledgeForm;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.form.MonitorPolicySaveForm;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.form.MonitorReportGenerateForm;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.form.StrategyStateChangeForm;
import net.lab1024.sa.admin.module.business.quant.monitor.domain.vo.QuantMonitorOverviewVO;
import net.lab1024.sa.admin.module.business.quant.strategy.dao.QuantStrategyDao;
import net.lab1024.sa.admin.module.business.quant.strategy.domain.entity.QuantStrategyEntity;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import net.lab1024.sa.base.common.util.SmartBeanUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class QuantMonitorService {

    private static final List<String> STATES = Arrays.asList("TESTING", "PAPER", "ACTIVE", "PAUSED", "RETIRED");
    private static final int LIFECYCLE_SYNC_COOLDOWN_SECONDS = 60;
    private static final int ALERT_SYNC_COOLDOWN_SECONDS = 30;

    @Resource private QuantRiskGateService riskGateService;
    @Resource private QuantMonitorPolicyDao policyDao;
    @Resource private QuantStrategyLifecycleDao lifecycleDao;
    @Resource private QuantAlertEventDao alertDao;
    @Resource private QuantMonitorAuditDao auditDao;
    @Resource private QuantMonitorReportDao reportDao;
    @Resource private QuantStrategyVersionDao strategyVersionDao;
    @Resource private QuantStrategyDao strategyDao;
    @Resource private AkshareMarketDataClient akshareMarketDataClient;
    @Resource private QuantDataSourceHealthService dataSourceHealthService;
    @Resource private QuantDataSourceRepresentativeProbeService representativeProbeService;
    @Resource private QuantOpsHealthService opsHealthService;
    @Resource private QuantSyncDashboardService syncDashboardService;
    @Resource private QuantDataHealthSnapshotService dataHealthSnapshotService;
    @Resource private QuantCandidateForwardValidationService candidateForwardValidationService;

    /**
     * 监控页会被前端定时刷新。生命周期同步和门禁告警同步都属于写操作，
     * 无需每次只读刷新都重复执行；按用户短时限流，仍保留显式状态变更时的强制同步。
     */
    private final Map<Long, LocalDateTime> lifecycleSyncTimes = new ConcurrentHashMap<>();
    private final Map<Long, LocalDateTime> alertSyncTimes = new ConcurrentHashMap<>();

    public ResponseDTO<QuantMonitorOverviewVO> overview() {
        Long employeeId = currentEmployeeId();
        return ResponseDTO.ok(buildOverview(employeeId, true));
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<QuantMonitorOverviewVO> savePolicy(MonitorPolicySaveForm form) {
        Long employeeId = currentEmployeeId();
        QuantMonitorPolicyEntity policy = riskGateService.getOrCreatePolicy(employeeId);
        String before = JSON.toJSONString(policy);
        policy.setMaxStaleTradingDays(form.getMaxStaleTradingDays());
        policy.setMinCompleteRatioPct(form.getMinCompleteRatioPct());
        policy.setTaskFailureThreshold(form.getTaskFailureThreshold());
        policy.setMaxDailyLossPct(form.getMaxDailyLossPct());
        policy.setMaxDrawdownPct(form.getMaxDrawdownPct());
        policy.setMaxConsecutiveLosses(form.getMaxConsecutiveLosses());
        policy.setEnabledFlag(form.getEnabledFlag());
        policy.setUpdateTime(LocalDateTime.now());
        policyDao.updateById(policy);
        audit(employeeId, "POLICY_UPDATE", "MONITOR_POLICY", policy.getPolicyId(), before,
                JSON.toJSONString(policy), form.getOperationReason());
        return ResponseDTO.ok(buildOverview(employeeId, true));
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<QuantMonitorOverviewVO> changeStrategyState(StrategyStateChangeForm form) {
        Long employeeId = currentEmployeeId();
        String scope = form.getStrategyScope().toUpperCase();
        String state = form.getStrategyState().toUpperCase();
        if (!Arrays.asList("FACTOR_VERSION", "CUSTOM").contains(scope)) return ResponseDTO.userErrorParam("策略范围不正确");
        if ("FACTOR_VERSION".equals(scope)) {
            return ResponseDTO.userErrorParam("因子策略版本状态由验证、启用和降级证据自动维护，请在因子配置页执行对应操作");
        }
        if (!STATES.contains(state)) return ResponseDTO.userErrorParam("策略状态不正确");
        syncStrategyLifecycles(employeeId, true);
        QuantStrategyLifecycleEntity lifecycle = lifecycleDao.selectOne(new LambdaQueryWrapper<QuantStrategyLifecycleEntity>()
                .eq(QuantStrategyLifecycleEntity::getEmployeeId, employeeId)
                .eq(QuantStrategyLifecycleEntity::getStrategyScope, scope)
                .eq(QuantStrategyLifecycleEntity::getStrategyRefId, form.getStrategyRefId()).last("LIMIT 1"));
        if (lifecycle == null) return ResponseDTO.userErrorParam("策略不存在或无权访问");
        if ("RETIRED".equals(lifecycle.getStrategyState())) return ResponseDTO.userErrorParam("已停用策略不可恢复，请复制为新策略后重新验证");
        String before = JSON.toJSONString(lifecycle);
        lifecycle.setStrategyState(state);
        lifecycle.setStateReason(form.getReason().trim());
        lifecycle.setChangedBy(employeeId);
        lifecycle.setStateChangedTime(LocalDateTime.now());
        lifecycle.setUpdateTime(LocalDateTime.now());
        lifecycleDao.updateById(lifecycle);
        audit(employeeId, "STRATEGY_STATE_CHANGE", scope, lifecycle.getLifecycleId(), before,
                JSON.toJSONString(lifecycle), form.getReason());
        return ResponseDTO.ok(buildOverview(employeeId, true));
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<QuantMonitorOverviewVO> acknowledgeAlert(AlertAcknowledgeForm form) {
        Long employeeId = currentEmployeeId();
        QuantAlertEventEntity alert = alertDao.selectOne(new LambdaQueryWrapper<QuantAlertEventEntity>()
                .eq(QuantAlertEventEntity::getAlertId, form.getAlertId())
                .eq(QuantAlertEventEntity::getEmployeeId, employeeId));
        if (alert == null) return ResponseDTO.userErrorParam("告警不存在或无权访问");
        if ("RESOLVED".equals(alert.getAlertStatus())) return ResponseDTO.userErrorParam("已恢复告警无需确认");
        String before = JSON.toJSONString(alert);
        alert.setAlertStatus("ACKNOWLEDGED");
        alert.setAcknowledgedTime(LocalDateTime.now());
        alert.setUpdateTime(LocalDateTime.now());
        alertDao.updateById(alert);
        audit(employeeId, "ALERT_ACKNOWLEDGE", "ALERT", alert.getAlertId(), before,
                JSON.toJSONString(alert), form.getNote());
        return ResponseDTO.ok(buildOverview(employeeId, false));
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<QuantMonitorOverviewVO> generateReport(MonitorReportGenerateForm form) {
        Long employeeId = currentEmployeeId();
        String type = form.getReportType().toUpperCase();
        if (!Arrays.asList("WEEKLY", "MONTHLY").contains(type)) return ResponseDTO.userErrorParam("报告类型只支持周报或月报");
        QuantMonitorOverviewVO overview = buildOverview(employeeId, true);
        Map<String, CandidateForwardValidationVO> forwardReviews = forwardReviews();
        LocalDate end = form.getPeriodEnd() == null ? LocalDate.now() : form.getPeriodEnd();
        LocalDate start = "WEEKLY".equals(type)
                ? end.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                : end.withDayOfMonth(1);
        QuantMonitorReportEntity report = new QuantMonitorReportEntity();
        report.setEmployeeId(employeeId);
        report.setReportType(type);
        report.setPeriodStart(start);
        report.setPeriodEnd(end);
        report.setOverallStatus(overview.getRiskGate().getGateStatus());
        report.setSummary(buildReportSummary(overview, forwardReviews));
        report.setSnapshotJson(JSON.toJSONString(reportSnapshot(overview, forwardReviews)));
        report.setCreateTime(LocalDateTime.now());
        reportDao.insert(report);
        audit(employeeId, "REPORT_GENERATE", "MONITOR_REPORT", report.getReportId(), null,
                JSON.toJSONString(report), "生成" + ("WEEKLY".equals(type) ? "周报" : "月报") + "快照");
        return ResponseDTO.ok(buildOverview(employeeId, false));
    }

    private QuantMonitorOverviewVO buildOverview(Long employeeId, boolean syncAlerts) {
        syncStrategyLifecycles(employeeId);
        boolean shouldSyncAlerts = syncAlerts && tryAcquireAlertSync(employeeId);
        QuantRiskGateService.EvaluationSnapshot snapshot =
                riskGateService.evaluate(employeeId, null, null, shouldSyncAlerts);
        QuantMonitorOverviewVO overview = new QuantMonitorOverviewVO();
        overview.setRiskGate(snapshot.getResult());
        overview.setPolicy(snapshot.getPolicy());
        overview.getDataHealth().setExpectedTradeDate(snapshot.getExpectedTradeDate());
        overview.getDataHealth().setLatestQuoteDate(snapshot.getLatestQuoteDate());
        overview.getDataHealth().setStaleTradingDays(snapshot.getStaleTradingDays());
        overview.getDataHealth().setQualityTotalCount(snapshot.getQualityTotalCount());
        overview.getDataHealth().setCompleteCount(snapshot.getCompleteCount());
        overview.getDataHealth().setCompleteRatioPct(snapshot.getCompleteRatioPct());
        overview.getDataHealth().setTypeHealth(dataHealthSnapshotService.currentTypeHealth());
        overview.getDataHealth().setTrend7Days(dataHealthSnapshotService.recentTrends(7));
        overview.getTaskHealth().setLatestTaskStatus(snapshot.getLatestTaskStatus());
        overview.getTaskHealth().setLatestTaskMessage(snapshot.getLatestTaskMessage());
        overview.getTaskHealth().setLatestTaskTime(snapshot.getLatestTaskTime());
        overview.getTaskHealth().setConsecutiveFailures(snapshot.getConsecutiveTaskFailures());
        overview.getAccountHealth().setAccountPresent(snapshot.isAccountPresent());
        overview.getAccountHealth().setAccountId(snapshot.getAccountId());
        overview.getAccountHealth().setAccountName(snapshot.getAccountName());
        overview.getAccountHealth().setAccountStatus(snapshot.getAccountStatus());
        overview.getAccountHealth().setTotalEquity(snapshot.getTotalEquity());
        overview.getAccountHealth().setDailyReturnPct(snapshot.getDailyReturnPct());
        overview.getAccountHealth().setMaxDrawdownPct(snapshot.getMaxDrawdownPct());
        overview.getAccountHealth().setConsecutiveLosses(snapshot.getConsecutiveLosses());
        overview.getAccountHealth().setTotalPositionPct(snapshot.getTotalPositionPct());
        overview.setDrift20(SmartBeanUtil.copy(snapshot.getDrift20(), QuantMonitorOverviewVO.DriftMetrics.class));
        overview.setDrift60(SmartBeanUtil.copy(snapshot.getDrift60(), QuantMonitorOverviewVO.DriftMetrics.class));
        overview.setStrategies(lifecycleDao.selectList(new LambdaQueryWrapper<QuantStrategyLifecycleEntity>()
                .eq(QuantStrategyLifecycleEntity::getEmployeeId, employeeId)
                .orderByAsc(QuantStrategyLifecycleEntity::getStrategyScope).orderByDesc(QuantStrategyLifecycleEntity::getLifecycleId)));
        overview.setAlerts(alertDao.selectList(new LambdaQueryWrapper<QuantAlertEventEntity>()
                .eq(QuantAlertEventEntity::getEmployeeId, employeeId)
                .orderByDesc(QuantAlertEventEntity::getLastOccurrenceTime).last("LIMIT 50")));
        overview.setReports(reportDao.selectList(new LambdaQueryWrapper<QuantMonitorReportEntity>()
                .eq(QuantMonitorReportEntity::getEmployeeId, employeeId)
                .orderByDesc(QuantMonitorReportEntity::getReportId).last("LIMIT 20")));
        overview.setAudits(auditDao.selectList(new LambdaQueryWrapper<QuantMonitorAuditEntity>()
                .eq(QuantMonitorAuditEntity::getEmployeeId, employeeId)
                .orderByDesc(QuantMonitorAuditEntity::getAuditId).last("LIMIT 50")));
        akshareMarketDataClient.probeHealth(false);
        representativeProbeService.probe(false);
        overview.setDataSources(dataSourceHealthService.list());
        overview.setDataSourceDiagnostics(dataSourceHealthService.diagnostics());
        overview.setOpsHealth(opsHealthService.build(overview.getDataSources()));
        overview.setSqlUpgradeLedger(opsHealthService.sqlUpgradeLedger());
        overview.setSyncDashboard(syncDashboardService.build());
        return overview;
    }

    private Map<String, CandidateForwardValidationVO> forwardReviews() {
        Map<String, CandidateForwardValidationVO> reviews = new LinkedHashMap<>();
        for (String securityType : Arrays.asList("STOCK", "ETF")) {
            try {
                reviews.put(securityType, candidateForwardValidationService.summary(securityType, 180));
            } catch (RuntimeException exception) {
                // 前向验证是报告补充证据，存储未升级或数据异常时不能阻断监控报告。
                reviews.put(securityType, null);
            }
        }
        return reviews;
    }

    private Map<String, Object> reportSnapshot(QuantMonitorOverviewVO overview,
                                                Map<String, CandidateForwardValidationVO> forwardReviews) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("riskGate", overview.getRiskGate());
        snapshot.put("policy", overview.getPolicy());
        snapshot.put("dataHealth", overview.getDataHealth());
        snapshot.put("taskHealth", overview.getTaskHealth());
        snapshot.put("accountHealth", overview.getAccountHealth());
        snapshot.put("drift20", overview.getDrift20());
        snapshot.put("drift60", overview.getDrift60());
        snapshot.put("industryConcentrationStatus", overview.getIndustryConcentrationStatus());
        snapshot.put("dataSources", overview.getDataSources());
        snapshot.put("dataSourceDiagnostics", overview.getDataSourceDiagnostics());
        snapshot.put("opsHealth", overview.getOpsHealth());
        snapshot.put("syncDashboard", overview.getSyncDashboard());
        snapshot.put("strategies", overview.getStrategies());
        snapshot.put("alerts", overview.getAlerts());
        snapshot.put("candidateForwardValidation", forwardReviews);
        return snapshot;
    }

    private void syncStrategyLifecycles(Long employeeId) {
        syncStrategyLifecycles(employeeId, false);
    }

    private void syncStrategyLifecycles(Long employeeId, boolean force) {
        if (employeeId == null) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        synchronized (lifecycleSyncTimes) {
            LocalDateTime last = lifecycleSyncTimes.get(employeeId);
            if (!force && last != null
                    && last.plusSeconds(LIFECYCLE_SYNC_COOLDOWN_SECONDS).isAfter(now)) {
                return;
            }
            lifecycleSyncTimes.put(employeeId, now);
        }
        for (QuantStrategyVersionEntity version : strategyVersionDao.selectList(new LambdaQueryWrapper<QuantStrategyVersionEntity>()
                .orderByDesc(QuantStrategyVersionEntity::getVersionId))) {
            String lifecycleState = strategyLifecycleState(version);
            ensureLifecycle(employeeId, "FACTOR_VERSION", version.getVersionId(), version.getVersionName(),
                    lifecycleState, version.getValidationNote() == null
                            ? "系统按策略版本证据同步状态" : version.getValidationNote(), true);
        }
        for (QuantStrategyEntity strategy : strategyDao.selectList(new LambdaQueryWrapper<QuantStrategyEntity>()
                .eq(QuantStrategyEntity::getEmployeeId, employeeId)
                .eq(QuantStrategyEntity::getDeletedFlag, false)
                .orderByDesc(QuantStrategyEntity::getStrategyId))) {
            ensureLifecycle(employeeId, "CUSTOM", strategy.getStrategyId(), strategy.getStrategyName(),
                    Boolean.TRUE.equals(strategy.getEnabledFlag()) ? "PAPER" : "PAUSED",
                    "系统首次纳入运行监控", false);
        }
    }

    private boolean tryAcquireAlertSync(Long employeeId) {
        if (employeeId == null) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        synchronized (alertSyncTimes) {
            LocalDateTime last = alertSyncTimes.get(employeeId);
            if (last != null && last.plusSeconds(ALERT_SYNC_COOLDOWN_SECONDS).isAfter(now)) {
                return false;
            }
            alertSyncTimes.put(employeeId, now);
            return true;
        }
    }

    private void ensureLifecycle(Long employeeId, String scope, Long refId, String name,
                                 String expectedState, String reason, boolean authoritative) {
        QuantStrategyLifecycleEntity lifecycle = lifecycleDao.selectOne(new LambdaQueryWrapper<QuantStrategyLifecycleEntity>()
                .eq(QuantStrategyLifecycleEntity::getEmployeeId, employeeId)
                .eq(QuantStrategyLifecycleEntity::getStrategyScope, scope)
                .eq(QuantStrategyLifecycleEntity::getStrategyRefId, refId).last("LIMIT 1"));
        if (lifecycle != null) {
            if (!authoritative || expectedState.equals(lifecycle.getStrategyState())) return;
            lifecycle.setStrategyState(expectedState);
            lifecycle.setStateReason(reason);
            lifecycle.setChangedBy(employeeId);
            lifecycle.setStateChangedTime(LocalDateTime.now());
            lifecycle.setUpdateTime(LocalDateTime.now());
            lifecycleDao.updateById(lifecycle);
            return;
        }
        lifecycle = new QuantStrategyLifecycleEntity();
        lifecycle.setEmployeeId(employeeId);
        lifecycle.setStrategyScope(scope);
        lifecycle.setStrategyRefId(refId);
        lifecycle.setStrategyName(name);
        lifecycle.setStrategyState(expectedState);
        lifecycle.setStateReason(reason);
        lifecycle.setChangedBy(employeeId);
        lifecycle.setStateChangedTime(LocalDateTime.now());
        lifecycle.setCreateTime(LocalDateTime.now());
        lifecycle.setUpdateTime(LocalDateTime.now());
        lifecycleDao.insert(lifecycle);
    }

    private String strategyLifecycleState(QuantStrategyVersionEntity version) {
        if (Boolean.TRUE.equals(version.getActiveFlag())) return "ACTIVE";
        if (QuantStrategyVersionService.VALIDATION_DEMOTED.equals(version.getValidationStatus())) return "RETIRED";
        if (QuantStrategyVersionService.VALIDATION_READY_FOR_PAPER.equals(version.getValidationStatus())
                || QuantStrategyVersionService.VALIDATION_PAPER_VALIDATED.equals(version.getValidationStatus())) {
            return "PAPER";
        }
        return "TESTING";
    }

    private String buildReportSummary(QuantMonitorOverviewVO overview,
                                      Map<String, CandidateForwardValidationVO> forwardReviews) {
        String gate = overview.getRiskGate().isBuyAllowed() ? "允许新增买入" : "暂停新增买入";
        String reasons = overview.getRiskGate().getReasons().isEmpty() ? "无拦截项" : overview.getRiskGate().reasonText();
        return gate + "；数据完整率" + overview.getDataHealth().getCompleteRatioPct() + "%；连续任务失败"
                + overview.getTaskHealth().getConsecutiveFailures() + "次；模拟账户最大回撤"
                + overview.getAccountHealth().getMaxDrawdownPct() + "%；" + reasons
                + "；" + forwardReviewText("股票", forwardReviews.get("STOCK"))
                + "；" + forwardReviewText("ETF", forwardReviews.get("ETF"));
    }

    private String forwardReviewText(String label, CandidateForwardValidationVO review) {
        if (review == null || Boolean.FALSE.equals(review.getStorageAvailable())) return label + "前向验证不可用";
        CandidateForwardValidationVO.HorizonSummaryVO h20 = review.getHorizons().size() > 2
                ? review.getHorizons().get(2) : null;
        String sample = h20 == null || h20.getSampleCount() == null ? "--" : String.valueOf(h20.getSampleCount());
        String excess = h20 == null || h20.getAverageExcessPct() == null ? "--" : h20.getAverageExcessPct() + "%";
        String drift = review.getDrift() == null ? "--" : review.getDrift().getStatus();
        String version = review.getStrategyVersionId() == null ? "历史" : String.valueOf(review.getStrategyVersionId());
        return label + "前向" + (review.getConclusion() == null ? "待判断" : review.getConclusion())
                + "，20日样本" + sample + "，超额" + excess + "，版本" + version + "，漂移" + drift;
    }

    private void audit(Long employeeId, String operation, String targetType, Long targetId,
                       String before, String after, String reason) {
        QuantMonitorAuditEntity entity = new QuantMonitorAuditEntity();
        entity.setEmployeeId(employeeId);
        entity.setOperationType(operation);
        entity.setTargetType(targetType);
        entity.setTargetId(targetId);
        entity.setBeforeValue(before);
        entity.setAfterValue(after);
        entity.setOperationReason(reason == null ? "" : reason.trim());
        entity.setOperatorId(employeeId);
        entity.setCreateTime(LocalDateTime.now());
        auditDao.insert(entity);
    }

    private Long currentEmployeeId() {
        Long employeeId = AdminRequestUtil.getRequestUserId();
        if (employeeId == null) throw new BusinessException("无法获取当前登录用户");
        return employeeId;
    }
}
