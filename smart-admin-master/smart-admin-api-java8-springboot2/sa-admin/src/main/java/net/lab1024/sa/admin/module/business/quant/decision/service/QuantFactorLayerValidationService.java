package net.lab1024.sa.admin.module.business.quant.decision.service;

import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import net.lab1024.sa.admin.module.business.quant.decision.dao.QuantFactorLayerValidationRunDao;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorLayerValidationRunEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.FactorLayerValidationForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorScoreVO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.util.AdminRequestUtil;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 因子分层收益验证。
 *
 * <p>评分只使用 T 日及以前数据，收益观察 T+n 的真实收盘价，避免未来数据泄漏。</p>
 */
@Service
@Slf4j
public class QuantFactorLayerValidationService {

    private static final int MIN_OBSERVATIONS = 100;
    private static final int WARMUP_CALENDAR_DAYS = 180;

    @Resource
    private QuantSecurityDao quantSecurityDao;
    @Resource
    private QuantDailyQuoteDao quantDailyQuoteDao;
    @Resource
    private QuantDecisionEngine decisionEngine;
    @Resource
    private QuantStrategyVersionService strategyVersionService;
    @Resource
    private QuantFactorLayerValidationRunDao validationRunDao;

    public ResponseDTO<FactorLayerValidationResultVO> validate(FactorLayerValidationForm form) {
        FactorLayerValidationForm normalized = normalize(form);
        QuantFactorConfigEntity config = strategyVersionService.getConfig(normalized.getStrategyVersionId());
        if (config == null) {
            return ResponseDTO.userErrorParam("策略版本不存在");
        }
        List<QuantSecurityEntity> universe = quantSecurityDao.selectBacktestUniverse(normalized.getSecurityType());
        if (universe == null || universe.isEmpty()) {
            return ResponseDTO.userErrorParam("没有满足数据质量要求的验证样本，请先同步日K并检查数据质量");
        }
        List<QuantSecurityEntity> sampled = sample(universe, normalized.getSampleLimit());
        List<Long> securityIds = sampled.stream().map(QuantSecurityEntity::getSecurityId).collect(Collectors.toList());
        LocalDate queryStart = normalized.getStartDate().minusDays(WARMUP_CALENDAR_DAYS);
        LocalDate queryEnd = LocalDate.now().plusDays(1);
        List<QuantDailyQuoteEntity> quotes = quantDailyQuoteDao.selectBySecurityIdsAndDateRange(securityIds, queryStart, queryEnd, normalized.getAdjustType());
        if (quotes == null || quotes.isEmpty()) {
            return ResponseDTO.userErrorParam("验证区间内没有可用日K数据");
        }

        Map<Long, QuantSecurityEntity> securityMap = sampled.stream().collect(Collectors.toMap(QuantSecurityEntity::getSecurityId, item -> item));
        Map<Long, String> typeMap = sampled.stream().collect(Collectors.toMap(QuantSecurityEntity::getSecurityId, QuantSecurityEntity::getSecurityType));
        Map<Long, List<QuantDailyQuoteEntity>> quoteMap = quotes.stream().collect(Collectors.groupingBy(QuantDailyQuoteEntity::getSecurityId, LinkedHashMap::new, Collectors.toList()));
        Map<LocalDate, BigDecimal> marketTrendMap = buildMarketTrendMap(quoteMap, 20);
        Map<String, List<Observation>> observationMap = new LinkedHashMap<>();
        observationMap.put("TOTAL", new ArrayList<>());
        for (String factorCode : Arrays.asList("TREND", "MOMENTUM", "VOLUME", "RISK", "STABILITY", "FUNDAMENTAL")) {
            observationMap.put(factorCode, new ArrayList<>());
        }

        List<Map<String, Integer>> correlationRows = new ArrayList<>();
        Map<GroupKey, List<Observation>> groupObservationMap = new LinkedHashMap<>();

        for (Map.Entry<Long, List<QuantDailyQuoteEntity>> entry : quoteMap.entrySet()) {
            List<QuantDailyQuoteEntity> securityQuotes = entry.getValue();
            securityQuotes.sort(Comparator.comparing(QuantDailyQuoteEntity::getTradeDate));
            int holdingDays = normalized.getHoldingDays();
            for (int i = 59; i + holdingDays < securityQuotes.size(); i++) {
                QuantDailyQuoteEntity quote = securityQuotes.get(i);
                if (quote.getTradeDate() == null || quote.getTradeDate().isBefore(normalized.getStartDate()) || quote.getTradeDate().isAfter(normalized.getEndDate())) {
                    continue;
                }
                QuantDailyQuoteEntity future = securityQuotes.get(i + holdingDays);
                BigDecimal forwardReturn = forwardReturn(quote.getClosePrice(), future.getClosePrice());
                if (forwardReturn == null) {
                    continue;
                }
                QuantDecisionEngine.Metrics metrics = decisionEngine.evaluate(securityQuotes, i, config, typeMap.get(entry.getKey()));
                if (metrics == null || !metrics.isSufficient()) {
                    continue;
                }
                Observation totalObservation = new Observation("TOTAL", "综合评分", metrics.getScore(), forwardReturn);
                observationMap.get("TOTAL").add(totalObservation);
                collectGroupObservations(groupObservationMap, securityMap.get(entry.getKey()), quote, totalObservation,
                        marketEnvironment(marketTrendMap.get(quote.getTradeDate())));
                Map<String, Integer> scoreRow = new HashMap<>();
                scoreRow.put("TOTAL", metrics.getScore());
                for (FactorScoreVO factor : metrics.getFactors()) {
                    if (factor.getScore() == null || factor.getMaxScore() == null || factor.getMaxScore() <= 0) {
                        continue;
                    }
                    observationMap.computeIfAbsent(factor.getFactorCode(), key -> new ArrayList<>())
                            .add(new Observation(factor.getFactorCode(), factor.getFactorName(), factor.getScore(), forwardReturn));
                    scoreRow.put(factor.getFactorCode(), factor.getScore());
                }
                if (scoreRow.size() > 2) correlationRows.add(scoreRow);
            }
        }

        FactorLayerValidationResultVO result = new FactorLayerValidationResultVO();
        result.setSecurityType(normalized.getSecurityType());
        result.setStrategyVersionId(normalized.getStrategyVersionId());
        result.setStrategyVersionName(strategyVersionService.getVersionName(normalized.getStrategyVersionId()));
        result.setStartDate(normalized.getStartDate());
        result.setEndDate(normalized.getEndDate());
        result.setAdjustType(normalized.getAdjustType());
        result.setSampleSecurityCount(sampled.size());
        result.setHoldingDays(normalized.getHoldingDays());
        result.setLayerCount(normalized.getLayerCount());

        int totalObservations = 0;
        for (Map.Entry<String, List<Observation>> entry : observationMap.entrySet()) {
            FactorLayerValidationResultVO.FactorLayerItemVO item = buildFactorItem(entry.getKey(), entry.getValue(), normalized.getLayerCount());
            if (item.getObservationCount() != null && item.getObservationCount() > 0) {
                result.getFactors().add(item);
                if ("TOTAL".equals(entry.getKey())) {
                    totalObservations = item.getObservationCount();
                }
            }
        }
        result.setTotalObservationCount(totalObservations);
        result.setCorrelations(buildCorrelations(correlationRows));
        result.setGroupStabilities(buildGroupStabilities(groupObservationMap, normalized.getLayerCount()));
        result.setParameterSensitivities(buildParameterSensitivities(normalized, quoteMap, typeMap, config));
        result.setParameterSensitivityRisk(result.getParameterSensitivities().stream().anyMatch(item -> Boolean.FALSE.equals(item.getStableFlag())
                && item.getObservationCount() != null && item.getObservationCount() >= MIN_OBSERVATIONS));
        result.setConclusion(overallConclusion(result));
        result.setNote("评分使用T日及以前数据，未来收益使用T+" + normalized.getHoldingDays() + "个交易日收盘价；股票使用已披露财报基本面，ETF/可转债等非股票标的不强行使用财报因子；样本不足或高低分组收益差不稳定时仅作为观察，不建议据此单独调参。");
        persistRun(normalized, result);
        return ResponseDTO.ok(result);
    }

