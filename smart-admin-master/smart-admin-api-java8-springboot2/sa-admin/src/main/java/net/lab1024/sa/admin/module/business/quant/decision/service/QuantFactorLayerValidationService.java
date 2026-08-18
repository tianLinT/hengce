package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.form.FactorLayerValidationForm;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorLayerValidationResultVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorScoreVO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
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

        Map<Long, String> typeMap = sampled.stream().collect(Collectors.toMap(QuantSecurityEntity::getSecurityId, QuantSecurityEntity::getSecurityType));
        Map<Long, List<QuantDailyQuoteEntity>> quoteMap = quotes.stream().collect(Collectors.groupingBy(QuantDailyQuoteEntity::getSecurityId, LinkedHashMap::new, Collectors.toList()));
        Map<String, List<Observation>> observationMap = new LinkedHashMap<>();
        observationMap.put("TOTAL", new ArrayList<>());
        for (String factorCode : Arrays.asList("TREND", "MOMENTUM", "VOLUME", "RISK", "STABILITY", "FUNDAMENTAL")) {
            observationMap.put(factorCode, new ArrayList<>());
        }

        List<Map<String, Integer>> correlationRows = new ArrayList<>();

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
                observationMap.get("TOTAL").add(new Observation("TOTAL", "综合评分", metrics.getScore(), forwardReturn));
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
        result.setConclusion(overallConclusion(result));
        result.setNote("评分使用T日及以前数据，未来收益使用T+" + normalized.getHoldingDays() + "个交易日收盘价；样本不足或高低分组收益差不稳定时仅作为观察，不建议据此单独调参。");
        return ResponseDTO.ok(result);
    }

    private FactorLayerValidationForm normalize(FactorLayerValidationForm form) {
        FactorLayerValidationForm normalized = form == null ? new FactorLayerValidationForm() : form;
        if (normalized.getSecurityType() == null || normalized.getSecurityType().trim().isEmpty()) normalized.setSecurityType("STOCK");
        if (normalized.getAdjustType() == null || normalized.getAdjustType().trim().isEmpty()) normalized.setAdjustType("forward");
        if (normalized.getLayerCount() == null) normalized.setLayerCount(5);
        if (normalized.getHoldingDays() == null) normalized.setHoldingDays(5);
        if (normalized.getSampleLimit() == null) normalized.setSampleLimit(200);
        normalized.setLayerCount(Math.max(3, Math.min(10, normalized.getLayerCount())));
        normalized.setHoldingDays(Math.max(1, Math.min(60, normalized.getHoldingDays())));
        normalized.setSampleLimit(Math.max(20, Math.min(1000, normalized.getSampleLimit())));
        if (normalized.getEndDate() == null) normalized.setEndDate(LocalDate.now().minusDays(normalized.getHoldingDays() + 1));
        if (normalized.getStartDate() == null) normalized.setStartDate(normalized.getEndDate().minusMonths(6));
        if (normalized.getStartDate().isAfter(normalized.getEndDate())) {
            LocalDate start = normalized.getEndDate();
            normalized.setEndDate(normalized.getStartDate());
            normalized.setStartDate(start);
        }
        return normalized;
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


    private List<FactorLayerValidationResultVO.FactorCorrelationVO> buildCorrelations(List<Map<String, Integer>> rows) {
        List<FactorLayerValidationResultVO.FactorCorrelationVO> result = new ArrayList<>();
        List<String> codes = Arrays.asList("TREND", "MOMENTUM", "VOLUME", "RISK", "STABILITY", "FUNDAMENTAL");
        for (int i = 0; i < codes.size(); i++) {
            for (int j = i + 1; j < codes.size(); j++) {
                String left = codes.get(i);
                String right = codes.get(j);
                CorrelationValue value = pearson(rows, left, right);
                if (value.count <= 0) continue;
                FactorLayerValidationResultVO.FactorCorrelationVO vo = new FactorLayerValidationResultVO.FactorCorrelationVO();
                vo.setFactorA(left);
                vo.setFactorAName(factorName(left));
                vo.setFactorB(right);
                vo.setFactorBName(factorName(right));
                vo.setObservationCount(value.count);
                vo.setCoefficient(BigDecimal.valueOf(value.coefficient).setScale(3, RoundingMode.HALF_UP));
                vo.setConclusion(correlationConclusion(value.coefficient));
                result.add(vo);
            }
        }
        result.sort(Comparator.comparing((FactorLayerValidationResultVO.FactorCorrelationVO item) -> item.getCoefficient().abs()).reversed());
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
