package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantFactorLayerValidationRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantFactorRecommendationRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantStrategyVersionDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorLayerValidationRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorRecommendationRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantStrategyVersionEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.PortfolioBacktestForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestPointVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.PortfolioBacktestResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantFactorRecommendationBacktestVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantFactorRecommendationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantFactorRecommendationRunVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantFactorRecommendationVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.QuantFinancialDataAuditVO;
import net.lab1024.sa.admin.module.business.quant.market.service.QuantFinancialDataAuditService;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.util.SmartBeanUtil;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 基于当前配置和最近验证证据生成三类因子参数候选。
 * 推荐结果只用于创建观察版本，不能替代滚动验证/组合回测。
 */
@Slf4j
@Service
public class QuantFactorRecommendationService {

    private final QuantDynamicFactorWeightEngine dynamicWeightEngine = new QuantDynamicFactorWeightEngine();

    @Resource
    private QuantFactorConfigService factorConfigService;
    @Resource
    private QuantStrategyVersionDao strategyVersionDao;
    @Resource
    private QuantFactorLayerValidationRunDao layerValidationRunDao;
    @Resource
    private QuantFactorRecommendationRunDao recommendationRunDao;
    @Resource
    private QuantPortfolioBacktestService portfolioBacktestService;
    @Resource
    private QuantFactorRecommendationReadinessEvaluator readinessEvaluator;
    @Resource
    private QuantFinancialDataAuditService financialDataAuditService;

    public QuantFactorRecommendationResultVO recommend() {
        QuantFactorConfigEntity anchor = factorConfigService.getConfig();
        QuantStrategyVersionEntity active = activeVersion();
        List<QuantFactorLayerValidationRunEntity> evidence = recentEvidence(active == null ? null : active.getVersionId());
        EvidenceSummary summary = summarize(evidence);
        FactorLayerValidationResultVO validation = latestDynamicWeightEvidence(
                evidence, active == null ? null : active.getVersionId());

        QuantFactorRecommendationResultVO result = new QuantFactorRecommendationResultVO();
        result.setGeneratedTime(LocalDateTime.now());
        result.setActiveVersionName(active == null ? "当前启用配置" : active.getVersionName());
        result.setEvidenceSummary(buildEvidenceSummary(summary, evidence));
        result.setMethodVersion(QuantDynamicFactorWeightEngine.METHOD_VERSION);
        result.setCodeVersion(QuantDynamicFactorWeightEngine.CODE_VERSION);
        result.setObservationOnly(true);
        if (validation != null) {
            result.setDataCutoffDate(validation.getEndDate());
            result.setTrainingStartDate(validation.getStartDate());
            result.setTrainingEndDate(validation.getEndDate());
        }
        decorateReadiness(result, anchor, validation);
        if (canGenerateObservationCandidates(result)) {
            boolean fundamentalWeightSearchEnabled = Boolean.TRUE.equals(result.getFundamentalWeightSearchEnabled());
            result.getRecommendations().add(buildRobust(anchor, summary, validation, fundamentalWeightSearchEnabled));
            result.getRecommendations().add(buildBalanced(anchor, summary, validation, fundamentalWeightSearchEnabled));
            result.getRecommendations().add(buildAggressive(anchor, summary, validation, fundamentalWeightSearchEnabled));
            attachBacktestEvidence(result.getRecommendations());
        }
        result.setRecommendationRunId(persistRecommendationRun(anchor, active, summary, result));
        return result;
    }

    public List<QuantFactorRecommendationRunVO> listRecent(int limit) {
        int safeLimit = clamp(limit <= 0 ? 8 : limit, 1, 30);
        try {
            LambdaQueryWrapper<QuantFactorRecommendationRunEntity> query = new LambdaQueryWrapper<QuantFactorRecommendationRunEntity>()
                    .orderByDesc(QuantFactorRecommendationRunEntity::getRunId)
                    .last("LIMIT " + safeLimit);
            Long employeeId = AdminRequestUtil.getRequestUserId();
            if (employeeId != null) query.eq(QuantFactorRecommendationRunEntity::getEmployeeId, employeeId);
            List<QuantFactorRecommendationRunEntity> entities = recommendationRunDao.selectList(query);
            List<QuantFactorRecommendationRunVO> result = new ArrayList<>();
            if (entities != null) {
                for (QuantFactorRecommendationRunEntity entity : entities) result.add(toRunVO(entity));
            }
            return result;
        } catch (Exception e) {
            log.warn("list factor recommendation run failed", e);
            return Collections.emptyList();
        }
    }

