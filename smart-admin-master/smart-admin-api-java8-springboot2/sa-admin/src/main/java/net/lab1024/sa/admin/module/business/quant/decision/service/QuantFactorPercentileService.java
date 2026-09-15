package net.lab1024.sa.admin.module.business.quant.decision.service;

import net.lab1024.sa.admin.module.business.quant.decision.domain.entity.QuantFactorConfigEntity;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.FactorScoreVO;
import net.lab1024.sa.admin.module.business.quant.decision.domain.vo.QuantFactorPercentileVO;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * 因子横向分位服务。
 *
 * <p>基于 t_quant_security 的行业/风格主数据，同时计算市场、行业内、风格内分位。
 * 样本不足或行业缺失时返回空分位并写入 note，不用空字段硬算。</p>
 */
@Service
public class QuantFactorPercentileService {

    private static final int MAX_SAMPLE_SIZE = 300;
    private static final int LOOKBACK_DAYS = 80;
    private static final int MIN_SAMPLE_SIZE = 30;
    private static final String ADJUST_FORWARD = "forward";
    private static final int CACHE_SECONDS = 300;

    private final Map<String, CachedDistribution> distributionCache = new ConcurrentHashMap<>();

    @Resource
    private QuantSecurityDao quantSecurityDao;
    @Resource
    private QuantDailyQuoteDao dailyQuoteDao;
    @Resource
    private QuantDecisionEngine decisionEngine;

    public List<QuantFactorPercentileVO> calculateMarketPercentiles(QuantSecurityEntity security, LocalDate scoreDate,
                                                                     QuantFactorConfigEntity config,
                                                                     QuantDecisionEngine.Metrics currentMetrics) {
        if (security == null || scoreDate == null || currentMetrics == null || !currentMetrics.isSufficient()) {
            return Collections.emptyList();
        }
        String securityType = normalizeSecurityType(security.getSecurityType());
        try {
            List<QuantSecurityEntity> universe = quantSecurityDao.selectBacktestUniverse(securityType);
            String industryName = trimToNull(security.getIndustryName());
            String styleTag = trimToNull(security.getStyleTag());

            Map<String, List<Integer>> marketScoreMap = cachedDistribution(
                    cacheKey("MARKET", securityType, null, scoreDate, config), security, scoreDate, config, securityType, universe);
            Map<String, List<Integer>> industryScoreMap = industryName == null ? Collections.emptyMap() : cachedDistribution(
                    cacheKey("INDUSTRY", securityType, industryName, scoreDate, config), security, scoreDate, config, securityType,
                    filterByIndustry(universe, industryName));
            Map<String, List<Integer>> styleScoreMap = styleTag == null ? Collections.emptyMap() : cachedDistribution(
                    cacheKey("STYLE", securityType, styleTag, scoreDate, config), security, scoreDate, config, securityType,
                    filterByStyle(universe, styleTag));

            if (marketScoreMap.isEmpty() && industryScoreMap.isEmpty() && styleScoreMap.isEmpty()) {
                return buildUnavailable(currentMetrics, securityType, "同类样本不足，暂不展示横向分位");
            }
            return buildResult(currentMetrics, marketScoreMap, industryScoreMap, styleScoreMap,
                    securityType, industryName, styleTag);
        } catch (Exception e) {
            return buildUnavailable(currentMetrics, securityType, "横向分位计算失败，不影响本次原始因子评分");
        }
    }

    private Map<String, List<Integer>> cachedDistribution(String cacheKey, QuantSecurityEntity security, LocalDate scoreDate,
                                                          QuantFactorConfigEntity config, String securityType,
                                                          List<QuantSecurityEntity> universe) {
        CachedDistribution cached = distributionCache.get(cacheKey);
        if (cached != null && !cached.expired()) return cached.scoreMap;
        synchronized (distributionCache) {
            cached = distributionCache.get(cacheKey);
            if (cached != null && !cached.expired()) return cached.scoreMap;
            Map<String, List<Integer>> scoreMap = buildDistribution(
                    security, scoreDate, config, securityType, universe);
            distributionCache.put(cacheKey, new CachedDistribution(scoreMap));
            return scoreMap;
        }
    }