    public List<QuantFactorLayerValidationRunEntity> history(int limit) {
        int safeLimit = Math.max(1, Math.min(100, limit));
        try {
            return validationRunDao.selectList(new LambdaQueryWrapper<QuantFactorLayerValidationRunEntity>()
                    .eq(QuantFactorLayerValidationRunEntity::getEmployeeId, AdminRequestUtil.getRequestUserId())
                    .orderByDesc(QuantFactorLayerValidationRunEntity::getRunId)
                    .last("LIMIT " + safeLimit));
        } catch (Exception e) {
            log.warn("查询因子验证批次失败，可能尚未执行增量SQL", e);
            return Collections.emptyList();
        }
    }

    private void persistRun(FactorLayerValidationForm form, FactorLayerValidationResultVO result) {
        try {
            QuantFactorLayerValidationRunEntity entity = new QuantFactorLayerValidationRunEntity();
            entity.setEmployeeId(AdminRequestUtil.getRequestUserId());
            entity.setStrategyVersionId(result.getStrategyVersionId());
            entity.setStrategyVersionName(result.getStrategyVersionName());
            entity.setSecurityType(result.getSecurityType());
            entity.setAdjustType(result.getAdjustType());
            entity.setStartDate(result.getStartDate());
            entity.setEndDate(result.getEndDate());
            entity.setSampleLimit(form.getSampleLimit());
            entity.setSampleSecurityCount(result.getSampleSecurityCount());
            entity.setHoldingDays(result.getHoldingDays());
            entity.setLayerCount(result.getLayerCount());
            entity.setTotalObservationCount(result.getTotalObservationCount());
            entity.setConclusion(result.getConclusion());
            FactorLayerValidationResultVO.FactorLayerItemVO total = findFactor(result, "TOTAL");
            if (total != null) {
                entity.setTotalSpreadPct(total.getSpreadPct());
                entity.setTotalTopReturnPct(total.getTopLayerReturnPct());
                entity.setTotalBottomReturnPct(total.getBottomLayerReturnPct());
            }
            entity.setRequestJson(JSON.toJSONString(form));
            entity.setResultJson(JSON.toJSONString(result));
            entity.setCreateTime(LocalDateTime.now());
            validationRunDao.insert(entity);
        } catch (Exception e) {
            log.warn("保存因子验证批次失败，验证结果仍返回给前端", e);
            result.setNote(result.getNote() + "；本次批次记录未落库，请检查是否已执行增量SQL。");
        }
    }