    private QuantFactorRecommendationVO buildRobust(QuantFactorConfigEntity anchor, EvidenceSummary evidence,
                                                     FactorLayerValidationResultVO validation,
                                                     boolean fundamentalWeightSearchEnabled) {
        QuantFactorConfigEntity config = copy(anchor);
        QuantDynamicFactorWeightEngine.WeightResult weights = applyDynamicWeights(
                config, anchor, validation, QuantDynamicFactorWeightEngine.Profile.ROBUST,
                fundamentalWeightSearchEnabled);
        config.setBuyScore(clamp(value(anchor.getBuyScore()) + 3, 60, 95));
        config.setHoldScore(clamp(value(anchor.getHoldScore()) + 2, 45, config.getBuyScore() - 5));
        config.setSellScore(clamp(value(anchor.getSellScore()) + 2, 25, config.getHoldScore() - 5));
        config.setReducePositionPct(clamp(value(anchor.getReducePositionPct()) + 10, 20, 80));
        config.setAtrStopMultiplier(defaultDecimal(anchor.getAtrStopMultiplier(), "2.00").min(new BigDecimal("2.20")));
        config.setAtrTakeProfitMultiplier(defaultDecimal(anchor.getAtrTakeProfitMultiplier(), "4.00").min(new BigDecimal("4.00")));
        config.setMaxHoldingDays(clamp(value(anchor.getMaxHoldingDays()) - 3, 8, 40));
        config.setCooldownDays(clamp(value(anchor.getCooldownDays()) + 1, 1, 10));

        QuantFactorRecommendationVO vo = base("ROBUST", "稳健型",
                "按近期因子证据小幅调权，并采用更严格的交易约束，优先控制参数漂移和回撤。", config, evidence, weights, validation);
        vo.setSuitableMarket("震荡市、弱趋势市、数据质量刚恢复后、人工观察账户");
        vo.setRiskLevel("低-中");
        vo.getReasons().add("买入阈值上调，减少低确定性信号进入候选池。");
        vo.getReasons().add("单项权重最多变化4点，证据不足时回到当前基础权重。");
        vo.getNextSteps().add("优先跑股票 + ETF 的因子分层验证，确认高分组仍跑赢低分组。");
        vo.getNextSteps().add("再跑组合回测和滚动验证，重点看最大回撤是否下降。 ");
        return vo;
    }

    private QuantFactorRecommendationVO buildBalanced(QuantFactorConfigEntity anchor, EvidenceSummary evidence,
                                                       FactorLayerValidationResultVO validation,
                                                       boolean fundamentalWeightSearchEnabled) {
        QuantFactorConfigEntity config = copy(anchor);
        QuantDynamicFactorWeightEngine.WeightResult weights = applyDynamicWeights(
                config, anchor, validation, QuantDynamicFactorWeightEngine.Profile.BALANCED,
                fundamentalWeightSearchEnabled);
        QuantFactorRecommendationVO vo = base("BALANCED", "均衡型",
                "综合60/120/252日证据，在稳定性与适应近期市场之间保持平衡。", config, evidence, weights, validation);
        vo.setSuitableMarket("常规行情、参数证据不足但不希望大幅偏离当前策略时");
        vo.setRiskLevel("中");
        vo.getReasons().add("保留当前策略的大部分参数，便于和既有回测、模拟盘表现做连续对比。");
        if (evidence.avgSpread.compareTo(BigDecimal.ZERO) <= 0) {
            vo.getReasons().add("最近高低分组差不理想，动态权重只保留有RankIC和ICIR支持的调整。");
        }
        vo.getNextSteps().add("作为基准版本，与稳健型和进攻型同时跑同一批滚动验证窗口。");
        return vo;
    }