    private Map<String, List<Integer>> buildDistribution(QuantSecurityEntity security, LocalDate scoreDate,
                                                         QuantFactorConfigEntity config, String securityType,
                                                         List<QuantSecurityEntity> universe) {
        List<QuantSecurityEntity> sampled = sampleUniverse(universe, security);
        if (sampled.isEmpty()) return Collections.emptyMap();
        Map<Long, QuantSecurityEntity> securityMap = sampled.stream()
                .filter(item -> item.getSecurityId() != null)
                .collect(Collectors.toMap(QuantSecurityEntity::getSecurityId, item -> item, (a, b) -> a));
        List<Long> ids = new ArrayList<>(securityMap.keySet());
        if (ids.isEmpty()) return Collections.emptyMap();
        List<QuantDailyQuoteEntity> quoteRows = dailyQuoteDao.selectRecentQuotesForPercentile(ids, scoreDate, ADJUST_FORWARD, LOOKBACK_DAYS);
        Map<Long, List<QuantDailyQuoteEntity>> quoteMap = quoteRows.stream()
                .filter(item -> item.getSecurityId() != null)
                .collect(Collectors.groupingBy(QuantDailyQuoteEntity::getSecurityId));
        Map<String, List<Integer>> scoreMap = new HashMap<>();
        for (Map.Entry<Long, List<QuantDailyQuoteEntity>> entry : quoteMap.entrySet()) {
            List<QuantDailyQuoteEntity> quotes = entry.getValue().stream()
                    .filter(item -> item.getTradeDate() != null && !item.getTradeDate().isAfter(scoreDate))
                    .sorted((a, b) -> a.getTradeDate().compareTo(b.getTradeDate()))
                    .collect(Collectors.toList());
            if (quotes.size() < 60 || !scoreDate.equals(quotes.get(quotes.size() - 1).getTradeDate())) continue;
            QuantSecurityEntity peer = securityMap.get(entry.getKey());
            QuantDecisionEngine.Metrics peerMetrics = decisionEngine.evaluate(quotes, quotes.size() - 1, config,
                    peer == null ? securityType : peer.getSecurityType());
            if (!peerMetrics.isSufficient()) continue;
            for (FactorScoreVO factor : peerMetrics.getFactors()) {
                if (factor.getMaxScore() == null || factor.getMaxScore() <= 0 || factor.getScore() == null) continue;
                scoreMap.computeIfAbsent(factor.getFactorCode(), key -> new ArrayList<>()).add(factor.getScore());
            }
        }
        return scoreMap;
    }

    private List<QuantFactorPercentileVO> buildResult(QuantDecisionEngine.Metrics currentMetrics,
                                                       Map<String, List<Integer>> marketScoreMap,
                                                       Map<String, List<Integer>> industryScoreMap,
                                                       Map<String, List<Integer>> styleScoreMap,
                                                       String securityType, String industryName, String styleTag) {
        List<QuantFactorPercentileVO> result = new ArrayList<>();
        for (FactorScoreVO factor : currentMetrics.getFactors()) {
            if (factor.getMaxScore() == null || factor.getMaxScore() <= 0 || factor.getScore() == null) continue;
            List<Integer> marketScores = marketScoreMap.getOrDefault(factor.getFactorCode(), Collections.emptyList());
            List<Integer> industryScores = industryScoreMap.getOrDefault(factor.getFactorCode(), Collections.emptyList());
            List<Integer> styleScores = styleScoreMap.getOrDefault(factor.getFactorCode(), Collections.emptyList());
            QuantFactorPercentileVO vo = baseVO(factor, securityType);
            vo.setSampleCount(marketScores.size());
            vo.setIndustryScopeName(industryName == null ? null : "行业：" + industryName);
            vo.setIndustrySampleCount(industryName == null ? 0 : industryScores.size());
            vo.setStyleScopeName(styleTag == null ? null : "风格：" + styleName(styleTag));
            vo.setStyleSampleCount(styleTag == null ? 0 : styleScores.size());

            List<String> notes = new ArrayList<>();
            if (marketScores.size() >= MIN_SAMPLE_SIZE) {
                vo.setMarketPercentile(percentile(factor.getScore(), marketScores));
                notes.add("市场分位按同类标的最近正式日K计算");
            } else {
                notes.add("市场样本不足，分位仅作观察");
            }
            if (industryName == null) {
                notes.add("行业缺失，无法计算行业内分位");
            } else if (industryScores.size() >= MIN_SAMPLE_SIZE) {
                vo.setIndustryPercentile(percentile(factor.getScore(), industryScores));
                notes.add("行业内分位按“" + industryName + "”样本计算");
            } else {
                notes.add("行业“" + industryName + "”有效样本不足");
            }
            if (styleTag == null) {
                notes.add("风格缺失，无法计算风格分位");
            } else if (styleScores.size() >= MIN_SAMPLE_SIZE) {
                vo.setStylePercentile(percentile(factor.getScore(), styleScores));
                notes.add("风格分位按“" + styleName(styleTag) + "”样本计算");
            } else {
                notes.add("风格“" + styleName(styleTag) + "”有效样本不足");
            }
            vo.setNote(String.join("；", notes));
            result.add(vo);
        }
        return result;
    }

    private List<QuantFactorPercentileVO> buildUnavailable(QuantDecisionEngine.Metrics currentMetrics, String securityType, String note) {
        List<QuantFactorPercentileVO> result = new ArrayList<>();
        for (FactorScoreVO factor : currentMetrics.getFactors()) {
            QuantFactorPercentileVO vo = baseVO(factor, securityType);
            vo.setSampleCount(0);
            vo.setIndustrySampleCount(0);
            vo.setStyleSampleCount(0);
            vo.setNote(note);
            result.add(vo);
        }
        return result;
    }

