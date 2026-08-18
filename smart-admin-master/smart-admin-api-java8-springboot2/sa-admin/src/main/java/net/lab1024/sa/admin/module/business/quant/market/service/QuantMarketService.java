package net.lab1024.sa.admin.module.business.quant.market.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.client.TickFlowClient;
import net.lab1024.sa.admin.module.business.quant.market.client.QuantSecurityDataClient;
import net.lab1024.sa.admin.module.business.quant.market.config.TickFlowConfig;
import net.lab1024.sa.admin.module.business.quant.market.constant.QuantDataQualityStatus;
import net.lab1024.sa.admin.module.business.quant.market.constant.QuantKlineSyncConstants;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDataQualityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.KlineSyncResultDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantKlineDataResultDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowInstrumentDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.TickFlowKlineDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDataQualityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.KlineQueryForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.form.SecurityQueryForm;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.KlineVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.RealtimeQuoteVO;
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.SecurityVO;
import net.lab1024.sa.base.common.domain.PageResult;
import net.lab1024.sa.base.common.domain.ResponseDTO;
import net.lab1024.sa.base.common.exception.BusinessException;
import net.lab1024.sa.base.common.util.SmartBeanUtil;
import net.lab1024.sa.base.common.util.SmartPageUtil;
import net.lab1024.sa.base.module.support.redis.RedisService;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.RecoverableDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLRecoverableException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 标的与行情业务实现。
 *
 * <p>负责AKShare优先的标的/日K同步、TickFlow实时行情缓存与降级，以及本地K线均线计算。</p>
 */
@Slf4j
@Service
public class QuantMarketService {

    private static final String ADJUST_FORWARD = "forward";
    private static final String QUOTE_CACHE_PREFIX = "quant:quote:";

    @Resource
    private QuantSecurityDao securityDao;
    @Resource
    private QuantDailyQuoteDao dailyQuoteDao;
    @Resource
    private QuantDataQualityDao dataQualityDao;
    @Resource
    private TickFlowClient tickFlowClient;
    @Resource
    private QuantSecurityDataClient securityDataClient;
    @Resource
    private TickFlowConfig tickFlowConfig;
    @Resource
    private RedisService redisService;
    @Resource
    private QuantDataQualityService dataQualityService;
    @Resource
    private QuantKlinePersistenceService klinePersistenceService;