    private QuantFactorRecommendationVO buildAggressive(QuantFactorConfigEntity anchor, EvidenceSummary evidence,
                                                         FactorLayerValidationResultVO validation,
                                                         boolean fundamentalWeightSearchEnabled) {
        QuantFactorConfigEntity config = copy(anchor);
        QuantDynamicFactorWeightEngine.WeightResult weights = applyDynamicWeights(
                config, anchor, validation, QuantDynamicFactorWeightEngine.Profile.AGGRESSIVE,
                fundamentalWeightSearchEnabled);
        config.setBuyScore(clamp(value(anchor.getBuyScore()) - 2, 55, 90));
        config.setHoldScore(clamp(value(anchor.getHoldScore()) - 1, 40, config.getBuyScore() - 5));
        config.setSellScore(clamp(value(anchor.getSellScore()) - 1, 20, config.getHoldScore() - 5));
        config.setReducePositionPct(clamp(value(anchor.getReducePositionPct()), 20, 70));
        config.setAtrStopMultiplier(defaultDecimal(anchor.getAtrStopMultiplier(), "2.00").max(new BigDecimal("2.20")));
        config.setAtrTakeProfitMultiplier(defaultDecimal(anchor.getAtrTakeProfitMultiplier(), "4.00").max(new BigDecimal("4.50")));
        config.setMaxHoldingDays(clamp(value(anchor.getMaxHoldingDays()) + 3, 10, 60));
        config.setCooldownDays(clamp(value(anchor.getCooldownDays()), 1, 8));

        QuantFactorRecommendationVO vo = base("AGGRESSIVE", "进攻型",
                "对近期有效因子证据响应更快，允许更大调权与交易空间，但仍受单因子和相关性约束。", config, evidence, weights, validation);
        vo.setSuitableMarket("指数上行、热点扩散、量能改善的阶段");
        vo.setRiskLevel("中-高");
        vo.getReasons().add("单项权重最多变化8点，强证据因子获得更多配置，弱证据因子同步降权。");
        vo.getReasons().add("止盈空间略放大，但需要接受更明显的波动和回撤。");
        vo.getRiskTags().add("更容易集中到热门行业");
        vo.getRiskTags().add("震荡市可能增加假突破信号");
        vo.getNextSteps().add("必须按行业拆分验证，避免候选池再次过度集中在银行、证券或单一热点。");
        return vo;
    }

    private QuantFactorRecommendationVO base(String code, String name, String summaryText,
                                              QuantFactorConfigEntity config, EvidenceSummary evidence,
                                              QuantDynamicFactorWeightEngine.WeightResult weights,
                                              FactorLayerValidationResultVO validation) {
        QuantFactorRecommendationVO vo = new QuantFactorRecommendationVO();
        vo.setProfileCode(code);
        vo.setProfileName(name);
        vo.setSummary(summaryText);
        vo.setProposedConfig(config);
        vo.setEvidenceCount(evidence.count);
        vo.setPositiveEvidenceCount(evidence.positiveCount);
        vo.setAvgLayerSpreadPct(evidence.avgSpread);
        vo.setEvidenceScore(evidence.score);
        vo.setFactorEvidences(weights.getEvidences());
        vo.setMethodVersion(QuantDynamicFactorWeightEngine.METHOD_VERSION);
        vo.setCodeVersion(QuantDynamicFactorWeightEngine.CODE_VERSION);
        vo.setObservationOnly(true);
        if (validation != null) {
            vo.setDataCutoffDate(validation.getEndDate());
            vo.setTrainingStartDate(validation.getStartDate());
            vo.setTrainingEndDate(validation.getEndDate());
        }
        if (evidence.count == 0) {
            vo.getRiskTags().add("暂无最近因子分层验证");
            vo.getReasons().add("当前推荐保持基础因子权重，只调整交易约束；证据强度有限。");
        } else {
            vo.getReasons().add("最近" + evidence.count + "次因子分层验证中，" + evidence.positiveCount + "次高分组跑赢低分组，平均高低差" + evidence.avgSpread + "%。");
        }
        if (validation == null) {
            vo.getRiskTags().add("当前版本缺少动态权重证据");
            vo.getReasons().add("未找到与当前启用策略版本一致的滚动RankIC证据，本次六因子保持基础权重。");
        }
        if (evidence.avgSpread.compareTo(BigDecimal.ZERO) <= 0) vo.getRiskTags().add("高低分组差偏弱");
        if (evidence.count < 3) vo.getRiskTags().add("验证批次偏少");
        vo.getNextSteps().add("保存为新版本后，不直接启用；先跑批量、组合和滚动验证。");
        return vo;
    }

    private QuantDynamicFactorWeightEngine.WeightResult applyDynamicWeights(
            QuantFactorConfigEntity target,
            QuantFactorConfigEntity anchor,
            FactorLayerValidationResultVO validation,
            QuantDynamicFactorWeightEngine.Profile profile,
            boolean fundamentalWeightSearchEnabled) {
        QuantDynamicFactorWeightEngine.WeightResult result = dynamicWeightEngine.calculate(
                anchor, validation, profile, fundamentalWeightSearchEnabled);
        Map<String, Integer> weights = result.getWeights();
        target.setTrendWeight(weights.get("TREND"));
        target.setMomentumWeight(weights.get("MOMENTUM"));
        target.setVolumeWeight(weights.get("VOLUME"));
        target.setRiskWeight(weights.get("RISK"));
        target.setStabilityWeight(weights.get("STABILITY"));
        target.setFundamentalWeight(weights.get("FUNDAMENTAL"));
        return result;
    }