    private QuantFactorPercentileVO baseVO(FactorScoreVO factor, String securityType) {
        QuantFactorPercentileVO vo = new QuantFactorPercentileVO();
        vo.setFactorCode(factor.getFactorCode());
        vo.setFactorName(factor.getFactorName());
        vo.setScore(factor.getScore());
        vo.setMaxScore(factor.getMaxScore());
        vo.setScopeType("MARKET_" + securityType);
        vo.setScopeName(scopeName(securityType));
        return vo;
    }

    private BigDecimal percentile(Integer score, List<Integer> scores) {
        if (score == null || scores == null || scores.isEmpty()) return null;
        long less = scores.stream().filter(item -> item != null && item < score).count();
        long equal = scores.stream().filter(item -> Objects.equals(item, score)).count();
        BigDecimal rank = BigDecimal.valueOf(less).add(BigDecimal.valueOf(equal).multiply(new BigDecimal("0.5")));
        return rank.multiply(new BigDecimal("100")).divide(BigDecimal.valueOf(scores.size()), 2, RoundingMode.HALF_UP);
    }

    private List<QuantSecurityEntity> sampleUniverse(List<QuantSecurityEntity> universe, QuantSecurityEntity current) {
        if (universe == null || universe.isEmpty()) return current == null ? Collections.emptyList() : Collections.singletonList(current);
        Map<Long, QuantSecurityEntity> dedup = new LinkedHashMap<>();
        int size = universe.size();
        if (size <= MAX_SAMPLE_SIZE) {
            for (QuantSecurityEntity item : universe) if (item.getSecurityId() != null) dedup.put(item.getSecurityId(), item);
        } else {
            double step = (double) size / MAX_SAMPLE_SIZE;
            for (int i = 0; i < MAX_SAMPLE_SIZE; i++) {
                QuantSecurityEntity item = universe.get(Math.min(size - 1, (int) Math.floor(i * step)));
                if (item.getSecurityId() != null) dedup.put(item.getSecurityId(), item);
            }
        }
        if (current != null && current.getSecurityId() != null) dedup.put(current.getSecurityId(), current);
        return new ArrayList<>(dedup.values());
    }

    private List<QuantSecurityEntity> filterByIndustry(List<QuantSecurityEntity> universe, String industryName) {
        if (universe == null || industryName == null) return Collections.emptyList();
        return universe.stream().filter(item -> industryName.equals(trimToNull(item.getIndustryName()))).collect(Collectors.toList());
    }

    private List<QuantSecurityEntity> filterByStyle(List<QuantSecurityEntity> universe, String styleTag) {
        if (universe == null || styleTag == null) return Collections.emptyList();
        return universe.stream().filter(item -> styleTag.equals(trimToNull(item.getStyleTag()))).collect(Collectors.toList());
    }

    private String normalizeSecurityType(String securityType) {
        if ("ETF".equalsIgnoreCase(securityType)) return "ETF";
        if ("STOCK".equalsIgnoreCase(securityType)) return "STOCK";
        return "ALL";
    }

    private String cacheKey(String scopeType, String securityType, String scopeName, LocalDate scoreDate, QuantFactorConfigEntity config) {
        return scopeType + "|" + securityType + "|" + (scopeName == null ? "ALL" : scopeName) + "|" + scoreDate
                + "|" + config.getTrendWeight() + "|" + config.getMomentumWeight()
                + "|" + config.getVolumeWeight() + "|" + config.getRiskWeight() + "|" + config.getStabilityWeight()
                + "|" + config.getFundamentalWeight();
    }

    private String scopeName(String securityType) {
        if ("ETF".equals(securityType)) return "ETF同类市场";
        if ("STOCK".equals(securityType)) return "A股同类市场";
        return "全市场样本";
    }

    private String styleName(String styleTag) {
        if ("ETF".equalsIgnoreCase(styleTag)) return "ETF";
        if ("STAR".equalsIgnoreCase(styleTag)) return "科创板";
        if ("CHINEXT".equalsIgnoreCase(styleTag)) return "创业板";
        if ("BSE".equalsIgnoreCase(styleTag)) return "北交所";
        if ("MAIN_BOARD".equalsIgnoreCase(styleTag)) return "主板";
        if ("CONVERTIBLE_BOND".equalsIgnoreCase(styleTag)) return "可转债";
        return styleTag;
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String text = value.trim();
        return text.isEmpty() ? null : text;
    }

    private static class CachedDistribution {
        private final Map<String, List<Integer>> scoreMap;
        private final LocalDateTime expireTime;

        private CachedDistribution(Map<String, List<Integer>> scoreMap) {
            this.scoreMap = scoreMap == null ? Collections.emptyMap() : scoreMap;
            this.expireTime = LocalDateTime.now().plusSeconds(CACHE_SECONDS);
        }

        private boolean expired() {
            return LocalDateTime.now().isAfter(expireTime);
        }
    }
}
