package net.lab1024.sa.admin.module.business.quant.market.service;

import com.alibaba.fastjson.JSON;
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
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantTradeCalendarDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.KlineSyncResultDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.KlineFetchResultDTO;
import net.lab1024.sa.admin.module.business.quant.market.domain.dto.QuantDailyQuoteSummaryDTO;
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
import net.lab1024.sa.admin.module.business.quant.market.domain.vo.SecurityCoverageVO;
import net.lab1024.sa.base.common.domain.PageResult;
import net.lab1024.sa.admin.module.business.quant.market.exception.QuantDataSourceErrorClassifier;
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
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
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
    private static final String KLINE_CACHE_PREFIX = "quant:kline:";
    private static final int KLINE_CACHE_SECONDS = 60;
    private static final int REDEMPTION_STATUS_STALE_HOURS = 72;

    @Resource
    private QuantSecurityDao securityDao;
    @Resource
    private QuantDailyQuoteDao dailyQuoteDao;
    @Resource
    private QuantDataQualityDao dataQualityDao;
    @Resource
    private QuantTradeCalendarDao tradeCalendarDao;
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
    @Resource
    private QuantSecurityMasterDataService securityMasterDataService;

    public ResponseDTO<PageResult<SecurityVO>> query(SecurityQueryForm form) {
        Page<QuantSecurityEntity> page = new Page<>(form.getPageNum(), form.getPageSize());
        LambdaQueryWrapper<QuantSecurityEntity> wrapper = new LambdaQueryWrapper<>();
        // 概念板块是独立行情标的：仅在未指定概念类型/风格时从股票主池排除。
        // 之前只要 securityType 为空就无条件排除 CONCEPT，导致选择“风格=概念板块”仍返回空列表。
        boolean includeConcept = "CONCEPT".equals(form.getSecurityType()) || "CONCEPT".equals(form.getStyleTag());
        wrapper.eq(QuantSecurityEntity::getDeletedFlag, false)
                .ne(QuantSecurityEntity::getSecurityType, "CONVERTIBLE_BOND")
                .ne(!includeConcept && StringUtils.isBlank(form.getSecurityType()), QuantSecurityEntity::getSecurityType, "CONCEPT")
                .eq(!Boolean.TRUE.equals(form.getIncludeInactive()), QuantSecurityEntity::getListedFlag, true)
                .and(StringUtils.isNotBlank(form.getSearchWord()), w -> w
                        .like(QuantSecurityEntity::getSymbol, form.getSearchWord())
                        .or().like(QuantSecurityEntity::getCode, form.getSearchWord())
                        .or().like(QuantSecurityEntity::getSecurityName, form.getSearchWord()))
                .eq(StringUtils.isNotBlank(form.getSecurityType()), QuantSecurityEntity::getSecurityType, form.getSecurityType())
                .eq(StringUtils.isNotBlank(form.getMarket()), QuantSecurityEntity::getMarket, form.getMarket())
                .eq(StringUtils.isNotBlank(form.getIndustryName()), QuantSecurityEntity::getIndustryName, form.getIndustryName())
                .last("ORDER BY CASE WHEN listed_flag = 1 THEN 0 ELSE 1 END, CASE " +
                        "WHEN security_type = 'STOCK' AND (style_tag = 'MAIN_BOARD' OR code REGEXP '^(000|001|002|003|600|601|603|605)[0-9]{3}$') THEN 0 " +
                        "WHEN security_type = 'STOCK' THEN 1 " +
                        "WHEN security_type = 'ETF' THEN 2 " +
                        "WHEN security_type = 'CONVERTIBLE_BOND' THEN 3 " +
                        "WHEN security_type = 'INDEX' THEN 4 ELSE 5 END, symbol ASC");
        if (StringUtils.isNotBlank(form.getStyleTag())) {
            if ("CONCEPT".equals(form.getStyleTag())) {
                // 兼容早期已落库但 style_tag 尚未回填的独立概念标的。
                wrapper.and(w -> w.eq(QuantSecurityEntity::getStyleTag, "CONCEPT")
                        .or().eq(QuantSecurityEntity::getSecurityType, "CONCEPT"));
            } else {
                wrapper.eq(QuantSecurityEntity::getStyleTag, form.getStyleTag());
            }
        }
        // 支持“PCB/存储芯片”这类多概念输入，按任一概念命中；独立概念标的的 concept_names
        // 保存的是单个板块名称，不能把整段输入作为一个模糊词查询。
        if (StringUtils.isNotBlank(form.getConceptKeyword())) {
            List<String> conceptKeywords = Arrays.stream(form.getConceptKeyword().split("[,，/、\\s]+"))
                    .map(StringUtils::trim)
                    .filter(StringUtils::isNotBlank)
                    .distinct()
                    .collect(Collectors.toList());
            if (!conceptKeywords.isEmpty()) {
                wrapper.and(w -> {
                    for (int i = 0; i < conceptKeywords.size(); i++) {
                        if (i > 0) w.or();
                        w.like(QuantSecurityEntity::getConceptNames, conceptKeywords.get(i));
                    }
                });
            }
        }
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
            Map<Long, QuantDailyQuoteSummaryDTO> quoteSummaryMap = dailyQuoteDao
                    .selectQuoteSummariesBySecurityIds(securityIds, ADJUST_FORWARD).stream()
                    .collect(Collectors.toMap(QuantDailyQuoteSummaryDTO::getSecurityId, Function.identity(), (a, b) -> a));
            LocalDate latestTradingDate = tradeCalendarDao.selectLatestTradingDate();
            for (SecurityVO security : result.getList()) {
                applyMasterDataStatusLabel(security);
                QuantDataQualityEntity quality = qualityMap.get(security.getSecurityId());
                if (quality == null) {
                    security.setQualityStatus("UNCHECKED");
                    security.setQualityStatusLabel("未检查");
                    applyActualDailyQuoteSummary(security, quoteSummaryMap.get(security.getSecurityId()), latestTradingDate);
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
                applyActualDailyQuoteSummary(security, quoteSummaryMap.get(security.getSecurityId()), latestTradingDate);
            }
        }
        return ResponseDTO.ok(result);
    }

    @Transactional(rollbackFor = Exception.class)
    public ResponseDTO<String> syncSecurities() {
        List<TickFlowInstrumentDTO> instruments = new ArrayList<>(securityDataClient.getAllInstruments());
        List<TickFlowInstrumentDTO> convertibleBonds = securityDataClient.getConvertibleBonds();
        if (CollectionUtils.isNotEmpty(convertibleBonds)) {
            instruments.addAll(convertibleBonds);
        }
        List<TickFlowInstrumentDTO> indexes = securityDataClient.getIndexInstruments();
        if (CollectionUtils.isNotEmpty(indexes)) {
            instruments.addAll(indexes);
        }
        if (instruments.isEmpty()) {
            return ResponseDTO.userErrorParam("AKShare和TickFlow均未返回A股、ETF、可转债或指数标的");
        }
        Map<String, QuantSecurityEntity> existingMap = securityDao.selectList(null).stream()
                .collect(Collectors.toMap(QuantSecurityEntity::getSymbol, Function.identity(), (a, b) -> a));
        int successCount = 0;
        int convertibleCount = 0;
        int indexCount = 0;
        for (TickFlowInstrumentDTO dto : instruments) {
            if (StringUtils.isBlank(dto.getSymbol())) {
                continue;
            }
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
            applySecurityMasterData(entity, dto);
            securityMasterDataService.fillDefaultMasterData(entity);
            if (insertFlag) {
                securityDao.insert(entity);
                existingMap.put(entity.getSymbol(), entity);
            } else {
                securityDao.updateById(entity);
            }
            if ("CONVERTIBLE_BOND".equals(entity.getSecurityType())) {
                convertibleCount++;
            } else if ("INDEX".equals(entity.getSecurityType())) {
                indexCount++;
            }
            successCount++;
        }
        String masterDataMessage = securityMasterDataService.refreshIndustryStyleFromExistingData();
        int stockEtfCount = Math.max(0, successCount - convertibleCount - indexCount);
        return ResponseDTO.okMsg("已通过AKShare优先数据源同步" + stockEtfCount + "只A股/ETF、" + convertibleCount + "只可转债、" + indexCount + "只指数；" + masterDataMessage);
    }

    public ResponseDTO<SecurityCoverageVO> coverage() {
        List<QuantSecurityEntity> securities = securityDao.selectList(new LambdaQueryWrapper<QuantSecurityEntity>()
                .eq(QuantSecurityEntity::getDeletedFlag, false)
                .eq(QuantSecurityEntity::getListedFlag, true)
                .ne(QuantSecurityEntity::getSecurityType, "CONVERTIBLE_BOND")
                .ne(QuantSecurityEntity::getSecurityType, "CONCEPT"));
        SecurityCoverageVO result = new SecurityCoverageVO();
        Map<String, SecurityCoverageVO.TypeCoverage> typeMap = new HashMap<>();
        Set<String> validIndustries = new HashSet<>();
        for (QuantSecurityEntity security : securities) {
            accumulateCoverage(result, security);
            String type = normalizeSecurityType(security.getSecurityType());
            if ("STOCK".equals(type)) {
                result.setStockCount(result.getStockCount() + 1);
                if (hasMeaningfulIndustry(security.getIndustryName())) {
                    result.setIndustryCoveredCount(result.getIndustryCoveredCount() + 1);
                    validIndustries.add(security.getIndustryName().trim());
                } else {
                    result.setIndustryMissingCount(result.getIndustryMissingCount() + 1);
                }
                if (hasMeaningfulConcept(security.getConceptNames())) {
                    result.setConceptCoveredCount(result.getConceptCoveredCount() + 1);
                } else {
                    result.setConceptMissingCount(result.getConceptMissingCount() + 1);
                }
            }
            SecurityCoverageVO.TypeCoverage typeCoverage = typeMap.computeIfAbsent(type, key -> {
                SecurityCoverageVO.TypeCoverage item = new SecurityCoverageVO.TypeCoverage();
                item.setSecurityType(key);
                item.setSecurityTypeLabel(securityTypeLabel(key));
                item.setNote(typeCoverageNote(key));
                return item;
            });
            accumulateCoverage(typeCoverage, security);
        }
        result.setCoveragePct(calculateCoveragePct(result.getAvailableCount(), result.getPartialCount(), result.getTotalCount()));
        result.setIndustryCount(validIndustries.size());
        result.setIndustryCoveragePct(calculateCoveragePct(result.getIndustryCoveredCount(), 0, result.getStockCount()));
        result.setConceptCoveragePct(calculateCoveragePct(result.getConceptCoveredCount(), 0, result.getStockCount()));
        List<SecurityCoverageVO.TypeCoverage> typeCoverages = new ArrayList<>(typeMap.values());
        typeCoverages.sort((a, b) -> StringUtils.defaultString(a.getSecurityType()).compareTo(StringUtils.defaultString(b.getSecurityType())));
        for (SecurityCoverageVO.TypeCoverage typeCoverage : typeCoverages) {
            typeCoverage.setCoveragePct(calculateCoveragePct(typeCoverage.getAvailableCount(), typeCoverage.getPartialCount(), typeCoverage.getTotalCount()));
        }
        result.setTypeCoverages(typeCoverages);
        return ResponseDTO.ok(result);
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
        if (StringUtils.isNotBlank(result.getQualityStatus())) {
            message.append("；质量巡检：").append(qualityStatusLabel(result.getQualityStatus()));
            if (!QuantDataQualityStatus.COMPLETE.equals(result.getQualityStatus())
                    && StringUtils.isNotBlank(result.getQualityProblemReason())
                    && !staleByQuality) {
                message.append("（").append(result.getQualityProblemReason()).append("）");
            }
        } else if (StringUtils.isNotBlank(result.getQualityProblemReason())) {
            message.append("；质量巡检未完成（").append(result.getQualityProblemReason()).append("）");
        }
        return message.toString();
    }

    private static String qualityStatusLabel(String status) {
        if (QuantDataQualityStatus.COMPLETE.equals(status)) return "完整";
        if (QuantDataQualityStatus.INSUFFICIENT_HISTORY.equals(status)) return "历史不足";
        if (QuantDataQualityStatus.MISSING_LATEST.equals(status)) return "缺少最新数据";
        if (QuantDataQualityStatus.MIDDLE_GAP.equals(status)) return "中间缺口";
        if (QuantDataQualityStatus.PRICE_ANOMALY.equals(status)) return "价格异常";
        if (QuantDataQualityStatus.VOLUME_ANOMALY.equals(status)) return "成交量异常";
        if (QuantDataQualityStatus.DUPLICATE_KLINE.equals(status)) return "重复K线";
        if (QuantDataQualityStatus.ADJUST_ANOMALY.equals(status)) return "复权异常";
        if (QuantDataQualityStatus.NO_TRADING_CALENDAR.equals(status)) return "交易日历缺失";
        if (QuantDataQualityStatus.SYNC_FAILED.equals(status)) return "同步失败";
        return status;
    }

    public KlineSyncResultDTO syncDailyKlinesForTask(KlineQueryForm form) {
        return syncDailyKlinesInternal(form, false);
    }

    /** 仅拉取远程日K，供批量落库任务在事务外并发执行。 */
    public KlineFetchResultDTO fetchDailyKlinesForTask(KlineQueryForm form) {
        return fetchDailyKlines(form, false, true);
    }

    /**
     * 批量任务复用已加载的证券对象，并跳过每只标的重复刷新交易日历。
     */
    public KlineFetchResultDTO fetchDailyKlinesForTask(QuantSecurityEntity security,
                                                        KlineQueryForm form,
                                                        boolean calendarPrepared) {
        return fetchDailyKlines(security, form, false, !calendarPrepared);
    }

    /** 批量任务开始前准备一次交易日历，后续标的复用该结果。 */
    public void prepareDailyKlineSyncCalendar() {
        prepareCalendarSafely(null);
    }

    /** 将一批已拉取的日K统一写入数据库，再逐只刷新质量和缓存。 */
    public Map<Long, KlineSyncResultDTO> persistDailyKlineBatch(List<KlineFetchResultDTO> fetchedItems) {
        return persistDailyKlineBatch(fetchedItems, true);
    }

    /**
     * Batch backfills defer per-security quality checks until the final
     * quality pass. This keeps the write transaction focused on K-line rows
     * instead of repeating several quality/security updates for every symbol.
     */
    public Map<Long, KlineSyncResultDTO> persistDailyKlineBatch(
            List<KlineFetchResultDTO> fetchedItems, boolean refreshQuality) {
        if (fetchedItems == null || fetchedItems.isEmpty()) return Collections.emptyMap();
        List<QuantKlinePersistenceService.BatchItem> batchItems = fetchedItems.stream()
                .map(item -> new QuantKlinePersistenceService.BatchItem(
                        item.getSecurity().getSecurityId(), item.getForm().getAdjustType(),
                        item.getRemoteResult().getItems()))
                .collect(Collectors.toList());
        RuntimeException lastException = null;
        Map<Long, KlineSyncResultDTO> resultMap = null;
        for (int attempt = 1; attempt <= QuantKlineSyncConstants.DATABASE_MAX_ATTEMPTS; attempt++) {
            try {
                resultMap = klinePersistenceService.persistBatch(batchItems);
                break;
            } catch (RuntimeException exception) {
                lastException = exception;
                if (!isCommunicationFailure(exception) || attempt >= QuantKlineSyncConstants.DATABASE_MAX_ATTEMPTS) {
                    throw exception;
                }
                log.warn("批量日K写库发生数据库通信异常，第{}次写库将使用新事务重试", attempt + 1);
            }
        }
        if (resultMap == null) throw lastException;
        for (KlineFetchResultDTO fetched : fetchedItems) {
            KlineSyncResultDTO result = resultMap.get(fetched.getSecurity().getSecurityId());
            if (result == null) continue;
            result.setDataSource(fetched.getRemoteResult().getDataSource());
            if (refreshQuality) {
                attachQualitySafely(fetched.getSecurity(), fetched.getForm(), result);
            }
            evictKlineCache(fetched.getSecurity().getSecurityId(), fetched.getForm().getAdjustType());
        }
        return resultMap;
    }

    private KlineSyncResultDTO syncDailyKlinesInternal(KlineQueryForm form, boolean forceRefresh) {
        KlineFetchResultDTO fetched = fetchDailyKlines(form, forceRefresh, true);
        return persistFetchedDailyKline(fetched);
    }

    private KlineFetchResultDTO fetchDailyKlines(KlineQueryForm form, boolean forceRefresh) {
        return fetchDailyKlines(form, forceRefresh, true);
    }

    private KlineFetchResultDTO fetchDailyKlines(KlineQueryForm form, boolean forceRefresh,
                                                  boolean prepareCalendar) {
        QuantSecurityEntity security = getSecurity(form.getSecurityId());
        return fetchDailyKlines(security, form, forceRefresh, prepareCalendar);
    }

    private KlineFetchResultDTO fetchDailyKlines(QuantSecurityEntity security, KlineQueryForm form,
                                                  boolean forceRefresh, boolean prepareCalendar) {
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
            BusinessException ex = new BusinessException(QuantDataSourceErrorClassifier.format(QuantDataSourceErrorClassifier.Category.EMPTY_DATA, "AKShare/TickFlow", "DAILY_KLINE", "数据源未返回" + security.getSecurityName() + "的日K数据"));
            markSyncFailureSafely(security.getSecurityId(), ex);
            throw ex;
        }

        if (prepareCalendar) {
            prepareCalendarSafely(security);
        }
        return new KlineFetchResultDTO(security, form, remoteResult);
    }

    private KlineSyncResultDTO persistFetchedDailyKline(KlineFetchResultDTO fetched) {
        QuantSecurityEntity security = fetched.getSecurity();
        KlineQueryForm form = fetched.getForm();
        QuantKlineDataResultDTO remoteResult = fetched.getRemoteResult();
        RuntimeException lastException = null;
        for (int attempt = 1; attempt <= QuantKlineSyncConstants.DATABASE_MAX_ATTEMPTS; attempt++) {
            try {
                KlineSyncResultDTO result = klinePersistenceService.persist(security, form, remoteResult.getItems());
                attachQualitySafely(security, form, result);
                result.setDataSource(remoteResult.getDataSource());
                evictKlineCache(security.getSecurityId(), form.getAdjustType());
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

    private void attachQualitySafely(QuantSecurityEntity security, KlineQueryForm form, KlineSyncResultDTO result) {
        if (!ADJUST_FORWARD.equals(normalizeAdjustType(form.getAdjustType()))) {
            return;
        }
        try {
            QuantDataQualityEntity quality = dataQualityService.checkSecurityLocal(security.getSecurityId());
            if (quality != null) {
                result.setQualityStatus(quality.getQualityStatus());
                result.setQualityProblemReason(quality.getProblemReason());
            }
            updateFullKlineSyncMarkSafely(security, form, result, quality);
        } catch (RuntimeException ex) {
            result.setQualityProblemReason("日K已写入，质量巡检未完成：" + StringUtils.left(StringUtils.defaultString(ex.getMessage(), "未知错误"), 200));
            log.warn("{}日K已写入，但数据质量巡检失败，不影响本次同步结果: {}", security.getSymbol(), ex.getMessage());
        }
    }

    private void updateFullKlineSyncMarkSafely(QuantSecurityEntity security, KlineQueryForm form,
                                               KlineSyncResultDTO result, QuantDataQualityEntity quality) {
        if (form.getCount() == null || form.getCount() < QuantKlineSyncConstants.FULL_HISTORY_COUNT) {
            return;
        }
        try {
            security.setFullKlineSyncedFlag(quality != null && QuantDataQualityStatus.COMPLETE.equals(quality.getQualityStatus()));
            security.setFullKlineSyncTime(LocalDateTime.now());
            security.setFullKlineSyncCount(quality == null ? result.getWriteCount() : quality.getActualCount());
            securityDao.updateById(security);
        } catch (RuntimeException ex) {
            log.warn("{}完整日K同步标记更新失败，不影响K线写入和质量结果: {}", security.getSymbol(), ex.getMessage());
        }
    }
    private void prepareCalendarSafely(QuantSecurityEntity security) {
        try {
            dataQualityService.prepareCalendarForKlineSync();
        } catch (RuntimeException ex) {
            if (!isCommunicationFailure(ex)) {
                throw ex;
            }
            log.warn("{}同步交易日历时数据库连接中断，将在日K短事务中使用本地行情恢复",
                    security == null ? "批量任务" : security.getSymbol());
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
        QuantSecurityEntity security = getSecurity(form.getSecurityId());
        int queryCount = normalizeKlineCount(form.getCount());
        String adjust = normalizeAdjustType(form.getAdjustType());
        String cacheKey = klineCacheKey(form.getSecurityId(), adjust, queryCount);
        try {
            String cached = redisService.get(cacheKey);
            if (StringUtils.isNotBlank(cached)) {
                List<KlineVO> cachedRows = JSON.parseArray(cached, KlineVO.class);
                if (cachedRows != null) {
                    return ResponseDTO.ok(cachedRows);
                }
            }
        } catch (Exception ex) {
            log.warn("读取K线缓存失败，改查数据库 securityId={}, adjustType={}, count={}", form.getSecurityId(), adjust, queryCount, ex);
        }

        List<QuantDailyQuoteEntity> source = dailyQuoteDao.selectRecentKlines(form.getSecurityId(), adjust, queryCount);
        // 独立概念板块的日K属于板块自身行情，不一定随股票批量任务写入。
        // 首次打开为空时按需补拉一次，避免用户必须先手工执行同步按钮。
        if ("CONCEPT".equalsIgnoreCase(security.getSecurityType()) && source.size() < 120) {
            try {
                syncDailyKlinesInternal(form, false);
                source = dailyQuoteDao.selectRecentKlines(form.getSecurityId(), adjust, queryCount);
            } catch (RuntimeException exception) {
                log.warn("概念板块日K按需同步失败，返回现有空结果 securityId={}, symbol={}：{}",
                        security.getSecurityId(), security.getSymbol(),
                        StringUtils.abbreviate(StringUtils.defaultString(exception.getMessage(), exception.getClass().getSimpleName()), 500));
            }
        }
        Collections.reverse(source);
        List<KlineVO> result = SmartBeanUtil.copyList(source, KlineVO.class);
        calculateMovingAverages(result);
        try {
            redisService.set(cacheKey, result, KLINE_CACHE_SECONDS);
        } catch (Exception ex) {
            log.warn("写入K线缓存失败 securityId={}, adjustType={}, count={}", form.getSecurityId(), adjust, queryCount, ex);
        }
        return ResponseDTO.ok(result);
    }


    private String normalizeAdjustType(String adjustType) {
        return StringUtils.defaultIfBlank(adjustType, ADJUST_FORWARD);
    }

    private String klineCacheKey(Long securityId, String adjustType, int count) {
        return redisService.generateRedisKey(KLINE_CACHE_PREFIX, securityId + ":" + adjustType + ":" + count);
    }

    private void evictKlineCache(Long securityId, String adjustType) {
        String adjust = normalizeAdjustType(adjustType);
        List<String> keys = Arrays.asList(
                klineCacheKey(securityId, adjust, 60),
                klineCacheKey(securityId, adjust, 120),
                klineCacheKey(securityId, adjust, 250),
                klineCacheKey(securityId, adjust, 500),
                klineCacheKey(securityId, adjust, 800),
                klineCacheKey(securityId, adjust, 1000),
                klineCacheKey(securityId, adjust, 1500),
                klineCacheKey(securityId, adjust, 3000),
                klineCacheKey(securityId, adjust, 5000),
                klineCacheKey(securityId, adjust, 10000)
        );
        try {
            redisService.delete(keys);
        } catch (Exception ex) {
            log.warn("清理K线缓存失败 securityId={}, adjustType={}", securityId, adjust, ex);
        }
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
        List<RealtimeQuoteVO> fetchedQuotes = new ArrayList<>();
        for (int from = 0; from < misses.size(); from += batchSize) {
            List<String> batch = misses.subList(from, Math.min(from + batchSize, misses.size()));
            fetchedQuotes.addAll(tickFlowClient.getRealtimeQuotes(batch));
        }
        // TickFlow 受请求频率限制，行情通常分成多个小批返回；历史K线在所有小批完成后
        // 统一批量读取一次，避免“每个行情小批一次”仍然产生重复数据库往返。
        Map<Long, List<QuantDailyQuoteEntity>> historyBySecurityId =
                loadRealtimeHistory(fetchedQuotes, securityMap);
        for (RealtimeQuoteVO quote : fetchedQuotes) {
            QuantSecurityEntity security = securityMap.get(quote.getSymbol());
            if (security == null) {
                continue;
            }
            enrichRealtimeQuote(quote, security, historyBySecurityId.get(security.getSecurityId()));
            result.add(quote);
            try {
                redisService.set(quoteCacheKey(quote.getSymbol()), quote, tickFlowConfig.getRealtime().getCacheSeconds());
            } catch (Exception e) {
                log.warn("写入实时行情缓存失败", e);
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

    private Map<Long, List<QuantDailyQuoteEntity>> loadRealtimeHistory(
            List<RealtimeQuoteVO> quotes, Map<String, QuantSecurityEntity> securityMap) {
        if (CollectionUtils.isEmpty(quotes)) {
            return Collections.emptyMap();
        }
        Set<Long> securityIdSet = new HashSet<>();
        LocalDate endDate = null;
        for (RealtimeQuoteVO quote : quotes) {
            QuantSecurityEntity security = securityMap.get(quote.getSymbol());
            if (security == null || security.getSecurityId() == null) {
                continue;
            }
            securityIdSet.add(security.getSecurityId());
            if (quote.getQuoteTime() != null) {
                LocalDate quoteDate = quote.getQuoteTime().toLocalDate();
                if (endDate == null || quoteDate.isAfter(endDate)) {
                    endDate = quoteDate;
                }
            }
        }
        if (securityIdSet.isEmpty()) {
            return Collections.emptyMap();
        }
        if (endDate == null) {
            endDate = LocalDate.now();
        }
        // 60个交易日通常落在约90个自然日内，预留到180天应对长假和停牌。
        LocalDate startDate = endDate.minusDays(180);
        List<QuantDailyQuoteEntity> rows = dailyQuoteDao.selectRealtimeHistoryBatch(
                new ArrayList<>(securityIdSet), ADJUST_FORWARD, startDate, endDate);
        if (CollectionUtils.isEmpty(rows)) {
            return Collections.emptyMap();
        }
        Map<Long, List<QuantDailyQuoteEntity>> result = new LinkedHashMap<>();
        for (QuantDailyQuoteEntity row : rows) {
            result.computeIfAbsent(row.getSecurityId(), ignored -> new ArrayList<>()).add(row);
        }
        return result;
    }

    private void enrichRealtimeQuote(RealtimeQuoteVO quote, QuantSecurityEntity security,
                                     List<QuantDailyQuoteEntity> history) {
        quote.setSecurityId(security.getSecurityId());
        quote.setSecurityName(StringUtils.defaultIfBlank(quote.getSecurityName(), security.getSecurityName()));
        quote.setSecurityType(security.getSecurityType());
        List<QuantDailyQuoteEntity> usableHistory = history == null
                ? Collections.emptyList()
                : history.stream()
                .filter(row -> row.getTradeDate() != null
                        && (quote.getQuoteTime() == null
                        || row.getTradeDate().isBefore(quote.getQuoteTime().toLocalDate())))
                .limit(59)
                .collect(Collectors.toList());
        quote.setMa26(calculateRealtimeMa(usableHistory, quote.getLastPrice(), 26));
        quote.setMa60(calculateRealtimeMa(usableHistory, quote.getLastPrice(), 60));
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

    private void applySecurityMasterData(QuantSecurityEntity entity, TickFlowInstrumentDTO dto) {
        String type = normalizeSecurityType(dto.getType());
        if ("CONVERTIBLE_BOND".equals(type)) {
            entity.setUnderlyingCode(dto.getUnderlyingCode());
            entity.setUnderlyingName(dto.getUnderlyingName());
            entity.setConversionPrice(dto.getConversionPrice());
            entity.setMaturityDate(dto.getMaturityDate());
            if (Boolean.TRUE.equals(dto.getRedemptionStatusUpdated())) {
                entity.setRedemptionStatus(dto.getRedemptionStatus());
                entity.setRedemptionStatusUpdateTime(dto.getRedemptionStatusUpdateTime() == null ? LocalDateTime.now() : dto.getRedemptionStatusUpdateTime());
            }
            entity.setMasterDataStatus(StringUtils.defaultIfBlank(dto.getMasterDataStatus(), "PENDING"));
            entity.setMasterDataMessage(StringUtils.defaultIfBlank(dto.getMasterDataMessage(), "可转债主数据和日K已接入；分时与强赎状态按数据源覆盖展示"));
            entity.setMasterDataUpdateTime(dto.getMasterDataUpdateTime() == null ? LocalDateTime.now() : dto.getMasterDataUpdateTime());
            entity.setStyleTag("CONVERTIBLE_BOND");
            return;
        }
        if ("INDEX".equals(type)) {
            entity.setUnderlyingCode(null);
            entity.setUnderlyingName(null);
            entity.setConversionPrice(null);
            entity.setMaturityDate(null);
            entity.setRedemptionStatus(null);
            entity.setRedemptionStatusUpdateTime(null);
            entity.setMasterDataStatus(StringUtils.defaultIfBlank(dto.getMasterDataStatus(), "AVAILABLE"));
            entity.setMasterDataMessage(StringUtils.defaultIfBlank(dto.getMasterDataMessage(), "指数主数据已同步；实时/分时/历史走势使用指数行情链路"));
            entity.setMasterDataUpdateTime(dto.getMasterDataUpdateTime() == null ? LocalDateTime.now() : dto.getMasterDataUpdateTime());
            entity.setStyleTag("INDEX");
            return;
        }
        entity.setMasterDataStatus("AVAILABLE");
        entity.setMasterDataMessage("基础主数据已同步");
        entity.setMasterDataUpdateTime(LocalDateTime.now());
    }

    private void applyMasterDataStatusLabel(SecurityVO security) {
        if ("CONCEPT".equals(normalizeSecurityType(security.getSecurityType()))) {
            // 独立概念标的不要求股票的上市日期/行业字段；目录元数据本身就是其主数据。
            security.setMasterDataStatus("AVAILABLE");
            security.setMasterDataMessage(StringUtils.defaultIfBlank(security.getMasterDataMessage(),
                    "概念板块目录、代码和市场已覆盖；板块自身日K按概念同步任务维护"));
        }
        if ("STOCK".equals(normalizeSecurityType(security.getSecurityType()))) {
            boolean listingCovered = security.getListingDate() != null;
            boolean industryCovered = hasMeaningfulIndustry(security.getIndustryName());
            security.setMasterDataStatus(listingCovered && industryCovered ? "AVAILABLE" : "PARTIAL");
            security.setMasterDataMessage(listingCovered && industryCovered
                    ? "证券基础资料和有效行业已覆盖"
                    : !listingCovered ? "证券清单已同步，上市日期仍待官方资料补齐"
                    : "证券清单已同步，当前行业仍待有效行业数据源补齐");
        }
        security.setMasterDataStatusLabel(masterDataStatusLabel(security.getMasterDataStatus()));
        if (!"CONVERTIBLE_BOND".equals(normalizeSecurityType(security.getSecurityType()))) {
            return;
        }
        applyRedemptionStatus(security, LocalDateTime.now());
    }

    private static boolean hasMeaningfulConcept(String value) {
        if (StringUtils.isBlank(value)) return false;
        String normalized = value.trim();
        return !"-".equals(normalized) && !"暂无".equals(normalized)
                && !"无".equals(normalized) && !"未知".equals(normalized);
    }

    private void applyActualDailyQuoteSummary(SecurityVO security,
                                              QuantDailyQuoteSummaryDTO quoteSummary,
                                              LocalDate latestTradingDate) {
        LocalDate qualityLatestDate = security.getLatestKlineDate();
        if (quoteSummary != null) {
            security.setActualKlineCount(quoteSummary.getActualCount());
            security.setEarliestKlineDate(quoteSummary.getEarliestDate());
            security.setLatestKlineDate(latestOf(security.getLatestKlineDate(), quoteSummary.getLatestDate()));
        }
        security.setExpectedLatestKlineDate(latestOf(security.getExpectedLatestKlineDate(),
                latestTradingDate,
                security.getLatestKlineDate()));
        if (qualityLatestDate != null
                && security.getLatestKlineDate() != null
                && qualityLatestDate.isBefore(security.getLatestKlineDate())) {
            String reason = StringUtils.defaultString(security.getQualityProblemReason());
            String staleReason = "质量巡检日期早于真实日K，列表已按真实日K修正，建议稍后重跑质量巡检";
            security.setQualityProblemReason(StringUtils.isBlank(reason) ? staleReason : reason + "；" + staleReason);
        }
    }

    private static LocalDate latestOf(LocalDate... dates) {
        LocalDate latest = null;
        if (dates == null) {
            return null;
        }
        for (LocalDate date : dates) {
            if (date != null && (latest == null || date.isAfter(latest))) {
                latest = date;
            }
        }
        return latest;
    }

    static void applyRedemptionStatus(SecurityVO security, LocalDateTime now) {
        LocalDateTime statusTime = security.getRedemptionStatusUpdateTime();
        if (statusTime == null) {
            security.setRedemptionDataStatus("NO_COVERAGE");
            security.setRedemptionStatusLabel("未覆盖");
            return;
        }
        if (statusTime.isBefore(now.minusHours(REDEMPTION_STATUS_STALE_HOURS))) {
            security.setRedemptionDataStatus("STALE");
            security.setRedemptionStatusLabel("数据过期");
            return;
        }
        String rawStatus = StringUtils.defaultString(security.getRedemptionStatus());
        if (rawStatus.contains("强赎") && !rawStatus.contains("不强赎")) {
            security.setRedemptionDataStatus("TRIGGERED");
            security.setRedemptionStatusLabel("触发强赎");
            return;
        }
        LocalDate maturityDate = security.getMaturityDate();
        LocalDate today = now.toLocalDate();
        if (maturityDate != null && !maturityDate.isAfter(today.plusDays(90))) {
            security.setRedemptionDataStatus("EXPIRING");
            security.setRedemptionStatusLabel(maturityDate.isBefore(today) ? "已到期" : "即将到期");
            return;
        }
        security.setRedemptionDataStatus("NORMAL");
        security.setRedemptionStatusLabel("正常");
    }

    private String masterDataStatusLabel(String status) {
        String normalized = StringUtils.defaultIfBlank(status, "PENDING").toUpperCase(Locale.ROOT);
        switch (normalized) {
            case "AVAILABLE": return "已覆盖";
            case "PARTIAL": return "部分覆盖";
            case "NO_COVERAGE": return "未覆盖";
            case "PENDING": return "待补齐";
            default: return normalized;
        }
    }

    private void accumulateCoverage(SecurityCoverageVO result, QuantSecurityEntity security) {
        result.setTotalCount(result.getTotalCount() + 1);
        String status = effectiveMasterDataStatus(security);
        if ("AVAILABLE".equals(status)) result.setAvailableCount(result.getAvailableCount() + 1);
        else if ("PARTIAL".equals(status)) result.setPartialCount(result.getPartialCount() + 1);
        else if ("NO_COVERAGE".equals(status)) result.setNoCoverageCount(result.getNoCoverageCount() + 1);
        else result.setPendingCount(result.getPendingCount() + 1);
        LocalDateTime updateTime = security.getMasterDataUpdateTime();
        if (updateTime != null && (result.getLatestMasterDataUpdateTime() == null || updateTime.isAfter(result.getLatestMasterDataUpdateTime()))) {
            result.setLatestMasterDataUpdateTime(updateTime);
        }
    }

    private void accumulateCoverage(SecurityCoverageVO.TypeCoverage result, QuantSecurityEntity security) {
        result.setTotalCount(result.getTotalCount() + 1);
        String status = effectiveMasterDataStatus(security);
        if ("AVAILABLE".equals(status)) result.setAvailableCount(result.getAvailableCount() + 1);
        else if ("PARTIAL".equals(status)) result.setPartialCount(result.getPartialCount() + 1);
        else if ("NO_COVERAGE".equals(status)) result.setNoCoverageCount(result.getNoCoverageCount() + 1);
        else result.setPendingCount(result.getPendingCount() + 1);
        LocalDateTime updateTime = security.getMasterDataUpdateTime();
        if (updateTime != null && (result.getLatestMasterDataUpdateTime() == null || updateTime.isAfter(result.getLatestMasterDataUpdateTime()))) {
            result.setLatestMasterDataUpdateTime(updateTime);
        }
    }

    private BigDecimal calculateCoveragePct(Integer available, Integer partial, Integer total) {
        if (total == null || total <= 0) {
            return BigDecimal.ZERO;
        }
        int covered = Math.max(0, available == null ? 0 : available);
        return BigDecimal.valueOf(covered).multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
    }

    private String effectiveMasterDataStatus(QuantSecurityEntity security) {
        String status = StringUtils.defaultIfBlank(security.getMasterDataStatus(), "PENDING").toUpperCase(Locale.ROOT);
        if ("CONCEPT".equals(normalizeSecurityType(security.getSecurityType()))) {
            return "AVAILABLE";
        }
        if ("STOCK".equals(normalizeSecurityType(security.getSecurityType()))) {
            return security.getListingDate() != null && hasMeaningfulIndustry(security.getIndustryName())
                    ? "AVAILABLE" : "PARTIAL";
        }
        return status;
    }

    static boolean hasMeaningfulIndustry(String industryName) {
        String normalized = StringUtils.trimToEmpty(industryName).replaceAll("\\s+", "");
        return StringUtils.isNotBlank(normalized)
                && !Arrays.asList("其他", "其它", "未知", "待补充", "行业待补充", "未分类", "暂无").contains(normalized);
    }

    private String securityTypeLabel(String type) {
        switch (StringUtils.defaultIfBlank(type, "OTHER").toUpperCase(Locale.ROOT)) {
            case "STOCK": return "A股";
            case "ETF": return "ETF";
            case "CONVERTIBLE_BOND": return "可转债";
            case "INDEX": return "指数";
            case "FUND": return "基金";
            case "CONCEPT": return "概念板块";
            default: return "其他";
        }
    }

    private String typeCoverageNote(String type) {
        if ("CONVERTIBLE_BOND".equals(type)) {
            return "已接入债券简称、正股、转股价、到期日和不复权日K；分时与强赎状态按数据源覆盖展示";
        }
        if ("INDEX".equals(type)) {
            return "指数主数据已纳入标的中心；实时、分时和历史走势仍走指数专用行情链路";
        }
        if ("CONCEPT".equals(type)) {
            return "概念板块独立行情标的；成分股标签与板块自身日K分开保存";
        }
        return "基础主数据、日K和质量检查按现有链路覆盖";
    }
    private String normalizeSecurityType(String sourceType) {
        String normalized = StringUtils.defaultIfBlank(sourceType, "OTHER").toUpperCase(Locale.ROOT);
        if ("CBOND".equals(normalized) || "BOND".equals(normalized)) {
            return "CONVERTIBLE_BOND";
        }
        return normalized;
    }

    private String quoteCacheKey(String symbol) {
        return redisService.generateRedisKey(QUOTE_CACHE_PREFIX, symbol);
    }
}