    FactorLayerValidationResultVO latestDynamicWeightEvidence(
            List<QuantFactorLayerValidationRunEntity> evidence, Long activeVersionId) {
        if (evidence == null) return null;
        for (QuantFactorLayerValidationRunEntity run : evidence) {
            if (run == null || run.getResultJson() == null || run.getResultJson().trim().isEmpty()) continue;
            if (activeVersionId == null && run.getStrategyVersionId() != null) continue;
            if (activeVersionId != null && !activeVersionId.equals(run.getStrategyVersionId())) continue;
            try {
                FactorLayerValidationResultVO result = JSON.parseObject(
                        run.getResultJson(), FactorLayerValidationResultVO.class);
                if (result == null || result.getFactors() == null || result.getFactors().isEmpty()) continue;
                boolean hasRollingEvidence = result.getFactors().stream()
                        .filter(item -> item != null && !"TOTAL".equalsIgnoreCase(item.getFactorCode()))
                        .anyMatch(item -> item.getRankIcWindows() != null && !item.getRankIcWindows().isEmpty());
                if (hasRollingEvidence) return result;
            } catch (Exception e) {
                log.warn("parse factor layer evidence failed: runId={}", run.getRunId(), e);
            }
        }
        return null;
    }

    private EvidenceSummary summarize(List<QuantFactorLayerValidationRunEntity> evidence) {
        EvidenceSummary summary = new EvidenceSummary();
        summary.count = evidence.size();
        BigDecimal totalSpread = BigDecimal.ZERO;
        for (QuantFactorLayerValidationRunEntity item : evidence) {
            BigDecimal spread = item.getTotalSpreadPct() == null ? BigDecimal.ZERO : item.getTotalSpreadPct();
            totalSpread = totalSpread.add(spread);
            if (spread.compareTo(BigDecimal.ZERO) > 0) summary.positiveCount++;
        }
        if (summary.count > 0) {
            summary.avgSpread = totalSpread.divide(BigDecimal.valueOf(summary.count), 2, RoundingMode.HALF_UP);
            BigDecimal positiveRatio = BigDecimal.valueOf(summary.positiveCount).multiply(BigDecimal.valueOf(100))
                    .divide(BigDecimal.valueOf(summary.count), 2, RoundingMode.HALF_UP);
            summary.score = positiveRatio.multiply(new BigDecimal("0.6")).add(summary.avgSpread.max(BigDecimal.ZERO).min(new BigDecimal("20")).multiply(new BigDecimal("2")));
            if (summary.score.compareTo(new BigDecimal("100")) > 0) summary.score = new BigDecimal("100.00");
        }
        return summary;
    }

    private String buildEvidenceSummary(EvidenceSummary summary, List<QuantFactorLayerValidationRunEntity> evidence) {
        if (summary.count == 0) return "暂无最近因子分层验证记录；推荐仅作为参数模板，必须先验证再启用。";
        QuantFactorLayerValidationRunEntity latest = evidence.get(0);
        return "最近" + summary.count + "次分层验证，" + summary.positiveCount + "次高分组跑赢低分组，平均高低差" + summary.avgSpread
                + "%；最近一次：" + latest.getStartDate() + "~" + latest.getEndDate() + "，" + latest.getConclusion();
    }

    private List<QuantFactorLayerValidationRunEntity> recentEvidence(Long activeVersionId) {
        LambdaQueryWrapper<QuantFactorLayerValidationRunEntity> query = new LambdaQueryWrapper<QuantFactorLayerValidationRunEntity>()
                .orderByDesc(QuantFactorLayerValidationRunEntity::getRunId).last("LIMIT 8");
        if (activeVersionId != null) query.eq(QuantFactorLayerValidationRunEntity::getStrategyVersionId, activeVersionId);
        List<QuantFactorLayerValidationRunEntity> list = layerValidationRunDao.selectList(query);
        if (list == null || list.isEmpty()) {
            return layerValidationRunDao.selectList(new LambdaQueryWrapper<QuantFactorLayerValidationRunEntity>()
                    .orderByDesc(QuantFactorLayerValidationRunEntity::getRunId).last("LIMIT 8"));
        }
        return list;
    }

    private QuantStrategyVersionEntity activeVersion() {
        return strategyVersionDao.selectOne(new LambdaQueryWrapper<QuantStrategyVersionEntity>()
                .eq(QuantStrategyVersionEntity::getActiveFlag, true)
                .orderByDesc(QuantStrategyVersionEntity::getVersionId).last("LIMIT 1"));
    }