    public ResponseDTO<PageResult<SecurityVO>> query(SecurityQueryForm form) {
        Page<QuantSecurityEntity> page = new Page<>(form.getPageNum(), form.getPageSize());
        LambdaQueryWrapper<QuantSecurityEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(QuantSecurityEntity::getDeletedFlag, false)
                .and(StringUtils.isNotBlank(form.getSearchWord()), w -> w
                        .like(QuantSecurityEntity::getSymbol, form.getSearchWord())
                        .or().like(QuantSecurityEntity::getCode, form.getSearchWord())
                        .or().like(QuantSecurityEntity::getSecurityName, form.getSearchWord()))
                .eq(StringUtils.isNotBlank(form.getSecurityType()), QuantSecurityEntity::getSecurityType, form.getSecurityType())
                .eq(StringUtils.isNotBlank(form.getMarket()), QuantSecurityEntity::getMarket, form.getMarket())
                .orderByAsc(QuantSecurityEntity::getSymbol);
        if ("UNCHECKED".equals(form.getQualityStatus())) {
            wrapper.apply("NOT EXISTS (SELECT 1 FROM t_quant_data_quality q WHERE q.security_id = t_quant_security.security_id AND q.adjust_type = 'forward')");
        } else if (StringUtils.isNotBlank(form.getQualityStatus())) {
            wrapper.apply("EXISTS (SELECT 1 FROM t_quant_data_quality q WHERE q.security_id = t_quant_security.security_id " +
                    "AND q.adjust_type = 'forward' AND q.quality_status = {0})", form.getQualityStatus());
        }
        Page<QuantSecurityEntity> entityPage = securityDao.selectPage(page, wrapper);
        PageResult<SecurityVO> result = SmartPageUtil.convert2PageResult(entityPage, entityPage.getRecords(), SecurityVO.class);
        if (!result.getList().isEmpty()) {
            List<Long> securityIds = result.getList().stream().map(SecurityVO::getSecurityId).collect(Collectors.toList());
            Map<Long, QuantDataQualityEntity> qualityMap = dataQualityDao.selectList(new LambdaQueryWrapper<QuantDataQualityEntity>()
                    .in(QuantDataQualityEntity::getSecurityId, securityIds)
                    .eq(QuantDataQualityEntity::getAdjustType, ADJUST_FORWARD)).stream()
                    .collect(Collectors.toMap(QuantDataQualityEntity::getSecurityId, Function.identity(), (a, b) -> a));
            for (SecurityVO security : result.getList()) {
                QuantDataQualityEntity quality = qualityMap.get(security.getSecurityId());
                if (quality == null) {
                    security.setQualityStatus("UNCHECKED");
                    security.setQualityStatusLabel("未检查");
                    continue;
                }
                security.setQualityStatus(quality.getQualityStatus());
                security.setQualityStatusLabel(dataQualityService.statusLabel(quality.getQualityStatus()));
                security.setActualKlineCount(quality.getActualCount());
                security.setExpectedKlineCount(quality.getExpectedCount());
                security.setEarliestKlineDate(quality.getEarliestDate());
                security.setLatestKlineDate(quality.getLatestDate());
                security.setExpectedLatestKlineDate(quality.getExpectedLatestDate());
                security.setMissingCount(quality.getMissingCount());
                security.setDuplicateCount(quality.getDuplicateCount());
                security.setAbnormalPriceCount(quality.getAbnormalPriceCount());
                security.setAbnormalVolumeCount(quality.getAbnormalVolumeCount());
                security.setMaxContinuousGap(quality.getMaxContinuousGap());
                security.setCalendarSource(quality.getCalendarSource());
                security.setQualityProblemReason(quality.getProblemReason());
                security.setQualityCheckTime(quality.getCheckTime());
            }
        }
        return ResponseDTO.ok(result);
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<String> syncSecurities() {
        List<TickFlowInstrumentDTO> instruments = securityDataClient.getAllInstruments();
        if (instruments.isEmpty()) {
            return ResponseDTO.userErrorParam("AKShare和TickFlow均未返回A股或ETF标的");
        }
        Map<String, QuantSecurityEntity> existingMap = securityDao.selectList(null).stream()
                .collect(Collectors.toMap(QuantSecurityEntity::getSymbol, Function.identity(), (a, b) -> a));
        int successCount = 0;
        for (TickFlowInstrumentDTO dto : instruments) {
            QuantSecurityEntity entity = existingMap.get(dto.getSymbol());
            boolean insertFlag = entity == null;
            if (insertFlag) {
                entity = new QuantSecurityEntity();
                entity.setSymbol(dto.getSymbol());
                entity.setDeletedFlag(false);
            }
            entity.setCode(dto.getCode());
            entity.setSecurityName(dto.getName());
            entity.setSecurityType(normalizeSecurityType(dto.getType()));
            entity.setMarket(dto.getExchange());
            entity.setRegion(StringUtils.defaultIfBlank(dto.getRegion(), "CN"));
            if (dto.getListingDate() != null) {
                entity.setListingDate(dto.getListingDate());
            }
            entity.setListedFlag(true);
            if (insertFlag) {
                securityDao.insert(entity);
                existingMap.put(entity.getSymbol(), entity);
            } else {
                securityDao.updateById(entity);
            }
            successCount++;
        }
        return ResponseDTO.okMsg("已通过AKShare优先数据源同步" + successCount + "只A股及ETF标的");
    }

    public ResponseDTO<String> syncDailyKlines(KlineQueryForm form) {
        KlineSyncResultDTO result = syncDailyKlinesInternal(form, true);
        return ResponseDTO.okMsg(buildKlineSyncMessage(getSecurity(form.getSecurityId()).getSecurityName(), result));
    }

    static String buildKlineSyncMessage(String securityName, KlineSyncResultDTO result) {
        StringBuilder message = new StringBuilder("数据源返回")
                .append(result.getReturnCount()).append("根").append(securityName).append("日K");
        if (StringUtils.isNotBlank(result.getDataSource())) {
            message.append("，数据源：").append(result.getDataSource());
        }
        if (result.getEarliestDate() != null && result.getLatestDate() != null) {
            message.append("，日期范围").append(result.getEarliestDate()).append("至").append(result.getLatestDate());
        }
        boolean staleByQuality = QuantDataQualityStatus.MISSING_LATEST.equals(result.getQualityStatus());
        boolean obviouslyStale = result.getLatestDate() != null && result.getLatestDate().isBefore(LocalDate.now().minusDays(10));
        if (staleByQuality || obviouslyStale) {
            message.append("；注意：最新日K明显滞后");
            if (StringUtils.isNotBlank(result.getQualityProblemReason())) {
                message.append("（").append(result.getQualityProblemReason()).append("）");
            }
        }
        return message.toString();
    }

    public KlineSyncResultDTO syncDailyKlinesForTask(KlineQueryForm form) {
        return syncDailyKlinesInternal(form, false);
    }

    private KlineSyncResultDTO syncDailyKlinesInternal(KlineQueryForm form, boolean forceRefresh) {
        QuantSecurityEntity security = getSecurity(form.getSecurityId());
        QuantKlineDataResultDTO remoteResult;
        List<TickFlowKlineDTO> klines;
        try {
            remoteResult = forceRefresh
                    ? securityDataClient.getDailyKlines(security.getSymbol(), security.getSecurityType(),
                    form.getCount(), form.getAdjustType(), true)
                    : securityDataClient.getDailyKlines(security.getSymbol(), security.getSecurityType(),
                    form.getCount(), form.getAdjustType());
            klines = remoteResult.getItems();
        } catch (RuntimeException ex) {
            markSyncFailureSafely(security.getSecurityId(), ex);
            throw ex;
        }
        if (klines.isEmpty()) {
            BusinessException ex = new BusinessException("数据源未返回" + security.getSecurityName() + "的日K数据");
            markSyncFailureSafely(security.getSecurityId(), ex);
            throw ex;
        }

        prepareCalendarSafely(security);
        RuntimeException lastException = null;
        for (int attempt = 1; attempt <= QuantKlineSyncConstants.DATABASE_MAX_ATTEMPTS; attempt++) {
            try {
                KlineSyncResultDTO result = klinePersistenceService.persist(security, form, klines);
                result.setDataSource(remoteResult.getDataSource());
                return result;
            } catch (RuntimeException ex) {
                lastException = ex;
                if (!isCommunicationFailure(ex) || attempt >= QuantKlineSyncConstants.DATABASE_MAX_ATTEMPTS) {
                    break;
                }
                log.warn("{}日K写库发生数据库通信异常，第{}次写库将使用新事务重试",
                        security.getSymbol(), attempt + 1);
            }
        }
        markSyncFailureSafely(security.getSecurityId(), lastException);
        throw lastException;
    }

    private void prepareCalendarSafely(QuantSecurityEntity security) {
        try {
            dataQualityService.prepareCalendarForKlineSync();
        } catch (RuntimeException ex) {
            if (!isCommunicationFailure(ex)) {
                throw ex;
            }
            log.warn("{}同步交易日历时数据库连接中断，将在日K短事务中使用本地行情恢复", security.getSymbol());
        }
    }

    private void markSyncFailureSafely(Long securityId, Throwable cause) {
        try {
            dataQualityService.markSyncFailure(securityId, cause == null ? "未知错误" : cause.getMessage());
        } catch (RuntimeException recordException) {
            log.error("记录证券{}日K同步失败状态时数据库异常，保留原始同步异常", securityId, recordException);
        }
    }

    static boolean isCommunicationFailure(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof RecoverableDataAccessException
                    || current instanceof SQLRecoverableException
                    || current instanceof SQLNonTransientConnectionException) {
                return true;
            }
            String className = current.getClass().getName();
            String message = current.getMessage();
            if (className.endsWith("CommunicationsException")
                    || message != null && message.toLowerCase(Locale.ROOT).contains("communications link failure")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    public ResponseDTO<List<KlineVO>> getKlines(KlineQueryForm form) {
        getSecurity(form.getSecurityId());
        int queryCount = normalizeKlineCount(form.getCount());
        List<QuantDailyQuoteEntity> source = dailyQuoteDao.selectList(new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                .select(QuantDailyQuoteEntity::getTradeDate,
                        QuantDailyQuoteEntity::getOpenPrice,
                        QuantDailyQuoteEntity::getHighPrice,
                        QuantDailyQuoteEntity::getLowPrice,
                        QuantDailyQuoteEntity::getClosePrice,
                        QuantDailyQuoteEntity::getPrevClose,
                        QuantDailyQuoteEntity::getVolume,
                        QuantDailyQuoteEntity::getAmount)
                .eq(QuantDailyQuoteEntity::getSecurityId, form.getSecurityId())
                .eq(QuantDailyQuoteEntity::getAdjustType, form.getAdjustType())
                .orderByDesc(QuantDailyQuoteEntity::getTradeDate)
                .last("LIMIT " + queryCount));
        Collections.reverse(source);
        List<KlineVO> result = SmartBeanUtil.copyList(source, KlineVO.class);
        calculateMovingAverages(result);
        return ResponseDTO.ok(result);
    }

    public List<RealtimeQuoteVO> getRealtimeQuotes(List<QuantSecurityEntity> securities, boolean forceRefresh) {
        if (CollectionUtils.isEmpty(securities)) {
            return Collections.emptyList();
        }
        Map<String, QuantSecurityEntity> securityMap = securities.stream()
                .collect(Collectors.toMap(QuantSecurityEntity::getSymbol, Function.identity()));
        List<RealtimeQuoteVO> result = new ArrayList<>();
        List<String> misses = new ArrayList<>();
        if (!forceRefresh) {
            for (QuantSecurityEntity security : securities) {
                try {
                    RealtimeQuoteVO cached = redisService.getObject(quoteCacheKey(security.getSymbol()), RealtimeQuoteVO.class);
                    if (cached == null) {
                        misses.add(security.getSymbol());
                    } else {
                        result.add(cached);
                    }
                } catch (Exception e) {
                    log.warn("读取实时行情缓存失败，将直接请求TickFlow", e);
                    misses.add(security.getSymbol());
                }
            }
        } else {
            misses.addAll(securityMap.keySet());
        }
        int batchSize = Math.max(1, tickFlowConfig.getRealtime().getMaxSymbolsPerRequest());
        for (int from = 0; from < misses.size(); from += batchSize) {
            List<String> batch = misses.subList(from, Math.min(from + batchSize, misses.size()));
            List<RealtimeQuoteVO> quotes = tickFlowClient.getRealtimeQuotes(batch);
            for (RealtimeQuoteVO quote : quotes) {
                QuantSecurityEntity security = securityMap.get(quote.getSymbol());
                if (security == null) {
                    continue;
                }
                enrichRealtimeQuote(quote, security);
                result.add(quote);
                try {
                    redisService.set(quoteCacheKey(quote.getSymbol()), quote, tickFlowConfig.getRealtime().getCacheSeconds());
                } catch (Exception e) {
                    log.warn("写入实时行情缓存失败", e);
                }
            }
        }
        result.sort((a, b) -> a.getSymbol().compareTo(b.getSymbol()));
        return result;
    }

    public QuantSecurityEntity getSecurity(Long securityId) {
        QuantSecurityEntity entity = securityDao.selectById(securityId);
        if (entity == null || Boolean.TRUE.equals(entity.getDeletedFlag())) {
            throw new BusinessException("标的不存在");
        }
        return entity;
    }

    public List<QuantSecurityEntity> getSecurities(List<Long> securityIds) {
        if (CollectionUtils.isEmpty(securityIds)) {
            return Collections.emptyList();
        }
        return securityDao.selectBatchIds(securityIds);
    }

    private void enrichRealtimeQuote(RealtimeQuoteVO quote, QuantSecurityEntity security) {
        quote.setSecurityId(security.getSecurityId());
        quote.setSecurityName(StringUtils.defaultIfBlank(quote.getSecurityName(), security.getSecurityName()));
        quote.setSecurityType(security.getSecurityType());
        List<QuantDailyQuoteEntity> history = dailyQuoteDao.selectList(new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                .eq(QuantDailyQuoteEntity::getSecurityId, security.getSecurityId())
                .eq(QuantDailyQuoteEntity::getAdjustType, ADJUST_FORWARD)
                .lt(quote.getQuoteTime() != null, QuantDailyQuoteEntity::getTradeDate, quote.getQuoteTime() == null ? null : quote.getQuoteTime().toLocalDate())
                .orderByDesc(QuantDailyQuoteEntity::getTradeDate)
                .last("LIMIT 59"));
        quote.setMa26(calculateRealtimeMa(history, quote.getLastPrice(), 26));
        quote.setMa60(calculateRealtimeMa(history, quote.getLastPrice(), 60));
        quote.setTrendStatus(resolveTrend(quote));
        quote.setDelayedFlag(quote.getQuoteTime() == null || quote.getQuoteTime().isBefore(LocalDateTime.now().minusMinutes(2)));
    }

    private BigDecimal calculateRealtimeMa(List<QuantDailyQuoteEntity> descHistory, BigDecimal currentPrice, int period) {
        if (currentPrice == null || descHistory.size() < period - 1) {
            return null;
        }
        BigDecimal total = currentPrice;
        for (int i = 0; i < period - 1; i++) {
            if (descHistory.get(i).getClosePrice() == null) {
                return null;
            }
            total = total.add(descHistory.get(i).getClosePrice());
        }
        return total.divide(BigDecimal.valueOf(period), 4, RoundingMode.HALF_UP);
    }

    private String resolveTrend(RealtimeQuoteVO quote) {
        if (quote.getLastPrice() == null || quote.getMa26() == null || quote.getMa60() == null) {
            return "数据不足";
        }
        if (quote.getLastPrice().compareTo(quote.getMa26()) >= 0 && quote.getLastPrice().compareTo(quote.getMa60()) >= 0) {
            return "趋势持有";
        }
        if (quote.getLastPrice().compareTo(quote.getMa60()) < 0) {
            return "高风险";
        }
        return "减仓观察";
    }

    private int normalizeKlineCount(Integer count) {
        if (count == null) return 250;
        return Math.min(Math.max(count, 60), 10000);
    }

    private void calculateMovingAverages(List<KlineVO> list) {
        int[] periods = {5, 10, 20, 26, 60};
        Map<Integer, BigDecimal> sums = new HashMap<>();
        for (int period : periods) {
            sums.put(period, BigDecimal.ZERO);
        }
        for (int i = 0; i < list.size(); i++) {
            BigDecimal close = list.get(i).getClosePrice();
            if (close == null) {
                continue;
            }
            for (int period : periods) {
                BigDecimal sum = sums.get(period).add(close);
                if (i >= period) {
                    sum = sum.subtract(list.get(i - period).getClosePrice());
                }
                sums.put(period, sum);
                if (i >= period - 1) {
                    BigDecimal ma = sum.divide(BigDecimal.valueOf(period), 4, RoundingMode.HALF_UP);
                    setMa(list.get(i), period, ma);
                }
            }
        }
    }

    private void setMa(KlineVO vo, int period, BigDecimal value) {
        switch (period) {
            case 5: vo.setMa5(value); break;
            case 10: vo.setMa10(value); break;
            case 20: vo.setMa20(value); break;
            case 26: vo.setMa26(value); break;
            case 60: vo.setMa60(value); break;
            default: break;
        }
    }

    private String normalizeSecurityType(String sourceType) {
        return StringUtils.defaultIfBlank(sourceType, "OTHER").toUpperCase();
    }

    private String quoteCacheKey(String symbol) {
        return redisService.generateRedisKey(QUOTE_CACHE_PREFIX, symbol);
    }
}