    private FactorLayerValidationResultVO.FactorLayerItemVO findFactor(FactorLayerValidationResultVO result, String factorCode) {
        if (result == null || result.getFactors() == null) return null;
        for (FactorLayerValidationResultVO.FactorLayerItemVO item : result.getFactors()) {
            if (factorCode.equals(item.getFactorCode())) return item;
        }
        return null;
    }
    private void collectGroupObservations(Map<GroupKey, List<Observation>> target, QuantSecurityEntity security,
                                          QuantDailyQuoteEntity quote, Observation observation, String marketEnvironment) {
        if (security == null || observation == null) return;
        String env = trimToDefault(marketEnvironment, "行情环境待判断");
        addGroupObservation(target, new GroupKey("MARKET_ENV", "市场环境", env, env), observation);
        addGroupObservation(target, new GroupKey("INDUSTRY", "行业", trimToDefault(security.getIndustryName(), "行业待补齐"), trimToDefault(security.getIndustryName(), "行业待补齐")), observation);
        String styleTag = trimToDefault(security.getStyleTag(), "UNKNOWN_STYLE");
        addGroupObservation(target, new GroupKey("STYLE", "风格", styleTag, styleName(styleTag)), observation);
        String liquidityCode = liquidityBucketCode(quote == null ? null : quote.getAmount());
        addGroupObservation(target, new GroupKey("LIQUIDITY_PROXY", "市值/流动性代理", liquidityCode, liquidityBucketName(liquidityCode)), observation);
    }
    private void addGroupObservation(Map<GroupKey, List<Observation>> target, GroupKey key, Observation observation) {
        target.computeIfAbsent(key, ignored -> new ArrayList<>()).add(observation);
    }

    private List<FactorLayerValidationResultVO.GroupStabilityVO> buildGroupStabilities(Map<GroupKey, List<Observation>> groupMap, int layerCount) {
        List<FactorLayerValidationResultVO.GroupStabilityVO> result = new ArrayList<>();
        for (Map.Entry<GroupKey, List<Observation>> entry : groupMap.entrySet()) {
            FactorLayerValidationResultVO.FactorLayerItemVO item = buildFactorItem("TOTAL", entry.getValue(), layerCount);
            if (item.getObservationCount() == null || item.getObservationCount() <= 0) continue;
            FactorLayerValidationResultVO.GroupStabilityVO vo = new FactorLayerValidationResultVO.GroupStabilityVO();
            vo.setDimensionType(entry.getKey().dimensionType);
            vo.setDimensionName(entry.getKey().dimensionName);
            vo.setGroupCode(entry.getKey().groupCode);
            vo.setGroupName(entry.getKey().groupName);
            vo.setObservationCount(item.getObservationCount());
            vo.setTopLayerReturnPct(item.getTopLayerReturnPct());
            vo.setBottomLayerReturnPct(item.getBottomLayerReturnPct());
            vo.setSpreadPct(item.getSpreadPct());
            vo.setConclusion(item.getConclusion());
            result.add(vo);
        }
        result.sort(Comparator.comparing((FactorLayerValidationResultVO.GroupStabilityVO item) -> dimensionOrder(item.getDimensionType()))
                .thenComparing((FactorLayerValidationResultVO.GroupStabilityVO item) -> item.getObservationCount() == null ? 0 : -item.getObservationCount()));
        if (result.size() > 36) return new ArrayList<>(result.subList(0, 36));
        return result;
    }

    private int dimensionOrder(String type) {
        if ("MARKET_ENV".equals(type)) return 1;
        if ("INDUSTRY".equals(type)) return 2;
        if ("STYLE".equals(type)) return 3;
        if ("LIQUIDITY_PROXY".equals(type)) return 4;
        return 9;
    }

    private Map<LocalDate, BigDecimal> buildMarketTrendMap(Map<Long, List<QuantDailyQuoteEntity>> quoteMap, int lookback) {
        Map<LocalDate, List<BigDecimal>> dateReturns = new HashMap<>();
        if (quoteMap == null || quoteMap.isEmpty()) return new HashMap<>();
        for (List<QuantDailyQuoteEntity> securityQuotes : quoteMap.values()) {
            if (securityQuotes == null || securityQuotes.size() <= lookback) continue;
            securityQuotes.sort(Comparator.comparing(QuantDailyQuoteEntity::getTradeDate));
            for (int i = lookback; i < securityQuotes.size(); i++) {
                QuantDailyQuoteEntity current = securityQuotes.get(i);
                QuantDailyQuoteEntity previous = securityQuotes.get(i - lookback);
                BigDecimal value = forwardReturn(previous.getClosePrice(), current.getClosePrice());
                if (current.getTradeDate() == null || value == null) continue;
                dateReturns.computeIfAbsent(current.getTradeDate(), key -> new ArrayList<>()).add(value);
            }
        }
        Map<LocalDate, BigDecimal> result = new HashMap<>();
        for (Map.Entry<LocalDate, List<BigDecimal>> entry : dateReturns.entrySet()) {
            if (entry.getValue().size() < 20) continue;
            BigDecimal sum = BigDecimal.ZERO;
            for (BigDecimal value : entry.getValue()) sum = sum.add(value);
            result.put(entry.getKey(), sum.divide(BigDecimal.valueOf(entry.getValue().size()), 6, RoundingMode.HALF_UP));
        }
        return result;
    }