    private QuantFactorConfigEntity copy(QuantFactorConfigEntity source) {
        return SmartBeanUtil.copy(source, QuantFactorConfigEntity.class);
    }

    private int value(Integer value) {
        return value == null ? 0 : value;
    }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private BigDecimal defaultDecimal(BigDecimal value, String fallback) {
        return value == null ? new BigDecimal(fallback) : value;
    }

    private void decorateReadiness(QuantFactorRecommendationResultVO result,
                                   QuantFactorConfigEntity anchor,
                                   FactorLayerValidationResultVO validation) {
        LocalDate cutoffDate = result.getDataCutoffDate() == null
                ? LocalDate.now() : result.getDataCutoffDate();
        QuantFinancialDataAuditVO audit = financialDataAuditService.audit(cutoffDate);
        result.setFinancialDataAudit(audit);
        int listedStockCount = audit == null ? 0 : audit.getListedStockCount();
        int financialCoveredStockCount = audit == null ? 0 : audit.getUsableStockCount();
        readinessEvaluator.decorate(result, anchor, validation, listedStockCount, financialCoveredStockCount);
        appendFinancialAuditWarnings(result, audit);
    }

    private void appendFinancialAuditWarnings(QuantFactorRecommendationResultVO result,
                                              QuantFinancialDataAuditVO audit) {
        if (audit == null || "ERROR".equals(audit.getStatus())) {
            addUnique(result.getReadinessWarnings(), "财务质量审计失败，新鲜度、字段完整度和行业覆盖暂不可确认。");
            addUnique(result.getNextActions(), "检查标准财务表与聚合查询后重新刷新参数推荐。");
            return;
        }
        BigDecimal minimum = QuantFactorRecommendationReadinessEvaluator.MINIMUM_FINANCIAL_COVERAGE_PCT;
        if (audit.getFreshCoveragePct().compareTo(minimum) < 0) {
            addUnique(result.getReadinessWarnings(), "近" + audit.getFreshnessMaxAgeDays()
                    + "天财报覆盖仅" + audit.getFreshCoveragePct() + "%，部分基本面证据已经陈旧。");
        }
        if (audit.getCompleteCoveragePct().compareTo(minimum) < 0) {
            addUnique(result.getReadinessWarnings(), "最新财报至少" + audit.getMinimumCompleteFieldCount()
                    + "/" + audit.getTotalFieldCount() + "项有效字段的覆盖仅"
                    + audit.getCompleteCoveragePct() + "%，平均字段完整度"
                    + audit.getAverageFieldCompletenessPct() + "%。");
        }
        if (audit.getClassifiedStockCoveragePct().compareTo(new BigDecimal("90.00")) < 0) {
            addUnique(result.getReadinessWarnings(), "可审计行业的股票覆盖仅"
                    + audit.getClassifiedStockCoveragePct() + "%，行业分布判断仍有缺口。");
        }
        if (audit.getQualifiedIndustryCoveragePct().compareTo(minimum) < 0) {
            addUnique(result.getReadinessWarnings(), "仅" + audit.getQualifiedIndustryCount() + "/"
                    + audit.getAuditedIndustryCount() + "个行业达到70%财务覆盖，基本面证据存在行业偏斜。");
            if (audit.getWeakIndustries() != null && !audit.getWeakIndustries().isEmpty()) {
                String names = audit.getWeakIndustries().stream()
                        .map(QuantFinancialDataAuditVO.IndustryCoverageVO::getIndustryName)
                        .filter(name -> name != null && !name.trim().isEmpty())
                        .limit(5).collect(java.util.stream.Collectors.joining("、"));
                if (!names.isEmpty()) addUnique(result.getNextActions(), "优先补齐低覆盖行业：" + names + "。");
            }
        }
    }

    private void addUnique(List<String> values, String value) {
        if (values != null && value != null && !value.trim().isEmpty() && !values.contains(value)) {
            values.add(value);
        }
    }

    boolean canGenerateObservationCandidates(QuantFactorRecommendationResultVO result) {
        return result != null
                && Boolean.TRUE.equals(result.getRecommendationAvailable())
                && Boolean.TRUE.equals(result.getTrainingQualified())
                && Boolean.TRUE.equals(result.getFixedHoldoutQualified())
                && Boolean.TRUE.equals(result.getWalkForwardQualified());
    }

