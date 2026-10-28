package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.TypeReference;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantFactorScoreSnapshotDao;
import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantStrategyVersionDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorScoreSnapshotEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantStrategyVersionEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantFactorScoreSnapshotVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorScoreVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantFactorPercentileVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RecommendationAuditVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RecommendationDispositionAuditVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RecommendationFactorAuditVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.RecommendationScoringConsistencyAuditVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.StockDecisionVO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityIndustryHistoryDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantTradeCalendarDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityIndustryHistoryEntity;
import net.lab1024.sa.base.common.util.SmartBeanUtil;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collections;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.HashSet;
import java.util.Set;
import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * 因子评分快照服务。
 */
@Service
public class QuantFactorScoreSnapshotService {

    @Resource
    private QuantFactorScoreSnapshotDao snapshotDao;
    @Resource
    private QuantStrategyVersionDao strategyVersionDao;
    @Resource
    private QuantSecurityIndustryHistoryDao industryHistoryDao;
    @Resource
    private QuantTradeCalendarDao tradeCalendarDao;
    @Resource
    private QuantCandidateRankSnapshotService candidateRankSnapshotService;

    public SnapshotSaveResult saveStockDecisionSnapshot(Long employeeId, QuantSecurityEntity security, LocalDate quoteDate,
                                                        QuantDecisionEngine.Metrics metrics, QuantFactorConfigEntity config,
                                                        StockDecisionVO decision,
                                                        List<QuantDailyQuoteEntity> quotes) {
        SnapshotSaveResult result = new SnapshotSaveResult();
        if (employeeId == null || security == null || metrics == null || decision == null) {
            result.setSaved(false);
            result.setNote("因子快照未保存：缺少必要上下文");
            return result;
        }
        try {
            QuantStrategyVersionEntity activeVersion = activeVersion();
            String configJson = JSON.toJSONString(config);
            String configFingerprint = QuantFactorConfigFingerprint.of(config);
            IndustryEvidence industryEvidence = resolveIndustryEvidence(security, quoteDate);
            KlineEvidence klineEvidence = resolveKlineEvidence(quotes, quoteDate);
            QuantFactorScoreSnapshotEntity entity = new QuantFactorScoreSnapshotEntity();
            entity.setEmployeeId(employeeId);
            entity.setSecurityId(security.getSecurityId());
            entity.setSymbol(security.getSymbol());
            entity.setSecurityName(security.getSecurityName());
            entity.setSecurityType(security.getSecurityType());
            entity.setScoreDate(quoteDate);
            entity.setDataCutoffDate(quoteDate);
            entity.setAnalyzedTime(decision.getAnalyzedTime() == null ? LocalDateTime.now() : decision.getAnalyzedTime());
            entity.setStrategyVersionId(activeVersion == null ? null : activeVersion.getVersionId());
            entity.setStrategyVersionName(activeVersion == null ? "当前因子配置" : activeVersion.getVersionName());
            entity.setTotalScore(decision.getTotalScore());
            entity.setAction(decision.getAction());
            entity.setCurrentPrice(decision.getCurrentPrice());
            entity.setFinancialReportDate(metrics.getFinancialReportDate());
            entity.setFinancialDisclosureDate(metrics.getFinancialDisclosureDate());
            entity.setAdjustType("forward");
            entity.setSnapshotSource("STOCK_DECISION");
            entity.setFactorJson(JSON.toJSONString(metrics.getFactors()));
            entity.setPercentileJson(JSON.toJSONString(decision.getFactorPercentiles()));
            entity.setMetricsJson(JSON.toJSONString(metricsPayload(metrics, activeVersion, configFingerprint,
                    industryEvidence, klineEvidence, quoteDate)));
            entity.setConfigJson(configJson);
            entity.setRiskGateJson(JSON.toJSONString(riskGatePayload(decision)));
            entity.setCreateTime(LocalDateTime.now());
            snapshotDao.insert(entity);
            result.setSaved(true);
            result.setSnapshotId(entity.getSnapshotId());
            result.setStrategyVersionName(entity.getStrategyVersionName());
            result.setDataCutoffDate(entity.getDataCutoffDate());
            result.setFinancialDisclosureDate(entity.getFinancialDisclosureDate());
            result.setNote("因子评分快照已保存，可用于后续复盘和参数验证");
            return result;
        } catch (Exception e) {
            result.setSaved(false);
            result.setNote("因子快照未保存：请先执行 sql/quant_factor_score_snapshot_upgrade.sql；原始决策不受影响");
            return result;
        }
    }