    private String marketEnvironment(BigDecimal averageReturn20) {
        if (averageReturn20 == null) return "行情环境待判断";
        if (averageReturn20.compareTo(new BigDecimal("0.03")) >= 0) return "上涨环境";
        if (averageReturn20.compareTo(new BigDecimal("-0.03")) <= 0) return "下跌环境";
        return "震荡环境";
    }
    private FactorLayerValidationForm normalize(FactorLayerValidationForm form) {
        FactorLayerValidationForm normalized = form == null ? new FactorLayerValidationForm() : form;
        normalized.setSecurityType(normalizeSecurityType(normalized.getSecurityType()));
        if (normalized.getAdjustType() == null || normalized.getAdjustType().trim().isEmpty()) normalized.setAdjustType("forward");
        if (normalized.getLayerCount() == null) normalized.setLayerCount(5);
        if (normalized.getHoldingDays() == null) normalized.setHoldingDays(5);
        if (normalized.getSampleLimit() == null) normalized.setSampleLimit(200);
        if (normalized.getSensitivityEnabled() == null) normalized.setSensitivityEnabled(true);
        if (normalized.getSensitivityStep() == null) normalized.setSensitivityStep(2);
        normalized.setLayerCount(Math.max(3, Math.min(10, normalized.getLayerCount())));
        normalized.setHoldingDays(Math.max(1, Math.min(60, normalized.getHoldingDays())));
        normalized.setSampleLimit(Math.max(20, Math.min(1000, normalized.getSampleLimit())));
        normalized.setSensitivityStep(Math.max(1, Math.min(10, normalized.getSensitivityStep())));
        if (normalized.getEndDate() == null) normalized.setEndDate(LocalDate.now().minusDays(normalized.getHoldingDays() + 1));
        if (normalized.getStartDate() == null) normalized.setStartDate(normalized.getEndDate().minusMonths(6));
        if (normalized.getStartDate().isAfter(normalized.getEndDate())) {
            LocalDate start = normalized.getEndDate();
            normalized.setEndDate(normalized.getStartDate());
            normalized.setStartDate(start);
        }
        return normalized;
    }

    private String normalizeSecurityType(String securityType) {
        if (securityType == null || securityType.trim().isEmpty()) return "STOCK";
        String normalized = securityType.trim().toUpperCase();
        if ("STOCK".equals(normalized) || "ETF".equals(normalized) || "CONVERTIBLE_BOND".equals(normalized) || "ALL".equals(normalized)) {
            return normalized;
        }
        return "STOCK";
    }
    private List<QuantSecurityEntity> sample(List<QuantSecurityEntity> universe, int limit) {
        if (universe.size() <= limit) return universe;
        List<QuantSecurityEntity> sampled = new ArrayList<>(limit);
        double step = (double) universe.size() / limit;
        for (int i = 0; i < limit; i++) {
            sampled.add(universe.get(Math.min(universe.size() - 1, (int) Math.floor(i * step))));
        }
        return sampled;
    }

    private BigDecimal forwardReturn(BigDecimal close, BigDecimal futureClose) {
        if (close == null || close.signum() <= 0 || futureClose == null || futureClose.signum() <= 0) return null;
        return futureClose.divide(close, 8, RoundingMode.HALF_UP).subtract(BigDecimal.ONE);
    }