    private void attachBacktestEvidence(List<QuantFactorRecommendationVO> recommendations) {
        if (recommendations == null || recommendations.isEmpty()) return;
        try {
            PortfolioBacktestForm baseForm = defaultRecommendationBacktestForm();
            QuantPortfolioBacktestService.PreparedBacktest prepared = portfolioBacktestService.prepare(baseForm);
            LocalDate[] ranges = recommendationRanges(prepared);
            if (ranges == null) {
                for (QuantFactorRecommendationVO item : recommendations) item.getRiskTags().add("本地回测样本不足");
                return;
            }
            PortfolioBacktestForm fullForm = copyBacktestForm(baseForm, ranges[0], ranges[2]);
            PortfolioBacktestForm outForm = copyBacktestForm(baseForm, ranges[1], ranges[2]);
            for (QuantFactorRecommendationVO item : recommendations) {
                if (item == null || item.getProposedConfig() == null) continue;
                try {
                    PortfolioBacktestResultVO full = portfolioBacktestService.executePrepared(prepared, fullForm, item.getProposedConfig());
                    PortfolioBacktestResultVO out = portfolioBacktestService.executePrepared(prepared, outForm, item.getProposedConfig());
                    item.setBacktest(toBacktestSummary("RECENT", "最近历史", full));
                    item.setOutOfSampleBacktest(toBacktestSummary("OUT_OF_SAMPLE", "样本外", out));
                    decorateBacktestRisk(item, full, out);
                } catch (Exception e) {
                    log.warn("factor recommendation backtest failed: {}", item.getProfileCode(), e);
                    item.getRiskTags().add("回测验证失败");
                }
            }
        } catch (Exception e) {
            log.warn("prepare factor recommendation backtest failed", e);
            for (QuantFactorRecommendationVO item : recommendations) item.getRiskTags().add("本地回测样本不足");
        }
    }

    private PortfolioBacktestForm defaultRecommendationBacktestForm() {
        PortfolioBacktestForm form = new PortfolioBacktestForm();
        form.setSecurityType("ALL");
        form.setPoolType("MARKET");
        form.setLimit(120);
        form.setMaxPositions(10);
        form.setMaxTotalPositionPct(new BigDecimal("70"));
        form.setMaxSinglePositionPct(new BigDecimal("10"));
        form.setRiskBudgetPct(new BigDecimal("1"));
        form.setInitialCapital(new BigDecimal("100000"));
        form.setAdjustType("forward");
        form.setBenchmarkCode("000300.SH");
        return form;
    }

    private LocalDate[] recommendationRanges(QuantPortfolioBacktestService.PreparedBacktest prepared) {
        if (prepared == null || prepared.getData() == null || prepared.getData().isEmpty()) return null;
        TreeSet<LocalDate> dates = new TreeSet<>();
        for (QuantPortfolioBacktestEngine.SecurityData data : prepared.getData()) {
            if (data.getQuotes() == null) continue;
            for (net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity quote : data.getQuotes()) {
                if (quote.getTradeDate() != null) dates.add(quote.getTradeDate());
            }
        }
        if (dates.size() < 120) return null;
        List<LocalDate> ordered = new ArrayList<>(dates);
        LocalDate end = ordered.get(ordered.size() - 1);
        LocalDate start = ordered.get(Math.max(0, ordered.size() - 252));
        LocalDate outStart = ordered.get(Math.max(0, ordered.size() - 63));
        if (!outStart.isAfter(start)) outStart = ordered.get(Math.max(0, ordered.size() * 2 / 3));
        return new LocalDate[]{start, outStart, end};
    }

    private PortfolioBacktestForm copyBacktestForm(PortfolioBacktestForm source, LocalDate startDate, LocalDate endDate) {
        PortfolioBacktestForm form = new PortfolioBacktestForm();
        form.setStrategyVersionId(source.getStrategyVersionId());
        form.setSecurityType(source.getSecurityType());
        form.setIndustrySectorCodes(source.getIndustrySectorCodes());
        form.setStartDate(startDate);
        form.setEndDate(endDate);
        form.setAdjustType(source.getAdjustType());
        form.setInitialCapital(source.getInitialCapital());
        form.setMaxTotalPositionPct(source.getMaxTotalPositionPct());
        form.setMaxSinglePositionPct(source.getMaxSinglePositionPct());
        form.setRiskBudgetPct(source.getRiskBudgetPct());
        form.setCommissionRate(source.getCommissionRate());
        form.setMinimumCommission(source.getMinimumCommission());
        form.setStampDutyRate(source.getStampDutyRate());
        form.setTransferFeeRate(source.getTransferFeeRate());
        form.setSlippageRate(source.getSlippageRate());
        form.setMaxParticipationPct(source.getMaxParticipationPct());
        form.setLimit(source.getLimit());
        form.setPoolType(source.getPoolType());
        form.setWatchlistGroupId(source.getWatchlistGroupId());
        form.setMaxPositions(source.getMaxPositions());
        form.setBenchmarkCode(source.getBenchmarkCode());
        return form;
    }

