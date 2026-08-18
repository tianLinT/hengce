package net.lab1024.sa.admin.module.business.quant.market.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import net.lab1024.sa.admin.module.business.quant.market.client.TickFlowClient;
import net.lab1024.sa.admin.module.business.quant.market.config.TickFlowConfig;
import net.lab1024.sa.admin.module.business.quant.market.constant.QuantDataQualityStatus;
import net.lab1024.sa.admin.module.business.quant.market.constant.QuantKlineSyncConstants;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDailyQuoteDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantDataQualityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantSecurityDao;
import net.lab1024.sa.admin.module.business.quant.market.dao.QuantTradeCalendarDao;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDailyQuoteEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantDataQualityEntity;
import net.lab1024.sa.admin.module.business.quant.market.domain.entity.QuantSecurityEntity;
import net.lab1024.sa.base.common.exception.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
public class QuantDataQualityService {

    private static final LocalTime DAILY_KLINE_READY_TIME = LocalTime.of(15, 30);
    private Clock clock = Clock.system(ZoneId.of("Asia/Shanghai"));

    @Resource private QuantSecurityDao securityDao;
    @Resource private QuantDailyQuoteDao dailyQuoteDao;
    @Resource private QuantTradeCalendarDao tradeCalendarDao;
    @Resource private QuantDataQualityDao dataQualityDao;
    @Resource private QuantDataQualityEvaluator evaluator;
    @Resource private TickFlowClient tickFlowClient;
    @Resource private TickFlowConfig tickFlowConfig;
    private volatile boolean benchmarkCalendarAttempted;
    private volatile String calendarSource = "LOCAL_DAILY_QUOTE";

    public String checkAll() {
        refreshCalendar(true);
        List<QuantSecurityEntity> securities = securityDao.selectList(new LambdaQueryWrapper<QuantSecurityEntity>()
                .eq(QuantSecurityEntity::getDeletedFlag, false)
                .eq(QuantSecurityEntity::getListedFlag, true)
                .in(QuantSecurityEntity::getSecurityType, "STOCK", "ETF")
                .orderByAsc(QuantSecurityEntity::getSecurityId));
        List<java.time.LocalDate> calendar = tradeCalendarDao.selectTradingDates();
        int complete = 0;
        int missingLatest = 0;
        int middleGap = 0;
        int insufficient = 0;
        int anomaly = 0;
        int noCalendar = 0;
        for (QuantSecurityEntity security : securities) {
            QuantDataQualityEntity quality = evaluateAndSave(security, calendar, null);
            String status = quality.getQualityStatus();
            if (QuantDataQualityStatus.COMPLETE.equals(status)) complete++;
            else if (QuantDataQualityStatus.MISSING_LATEST.equals(status)) missingLatest++;
            else if (QuantDataQualityStatus.MIDDLE_GAP.equals(status)) middleGap++;
            else if (QuantDataQualityStatus.INSUFFICIENT_HISTORY.equals(status)) insufficient++;
            else if (QuantDataQualityStatus.NO_TRADING_CALENDAR.equals(status)) noCalendar++;
            else anomaly++;
        }
        return "质量检查完成：共" + securities.size() + "只，完整" + complete + "只，不完整" + (securities.size() - complete)
                + "只；缺最新" + missingLatest + "只，中间缺口" + middleGap + "只，历史不足" + insufficient
                + "只，价格/成交量/复权/重复异常" + anomaly + "只，交易日历缺失" + noCalendar + "只";
    }

    public QuantDataQualityEntity checkSecurity(Long securityId) {
        refreshCalendar(true);
        return evaluateSecurity(securityId);
    }

    public void prepareCalendarForKlineSync() {
        refreshBenchmarkCalendar();
    }

    QuantDataQualityEntity checkSecurityLocal(Long securityId) {
        ensureLocalCalendarIfEmpty();
        return evaluateSecurity(securityId);
    }