    private FactorLayerValidationResultVO.FactorLayerItemVO buildFactorItem(String factorCode, List<Observation> observations, int layerCount) {
        FactorLayerValidationResultVO.FactorLayerItemVO item = new FactorLayerValidationResultVO.FactorLayerItemVO();
        item.setFactorCode(factorCode);
        item.setFactorName(observations == null || observations.isEmpty() ? factorName(factorCode) : observations.get(0).factorName);
        int count = observations == null ? 0 : observations.size();
        item.setObservationCount(count);
        if (count == 0) {
            item.setConclusion("无有效样本");
            return item;
        }
        List<Observation> sorted = new ArrayList<>(observations);
        sorted.sort(Comparator.comparingInt((Observation value) -> value.score).reversed());
        for (int layer = 0; layer < layerCount; layer++) {
            int from = (int) Math.floor((double) layer * count / layerCount);
            int to = (int) Math.floor((double) (layer + 1) * count / layerCount);
            if (to <= from) continue;
            List<Observation> bucket = sorted.subList(from, to);
            FactorLayerValidationResultVO.LayerBucketVO layerVO = new FactorLayerValidationResultVO.LayerBucketVO();
            layerVO.setLayerNo(layer + 1);
            layerVO.setLayerName(layer == 0 ? "高分组" : layer == layerCount - 1 ? "低分组" : "第" + (layer + 1) + "组");
            layerVO.setSampleCount(bucket.size());
            layerVO.setAvgScore(decimal(bucket.stream().mapToDouble(value -> value.score).average().orElse(0)));
            layerVO.setAvgForwardReturnPct(percent(bucket.stream().mapToDouble(value -> value.forwardReturn.doubleValue()).average().orElse(0)));
            item.getLayers().add(layerVO);
        }
        if (!item.getLayers().isEmpty()) {
            FactorLayerValidationResultVO.LayerBucketVO top = item.getLayers().get(0);
            FactorLayerValidationResultVO.LayerBucketVO bottom = item.getLayers().get(item.getLayers().size() - 1);
            item.setTopLayerReturnPct(top.getAvgForwardReturnPct());
            item.setBottomLayerReturnPct(bottom.getAvgForwardReturnPct());
            item.setSpreadPct(top.getAvgForwardReturnPct().subtract(bottom.getAvgForwardReturnPct()).setScale(2, RoundingMode.HALF_UP));
        }
        item.setConclusion(conclusion(count, item.getSpreadPct()));
        return item;
    }