    private QuantFactorRecommendationBacktestVO toBacktestSummary(String scopeCode, String scopeName, PortfolioBacktestResultVO result) {
        QuantFactorRecommendationBacktestVO vo = new QuantFactorRecommendationBacktestVO();
        vo.setScopeCode(scopeCode);
        vo.setScopeName(scopeName);
        if (result == null) return vo;
        vo.setStartDate(result.getStartDate());
        vo.setEndDate(result.getEndDate());
        vo.setSecurityCount(result.getSecurityCount());
        vo.setSampleDays(result.getEquityCurve() == null ? 0 : result.getEquityCurve().size());
        vo.setTotalReturnPct(result.getTotalReturnPct());
        vo.setAnnualizedReturnPct(result.getAnnualizedReturnPct());
        vo.setMaxDrawdownPct(result.getMaxDrawdownPct());
        vo.setEquityWinRatePct(equityWinRate(result.getEquityCurve()));
        vo.setProfitLossRatio(result.getProfitFactor());
        vo.setTradeCount(result.getTradeCount());
        vo.setBenchmarkReturnPct(result.getBenchmarkReturnPct());
        vo.setExcessReturnPct(result.getExcessReturnPct());
        vo.setEvaluationNote(buildBacktestNote(result));
        return vo;
    }

    private BigDecimal equityWinRate(List<PortfolioBacktestPointVO> curve) {
        if (curve == null || curve.size() < 2) return BigDecimal.ZERO;
        int wins = 0;
        int total = 0;
        List<PortfolioBacktestPointVO> ordered = new ArrayList<>(curve);
        ordered.sort(Comparator.comparing(PortfolioBacktestPointVO::getTradeDate));
        for (int i = 1; i < ordered.size(); i++) {
            BigDecimal previous = ordered.get(i - 1).getTotalEquity();
            BigDecimal current = ordered.get(i).getTotalEquity();
            if (previous == null || previous.signum() <= 0 || current == null) continue;
            total++;
            if (current.compareTo(previous) > 0) wins++;
        }
        return total == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(wins).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
    }

    private String buildBacktestNote(PortfolioBacktestResultVO result) {
        if (result == null) return "暂无回测结果";
        return "市场池" + (result.getSecurityCount() == null ? 0 : result.getSecurityCount()) + "只，"
                + "交易" + (result.getTradeCount() == null ? 0 : result.getTradeCount()) + "笔，"
                + "最大回撤" + pctText(result.getMaxDrawdownPct()) + "，"
                + "超额" + pctText(result.getExcessReturnPct());
    }

    private void decorateBacktestRisk(QuantFactorRecommendationVO item, PortfolioBacktestResultVO full, PortfolioBacktestResultVO out) {
        if (item == null || full == null || out == null) return;
        if (value(full.getSecurityCount()) < 30) addRiskTag(item, "回测标的样本偏少");
        if (full.getEquityCurve() == null || full.getEquityCurve().size() < 120) addRiskTag(item, "回测天数偏少");
        if (value(full.getTradeCount()) < 8) addRiskTag(item, "交易样本偏少");
        if (value(full.getTradeCount()) > 0 && value(full.getTradeCount()) < 10
                && full.getTotalReturnPct() != null && full.getTotalReturnPct().compareTo(BigDecimal.ZERO) > 0) {
            addRiskTag(item, "收益依赖少数交易");
        }
        if (full.getMaxDrawdownPct() != null && full.getMaxDrawdownPct().compareTo(new BigDecimal("-20")) <= 0) addRiskTag(item, "回撤偏大");
        if (out.getMaxDrawdownPct() != null && out.getMaxDrawdownPct().compareTo(new BigDecimal("-12")) <= 0) addRiskTag(item, "样本外回撤偏大");
        if (full.getProfitFactor() != null && full.getProfitFactor().compareTo(BigDecimal.ONE) < 0) addRiskTag(item, "盈亏结构偏弱");
        if (full.getProfitFactor() != null && full.getProfitFactor().compareTo(new BigDecimal("5")) > 0 && value(full.getTradeCount()) < 10) addRiskTag(item, "盈亏比样本偏少");
        if (full.getExcessReturnPct() != null && full.getExcessReturnPct().compareTo(BigDecimal.ZERO) <= 0) addRiskTag(item, "历史未跑赢基准");
        if (out.getTotalReturnPct() != null && out.getTotalReturnPct().compareTo(BigDecimal.ZERO) <= 0) addRiskTag(item, "样本外收益偏弱");
        if (out.getExcessReturnPct() != null && out.getExcessReturnPct().compareTo(BigDecimal.ZERO) <= 0) addRiskTag(item, "样本外未跑赢基准");
        if (value(out.getTradeCount()) < 2) addRiskTag(item, "样本外交易偏少");
    }