    private QuantDataQualityEntity evaluateSecurity(Long securityId) {
        QuantSecurityEntity security = securityDao.selectById(securityId);
        if (security == null) throw new BusinessException("标的不存在");
        return evaluateAndSave(security, tradeCalendarDao.selectTradingDates(), null);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void markSyncFailure(Long securityId, String errorMessage) {
        QuantSecurityEntity security = securityDao.selectById(securityId);
        if (security == null) return;
        evaluateAndSave(security, tradeCalendarDao.selectTradingDates(), errorMessage);
    }

    public QuantDataQualityEntity getQuality(Long securityId) {
        return dataQualityDao.selectBySecurity(securityId, "forward");
    }

    public void requireComplete(Long securityId, String operation) {
        QuantDataQualityEntity quality = getQuality(securityId);
        if (quality == null) {
            throw new BusinessException(operation + "前请先在标的中心执行数据质量检查");
        }
        if (!QuantDataQualityStatus.COMPLETE.equals(quality.getQualityStatus())) {
            throw new BusinessException(operation + "已跳过：该标的数据质量为" + statusLabel(quality.getQualityStatus())
                    + "（" + quality.getProblemReason() + "）");
        }
    }

    public String statusLabel(String status) {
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
        return "未检查";
    }

    private QuantDataQualityEntity evaluateAndSave(QuantSecurityEntity security, List<java.time.LocalDate> calendar,
                                                     String syncError) {
        List<QuantDailyQuoteEntity> quotes = dailyQuoteDao.selectList(new LambdaQueryWrapper<QuantDailyQuoteEntity>()
                .eq(QuantDailyQuoteEntity::getSecurityId, security.getSecurityId())
                .eq(QuantDailyQuoteEntity::getAdjustType, "forward")
                .orderByAsc(QuantDailyQuoteEntity::getTradeDate));
        List<java.time.LocalDate> completedCalendar = completedTradingDates(calendar);
        QuantDataQualityEntity quality = evaluator.evaluate(security, quotes,
                completedCalendar,
                QuantKlineSyncConstants.FULL_HISTORY_COUNT, syncError);
        quality.setCalendarSource(calendarSource);
        dataQualityDao.upsert(quality);
        return quality;
    }

    /**
     * 盘中当日K线尚未收盘，不应被当作必须存在的正式日K；收盘后预留数据落库时间。
     */
    public java.time.LocalDate completedDailyKCutoffDate() {
        LocalDateTime now = LocalDateTime.now(clock);
        return now.toLocalTime().isBefore(DAILY_KLINE_READY_TIME)
                ? now.toLocalDate().minusDays(1) : now.toLocalDate();
    }

    public boolean isCompletedDailyK(java.time.LocalDate tradeDate) {
        return tradeDate != null && !tradeDate.isAfter(completedDailyKCutoffDate());
    }

    public java.time.LocalDate latestCompletedTradingDate() {
        ensureLocalCalendarIfEmpty();
        List<java.time.LocalDate> completed = completedTradingDates(tradeCalendarDao.selectTradingDates());
        return completed.isEmpty() ? null : completed.get(completed.size() - 1);
    }

    List<java.time.LocalDate> completedTradingDates(List<java.time.LocalDate> calendar) {
        if (calendar == null || calendar.isEmpty()) return Collections.emptyList();
        java.time.LocalDate cutoffDate = completedDailyKCutoffDate();
        return calendar.stream().filter(date -> date != null && !date.isAfter(cutoffDate))
                .collect(Collectors.toCollection(ArrayList::new));
    }

    private void refreshCalendar(boolean allowRemote) {
        if (allowRemote) {
            refreshBenchmarkCalendar();
        }
        java.time.LocalDate latestQuoteDate = tradeCalendarDao.selectLatestLocalQuoteDate();
        if (latestQuoteDate == null) return;
        java.time.LocalDate latestCalendarDate = tradeCalendarDao.selectLatestTradingDate();
        if (latestCalendarDate == null) {
            tradeCalendarDao.importFromLocalQuotes();
            return;
        }
        if (latestQuoteDate.isAfter(latestCalendarDate)) {
            tradeCalendarDao.importFromLocalQuotesAfter(latestCalendarDate);
        }
    }

    /** 批量同步期间只在交易日历为空时执行一次本地补建，避免每只标的扫描整张日K表。 */
    private void ensureLocalCalendarIfEmpty() {
        if (tradeCalendarDao.selectLatestTradingDate() == null) {
            tradeCalendarDao.importFromLocalQuotes();
        }
    }

    private synchronized void refreshBenchmarkCalendar() {
        if (!benchmarkCalendarAttempted) {
            benchmarkCalendarAttempted = true;
            try {
                List<java.time.LocalDate> dates = tickFlowClient.getDailyKlines(
                                tickFlowConfig.getCalendarBenchmarkSymbol(),
                                Math.max(QuantKlineSyncConstants.FULL_HISTORY_COUNT, tickFlowConfig.getCalendarLookbackCount()),
                                "none").stream()
                        .map(item -> item.getTradeDate()).filter(item -> item != null).distinct().collect(Collectors.toList());
                if (!dates.isEmpty()) {
                    calendarSource = "BENCHMARK_" + tickFlowConfig.getCalendarBenchmarkSymbol();
                    tradeCalendarDao.upsertBenchmarkDates(dates, calendarSource);
                }
            } catch (RuntimeException ex) {
                log.warn("基准指数交易日历同步失败，退回本地行情交易日历: {}", ex.getMessage());
            }
        }
    }
}
