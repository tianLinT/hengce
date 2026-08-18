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
 * <p>第一版只做市场/同类标的分位。行业、风格分位依赖稳定行业和风格主数据，不能用空字段硬算。</p>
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
        try {
            String securityType = normalizeSecurityType(security.getSecurityType());
            String cacheKey = cacheKey(securityType, scoreDate, config);
            CachedDistribution cached = distributionCache.get(cacheKey);
            Map<String, List<Integer>> scoreMap;
            if (cached != null && !cached.expired()) {
                scoreMap = cached.scoreMap;
            } else {
                scoreMap = buildDistribution(security, scoreDate, config, securityType);
                distributionCache.put(cacheKey, new CachedDistribution(scoreMap));
            }
            if (scoreMap.isEmpty()) return buildUnavailable(currentMetrics, securityType, "同类样本不足，暂不展示横向分位");
            return buildResult(currentMetrics, scoreMap, securityType);
        } catch (Exception e) {
            return buildUnavailable(currentMetrics, normalizeSecurityType(security.getSecurityType()), "横向分位计算失败，不影响本次原始因子评分");
        }
    }

    private Map<String, List<Integer>> buildDistribution(QuantSecurityEntity security, LocalDate scoreDate,
                                                         QuantFactorConfigEntity config, String securityType) {
        List<QuantSecurityEntity> universe = quantSecurityDao.selectBacktestUniverse(securityType);
        List<QuantSecurityEntity> sampled = sampleUniverse(universe, security);
        if (sampled.isEmpty()) return Collections.emptyMap();
        Map<Long, QuantSecurityEntity> securityMap = sampled.stream()
                .filter(item -> item.getSecurityId() != null)
                .collect(Collectors.toMap(QuantSecurityEntity::getSecurityId, item -> item, (a, b) -> a));
        List<Long> ids = new ArrayList<>(securityMap.keySet());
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
    private List<QuantFactorPercentileVO> buildResult(QuantDecisionEngine.Metrics currentMetrics, Map<String, List<Integer>> scoreMap,
                                                       String securityType) {
        List<QuantFactorPercentileVO> result = new ArrayList<>();
        for (FactorScoreVO factor : currentMetrics.getFactors()) {
            if (factor.getMaxScore() == null || factor.getMaxScore() <= 0 || factor.getScore() == null) continue;
            List<Integer> scores = scoreMap.getOrDefault(factor.getFactorCode(), Collections.emptyList());
            QuantFactorPercentileVO vo = baseVO(factor, securityType);
            vo.setSampleCount(scores.size());
            if (scores.size() < MIN_SAMPLE_SIZE) {
                vo.setNote("有效样本不足，分位仅作观察");
            } else {
                vo.setMarketPercentile(percentile(factor.getScore(), scores));
                vo.setNote("与同类标的最近正式日K横向比较，分位越高表示该因子越靠前");
            }
            result.add(vo);
        }
        return result;
    }

    private List<QuantFactorPercentileVO> buildUnavailable(QuantDecisionEngine.Metrics currentMetrics, String securityType, String note) {
        List<QuantFactorPercentileVO> result = new ArrayList<>();
        for (FactorScoreVO factor : currentMetrics.getFactors()) {
            QuantFactorPercentileVO vo = baseVO(factor, securityType);
            vo.setSampleCount(0);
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
            for (QuantSecurityEntity item : universe) dedup.put(item.getSecurityId(), item);
        } else {
            double step = (double) size / MAX_SAMPLE_SIZE;
            for (int i = 0; i < MAX_SAMPLE_SIZE; i++) {
                QuantSecurityEntity item = universe.get(Math.min(size - 1, (int) Math.floor(i * step)));
                dedup.put(item.getSecurityId(), item);
            }
        }
        if (current != null && current.getSecurityId() != null) dedup.put(current.getSecurityId(), current);
        return new ArrayList<>(dedup.values());
    }

    private String normalizeSecurityType(String securityType) {
        if ("ETF".equalsIgnoreCase(securityType)) return "ETF";
        if ("STOCK".equalsIgnoreCase(securityType)) return "STOCK";
        return "ALL";
    }

    private String cacheKey(String securityType, LocalDate scoreDate, QuantFactorConfigEntity config) {
        return securityType + "|" + scoreDate + "|" + config.getTrendWeight() + "|" + config.getMomentumWeight()
                + "|" + config.getVolumeWeight() + "|" + config.getRiskWeight() + "|" + config.getStabilityWeight()
                + "|" + config.getFundamentalWeight();
    }

    private String scopeName(String securityType) {
        if ("ETF".equals(securityType)) return "ETF同类市场";
        if ("STOCK".equals(securityType)) return "A股同类市场";
        return "全市场样本";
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