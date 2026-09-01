package net.lab1024.sa.admin.module.business.quant.market.service;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import net.lab1024.sa.admin.module.business.quant.market.client.AkshareMarketDataClient;
import net.lab1024.sa.admin.module.business.quant.market.config.AkshareMarketDataConfig;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.IntradayDailyKVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.MinuteKlineVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeMarketSnapshotVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeQuoteVO;
import net.lab1024.sa.admin.module.business.quant.market.exception.QuantDataSourceErrorClassifier;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 单标的实时行情业务。
 *
 * <p>在Java侧提供短缓存和失败回退，避免多个页面同时刷新时重复穿透Python和公开数据源。</p>
 */
@Service
public class QuantRealtimeMarketService {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final List<String> PERIODS = java.util.Arrays.asList("1", "5", "15", "30", "60");

    @Resource
    private QuantSecurityDao securityDao;
    @Resource
    private AkshareMarketDataClient client;
    @Resource
    private AkshareMarketDataConfig config;
    @Resource
    private QuantDataSourceHealthService dataSourceHealthService;

    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    /**
     * 查询现价、当天动态日K和指定周期分钟K。
     *
     * @param securityId 本地标的主键
     * @param period 分钟周期：1、5、15、30或60
     * @param forceRefresh 是否跳过Java和Python的有效缓存
     */
    public ResponseDTO<RealtimeMarketSnapshotVO> getSnapshot(Long securityId, String period, boolean forceRefresh) {
        if (!client.isConfigured()) {
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.DISABLED, "AKShare本地服务", "SNAPSHOT", "AKShare盘中行情未启用或服务地址未配置"));
        }
        String safePeriod = StringUtils.defaultIfBlank(period, "1");
        if (!PERIODS.contains(safePeriod)) {
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.NO_COVERAGE, "AKShare本地服务", "SNAPSHOT", "分钟周期仅支持1、5、15、30或60分钟"));
        }
        QuantSecurityEntity security = requireSupportedSecurity(securityId);
        String cacheKey = security.getSymbol() + ":" + safePeriod;
        CacheEntry current = cache.get(cacheKey);
        if (!forceRefresh && current != null && current.expireAt.isAfter(LocalDateTime.now())) {
            dataSourceHealthService.recordCacheStatus(AkshareMarketDataClient.SOURCE_CODE, "HIT");
            return ResponseDTO.ok(current.snapshot);
        }
        dataSourceHealthService.recordCacheStatus(AkshareMarketDataClient.SOURCE_CODE, "MISS");
        try {
            JSONObject root = client.getSnapshot(
                    security.getSymbol(), security.getSecurityType(), safePeriod, forceRefresh);
            RealtimeMarketSnapshotVO snapshot = parseSnapshot(root, security, safePeriod);
            int cacheSeconds = snapshot.isStale()
                    ? 1
                    : Math.max(1, config.getCacheSeconds());
            cache.put(cacheKey, new CacheEntry(snapshot,
                    LocalDateTime.now().plusSeconds(cacheSeconds)));
            return ResponseDTO.ok(snapshot);
        } catch (RuntimeException exception) {
            if (current == null) {
                throw exception;
            }
            RealtimeMarketSnapshotVO stale = current.snapshot;
            stale.setStale(true);
            if (stale.getQuote() != null) {
                stale.getQuote().setDelayedFlag(true);
            }
            dataSourceHealthService.recordCacheStatus(AkshareMarketDataClient.SOURCE_CODE, "STALE");
            dataSourceHealthService.recordFallback(AkshareMarketDataClient.SOURCE_CODE, "实时分时刷新失败，已复用Java服务端上一条成功缓存：" + exception.getClass().getSimpleName());
            if (!stale.getWarnings().contains("AKShare刷新失败，当前展示上一次成功缓存")) {
                stale.getWarnings().add("AKShare刷新失败，当前展示上一次成功缓存");
            }
            return ResponseDTO.ok(stale);
        }
    }

    private RealtimeMarketSnapshotVO parseSnapshot(
            JSONObject root, QuantSecurityEntity security, String period) {
        RealtimeMarketSnapshotVO result = new RealtimeMarketSnapshotVO();
        result.setProvider(StringUtils.defaultIfBlank(root.getString("provider"), "AKShare"));
        result.setSource(root.getString("source"));
        result.setSecurityId(security.getSecurityId());
        result.setSymbol(security.getSymbol());
        result.setSecurityName(security.getSecurityName());
        result.setSecurityType(security.getSecurityType());
        result.setPeriod(StringUtils.defaultIfBlank(root.getString("period"), period));
        result.setMarketStatus(StringUtils.defaultIfBlank(root.getString("marketStatus"), "NO_DATA"));
        result.setDataDate(parseDate(root.getString("dataDate")));
        result.setFetchedAt(parseDateTime(root.getString("fetchedAt")));
        result.setStale(Boolean.TRUE.equals(root.getBoolean("stale")));
        result.setQuote(parseQuote(root.getJSONObject("quote"), security, result.getMarketStatus()));
        result.setIntradayDailyK(parseDailyK(root.getJSONObject("intradayDailyK")));
        result.setMinuteBars(parseMinuteBars(root.getJSONArray("minuteBars")));
        result.setWarnings(parseWarnings(root.getJSONArray("warnings")));
        return result;
    }

    private RealtimeQuoteVO parseQuote(
            JSONObject row, QuantSecurityEntity security, String marketStatus) {
        if (row == null || row.isEmpty()) {
            return null;
        }
        RealtimeQuoteVO quote = new RealtimeQuoteVO();
        quote.setSecurityId(security.getSecurityId());
        quote.setSymbol(security.getSymbol());
        quote.setSecurityName(security.getSecurityName());
        quote.setSecurityType(security.getSecurityType());
        quote.setLastPrice(row.getBigDecimal("lastPrice"));
        quote.setPrevClose(row.getBigDecimal("prevClose"));
        quote.setOpenPrice(row.getBigDecimal("openPrice"));
        quote.setHighPrice(row.getBigDecimal("highPrice"));
        quote.setLowPrice(row.getBigDecimal("lowPrice"));
        quote.setUpperLimitPrice(row.getBigDecimal("upperLimitPrice"));
        quote.setLowerLimitPrice(row.getBigDecimal("lowerLimitPrice"));
        quote.setBid1Price(row.getBigDecimal("bid1Price"));
        quote.setBid1Volume(row.getLong("bid1Volume"));
        quote.setAsk1Price(row.getBigDecimal("ask1Price"));
        quote.setAsk1Volume(row.getLong("ask1Volume"));
        quote.setLimitOrderRatio(row.getBigDecimal("limitOrderRatio"));
        quote.setVolume(row.getLong("volume"));
        quote.setAmount(row.getBigDecimal("amount"));
        quote.setTurnoverRate(row.getBigDecimal("turnoverRate"));
        quote.setTotalMarketValue(row.getBigDecimal("totalMarketValue"));
        quote.setFloatMarketValue(row.getBigDecimal("floatMarketValue"));
        quote.setPeTtm(row.getBigDecimal("peTtm"));
        quote.setChangeAmount(row.getBigDecimal("changeAmount"));
        quote.setChangePct(row.getBigDecimal("changePct"));
        quote.setQuoteTime(parseDateTime(row.getString("quoteTime")));
        quote.setSourceTimestamp(row.getLong("sourceTimestamp"));
        quote.setSession(marketStatus);
        quote.setDelayedFlag(Boolean.TRUE.equals(row.getBoolean("delayedFlag")));
        return quote;
    }

    private IntradayDailyKVO parseDailyK(JSONObject row) {
        if (row == null || row.isEmpty()) {
            return null;
        }
        IntradayDailyKVO dailyK = new IntradayDailyKVO();
        dailyK.setTradeDate(parseDate(row.getString("tradeDate")));
        dailyK.setOpenPrice(row.getBigDecimal("openPrice"));
        dailyK.setHighPrice(row.getBigDecimal("highPrice"));
        dailyK.setLowPrice(row.getBigDecimal("lowPrice"));
        dailyK.setClosePrice(row.getBigDecimal("closePrice"));
        dailyK.setPrevClose(row.getBigDecimal("prevClose"));
        dailyK.setVolume(row.getLong("volume"));
        dailyK.setAmount(row.getBigDecimal("amount"));
        dailyK.setClosed(Boolean.TRUE.equals(row.getBoolean("closed")));
        return dailyK;
    }

    private List<MinuteKlineVO> parseMinuteBars(JSONArray rows) {
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyList();
        }
        List<MinuteKlineVO> result = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            JSONObject row = rows.getJSONObject(i);
            MinuteKlineVO bar = new MinuteKlineVO();
            bar.setTime(parseDateTime(row.getString("time")));
            bar.setBarStart(parseDateTime(row.getString("barStart")));
            bar.setBarEnd(parseDateTime(row.getString("barEnd")));
            bar.setEventTime(parseDateTime(row.getString("eventTime")));
            bar.setAvailableTime(parseDateTime(row.getString("availableTime")));
            bar.setIngestedAt(LocalDateTime.now());
            bar.setOpenPrice(row.getBigDecimal("openPrice"));
            bar.setHighPrice(row.getBigDecimal("highPrice"));
            bar.setLowPrice(row.getBigDecimal("lowPrice"));
            bar.setClosePrice(row.getBigDecimal("closePrice"));
            bar.setVolume(row.getLong("volume"));
            bar.setAmount(row.getBigDecimal("amount"));
            if (bar.getBarEnd() == null) bar.setBarEnd(bar.getTime());
            if (bar.getTime() == null) bar.setTime(bar.getBarEnd());
            if (bar.getBarEnd() != null && bar.getOpenPrice() != null && bar.getClosePrice() != null) {
                result.add(bar);
            }
        }
        return result;
    }

    private List<String> parseWarnings(JSONArray rows) {
        if (rows == null || rows.isEmpty()) {
            return new ArrayList<>();
        }
        List<String> result = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            String warning = rows.getString(i);
            if (StringUtils.isNotBlank(warning)) {
                result.add(warning);
            }
        }
        return result;
    }

    private QuantSecurityEntity requireSupportedSecurity(Long securityId) {
        QuantSecurityEntity security = securityDao.selectById(securityId);
        if (security == null || Boolean.TRUE.equals(security.getDeletedFlag())) {
            throw new BusinessException("标的不存在");
        }
        if (!"STOCK".equalsIgnoreCase(security.getSecurityType())
                && !"ETF".equalsIgnoreCase(security.getSecurityType())
                && !"CONVERTIBLE_BOND".equalsIgnoreCase(security.getSecurityType())
                && !"INDEX".equalsIgnoreCase(security.getSecurityType())) {
            throw new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.NO_COVERAGE, "AKShare本地服务", "SNAPSHOT", "AKShare盘中行情当前支持A股、ETF、可转债和主要指数"));
        }
        return security;
    }

    private LocalDate parseDate(String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private LocalDateTime parseDateTime(String value) {
        if (StringUtils.isBlank(value)) {
            return null;
        }
        try {
            return LocalDateTime.parse(value, DATE_TIME);
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private static class CacheEntry {
        private final RealtimeMarketSnapshotVO snapshot;
        private final LocalDateTime expireAt;

        private CacheEntry(RealtimeMarketSnapshotVO snapshot, LocalDateTime expireAt) {
            this.snapshot = snapshot;
            this.expireAt = expireAt;
        }
    }
}