    private List<FactorLayerValidationResultVO.ParameterSensitivityVO> buildParameterSensitivities(FactorLayerValidationForm base,
                                                                                                    Map<Long, List<QuantDailyQuoteEntity>> quoteMap,
                                                                                                    Map<Long, String> typeMap,
                                                                                                    QuantFactorConfigEntity config) {
        if (!Boolean.TRUE.equals(base.getSensitivityEnabled())) return Collections.emptyList();
        Map<String, SensitivityScenario> scenarioMap = new LinkedHashMap<>();
        addSensitivityScenario(scenarioMap, new SensitivityScenario("BASE", "当前口径", base.getHoldingDays(), base.getLayerCount(), base.getSampleLimit()));
        int step = Math.max(1, Math.min(10, base.getSensitivityStep() == null ? 2 : base.getSensitivityStep()));
        addSensitivityScenario(scenarioMap, new SensitivityScenario("HOLDING_DOWN", "持有天数-" + step, Math.max(1, base.getHoldingDays() - step), base.getLayerCount(), base.getSampleLimit()));
        addSensitivityScenario(scenarioMap, new SensitivityScenario("HOLDING_UP", "持有天数+" + step, Math.min(60, base.getHoldingDays() + step), base.getLayerCount(), base.getSampleLimit()));
        addSensitivityScenario(scenarioMap, new SensitivityScenario("LAYER_DOWN", "分层数-1", base.getHoldingDays(), Math.max(3, base.getLayerCount() - 1), base.getSampleLimit()));
        addSensitivityScenario(scenarioMap, new SensitivityScenario("LAYER_UP", "分层数+1", base.getHoldingDays(), Math.min(10, base.getLayerCount() + 1), base.getSampleLimit()));
        int reducedSampleLimit = Math.max(20, (int) Math.floor(base.getSampleLimit() * 0.8));
        addSensitivityScenario(scenarioMap, new SensitivityScenario("SAMPLE_DOWN", "样本缩小20%", base.getHoldingDays(), base.getLayerCount(), reducedSampleLimit));

        List<FactorLayerValidationResultVO.ParameterSensitivityVO> result = new ArrayList<>();
        BigDecimal baseSpread = null;
        for (SensitivityScenario scenario : scenarioMap.values()) {
            FactorLayerValidationResultVO.FactorLayerItemVO item = buildSensitivityTotalItem(base, scenario, quoteMap, typeMap, config);
            FactorLayerValidationResultVO.ParameterSensitivityVO vo = new FactorLayerValidationResultVO.ParameterSensitivityVO();
            vo.setScenarioCode(scenario.code);
            vo.setScenarioName(scenario.name);
            vo.setHoldingDays(scenario.holdingDays);
            vo.setLayerCount(scenario.layerCount);
            vo.setSampleLimit(scenario.sampleLimit);
            vo.setObservationCount(item.getObservationCount());
            vo.setSpreadPct(item.getSpreadPct());
            if ("BASE".equals(scenario.code)) {
                baseSpread = item.getSpreadPct();
                vo.setDeltaFromBasePct(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
                vo.setStableFlag(item.getObservationCount() != null && item.getObservationCount() >= MIN_OBSERVATIONS && item.getSpreadPct() != null);
                vo.setConclusion(vo.getStableFlag() ? "当前验证口径" : "当前口径样本不足，仅观察");
            } else {
                vo.setDeltaFromBasePct(delta(item.getSpreadPct(), baseSpread));
                vo.setStableFlag(stableSensitivity(baseSpread, item.getSpreadPct(), item.getObservationCount()));
                vo.setConclusion(sensitivityConclusion(baseSpread, item.getSpreadPct(), item.getObservationCount(), vo.getDeltaFromBasePct()));
            }
            result.add(vo);
        }
        return result;
    }

    private void addSensitivityScenario(Map<String, SensitivityScenario> scenarioMap, SensitivityScenario scenario) {
        String key = scenario.holdingDays + "_" + scenario.layerCount + "_" + scenario.sampleLimit;
        if (!scenarioMap.containsKey(key)) scenarioMap.put(key, scenario);
    }

    private FactorLayerValidationResultVO.FactorLayerItemVO buildSensitivityTotalItem(FactorLayerValidationForm base,
                                                                                      SensitivityScenario scenario,
                                                                                      Map<Long, List<QuantDailyQuoteEntity>> quoteMap,
                                                                                      Map<Long, String> typeMap,
                                                                                      QuantFactorConfigEntity config) {
        List<Observation> observations = new ArrayList<>();
        int usedSecurityCount = 0;
        for (Map.Entry<Long, List<QuantDailyQuoteEntity>> entry : quoteMap.entrySet()) {
            if (usedSecurityCount >= scenario.sampleLimit) break;
            usedSecurityCount++;
            List<QuantDailyQuoteEntity> securityQuotes = entry.getValue();
            if (securityQuotes == null || securityQuotes.isEmpty()) continue;
            securityQuotes.sort(Comparator.comparing(QuantDailyQuoteEntity::getTradeDate));
            for (int i = 59; i + scenario.holdingDays < securityQuotes.size(); i++) {
                QuantDailyQuoteEntity quote = securityQuotes.get(i);
                if (quote.getTradeDate() == null || quote.getTradeDate().isBefore(base.getStartDate()) || quote.getTradeDate().isAfter(base.getEndDate())) continue;
                QuantDailyQuoteEntity future = securityQuotes.get(i + scenario.holdingDays);
                BigDecimal forwardReturn = forwardReturn(quote.getClosePrice(), future.getClosePrice());
                if (forwardReturn == null) continue;
                QuantDecisionEngine.Metrics metrics = decisionEngine.evaluate(securityQuotes, i, config, typeMap.get(entry.getKey()));
                if (metrics == null || !metrics.isSufficient()) continue;
                observations.add(new Observation("TOTAL", "综合评分", metrics.getScore(), forwardReturn));
            }
        }
        return buildFactorItem("TOTAL", observations, scenario.layerCount);
    }

    private BigDecimal delta(BigDecimal value, BigDecimal base) {
        if (value == null || base == null) return null;
        return value.subtract(base).setScale(2, RoundingMode.HALF_UP);
    }

    private boolean stableSensitivity(BigDecimal baseSpread, BigDecimal scenarioSpread, Integer observationCount) {
        if (observationCount == null || observationCount < MIN_OBSERVATIONS || baseSpread == null || scenarioSpread == null) return false;
        if (baseSpread.compareTo(BigDecimal.ZERO) > 0 && scenarioSpread.compareTo(BigDecimal.ZERO) <= 0) return false;
        if (baseSpread.compareTo(BigDecimal.ZERO) <= 0 && scenarioSpread.compareTo(BigDecimal.ZERO) > 0) return false;
        return scenarioSpread.subtract(baseSpread).abs().compareTo(new BigDecimal("2.00")) <= 0;
    }

    private String sensitivityConclusion(BigDecimal baseSpread, BigDecimal scenarioSpread, Integer observationCount, BigDecimal delta) {
        if (observationCount == null || observationCount < MIN_OBSERVATIONS) return "扰动后样本不足，仅观察";
        if (baseSpread == null || scenarioSpread == null) return "缺少高低分组差，不能判断";
        if (baseSpread.compareTo(BigDecimal.ZERO) > 0 && scenarioSpread.compareTo(BigDecimal.ZERO) <= 0) return "扰动后方向反转，存在敏感性风险";
        if (baseSpread.compareTo(BigDecimal.ZERO) <= 0 && scenarioSpread.compareTo(BigDecimal.ZERO) > 0) return "仅扰动后转正，当前口径不稳";
        if (delta != null && delta.abs().compareTo(new BigDecimal("2.00")) > 0) return "扰动后收益差变化较大，建议继续验证";
        return "方向一致，局部参数较稳定";
    }
    private List<FactorLayerValidationResultVO.FactorCorrelationVO> buildCorrelations(List<Map<String, Integer>> rows) {
        List<FactorLayerValidationResultVO.FactorCorrelationVO> result = new ArrayList<>();
        List<String> codes = Arrays.asList("TREND", "MOMENTUM", "VOLUME", "RISK", "STABILITY", "FUNDAMENTAL");
        for (int i = 0; i < codes.size(); i++) {
            for (int j = i + 1; j < codes.size(); j++) {
                String left = codes.get(i);
                String right = codes.get(j);
                CorrelationValue value = pearson(rows, left, right);
                CorrelationValue spearman = spearman(rows, left, right);
                if (value.count <= 0 && spearman.count <= 0) continue;
                FactorLayerValidationResultVO.FactorCorrelationVO vo = new FactorLayerValidationResultVO.FactorCorrelationVO();
                vo.setFactorA(left);
                vo.setFactorAName(factorName(left));
                vo.setFactorB(right);
                vo.setFactorBName(factorName(right));
                vo.setObservationCount(Math.max(value.count, spearman.count));
                vo.setCoefficient(BigDecimal.valueOf(value.coefficient).setScale(3, RoundingMode.HALF_UP));
                vo.setSpearmanCoefficient(BigDecimal.valueOf(spearman.coefficient).setScale(3, RoundingMode.HALF_UP));
                vo.setConclusion(correlationConclusion(value.coefficient));
                vo.setSpearmanConclusion(correlationConclusion(spearman.coefficient));
                result.add(vo);
            }
        }
        result.sort(Comparator.comparing((FactorLayerValidationResultVO.FactorCorrelationVO item) -> item.getSpearmanCoefficient() == null ? item.getCoefficient().abs() : item.getSpearmanCoefficient().abs()).reversed());
        return result;
    }

    private CorrelationValue pearson(List<Map<String, Integer>> rows, String left, String right) {
        int count = 0;
        double sumX = 0;
        double sumY = 0;
        double sumX2 = 0;
        double sumY2 = 0;
        double sumXY = 0;
        for (Map<String, Integer> row : rows) {
            Integer xValue = row.get(left);
            Integer yValue = row.get(right);
            if (xValue == null || yValue == null) continue;
            double x = xValue;
            double y = yValue;
            count++;
            sumX += x;
            sumY += y;
            sumX2 += x * x;
            sumY2 += y * y;
            sumXY += x * y;
        }
        if (count < MIN_OBSERVATIONS) return new CorrelationValue(count, 0);
        double numerator = count * sumXY - sumX * sumY;
        double denominator = Math.sqrt((count * sumX2 - sumX * sumX) * (count * sumY2 - sumY * sumY));
        if (denominator == 0) return new CorrelationValue(count, 0);
        return new CorrelationValue(count, numerator / denominator);
    }

    private CorrelationValue spearman(List<Map<String, Integer>> rows, String left, String right) {
        List<ScorePair> pairs = new ArrayList<>();
        for (Map<String, Integer> row : rows) {
            Integer xValue = row.get(left);
            Integer yValue = row.get(right);
            if (xValue == null || yValue == null) continue;
            pairs.add(new ScorePair(xValue, yValue));
        }
        if (pairs.size() < MIN_OBSERVATIONS) return new CorrelationValue(pairs.size(), 0);
        double[] xRanks = rank(pairs, true);
        double[] yRanks = rank(pairs, false);
        return pearsonRanks(xRanks, yRanks, pairs.size());
    }

    private double[] rank(List<ScorePair> pairs, boolean useLeft) {
        List<Integer> indexes = new ArrayList<>();
        for (int i = 0; i < pairs.size(); i++) indexes.add(i);
        indexes.sort(Comparator.comparingInt(index -> useLeft ? pairs.get(index).left : pairs.get(index).right));
        double[] ranks = new double[pairs.size()];
        int cursor = 0;
        while (cursor < indexes.size()) {
            int end = cursor + 1;
            int value = useLeft ? pairs.get(indexes.get(cursor)).left : pairs.get(indexes.get(cursor)).right;
            while (end < indexes.size()) {
                int next = useLeft ? pairs.get(indexes.get(end)).left : pairs.get(indexes.get(end)).right;
                if (next != value) break;
                end++;
            }
            double averageRank = (cursor + 1 + end) / 2.0;
            for (int i = cursor; i < end; i++) ranks[indexes.get(i)] = averageRank;
            cursor = end;
        }
        return ranks;
    }

    private CorrelationValue pearsonRanks(double[] left, double[] right, int count) {
        double sumX = 0;
        double sumY = 0;
        double sumX2 = 0;
        double sumY2 = 0;
        double sumXY = 0;
        for (int i = 0; i < count; i++) {
            double x = left[i];
            double y = right[i];
            sumX += x;
            sumY += y;
            sumX2 += x * x;
            sumY2 += y * y;
            sumXY += x * y;
        }
        double numerator = count * sumXY - sumX * sumY;
        double denominator = Math.sqrt((count * sumX2 - sumX * sumX) * (count * sumY2 - sumY * sumY));
        if (denominator == 0) return new CorrelationValue(count, 0);
        return new CorrelationValue(count, numerator / denominator);
    }
    private String correlationConclusion(double coefficient) {
        double abs = Math.abs(coefficient);
        if (abs >= 0.8) return "高度相关，可能重复计分";
        if (abs >= 0.6) return "中高相关，建议观察权重重叠";
        if (abs >= 0.35) return "中等相关";
        return "相关性较低";
    }
    private String overallConclusion(FactorLayerValidationResultVO result) {
        if (result.getTotalObservationCount() == null || result.getTotalObservationCount() < MIN_OBSERVATIONS) {
            return "样本不足，仅观察";
        }
        Map<String, FactorLayerValidationResultVO.FactorLayerItemVO> map = new HashMap<>();
        for (FactorLayerValidationResultVO.FactorLayerItemVO item : result.getFactors()) map.put(item.getFactorCode(), item);
        FactorLayerValidationResultVO.FactorLayerItemVO total = map.get("TOTAL");
        if (total == null || total.getSpreadPct() == null) return "缺少综合评分分层结果";
        if (total.getSpreadPct().compareTo(BigDecimal.ZERO) > 0 && Boolean.TRUE.equals(result.getParameterSensitivityRisk())) {
            return "综合评分高分组跑赢低分组，但周边参数存在敏感性风险，仅建议观察";
        }
        if (total.getSpreadPct().compareTo(BigDecimal.ZERO) > 0) return "综合评分高分组跑赢低分组，因子组合具备基础分层效果";
        return "综合评分高分组未跑赢低分组，不建议仅凭当前参数提高买入权重";
    }

    private String conclusion(int count, BigDecimal spreadPct) {
        if (count < MIN_OBSERVATIONS) return "样本不足，仅观察";
        if (spreadPct == null) return "缺少高低分组差";
        if (spreadPct.compareTo(new BigDecimal("0.80")) >= 0) return "高分组明显跑赢，暂可保留";
        if (spreadPct.compareTo(BigDecimal.ZERO) > 0) return "高分组轻微跑赢，继续观察";
        return "高分组未跑赢，需谨慎调参";
    }

    private String trimToDefault(String value, String fallback) {
        if (value == null || value.trim().isEmpty()) return fallback;
        return value.trim();
    }

    private String liquidityBucketCode(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) return "UNKNOWN";
        if (amount.compareTo(new BigDecimal("1000000000")) >= 0) return "HIGH_AMOUNT";
        if (amount.compareTo(new BigDecimal("200000000")) >= 0) return "MID_AMOUNT";
        return "LOW_AMOUNT";
    }