    private void addRiskTag(QuantFactorRecommendationVO item, String tag) {
        if (item == null || tag == null) return;
        if (!item.getRiskTags().contains(tag)) item.getRiskTags().add(tag);
    }

    private String pctText(BigDecimal value) {
        if (value == null) return "--";
        return (value.signum() > 0 ? "+" : "") + value.setScale(2, RoundingMode.HALF_UP).toPlainString() + "%";
    }
    private Long persistRecommendationRun(QuantFactorConfigEntity anchor, QuantStrategyVersionEntity active, EvidenceSummary summary, QuantFactorRecommendationResultVO result) {
        try {
            QuantFactorRecommendationRunEntity entity = new QuantFactorRecommendationRunEntity();
            entity.setEmployeeId(AdminRequestUtil.getRequestUserId());
            entity.setActiveVersionId(active == null ? null : active.getVersionId());
            entity.setActiveVersionName(active == null ? "当前启用配置" : active.getVersionName());
            entity.setEvidenceCount(summary.count);
            entity.setPositiveEvidenceCount(summary.positiveCount);
            entity.setAvgLayerSpreadPct(summary.avgSpread);
            entity.setEvidenceScore(summary.score);
            entity.setEvidenceSummary(result.getEvidenceSummary());
            entity.setRiskTagsJson(JSON.toJSONString(collectRiskTags(result)));
            entity.setAnchorConfigJson(JSON.toJSONString(anchor));
            entity.setRecommendationJson(JSON.toJSONString(result.getRecommendations()));
            entity.setCreateTime(LocalDateTime.now());
            recommendationRunDao.insert(entity);
            return entity.getRunId();
        } catch (Exception e) {
            log.warn("persist factor recommendation run failed, recommendation will still return", e);
            return null;
        }
    }

    private Set<String> collectRiskTags(QuantFactorRecommendationResultVO result) {
        Set<String> tags = new LinkedHashSet<>();
        if (result != null && result.getBlockingReasons() != null) {
            tags.addAll(result.getBlockingReasons());
        }
        if (result != null && result.getRecommendations() != null) {
            for (QuantFactorRecommendationVO item : result.getRecommendations()) {
                if (item != null && item.getRiskTags() != null) tags.addAll(item.getRiskTags());
            }
        }
        return tags;
    }

    private QuantFactorRecommendationRunVO toRunVO(QuantFactorRecommendationRunEntity entity) {
        QuantFactorRecommendationRunVO vo = new QuantFactorRecommendationRunVO();
        vo.setRunId(entity.getRunId());
        vo.setActiveVersionName(entity.getActiveVersionName());
        vo.setEvidenceCount(entity.getEvidenceCount());
        vo.setPositiveEvidenceCount(entity.getPositiveEvidenceCount());
        vo.setAvgLayerSpreadPct(entity.getAvgLayerSpreadPct());
        vo.setEvidenceScore(entity.getEvidenceScore());
        vo.setEvidenceSummary(entity.getEvidenceSummary());
        vo.setRiskTags(parseTags(entity.getRiskTagsJson()));
        vo.setRecommendationCount(countRecommendations(entity.getRecommendationJson()));
        vo.setCreateTime(entity.getCreateTime());
        return vo;
    }

    private List<String> parseTags(String json) {
        if (json == null || json.trim().isEmpty()) return Collections.emptyList();
        try {
            List<String> tags = JSON.parseArray(json, String.class);
            return tags == null ? Collections.emptyList() : tags;
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private int countRecommendations(String json) {
        if (json == null || json.trim().isEmpty()) return 0;
        try {
            List<Object> recommendations = JSON.parseArray(json, Object.class);
            return recommendations == null ? 0 : recommendations.size();
        } catch (Exception e) {
            return 0;
        }
    }

    private static class EvidenceSummary {
        private int count;
        private int positiveCount;
        private BigDecimal avgSpread = BigDecimal.ZERO;
        private BigDecimal score = BigDecimal.ZERO;
    }
}