    public List<QuantFactorScoreSnapshotVO> listRecent(Long employeeId, Long securityId, int limit) {
        if (employeeId == null || securityId == null) return Collections.emptyList();
        int safeLimit = Math.max(1, Math.min(limit, 50));
        try {
            return snapshotDao.selectList(new LambdaQueryWrapper<QuantFactorScoreSnapshotEntity>()
                            .eq(QuantFactorScoreSnapshotEntity::getEmployeeId, employeeId)
                            .eq(QuantFactorScoreSnapshotEntity::getSecurityId, securityId)
                            .orderByDesc(QuantFactorScoreSnapshotEntity::getSnapshotId)
                            .last("LIMIT " + safeLimit))
                    .stream()
                    .map(item -> SmartBeanUtil.copy(item, QuantFactorScoreSnapshotVO.class))
                    .collect(Collectors.toList());
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    /**
     * 按用户读取一次决策快照，并把 JSON 证据展开为统一审计对象。
     */
    public RecommendationAuditVO getRecommendationAudit(Long employeeId, Long snapshotId) {
        if (employeeId == null || snapshotId == null) return null;
        QuantFactorScoreSnapshotEntity entity = snapshotDao.selectOne(
                new LambdaQueryWrapper<QuantFactorScoreSnapshotEntity>()
                        .eq(QuantFactorScoreSnapshotEntity::getEmployeeId, employeeId)
                        .eq(QuantFactorScoreSnapshotEntity::getSnapshotId, snapshotId)
                        .last("LIMIT 1"));
        if (entity == null) return null;

        RecommendationAuditVO audit = SmartBeanUtil.copy(entity, RecommendationAuditVO.class);
        List<String> warnings = new ArrayList<>();
        audit.setFactors(parseList(entity.getFactorJson(), FactorScoreVO.class, "因子明细", warnings));
        audit.setFactorPercentiles(parseList(entity.getPercentileJson(), QuantFactorPercentileVO.class,
                "因子分位", warnings));
        audit.setMetrics(parseMap(entity.getMetricsJson(), "计算指标", warnings));
        audit.setFactorConfig(parseMap(entity.getConfigJson(), "因子配置", warnings));
        audit.setRiskGate(parseMap(entity.getRiskGateJson(), "风险门禁", warnings));
        audit.setDispositionAudit(buildDispositionAudit(audit.getRiskGate()));
        audit.setFactorContributions(buildFactorContributions(
                audit.getFactors(), audit.getFactorPercentiles(), audit.getMetrics()));
        audit.setFactorVersion(textValue(audit.getMetrics().get("factorVersion")));
        audit.setFactorConfigFingerprint(textValue(audit.getMetrics().get("factorConfigFingerprint")));
        audit.setIndustryNameAtScore(textValue(audit.getMetrics().get("industryNameAtScore")));
        audit.setIndustrySourceAtScore(textValue(audit.getMetrics().get("industrySourceAtScore")));
        audit.setIndustryEvidenceStatus(textValue(audit.getMetrics().get("industryEvidenceStatus")));
        audit.setKlineActualCount(integerValue(audit.getMetrics().get("klineActualCount")));
        audit.setKlineExpectedCount(integerValue(audit.getMetrics().get("klineExpectedCount")));
        audit.setKlineCompletenessPct(decimalValue(audit.getMetrics().get("klineCompletenessPct")));
        audit.setRecommendationValidThrough(dateValue(audit.getMetrics().get("recommendationValidThrough")));
        QuantCandidateRankSnapshotService.RankingAuditResult rankingResult = candidateRankSnapshotService == null
                ? QuantCandidateRankSnapshotService.RankingAuditResult.missing(false, "候选排名审计服务不可用")
                : candidateRankSnapshotService.loadRankingAudit(employeeId, entity.getStrategyVersionId(),
                entity.getSecurityType(), entity.getScoreDate(), entity.getSecurityId());
        audit.setRankingAudit(rankingResult.getAudit());
        audit.setAdmissionAudit(rankingResult.getAdmissionAudit());
        audit.setScoringConsistencyAudit(buildScoringConsistencyAudit(entity, audit,
                rankingResult.getScoringEvidence()));

        if (entity.getScoreDate() == null) warnings.add("缺少评分日期");
        if (entity.getDataCutoffDate() == null) {
            warnings.add("缺少行情截止日期");
        } else if (entity.getScoreDate() != null && entity.getDataCutoffDate().isAfter(entity.getScoreDate())) {
            warnings.add("行情截止日期晚于评分日期，存在未来数据风险");
        }
        if (entity.getFinancialDisclosureDate() != null && entity.getScoreDate() != null
                && entity.getFinancialDisclosureDate().isAfter(entity.getScoreDate())) {
            warnings.add("财务披露日期晚于评分日期，存在未来财报风险");
        }
        if (entity.getStrategyVersionId() == null) warnings.add("缺少策略版本ID");
        if (audit.getFactorVersion() == null) warnings.add("缺少因子版本");
        if (audit.getFactorConfigFingerprint() == null) warnings.add("缺少因子配置指纹");
        if (!"HISTORY".equals(audit.getIndustryEvidenceStatus())) {
            warnings.add("评分日行业归属缺少可靠历史证据");
        }
        if (audit.getKlineExpectedCount() == null || audit.getKlineActualCount() == null) {
            warnings.add("缺少日K完整性证据");
        } else if (audit.getKlineActualCount() < audit.getKlineExpectedCount()) {
            warnings.add("评分窗口日K少于交易日历数量，请核对停牌或缺失行情");
        }
        if (audit.getRecommendationValidThrough() == null) warnings.add("缺少推荐有效期");
        if (audit.getRankingAudit() == null || !Boolean.TRUE.equals(audit.getRankingAudit().getEvidenceAvailable())) {
            warnings.add(rankingResult.getNote() == null ? "缺少横截面排名和行业分散证据" : rankingResult.getNote());
        }
        if (audit.getAdmissionAudit() == null
                || !Boolean.TRUE.equals(audit.getAdmissionAudit().getEvidenceAvailable())) {
            warnings.add("缺少股票池准入过程证据");
        }
        if (audit.getScoringConsistencyAudit() == null
                || !Boolean.TRUE.equals(audit.getScoringConsistencyAudit().getEvidenceAvailable())) {
            warnings.add("缺少正式候选池与个股决策的评分一致性证据");
        } else if (!Boolean.TRUE.equals(audit.getScoringConsistencyAudit().getConsistent())) {
            warnings.add("正式候选池与个股决策评分口径不一致");
        }
        if (audit.getFactors().isEmpty()) warnings.add("缺少因子评分明细");
        if (audit.getFactorConfig().isEmpty()) warnings.add("缺少因子参数快照");
        if (audit.getRiskGate().isEmpty()) warnings.add("缺少风险门禁快照");
        if (audit.getDispositionAudit() == null
                || !Boolean.TRUE.equals(audit.getDispositionAudit().getEvidenceAvailable())) {
            warnings.add("缺少完整的推荐处置链证据");
        }
        if (entity.getAdjustType() == null || entity.getAdjustType().trim().isEmpty()) {
            warnings.add("缺少复权方式");
        }
        audit.setAuditWarnings(warnings);
        audit.setAuditComplete(warnings.isEmpty());
        return audit;
    }

    private <T> List<T> parseList(String json, Class<T> type, String label, List<String> warnings) {
        if (json == null || json.trim().isEmpty()) return Collections.emptyList();
        try {
            List<T> result = JSON.parseArray(json, type);
            return result == null ? Collections.emptyList() : result;
        } catch (Exception e) {
            warnings.add(label + "无法解析");
            return Collections.emptyList();
        }
    }

    private Map<String, Object> parseMap(String json, String label, List<String> warnings) {
        if (json == null || json.trim().isEmpty()) return Collections.emptyMap();
        try {
            Map<String, Object> result = JSON.parseObject(json, new TypeReference<LinkedHashMap<String, Object>>() {});
            return result == null ? Collections.emptyMap() : result;
        } catch (Exception e) {
            warnings.add(label + "无法解析");
            return Collections.emptyMap();
        }
    }

    private String textValue(Object value) {
        if (value == null) return null;
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private Integer integerValue(Object value) {
        if (value == null) return null;
        try { return new BigDecimal(String.valueOf(value)).intValue(); } catch (Exception e) { return null; }
    }

    private BigDecimal decimalValue(Object value) {
        if (value == null) return null;
        try { return new BigDecimal(String.valueOf(value)); } catch (Exception e) { return null; }
    }

    private LocalDate dateValue(Object value) {
        if (value == null) return null;
        try { return LocalDate.parse(String.valueOf(value)); } catch (Exception e) { return null; }
    }

    private List<RecommendationFactorAuditVO> buildFactorContributions(List<FactorScoreVO> factors,
                                                                        List<QuantFactorPercentileVO> percentiles,
                                                                        Map<String, Object> metrics) {
        Map<String, FactorScoreVO> factorByCode = new HashMap<>();
        if (factors != null) {
            for (FactorScoreVO factor : factors) {
                if (factor != null && factor.getFactorCode() != null) factorByCode.put(factor.getFactorCode(), factor);
            }
        }
        Map<String, QuantFactorPercentileVO> percentileByCode = new HashMap<>();
        if (percentiles != null) {
            for (QuantFactorPercentileVO percentile : percentiles) {
                if (percentile != null && percentile.getFactorCode() != null) {
                    percentileByCode.put(percentile.getFactorCode(), percentile);
                }
            }
        }
        Map<String, Object> rawScores = nestedMap(metrics.get("rawFactorScores"));
        Map<String, Object> rawMaxScores = nestedMap(metrics.get("rawFactorMaxScores"));
        List<RecommendationFactorAuditVO> result = new ArrayList<>();
        for (FactorDefinition definition : factorDefinitions()) {
            FactorScoreVO factor = factorByCode.get(definition.code);
            QuantFactorPercentileVO percentile = percentileByCode.get(definition.code);
            RecommendationFactorAuditVO item = new RecommendationFactorAuditVO();
            item.setFactorCode(definition.code);
            item.setFactorName(factor == null || factor.getFactorName() == null ? definition.name : factor.getFactorName());
            item.setRawValue(factor == null ? null : factor.getValue());
            item.setStandardizedValue(percentile == null ? null : percentile.getMarketPercentile());
            item.setStandardizationMethod(percentile == null || percentile.getMarketPercentile() == null
                    ? "UNAVAILABLE" : "MARKET_PERCENTILE");
            item.setRawScore(integerValue(rawScores.get(definition.code)));
            item.setRawMaxScore(integerValue(rawMaxScores.get(definition.code)));
            item.setScore(factor == null || factor.getScore() == null ? 0 : factor.getScore());
            item.setActualMaxScore(factor == null || factor.getMaxScore() == null ? 0 : factor.getMaxScore());
            item.setEffectiveWeightPct(BigDecimal.valueOf(item.getActualMaxScore()));
            item.setStatus(factor == null ? "UNAVAILABLE" : factor.getStatus());
            item.setDescription(factor == null ? "本次评分未启用或没有可用证据" : factor.getDescription());
            item.setEvidenceAvailable(factor != null && factor.getMaxScore() != null && factor.getMaxScore() > 0);
            result.add(item);
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> nestedMap(Object value) {
        if (value instanceof Map) return (Map<String, Object>) value;
        return Collections.emptyMap();
    }

    private List<FactorDefinition> factorDefinitions() {
        return Arrays.asList(
                new FactorDefinition("TREND", "趋势"),
                new FactorDefinition("MOMENTUM", "动量"),
                new FactorDefinition("VOLUME", "量价"),
                new FactorDefinition("RISK", "波动风险"),
                new FactorDefinition("STABILITY", "走势稳定性"),
                new FactorDefinition("FUNDAMENTAL", "基本面"));
    }

    private QuantStrategyVersionEntity activeVersion() {
        return strategyVersionDao.selectOne(new LambdaQueryWrapper<QuantStrategyVersionEntity>()
                .eq(QuantStrategyVersionEntity::getActiveFlag, true)
                .orderByDesc(QuantStrategyVersionEntity::getVersionId)
                .last("LIMIT 1"));
    }

    private Map<String, Object> metricsPayload(QuantDecisionEngine.Metrics metrics,
                                               QuantStrategyVersionEntity activeVersion,
                                               String configFingerprint,
                                               IndustryEvidence industryEvidence,
                                               KlineEvidence klineEvidence,
                                               LocalDate scoreDate) {
        Map<String, Object> map = new HashMap<>();
        map.put("score", metrics.getScore());
        map.put("close", metrics.getClose());
        map.put("ma20", metrics.getMa20());
        map.put("ma60", metrics.getMa60());
        map.put("rsi14", metrics.getRsi14());
        map.put("atr14", metrics.getAtr14());
        map.put("return20", metrics.getReturn20());
        map.put("volumeRatio", metrics.getVolumeRatio());
        map.put("drawdown20", metrics.getDrawdown20());
        map.put("fundamentalAvailable", metrics.isFundamentalAvailable());
        map.put("financialReportDate", metrics.getFinancialReportDate());
        map.put("financialDisclosureDate", metrics.getFinancialDisclosureDate());
        map.put("rawFactorScores", metrics.getRawFactorScores());
        map.put("rawFactorMaxScores", metrics.getRawFactorMaxScores());
        String versionPrefix = activeVersion == null ? "UNVERSIONED" : activeVersion.getVersionName();
        map.put("factorVersion", versionPrefix + ":" + configFingerprint.substring(0, 12));
        map.put("factorConfigFingerprint", configFingerprint);
        map.put("industryNameAtScore", industryEvidence.industryName);
        map.put("industrySourceAtScore", industryEvidence.industrySource);
        map.put("industryEvidenceStatus", industryEvidence.status);
        map.put("klineActualCount", klineEvidence.actualCount);
        map.put("klineExpectedCount", klineEvidence.expectedCount);
        map.put("klineCompletenessPct", klineEvidence.completenessPct);
        map.put("recommendationValidThrough", scoreDate);
        return map;
    }

    private IndustryEvidence resolveIndustryEvidence(QuantSecurityEntity security, LocalDate scoreDate) {
        if (industryHistoryDao != null && security != null && security.getSecurityId() != null && scoreDate != null) {
            try {
                List<QuantSecurityIndustryHistoryEntity> rows = industryHistoryDao.selectEffectiveRange(
                        Collections.singletonList(security.getSecurityId()), scoreDate, scoreDate);
                if (rows != null) {
                    for (QuantSecurityIndustryHistoryEntity row : rows) {
                        if (Boolean.TRUE.equals(row.getReliableFlag()) && row.getIndustryName() != null
                                && !row.getIndustryName().trim().isEmpty()) {
                            return new IndustryEvidence(row.getIndustryName().trim(), row.getIndustrySource(), "HISTORY");
                        }
                    }
                }
            } catch (Exception ignored) {
                // 快照仍保存，但明确标记为当前主数据回退，禁止伪装成历史行业证据。
            }
        }
        if (security != null && security.getIndustryName() != null && !security.getIndustryName().trim().isEmpty()) {
            return new IndustryEvidence(security.getIndustryName().trim(), security.getIndustrySource(), "CURRENT_FALLBACK");
        }
        return new IndustryEvidence(null, null, "MISSING");
    }

    private KlineEvidence resolveKlineEvidence(List<QuantDailyQuoteEntity> quotes, LocalDate scoreDate) {
        if (quotes == null || quotes.isEmpty() || scoreDate == null || tradeCalendarDao == null) {
            return new KlineEvidence(quotes == null ? 0 : quotes.size(), null, null);
        }
        try {
            List<LocalDate> expectedDates = tradeCalendarDao.selectRecentTradingDatesThroughDate(scoreDate, 120);
            if (expectedDates == null) return new KlineEvidence(quotes.size(), null, null);
            List<LocalDate> window = expectedDates.stream().filter(date -> date != null && !date.isAfter(scoreDate))
                    .collect(Collectors.toList());
            Set<LocalDate> actualDates = new HashSet<>();
            for (QuantDailyQuoteEntity quote : quotes) {
                if (quote.getTradeDate() != null && window.contains(quote.getTradeDate())) actualDates.add(quote.getTradeDate());
            }
            int expected = window.size();
            int actual = actualDates.size();
            BigDecimal pct = expected == 0 ? null : BigDecimal.valueOf(actual * 100L)
                    .divide(BigDecimal.valueOf(expected), 2, RoundingMode.HALF_UP);
            return new KlineEvidence(actual, expected, pct);
        } catch (Exception e) {
            return new KlineEvidence(quotes.size(), null, null);
        }
    }

    private static class IndustryEvidence {
        private final String industryName;
        private final String industrySource;
        private final String status;

        private IndustryEvidence(String industryName, String industrySource, String status) {
            this.industryName = industryName;
            this.industrySource = industrySource;
            this.status = status;
        }
    }

    private static class KlineEvidence {
        private final Integer actualCount;
        private final Integer expectedCount;
        private final BigDecimal completenessPct;

        private KlineEvidence(Integer actualCount, Integer expectedCount, BigDecimal completenessPct) {
            this.actualCount = actualCount;
            this.expectedCount = expectedCount;
            this.completenessPct = completenessPct;
        }
    }

    private static class FactorDefinition {
        private final String code;
        private final String name;

        private FactorDefinition(String code, String name) {
            this.code = code;
            this.name = name;
        }
    }

    private Map<String, Object> riskGatePayload(StockDecisionVO decision) {
        Map<String, Object> map = new HashMap<>();
        map.put("modelAction", decision.getModelAction());
        map.put("finalAction", decision.getAction());
        map.put("buyAllowed", decision.getBuyAllowed());
        map.put("riskGateStatus", decision.getRiskGateStatus());
        map.put("buyBlockReason", decision.getBuyBlockReason());
        map.put("riskGateReasons", decision.getRiskGateReasons());
        map.put("exclusionReasons", decision.getExclusionReasons());
        map.put("degradationReasons", decision.getDegradationReasons());
        map.put("tradeSide", decision.getTradeSide());
        map.put("recommendedTradeAmount", decision.getRecommendedTradeAmount());
        map.put("recommendedTradeQuantity", decision.getRecommendedTradeQuantity());
        map.put("recommendationValidThrough", decision.getRecommendationValidThrough() == null
                ? null : decision.getRecommendationValidThrough().toString());
        map.put("validityRule", "仅对评分交易日有效；出现新收盘K线后必须重新计算");
        return map;
    }

    private RecommendationDispositionAuditVO buildDispositionAudit(Map<String, Object> source) {
        if (source == null || source.isEmpty()) return null;
        RecommendationDispositionAuditVO result = JSON.parseObject(JSON.toJSONString(source),
                RecommendationDispositionAuditVO.class);
        result.setActionChanged(result.getModelAction() != null && result.getFinalAction() != null
                && !result.getModelAction().equals(result.getFinalAction()));
        result.setEvidenceAvailable(result.getModelAction() != null && result.getFinalAction() != null
                && result.getBuyAllowed() != null && result.getRiskGateStatus() != null
                && result.getRecommendationValidThrough() != null);
        return result;
    }

    private RecommendationScoringConsistencyAuditVO buildScoringConsistencyAudit(
            QuantFactorScoreSnapshotEntity entity, RecommendationAuditVO audit,
            QuantCandidateRankSnapshotService.CandidateScoringEvidence candidate) {
        RecommendationScoringConsistencyAuditVO result = new RecommendationScoringConsistencyAuditVO();
        result.setCandidateSnapshotSource(audit.getRankingAudit() == null
                ? null : audit.getRankingAudit().getEvidenceSource());
        if (candidate == null) {
            result.setEvidenceAvailable(false);
            result.getMismatchReasons().add("同日候选快照缺少评分配置与总分证据");
            result.setConsistent(false);
            return result;
        }
        result.setEvidenceAvailable(candidate.getScoreDate() != null
                && candidate.getFactorConfigFingerprint() != null && candidate.getTotalScore() != null);
        result.setScoreDateMatched(Objects.equals(entity.getScoreDate(), candidate.getScoreDate()));
        result.setStrategyVersionMatched(Objects.equals(entity.getStrategyVersionId(), candidate.getStrategyVersionId()));
        result.setFactorConfigMatched(Objects.equals(audit.getFactorConfigFingerprint(),
                candidate.getFactorConfigFingerprint()));
        result.setTotalScoreMatched(Objects.equals(entity.getTotalScore(), candidate.getTotalScore()));
        Map<String, Integer> decisionScores = normalizedFactorScores(audit.getFactors());
        result.setFactorScoresMatched(Objects.equals(decisionScores, candidate.getNormalizedFactorScores()));
        if (!Boolean.TRUE.equals(result.getScoreDateMatched())) result.getMismatchReasons().add("评分日期不一致");
        if (!Boolean.TRUE.equals(result.getStrategyVersionMatched())) result.getMismatchReasons().add("策略版本不一致");
        if (!Boolean.TRUE.equals(result.getFactorConfigMatched())) result.getMismatchReasons().add("因子配置指纹不一致");
        if (!Boolean.TRUE.equals(result.getTotalScoreMatched())) result.getMismatchReasons().add("绝对总分不一致");
        if (!Boolean.TRUE.equals(result.getFactorScoresMatched())) result.getMismatchReasons().add("六因子归一化得分不一致");
        result.setConsistent(Boolean.TRUE.equals(result.getEvidenceAvailable())
                && result.getMismatchReasons().isEmpty());
        return result;
    }

    private Map<String, Integer> normalizedFactorScores(List<FactorScoreVO> factors) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (factors == null) return result;
        for (FactorScoreVO factor : factors) {
            if (factor == null || factor.getFactorCode() == null || factor.getScore() == null
                    || factor.getMaxScore() == null || factor.getMaxScore() <= 0) continue;
            int normalized = (int) Math.round(factor.getScore() * 100D / factor.getMaxScore());
            result.put(factor.getFactorCode(), Math.max(0, Math.min(100, normalized)));
        }
        return result;
    }

    public static class SnapshotSaveResult {
        private boolean saved;
        private Long snapshotId;
        private String note;
        private String strategyVersionName;
        private LocalDate dataCutoffDate;
        private LocalDate financialDisclosureDate;

        public boolean isSaved() { return saved; }
        public void setSaved(boolean saved) { this.saved = saved; }
        public Long getSnapshotId() { return snapshotId; }
        public void setSnapshotId(Long snapshotId) { this.snapshotId = snapshotId; }
        public String getNote() { return note; }
        public void setNote(String note) { this.note = note; }
        public String getStrategyVersionName() { return strategyVersionName; }
        public void setStrategyVersionName(String strategyVersionName) { this.strategyVersionName = strategyVersionName; }
        public LocalDate getDataCutoffDate() { return dataCutoffDate; }
        public void setDataCutoffDate(LocalDate dataCutoffDate) { this.dataCutoffDate = dataCutoffDate; }
        public LocalDate getFinancialDisclosureDate() { return financialDisclosureDate; }
        public void setFinancialDisclosureDate(LocalDate financialDisclosureDate) { this.financialDisclosureDate = financialDisclosureDate; }
    }
}