    private String liquidityBucketName(String code) {
        if ("HIGH_AMOUNT".equals(code)) return "高成交额/大市值代理";
        if ("MID_AMOUNT".equals(code)) return "中成交额/中市值代理";
        if ("LOW_AMOUNT".equals(code)) return "低成交额/小市值代理";
        return "成交额未知";
    }

    private String styleName(String styleTag) {
        if ("ETF".equalsIgnoreCase(styleTag)) return "ETF";
        if ("INDEX".equalsIgnoreCase(styleTag)) return "指数";
        if ("STAR".equalsIgnoreCase(styleTag)) return "科创板";
        if ("CHINEXT".equalsIgnoreCase(styleTag)) return "创业板";
        if ("BSE".equalsIgnoreCase(styleTag)) return "北交所";
        if ("MAIN_BOARD".equalsIgnoreCase(styleTag)) return "主板";
        if ("CONVERTIBLE_BOND".equalsIgnoreCase(styleTag)) return "可转债";
        if ("UNKNOWN_STYLE".equalsIgnoreCase(styleTag)) return "风格待补齐";
        return styleTag;
    }
    private String factorName(String factorCode) {
        if ("TOTAL".equals(factorCode)) return "综合评分";
        if ("TREND".equals(factorCode)) return "趋势";
        if ("MOMENTUM".equals(factorCode)) return "动量";
        if ("VOLUME".equals(factorCode)) return "量价";
        if ("RISK".equals(factorCode)) return "波动风险";
        if ("STABILITY".equals(factorCode)) return "走势稳定性";
        if ("FUNDAMENTAL".equals(factorCode)) return "基本面";
        return factorCode;
    }

    private BigDecimal percent(double value) {
        return BigDecimal.valueOf(value * 100).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP);
    }



    private static class SensitivityScenario {
        private final String code;
        private final String name;
        private final int holdingDays;
        private final int layerCount;
        private final int sampleLimit;

        private SensitivityScenario(String code, String name, int holdingDays, int layerCount, int sampleLimit) {
            this.code = code;
            this.name = name;
            this.holdingDays = holdingDays;
            this.layerCount = layerCount;
            this.sampleLimit = sampleLimit;
        }
    }    private static class GroupKey {
        private final String dimensionType;
        private final String dimensionName;
        private final String groupCode;
        private final String groupName;

        private GroupKey(String dimensionType, String dimensionName, String groupCode, String groupName) {
            this.dimensionType = dimensionType;
            this.dimensionName = dimensionName;
            this.groupCode = groupCode;
            this.groupName = groupName;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof GroupKey)) return false;
            GroupKey groupKey = (GroupKey) o;
            return java.util.Objects.equals(dimensionType, groupKey.dimensionType)
                    && java.util.Objects.equals(groupCode, groupKey.groupCode);
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(dimensionType, groupCode);
        }
    }
    private static class ScorePair {
        private final int left;
        private final int right;

        private ScorePair(int left, int right) {
            this.left = left;
            this.right = right;
        }
    }
    private static class CorrelationValue {
        private final int count;
        private final double coefficient;

        private CorrelationValue(int count, double coefficient) {
            this.count = count;
            this.coefficient = coefficient;
        }
    }
    private static class Observation {
        private final String factorCode;
        private final String factorName;
        private final int score;
        private final BigDecimal forwardReturn;

        private Observation(String factorCode, String factorName, int score, BigDecimal forwardReturn) {
            this.factorCode = factorCode;
            this.factorName = factorName;
            this.score = score;
            this.forwardReturn = forwardReturn;
        }
    }
}



